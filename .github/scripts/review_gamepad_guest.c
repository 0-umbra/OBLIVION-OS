/* Windows-side acceptance probe. Only actual XInput states can complete it. */
#include <windows.h>
#include <xinput.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "review_gamepad_guest_stack.h"

typedef DWORD (WINAPI *read_pad)(DWORD, XINPUT_STATE *);
static const char *const stages[] = {"A_DOWN", "A_UP", "RIGHT", "RIGHT_CENTER", "UP", "UP_CENTER"};

int main(void) {
    FILE *log = fopen("C:\\windows\\pr9-gamepad-probe.txt", "w");
    if (!log) return 1;
    setvbuf(log, NULL, _IONBF, 0);
    fputs("START Win32 guest XInput probe\n", log);
    FILE *drive_log = fopen("C:\\windows\\pr9-guest-drive.txt", "w");
    if (drive_log) {
        char data[48] = {0};
        FILE *f = fopen("F:\\pr9-drive-sentinel.txt", "rb");
        if (f) {
            size_t n = fread(data, 1, sizeof(data), f);
            const char expected[] = "OBLIVION PR9 UI-saved F drive\n";
            if (n == sizeof(expected) - 1 && !memcmp(data, expected, n)) fputs("PASS F: guest read exact sentinel\n", drive_log);
            else fprintf(drive_log, "FAIL F: sentinel mismatch (%zu bytes)\n", n);
            fclose(f);
        } else fprintf(drive_log, "NO F: sentinel (Win32 attributes=%lu)\n", (unsigned long)GetFileAttributesA("F:\\pr9-drive-sentinel.txt"));
        fclose(drive_log);
    }
    HWND panel = CreateWindowExA(0, "STATIC", "OBLIVION guest input probe: waiting for controller", WS_OVERLAPPEDWINDOW | WS_VISIBLE,
                                 CW_USEDEFAULT, CW_USEDEFAULT, 620, 130, NULL, NULL, GetModuleHandleA(NULL), NULL);
    if (!panel) { fprintf(log, "FAIL no probe window error=%lu\n", (unsigned long)GetLastError()); fclose(log); return 3; }
    fputs("WINDOW Win32 probe window created\n", log);
    HANDLE worker = CreateThread(NULL, 0, review_input_stack, panel, 0, NULL);
    if (worker) CloseHandle(worker);
    else fputs("STACK worker unavailable\n", log);
    const char *const libraries[] = {"xinput1_3.dll", "xinput1_4.dll", "xinput9_1_0.dll"};
    HMODULE dll = NULL;
    read_pad get_state = NULL;
    for (size_t i = 0; i < sizeof(libraries)/sizeof(libraries[0]); i++) {
        dll = LoadLibraryA(libraries[i]);
        if (!dll) continue;
        get_state = (read_pad)(void *)GetProcAddress(dll, "XInputGetState");
        if (get_state) {
            fprintf(log, "DLL %s\n", libraries[i]);
            break;
        }
        FreeLibrary(dll);
    }
    if (!get_state) { fputs("FAIL no XInputGetState export\n", log); Sleep(130000); fclose(log); return 2; }
    DWORD slot = XUSER_MAX_COUNT;
    DWORD begin = GetTickCount();
    unsigned stage = 0, cycle = 0;
    BOOL reported_slots = FALSE;
    BOOL have_previous = FALSE;
    XINPUT_GAMEPAD previous = {0};
    while (GetTickCount() - begin < 120000) {
        MSG message;
        while (PeekMessageA(&message, NULL, 0, 0, PM_REMOVE)) {
            TranslateMessage(&message);
            DispatchMessageA(&message);
        }
        if (!IsWindow(panel)) break;
        XINPUT_STATE state;
        if (slot == XUSER_MAX_COUNT) {
            for (DWORD i = 0; i < XUSER_MAX_COUNT; i++) {
                if (!reported_slots) fprintf(log, "CALL XInputGetState slot=%lu\n", (unsigned long)i);
                DWORD code = get_state(i, &state);
                if (!reported_slots) {
                    fprintf(log, "XINPUT slot=%lu result=%lu\n", (unsigned long)i, (unsigned long)code);
                }
                if (code == ERROR_SUCCESS && state.Gamepad.wButtons == 0 &&
                    abs(state.Gamepad.sThumbLX) < 3000 && abs(state.Gamepad.sThumbLY) < 3000) {
                    slot = i;
                    fprintf(log, "%s slot=%lu\n", cycle ? "RECONNECTED" : "READY", (unsigned long)slot);
                    SetWindowTextA(panel, "OBLIVION guest XInput probe: neutral controller detected");
                    break;
                }
            }
            reported_slots = TRUE;
        } else if (get_state(slot, &state) == ERROR_SUCCESS) {
            XINPUT_GAMEPAD pad = state.Gamepad;
            if (!have_previous || memcmp(&pad, &previous, sizeof(pad))) {
                fprintf(log, "STATE packet=%lu buttons=%04x lx=%d ly=%d\n", (unsigned long)state.dwPacketNumber,
                        (unsigned)pad.wButtons, pad.sThumbLX, pad.sThumbLY);
                previous = pad;
                have_previous = TRUE;
            }
            BOOL centered = abs(pad.sThumbLX) < 3000 && abs(pad.sThumbLY) < 3000;
            BOOL a = (pad.wButtons & XINPUT_GAMEPAD_A) != 0;
            BOOL reached = (stage == 0 && a && centered) || (stage == 1 && !a && centered) ||
                (stage == 2 && !a && pad.sThumbLX > 16000 && abs(pad.sThumbLY) < 3000) ||
                (stage == 3 && !a && centered) || (stage == 4 && !a && pad.sThumbLY > 16000 && abs(pad.sThumbLX) < 3000) ||
                (stage == 5 && !a && centered);
            if (reached) {
                fprintf(log, "PASS %s buttons=%04x lx=%d ly=%d\n", stages[stage], (unsigned)pad.wButtons,
                        pad.sThumbLX, pad.sThumbLY);
                SetWindowTextA(panel, stages[stage]);
                if (++stage == sizeof(stages)/sizeof(stages[0])) {
                    fputs(cycle ? "PASS HOTPLUG COMPLETE\n" : "PASS COMPLETE\n", log);
                    SetWindowTextA(panel, "OBLIVION guest XInput probe: A, RIGHT, UP passed");
                    if (cycle) {
                        Sleep(5000);
                        DestroyWindow(panel);
                        fclose(log);
                        return 0;
                    }
                }
            }
        } else if (!cycle && stage == sizeof(stages)/sizeof(stages[0])) {
            fprintf(log, "DISCONNECTED slot=%lu\n", (unsigned long)slot);
            SetWindowTextA(panel, "OBLIVION guest input probe: controller disconnected");
            cycle++;
            stage = 0;
            slot = XUSER_MAX_COUNT;
            have_previous = FALSE;
        }
        Sleep(12);
    }
    fprintf(log, "FAIL stopped at %s\n", slot == XUSER_MAX_COUNT ? "neutral controller enumeration" :
            stage == sizeof(stages)/sizeof(stages[0]) ? "device removal" : stages[stage]);
    fclose(log);
    return 4;
}
