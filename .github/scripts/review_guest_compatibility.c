/* Report actual guest DPI and native window keyboard/mouse messages. */
#include <windows.h>
#include <stdio.h>

static FILE *report;

static LRESULT CALLBACK dispatch(HWND window, UINT msg, WPARAM key, LPARAM coords)
{
    if (msg == WM_KEYDOWN || msg == WM_KEYUP)
        fprintf(report, "KEY %s vk=%lu\n", msg == WM_KEYDOWN ? "DOWN" : "UP", (unsigned long) key);
    if (msg == WM_CHAR) fprintf(report, "CHAR code=%lu\n", (unsigned long)key);
    if (msg == WM_LBUTTONDOWN || msg == WM_LBUTTONUP)
        fprintf(report, "MOUSE %s x=%d y=%d\n", msg == WM_LBUTTONDOWN ? "DOWN" : "UP",
                (int)(short)LOWORD(coords), (int)(short)HIWORD(coords));
    return DefWindowProcA(window, msg, key, coords);
}

int main(void)
{
    report = fopen("C:\\windows\\pr9-guest-compatibility.txt", "w");
    if (!report) return 2;
    setvbuf(report, NULL, _IONBF, 0);
    SetProcessDPIAware();
    HINSTANCE instance = GetModuleHandleA(NULL);
    WNDCLASSA cls = {.lpfnWndProc = dispatch, .hInstance = instance, .lpszClassName = "PR9CompatProbe",
                    .hCursor = LoadCursorA(NULL, IDC_ARROW), .hbrBackground = (HBRUSH)(COLOR_WINDOW + 1)};
    if (!RegisterClassA(&cls)) return 3;
    HWND window = CreateWindowExA(0, cls.lpszClassName, "OBLIVION guest DPI, cursor and keyboard probe",
        WS_POPUP | WS_VISIBLE, 0, 0, GetSystemMetrics(SM_CXSCREEN), GetSystemMetrics(SM_CYSCREEN),
        NULL, NULL, instance, NULL);
    if (!window) return 4;
    HDC dc = GetDC(window);
    if (!dc) return 5;
    fprintf(report, "WINDOW DPI x=%d y=%d\n", GetDeviceCaps(dc, LOGPIXELSX), GetDeviceCaps(dc, LOGPIXELSY));
    ReleaseDC(window, dc);
    SetWindowPos(window, HWND_TOP, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_SHOWWINDOW);
    SetForegroundWindow(window);
    SetFocus(window);
    DWORD begin = GetTickCount();
    while (IsWindow(window) && GetTickCount() - begin < 100000) {
        MSG message;
        while (PeekMessageA(&message, NULL, 0, 0, PM_REMOVE)) {
            TranslateMessage(&message);
            DispatchMessageA(&message);
        }
        Sleep(12);
    }
    fclose(report);
    return 0;
}
