/* Capture the actual on-screen Wine dialog, not resource text or a mock. */
#ifndef WIN_DIALOG_EVIDENCE_H
#define WIN_DIALOG_EVIDENCE_H
#include <windows.h>
#include <stdio.h>
#include <stdlib.h>

static inline BOOL save_dialog(HWND window, const char *path) {
    RECT rect;
    if (!GetWindowRect(window, &rect)) return FALSE;
    int width = rect.right - rect.left, height = rect.bottom - rect.top;
    if (width <= 0 || height <= 0 || width > 4096 || height > 4096) return FALSE;
    DWORD size = (DWORD)width * height * 4;
    BITMAPINFO info = {0};
    info.bmiHeader.biSize = sizeof(BITMAPINFOHEADER);
    info.bmiHeader.biWidth = width;
    info.bmiHeader.biHeight = -height;
    info.bmiHeader.biPlanes = 1;
    info.bmiHeader.biBitCount = 32;
    HDC screen = GetDC(NULL);
    if (!screen) return FALSE;
    HDC target = CreateCompatibleDC(screen);
    void *pixels = NULL;
    HBITMAP bitmap = CreateDIBSection(screen, &info, DIB_RGB_COLORS, &pixels, NULL, 0);
    BOOL saved = FALSE;
    if (target && bitmap && pixels) {
        HGDIOBJ old = SelectObject(target, bitmap);
        if (BitBlt(target, 0, 0, width, height, screen, rect.left, rect.top, SRCCOPY | CAPTUREBLT)) {
            GdiFlush();
            FILE *file = fopen(path, "wb");
            if (file) {
                BITMAPFILEHEADER header = {0};
                header.bfType = 0x4d42;
                header.bfOffBits = sizeof(header) + sizeof(info.bmiHeader);
                header.bfSize = header.bfOffBits + size;
                saved = fwrite(&header, sizeof(header), 1, file) == 1 &&
                        fwrite(&info.bmiHeader, sizeof(info.bmiHeader), 1, file) == 1 &&
                        fwrite(pixels, size, 1, file) == 1;
                if (fclose(file) != 0) saved = FALSE;
            }
        }
        SelectObject(target, old);
    }
    if (bitmap) DeleteObject(bitmap);
    if (target) DeleteDC(target);
    ReleaseDC(NULL, screen);
    return saved;
}
#endif
