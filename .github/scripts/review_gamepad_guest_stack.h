/* Diagnostic-only Wine HID and DirectInput observation, independent of XInput acceptance. */
#define DIRECTINPUT_VERSION 0x0800
#define COBJMACROS
#include <dinput.h>
#include <setupapi.h>
#include <hidsdi.h>
#include <hidpi.h>
#include <cfgmgr32.h>

typedef struct {
    HANDLE handle;
    PHIDP_PREPARSED_DATA preparsed;
    OVERLAPPED io;
    char report[1024];
    USHORT bytes;
    BOOL pending;
    const char *name;
} HidReader;

static void open_hid_reader(HidReader *reader, const char *label, const char *path, USHORT bytes) {
    if (reader->handle || bytes == 0 || bytes > sizeof(reader->report)) return;
    HANDLE h = CreateFileA(path, GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_WRITE,
                           NULL, OPEN_EXISTING, FILE_FLAG_OVERLAPPED, NULL);
    if (h == INVALID_HANDLE_VALUE) return;
    if (!HidD_GetPreparsedData(h, &reader->preparsed)) { CloseHandle(h); return; }
    reader->io.hEvent = CreateEventA(NULL, TRUE, FALSE, NULL);
    if (!reader->io.hEvent) {
        HidD_FreePreparsedData(reader->preparsed);
        CloseHandle(h);
        return;
    }
    reader->handle = h;
    reader->name = label;
    reader->bytes = bytes;
}

static void close_hid_reader(HidReader *reader) {
    if (!reader->handle) return;
    if (reader->pending) {
        DWORD count;
        CancelIo(reader->handle);
        GetOverlappedResult(reader->handle, &reader->io, &count, TRUE);
    }
    HidD_FreePreparsedData(reader->preparsed);
    CloseHandle(reader->io.hEvent);
    CloseHandle(reader->handle);
    memset(reader, 0, sizeof(*reader));
}

static void poll_hid(FILE *log, HidReader *reader) {
    if (!reader->handle) return;
    DWORD got = 0;
    if (reader->pending) {
        if (!GetOverlappedResult(reader->handle, &reader->io, &got, FALSE)) {
            if (GetLastError() != ERROR_IO_INCOMPLETE) close_hid_reader(reader);
            return;
        }
        reader->pending = FALSE;
    } else if (!ReadFile(reader->handle, reader->report, reader->bytes, &got, &reader->io)) {
        if (GetLastError() == ERROR_IO_PENDING) reader->pending = TRUE;
        else close_hid_reader(reader);
        return;
    }
    if (got != reader->bytes) return;
    USAGE buttons[32];
    ULONG length = sizeof(buttons)/sizeof(buttons[0]), x = 0, y = 0;
    NTSTATUS b = HidP_GetUsages(HidP_Input, 9, 0, buttons, &length, reader->preparsed, reader->report, got);
    NTSTATUS sx = HidP_GetUsageValue(HidP_Input, 1, 0, 0x30, &x, reader->preparsed, reader->report, got);
    NTSTATUS sy = HidP_GetUsageValue(HidP_Input, 1, 0, 0x31, &y, reader->preparsed, reader->report, got);
    unsigned mask = 0;
    if (b == HIDP_STATUS_SUCCESS) {
        for (ULONG i = 0; i < length; i++) if (buttons[i] > 0 && buttons[i] <= 16) mask |= 1u << (buttons[i] - 1);
    }
    fprintf(log, "%s INPUT buttons=0x%04x rawX=%lu rawY=%lu status=%08lx/%08lx/%08lx\n", reader->name, mask,
            (unsigned long)x, (unsigned long)y, (unsigned long)b, (unsigned long)sx, (unsigned long)sy);
}

typedef struct {
    FILE *log;
    HWND window;
    LPDIRECTINPUT8A input;
    LPDIRECTINPUTDEVICE8A device;
    DWORD candidates;
    GUID device_id;
    BOOL device_present;
} InputStack;

/* Wine XInput enumerates the private WINEXINPUT interface, not the standard
 * HID interface. Observe both on the same prefix, with no registry writes. */
static const GUID winexinput_interface = {0x6c53d5fd, 0x6480, 0x440f,
                                          {0xb6, 0x18, 0x47, 0x67, 0x50, 0xc5, 0xe1, 0xa6}};

static void enumerate_interfaces(FILE *log, const char *label, const GUID *guid, HidReader *reader) {
    HDEVINFO devices = SetupDiGetClassDevsA(guid, NULL, NULL, DIGCF_PRESENT | DIGCF_DEVICEINTERFACE);
    if (devices == INVALID_HANDLE_VALUE) {
        fprintf(log, "%s SetupDiGetClassDevs error=%lu\n", label, (unsigned long)GetLastError());
        return;
    }
    DWORD count = 0, controllers = 0, described = 0;
    SP_DEVICE_INTERFACE_DATA iface = {.cbSize = sizeof(iface)};
    while (SetupDiEnumDeviceInterfaces(devices, NULL, guid, count, &iface)) {
        count++;
        DWORD bytes = 0;
        SetupDiGetDeviceInterfaceDetailA(devices, &iface, NULL, 0, &bytes, NULL);
        if (bytes < sizeof(SP_DEVICE_INTERFACE_DETAIL_DATA_A) || bytes > 16384) continue;
        PSP_DEVICE_INTERFACE_DETAIL_DATA_A detail = malloc(bytes);
        if (!detail) break;
        detail->cbSize = sizeof(*detail);
        if (SetupDiGetDeviceInterfaceDetailA(devices, &iface, detail, bytes, NULL, NULL)) {
            fprintf(log, "%s PATH %s\n", label, detail->DevicePath);
            HANDLE h = CreateFileA(detail->DevicePath, 0, FILE_SHARE_READ | FILE_SHARE_WRITE, NULL,
                                   OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, NULL);
            if (h != INVALID_HANDLE_VALUE) {
                if (guid == &winexinput_interface) {
                    HANDLE rw = CreateFileA(detail->DevicePath, GENERIC_READ | GENERIC_WRITE,
                                            FILE_SHARE_READ | FILE_SHARE_WRITE, NULL, OPEN_EXISTING,
                                            FILE_FLAG_OVERLAPPED | FILE_FLAG_NO_BUFFERING, NULL);
                    fprintf(log, "WINEXINPUT access with XInput flags=%lu\n",
                            rw == INVALID_HANDLE_VALUE ? (unsigned long)GetLastError() : 0ul);
                    if (rw != INVALID_HANDLE_VALUE) CloseHandle(rw);
                }
                HIDD_ATTRIBUTES attr = {.Size = sizeof(attr)};
                PHIDP_PREPARSED_DATA prep = NULL;
                HIDP_CAPS caps;
                if (HidD_GetAttributes(h, &attr) && HidD_GetPreparsedData(h, &prep)) {
                    if (HidP_GetCaps(prep, &caps) == HIDP_STATUS_SUCCESS) {
                        described++;
                        if (caps.UsagePage == 1 && (caps.Usage == 4 || caps.Usage == 5)) {
                            controllers++;
                            open_hid_reader(reader, label, detail->DevicePath, caps.InputReportByteLength);
                        }
                        fprintf(log, "%s CAPS vid=%04x pid=%04x page=%04x usage=%04x report=%u buttonCaps=%u valueCaps=%u\n",
                                label, attr.VendorID, attr.ProductID, caps.UsagePage, caps.Usage,
                                caps.InputReportByteLength, caps.NumberInputButtonCaps, caps.NumberInputValueCaps);
                    }
                    HidD_FreePreparsedData(prep);
                }
                CloseHandle(h);
            } else fprintf(log, "%s open error=%lu\n", label, (unsigned long)GetLastError());
        }
        free(detail);
    }
    DWORD end = GetLastError();
    fprintf(log, "%s SUMMARY present=%lu described=%lu controllers=%lu end=%lu\n", label, (unsigned long)count,
            (unsigned long)described, (unsigned long)controllers, (unsigned long)end);
    SetupDiDestroyDeviceInfoList(devices);
}

static void enumerate_pnp(FILE *log) {
    const char *services[] = {"winebus", "winehid", "xinput"};
    for (size_t i = 0; i < sizeof(services)/sizeof(services[0]); i++) {
        char key[128];
        snprintf(key, sizeof(key), "SYSTEM\\CurrentControlSet\\Services\\%s", services[i]);
        HKEY service;
        LSTATUS rc = RegOpenKeyExA(HKEY_LOCAL_MACHINE, key, 0, KEY_QUERY_VALUE, &service);
        char image[MAX_PATH] = {0};
        DWORD length = sizeof(image) - 1;
        if (rc == ERROR_SUCCESS) {
            RegQueryValueExA(service, "ImagePath", NULL, NULL, (BYTE *)image, &length);
            RegCloseKey(service);
        }
        fprintf(log, "PNP SERVICE %s status=%ld image=%s\n", services[i], rc, image);
    }
    HDEVINFO set = SetupDiGetClassDevsA(NULL, NULL, NULL, DIGCF_PRESENT | DIGCF_ALLCLASSES);
    if (set == INVALID_HANDLE_VALUE) return;
    SP_DEVINFO_DATA entry = {.cbSize = sizeof(entry)};
    for (DWORD i = 0; SetupDiEnumDeviceInfo(set, i, &entry); i++) {
        char id[512] = {0}, service[128] = {0}, compatible[512] = {0};
        if (!SetupDiGetDeviceInstanceIdA(set, &entry, id, sizeof(id), NULL)) continue;
        if (_strnicmp(id, "WINEBUS\\", 8) && _strnicmp(id, "WINEXINPUT\\", 11) &&
            !strstr(id, "VID_FACE") && !strstr(id, "VID_045E")) continue;
        SetupDiGetDeviceRegistryPropertyA(set, &entry, SPDRP_SERVICE, NULL, (BYTE *)service, sizeof(service) - 1, NULL);
        SetupDiGetDeviceRegistryPropertyA(set, &entry, SPDRP_COMPATIBLEIDS, NULL, (BYTE *)compatible, sizeof(compatible) - 2, NULL);
        ULONG flags = 0, problem = 0;
        CONFIGRET rc = CM_Get_DevNode_Status(&flags, &problem, entry.DevInst, 0);
        fprintf(log, "PNP DEVICE id=%s service=%s compatible=%s status=%lu flags=0x%08lx problem=%lu\n", id,
                service, compatible, (unsigned long)rc, (unsigned long)flags, (unsigned long)problem);
    }
    SetupDiDestroyDeviceInfoList(set);
}

static BOOL CALLBACK enum_directinput(const DIDEVICEINSTANCEA *instance, void *opaque) {
    InputStack *stack = opaque;
    stack->candidates++;
    fprintf(stack->log, "DINPUT DEVICE type=%08lx productGuidData1=%08lx instance=%s product=%s\n",
            (unsigned long)instance->dwDevType, (unsigned long)instance->guidProduct.Data1,
            instance->tszInstanceName, instance->tszProductName);
    if (stack->device) {
        if (!memcmp(&stack->device_id, &instance->guidInstance, sizeof(stack->device_id))) stack->device_present = TRUE;
        return DIENUM_CONTINUE;
    }
    LPDIRECTINPUTDEVICE8A device = NULL;
    HRESULT rc = IDirectInput8_CreateDevice(stack->input, &instance->guidInstance, &device, NULL);
    if (FAILED(rc)) {
        fprintf(stack->log, "DINPUT CreateDevice hr=%08lx\n", (unsigned long)rc);
        return DIENUM_CONTINUE;
    }
    DIDEVCAPS caps = {.dwSize = sizeof(caps)};
    if (SUCCEEDED(IDirectInputDevice8_GetCapabilities(device, &caps)))
        fprintf(stack->log, "DINPUT CAPS axes=%lu buttons=%lu pov=%lu\n", (unsigned long)caps.dwAxes,
                (unsigned long)caps.dwButtons, (unsigned long)caps.dwPOVs);
    rc = IDirectInputDevice8_SetDataFormat(device, &c_dfDIJoystick2);
    if (SUCCEEDED(rc)) rc = IDirectInputDevice8_SetCooperativeLevel(device, stack->window, DISCL_BACKGROUND | DISCL_NONEXCLUSIVE);
    DIPROPRANGE range = {{sizeof(range), sizeof(range.diph), 0, DIPH_DEVICE}, -32767, 32767};
    HRESULT range_rc = FAILED(rc) ? rc : IDirectInputDevice8_SetProperty(device, DIPROP_RANGE, &range.diph);
    fprintf(stack->log, "DINPUT setup hr=%08lx range hr=%08lx\n", (unsigned long)rc, (unsigned long)range_rc);
    if (FAILED(rc)) IDirectInputDevice8_Release(device);
    else {
        stack->device = device;
        stack->device_id = instance->guidInstance;
        stack->device_present = TRUE;
    }
    return DIENUM_CONTINUE;
}

static DWORD WINAPI review_input_stack(void *opaque) {
    HWND window = opaque;
    FILE *log = fopen("C:\\windows\\pr9-wine-input-stack.txt", "w");
    if (!log) return 1;
    setvbuf(log, NULL, _IONBF, 0);
    fputs("STACK START\n", log);
    GUID hid;
    HidD_GetHidGuid(&hid);
    HidReader hid_reader = {0}, xinput_reader = {0};
    enumerate_interfaces(log, "HID", &hid, &hid_reader);
    enumerate_interfaces(log, "WINEXINPUT", &winexinput_interface, &xinput_reader);
    enumerate_pnp(log);
    HRESULT com = CoInitializeEx(NULL, COINIT_MULTITHREADED);
    const DWORD start = GetTickCount();
    InputStack stack = {.log = log, .window = window};
    HRESULT rc = DirectInput8Create(GetModuleHandleA(NULL), DIRECTINPUT_VERSION, &IID_IDirectInput8A,
                                    (void **)&stack.input, NULL);
    fprintf(log, "DINPUT INIT hr=%08lx\n", (unsigned long)rc);
    BOOL seen = FALSE;
    DIJOYSTATE2 previous = {0};
    DWORD next_scan = 0;
    while (GetTickCount() - start < 130000 && IsWindow(window)) {
        DWORD elapsed = GetTickCount() - start;
        if (elapsed >= next_scan) {
            next_scan = elapsed + (elapsed < 15000 ? 1500 : 6000);
            enumerate_interfaces(log, "HID", &hid, &hid_reader);
            enumerate_interfaces(log, "WINEXINPUT", &winexinput_interface, &xinput_reader);
            enumerate_pnp(log);
            if (stack.input) {
                stack.candidates = 0;
                stack.device_present = FALSE;
                rc = IDirectInput8_EnumDevices(stack.input, DI8DEVCLASS_GAMECTRL, enum_directinput, &stack, DIEDFL_ATTACHEDONLY);
                if (SUCCEEDED(rc) && stack.device && !stack.device_present) {
                    IDirectInputDevice8_Release(stack.device);
                    stack.device = NULL;
                    seen = FALSE;
                }
                fprintf(log, "DINPUT SUMMARY controllers=%lu hr=%08lx\n", (unsigned long)stack.candidates, (unsigned long)rc);
            }
        }
        poll_hid(log, &hid_reader);
        poll_hid(log, &xinput_reader);
        if (stack.device) {
            DIJOYSTATE2 state = {0};
            IDirectInputDevice8_Poll(stack.device);
            rc = IDirectInputDevice8_GetDeviceState(stack.device, sizeof(state), &state);
            if (rc == DIERR_INPUTLOST || rc == DIERR_NOTACQUIRED) IDirectInputDevice8_Acquire(stack.device);
            if (SUCCEEDED(rc) && (!seen || memcmp(&state, &previous, sizeof(state)))) {
                unsigned button_mask = 0;
                for (unsigned i = 0; i < 16; i++)
                    if (state.rgbButtons[i] & 0x80) button_mask |= 1u << i;
                fprintf(log, "DINPUT STATE x=%ld y=%ld buttons=0x%04x pov=%lu\n", state.lX, state.lY,
                        button_mask, (unsigned long)state.rgdwPOV[0]);
                seen = TRUE;
                previous = state;
            }
        }
        Sleep(20);
    }
    close_hid_reader(&hid_reader);
    close_hid_reader(&xinput_reader);
    if (stack.device) IDirectInputDevice8_Release(stack.device);
    if (stack.input) IDirectInput8_Release(stack.input);
    if (SUCCEEDED(com)) CoUninitialize();
    fclose(log);
    return 0;
}
