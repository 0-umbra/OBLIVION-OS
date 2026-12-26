/* Real Win32 EDIT and an independent heartbeat. Only records test-window input. */
#include <windows.h>
#include <stdio.h>
#include <wchar.h>

static FILE *report;
static HWND field;
static WNDPROC original;
static unsigned tick;

static LRESULT CALLBACK edit(HWND window, UINT message, WPARAM w, LPARAM l) {
    if (message == WM_SETFOCUS) fputs("FOCUS edit\n", report);
    if (message == WM_LBUTTONDOWN) fprintf(report, "CLICK %u %u\n", LOWORD(l), HIWORD(l));
    if (message == WM_MOUSEMOVE) fprintf(report, "MOUSE %u %u\n", LOWORD(l), HIWORD(l));
    LRESULT result = CallWindowProcW(original, window, message, w, l);
    if (message == WM_CHAR) {
        wchar_t text[128];
        GetWindowTextW(window, text, 128);
        fprintf(report, "CHAR %u TEXT %ls\n", (unsigned)w, text);
    }
    return result;
}

static LRESULT CALLBACK parent(HWND window, UINT message, WPARAM w, LPARAM l) {
    if (message == WM_TIMER) {
        fprintf(report, "TICK %u PID %lu\n", ++tick, (unsigned long)GetCurrentProcessId());
        RECT square = {8, 8, 180, 180};
        InvalidateRect(window, &square, FALSE);
        return 0;
    }
    if (message == WM_PAINT) {
        PAINTSTRUCT paint;
        HDC dc = BeginPaint(window, &paint);
        RECT square = {8, 8, 180, 180};
        HBRUSH color = CreateSolidBrush(tick % 2 ? RGB(32, 145, 211) : RGB(230, 139, 35));
        FillRect(dc, &square, color);
        DeleteObject(color);
        EndPaint(window, &paint);
        return 0;
    }
    if (message == WM_DESTROY) { PostQuitMessage(0); return 0; }
    return DefWindowProcW(window, message, w, l);
}

int main(void) {
    report = fopen("C:\\windows\\pr9-input-session.txt", "w");
    if (report == NULL) return 2;
    setvbuf(report, NULL, _IONBF, 0);
    HINSTANCE instance = GetModuleHandleW(NULL);
    WNDCLASSW wc = {.lpfnWndProc=parent, .hInstance=instance, .lpszClassName=L"PR9InputSession",
                    .hbrBackground=(HBRUSH)(COLOR_WINDOW + 1)};
    if (!RegisterClassW(&wc)) return 3;
    HWND window = CreateWindowExW(0, wc.lpszClassName, L"PR9 Win32 Edit and session probe", WS_POPUP | WS_VISIBLE,
        0, 0, GetSystemMetrics(SM_CXSCREEN), GetSystemMetrics(SM_CYSCREEN), NULL, NULL, instance, NULL);
    if (!window) return 4;
    field = CreateWindowExW(WS_EX_CLIENTEDGE, L"EDIT", L"", WS_VISIBLE | WS_CHILD | ES_MULTILINE | ES_WANTRETURN,
        215, 90, GetSystemMetrics(SM_CXSCREEN)-320, 200, window, NULL, instance, NULL);
    if (!field) return 5;
    original = (WNDPROC)SetWindowLongPtrW(field, GWLP_WNDPROC, (LONG_PTR)edit);
    SetForegroundWindow(window);
    SetFocus(field);
    SetTimer(window, 1, 1000, NULL);
    MSG msg;
    while (GetMessageW(&msg, NULL, 0, 0) > 0) { TranslateMessage(&msg); DispatchMessageW(&msg); }
    fclose(report);
    return 0;
}
