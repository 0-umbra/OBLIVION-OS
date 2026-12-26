#ifndef OBLIVION_OPEN_DOCUMENT_H
#define OBLIVION_OPEN_DOCUMENT_H
#include <windows.h>
DWORD open_guest_document(const wchar_t *path);
void show_open_error(HWND owner, const wchar_t *path, DWORD error);
BOOL start_document_worker(HWND owner, const wchar_t *path);
#endif
