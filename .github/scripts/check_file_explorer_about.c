/* Exercise the bundled WFM's actual About dialog under desktop or Android-hosted Wine. */
#define UNICODE
#define _UNICODE
#include "win_dialog_evidence.h"
#include <wchar.h>

#define ID_HELP_ABOUT 308

static HWND wait_window(const WCHAR *class_name, HANDLE process, DWORD pid) {
    for (unsigned i = 0; i < 150; ++i) {
        HWND hwnd = FindWindowW(class_name, NULL);
        DWORD owner = 0;
        if (hwnd && GetWindowThreadProcessId(hwnd, &owner) && owner == pid && IsWindowVisible(hwnd)) return hwnd;
        if (WaitForSingleObject(process, 100) == WAIT_OBJECT_0) break;
    }
    return NULL;
}

static void open_about(HWND hwnd) {
    HMENU menu = GetMenu(hwnd);
    for (int i = 0; menu && i < GetMenuItemCount(menu); ++i) {
        HMENU child = GetSubMenu(menu, i);
        if (child && GetMenuState(child, ID_HELP_ABOUT, MF_BYCOMMAND) != (UINT)-1) {
            puts("Invoking WFM's menu About command");
            PostMessageW(hwnd, WM_COMMAND, MAKEWPARAM(ID_HELP_ABOUT, 0), 0);
            return;
        }
    }
    // Bundled WFM also routes About through the window's system menu.
    puts("Invoking WFM's system-menu About command");
    PostMessageW(hwnd, WM_SYSCOMMAND, ID_HELP_ABOUT, 0);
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
    HWND window = wait_window(L"WFM-MainWnd", explorer.hProcess, explorer.dwProcessId);
    if (window) open_about(window);
    HWND dialog = window ? wait_window(L"#32770", explorer.hProcess, explorer.dwProcessId) : NULL;
    if (!dialog) {
        DWORD status = 0;
        GetExitCodeProcess(explorer.hProcess, &status);
        fprintf(stderr, "Did not open the real WFM About dialog (main window: %s; process status %#lx)\n",
                window ? "present" : "missing", status);
    }
    else {
#ifdef OBLIVION_ANDROID_GUEST
        FILE *evidence = fopen("C:\\windows\\wfm-about-controls.txt", "wb");
#endif
        const WCHAR *expected[] = {L"OBLIVION OS File Manager", L"Version 1.0", L"OBLIVION OS integration by 0_umbra"};
        result = 0;
        for (int i = 0; i < 3; ++i) {
            WCHAR actual[128] = {0};
            HWND control = GetDlgItem(dialog, 109 + i);
            LRESULT length = control ? SendMessageW(control, WM_GETTEXT, 128, (LPARAM)actual) : 0;
            if (length <= 0 || wcscmp(actual, expected[i]) || !IsWindowVisible(control)) {
                fprintf(stderr, "Unexpected About control %d: %ls\n", 109 + i, actual);
                result = 1;
            } else {
                printf("Visible About control %d: %ls\n", 109 + i, actual);
#ifdef OBLIVION_ANDROID_GUEST
                if (evidence) fprintf(evidence, "Visible About control %d: %ls\n", 109 + i, actual);
#endif
            }
        }
#ifdef OBLIVION_ANDROID_GUEST
        if (!evidence || fclose(evidence) != 0) result = 1;
        // Leave the actual WFM dialog open for Android screencap. No other
        // Windows app or resource mock is used to draw the dialog.
        if (!result) WaitForSingleObject(explorer.hProcess, 90000);
#else
        Sleep(200);
        if (!save_dialog(dialog, "file-manager-about-desktop-wine.bmp")) {
            fputs("Could not capture the actual About window\n", stderr);
            result = 1;
        }
#endif
        PostMessageW(dialog, WM_COMMAND, IDOK, 0);
    }
    TerminateProcess(explorer.hProcess, 0);
    CloseHandle(explorer.hThread);
    CloseHandle(explorer.hProcess);
    return result;
}
