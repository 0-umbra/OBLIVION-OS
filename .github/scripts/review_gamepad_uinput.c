/* Disposable CI virtual USB gamepad; sends no events until given a command. */
#include <errno.h>
#include <fcntl.h>
#include <linux/input.h>
#include <linux/uinput.h>
#include <stdio.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <unistd.h>

static void check(int result, const char *stage) {
    if (result < 0) { perror(stage); exit(1); }
}

static void send_event(int fd, uint16_t type, uint16_t code, int value) {
    struct input_event event = {.type=type, .code=code, .value=value};
    if (write(fd, &event, sizeof(event)) != (ssize_t)sizeof(event)) {
        perror("send event"); exit(1);
    }
}

int main(int argc, char **argv) {
    int xbox_identity = argc == 2 && strcmp(argv[1], "xbox-id") == 0;
    int high_pid = argc == 2 && strcmp(argv[1], "high-pid") == 0;
    if (argc > 2 || (argc == 2 && !xbox_identity && !high_pid)) return 2;
    int fd = open("/dev/uinput", O_WRONLY | O_CLOEXEC);
    check(fd, "open uinput");
    check(ioctl(fd, UI_SET_EVBIT, EV_KEY), "EV_KEY");
    check(ioctl(fd, UI_SET_KEYBIT, BTN_SOUTH), "BTN_SOUTH");
    check(ioctl(fd, UI_SET_KEYBIT, BTN_EAST), "BTN_EAST");
    check(ioctl(fd, UI_SET_EVBIT, EV_ABS), "EV_ABS");
    check(ioctl(fd, UI_SET_ABSBIT, ABS_X), "ABS_X");
    check(ioctl(fd, UI_SET_ABSBIT, ABS_Y), "ABS_Y");
    struct uinput_user_dev device = {0};
    snprintf(device.name, sizeof(device.name), "PR9 Review USB Gamepad");
    device.id.bustype = BUS_USB;
    device.id.vendor = xbox_identity ? 0x045e : high_pid ? 0x1a2b : 0xface;
    device.id.product = xbox_identity ? 0x028e : high_pid ? 0xbeef : 0x0009;
    device.id.version = 1;
    device.absmax[ABS_X] = device.absmax[ABS_Y] = 32767;
    device.absmin[ABS_X] = device.absmin[ABS_Y] = -32767;
    check(write(fd, &device, sizeof(device)) == (ssize_t)sizeof(device) ? 0 : -1, "uinput device");
    check(ioctl(fd, UI_DEV_CREATE), "create gamepad");
    printf("ready\n");
    fflush(stdout);
    int ch;
    while ((ch = getchar()) != EOF && ch != 'q') {
        if (ch != 'a' && ch != 'b' && ch != 'r' && ch != 'u') continue;
        uint16_t type = (ch == 'a' || ch == 'b') ? EV_KEY : EV_ABS;
        uint16_t code = ch == 'a' ? BTN_SOUTH : ch == 'b' ? BTN_EAST : ch == 'r' ? ABS_X : ABS_Y;
        int value = type == EV_KEY ? 1 : ch == 'r' ? 30000 : -30000;
        send_event(fd, type, code, value);
        send_event(fd, EV_SYN, SYN_REPORT, 0);
        usleep(450000);
        send_event(fd, type, code, 0);
        send_event(fd, EV_SYN, SYN_REPORT, 0);
        printf("sent %c\n", ch);
        fflush(stdout);
    }
    check(ioctl(fd, UI_DEV_DESTROY), "remove gamepad");
    return close(fd) < 0;
}
