#!/usr/bin/env python3
"""Boot the disposable client with a single host uinput device and verify guest XInput."""
import os
from pathlib import Path
import re
import select
import subprocess
import sys
import time

from test_arm64_guest_about import OUT, PKG, adb, create_container, exit_guest, foreground_guest, screenshot, wait_for

NAME = "PR9 Review USB Gamepad"


def report_ready(process, expected):
    ready, _, _ = select.select([process.stdout], [], [], 8)
    assert ready, f"No reply from USB gamepad fixture: {expected!r}"
    actual = process.stdout.readline().strip()
    assert actual == expected, (expected, actual)


def kernel_node():
    for event in sorted(Path("/sys/class/input").glob("event*")):
        try:
            if (event / "device/name").read_text().strip() == NAME:
                major, minor = (event / "dev").read_text().strip().split(":")
                assert re.fullmatch(r"event\d+", event.name) and major.isdigit() and minor.isdigit()
                return event.name, major, minor
        except FileNotFoundError:
            continue
    return None


def prepare(proc, probe_apk):
    report_ready(proc, b"ready")
    event, major, minor = wait_for("host kernel node for the exact virtual gamepad name", kernel_node, 15)
    print(f"::notice::Linux uinput created {NAME} as {event} ({major}:{minor})", flush=True)
    root = Path(os.environ["RUNNER_TEMP"]) / "pr9-review-input"
    root.mkdir()
    node = str(root / event)
    subprocess.run(["sudo", "mknod", "-m", "660", node, "c", major, minor], check=True)
    subprocess.run(["sudo", "chown", "0:1004", node], check=True)
    env = dict(os.environ, OBLIVION_REVIEW_INPUT_DIR=str(root), ANDROID_SERIAL="127.0.0.1:5555")
    os.environ["ANDROID_SERIAL"] = env["ANDROID_SERIAL"]
    subprocess.run(["bash", ".github/scripts/prepare_arm64_android.sh"], check=True, env=env)
    remote = "/dev/input/" + event
    if adb("shell", f"test -c {remote} && echo present || echo absent").strip() == b"absent":
        # Android init can recreate /dev after Docker sets up its mounts. In
        # that case publish only our fixture's known kernel node as root.
        adb("shell", "mkdir", "-p", "/dev/input")
        adb("shell", "mknod", "-m", "660", remote, "c", major, minor)
        adb("shell", "chown", "0:1004", remote)
        adb("shell", "restorecon", remote)
        adb("shell", "mv", remote, remote + ".pr9")
        adb("shell", "mv", remote + ".pr9", remote)
        print(f"::notice::Republished the exact kernel fixture node as {remote}", flush=True)
    (OUT / "virtual-android-input-nodes.txt").write_bytes(adb("shell", "ls", "-lZ", "/dev/input"))
    try:
        caps = adb("shell", "getevent", "-lp", remote)
    except subprocess.CalledProcessError as error:
        reason = b"\n".join((error.output or b"", error.stderr or b"")).strip().decode(errors="replace")
        (OUT / "virtual-android-kernel-device.txt").write_text(reason + "\n")
        raise RuntimeError(f"Android cannot read {remote}: {reason or error}") from error
    (OUT / "virtual-android-kernel-device.txt").write_bytes(caps)
    assert NAME.encode() in caps, f"{remote} is not the named kernel fixture"
    def device():
        found = adb("shell", "dumpsys", "input")
        (OUT / "virtual-android-input-reader.txt").write_bytes(found)
        reader = found.partition(b"Input Reader State:")[2].partition(b"Input Dispatcher State:")[0]
        return found if NAME.encode() in reader else None
    wait_for("Android InputReader/Dispatcher enumeration of the bound gamepad", device, 35)
    print("::notice::Android enumerated the exact virtual gamepad", flush=True)
    adb("install", "-g", probe_apk)
    return remote


def probe(proc, path, remote):
    drive = create_container()
    windows = drive + "/windows"
    target = windows + "/pr9-gamepad-probe.exe"
    adb("push", path, "/data/local/tmp/pr9-gamepad-probe.exe")
    adb("shell", "run-as", PKG, "cp", "/data/local/tmp/pr9-gamepad-probe.exe", target)
    adb("shell", "am", "start", "-n", f"{PKG}/.XServerDisplayActivity", "--ei", "container_id", "1", "--es", "exec_path", target)
    wait_for("Wine probe's guest Activity", foreground_guest, 65)

    def mark(phrase, timeout=22):
        def read():
            report = adb("exec-out", "run-as", PKG, "cat", windows + "/pr9-gamepad-probe.txt").decode(errors="replace")
            (OUT / "windows-xinput-probe.txt").write_text(report)
            if "FAIL" in report:
                raise AssertionError(report)
            return report if phrase in report else None
        return wait_for(f"Windows XInput event {phrase}", read, timeout)

    with (OUT / "android-gamepad-events.txt").open("wb") as log:
        capture = subprocess.Popen(["adb", "shell", "getevent", "-lt", remote], stdout=log, stderr=subprocess.STDOUT)
        try:
            mark("READY slot=", 65)
            screenshot("windows-gamepad-ready.png")
            for key, expected in (("a", "A_UP"), ("r", "RIGHT_CENTER"), ("u", "UP_CENTER")):
                proc.stdin.write((key + "\n").encode())
                proc.stdin.flush()
                report_ready(proc, f"sent {key}".encode())
                mark("PASS " + expected)
            result = mark("PASS COMPLETE")
            print(result, flush=True)
            screenshot("windows-gamepad-complete.png")
        finally:
            capture.terminate()
            capture.wait(timeout=6)
    kernel = (OUT / "android-gamepad-events.txt").read_text()
    assert ("BTN_SOUTH" in kernel or "BTN_A" in kernel) and "ABS_X" in kernel and "ABS_Y" in kernel, kernel
    exit_guest()
    print("::notice::Verified Android's virtual gamepad and guest XInput A/down-up, right/center, up/center", flush=True)


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    process = subprocess.Popen(["sudo", "-n", sys.argv[2]], stdin=subprocess.PIPE, stdout=subprocess.PIPE)
    try:
        remote = prepare(process, sys.argv[3])
        probe(process, sys.argv[4], remote)
    except Exception as error:
        line = str(error).splitlines()[0] if str(error) else type(error).__name__
        print(f"::error::Guest gamepad verification stopped: {line}", flush=True)
        raise
    finally:
        try:
            process.stdin.write(b"q\n")
            process.stdin.flush()
            process.wait(timeout=4)
        except (BrokenPipeError, subprocess.TimeoutExpired):
            process.terminate()
            process.wait(timeout=8)


if __name__ == "__main__":
    main()
