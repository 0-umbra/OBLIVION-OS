#!/usr/bin/env python3
"""Drive the real File Manager on a disposable ADB-connected ARM64 Android host."""
import csv
from io import BytesIO, StringIO
from pathlib import Path
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

from PIL import Image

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


def ocr_target(word, name, *, below=None):
    with Image.open(BytesIO(screenshot(name))) as source:
        resized = source.resize((source.width * 2, source.height * 2), Image.Resampling.LANCZOS)
        image = BytesIO()
        resized.save(image, format="PNG")
    tsv = subprocess.check_output(["tesseract", "stdin", "stdout", "--psm", "11", "tsv"],
                                  input=image.getvalue(), stderr=subprocess.DEVNULL, timeout=15)
    words = []
    for row in csv.DictReader(StringIO(tsv.decode(errors="replace")), delimiter="\t"):
        text = row["text"].strip(".&…")
        if text:
            coords = tuple(int(row[key]) / 2 for key in ("left", "top", "width", "height"))
            words.append((text, *coords))
    for text, left, top, width, height in words:
        if text.casefold() != word.casefold():
            continue
        x, y = int(left + width / 2), int(top + height / 2)
        if below is not None:
            anchor_x, anchor_y = below
            if not (anchor_y + 4 < y < anchor_y + 60 and anchor_x - 30 < x < anchor_x + 100):
                continue
            # Distinguish the WFM item from Wine's "About Wine" item even
            # when sparse OCR emits each word as its own text block.
            if any(other.casefold() == "wine" and abs(other_y + other_h / 2 - y) <= height * .7
                   and left + width <= other_x < left + width + 36
                   for other, other_x, other_y, _, other_h in words):
                continue
        return x, y
    if below is not None:
        menu = [f"{text}@{int(x)},{int(y)}" for text, x, y, _, _ in words
                if below[0] - 35 <= x <= below[0] + 140 and below[1] - 15 <= y <= below[1] + 90]
        (OUT / "guest-help-region-ocr.txt").write_text("\n".join(menu), encoding="utf-8")
    return None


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
    tap(wait_for("Launch on the newly created container", lambda: ui_target(f"{PKG}:id/BTSelectedLaunch"), 100))
    wait_for("the ARM64 guest display activity", foreground_guest, 90)
    # The full desktop starts WFM itself. The session drawer offers an alternate
    # launch if the desktop appears without its initial File Manager window.
    help_menu = ocr_target("Help", "guest-desktop.png")
    if help_menu is None:
        time.sleep(12)
        help_menu = ocr_target("Help", "guest-desktop.png")
    if help_menu is None:
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        tap(wait_for("Open OBLIVION OS File Manager in the live session menu",
                     lambda: ui_target(text="Open OBLIVION OS File Manager"), 45))
        help_menu = wait_for("WFM Help menu", lambda: ocr_target("Help", "guest-file-manager.png"), 40)
    tap(help_menu)
    time.sleep(.6)
    about = ocr_target("About", "guest-file-manager-menu.png", below=help_menu)
    if about is None:
        region = OUT / "guest-help-region-ocr.txt"
        print("::notice::WFM Help region: " + " ".join(region.read_text().split())[:600], flush=True)
        raise RuntimeError("A standalone File Manager About item was not found below WFM Help")
    tap(about)
    time.sleep(1)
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
