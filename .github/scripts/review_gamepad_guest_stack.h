/* Diagnostic-only Wine HID and DirectInput observation, independent of XInput acceptance. */
#define DIRECTINPUT_VERSION 0x0800
#define COBJMACROS
#include <dinput.h>
#include <setupapi.h>
#include <hidsdi.h>
#include <hidpi.h>

typedef struct {
    FILE *log;
    HWND window;
    LPDIRECTINPUT8A input;
    LPDIRECTINPUTDEVICE8A device;
    DWORD candidates;
} InputStack;

static void enumerate_hid(FILE *log) {
    GUID hid;
    HidD_GetHidGuid(&hid);
    HDEVINFO devices = SetupDiGetClassDevsA(&hid, NULL, NULL, DIGCF_PRESENT | DIGCF_DEVICEINTERFACE);
    if (devices == INVALID_HANDLE_VALUE) {
        fprintf(log, "HID SetupDiGetClassDevs error=%lu\n", (unsigned long)GetLastError());
        return;
    }
    DWORD count = 0, controllers = 0, described = 0;
    SP_DEVICE_INTERFACE_DATA iface = {.cbSize = sizeof(iface)};
    while (SetupDiEnumDeviceInterfaces(devices, NULL, &hid, count, &iface)) {
        count++;
        DWORD bytes = 0;
        SetupDiGetDeviceInterfaceDetailA(devices, &iface, NULL, 0, &bytes, NULL);
        if (bytes < sizeof(SP_DEVICE_INTERFACE_DETAIL_DATA_A) || bytes > 16384) continue;
        PSP_DEVICE_INTERFACE_DETAIL_DATA_A detail = malloc(bytes);
        if (!detail) break;
        detail->cbSize = sizeof(*detail);
        if (SetupDiGetDeviceInterfaceDetailA(devices, &iface, detail, bytes, NULL, NULL)) {
            fprintf(log, "HID PATH %s\n", detail->DevicePath);
            HANDLE h = CreateFileA(detail->DevicePath, 0, FILE_SHARE_READ | FILE_SHARE_WRITE, NULL,
                                   OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, NULL);
            if (h != INVALID_HANDLE_VALUE) {
                HIDD_ATTRIBUTES attr = {.Size = sizeof(attr)};
                PHIDP_PREPARSED_DATA prep = NULL;
                HIDP_CAPS caps;
                if (HidD_GetAttributes(h, &attr) && HidD_GetPreparsedData(h, &prep)) {
                    if (HidP_GetCaps(prep, &caps) == HIDP_STATUS_SUCCESS) {
                        described++;
                        if (caps.UsagePage == 1 && (caps.Usage == 4 || caps.Usage == 5)) controllers++;
                        fprintf(log, "HID CAPS vid=%04x pid=%04x page=%04x usage=%04x report=%u buttonCaps=%u valueCaps=%u\n",
                                attr.VendorID, attr.ProductID, caps.UsagePage, caps.Usage,
                                caps.InputReportByteLength, caps.NumberInputButtonCaps, caps.NumberInputValueCaps);
                    }
                    HidD_FreePreparsedData(prep);
                }
                CloseHandle(h);
            } else fprintf(log, "HID open error=%lu\n", (unsigned long)GetLastError());
        }
        free(detail);
    }
    DWORD end = GetLastError();
    fprintf(log, "HID SUMMARY present=%lu described=%lu controllers=%lu end=%lu\n", (unsigned long)count,
            (unsigned long)described, (unsigned long)controllers, (unsigned long)end);
    SetupDiDestroyDeviceInfoList(devices);
}

static BOOL CALLBACK enum_directinput(const DIDEVICEINSTANCEA *instance, void *opaque) {
    InputStack *stack = opaque;
    stack->candidates++;
    fprintf(stack->log, "DINPUT DEVICE type=%08lx productGuidData1=%08lx instance=%s product=%s\n",
            (unsigned long)instance->dwDevType, (unsigned long)instance->guidProduct.Data1,
            instance->tszInstanceName, instance->tszProductName);
    if (stack->device) return DIENUM_CONTINUE;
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
    else stack->device = device;
    return DIENUM_CONTINUE;
}

static DWORD WINAPI review_input_stack(void *opaque) {
    HWND window = opaque;
    FILE *log = fopen("C:\\windows\\pr9-wine-input-stack.txt", "w");
    if (!log) return 1;
    setvbuf(log, NULL, _IONBF, 0);
    fputs("STACK START\n", log);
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
            next_scan = elapsed + 12000;
            enumerate_hid(log);
            if (stack.input) {
                stack.candidates = 0;
                rc = IDirectInput8_EnumDevices(stack.input, DI8DEVCLASS_GAMECTRL, enum_directinput, &stack, DIEDFL_ATTACHEDONLY);
                fprintf(log, "DINPUT SUMMARY controllers=%lu hr=%08lx\n", (unsigned long)stack.candidates, (unsigned long)rc);
            }
        }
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
    if (stack.device) IDirectInputDevice8_Release(stack.device);
    if (stack.input) IDirectInput8_Release(stack.input);
    if (SUCCEEDED(com)) CoUninitialize();
    fclose(log);
    return 0;
}
