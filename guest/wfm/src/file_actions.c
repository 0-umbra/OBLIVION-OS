#include "main.h"
#include "safe_ops.h"

#define ID_EVENT_PRELOADER 100
#define PRELOADER_PERIOD 120
#define CEILING(x, y) ((x+(y-1))/y)

enum Msg {
    MSG_CLOSE = WM_APP,
    MSG_PROGRESS
};

enum FileAction {
    ACTION_NONE,
    ACTION_DELETE,
    ACTION_COPY,
    ACTION_MOVE,
    ACTION_ISO_EXTRACT
};

struct ActionData {
    enum FileAction action;
    wchar_t** srcPaths;
    int numSrcPaths;
    wchar_t* dstPath;
    volatile LONG cancel;
    int moved;
};

static HWND hwndDlg;
static HICON preloaderIcons[8] = {0};
static int preloaderIconIndex = 0;
static wchar_t** clipboard = NULL;
static int clipboardSize = 0;
static bool clipboardIsCut = false;
static struct ActionData* actionData = NULL;

bool fileActionBusy(void) { return actionData != NULL; }
bool hasFilesOnClipboard(void) { return clipboardSize > 0; }

extern HINSTANCE globalHInstance;
extern HWND hwndMain;

static void animatePreloader() {
    SendDlgItemMessage(hwndDlg, IDC_PRELOADER, STM_SETICON, (WPARAM)preloaderIcons[preloaderIconIndex], 0);
    preloaderIconIndex = (preloaderIconIndex + 1) % 8;
}

void clearClipboard() {
    if (clipboard) {
        for (int i = 0; i < clipboardSize; i++) free(clipboard[i]);
        MEMFREE(clipboard);
    }
    clipboardSize = 0;
}

static void freeActionData() {
    if (actionData && actionData->action == ACTION_MOVE && actionData->moved > 0) {
        for (int i = 0; i < actionData->moved; ++i) free(clipboard[i]);
        clipboardSize -= actionData->moved;
        memmove(clipboard, clipboard + actionData->moved, clipboardSize * sizeof(*clipboard));
    }

    if (actionData) {
        if (actionData->action != ACTION_NONE) {
            for (int i = 0; i < actionData->numSrcPaths; i++) {
                MEMFREE(actionData->srcPaths[i]);
            }

            actionData->numSrcPaths = 0;
            MEMFREE(actionData->srcPaths);
        }

        MEMFREE(actionData->dstPath);
        MEMFREE(actionData);
    }
}

INT_PTR CALLBACK FileActionDialogProc(HWND hwndDlg, UINT msg, WPARAM wParam, LPARAM lParam) {
    UNREFERENCED_PARAMETER(lParam);

    switch (msg) {
        case WM_INITDIALOG: {
            RECT rect, rect1;
            GetWindowRect(GetParent(hwndDlg), &rect);
            GetClientRect(hwndDlg, &rect1);
            SetWindowPos(hwndDlg, NULL, (rect.right + rect.left) / 2 - (rect1.right - rect1.left) / 2, (rect.bottom + rect.top) / 2 - (rect1.bottom - rect1.top) / 2, 0, 0, SWP_NOZORDER | SWP_NOSIZE);

            for (int i = 0; i < 8; i++) {
                preloaderIcons[i] = (HICON)LoadImage(globalHInstance, MAKEINTRESOURCE(IDI_PRELOADER_1 + i), IMAGE_ICON, 64, 64, 0);
            }

            HWND hwndLabel = GetDlgItem(hwndDlg, IDC_LABEL);
            switch (actionData->action) {
                case ACTION_DELETE: {
                    SetWindowText(hwndDlg, lc_str.deleting_files);
                    SetWindowText(hwndLabel, lc_str.msg_deleting_files);
                    break;
                }
                case ACTION_COPY: {
                    SetWindowText(hwndDlg, lc_str.copying_files);
                    SetWindowText(hwndLabel, lc_str.msg_copying_files);
                    break;
                }
                case ACTION_MOVE: {
                    SetWindowText(hwndDlg, lc_str.moving_files);
                    SetWindowText(hwndLabel, lc_str.msg_moving_files);
                    break;
                }
                case ACTION_ISO_EXTRACT: {
                    SetWindowText(hwndDlg, lc_str.extracting_files);
                    SetWindowText(hwndLabel, lc_str.msg_extracting_files);
                    break;
                }
                case ACTION_NONE:
                    return (INT_PTR)FALSE;
            }
            return (INT_PTR)TRUE;
        }
        case WM_TIMER: {
            if (wParam == ID_EVENT_PRELOADER) animatePreloader();
            break;
        }
        case WM_COMMAND: {
            if (LOWORD(wParam) == IDCANCEL) {
                if (MessageBox(hwndDlg, lc_str.msg_cancel_file_operation, lc_str.cancel, MB_YESNO | MB_ICONQUESTION) == IDYES) {
                    InterlockedExchange(&actionData->cancel, TRUE);
                }
            }
            break;
        }
        case WM_CLOSE:
            InterlockedExchange(&actionData->cancel, TRUE);
            return TRUE;
        case MSG_CLOSE: {
            DWORD error = (DWORD)wParam;
            freeActionData();
            for (int i = 0; i < 8; ++i) if (preloaderIcons[i]) DestroyIcon(preloaderIcons[i]);
            EnableWindow(hwndMain, TRUE);
            DestroyWindow(hwndDlg);
            hwndDlg = NULL;
            SetActiveWindow(hwndMain);
            navigateRefresh();
            if (error != ERROR_SUCCESS && error != ERROR_CANCELLED) {
                wchar_t message[300];
                const wchar_t *detail = error == ERROR_INVALID_PARAMETER
                    ? L"An item cannot be copied or moved onto itself or into its own folder."
                    : L"Check the path, permissions and available storage. Completed items were not rolled back.";
                swprintf(message, 300, L"The operation stopped (Windows error %lu). %ls", error, detail);
                MessageBox(hwndMain, message, L"File operation stopped", MB_OK | MB_ICONWARNING);
            }
            return TRUE;
        }
        case MSG_PROGRESS: {
            wchar_t status[64];
            swprintf(status, 64, L"Item %u of %d…", (unsigned)wParam, actionData->numSrcPaths);
            SetDlgItemText(hwndDlg, IDC_LABEL, status);
            return TRUE;
        }
    }

    return (INT_PTR)FALSE;
}

static void extractSingleISOFile(void* handle, bool isCDImage, iso9660_stat_t* isoStat, wchar_t* dstPath) {
    char filename[MAX_PATH] = {0};
    WideCharToMultiByte(CP_ACP, 0, dstPath, -1, filename, MAX_PATH, NULL, NULL);

    FILE* outFile = fopen(filename, "wb");
    if (!outFile) return;

    const uint32_t isoBlocks = CEILING(isoStat->total_size, ISO_BLOCKSIZE);
    for (int i = 0; i < isoBlocks; i++) {
        char buffer[ISO_BLOCKSIZE] = {0};
        const lsn_t lsn = isoStat->lsn + i;

        if (isCDImage) {
            if (cdio_read_data_sectors((CdIo_t*)handle, buffer, lsn, ISO_BLOCKSIZE, 1) != 0) goto end;
        }
        else if (iso9660_iso_seek_read((iso9660_t*)handle, buffer, lsn, 1) != ISO_BLOCKSIZE) goto end;

        fwrite(buffer, ISO_BLOCKSIZE, 1, outFile);
        if (ferror(outFile)) goto end;
    }

    fflush(outFile);
    ftruncate(fileno(outFile), isoStat->total_size);

end:
    if (outFile) fclose(outFile);
}

static void extractAllISOFiles(void* handle, bool isCDImage, char* srcPath, wchar_t* dstPath) {
    CdioISO9660FileList_t* isoFileList = isCDImage ? iso9660_fs_readdir((CdIo_t*)handle, srcPath) :
                                                     iso9660_ifs_readdir((iso9660_t*)handle, srcPath);
    if (!isoFileList) return;

    CdioListNode_t* isoNode;
    char srcName[MAX_PATH] = {0};
    wchar_t dstName[MAX_PATH] = {0};
    char fullSrcPath[MAX_PATH] = {0};
    wchar_t fullDstPath[MAX_PATH] = {0};

    int jolietLevel = isCDImage ? cdio_get_joliet_level((CdIo_t*)handle) : iso9660_ifs_get_joliet_level((iso9660_t*)handle);

    _CDIO_LIST_FOREACH(isoNode, isoFileList) {
        iso9660_stat_t* isoStat = (iso9660_stat_t*)_cdio_list_node_data(isoNode);
        if (strcmp(isoStat->filename, ".") == 0 || strcmp(isoStat->filename, "..") == 0) continue;

        memset(srcName, 0, MAX_PATH);
        iso9660_name_translate_ext(isoStat->filename, srcName, jolietLevel);

        joinUnixPaths(srcPath, srcName, fullSrcPath);

        MultiByteToWideChar(CP_ACP, 0, srcName, -1, dstName, MAX_PATH);
        joinPaths(dstPath, dstName, fullDstPath);

        if (isoStat->type == _STAT_DIR) {
            CreateDirectory(fullDstPath, NULL);
            extractAllISOFiles(handle, isCDImage, fullSrcPath, fullDstPath);
        }
        else if (isoStat->type == _STAT_FILE) {
            extractSingleISOFile(handle, isCDImage, isoStat, fullDstPath);
        }
    }

    iso9660_filelist_free(isoFileList);
}

static bool destination_path(const wchar_t *directory, const wchar_t *source, wchar_t *target) {
    const wchar_t *leaf = wcsrchr(source, L'\\');
    if (!leaf || !safe_leaf_name(++leaf)) return false;
    size_t length = wcslen(directory);
    return length && swprintf(target, MAX_PATH, L"%ls%ls%ls", directory,
             directory[length - 1] == L'\\' ? L"" : L"\\", leaf) >= 0;
}

static DWORD transfer_with_prompt(struct ActionData *task, const wchar_t *source) {
    wchar_t dest[MAX_PATH];
    if (!destination_path(task->dstPath, source, dest)) return ERROR_BAD_PATHNAME;
    bool move = task->action == ACTION_MOVE;
    bool same = !_wcsicmp(source, dest);
    DWORD error = same && !move ? ERROR_ALREADY_EXISTS : transfer_item(source, dest, move, false, &task->cancel);
    if (error != ERROR_ALREADY_EXISTS && error != ERROR_FILE_EXISTS) return error;
    DWORD from = GetFileAttributes(source), to = GetFileAttributes(dest);
    if (from == INVALID_FILE_ATTRIBUTES || to == INVALID_FILE_ATTRIBUTES) return error;
    bool canReplace = !same && !((from | to) & (FILE_ATTRIBUTE_DIRECTORY | FILE_ATTRIBUTE_REPARSE_POINT));
    wchar_t prompt[360];
    const wchar_t *name = wcsrchr(dest, L'\\') + 1;
    swprintf(prompt, 360, L"An item named \"%.200ls\" already exists here.\n\n%ls", name,
             canReplace ? L"Yes: Replace the file. No: Keep both. Cancel: Stop the paste."
                        : L"Keep both items? Existing folders are never merged or replaced.");
    int answer = MessageBox(hwndDlg, prompt, L"Name conflict", MB_ICONQUESTION |
                            (canReplace ? MB_YESNOCANCEL | MB_DEFBUTTON3 : MB_OKCANCEL | MB_DEFBUTTON2));
    if (canReplace && answer == IDYES) return transfer_item(source, dest, move, true, &task->cancel);
    if (answer != IDNO && answer != IDOK) return ERROR_CANCELLED;
    wchar_t base[MAX_PATH];
    wcscpy(base, dest);
    wchar_t *extension = NULL;
    if (!(from & FILE_ATTRIBUTE_DIRECTORY)) {
        wchar_t *leaf = wcsrchr(base, L'\\') + 1;
        wchar_t *dot = wcsrchr(leaf, L'.');
        if (dot && dot != leaf) { *dot = 0; extension = dot + 1; }
    }
    for (unsigned i = 2; i < 10000; ++i) {
        if (swprintf(dest, MAX_PATH, L"%ls (%u)%ls%ls", base, i, extension ? L"." : L"", extension ? extension : L"") < 0)
            return ERROR_FILENAME_EXCED_RANGE;
        error = transfer_item(source, dest, move, false, &task->cancel);
        if (error != ERROR_ALREADY_EXISTS && error != ERROR_FILE_EXISTS) return error;
    }
    return ERROR_ALREADY_EXISTS;
}

static DWORD WINAPI fileActionTask(void* param) {
    struct ActionData* task = param;
    DWORD error = ERROR_SUCCESS;
    if (task->action == ACTION_ISO_EXTRACT) {
        wchar_t *srcPath = task->srcPaths[0];
        char filename[MAX_PATH] = {0};
        WideCharToMultiByte(CP_ACP, 0, srcPath, -1, filename, MAX_PATH, NULL, NULL);
        if (!hasFileExtension(srcPath, L"iso")) {
            CdIo_t* cdio = cdio_open(filename, DRIVER_UNKNOWN);
            if (!cdio) error = ERROR_BAD_FORMAT;
            else {
                cdio_set_arg(cdio, "joliet-level", "1");
                extractAllISOFiles(cdio, true, "/", task->dstPath);
                cdio_destroy(cdio);
            }
        } else {
            iso9660_t* iso = iso9660_open_ext(filename, ISO_EXTENSION_JOLIET);
            if (!iso) error = ERROR_BAD_FORMAT;
            else {
                extractAllISOFiles(iso, false, "/", task->dstPath);
                iso9660_close(iso);
            }
        }
    } else {
        for (int i = 0; i < task->numSrcPaths && !error; ++i) {
            PostMessage(hwndDlg, MSG_PROGRESS, i + 1, 0);
            error = task->action == ACTION_DELETE ? remove_item(task->srcPaths[i], &task->cancel)
                                                 : transfer_with_prompt(task, task->srcPaths[i]);
            if (!error && task->action == ACTION_MOVE) ++task->moved;
        }
    }
    PostMessage(hwndDlg, MSG_CLOSE, error, 0);
    return 0;
}

static void begin_action(void) {
    hwndDlg = CreateDialogParam(globalHInstance, MAKEINTRESOURCE(IDD_FILE_ACTION), hwndMain, &FileActionDialogProc, 0);
    if (hwndDlg) {
        EnableWindow(hwndMain, FALSE);
        SetTimer(hwndDlg, ID_EVENT_PRELOADER, PRELOADER_PERIOD, NULL);
        ShowWindow(hwndDlg, SW_SHOW);
        HANDLE worker = CreateThread(NULL, 0, fileActionTask, actionData, 0, NULL);
        if (worker) { CloseHandle(worker); return; }
        EnableWindow(hwndMain, TRUE);
        DestroyWindow(hwndDlg);
        hwndDlg = NULL;
    }
    freeActionData();
    MessageBox(hwndMain, L"Could not start the file operation. No files were changed.", L"File operation", MB_OK | MB_ICONWARNING);
}

static wchar_t** createPathsFromFileNodes(struct FileNode** nodes, int count) {
    wchar_t** paths = calloc(count, sizeof(wchar_t*));
    if (!paths) return NULL;

    wchar_t tmp[MAX_PATH] = {0};
    for (int i = 0; i < count; i++) {
        getFileNodePath(nodes[i], tmp);
        int len = wcslen(tmp);
        wchar_t* path = calloc(len + 2, sizeof(wchar_t));
        if (!path) {
            for (int j = 0; j < i; ++j) free(paths[j]);
            free(paths);
            return NULL;
        }
        wcscpy_s(path, len + 1, tmp);
        path[len+0] = L'\0';
        path[len+1] = L'\0';
        paths[i] = path;
    }

    return paths;
}

void deleteFiles(struct FileNode** nodes, int count) {
    if (fileActionBusy() || count <= 0) return;
    wchar_t msg[320];
    if (count == 1) swprintf(msg, 320, L"Permanently delete \"%.220ls\"?", nodes[0]->name);
    else swprintf(msg, 320, L"Permanently delete %d selected items?", count);
    if (MessageBox(hwndMain, msg, L"Confirm deletion", MB_YESNO | MB_DEFBUTTON2 | MB_ICONWARNING) != IDYES) return;
    struct ActionData *task = calloc(1, sizeof(*task));
    if (!task) return;
    task->srcPaths = createPathsFromFileNodes(nodes, count);
    if (!task->srcPaths) { free(task); return; }
    task->numSrcPaths = count;
    task->action = ACTION_DELETE;
    actionData = task;
    begin_action();
}

void copyFiles(struct FileNode** nodes, int count) {
    if (fileActionBusy()) return;
    wchar_t **paths = createPathsFromFileNodes(nodes, count);
    if (!paths) return;
    clearClipboard();
    clipboard = paths;
    clipboardSize = count;
    clipboardIsCut = false;
}

void cutFiles(struct FileNode** nodes, int count) {
    if (fileActionBusy()) return;
    wchar_t **paths = createPathsFromFileNodes(nodes, count);
    if (!paths) return;
    clearClipboard();
    clipboard = paths;
    clipboardSize = count;
    clipboardIsCut = true;
}

void pasteFiles(wchar_t* dstDir) {
    if (fileActionBusy() || !clipboardSize) return;
    struct ActionData *task = calloc(1, sizeof(*task));
    if (!task) return;
    task->action = clipboardIsCut ? ACTION_MOVE : ACTION_COPY;
    task->dstPath = wcsdup(dstDir);
    task->srcPaths = calloc(clipboardSize, sizeof(*task->srcPaths));
    if (task->srcPaths) {
        for (; task->numSrcPaths < clipboardSize; ++task->numSrcPaths) {
            task->srcPaths[task->numSrcPaths] = wcsdup(clipboard[task->numSrcPaths]);
            if (!task->srcPaths[task->numSrcPaths]) break;
        }
    }
    actionData = task;
    if (task->numSrcPaths != clipboardSize || !task->dstPath) { freeActionData(); return; }
    begin_action();
}

static void createShortcut(wchar_t* srcPath, wchar_t* dstPath) {
    HRESULT hres;

    IShellLinkW* isl;
    hres = CoCreateInstance(&CLSID_ShellLink, NULL, CLSCTX_INPROC_SERVER, &IID_IShellLinkW, (LPVOID*)&isl);
    if (SUCCEEDED(hres)) {
        wchar_t workingDir[MAX_PATH] = {0};
        getParentDirFromPath(srcPath, workingDir);

        IShellLinkW_SetPath(isl, srcPath);
        IShellLinkW_SetWorkingDirectory(isl, workingDir);
        IShellLinkW_SetDescription(isl, L"");

        IPersistFile* ipf;
        hres = IShellLinkW_QueryInterface(isl, &IID_IPersistFile, (void **)&ipf);

        if (SUCCEEDED(hres)) {
            IPersistFile_Save(ipf, dstPath, TRUE);
            IPersistFile_Release(ipf);
        }

        IShellLinkW_Release(isl);
    }
}

void pasteShortcuts(wchar_t* dstDir) {
    if (clipboardSize == 0) return;

    wchar_t dstPath[MAX_PATH] = {0};
    wchar_t basename[80] = {0};

    for (int i = 0; i < clipboardSize; i++) {
        wchar_t* srcPath = clipboard[i];
        if (wcscmp(srcPath, L".lnk") != 0) {
            getBasenameFromPath(srcPath, basename, true);
            swprintf_s(dstPath, MAX_PATH, L"%ls\\%ls.lnk", dstDir, basename);
            createShortcut(srcPath, dstPath);
        }
    }

    if (clipboardIsCut) clearClipboard();
    navigateRefresh();
}

void createDesktopShortcuts(struct FileNode** nodes, int count) {
    wchar_t** srcPaths = createPathsFromFileNodes(nodes, count);
    wchar_t* desktopPath = getDesktopPath();
    wchar_t dstPath[MAX_PATH] = {0};
    wchar_t basename[80] = {0};

    for (int i = 0; i < count; i++) {
        wchar_t* srcPath = srcPaths[i];
        if (wcscmp(srcPath, L".lnk") != 0) {
            getBasenameFromPath(srcPath, basename, true);
            swprintf_s(dstPath, MAX_PATH, L"%ls\\%ls.lnk", desktopPath, basename);
            createShortcut(srcPath, dstPath);
        }
        free(srcPaths[i]);
    }

    free(srcPaths);
}

void extractFilesFromISOImage(wchar_t* isoPath, wchar_t* dstPath) {
    if (fileActionBusy()) return;
    struct ActionData *task = calloc(1, sizeof(*task));
    if (!task) return;
    task->action = ACTION_ISO_EXTRACT;
    task->srcPaths = calloc(1, sizeof(wchar_t*));
    task->dstPath = wcsdup(dstPath);
    actionData = task;
    if (!task->srcPaths || !task->dstPath) { freeActionData(); return; }
    task->srcPaths[0] = wcsdup(isoPath);
    if (!task->srcPaths[0]) { freeActionData(); return; }
    task->numSrcPaths = 1;
    begin_action();
}
