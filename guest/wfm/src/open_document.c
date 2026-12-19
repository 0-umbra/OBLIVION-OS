#include "open_document.h"
#include <shellapi.h>
#include <shobjidl.h>
#include <shlwapi.h>
#include <wchar.h>

#include "launch_format.h"
#include <stdio.h>

/* Private result identifiers; Win32 errors stay available for genuine shell failures. */
#define OPEN_FORMAT_BLOCKED ((DWORD)0x20000001)

static size_t read_file(void *file, uint32_t offset, void *buffer, size_t length) {
    return fseek(file, offset, SEEK_SET) ? 0 : fread(buffer, 1, length, file);
}

static LaunchFormat probe(const wchar_t *path) {
    FILE *file = _wfopen(path, L"rb");
    if (!file) return (LaunchFormat){LAUNCH_INVALID, 0, 0};
    LaunchFormat format = inspect_launch_format(read_file, file);
    if (ferror(file)) format = (LaunchFormat){LAUNCH_INVALID, 0, 0};
    fclose(file);
    return format;
}

static int zip_document(const wchar_t *ext) {
    static const wchar_t *const known[] = {L".docx", L".docm", L".xlsx", L".xlsm", L".pptx", L".pptm",
        L".odt", L".ods", L".odp", L".epub", L".xps", L".oxps"};
    for (size_t i = 0; i < sizeof(known) / sizeof(*known); i++) if (!_wcsicmp(ext, known[i])) return 1;
    return 0;
}

static const wchar_t *architecture(LaunchFormat format) {
    unsigned id = format.machine;
    if (format.kind == LAUNCH_ELF) {
        switch (id) { case 3: return L"x86"; case 40: return L"ARM"; case 62: return L"x86-64";
            case 183: return L"ARM64"; case 243: return L"RISC-V"; default: return L"unknown architecture"; }
    }
    switch (id) { case 0x14c: return L"x86"; case 0x8664: return L"x64"; case 0xaa64: return L"ARM64";
        case 0xa641: return L"ARM64EC"; case 0xa64e: return L"ARM64X"; case 0x1c4: return L"ARM";
        default: return L"unknown architecture"; }
}

/* Check a shortcut's stored filesystem target without invoking shell resolution or search. */
static int shortcut_target(const wchar_t *path, wchar_t target[MAX_PATH]) {
    static const CLSID clsid = {0x00021401,0,0,{0xc0,0,0,0,0,0,0,0x46}};
    static const IID shell_iid = {0x000214f9,0,0,{0xc0,0,0,0,0,0,0,0x46}};
    static const IID persist_iid = {0x0000010b,0,0,{0xc0,0,0,0,0,0,0,0x46}};
    HRESULT init = CoInitializeEx(NULL, COINIT_APARTMENTTHREADED);
    if (FAILED(init) && init != RPC_E_CHANGED_MODE) return 0;
    IShellLinkW *link = NULL;
    IPersistFile *file = NULL;
    int success = 0;
    if (SUCCEEDED(CoCreateInstance(&clsid, NULL, CLSCTX_INPROC_SERVER, &shell_iid, (void **)&link))) {
        if (SUCCEEDED(link->lpVtbl->QueryInterface(link, &persist_iid, (void **)&file))) {
            if (SUCCEEDED(file->lpVtbl->Load(file, path, STGM_READ))) {
                wchar_t stored[MAX_PATH];
                if (link->lpVtbl->GetPath(link, stored, MAX_PATH, NULL, SLGP_RAWPATH) == S_OK) {
                    DWORD len = ExpandEnvironmentStringsW(stored, target, MAX_PATH);
                    success = len > 1 && len <= MAX_PATH && !PathIsRelativeW(target);
                }
            }
            file->lpVtbl->Release(file);
        }
        link->lpVtbl->Release(link);
    }
    if (SUCCEEDED(init)) CoUninitialize();
    return success;
}

static int blocked(LaunchFormat format, const wchar_t *ext) {
    int script = !_wcsicmp(ext, L".bat") || !_wcsicmp(ext, L".cmd");
    if (format.kind == LAUNCH_PE) return !format.runnable;
    if (format.kind == LAUNCH_LINK) return _wcsicmp(ext, L".lnk") != 0;
    return format.kind == LAUNCH_ELF || format.kind == LAUNCH_INVALID || format.kind == LAUNCH_XZ ||
           format.kind == LAUNCH_TAR || format.kind == LAUNCH_GZIP ||
           (format.kind == LAUNCH_ZIP && !zip_document(ext)) || !_wcsicmp(ext, L".exe") ||
           !_wcsicmp(ext, L".com") || !_wcsicmp(ext, L".lnk") ||
           (!_wcsicmp(ext, L".msi") && format.kind != LAUNCH_COMPOUND) ||
           (script && format.kind != LAUNCH_DOCUMENT);
}

static LaunchFormat inspect_open(const wchar_t *path) {
    LaunchFormat format = probe(path);
    if (format.kind != LAUNCH_LINK || _wcsicmp(PathFindExtensionW(path), L".lnk")) return format;
    wchar_t target[MAX_PATH];
    if (shortcut_target(path, target)) {
        DWORD attrs = GetFileAttributesW(target);
        if (attrs != INVALID_FILE_ATTRIBUTES && (attrs & FILE_ATTRIBUTE_DIRECTORY)) return format;
        LaunchFormat next = probe(target);
        if (next.kind != LAUNCH_LINK && !blocked(next, PathFindExtensionW(target))) return format;
        // Do not offer to extract a shortcut rather than the archive it points at.
        if (next.kind == LAUNCH_ELF || next.kind == LAUNCH_PE) return next;
    }
    return (LaunchFormat){LAUNCH_INVALID, 0, 0};
}

DWORD open_guest_document(const wchar_t *path) {
    DWORD attrs = GetFileAttributesW(path);
    if (attrs == INVALID_FILE_ATTRIBUTES) return GetLastError();
    if (attrs & FILE_ATTRIBUTE_DIRECTORY) return ERROR_DIRECTORY;
    const wchar_t *ext = PathFindExtensionW(path);
    LaunchFormat format = inspect_open(path);
    int script = !_wcsicmp(ext, L".bat") || !_wcsicmp(ext, L".cmd");
    int link = format.kind == LAUNCH_LINK;
    if (blocked(format, ext)) return OPEN_FORMAT_BLOCKED;
    if (format.kind != LAUNCH_PE && !script && !link) {
        wchar_t program[MAX_PATH];
        DWORD length = MAX_PATH;
        if (!*ext || FAILED(AssocQueryStringW(ASSOCF_INIT_IGNOREUNKNOWN, ASSOCSTR_EXECUTABLE,
                                                ext, L"open", program, &length)) ||
            !_wcsicmp(PathFindFileNameW(program), L"winebrowser.exe")) return ERROR_NO_ASSOCIATION;
    }
    wchar_t dir[MAX_PATH];
    DWORD length = GetFullPathNameW(path, MAX_PATH, dir, NULL);
    if (!length || length >= MAX_PATH || !PathRemoveFileSpecW(dir)) return ERROR_BAD_PATHNAME;
    if (format.kind == LAUNCH_PE && _wcsicmp(ext, L".exe")) {
        // A renamed PE is a program, not a document of the apparent extension.
        wchar_t command[MAX_PATH + 3];
        if (swprintf(command, MAX_PATH + 3, L"\"%ls\"", path) < 0) return ERROR_BAD_PATHNAME;
        STARTUPINFOW startup = {.cb = sizeof(startup)};
        PROCESS_INFORMATION info;
        if (!CreateProcessW(path, command, NULL, NULL, FALSE, 0, NULL, dir, &startup, &info)) return GetLastError();
        CloseHandle(info.hThread);
        CloseHandle(info.hProcess);
        return ERROR_SUCCESS;
    }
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

static int offer_archive(HWND owner, const wchar_t *path, const wchar_t *kind) {
    static const wchar_t tool[] = L"Z:\\opt\\apps\\7-Zip\\7zFM.exe";
    DWORD attributes = GetFileAttributesW(tool);
    if (attributes == INVALID_FILE_ATTRIBUTES || (attributes & FILE_ATTRIBUTE_DIRECTORY)) return 0;
    wchar_t message[512], command[2 * MAX_PATH + 32];
    if (wcschr(path, L'"') || swprintf(command, 2 * MAX_PATH + 32, L"\"%ls\" \"%ls\"", tool, path) < 0) return 0;
    swprintf(message, 512, L"Detected: %ls archive or compressed file. It cannot be run.\n\nOpen it in the bundled 7-Zip to extract to a separate folder? Extraction does not make Linux executables compatible with Wine. The original file is not changed by opening it.", kind);
    if (MessageBoxW(owner, message, L"OBLIVION OS File Manager", MB_YESNO | MB_ICONINFORMATION | MB_DEFBUTTON2) == IDYES) {
        // Run only the bundled tool; the selected archive is a data argument, not a command.
        STARTUPINFOW startup = {.cb = sizeof(startup)};
        PROCESS_INFORMATION info;
        if (CreateProcessW(tool, command, NULL, NULL, FALSE, 0, NULL, NULL, &startup, &info)) {
            CloseHandle(info.hThread);
            CloseHandle(info.hProcess);
        } else MessageBoxW(owner, L"7-Zip could not open. Use a trusted archive utility to extract this file.",
                          L"OBLIVION OS File Manager", MB_OK | MB_ICONWARNING);
    }
    return 1;
}

void show_open_error(HWND owner, const wchar_t *path, DWORD error) {
    wchar_t message[680];
    const wchar_t *name = PathFindFileNameW(path);
    if (error == OPEN_FORMAT_BLOCKED) {
        LaunchFormat format = inspect_open(path);
        switch (format.kind) {
            case LAUNCH_ELF:
                swprintf(message, 680, L"Detected: Linux/Unix ELF (%ls).\n\nOBLIVION OS runs Windows programs through Wine/Box64. Linux executables cannot be launched through this path. Use the Windows x64 build if available.\n\nThe file was not changed.", architecture(format));
                break;
            case LAUNCH_PE:
                swprintf(message, 680, L"Detected: Windows PE (%ls). This is not a supported x86/x64 Windows application image. It was not launched.", architecture(format));
                break;
            case LAUNCH_XZ: case LAUNCH_TAR: case LAUNCH_ZIP: case LAUNCH_GZIP: {
                const wchar_t *kind = format.kind == LAUNCH_XZ ? L"XZ (including .tar.xz)" : format.kind == LAUNCH_ZIP ? L"ZIP" : format.kind == LAUNCH_TAR ? L"TAR" : L"gzip";
                if (offer_archive(owner, path, kind)) return;
                swprintf(message, 680, L"Detected: %ls archive or compressed file.\n\nExtract it to a separate folder with a trusted archive utility instead of running it. Extraction does not make Linux programs compatible with Wine.\n\nThe original file was not changed.", kind);
                break;
            }
            default:
                swprintf(message, 680, L"Unsupported or malformed executable format: \"%.200ls\". Choose a valid Windows x86/x64 program. The file was not launched.", name);
        }
    } else if (error == ERROR_NO_ASSOCIATION) {
        swprintf(message, 680, L"No Windows app is associated with \"%.200ls\". Install a Windows app that can open this file type, then set it as the default in this container.", name);
    } else {
        swprintf(message, 680, L"Windows could not open \"%.200ls\" (error %lu). Check that the file and its associated Windows app still exist.", name, error);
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
