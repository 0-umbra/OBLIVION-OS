#include "main.h"
#include "safe_ops.h"
#include <windowsx.h>

#define COLUMN_NAME_IDX 0
#define COLUMN_TYPE_IDX 1
#define COLUMN_SIZE_IDX 2
#define COLUMN_DATE_IDX 3
#define COLUMN_PATH_IDX 4

enum Msg {
    MSG_ADD_ITEM = WM_APP,
    MSG_SEARCH_DONE
};

enum ContextMenuType {
    MENU_SINGLE,
    MENU_MULTIPLE,
    MENU_EMPTY
};

struct ListItem {
    int icon;
    struct FileNode* node;
    wchar_t type[80];
    wchar_t formattedSize[32];
    wchar_t formattedDate[32];
    bool loaded;
    uint64_t size;
    wchar_t* path;
    FILETIME modifiedTime;
};

struct SearchData {
    wchar_t* keyword;
    volatile LONG active;
    bool canceled;
};

struct ContextMenuItem {
    wchar_t* text;
    void(*proc)();
    wchar_t* cmdData;
};

static void onMenuItemLoadISOImageClick();
static void selectContextItem(void);
static void showItemProperties(void);
static void showContextAt(POINT client);
static int contextIndex = -1;
static bool touchSelection;
static bool holdFired;
static POINT holdPoint;
#define ID_HOLD_TIMER 145

static struct ContextMenuItem cmiSelect = {L"Select", &selectContextItem, NULL};
static struct ContextMenuItem cmiDeselect = {L"Deselect", &selectContextItem, NULL};
static struct ContextMenuItem cmiAll = {L"Select All", &onMenuItemSelectAllClick, NULL};
static struct ContextMenuItem cmiClear = {L"Clear Selection", &onMenuItemClearSelectionClick, NULL};
static struct ContextMenuItem cmiProperties = {L"Properties", &showItemProperties, NULL};
static void onMenuItemUnloadISOImageClick();

static struct ContextMenuItem cmiOpen = {NULL, &onMenuItemOpenClick, NULL};
static struct ContextMenuItem cmiEdit = {NULL, &onMenuItemEditClick, NULL};
static struct ContextMenuItem cmiCut = {NULL, &onMenuItemCutClick, NULL};
static struct ContextMenuItem cmiCopy = {NULL, &onMenuItemCopyClick, NULL};
static struct ContextMenuItem cmiCreateShortcut = {NULL, &onMenuItemCreateShortcutClick, NULL};
static struct ContextMenuItem cmiDelete = {NULL, &onMenuItemDeleteClick, NULL};
static struct ContextMenuItem cmiRename = {NULL, &onMenuItemRenameClick, NULL};
static struct ContextMenuItem cmiPaste = {NULL, &onMenuItemPasteClick, NULL};
static struct ContextMenuItem cmiPasteShortcut = {NULL, &onMenuItemPasteShortcutClick, NULL};
static struct ContextMenuItem cmiNewFolder = {NULL, &onMenuItemNewFolderClick, NULL};
static struct ContextMenuItem cmiNewFile = {NULL, &onMenuItemNewFileClick, NULL};
static struct ContextMenuItem cmiLoadISOImage = {NULL, &onMenuItemLoadISOImageClick, NULL};
static struct ContextMenuItem cmiUnloadISOImage = {NULL, &onMenuItemUnloadISOImageClick, NULL};

static WNDPROC OrigWndProc;
static struct ListItem* items = NULL;
static int numItems = 0;
static enum ViewStyle viewStyle = STYLE_DETAILS;
static HMENU hContextMenu;
static char sortColumnIdx = COLUMN_NAME_IDX;
static bool sortAscending = true;

static struct FileNode** selectedItems = NULL;
static int numSelectedItems = 0;

static struct ContextMenuItem* menuItems = NULL;
static int numMenuItems = 0;

static struct SearchData* searchData;
bool searchInProgress(void) { return searchData != NULL; }

extern struct FileNode* currPathFileNode;
extern HINSTANCE globalHInstance;
extern HWND hwndMain;

HWND hwndContentView = NULL;

static void fillFileInfo(struct FileNode* node, struct ListItem* item) {
    item->size = 0;
    memset(&item->modifiedTime, 0, sizeof(FILETIME));

    if (node->type == TYPE_FILE) {
        LARGE_INTEGER filesize;
        WIN32_FILE_ATTRIBUTE_DATA info = {0};

        wchar_t path[MAX_PATH] = {0};
        getFileNodePath(node, path);
        GetFileAttributesEx(path, GetFileExInfoStandard, &info);

        if ((info.dwFileAttributes & FILE_ATTRIBUTE_ARCHIVE)) {
            filesize.LowPart = info.nFileSizeLow;
            filesize.HighPart = info.nFileSizeHigh;
            item->size = filesize.QuadPart;
        }

        memcpy(&item->modifiedTime, &info.ftLastWriteTime, sizeof(FILETIME));
    }
}

static void updateStatusbar() {
    wchar_t statusText[32] = {0};
    unsigned selected = ListView_GetSelectedCount(hwndContentView);
    if (selected) swprintf_s(statusText, 32, L"%u selected / %d", selected, numItems);
    else swprintf_s(statusText, 32, L"%d %ls", numItems, lc_str.items);
    setStatusbarText(statusText);
}

static void freeMenuItems() {
    if (menuItems) {
        for (int i = 0; i < numMenuItems; i++) {
            if (menuItems[i].cmdData) {
                free(menuItems[i].cmdData);
                menuItems[i].cmdData = NULL;
            }
        }
        free(menuItems);
        menuItems = NULL;
    }
    numMenuItems = 0;
}

void clearContentView() {
    touchSelection = false;
    ListView_SetItemCountEx(hwndContentView, 0, 0);
    ListView_DeleteColumn(hwndContentView, COLUMN_PATH_IDX);

    if (items) {
        for (int i = 0; i < numItems; i++) {
            if (items[i].path) {
                free(items[i].path);
                items[i].path = NULL;
            }
        }
        free(items);
        items = NULL;
    }
    numItems = 0;

    freeMenuItems();
}

static void execCommandLine(wchar_t *command) {
    SHELLEXECUTEINFO shExecInfo = {0};
    shExecInfo.cbSize = sizeof(SHELLEXECUTEINFO);
    shExecInfo.fMask = SEE_MASK_NOCLOSEPROCESS;
    shExecInfo.hwnd = hwndMain;
    shExecInfo.lpVerb = NULL;
    shExecInfo.lpFile = L"C:\\windows\\system32\\cmd.exe";
    shExecInfo.lpParameters = command;
    shExecInfo.lpDirectory = NULL;
    shExecInfo.nShow = SW_SHOW;
    shExecInfo.hInstApp = NULL;
    shExecInfo.fMask |= SEE_MASK_FLAG_NO_UI;
    if (ShellExecuteEx(&shExecInfo)) {
        if (shExecInfo.hProcess) CloseHandle(shExecInfo.hProcess);
    } else MessageBox(hwndMain, L"Windows could not run this shell command.", L"File Manager", MB_OK | MB_ICONWARNING);
}

LRESULT CALLBACK ContentViewWndProc(HWND hwnd, UINT msg, WPARAM wParam, LPARAM lParam) {
    switch (msg) {
        case WM_LBUTTONDOWN:
            holdFired = false;
            holdPoint = (POINT){GET_X_LPARAM(lParam), GET_Y_LPARAM(lParam)};
            SetTimer(hwnd, ID_HOLD_TIMER, 480, NULL);
            if (touchSelection) return 0;
            break;
        case WM_MOUSEMOVE:
            if (abs(GET_X_LPARAM(lParam) - holdPoint.x) > 8 || abs(GET_Y_LPARAM(lParam) - holdPoint.y) > 8)
                KillTimer(hwnd, ID_HOLD_TIMER);
            break;
        case WM_TIMER:
            if (wParam == ID_HOLD_TIMER) {
                KillTimer(hwnd, ID_HOLD_TIMER);
                if (GetKeyState(VK_LBUTTON) & 0x8000) {
                    holdFired = true;
                    ReleaseCapture();
                    showContextAt(holdPoint);
                }
                return 0;
            }
            break;
        case WM_LBUTTONUP:
            KillTimer(hwnd, ID_HOLD_TIMER);
            if (holdFired) { holdFired = false; return 0; }
            if (touchSelection) {
                LVHITTESTINFO hit = {.pt = {GET_X_LPARAM(lParam), GET_Y_LPARAM(lParam)}};
                contextIndex = ListView_SubItemHitTest(hwnd, &hit);
                selectContextItem();
                return 0;
            }
            break;
        case WM_KEYDOWN:
            if (fileActionBusy() || searchInProgress()) return 0;
            if (GetKeyState(VK_CONTROL) & 0x8000) {
                switch (wParam) {
                    case 'A': onMenuItemSelectAllClick(); return 0;
                    case 'C': onMenuItemCopyClick(); return 0;
                    case 'X': onMenuItemCutClick(); return 0;
                    case 'V': onMenuItemPasteClick(); return 0;
                }
            }
            if (wParam == VK_F2) { onMenuItemRenameClick(); return 0; }
            if (wParam == VK_DELETE) { onMenuItemDeleteClick(); return 0; }
            if (wParam == VK_ESCAPE && touchSelection) { onMenuItemClearSelectionClick(); return 0; }
            if (wParam == VK_APPS || (wParam == VK_F10 && (GetKeyState(VK_SHIFT) & 0x8000))) {
                RECT r = {.left = LVIR_BOUNDS};
                int focus = ListView_GetNextItem(hwnd, -1, LVNI_FOCUSED);
                if (focus < 0 || !ListView_GetItemRect(hwnd, focus, &r, LVIR_BOUNDS)) r = (RECT){0, 0, 24, 24};
                showContextAt((POINT){r.left + 10, r.top + 8});
                return 0;
            }
            break;
        case WM_COMMAND: {
            if ((HWND)lParam == 0 && hContextMenu && !fileActionBusy()) {
                MENUITEMINFO item = {0};
                item.cbSize = sizeof(MENUITEMINFO);
                item.fMask = MIIM_DATA;
                if (!GetMenuItemInfo(hContextMenu, LOWORD(wParam), FALSE, &item) || !item.dwItemData) return 0;
                struct ContextMenuItem* cmItem = (struct ContextMenuItem*)item.dwItemData;

                if (cmItem->cmdData) {
                    wchar_t command[MAX_PATH];
                    wcscpy_s(command, MAX_PATH, L"/C ");
                    wcscat_s(command, MAX_PATH, cmItem->cmdData);
                    execCommandLine(command);
                    navigateRefresh();
                }
                else if (cmItem->proc) cmItem->proc();
            }
            break;
        }
        case MSG_ADD_ITEM: {
            if (searchData != NULL && searchData->active) {
                struct FileNode* node = (struct FileNode*)lParam;
                int index = numItems++;
                items = realloc(items, numItems * sizeof(struct ListItem));
                struct ListItem* item = &items[index];
                item->node = node;
                item->path = NULL;
                item->loaded = false;

                fillFileInfo(node, item);

                ListView_SetItemCountEx(hwndContentView, numItems, LVSICF_NOINVALIDATEALL);
                updateStatusbar();
            }
            break;
        }
        case MSG_SEARCH_DONE: {
            searchData->active = false;
            bool canceled = searchData->canceled;
            free(searchData->keyword);
            free(searchData);
            searchData = NULL;
            if (canceled) {
                refreshContentView();
            }
            else updateStatusbar();
            break;
        }
    }
    return OrigWndProc(hwnd, msg, wParam, lParam);
}

void updateSelectedItems() {
    MEMFREE(selectedItems);
    numSelectedItems = 0;

    int total = ListView_GetSelectedCount(hwndContentView);
    if (!total) return;
    selectedItems = calloc(total, sizeof(*selectedItems));
    if (!selectedItems) return;
    int i = -1;
    while ((i = ListView_GetNextItem(hwndContentView, i, LVNI_SELECTED)) >= 0 && numSelectedItems < total) {
        if (i < numItems && (items[i].node->type == TYPE_FILE || items[i].node->type == TYPE_DIR))
            selectedItems[numSelectedItems++] = items[i].node;
    }

}

static void addContextMenuItem(HMENU hMenu, int id, struct ContextMenuItem* cmItem, bool separate) {
    MENUITEMINFO item = {0};
    item.cbSize = sizeof(MENUITEMINFO);
    item.fMask = MIIM_TYPE | MIIM_DATA | MIIM_ID;
    item.fType = MFT_STRING;
    item.dwTypeData = cmItem->text;
    item.cch = wcslen(cmItem->text);
    item.wID = id;
    item.dwItemData = (ULONG_PTR)cmItem;

    InsertMenuItem(hMenu, -1, TRUE, &item);

    if (separate) {
        item.fMask = MIIM_TYPE;
        item.fType = MFT_SEPARATOR;
        InsertMenuItem(hMenu, -1, TRUE, &item);
    }
}

static void createContextMenuFromRegistry(int* id) {
    freeMenuItems();
    HKEY hkeyContextMenu, hkeyItem;
    if (RegOpenKey(HKEY_CURRENT_USER, L"SOFTWARE\\Winlator\\WFM\\ContextMenu", &hkeyContextMenu) != ERROR_SUCCESS) return;

    WCHAR itemName[30] = {0};
    WCHAR subitemName[100] = {0};
    WCHAR itemValue[MAX_PATH];
    DWORD i, j, itemNameLen, itemValueLen;

    i = 0;
    while (i < 10) {
        itemNameLen = 30;
        if (RegEnumKey(hkeyContextMenu, i++, itemName, itemNameLen) != ERROR_SUCCESS) break;
        if (RegOpenKey(hkeyContextMenu, itemName, &hkeyItem) == ERROR_SUCCESS) {
            MENUITEMINFO item = {0};
            item.cbSize = sizeof(MENUITEMINFO);
            item.fMask = MIIM_TYPE | MIIM_ID | MIIM_SUBMENU;
            item.fType = MFT_STRING;
            item.dwTypeData = itemName;
            item.cch = itemNameLen;
            item.wID = ++(*id);

            HMENU hSubmenu = CreatePopupMenu();

            j = 0;
            while (j < 10) {
                itemNameLen = 100;
                itemValueLen = MAX_PATH;
                if (RegEnumValue(hkeyItem, j++, subitemName, &itemNameLen, NULL, NULL, (LPBYTE)itemValue, &itemValueLen) != ERROR_SUCCESS) break;

                int index = numMenuItems++;
                menuItems = realloc(menuItems, numMenuItems * sizeof(struct ContextMenuItem));

                struct ContextMenuItem* cmItem = &menuItems[index];
                cmItem->text = subitemName;
                cmItem->proc = NULL;

                wchar_t *cmdData = malloc(1024);
                wcscpy_s(cmdData, MAX_PATH, itemValue);

                wchar_t path[MAX_PATH] = {0};
                getFileNodePath(selectedItems[0], path);
                cmdData = strReplace(cmdData, L"%FILE%", path, true);

                wchar_t basename[80] = {0};
                getBasenameFromPath(path, basename, true);
                cmdData = strReplace(cmdData, L"%BASENAME%", basename, true);

                getFileNodePath(selectedItems[0]->parent, path);
                cmdData = strReplace(cmdData, L"%DIR%", path, true);

                cmItem->cmdData = cmdData;
                addContextMenuItem(hSubmenu, (*id)++, cmItem, false);
            }

            item.hSubMenu = hSubmenu;

            InsertMenuItem(hContextMenu, -1, TRUE, &item);

            item.fMask = MIIM_TYPE;
            item.fType = MFT_SEPARATOR;
            InsertMenuItem(hContextMenu, -1, TRUE, &item);

            RegCloseKey(hkeyItem);
        }
    }

    RegCloseKey(hkeyContextMenu);
}

static void createCDDriveContextMenu(int* id) {
    HMENU hSubmenu = CreatePopupMenu();

    wchar_t currentISOPath[MAX_PATH] = {0};
    int currentISOPathLen = MAX_PATH;
    HKEY hkey;
    if (RegOpenKey(HKEY_CURRENT_USER, L"SOFTWARE\\Winlator\\WFM\\CurrentISOPath", &hkey) == ERROR_SUCCESS) {
        RegQueryValue(hkey, NULL, currentISOPath, (PLONG)&currentISOPathLen);
        RegCloseKey(hkey);
    }

    wchar_t itemText[64] = {0};
    swprintf_s(itemText, MAX_PATH, L"%ls <%ls>", lc_str.load_iso_image, currentISOPathLen != MAX_PATH ? currentISOPath : lc_str.no_media);
    cmiLoadISOImage.text = itemText;
    addContextMenuItem(hSubmenu, (*id)++, &cmiLoadISOImage, false);
    cmiLoadISOImage.text = NULL;

    addContextMenuItem(hSubmenu, (*id)++, &cmiUnloadISOImage, false);

    MENUITEMINFO item = {0};
    item.cbSize = sizeof(MENUITEMINFO);
    item.fMask = MIIM_TYPE | MIIM_ID | MIIM_SUBMENU;
    item.fType = MFT_STRING;
    swprintf_s(itemText, 64, L"%ls [X:]", lc_str.cd_drive);
    item.dwTypeData = itemText;
    item.cch = wcslen(itemText);
    item.wID = ++(*id);

    item.hSubMenu = hSubmenu;
    InsertMenuItem(hContextMenu, -1, TRUE, &item);

    item.fMask = MIIM_TYPE;
    item.fType = MFT_SEPARATOR;
    InsertMenuItem(hContextMenu, -1, TRUE, &item);
}

static void createContextMenu(enum ContextMenuType type) {
    HMENU hMenu = CreatePopupMenu();
    hContextMenu = hMenu;

    int id = 1;
    bool realFolder = currPathFileNode && currPathFileNode->type != TYPE_COMPUTER;

    if (type == MENU_SINGLE || type == MENU_MULTIPLE) {
        if (type == MENU_SINGLE) {
            if (selectedItems[0]->type == TYPE_FILE) {
                addContextMenuItem(hMenu, id++, &cmiOpen, false);
                addContextMenuItem(hMenu, id++, &cmiEdit, true);
                createCDDriveContextMenu(&id);
                createContextMenuFromRegistry(&id);
            }
            else addContextMenuItem(hMenu, id++, &cmiOpen, true);
        }
        addContextMenuItem(hMenu, id++, &cmiCut, false);
        addContextMenuItem(hMenu, id++, &cmiCopy, true);
        addContextMenuItem(hMenu, id++, &cmiCreateShortcut, false);
        addContextMenuItem(hMenu, id++, &cmiDelete, false);

        if (type == MENU_SINGLE) {
            addContextMenuItem(hMenu, id++, &cmiRename, false);
            addContextMenuItem(hMenu, id++, &cmiProperties, false);
        }
        if (contextIndex >= 0) addContextMenuItem(hMenu, id++, touchSelection ? &cmiDeselect : &cmiSelect, false);
        if (realFolder && hasFilesOnClipboard()) addContextMenuItem(hMenu, id++, &cmiPaste, false);
    }
    else {
        if (realFolder && hasFilesOnClipboard()) {
            addContextMenuItem(hMenu, id++, &cmiPaste, false);
            addContextMenuItem(hMenu, id++, &cmiPasteShortcut, true);
        }
        createCDDriveContextMenu(&id);
        if (realFolder) {
            addContextMenuItem(hMenu, id++, &cmiNewFolder, false);
            addContextMenuItem(hMenu, id++, &cmiNewFile, false);
        }
    }

    if (realFolder && numItems) addContextMenuItem(hMenu, id++, &cmiAll, false);
    if (numSelectedItems) addContextMenuItem(hMenu, id++, &cmiClear, false);
    POINT cursor;
    GetCursorPos(&cursor);
    UINT command = TrackPopupMenu(hMenu, TPM_RETURNCMD | TPM_RIGHTBUTTON, cursor.x, cursor.y, 0, hwndContentView, NULL);
    if (command) SendMessage(hwndContentView, WM_COMMAND, command, 0);
    hContextMenu = NULL;
    DestroyMenu(hMenu);
    freeMenuItems();
}

LRESULT contentViewNotify(NMHDR* nmhdr) {
    switch (nmhdr->code) {
        case LVN_GETDISPINFO: {
            NMLVDISPINFO* nmlvdi = (NMLVDISPINFO*)nmhdr;
            if (nmlvdi->item.iItem < 0 || nmlvdi->item.iItem >= numItems) return 0;
            UINT mask = nmlvdi->item.mask;
            struct ListItem* item = &items[nmlvdi->item.iItem];

            if (!item->loaded) {
                wchar_t path[MAX_PATH] = {0};
                getFileNodePath(item->node, path);

                struct FileInfo fi = {0};
                getFileInfo(path, item->node->type, viewStyle == STYLE_LARGE_ICON, &fi);

                if (item->node->type == TYPE_FILE) {
                    formatFileSize(item->size, item->formattedSize);

                    SYSTEMTIME systemTime = {0};
                    FILETIME localFiletime;
                    if (FileTimeToLocalFileTime(&item->modifiedTime, &localFiletime) && FileTimeToSystemTime(&localFiletime, &systemTime)) {
                        formatModifiedDate(systemTime.wMonth, systemTime.wDay, systemTime.wYear, systemTime.wHour, systemTime.wMinute, item->formattedDate, 32);
                    }
                }

                item->icon = fi.icon;
                wcscpy_s(item->type, sizeof(item->type) / sizeof(*item->type), fi.typeName);
                item->loaded = true;
            }

            if (mask & LVIF_STATE) {
                nmlvdi->item.state = 0;
            }

            if (mask & LVIF_IMAGE) {
                nmlvdi->item.iImage = item->icon;
            }

            if (mask & LVIF_TEXT) {
                switch (nmlvdi->item.iSubItem) {
                    case COLUMN_NAME_IDX:
                        nmlvdi->item.pszText = item->node->name;
                        break;
                    case COLUMN_TYPE_IDX:
                        nmlvdi->item.pszText = item->type;
                        break;
                    case COLUMN_SIZE_IDX:
                        nmlvdi->item.pszText = item->node->type == TYPE_FILE ? item->formattedSize : L"";
                        break;
                    case COLUMN_DATE_IDX:
                        nmlvdi->item.pszText = item->node->type == TYPE_FILE ? item->formattedDate : L"";
                        break;
                    case COLUMN_PATH_IDX: {
                        if (!item->path) {
                            wchar_t path[MAX_PATH] = {0};
                            getFileNodePath(item->node, path);
                            item->path = wcsdup(path);
                        }
                        nmlvdi->item.pszText = item->path;
                        break;
                    }
                }
            }
            break;
        }
        case LVN_ITEMCHANGED:
        case LVN_ODSTATECHANGED:
            updateStatusbar();
            break;
        case NM_RCLICK: {
            NMITEMACTIVATE* click = (NMITEMACTIVATE*)nmhdr;
            showContextAt(click->ptAction);
            break;
        }
        case NM_DBLCLK: {
            NMITEMACTIVATE* nmia = (NMITEMACTIVATE*)nmhdr;
            if (touchSelection || searchInProgress() || nmia->iItem < 0 || nmia->iItem >= numItems) break;

            struct ListItem* item = &items[nmia->iItem];
            openFileNode(item->node);
            break;
        }
        case LVN_COLUMNCLICK: {
            LPNMLISTVIEW plvInfo = (LPNMLISTVIEW)nmhdr;

            if (plvInfo->iSubItem == sortColumnIdx) {
                sortAscending = !sortAscending;
            }
            else {
                sortColumnIdx = plvInfo->iSubItem;
                sortAscending = true;
            }

            refreshContentView();
            break;
        }
    }

    return 0;
}

static DWORD WINAPI searchTask(void* param) {
    struct SearchData* searchData = (struct SearchData*)param;

    const int maxStackSize = 50;
    struct FileNode* stack[maxStackSize];
    int stackSize = 0;
    stack[stackSize++] = currPathFileNode->children;

    wchar_t keyword[MAX_PATH] = {0};
    wchar_t name[MAX_PATH] = {0};
    unsigned added = 0;

    strToLower(searchData->keyword, keyword);

    while (stackSize > 0 && added < 10000 && InterlockedCompareExchange(&searchData->active, 0, 0)) {
        struct FileNode* node = stack[--stackSize];
        while (node && InterlockedCompareExchange(&searchData->active, 0, 0)) {
            strToLower(node->name, name);
            if (wcsstr(name, keyword)) {
                SendMessage(hwndContentView, MSG_ADD_ITEM, 0, (LPARAM)node);
                ++added;
            }

            if (added >= 10000) break;

            if (node->type == TYPE_DIR && stackSize < maxStackSize) {
                buildChildNodes(node, false);
                if (node->children) stack[stackSize++] = node->children;
            }
            node = node->sibling;
        }
    }

    SendMessage(hwndContentView, MSG_SEARCH_DONE, 0, 0);
    return 0;
}

void searchFor(wchar_t* keyword) {
    if (!*keyword || wcslen(keyword) >= MAX_PATH) return;
    if (searchData != NULL) {
        InterlockedExchange(&searchData->active, FALSE);
        searchData->canceled = true;
        return;
    }

    clearContentView();

    LVCOLUMN column = {0};
    column.mask = LVCF_WIDTH | LVCF_TEXT;
    column.cx = 250;
    column.pszText = lc_str.path;
    ListView_InsertColumn(hwndContentView, COLUMN_PATH_IDX, &column);
    UpdateWindow(hwndContentView);

    searchData = calloc(1, sizeof(*searchData));
    if (!searchData || !(searchData->keyword = wcsdup(keyword))) {
        free(searchData);
        searchData = NULL;
        refreshContentView();
        return;
    }
    searchData->active = true;
    searchData->canceled = false;

    HANDLE worker = CreateThread(NULL, 0, searchTask, searchData, 0, NULL);
    if (worker) CloseHandle(worker);
    else {
        free(searchData->keyword);
        free(searchData);
        searchData = NULL;
        refreshContentView();
    }
}

void setViewStyle(enum ViewStyle newViewStyle) {
    LONG_PTR wndstyle = GetWindowLongPtr(hwndContentView, GWL_STYLE);
    wndstyle &= ~LVS_TYPEMASK;

    switch (newViewStyle) {
        case STYLE_LARGE_ICON:
            wndstyle |= LVS_ICON;
            break;
        case STYLE_SMALL_ICON:
            wndstyle |= LVS_SMALLICON;
            break;
        case STYLE_LIST:
            wndstyle |= LVS_LIST;
            break;
        case STYLE_DETAILS:
            wndstyle |= LVS_REPORT;
            break;
    }

    SetWindowLongPtr(hwndContentView, GWL_STYLE, wndstyle);

    viewStyle = newViewStyle;
    refreshContentView();
}

void createLVColumns() {
    LVCOLUMN column = {0};
    column.mask = LVCF_WIDTH | LVCF_TEXT;

    column.cx = 220;
    column.pszText = lc_str.name;
    ListView_InsertColumn(hwndContentView, COLUMN_NAME_IDX, &column);

    column.cx = 100;
    column.pszText = lc_str.type;
    ListView_InsertColumn(hwndContentView, COLUMN_TYPE_IDX, &column);

    column.cx = 60;
    column.pszText = lc_str.size;
    ListView_InsertColumn(hwndContentView, COLUMN_SIZE_IDX, &column);

    column.cx = 100;
    column.pszText = lc_str.date;
    ListView_InsertColumn(hwndContentView, COLUMN_DATE_IDX, &column);
}

void createContentView() {
    hwndContentView = CreateWindowEx(0, WC_LISTVIEW, NULL, WS_VISIBLE | WS_CHILD | WS_CLIPSIBLINGS | WS_CLIPCHILDREN | WS_BORDER | LVS_OWNERDATA | LVS_REPORT | LVS_SHAREIMAGELISTS,
                                     0, 0, 0, 0, hwndMain, (HMENU)NULL, globalHInstance, NULL);

    cmiOpen.text = lc_str.open;
    cmiEdit.text = lc_str.edit;
    cmiCut.text = lc_str.cut;
    cmiCopy.text = lc_str.copy;
    cmiCreateShortcut.text = lc_str.create_shortcut;
    cmiDelete.text = lc_str.delete;
    cmiRename.text = lc_str.rename;
    cmiPaste.text = lc_str.paste;
    cmiPasteShortcut.text = lc_str.paste_shortcut;
    cmiNewFolder.text = L"Create New Folder";
    cmiNewFile.text = lc_str.new_file;
    cmiUnloadISOImage.text = lc_str.unload_iso_image;

    OrigWndProc = (WNDPROC)SetWindowLongPtr(hwndContentView, GWLP_WNDPROC, (LONG_PTR)ContentViewWndProc);
    createLVColumns();
    UpdateWindow(hwndContentView);
}

void onMenuItemUpClick() {
    navigateUp();
}

void onMenuItemOpenClick() {
    if (numSelectedItems == 1) openFileNode(selectedItems[0]);
}

void onMenuItemEditClick() {
    if (numSelectedItems == 1 && selectedItems[0]->type == TYPE_FILE) {
        static const wchar_t editorPath[] = L"C:\\windows\\notepad.exe";

        wchar_t path[MAX_PATH] = {0};
        wchar_t parameters[MAX_PATH] = {0};
        getFileNodePath(selectedItems[0], path);
        swprintf_s(parameters, MAX_PATH, L"\"%ls\"", path);
        getFileNodePath(selectedItems[0]->parent, path);
        ShellExecute(hwndMain, L"open", editorPath, parameters, path, SW_SHOW);
    }
}

void onMenuItemCutClick() {
    updateSelectedItems();
    if (numSelectedItems > 0) {
        cutFiles(selectedItems, numSelectedItems);
        setStatusbarText(L"Cut: navigate to a destination and Paste");
    }
}

void onMenuItemCopyClick() {
    updateSelectedItems();
    if (numSelectedItems > 0) {
        copyFiles(selectedItems, numSelectedItems);
        setStatusbarText(L"Copied: navigate to a destination and Paste");
    }
}

void onMenuItemCreateShortcutClick() {
    updateSelectedItems();
    if (numSelectedItems > 0) createDesktopShortcuts(selectedItems, numSelectedItems);
}

void onMenuItemDeleteClick() {
    updateSelectedItems();
    if (numSelectedItems > 0) deleteFiles(selectedItems, numSelectedItems);
}

static void reportPathError(const wchar_t *action, DWORD error) {
    wchar_t message[180];
    swprintf(message, 180, L"Could not %ls (Windows error %lu). Check the name and permissions. Existing files were not overwritten.", action, error);
    MessageBox(hwndMain, message, L"OBLIVION OS File Manager", MB_OK | MB_ICONWARNING);
}

void onMenuItemRenameClick() {
    updateSelectedItems();
    if (numSelectedItems != 1 || fileActionBusy()) return;
    struct FileNode *node = selectedItems[0];
    wchar_t *result = InputDialog(lc_str.rename, L"New name (include the extension to change it):", node->name, true);
    if (!result) return;
    wchar_t parent[MAX_PATH], oldPath[MAX_PATH], target[MAX_PATH];
    wchar_t *extension = wcsrchr(node->name, L'.');
    if (node->type != TYPE_FILE || extension == node->name || wcschr(result, L'.')) extension = NULL;
    getFileNodePath(node->parent, parent);
    getFileNodePath(node, oldPath);
    DWORD error = ERROR_SUCCESS;
    if (!safe_leaf_name(result) || swprintf(target, MAX_PATH, L"%ls\\%ls%ls", parent, result, extension ? extension : L"") < 0)
        error = ERROR_INVALID_NAME;
    else if (wcscmp(oldPath, target) && !MoveFileW(oldPath, target)) error = GetLastError();
    free(result);
    if (error) reportPathError(L"rename the item", error);
    else navigateRefresh();
}

void onMenuItemPasteClick() {
    wchar_t path[MAX_PATH] = {0};
    getFileNodePath(currPathFileNode, path);
    if (!isPathExists(path)) return;
    pasteFiles(path);
}

void onMenuItemPasteShortcutClick() {
    wchar_t path[MAX_PATH] = {0};
    getFileNodePath(currPathFileNode, path);
    if (!isPathExists(path)) return;
    pasteShortcuts(path);
}

void onMenuItemNewFolderClick() {
    if (fileActionBusy()) return;
    wchar_t parent[MAX_PATH] = {0}, path[MAX_PATH];
    getFileNodePath(currPathFileNode, parent);
    if (!isPathExists(parent)) return;
    wchar_t *name = InputDialog(lc_str.new_folder, lc_str.enter_folder_name, NULL, false);
    if (!name) return;
    if (!safe_leaf_name(name) || swprintf(path, MAX_PATH, L"%ls\\%ls", parent, name) < 0)
        reportPathError(L"create the folder", ERROR_INVALID_NAME);
    else if (!CreateDirectoryW(path, NULL)) reportPathError(L"create the folder", GetLastError());
    else navigateRefresh();
    free(name);
}

void onMenuItemNewFileClick() {
    wchar_t path[MAX_PATH] = {0};
    getFileNodePath(currPathFileNode, path);
    if (!isPathExists(path)) return;

    wchar_t* result = InputDialog(lc_str.new_file, lc_str.enter_file_name, NULL, false);
    if (result) {
        wcscat_s(path, MAX_PATH, L"\\");
        wcscat_s(path, MAX_PATH, result);
        free(result);

        if (!isPathExists(path)) {
            HANDLE handle = CreateFile(path, GENERIC_WRITE, 0, NULL, CREATE_NEW, FILE_ATTRIBUTE_NORMAL, NULL);
            if (handle != INVALID_HANDLE_VALUE) CloseHandle(handle);
            navigateRefresh();
        }
    }
}

void onMenuItemSelectAllClick() {
    if (fileActionBusy()) return;
    if (currPathFileNode->type == TYPE_COMPUTER) return;
    touchSelection = true;
    ListView_SetItemState(hwndContentView, -1, LVIS_SELECTED, LVIS_SELECTED);
    SetFocus(hwndContentView);
    updateStatusbar();
}

void onMenuItemClearSelectionClick() {
    touchSelection = false;
    ListView_SetItemState(hwndContentView, -1, 0, LVIS_SELECTED);
    updateStatusbar();
}

static void selectContextItem(void) {
    if (contextIndex < 0 || contextIndex >= numItems) return;
    enum FileType type = items[contextIndex].node->type;
    if (type != TYPE_FILE && type != TYPE_DIR) return;
    UINT selected = ListView_GetItemState(hwndContentView, contextIndex, LVIS_SELECTED);
    ListView_SetItemState(hwndContentView, contextIndex, touchSelection && selected ? 0 : LVIS_SELECTED, LVIS_SELECTED);
    touchSelection = ListView_GetSelectedCount(hwndContentView) > 0;
    SetFocus(hwndContentView);
    updateStatusbar();
}

static void showContextAt(POINT client) {
    if (fileActionBusy() || searchInProgress()) return;
    LVHITTESTINFO hit = {.pt = client};
    contextIndex = ListView_SubItemHitTest(hwndContentView, &hit);
    if (contextIndex >= 0 && contextIndex < numItems) {
        enum FileType type = items[contextIndex].node->type;
        if (type == TYPE_FILE || type == TYPE_DIR) {
            if (!ListView_GetItemState(hwndContentView, contextIndex, LVIS_SELECTED)) {
                if (!touchSelection) ListView_SetItemState(hwndContentView, -1, 0, LVIS_SELECTED);
                ListView_SetItemState(hwndContentView, contextIndex, LVIS_SELECTED | LVIS_FOCUSED,
                                      LVIS_SELECTED | LVIS_FOCUSED);
            }
            updateSelectedItems();
            createContextMenu(numSelectedItems > 1 ? MENU_MULTIPLE : MENU_SINGLE);
            return;
        }
    }
    updateSelectedItems();
    createContextMenu(MENU_EMPTY);
}

static void showItemProperties(void) {
    if (numSelectedItems != 1) return;
    wchar_t path[MAX_PATH], message[400];
    getFileNodePath(selectedItems[0], path);
    WIN32_FILE_ATTRIBUTE_DATA data;
    if (!GetFileAttributesExW(path, GetFileExInfoStandard, &data)) {
        reportPathError(L"read item properties", GetLastError());
        return;
    }
    if (data.dwFileAttributes & FILE_ATTRIBUTE_DIRECTORY)
        swprintf(message, 400, L"Folder\nPath: %ls", path);
    else swprintf(message, 400, L"File\nPath: %ls\nSize: %llu bytes", path,
                  ((unsigned long long)data.nFileSizeHigh << 32) | data.nFileSizeLow);
    MessageBox(hwndMain, message, L"Properties", MB_OK | MB_ICONINFORMATION);
}

static void onMenuItemLoadISOImageClick() {
    if (numSelectedItems != 1) {
        MessageBox(NULL, lc_str.msg_invalid_iso_image_file, lc_str.alert, MB_OK);
        return;
    }

    wchar_t currentISOPath[MAX_PATH] = {0};
    HKEY hkey;
    getFileNodePath(selectedItems[0], currentISOPath);

    if (!isPathExists(currentISOPath) || !(hasFileExtension(currentISOPath, L"iso") ||
                                           hasFileExtension(currentISOPath, L"bin") ||
                                           hasFileExtension(currentISOPath, L"cue"))) {
        MessageBox(NULL, lc_str.msg_invalid_iso_image_file, lc_str.alert, MB_OK);
        return;
    }

    if (RegCreateKey(HKEY_CURRENT_USER, L"SOFTWARE\\Winlator\\WFM\\CurrentISOPath", &hkey) == ERROR_SUCCESS) {
        RegSetValue(hkey, NULL, REG_SZ, currentISOPath, (wcslen(currentISOPath) + 1) * sizeof(wchar_t));
        RegCloseKey(hkey);
    }

    clearDirectory(L"X:");
    extractFilesFromISOImage(currentISOPath, L"X:\\");
}

static void onMenuItemUnloadISOImageClick() {
    clearDirectory(L"X:");
    RegDeleteKey(HKEY_CURRENT_USER, L"SOFTWARE\\Winlator\\WFM\\CurrentISOPath");
    navigateRefresh();
}

static int compareType(const void* a, const void* b) {
    struct ListItem* ia = (struct ListItem*)a;
    struct ListItem* ib = (struct ListItem*)b;
    return sortAscending ? ia->node->type - ib->node->type : ib->node->type - ia->node->type;
}

static int compareName(const void* a, const void* b) {
    struct ListItem* ia = (struct ListItem*)a;
    struct ListItem* ib = (struct ListItem*)b;
    int res = compareType(a, b);
    if (res == 0) res = sortAscending ? wcscoll(ia->node->name, ib->node->name) : wcscoll(ib->node->name, ia->node->name);
    return res;
}

static int compareSize(const void* a, const void* b) {
    struct ListItem* ia = (struct ListItem*)a;
    struct ListItem* ib = (struct ListItem*)b;
    int res = compareType(a, b);
    if (res == 0) res = sortAscending ? ia->size - ib->size : ib->size - ia->size;
    return res;
}

static int compareDate(const void* a, const void* b) {
    struct ListItem* ia = (struct ListItem*)a;
    struct ListItem* ib = (struct ListItem*)b;
    int res = compareType(a, b);
    if (res == 0) res = sortAscending ? CompareFileTime(&ia->modifiedTime, &ib->modifiedTime) : CompareFileTime(&ib->modifiedTime, &ia->modifiedTime);
    return res;
}

void sortItems() {
    switch (sortColumnIdx) {
        case COLUMN_NAME_IDX:
            qsort(items, numItems, sizeof(struct ListItem), compareName);
            break;
        case COLUMN_TYPE_IDX:
            qsort(items, numItems, sizeof(struct ListItem), compareType);
            break;
        case COLUMN_SIZE_IDX:
            qsort(items, numItems, sizeof(struct ListItem), compareSize);
            break;
        case COLUMN_DATE_IDX:
            qsort(items, numItems, sizeof(struct ListItem), compareDate);
            break;
    }
}

void refreshContentView() {
    if (searchData != NULL) {
        InterlockedExchange(&searchData->active, FALSE);
        searchData->canceled = true;
        return;
    }

    clearContentView();
    UpdateWindow(hwndContentView);

    struct FileNode* child = currPathFileNode->children;

    numItems = getChildNodeCount(currPathFileNode);
    items = calloc(numItems, sizeof(struct ListItem));
    int index = 0;

    while (child) {
        struct ListItem* item = &items[index++];
        item->node = child;
        item->loaded = false;

        fillFileInfo(child, item);

        child = child->sibling;
    }

    HIMAGELIST himlBig, himlSmall;
    Shell_GetImageLists(&himlBig, &himlSmall);

    if (viewStyle == STYLE_LARGE_ICON) {
        ListView_SetImageList(hwndContentView, himlBig, LVSIL_NORMAL);
    }
    else ListView_SetImageList(hwndContentView, himlSmall, LVSIL_SMALL);

    if (sortColumnIdx != -1) sortItems();
    ListView_SetItemCountEx(hwndContentView, numItems, 0);

    updateStatusbar();
}
