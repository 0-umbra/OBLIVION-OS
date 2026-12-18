#!/usr/bin/env python3
"""Drive the real File Manager on a disposable ADB-connected ARM64 Android host."""
from pathlib import Path
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PKG = "com.oblivion.os"
REMOTE = "/sdcard/oblivion-guest-ui.xml"
OUT = Path(sys.argv[1])


def adb(*command):
    return subprocess.check_output(["adb", *command], stderr=subprocess.PIPE, timeout=20)


def wait_for(description, get, timeout=25):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        try:
            value = get()
            if value is not None:
                return value
        except (subprocess.SubprocessError, ET.ParseError):
            pass
        time.sleep(.5)
    raise RuntimeError(f"Timed out waiting for {description}")


def ui_tree():
    adb("shell", "rm", "-f", REMOTE)
    adb("shell", "uiautomator", "dump", REMOTE)
    return ET.fromstring(adb("exec-out", "cat", REMOTE))


def ui_target(id=None, text=None):
    tree = ui_tree()
    for n in tree.iter("node"):
        if n.get("enabled") != "true":
            continue
        if (id is None or n.get("resource-id") == id) and (text is None or n.get("text") == text):
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
            if x2 > x1 and y2 > y1:
                return (x1 + x2) // 2, (y1 + y2) // 2
    return None


def tap(point):
    adb("shell", "input", "tap", str(point[0]), str(point[1]))


def screenshot(name):
    png = adb("exec-out", "screencap", "-p")
    (OUT / name).write_bytes(png)
    return png


def foreground_guest():
    out = adb("shell", "dumpsys", "activity", "activities").decode(errors="replace")
    return True if any("ResumedActivity" in row and f"{PKG}/.XServerDisplayActivity" in row
                       for row in out.splitlines()) else None


def test():
    assert adb("shell", "getprop", "ro.product.cpu.abi").strip() == b"arm64-v8a"
    assert adb("shell", "uname", "-m").strip() == b"aarch64"
    adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
    adb("shell", "wm", "dismiss-keyguard")
    adb("shell", "settings", "put", "system", "accelerometer_rotation", "0")
    adb("shell", "settings", "put", "system", "user_rotation", "1")
    # Match Android's saved acknowledgement on this disposable emulator.
    adb("shell", "settings", "put", "secure", "immersive_mode_confirmations", "confirmed")
    adb("shell", "am", "start", "-n", f"{PKG}/.MainActivity")

    def installation_complete():
        cmd = ("exec-out", "run-as", PKG, "cat", "files/rootfs/.winlator/.rfs_version")
        return True if adb(*cmd).strip().isdigit() else None

    wait_for("the real RootFS installation marker", installation_complete, 190)
    print("::notice::Native ARM64 Android booted the OBLIVION OS launcher and installed its guest RootFS", flush=True)

    def open_editor():
        # Android's one-time immersive help is modal on this image. Tap only
        # its explicit acknowledgement; never click through arbitrary dialogs.
        acknowledgement = ui_target(text="GOT IT") if ui_target(text="Viewing full screen") else None
        if acknowledgement is not None:
            tap(acknowledgement)
            return None
        confirm = ui_target(f"{PKG}:id/BTConfirm")
        if confirm is not None:
            return confirm
        create = ui_target(f"{PKG}:id/BTEmptyCreate")
        if create is not None:
            tap(create)
        return None

    tap(wait_for("Create confirmation after RootFS installation", open_editor, 35))
    wait_for("the newly created container", lambda: ui_target(f"{PKG}:id/BTSelectedLaunch"), 100)
    # Launch the probe through the same private app activity used for guest
    # shortcuts. It opens the real WFM process and invokes its About command.
    # This avoids accidentally selecting the unrelated Wine desktop About.
    home = adb("shell", "run-as", PKG, "pwd").decode().strip()
    windows = f"{home}/files/rootfs/home/xuser-1/.wine/drive_c/windows"
    adb("push", sys.argv[2], "/data/local/tmp/oblivion-check-about.exe")
    adb("shell", "run-as", PKG, "cp", "/data/local/tmp/oblivion-check-about.exe", f"{windows}/check-about.exe")
    launch = adb("shell", "run-as", PKG, "am", "start", "-n", f"{PKG}/.XServerDisplayActivity",
                 "--ei", "container_id", "1", "--es", "exec_path", f"{windows}/check-about.exe").decode().strip()
    print(launch, flush=True)
    if "Error" in launch or "Exception" in launch:
        raise RuntimeError(f"Could not launch the guest test program: {launch}")
    wait_for("the ARM64 guest display activity", foreground_guest, 90)

    def verified_controls():
        visible = adb("exec-out", "run-as", PKG, "cat", f"{windows}/wfm-about-controls.txt").decode()
        if all(line in visible for line in ("Visible About control 109: OBLIVION OS File Manager",
                                            "Visible About control 110: Version 1.0",
                                            "Visible About control 111: OBLIVION OS integration by 0_umbra")):
            return visible
        return None

    visible = wait_for("all three visible Win32 controls in the guest WFM dialog", verified_controls, 80)
    (OUT / "wfm-about-controls.txt").write_text(visible, encoding="utf-8")
    for line in visible.splitlines():
        print("::notice::" + line, flush=True)
    capture = subprocess.run([sys.executable, "tools/capture_arm64_file_manager_about.py", str(OUT)],
                             text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    print(capture.stdout, end="", flush=True)
    if capture.returncode != 0:
        report = OUT / "file-manager-about-ocr.txt"
        if report.is_file():
            lines = " ".join(report.read_text().split())
            print("::notice::Screen OCR: " + lines[:900].replace("%", "%25"), flush=True)
        raise RuntimeError(capture.stdout.strip() or "ARM64 dialog capture did not verify")
    print("::notice::Verified the actual File Manager About inside OBLIVION OS on native ARM64 Android", flush=True)


try:
    test()
except Exception as error:
    print(f"::error::Native ARM64 Android guest verification: {error}", flush=True)
    try:
        screenshot("guest-test-failure.png")
    except (subprocess.SubprocessError, OSError):
        pass
    try:
        tree = ui_tree()
        (OUT / "guest-test-failure.xml").write_bytes(ET.tostring(tree, encoding="utf-8"))
        labels = [n.get("text") or n.get("resource-id").split("/")[-1]
                  for n in tree.iter("node") if n.get("text") or n.get("resource-id")]
        print("::notice::Visible Android controls: " + ", ".join(dict.fromkeys(labels))[:550], flush=True)
        for row in adb("shell", "logcat", "-d", "-s", "OBLIVION-Startup:V").decode(errors="replace").splitlines()[-10:]:
            print("::notice::" + row.replace("%", "%25"), flush=True)
    except (subprocess.SubprocessError, OSError, ET.ParseError):
        pass
    raise
