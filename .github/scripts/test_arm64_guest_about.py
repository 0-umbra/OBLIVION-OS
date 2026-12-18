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


def ui_target(id=None, text=None):
    adb("shell", "uiautomator", "dump", REMOTE)
    tree = ET.fromstring(adb("exec-out", "cat", REMOTE))
    for n in tree.iter("node"):
        if n.get("enabled") != "true":
            continue
        if (id is None or n.get("resource-id") == f"{PKG}:id/{id}") and (text is None or n.get("text") == text):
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


def ocr_target(word, name):
    with Image.open(BytesIO(screenshot(name))) as source:
        resized = source.resize((source.width * 2, source.height * 2), Image.Resampling.LANCZOS)
        image = BytesIO()
        resized.save(image, format="PNG")
    tsv = subprocess.check_output(["tesseract", "stdin", "stdout", "--psm", "11", "tsv"],
                                  input=image.getvalue(), stderr=subprocess.DEVNULL, timeout=15)
    for row in csv.DictReader(StringIO(tsv.decode(errors="replace")), delimiter="\t"):
        if row["text"].strip(".&…").casefold() == word.casefold():
            left, top, width, height = (int(row[key]) for key in ("left", "top", "width", "height"))
            return (left + width // 2) // 2, (top + height // 2) // 2
    return None


def foreground_guest():
    out = adb("shell", "dumpsys", "activity", "activities").decode(errors="replace")
    return True if any("ResumedActivity" in row and f"{PKG}/.XServerDisplayActivity" in row
                       for row in out.splitlines()) else None


def test():
    assert adb("shell", "getprop", "ro.product.cpu.abi").strip() == b"arm64-v8a"
    assert adb("shell", "uname", "-m").strip() == b"aarch64"
    adb("shell", "am", "start", "-n", f"{PKG}/.MainActivity")
    tap(wait_for("the real launcher system installation and Create action", lambda: ui_target("BTEmptyCreate"), 160))
    tap(wait_for("Create confirmation", lambda: ui_target("BTConfirm")))
    tap(wait_for("Launch on the newly created container", lambda: ui_target("BTSelectedLaunch"), 100))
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
    tap(wait_for("WFM Help > About", lambda: ocr_target("About", "guest-file-manager-menu.png")))
    time.sleep(1)
    subprocess.run([sys.executable, "tools/capture_arm64_file_manager_about.py", str(OUT)], check=True)
    print("::notice::Verified the actual File Manager About inside OBLIVION OS on native ARM64 Android", flush=True)


try:
    test()
except Exception as error:
    print(f"::error::Native ARM64 Android guest verification: {error}", flush=True)
    try:
        screenshot("guest-test-failure.png")
    except (subprocess.SubprocessError, OSError):
        pass
    raise
