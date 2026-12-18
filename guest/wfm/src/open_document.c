#include "open_document.h"
#include <shellapi.h>
#include <shlwapi.h>
#include <wchar.h>

DWORD open_guest_document(const wchar_t *path) {
    DWORD attrs = GetFileAttributesW(path);
    if (attrs == INVALID_FILE_ATTRIBUTES) return GetLastError();
    if (attrs & FILE_ATTRIBUTE_DIRECTORY) return ERROR_DIRECTORY;
    const wchar_t *ext = PathFindExtensionW(path);
    if (_wcsicmp(ext, L".exe") && _wcsicmp(ext, L".com") && _wcsicmp(ext, L".lnk") &&
        _wcsicmp(ext, L".bat") && _wcsicmp(ext, L".cmd")) {
        wchar_t program[MAX_PATH];
        DWORD length = MAX_PATH;
        if (!*ext || FAILED(AssocQueryStringW(ASSOCF_INIT_IGNOREUNKNOWN, ASSOCSTR_EXECUTABLE,
                                                ext, L"open", program, &length)) ||
            !_wcsicmp(PathFindFileNameW(program), L"winebrowser.exe")) return ERROR_NO_ASSOCIATION;
    }
    wchar_t dir[MAX_PATH];
    DWORD length = GetFullPathNameW(path, MAX_PATH, dir, NULL);
    if (!length || length >= MAX_PATH || !PathRemoveFileSpecW(dir)) return ERROR_BAD_PATHNAME;
    SHELLEXECUTEINFOW open = {0};
    open.cbSize = sizeof(open);
    open.fMask = SEE_MASK_FLAG_NO_UI | SEE_MASK_NOASYNC;
    open.lpFile = path;
    open.lpVerb = L"open";
    open.lpDirectory = dir;
    open.nShow = SW_SHOWNORMAL;
    SetLastError(ERROR_SUCCESS);
    if (ShellExecuteExW(&open)) return ERROR_SUCCESS;
    DWORD error = GetLastError();
    INT_PTR shell_error = (INT_PTR)open.hInstApp;
    if (shell_error == SE_ERR_NOASSOC || shell_error == SE_ERR_ASSOCINCOMPLETE) return ERROR_NO_ASSOCIATION;
    return error ? error : ERROR_OPEN_FAILED;
}

void show_open_error(HWND owner, const wchar_t *path, DWORD error) {
    wchar_t message[480];
    const wchar_t *name = PathFindFileNameW(path);
    if (error == ERROR_NO_ASSOCIATION) {
        swprintf(message, 480, L"No Windows app is associated with \"%.200ls\". Install a Windows app that can open this file type, then set it as the default in this container.", name);
    } else {
        swprintf(message, 480, L"Windows could not open \"%.200ls\" (error %lu). Check that the file and its associated Windows app still exist.", name, error);
    }
    MessageBoxW(owner, message, L"OBLIVION OS File Manager", MB_OK | MB_ICONWARNING);
}

BOOL start_document_worker(HWND owner, const wchar_t *path) {
    wchar_t executable[MAX_PATH], command[2 * MAX_PATH + 32];
    DWORD length = GetModuleFileNameW(NULL, executable, MAX_PATH);
    if (!length || length >= MAX_PATH || wcschr(path, L'"') ||
        swprintf(command, sizeof(command) / sizeof(*command), L"\"%ls\" --open \"%ls\"", executable, path) < 0) {
        show_open_error(owner, path, ERROR_BAD_PATHNAME);
        return FALSE;
    }
    STARTUPINFOW startup = {.cb = sizeof(startup)};
    PROCESS_INFORMATION info;
    if (!CreateProcessW(executable, command, NULL, NULL, FALSE, 0, NULL, NULL, &startup, &info)) {
        show_open_error(owner, path, GetLastError());
        return FALSE;
    }
    CloseHandle(info.hProcess);
    CloseHandle(info.hThread);
    return TRUE;
}
