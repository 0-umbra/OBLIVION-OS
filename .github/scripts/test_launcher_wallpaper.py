#!/usr/bin/env python3
"""Exercise real launcher Apply and Android 13 DocumentsUI on a disposable emulator.

Run after the stock screenshot script has seeded its presentation-only container.
This is a launcher test; it cannot start Wine or serve as ARM64 device evidence.
"""
import re
import struct
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET
import zlib
from pathlib import Path

PKG = "com.oblivion.os"
PREFS = f"shared_prefs/{PKG}_preferences.xml"
OUT = Path(sys.argv[1])
REMOTE_XML = "/sdcard/oblivion-wallpaper-ui.xml"
NAMES = ["Oblivion-wallpaper-4K.png", "Oblivion-wallpaper-1080p.png",
         "Oblivion-wallpaper-broken.png", "Oblivion-wallpaper-1080p.mp4"]


def adb(*args, capture=True):
    return subprocess.run(["adb", *args], check=True, capture_output=capture, timeout=25).stdout


def ui():
    try:
        message = adb("shell", "uiautomator", "dump", REMOTE_XML)
        if b"dumped to" in message:
            return ET.fromstring(adb("exec-out", "cat", REMOTE_XML))
    except (ET.ParseError, subprocess.CalledProcessError, subprocess.TimeoutExpired):
        pass
    return ET.Element("empty")


def node(tree, id=None, *, text=None, desc=None):
    return next((n for n in tree.iter("node") if
                 (id is None or n.get("resource-id") == f"{PKG}:id/{id}") and
                 (text is None or n.get("text") == text) and
                 (desc is None or n.get("content-desc") == desc)), None)


def wait_for(predicate, description, timeout=28):
    end = time.monotonic() + timeout
    while True:
        tree = ui()
        result = predicate(tree)
        if result is not None:
            return result
        if time.monotonic() >= end:
            texts = [n.get("text") or n.get("content-desc") for n in tree.iter("node")]
            raise AssertionError(f"Timed out waiting for {description}. UI: {texts}")
        time.sleep(.3)


def bounds(n):
    assert n.get("enabled") == "true", n.attrib
    return tuple(map(int, re.findall(r"\d+", n.get("bounds"))))


def tap(n):
    x1, y1, x2, y2 = bounds(n)
    adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))


def tap_id(id):
    def enabled(tree):
        view = node(tree, id)
        return view if view is not None and view.get("enabled") == "true" else None
    tap(wait_for(enabled, id))


def text_is(id, text, timeout=28):
    return wait_for(lambda tree: node(tree, id, text=text), text, timeout)


def choose(id, name):
    print(f"::notice::Wallpaper test: choosing {name} through DocumentsUI", flush=True)
    tap_id(id)
    def is_document(n):
        # API 33 DocumentsUI grid rows put the filename, size and date in one description.
        return n.get("text") in (name, Path(name).stem) or n.get("content-desc", "").startswith(name + ",")

    def document(tree):
        return next((n for n in tree.iter("node") if is_document(n)), None)

    entry = wait_for(lambda tree: next((n for n in (document(tree), node(tree, desc="Show roots"),
                                                   node(tree, desc="Hide roots"), node(tree, text="Downloads"))
                                       if n is not None), None), "document picker")
    if not is_document(entry):
        if entry.get("content-desc") == "Show roots":
            tap(entry)
        # Tap the text in the drawer, not the Downloads label in the toolbar.
        tap(wait_for(lambda tree: next((n for n in tree.iter("node") if n.get("text") == "Downloads" and
                                       n.get("resource-id", "").endswith(":id/title")), None), "Downloads root"))
        entry = wait_for(document, name)
    tap(entry)


def preferences():
    doc = ET.fromstring(adb("exec-out", "run-as", PKG, "cat", PREFS))
    return {n.get("name"): n.get("value", n.text or "") for n in doc}


def apply(kind, blur=0):
    tap_id("BTWallpaperApply")
    text_is("TVWallpaperState", "Wallpaper applied", 35)
    prefs = preferences()
    assert prefs["home_wallpaper_type"] == str(kind), prefs
    assert prefs["home_wallpaper_blur"] == str(blur), prefs
    uri = prefs["home_wallpaper_uri"]
    if kind:
        assert re.fullmatch(r"oblivion-wallpaper:import-\d+\.(image|video)", uri), uri
    else:
        assert not uri, uri
    return "files/launcher-wallpapers/" + uri.split(":", 1)[1] if uri else None


def set_blur(target):
    tree = ui()
    if node(tree, "TVWallpaperBlurValue", text=f"{target}%") is not None:
        return
    n = wait_for(lambda tree: node(tree, "SBWallpaperBlur"), "blur slider")
    if n.get("focused") != "true":
        x1, y1, x2, y2 = bounds(n)
        y = str((y1 + y2) // 2)
        # Drag (rather than tap the track inside a ScrollView) and verify pointer input before keyboard steps.
        adb("shell", "input", "swipe", str(x1 + (x2 - x1) // 4), y, str(x1 + 3 * (x2 - x1) // 4), y, "360")
        after = wait_for(lambda tree: node(tree, "TVWallpaperBlurValue"), "blur after dragging")
        actual = int(after.get("text").rstrip("%"))
        assert 0 < actual < 100, f"Drag did not adjust blur: {actual}%, bounds {n.get('bounds')}"
    # Arrow keys provide exact checkpoints independently of screen density and thumb geometry.
    adb("shell", "input", "keyevent", *(["KEYCODE_DPAD_LEFT"] * 20))
    text_is("TVWallpaperBlurValue", "0%")
    if target:
        adb("shell", "input", "keyevent", *(["KEYCODE_DPAD_RIGHT"] * (target // 5)))
        text_is("TVWallpaperBlurValue", f"{target}%")


def screenshot(filename):
    time.sleep(.7)
    data = adb("exec-out", "screencap", "-p")
    assert data.startswith(b"\x89PNG")
    (OUT / filename).write_bytes(data)


def chunk(kind, data):
    return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))


def image(path, width, height, colors):
    # Deterministic high-contrast stripes, with real encoded 4K/1080p bounds.
    row = b"\x00" + b"".join(bytes(colors[(x * 16 // width) % len(colors)]) for x in range(width))
    path.write_bytes(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)) +
                     chunk(b"IDAT", zlib.compress(row * height)) + chunk(b"IEND", b""))


def image_size(data):
    if data.startswith(b"\x89PNG\r\n\x1a\n"):
        return struct.unpack(">II", data[16:24])
    assert data[:2] == b"\xff\xd8"
    cursor = 2
    while cursor < len(data):
        assert data[cursor] == 255
        marker = data[cursor + 1]
        length = int.from_bytes(data[cursor + 2:cursor + 4], "big")
        if marker in (0xc0, 0xc1, 0xc2):
            h, w = struct.unpack(">HH", data[cursor + 5:cursor + 9])
            return w, h
        cursor += 2 + length
    raise AssertionError("No JPEG dimensions in staged wallpaper")


def restart_at_home():
    adb("shell", "am", "force-stop", PKG)
    adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity")
    wait_for(lambda tree: node(tree, "BTSelectedLaunch"), "launcher after restart")


def open_wallpaper():
    tap_id("RailSettings")
    tap_id("RailWallpaper")


def test(files):
    adb("shell", "wm", "size", "1600x720")
    adb("shell", "mkdir", "-p", "/sdcard/Download")
    for local, name in zip(files, NAMES):
        adb("push", str(local), f"/sdcard/Download/{name}")
        adb("shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE", "-d", f"file:///sdcard/Download/{name}")

    open_wallpaper()
    choose("BTWallpaperImage", NAMES[0])
    text_is("TVWallpaperState", "Preview ready · Apply to set wallpaper")
    for value in (0, 25, 50, 75, 100, 50):
        set_blur(value)
        text_is("TVWallpaperBlurValue", f"{value}%")
    tap_id("BTWallpaperPreview")
    tap_id("BTDialogBack")
    stored = apply(1, 50)
    assert image_size(adb("exec-out", "run-as", PKG, "cat", stored)) == (1440, 810)
    adb("shell", "rm", f"/sdcard/Download/{NAMES[0]}")
    restart_at_home()
    open_wallpaper()
    text_is("TVWallpaperState", "Custom image wallpaper")
    text_is("TVWallpaperBlurValue", "50%")
    screenshot("09_wallpaper_4k_blur.png")
    print("::notice::4K image import, preview, 0/25/50/75/100 blur and restart passed", flush=True)

    choose("BTWallpaperImage", NAMES[2])
    text_is("TVWallpaperState", "Could not decode this image. Try a valid JPEG, PNG or WebP.")
    assert preferences()["home_wallpaper_uri"].endswith(stored.split("/")[-1])
    choose("BTWallpaperImage", NAMES[1])
    text_is("TVWallpaperState", "Preview ready · Apply to set wallpaper")
    set_blur(0)
    tap_id("BTWallpaperPreview")
    tap_id("BTDialogBack")
    stored = apply(1)
    assert image_size(adb("exec-out", "run-as", PKG, "cat", stored)) == (1440, 810)
    restart_at_home()
    open_wallpaper()
    text_is("TVWallpaperState", "Custom image wallpaper")
    print("::notice::Corrupt image rejected; 1080p image preview, Apply and restart passed", flush=True)

    choose("BTWallpaperVideo", NAMES[3])
    text_is("TVWallpaperState", "Preview ready · Apply to set wallpaper", 40)
    tap_id("BTWallpaperPreview")
    text_is("TVWallpaperPreviewHint", "Muted looping video")
    print("::notice::1080p video produced a frame in the modal preview", flush=True)
    screenshot("10_wallpaper_video_preview.png")
    tap_id("BTDialogBack")
    stored = apply(2)
    restart_at_home()
    pid = adb("shell", "pidof", PKG).decode().strip()
    end = time.monotonic() + 18
    while b"Video wallpaper rendered a frame" not in adb("logcat", "-d", "--pid", pid, "-s", "OBLIVION-Wallpaper:D"):
        assert time.monotonic() < end, "Video did not render after launcher restart"
        time.sleep(.6)
    open_wallpaper()
    tap_id("BTWallpaperPreview")
    text_is("TVWallpaperPreviewHint", "Muted looping video")
    adb("shell", "am", "send-trim-memory", PKG, "RUNNING_CRITICAL")
    text_is("TVWallpaperPreviewHint", "Showing a still frame to save memory.")
    tap_id("BTDialogBack")
    print("::notice::1080p video Apply, restart, and trim-memory poster passed", flush=True)

    adb("shell", "run-as", PKG, "rm", stored)
    restart_at_home()
    open_wallpaper()
    text_is("TVWallpaperState", "Could not read the selected file. Choose an available local copy.")
    tap_id("BTWallpaperReset")
    apply(0)
    restart_at_home()
    open_wallpaper()
    text_is("TVWallpaperState", "Default OBLIVION artwork")
    text_is("TVWallpaperBlurValue", "0%")
    assert b"Process: " + PKG.encode() + b"," not in adb("logcat", "-b", "crash", "-d")
    print("::notice::Missing private video and default reset passed", flush=True)


with tempfile.TemporaryDirectory(prefix="oblivion-wallpaper-fixtures-") as directory:
    paths = [Path(directory) / name for name in NAMES]
    image(paths[0], 3840, 2160, [(15, 49, 78), (32, 131, 138), (234, 173, 69)])
    image(paths[1], 1920, 1080, [(78, 28, 62), (163, 61, 56), (253, 153, 76)])
    paths[2].write_bytes(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", 64, 64, 8, 2, 0, 0, 0)) +
                         chunk(b"IDAT", b"Invalid compressed pixel data") + chunk(b"IEND", b""))
    paths[3] = Path(__file__).resolve().parents[1] / "fixtures/launcher-wallpaper.mp4"
    try:
        test(paths)
    except Exception as error:
        # Preserve the exact failed assertion in GitHub's checks API as well as the runner log.
        trace = error.__traceback__
        while trace.tb_next is not None:
            trace = trace.tb_next
        details = getattr(error, "stderr", None)
        if isinstance(details, bytes):
            details = details.decode(errors="replace").strip()
        message = f"{type(error).__name__} in {trace.tb_frame.f_code.co_name}: {error} {details or ''}"
        print(f"::error file=.github/scripts/test_launcher_wallpaper.py,line={trace.tb_lineno}::" +
              message.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A"), flush=True)
        screenshot("99_wallpaper_test_failure.png")
        raise
    finally:
        adb("shell", "rm", "-f", REMOTE_XML, *(f"/sdcard/Download/{name}" for name in NAMES))
