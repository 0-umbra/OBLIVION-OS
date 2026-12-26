#ifndef OBLIVION_SAFE_OPS_H
#define OBLIVION_SAFE_OPS_H
#include <windows.h>
#include <stdbool.h>

/* File errors are returned as Win32 codes. Directory replacements are never merged. */
bool safe_leaf_name(const wchar_t *name);
DWORD transfer_item(const wchar_t *source, const wchar_t *destination, bool move, bool replace,
                    const volatile LONG *cancel);
DWORD remove_item(const wchar_t *path, const volatile LONG *cancel);
#endif
