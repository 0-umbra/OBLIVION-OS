/* Exercise the bundled WFM's real Help > About dialog under Wine. */
#define UNICODE
#define _UNICODE
#include <windows.h>
#include <stdio.h>
#include <wchar.h>

static HWND wait_dialog(void) {
    for (unsigned i = 0; i < 100; ++i) {
        HWND dialog = FindWindowW(L"#32770", L"About");
        if (dialog && IsWindowVisible(dialog)) return dialog;
        Sleep(100);
    }
    return NULL;
}

static BOOL CALLBACK find_main(HWND hwnd, LPARAM arg) {
    DWORD owner;
    GetWindowThreadProcessId(hwnd, &owner);
    if (owner != *(DWORD *)arg || !GetMenu(hwnd) || !IsWindowVisible(hwnd)) return TRUE;
    /* Locate and invoke the actual Help > About item; not an external About app. */
    HMENU menu = GetMenu(hwnd);
    for (int i = 0; i < GetMenuItemCount(menu); ++i) {
        HMENU child = GetSubMenu(menu, i);
        if (!child) continue;
        for (int j = 0; j < GetMenuItemCount(child); ++j) {
            WCHAR label[64];
            unsigned id = GetMenuItemID(child, j);
            if (id != (unsigned)-1 && GetMenuStringW(child, j, label, 64, MF_BYPOSITION) &&
                (!wcscmp(label, L"About") || !wcscmp(label, L"&About"))) {
                PostMessageW(hwnd, WM_COMMAND, MAKEWPARAM(id, 0), 0);
                return FALSE;
            }
        }
    }
    return TRUE;
}

int main(void) {
    STARTUPINFOW startup = { .cb = sizeof(startup) };
    PROCESS_INFORMATION explorer;
    WCHAR cmd[] = L"wfm.exe";
    if (!CreateProcessW(L"wfm.exe", cmd, NULL, NULL, FALSE, 0, NULL, NULL, &startup, &explorer)) {
        fprintf(stderr, "Could not start WFM: %lu\n", GetLastError());
        return 1;
    }
    int result = 1;
    for (unsigned i = 0; i < 100 && EnumWindows(find_main, (LPARAM)&explorer.dwProcessId); ++i) Sleep(100);
    HWND dialog = wait_dialog();
    if (!dialog) fprintf(stderr, "Did not open the real WFM About dialog\n");
    else {
        const WCHAR *expected[] = {L"OBLIVION OS File Manager", L"Version 1.0", L"OBLIVION OS integration by 0_umbra"};
        result = 0;
        for (int i = 0; i < 3; ++i) {
            WCHAR actual[128] = {0};
            HWND control = GetDlgItem(dialog, 109 + i);
            LRESULT length = control ? SendMessageW(control, WM_GETTEXT, 128, (LPARAM)actual) : 0;
            if (length <= 0 || wcscmp(actual, expected[i]) || !IsWindowVisible(control)) {
                fprintf(stderr, "Unexpected About control %d: %ls\n", 109 + i, actual);
                result = 1;
            } else printf("Visible About control %d: %ls\n", 109 + i, actual);
        }
        PostMessageW(dialog, WM_COMMAND, IDOK, 0);
    }
    TerminateProcess(explorer.hProcess, 0);
    CloseHandle(explorer.hThread);
    CloseHandle(explorer.hProcess);
    return result;
}
