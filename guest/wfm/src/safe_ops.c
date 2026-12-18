/* Staged, non-merging transfers for the Windows guest. */
#include "safe_ops.h"
#include <wchar.h>

bool safe_leaf_name(const wchar_t *name) {
    size_t n = wcslen(name);
    if (!n || n > 255 || name[n - 1] == L'.' || name[n - 1] == L' ') return false;
    for (size_t i = 0; i < n; ++i) {
        if (name[i] < 32 || wcschr(L"\\/:*?\"<>|", name[i])) return false;
    }
    size_t stem = wcscspn(name, L".");
    while (stem && name[stem - 1] == L' ') --stem;
    if ((stem == 3 && (!_wcsnicmp(name, L"CON", 3) || !_wcsnicmp(name, L"PRN", 3) ||
                       !_wcsnicmp(name, L"AUX", 3) || !_wcsnicmp(name, L"NUL", 3))) ||
        (stem == 4 && (!_wcsnicmp(name, L"COM", 3) || !_wcsnicmp(name, L"LPT", 3)) &&
         wcschr(L"123456789\u00b9\u00b2\u00b3", name[3]))) return false;
    return true;
}

static bool join(const wchar_t *parent, const wchar_t *name, wchar_t *out) {
    size_t n = wcslen(parent), m = wcslen(name);
    bool separator = n && parent[n - 1] != L'\\';
    if (!n || n + separator + m >= MAX_PATH) return false;
    wmemcpy(out, parent, n);
    if (separator) out[n++] = L'\\';
    wmemcpy(out + n, name, m + 1);
    return true;
}

static bool stopped(const volatile LONG *cancel) {
    return cancel && InterlockedCompareExchange((volatile LONG *)cancel, 0, 0);
}

static DWORD visit(const wchar_t *source, const wchar_t *destination, const volatile LONG *cancel, int depth);

static DWORD visit_children(const wchar_t *source, const wchar_t *destination,
                            const volatile LONG *cancel, int depth) {
    wchar_t search[MAX_PATH];
    if (!join(source, L"*", search)) return ERROR_FILENAME_EXCED_RANGE;
    WIN32_FIND_DATAW data;
    HANDLE files = FindFirstFileW(search, &data);
    if (files == INVALID_HANDLE_VALUE) {
        DWORD error = GetLastError();
        return error == ERROR_FILE_NOT_FOUND ? ERROR_SUCCESS : error;
    }
    DWORD error = ERROR_SUCCESS;
    do {
        if (!wcscmp(data.cFileName, L".") || !wcscmp(data.cFileName, L"..")) continue;
        wchar_t from[MAX_PATH], to[MAX_PATH];
        if (!join(source, data.cFileName, from) || (destination && !join(destination, data.cFileName, to))) {
            error = ERROR_FILENAME_EXCED_RANGE;
            break;
        }
        error = visit(from, destination ? to : NULL, cancel, depth + 1);
    } while (!error && FindNextFileW(files, &data));
    if (!error && GetLastError() != ERROR_NO_MORE_FILES) error = GetLastError();
    FindClose(files);
    return error;
}

static DWORD CALLBACK copy_progress(LARGE_INTEGER total, LARGE_INTEGER done, LARGE_INTEGER size,
    LARGE_INTEGER transferred, DWORD stream, DWORD reason, HANDLE from, HANDLE to, LPVOID cancel) {
    (void)total; (void)done; (void)size; (void)transferred; (void)stream; (void)reason; (void)from; (void)to;
    return stopped(cancel) ? PROGRESS_CANCEL : PROGRESS_CONTINUE;
}

static DWORD visit(const wchar_t *source, const wchar_t *destination, const volatile LONG *cancel, int depth) {
    if (stopped(cancel)) return ERROR_CANCELLED;
    if (depth >= 64) return ERROR_DIRECTORY;
    DWORD attrs = GetFileAttributesW(source);
    if (attrs == INVALID_FILE_ATTRIBUTES) return GetLastError();
    bool directory = (attrs & FILE_ATTRIBUTE_DIRECTORY) != 0;
    if (attrs & FILE_ATTRIBUTE_REPARSE_POINT) {
        if (destination) return ERROR_NOT_SUPPORTED;
        /* Delete links themselves, never their target. */
        return (directory ? RemoveDirectoryW(source) : DeleteFileW(source)) ? ERROR_SUCCESS : GetLastError();
    }
    if (!directory) {
        if (destination) {
            return CopyFileExW(source, destination, copy_progress, (LPVOID)cancel, NULL, COPY_FILE_FAIL_IF_EXISTS)
                ? ERROR_SUCCESS : GetLastError();
        }
        return DeleteFileW(source) ? ERROR_SUCCESS : GetLastError();
    }
    if (destination && !CreateDirectoryW(destination, NULL)) return GetLastError();
    DWORD error = visit_children(source, destination, cancel, depth);
    if (error || destination) return error;
    return RemoveDirectoryW(source) ? ERROR_SUCCESS : GetLastError();
}

DWORD remove_item(const wchar_t *path, const volatile LONG *cancel) {
    size_t n = wcslen(path);
    if (n < 4 || path[1] != L':' || path[2] != L'\\' || path[n - 1] == L'\\') return ERROR_ACCESS_DENIED;
    return visit(path, NULL, cancel, 0);
}

static HANDLE open_identity(const wchar_t *path) {
    return CreateFileW(path, 0, FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE,
                       NULL, OPEN_EXISTING, FILE_FLAG_BACKUP_SEMANTICS, NULL);
}

static DWORD check_target(const wchar_t *source, const wchar_t *target, bool directory) {
    wchar_t src[MAX_PATH], dst[MAX_PATH];
    DWORD src_len = GetFullPathNameW(source, MAX_PATH, src, NULL);
    DWORD dst_len = GetFullPathNameW(target, MAX_PATH, dst, NULL);
    if (!src_len || !dst_len || src_len >= MAX_PATH || dst_len >= MAX_PATH) return ERROR_BAD_PATHNAME;
    if (!_wcsicmp(src, dst) || (directory && !_wcsnicmp(src, dst, src_len) && dst[src_len] == L'\\'))
        return ERROR_INVALID_PARAMETER;

    /* Drive aliases and mapped folders can point at the same objects. Compare
       file identities as well as textual paths before creating the staging dir. */
    BY_HANDLE_FILE_INFORMATION first, other;
    HANDLE handle = open_identity(src);
    if (handle == INVALID_HANDLE_VALUE) return GetLastError();
    BOOL ok = GetFileInformationByHandle(handle, &first);
    CloseHandle(handle);
    if (!ok) return ERROR_ACCESS_DENIED;
    for (;;) {
        handle = open_identity(dst);
        if (handle != INVALID_HANDLE_VALUE) {
            ok = GetFileInformationByHandle(handle, &other);
            CloseHandle(handle);
            if (!ok) return ERROR_ACCESS_DENIED;
            if (first.dwVolumeSerialNumber == other.dwVolumeSerialNumber &&
                first.nFileIndexHigh == other.nFileIndexHigh && first.nFileIndexLow == other.nFileIndexLow)
                return ERROR_INVALID_PARAMETER;
        }
        if (!directory || wcslen(dst) <= 3) break;
        wchar_t *slash = wcsrchr(dst, L'\\');
        if (!slash) break;
        slash[slash == dst + 2 ? 1 : 0] = 0;
    }
    return ERROR_SUCCESS;
}

DWORD transfer_item(const wchar_t *source, const wchar_t *target, bool move, bool replace,
                    const volatile LONG *cancel) {
    if (stopped(cancel)) return ERROR_CANCELLED;
    DWORD attributes = GetFileAttributesW(source);
    if (attributes == INVALID_FILE_ATTRIBUTES) return GetLastError();
    if (attributes & FILE_ATTRIBUTE_REPARSE_POINT) return ERROR_NOT_SUPPORTED;
    bool directory = (attributes & FILE_ATTRIBUTE_DIRECTORY) != 0;
    DWORD error = check_target(source, target, directory);
    if (error) return error;
    DWORD target_attrs = GetFileAttributesW(target);
    if (target_attrs != INVALID_FILE_ATTRIBUTES &&
        (!replace || directory || (target_attrs & (FILE_ATTRIBUTE_DIRECTORY | FILE_ATTRIBUTE_REPARSE_POINT))))
        return ERROR_ALREADY_EXISTS;
    DWORD flags = replace ? MOVEFILE_REPLACE_EXISTING : 0;
    if (move) {
        if (MoveFileExW(source, target, flags)) return ERROR_SUCCESS;
        error = GetLastError();
        if (error != ERROR_NOT_SAME_DEVICE) return error;
    }

    wchar_t parent[MAX_PATH], stage[MAX_PATH], tmp[MAX_PATH];
    size_t n = wcslen(target);
    if (n >= MAX_PATH) return ERROR_FILENAME_EXCED_RANGE;
    wcscpy(parent, target);
    wchar_t *separator = wcsrchr(parent, L'\\');
    if (!separator) return ERROR_BAD_PATHNAME;
    separator[1] = 0;
    static volatile LONG serial;
    wchar_t leaf[48];
    for (int attempt = 0; attempt < 8; ++attempt) {
        swprintf(leaf, 48, L".oblivion-%lx-%lx.tmp", GetCurrentProcessId(), InterlockedIncrement(&serial));
        if (!join(parent, leaf, stage) || !join(stage, L"item", tmp)) return ERROR_FILENAME_EXCED_RANGE;
        if (CreateDirectoryW(stage, NULL)) { error = ERROR_SUCCESS; break; }
        error = GetLastError();
        if (error != ERROR_ALREADY_EXISTS) return error;
    }
    if (error) return error;
    error = visit(source, tmp, cancel, 0);
    if (!error && stopped(cancel)) error = ERROR_CANCELLED;
    if (!error && !MoveFileExW(tmp, target, flags)) error = GetLastError();
    if (error) {
        /* Only our private staging tree is removed on failure. */
        visit(tmp, NULL, NULL, 0);
    } else if (move) {
        /* The destination is complete and committed before attempting deletion. */
        error = visit(source, NULL, NULL, 0);
    }
    RemoveDirectoryW(stage);
    return error;
}
