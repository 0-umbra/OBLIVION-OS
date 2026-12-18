/* Open the optional upstream setup prompt and cancel without downloading. */
#define UNICODE
#define _UNICODE
#include <wchar.h>
#include "win_dialog_evidence.h"

struct prompt {
    BOOL asks_to_download;
    HWND cancel_button;
};

static BOOL CALLBACK read_control(HWND hwnd, LPARAM arg) {
    struct prompt *prompt = (struct prompt *)arg;
    WCHAR text[512] = {0};
    if (IsWindowVisible(hwnd) && SendMessageW(hwnd, WM_GETTEXT, 512, (LPARAM)text)) {
        printf("Visible control: %ls\n", text);
        if (wcsstr(text, L"Winlator will automatically download") && wcsstr(text, L"Steam (Legacy)")) {
            prompt->asks_to_download = TRUE;
        }
        if (wcscmp(text, L"Cancel") == 0) prompt->cancel_button = hwnd;
    }
    return TRUE;
}

int wmain(int argc, WCHAR **argv) {
    if (argc != 2) return 2;
    WCHAR command[512];
    if (swprintf(command, 512, L"winaddons.exe %ls", argv[1]) < 0) return 2;
    STARTUPINFOW startup = { .cb = sizeof(startup) };
    PROCESS_INFORMATION child;
    if (!CreateProcessW(L"winaddons.exe", command, NULL, NULL, FALSE, 0, NULL, NULL, &startup, &child)) {
        fprintf(stderr, "Could not start Add-on Setup: %lu\n", GetLastError());
        return 1;
    }
    int result = 1;
    for (int i = 0; i < 150; ++i) {
        HWND hwnd = FindWindowW(L"#32770", L"Winlator Addon Setup");
        DWORD owner = 0;
        if (hwnd && GetWindowThreadProcessId(hwnd, &owner) && owner == child.dwProcessId && IsWindowVisible(hwnd)) {
            struct prompt prompt = {0};
            EnumChildWindows(hwnd, read_control, (LPARAM)&prompt);
            if (prompt.asks_to_download && prompt.cancel_button) {
                Sleep(200);
                if (save_dialog(hwnd, "addon-setup-prompt.bmp")) {
                    PostMessageW(prompt.cancel_button, BM_CLICK, 0, 0);
                    if (WaitForSingleObject(child.hProcess, 5000) == WAIT_OBJECT_0) {
                        puts("Verified Winlator branding in the optional pre-install confirmation; cancelled setup.");
                        result = 0;
                    }
                }
            }
            break;
        }
        if (WaitForSingleObject(child.hProcess, 100) == WAIT_OBJECT_0) break;
    }
    if (result) {
        fprintf(stderr, "Could not capture and cancel the expected upstream setup prompt.\n");
        TerminateProcess(child.hProcess, 1);
    }
    CloseHandle(child.hThread);
    CloseHandle(child.hProcess);
    return result;
}
