#!/usr/bin/env python3
"""Verify binding rows are created by live Android InputReader button events."""
from contextlib import contextmanager
import re
import select
import subprocess
import time

from test_arm64_guest_about import OUT, PKG, adb, screenshot, tap, ui_target, wait_for

NAME = "PR9 Review USB Gamepad"
REMOTE = "/data/local/tmp/pr9-review-gamepad"


def target(id=None, text=None):
    return ui_target(f"{PKG}:id/{id}" if id else None, text)


def report_ready(process, expected):
    ready, _, _ = select.select([process.stdout], [], [], 8)
    assert ready, f"No reply from USB gamepad fixture: {expected}"
    assert process.stdout.readline().strip() == expected


@contextmanager
def publish_event_node():
    # redroid shares the kernel but its /dev is separate. A host uevent may
    # not create a node in that namespace. Expose just this test device by
    # its exact name and kernel-assigned input major/minor, not host input.
    command = ("for f in /sys/class/input/event*; do "
               "[ \"$(cat \"$f/device/name\" 2>/dev/null)\" = 'PR9 Review USB Gamepad' ] || continue; "
               "echo \"${f##*/} $(cat \"$f/dev\")\"; done")
    def find_event():
        entries = adb("shell", command).decode().splitlines()
        return next((m for entry in entries if (m := re.fullmatch(r"(event\d+) (\d+):(\d+)", entry.rstrip()))), None)
    match = wait_for("the virtual gamepad kernel event device", find_event, 15)
    event, major, minor = match.groups()
    node = f"/dev/input/{event}"
    created = False
    try:
        present = adb("shell", f"test -c {node} && echo yes || echo no").strip() == b"yes"
        if not present:
            adb("shell", "mkdir", "-p", "/dev/input")
            adb("shell", "mknod", node, "c", major, minor)
            created = True
            # Set ownership before publishing a fresh inotify create event.
            adb("shell", "chown", "root:input", node)
            adb("shell", "chmod", "660", node)
            adb("shell", "restorecon", node)
            adb("shell", "mv", node, node + ".pr9")
            adb("shell", "mv", node + ".pr9", node)
        yield
    finally:
        if created:
            adb("shell", "rm", "-f", node, node + ".pr9")


def review(process):
    def device():
        found = adb("shell", "dumpsys", "input")
        return found if NAME.encode() in found else None
    (OUT / "live-gamepad-input.txt").write_bytes(wait_for("real Android input-device enumeration", device, 30))
    adb("shell", "am", "start", "-n", f"{PKG}/.MainActivity", "--ez", "edit_input_controls", "true")
    tap(wait_for("add profile", lambda: target("BTAddProfile"), 45))
    tap(wait_for("profile name", lambda: target("EditText")))
    adb("shell", "input", "text", "Live-Gamepad-Review")
    if b"mInputShown=true" in adb("shell", "dumpsys", "input_method"):
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
    tap(wait_for("save named profile", lambda: target("BTConfirm")))
    controller = None
    for _ in range(7):
        controller = target("TVTitle", NAME)
        if controller is not None:
            break
        width, height = map(int, re.findall(rb"(\d+)x(\d+)", adb("shell", "wm", "size"))[-1])
        width, height = max(width, height), min(width, height)
        adb("shell", "input", "swipe", str(width * 3 // 4), str(height * 8 // 10),
            str(width * 3 // 4), str(height // 3), "400")
    assert controller is not None, "The enumerated input device did not appear as a connected controller"
    screenshot("live-gamepad-connected.png")
    tap(controller)
    wait_for("live binding activity", lambda: target(text=NAME))
    for button in ("a", "b"):
        label = "BUTTON " + button.upper()
        assert target("TVTitle", label) is None, f"Preexisting fixture mapping: {label}"
        process.stdin.write((button + "\n").encode())
        process.stdin.flush()
        report_ready(process, f"sent {button}".encode())
        wait_for(f"binding row from live {label} press", lambda: target("TVTitle", label))
    screenshot("live-gamepad-pressed-bindings.png")
    print("::notice::Live Linux input events produced Android BUTTON A and BUTTON B binding rows", flush=True)


if __name__ == "__main__":
    process = subprocess.Popen(["adb", "shell", "-T", REMOTE], stdin=subprocess.PIPE, stdout=subprocess.PIPE)
    try:
        report_ready(process, b"ready")
        with publish_event_node():
            review(process)
    finally:
        try:
            process.stdin.write(b"q\n")
            process.stdin.flush()
            process.wait(timeout=4)
        except (BrokenPipeError, subprocess.TimeoutExpired):
            process.kill()
            process.wait()
