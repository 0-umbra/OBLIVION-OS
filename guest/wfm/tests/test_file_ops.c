/* Integration tests: run only in a disposable Wine prefix. */
#include <windows.h>
#include <commctrl.h>
#include <windowsx.h>
#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>
#include <wchar.h>
#include "safe_ops.h"
#include "open_document.h"
#include "resource.h"
#include "../../../.github/scripts/win_dialog_evidence.h"

static FILE *report;
static wchar_t root[MAX_PATH], src[MAX_PATH], dst[MAX_PATH];

#define CHECK(condition) do { if (!(condition)) { \
    fprintf(stderr, "FAIL line %d: %s (Windows error %lu)\n", __LINE__, #condition, GetLastError()); \
    if (report) { fprintf(report, "FAIL line %d: %s\n", __LINE__, #condition); fflush(report); } \
    return false; } } while (0)

static void note(const char *line) {
    puts(line);
    fflush(stdout);
    if (report) { fprintf(report, "%s\n", line); fflush(report); }
}

static void path(wchar_t *out, const wchar_t *base, const wchar_t *leaf) {
    swprintf(out, MAX_PATH, L"%ls\\%ls", base, leaf);
}

static bool exists(const wchar_t *path) {
    return GetFileAttributesW(path) != INVALID_FILE_ATTRIBUTES;
}

static bool write_text(const wchar_t *path, const char *text) {
    FILE *file = _wfopen(path, L"wb");
    if (!file) return false;
    fputs(text, file);
    return fclose(file) == 0;
}

static bool equals(const wchar_t *path, const char *expected) {
    FILE *file = _wfopen(path, L"rb");
    if (!file) return false;
    char bytes[100] = {0};
    size_t size = fread(bytes, 1, sizeof(bytes), file);
    fclose(file);
    return size == strlen(expected) && !memcmp(expected, bytes, size);
}

static bool create_fixture(void) {
    wchar_t tmp[MAX_PATH];
    CHECK(GetTempPathW(MAX_PATH, tmp));
    CHECK(GetTempFileNameW(tmp, L"owf", 0, root));
    CHECK(DeleteFileW(root));
    CHECK(CreateDirectoryW(root, NULL));
    path(src, root, L"source");
    path(dst, root, L"target");
    CHECK(CreateDirectoryW(src, NULL) && CreateDirectoryW(dst, NULL));
    return true;
}

static bool file_ops(void) {
    wchar_t from[MAX_PATH], to[MAX_PATH], renamed[MAX_PATH], child[MAX_PATH], directory[MAX_PATH];
    path(from, src, L"source text.txt");
    path(to, dst, L"source text.txt");
    CHECK(write_text(from, "new"));
    CHECK(!transfer_item(from, to, false, false, NULL));
    CHECK(equals(from, "new") && equals(to, "new"));
    CHECK(write_text(to, "existing"));
    CHECK(transfer_item(from, to, true, false, NULL) == ERROR_ALREADY_EXISTS);
    CHECK(equals(from, "new") && equals(to, "existing"));
    path(renamed, dst, L"source text (2).txt");
    volatile LONG cancel = 1;
    CHECK(transfer_item(from, renamed, true, false, &cancel) == ERROR_CANCELLED);
    CHECK(exists(from) && !exists(renamed));
    CHECK(!transfer_item(from, renamed, false, false, NULL));
    CHECK(equals(renamed, "new") && equals(to, "existing"));
    CHECK(!transfer_item(from, to, true, true, NULL));
    CHECK(!exists(from) && equals(to, "new"));
    note("PASS: file copy, cut/move, no silent overwrite, keep-both target, replace, cancellation");
    CHECK(safe_leaf_name(L"good name.pdf") && !safe_leaf_name(L"..") && !safe_leaf_name(L"CON.txt") &&
          !safe_leaf_name(L"../escape.txt") && !safe_leaf_name(L"bad:name.txt"));
    path(directory, src, L"folder");
    CHECK(CreateDirectoryW(directory, NULL));
    path(child, directory, L"descendant");
    CHECK(CreateDirectoryW(child, NULL));
    path(renamed, child, L"invalid");
    CHECK(transfer_item(directory, renamed, true, false, NULL) == ERROR_INVALID_PARAMETER);
    CHECK(!exists(renamed) && exists(directory));
    path(from, child, L"document.txt");
    CHECK(write_text(from, "nested"));
    path(to, dst, L"folder");
    CHECK(!transfer_item(directory, to, false, false, NULL));
    path(renamed, dst, L"folder moved");
    CHECK(!transfer_item(directory, renamed, true, false, NULL));
    CHECK(!exists(directory) && exists(renamed));
    path(child, renamed, L"descendant");
    path(from, child, L"document.txt");
    CHECK(equals(from, "nested"));
    path(to, child, L"renamed.txt");
    CHECK(MoveFileW(from, to) && !exists(from) && equals(to, "nested"));
    CHECK(!remove_item(renamed, NULL) && !exists(renamed));
    note("PASS: nested directory copy and move, descendant rejection, rename, recursive delete");
    return true;
}

static bool create_pdf(const wchar_t *name) {
    FILE *file = _wfopen(name, L"wb");
    if (!file) return false;
    const char *objects[] = {
        "<< /Type /Catalog /Pages 2 0 R >>",
        "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
        "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 200 200] /Resources << >> /Contents 4 0 R >>",
        "<< /Length 0 >>\nstream\nendstream"
    };
    long offsets[4];
    fputs("%PDF-1.4\n", file);
    for (int i = 0; i < 4; i++) { offsets[i] = ftell(file); fprintf(file, "%d 0 obj\n%s\nendobj\n", i + 1, objects[i]); }
    long start = ftell(file);
    fprintf(file, "xref\n0 5\n0000000000 65535 f \n");
    for (int i = 0; i < 4; i++) fprintf(file, "%010ld 00000 n \n", offsets[i]);
    fprintf(file, "trailer\n<< /Size 5 /Root 1 0 R >>\nstartxref\n%ld\n%%%%EOF\n", start);
    return fclose(file) == 0;
}

struct Match { const wchar_t *className; const wchar_t *title; DWORD pid; HWND hwnd; };

static BOOL CALLBACK find_window(HWND hwnd, LPARAM lParam) {
    struct Match *m = (struct Match *)lParam;
    DWORD pid = 0;
    WCHAR name[100], title[250];
    GetWindowThreadProcessId(hwnd, &pid);
    if ((m->pid && m->pid != pid) || !IsWindowVisible(hwnd)) return TRUE;
    GetClassNameW(hwnd, name, 100);
    GetWindowTextW(hwnd, title, 250);
    if ((m->className && wcscmp(name, m->className)) || (m->title && !wcsstr(title, m->title))) return TRUE;
    m->hwnd = hwnd;
    return FALSE;
}

static HWND wait_window(const wchar_t *className, const wchar_t *title, DWORD pid) {
    struct Match m = {className, title, pid, NULL};
    for (int i = 0; i < 160 && !m.hwnd; i++) { EnumWindows(find_window, (LPARAM)&m); if (!m.hwnd) Sleep(75); }
    return m.hwnd;
}

static bool launch(const wchar_t *exe, const wchar_t *option, const wchar_t *value, PROCESS_INFORMATION *process) {
    wchar_t command[2 * MAX_PATH + 32];
    if (swprintf(command, sizeof(command)/sizeof(*command), L"\"%ls\" %ls \"%ls\"", exe, option, value) < 0) return false;
    STARTUPINFOW startup = {.cb = sizeof(startup)};
    return CreateProcessW(exe, command, NULL, NULL, FALSE, 0, NULL, NULL, &startup, process);
}

static bool has_open_warning(HWND dialog) {
    HWND child = NULL;
    wchar_t text[512];
    while ((child = FindWindowExW(dialog, child, L"Static", NULL))) {
        SendMessageW(child, WM_GETTEXT, 512, (LPARAM)text);
        if (wcsstr(text, L"No Windows app is associated") && wcsstr(text, L"sample document.pdf")) return true;
    }
    return false;
}

static bool linux_warning(HWND dialog) {
    HWND child = NULL;
    wchar_t text[680];
    while ((child = FindWindowExW(dialog, child, L"Static", NULL))) {
        SendMessageW(child, WM_GETTEXT, 680, (LPARAM)text);
        if (wcsstr(text, L"Linux/Unix ELF (x86-64)") && wcsstr(text, L"cannot be launched")) return true;
    }
    return false;
}

static bool navigate(HWND manager, const wchar_t *location, const wchar_t *title) {
    HWND bar = GetDlgItem(manager, IDC_PATH_NAVBAR);
    HWND edit = GetDlgItem(GetDlgItem(bar, IDC_PATH_WRAPPER), IDC_PATH_EDIT);
    CHECK(bar && edit);
    CHECK(SendMessageW(edit, WM_SETTEXT, 0, (LPARAM)location));
    SendMessageW(edit, WM_KEYDOWN, VK_RETURN, 0);
    wchar_t actual[250];
    GetWindowTextW(manager, actual, 250);
    CHECK(wcsstr(actual, title));
    return true;
}

static bool wait_idle(HWND hwnd) {
    for (int i = 0; i < 120; ++i) {
        if (IsWindowEnabled(hwnd)) return true;
        Sleep(100);
    }
    return false;
}

static bool batch_ui(const wchar_t *exe) {
    wchar_t first[MAX_PATH], second[MAX_PATH], third[MAX_PATH], leaf[MAX_PATH], nest[MAX_PATH];
    path(first, root, L"batch-source");
    path(second, root, L"batch-copy");
    path(third, root, L"batch-move");
    CHECK(CreateDirectoryW(first, NULL) && CreateDirectoryW(second, NULL) && CreateDirectoryW(third, NULL));
    path(leaf, first, L"batch.txt");
    CHECK(write_text(leaf, "batch text"));
    path(nest, first, L"folder");
    CHECK(CreateDirectoryW(nest, NULL));
    path(leaf, nest, L"nested.txt");
    CHECK(write_text(leaf, "nested data"));
    PROCESS_INFORMATION process;
    CHECK(launch(exe, L"", first, &process));
    HWND frame = wait_window(L"WFM-MainWnd", L"batch-source", process.dwProcessId);
    CHECK(frame);
    HWND list = FindWindowExW(frame, NULL, WC_LISTVIEWW, NULL);
    CHECK(list && SendMessageW(list, LVM_GETITEMCOUNT, 0, 0) == 2);
    SendMessageW(frame, WM_COMMAND, ID_EDIT_SELECT_ALL, 0);
    SendMessageW(frame, WM_COMMAND, ID_EDIT_COPY, 0);
    CHECK(navigate(frame, second, L"batch-copy"));
    SendMessageW(frame, WM_COMMAND, ID_EDIT_PASTE, 0);
    CHECK(wait_idle(frame));
    path(leaf, second, L"batch.txt");
    CHECK(equals(leaf, "batch text"));
    path(nest, second, L"folder");
    path(leaf, nest, L"nested.txt");
    CHECK(equals(leaf, "nested data"));
    path(leaf, first, L"batch.txt");
    CHECK(equals(leaf, "batch text"));
    CHECK(navigate(frame, first, L"batch-source"));
    SendMessageW(frame, WM_COMMAND, ID_EDIT_SELECT_ALL, 0);
    SendMessageW(frame, WM_COMMAND, ID_EDIT_CUT, 0);
    CHECK(equals(leaf, "batch text"));
    CHECK(navigate(frame, third, L"batch-move"));
    SendMessageW(frame, WM_COMMAND, ID_EDIT_PASTE, 0);
    CHECK(wait_idle(frame));
    CHECK(!exists(leaf));
    path(leaf, third, L"batch.txt");
    CHECK(equals(leaf, "batch text"));
    path(nest, third, L"folder");
    path(leaf, nest, L"nested.txt");
    CHECK(equals(leaf, "nested data"));
    Sleep(250);
    CHECK(save_dialog(frame, "wfm-batch-move.bmp"));
    PostMessageW(frame, WM_CLOSE, 0, 0);
    CHECK(WaitForSingleObject(process.hProcess, 5000) == WAIT_OBJECT_0);
    CloseHandle(process.hThread);
    CloseHandle(process.hProcess);
    note("PASS: UI batch copy and cut/paste moved a file and folder between guest directories");
    return true;
}

static bool conflicts_ui(const wchar_t *exe) {
    static const int choices[] = {IDYES, IDNO, IDCANCEL};
    static const char *labels[] = {"replace", "keep-both", "cancel"};
    for (int move = 0; move < 2; ++move) for (int index = 0; index < 3; ++index) {
        wchar_t from[MAX_PATH], to[MAX_PATH], original[MAX_PATH], dest[MAX_PATH], both[MAX_PATH];
        swprintf(from, MAX_PATH, L"%ls\\conflict-from-%d-%d", root, move, index);
        swprintf(to, MAX_PATH, L"%ls\\conflict-to-%d-%d", root, move, index);
        CHECK(CreateDirectoryW(from, NULL) && CreateDirectoryW(to, NULL));
        path(original, from, L"collision.txt");
        path(dest, to, L"collision.txt");
        path(both, to, L"collision (2).txt");
        CHECK(write_text(original, "new fixture bytes\r\n") && write_text(dest, "old fixture bytes\n"));
        PROCESS_INFORMATION process;
        CHECK(launch(exe, L"", from, &process));
        HWND frame = wait_window(L"WFM-MainWnd", L"conflict-from", process.dwProcessId);
        CHECK(frame);
        SendMessageW(frame, WM_COMMAND, ID_EDIT_SELECT_ALL, 0);
        SendMessageW(frame, WM_COMMAND, move ? ID_EDIT_CUT : ID_EDIT_COPY, 0);
        CHECK(navigate(frame, to, L"conflict-to"));
        SendMessageW(frame, WM_COMMAND, ID_EDIT_PASTE, 0);
        HWND conflict = wait_window(L"#32770", L"Name conflict", process.dwProcessId);
        CHECK(conflict);
        char picture[80];
        snprintf(picture, sizeof(picture), "wfm-%s-%s.bmp", move ? "move" : "copy", labels[index]);
        CHECK(save_dialog(conflict, picture));
        HWND button = GetDlgItem(conflict, choices[index]);
        CHECK(button && IsWindowEnabled(button));
        SetForegroundWindow(conflict);
        CHECK(PostMessageW(button, BM_CLICK, 0, 0));
        CHECK(wait_idle(frame) && !IsWindow(conflict));
        CHECK(equals(dest, index == 0 ? "new fixture bytes\r\n" : "old fixture bytes\n"));
        CHECK(index == 1 ? equals(both, "new fixture bytes\r\n") : !exists(both));
        CHECK(move && index != 2 ? !exists(original) : equals(original, "new fixture bytes\r\n"));
        PostMessageW(frame, WM_CLOSE, 0, 0);
        CHECK(WaitForSingleObject(process.hProcess, 5000) == WAIT_OBJECT_0);
        CloseHandle(process.hThread);
        CloseHandle(process.hProcess);
        char message[100];
        snprintf(message, sizeof(message), "PASS: real %s conflict button %s; source and destination bytes verified",
                 move ? "move" : "copy", labels[index]);
        note(message);
    }
    return true;
}

static BOOL CALLBACK find_fixture_text(HWND child, LPARAM found) {
    wchar_t buffer[512];
    DWORD_PTR result;
    wchar_t cls[100];
    GetClassNameW(child, cls, 100);
    if (_wcsicmp(cls, L"Edit") && _wcsnicmp(cls, L"RichEdit", 8)) return TRUE;
    if (SendMessageTimeoutW(child, WM_GETTEXT, 512, (LPARAM)buffer, SMTO_ABORTIFHUNG, 300, &result)
        && result && wcsstr(buffer, L"OBLIVION OS text fixture")) {
        *(BOOL*)found = TRUE;
        return FALSE;
    }
    return TRUE;
}

static BOOL CALLBACK find_text_window(HWND hwnd, LPARAM result) {
    if (!IsWindowVisible(hwnd)) return TRUE;
    BOOL found = FALSE;
    EnumChildWindows(hwnd, find_fixture_text, (LPARAM)&found);
    if (found) { *(HWND*)result = hwnd; return FALSE; }
    return TRUE;
}

static BOOL CALLBACK dump_window(HWND hwnd, LPARAM ignored) {
    (void)ignored;
    if (!IsWindowVisible(hwnd)) return TRUE;
    wchar_t cls[100], title[250];
    DWORD pid = 0;
    GetClassNameW(hwnd, cls, 100);
    GetWindowTextW(hwnd, title, 250);
    GetWindowThreadProcessId(hwnd, &pid);
    fprintf(stderr, "Window pid=%lu class=%ls title=%ls\n", pid, cls, title);
    if (!wcscmp(cls, L"#32770")) {
        wchar_t message[512];
        HWND child = NULL;
        while ((child = FindWindowExW(hwnd, child, L"Static", NULL))) {
            DWORD_PTR count;
            if (SendMessageTimeoutW(child, WM_GETTEXT, 512, (LPARAM)message, SMTO_ABORTIFHUNG, 300, &count) && count)
                fprintf(stderr, "Dialog message: %ls\n", message);
        }
        save_dialog(hwnd, "wfm-text-open-failure.bmp");
    }
    return TRUE;
}

static HWND wait_for_fixture_text(PROCESS_INFORMATION opener) {
    HWND result = NULL;
    for (int i = 0; i < 180 && !result; ++i) {
        EnumWindows(find_text_window, (LPARAM)&result);
        if (!result) Sleep(100);
    }
    DWORD status = 0;
    GetExitCodeProcess(opener.hProcess, &status);
    printf("Text opener exit status=%lu (259 means still running)\n", status);
    if (!result) EnumWindows(dump_window, 0);
    return result;
}

static bool exercise_windows(void) {
    const wchar_t *exe = L"oblivion-wfm.exe";
    wchar_t pdf[MAX_PATH], text[MAX_PATH], unknown[MAX_PATH];
    path(pdf, src, L"sample document.pdf");
    path(text, src, L"oblivion-known-good.txt");
    path(unknown, src, L"name.unknown-oblivion-test-extension-long-enough-to-exceed-the-original-fixed-buffer");
    CHECK(create_pdf(pdf) && write_text(text, "OBLIVION OS text fixture") && write_text(unknown, "unknown"));
    PROCESS_INFORMATION first, second, opener;
    CHECK(launch(exe, L"", src, &first));
    HWND a = wait_window(L"WFM-MainWnd", L"source", first.dwProcessId);
    CHECK(a);
    HWND list = FindWindowExW(a, NULL, WC_LISTVIEWW, NULL);
    CHECK(list && SendMessageW(list, LVM_GETITEMCOUNT, 0, 0) == 3);
    SendMessageW(a, WM_COMMAND, ID_EDIT_SELECT_ALL, 0);
    CHECK(SendMessageW(list, LVM_GETSELECTEDCOUNT, 0, 0) == 3);
    SendMessageW(list, WM_KEYDOWN, VK_ESCAPE, 0);
    CHECK(SendMessageW(list, LVM_GETSELECTEDCOUNT, 0, 0) == 0);
    note("PASS: File Manager navigation, long-extension listing, Select All and deselection");

    note("Opening the text fixture through the installed shell association");
    CHECK(launch(exe, L"--open", text, &opener));
    HWND notepad = wait_for_fixture_text(opener);
    CHECK(notepad);
    CHECK(WaitForSingleObject(opener.hProcess, 4000) == WAIT_OBJECT_0);
    DWORD status;
    CHECK(GetExitCodeProcess(opener.hProcess, &status) && status == 0);
    CloseHandle(opener.hThread);
    CloseHandle(opener.hProcess);
    note("PASS: an actual text document opened in a Windows app");
    CHECK(open_guest_document(unknown) == ERROR_NO_ASSOCIATION);
    note("Opening the PDF fixture without a Windows PDF reader");
    CHECK(launch(exe, L"--open", pdf, &opener));
    HWND dialog = wait_window(L"#32770", L"OBLIVION OS File Manager", opener.dwProcessId);
    CHECK(dialog && has_open_warning(dialog));
    Sleep(200);
    CHECK(save_dialog(dialog, "wfm-pdf-no-handler.bmp"));
    PostMessageW(dialog, WM_COMMAND, IDOK, 0);
    CHECK(WaitForSingleObject(opener.hProcess, 4000) == WAIT_OBJECT_0);
    CHECK(GetExitCodeProcess(opener.hProcess, &status) && status == 1);
    CloseHandle(opener.hThread);
    CloseHandle(opener.hProcess);
    CHECK(IsWindow(a) && IsWindow(notepad) && exists(pdf));
    note("PASS: representative PDF and unknown type are unsupported; file and other Windows apps survived");

    wchar_t elf[MAX_PATH];
    path(elf, src, L"renamed-blender.exe");
    unsigned char header[64] = {127, 'E', 'L', 'F', 2, 1, 1, [18] = 62};
    FILE *fixture = _wfopen(elf, L"wb");
    CHECK(fixture && fwrite(header, 1, sizeof(header), fixture) == sizeof(header));
    CHECK(fclose(fixture) == 0 && launch(exe, L"--open", elf, &opener));
    dialog = wait_window(L"#32770", L"OBLIVION OS File Manager", opener.dwProcessId);
    CHECK(dialog && linux_warning(dialog));
    Sleep(200);
    CHECK(save_dialog(dialog, "wfm-linux-elf-blocked.bmp"));
    PostMessageW(dialog, WM_COMMAND, IDOK, 0);
    CHECK(WaitForSingleObject(opener.hProcess, 4000) == WAIT_OBJECT_0);
    CHECK(GetExitCodeProcess(opener.hProcess, &status) && status == 1);
    CloseHandle(opener.hThread);
    CloseHandle(opener.hProcess);
    unsigned char actual[64];
    fixture = _wfopen(elf, L"rb");
    CHECK(fixture && fread(actual, 1, sizeof(actual), fixture) == sizeof(actual) && !memcmp(actual, header, sizeof(actual)));
    CHECK(fclose(fixture) == 0 && IsWindow(a) && IsWindow(notepad));
    DWORD_PTR reply;
    CHECK(SendMessageTimeoutW(a, WM_NULL, 0, 0, SMTO_ABORTIFHUNG, 2000, &reply));
    CHECK(SendMessageTimeoutW(notepad, WM_NULL, 0, 0, SMTO_ABORTIFHUNG, 2000, &reply));
    CHECK(DeleteFileW(elf)); // This is only the disposable test fixture.
    note("PASS: renamed Linux x86-64 ELF blocked; File Manager and independent Notepad window remained responsive");

    CHECK(launch(exe, L"", dst, &second));
    HWND b = wait_window(L"WFM-MainWnd", L"target", second.dwProcessId);
    CHECK(b && IsWindow(a));
    PostMessageW(a, WM_CLOSE, 0, 0);
    CHECK(WaitForSingleObject(first.hProcess, 5000) == WAIT_OBJECT_0 && IsWindow(b) && IsWindow(notepad));
    CloseHandle(first.hThread);
    CloseHandle(first.hProcess);
    CHECK(launch(exe, L"", src, &first));
    a = wait_window(L"WFM-MainWnd", L"source", first.dwProcessId);
    CHECK(a && IsWindow(b));
    PostMessageW(b, WM_CLOSE, 0, 0);
    CHECK(WaitForSingleObject(second.hProcess, 5000) == WAIT_OBJECT_0 && IsWindow(a));
    CloseHandle(second.hThread);
    CloseHandle(second.hProcess);
    SetForegroundWindow(a);
    Sleep(250);
    CHECK(save_dialog(a, "wfm-after-reopen.bmp"));
    PostMessageW(a, WM_CLOSE, 0, 0);
    CHECK(WaitForSingleObject(first.hProcess, 5000) == WAIT_OBJECT_0 && IsWindow(notepad));
    CloseHandle(first.hThread);
    CloseHandle(first.hProcess);
    note("PASS: repeated Explorer launches, concurrent windows and Explorer close isolated from other Windows apps");
#ifndef OBLIVION_ANDROID_GUEST
    PostMessageW(notepad, WM_CLOSE, 0, 0);
#endif
    return true;
}

static bool capture_context(void) {
    PROCESS_INFORMATION process;
    CHECK(launch(L"oblivion-wfm.exe", L"", src, &process));
    HWND frame = wait_window(L"WFM-MainWnd", L"source", process.dwProcessId);
    CHECK(frame);
    HWND list = FindWindowExW(frame, NULL, WC_LISTVIEWW, NULL);
    CHECK(list);
    SetForegroundWindow(frame);
    HWND header = (HWND)SendMessageW(list, LVM_GETHEADER, 0, 0);
    RECT box, heading;
    CHECK(GetWindowRect(list, &box) && GetWindowRect(header, &heading));
    int y = heading.bottom - box.top + 8;
    SetCursorPos(box.left + 45, box.top + y);
    PostMessageW(list, WM_RBUTTONDOWN, MK_RBUTTON, MAKELPARAM(45, y));
    PostMessageW(list, WM_RBUTTONUP, 0, MAKELPARAM(45, y));
    HWND menu = wait_window(L"#32768", NULL, process.dwProcessId);
    CHECK(menu);
    Sleep(250);
    CHECK(save_dialog(menu, "wfm-file-context.bmp"));
    note("PASS: captured the real File Manager context menu");
#ifndef OBLIVION_ANDROID_GUEST
    // This last window exists only for the popup screenshot. Normal close
    // behaviour was checked above; no simulated Escape is needed here.
    TerminateProcess(process.hProcess, 0);
#endif
    CloseHandle(process.hThread);
    CloseHandle(process.hProcess);
    return true;
}

int main(void) {
#ifdef OBLIVION_ANDROID_GUEST
    report = fopen("C:\\windows\\wfm-ops-report.txt", "wb");
    if (!report) return 2;
#endif
    HRESULT com = CoInitializeEx(NULL, COINIT_APARTMENTTHREADED);
    bool success = create_fixture() && file_ops() && conflicts_ui(L"oblivion-wfm.exe") && exercise_windows() && batch_ui(L"oblivion-wfm.exe") && capture_context();
    if (success) note("PASS: guest file management suite complete");
    if (report) fclose(report);
    if (SUCCEEDED(com)) CoUninitialize();
#ifdef OBLIVION_ANDROID_GUEST
    if (success) Sleep(90000);
#endif
    return success ? 0 : 1;
}
