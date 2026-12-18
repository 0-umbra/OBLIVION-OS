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


def center(rect):
    x1, y1, x2, y2 = rect
    return (x1 + x2) // 2, (y1 + y2) // 2


def tap_point(point):
    adb("shell", "input", "tap", str(point[0]), str(point[1]))


def tap(n):
    tap_point(center(bounds(n)))


def tap_id(id):
    def enabled(tree):
        view = node(tree, id)
        return view if view is not None and view.get("enabled") == "true" else None
    tap(wait_for(enabled, id))


def text_is(id, text, timeout=28):
    return wait_for(lambda tree: node(tree, id, text=text), text, timeout)


def document_point(tree, name):
    enabled = [n for n in tree.iter("node") if n.get("enabled") == "true"]
    title = next((n for n in enabled if n.get("text") in (name, Path(name).stem)), None)
    if title is not None:
        return center(bounds(title))
    # API 33 can expose a grid card's name on the card, solely on its preview
    # button, or both. The preview button opens a different action from picking.
    row = next((n for n in enabled if n.get("content-desc", "").startswith(name + ",")), None)
    preview = next((n for n in enabled if n.get("content-desc") == f"Preview the file {name}"), None)
    if preview is None:
        return center(bounds(row)) if row is not None else None
    if row is None:
        parents = {child: parent for parent in tree.iter() for child in parent}
        # Photo cards can lack item_root; the dir_list's direct child still
        # identifies the single card containing the named preview button.
        child = preview
        while (parent := parents.get(child)) is not None:
            if parent.get("resource-id", "").endswith(":id/dir_list"):
                if child is not preview and child.get("enabled") == "true":
                    row = child
                break
            if parent.get("resource-id", "").endswith(":id/item_root") and parent.get("enabled") == "true":
                row = parent
                break
            child = parent
    if row is None:
        return None
    x1, y1, x2, y2 = bounds(row)
    px1, py1, px2, py2 = bounds(preview)
    if not (px1 < x2 and px2 > x1 and py1 < y2 and py2 > y1):
        return center((x1, y1, x2, y2))
    regions = [(x1, y1, x2, py1), (x1, py2, x2, y2), (x1, y1, px1, y2), (px2, y1, x2, y2)]
    safe = [r for r in regions if r[2] - r[0] > 1 and r[3] - r[1] > 1]
    return center(max(safe, key=lambda r: (r[2] - r[0]) * (r[3] - r[1]))) if safe else None


def choose(id, name):
    print(f"::notice::Wallpaper test: choosing {name} through DocumentsUI", flush=True)
    tap_id(id)

    def picker_action(tree, actions):
        point = document_point(tree, name)
        if point is not None:
            return "document", point
        for action in actions:
            control = node(tree, desc=action)
            if control is not None and control.get("enabled") == "true":
                return action, center(bounds(control))
        return None

    action, point = wait_for(lambda tree: picker_action(tree, ("Show roots", "Hide roots")), "document picker")
    if action != "document":
        if action == "Show roots":
            tap_point(point)
        # Tap the text in the drawer, not the Downloads label in the toolbar.
        tap(wait_for(lambda tree: next((n for n in tree.iter("node") if n.get("text") == "Downloads" and
                                       n.get("resource-id", "").endswith(":id/title")), None), "Downloads root"))
        action, point = wait_for(lambda tree: picker_action(tree, ("List view",)), f"{name} or List view in Downloads")
        if action == "List view":
            tap_point(point)
            point = wait_for(lambda tree: document_point(tree, name), name)
    tap_point(point)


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


def blur_state(tree):
    slider = node(tree, "SBWallpaperBlur")
    value = node(tree, "TVWallpaperBlurValue")
    if slider is not None and slider.get("enabled") == "true" and value is not None:
        return slider, int(value.get("text").rstrip("%"))
    return None


def set_blur(target):
    slider, actual = wait_for(blur_state, "blur slider and value")
    if actual == target:
        return
    if slider.get("focused") != "true":
        x1, y1, x2, y2 = bounds(slider)
        y = str((y1 + y2) // 2)
        left, right = x1 + (x2 - x1) // 4, x1 + 3 * (x2 - x1) // 4
        start, end = (left, right) if actual <= 50 else (right, left)
        # Drag (rather than tap the track inside a ScrollView) and verify pointer input before keyboard steps.
        adb("shell", "input", "swipe", str(start), y, str(end), y, "360")
        slider, dragged = wait_for(blur_state, "blur after dragging")
        assert 0 < dragged < 100 and dragged != actual, f"Drag did not adjust blur: {actual}% → {dragged}%"
        actual = dragged
    for _ in range(4):
        if actual == target:
            return
        assert slider.get("focused") == "true", f"Blur slider lost focus at {actual}% (target {target}%)"
        # A drag may land between the 5-point keyboard steps. Snap via an endpoint,
        # but never send an extra key at a bound: Android uses it to move focus.
        endpoint = 100 if actual > 50 else 0
        destination = endpoint if actual % 5 and 0 < target < 100 else target
        delta = destination - actual
        key = "KEYCODE_DPAD_RIGHT" if delta > 0 else "KEYCODE_DPAD_LEFT"
        adb("shell", "input", "keyevent", *([key] * ((abs(delta) + 4) // 5)))
        slider, actual = wait_for(blur_state, "blur after keyboard adjustment")
    assert actual == target, f"Could not set blur to {target}%; last value was {actual}%"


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


def publish_fixture(local, name):
    remote = f"/sdcard/Download/{name}"
    adb("push", str(local), remote)
    adb("shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE", "-d", f"file://{remote}")


def test(files):
    adb("shell", "wm", "size", "1600x720")
    adb("shell", "mkdir", "-p", "/sdcard/Download")
    for local, name in zip(files[:3], NAMES[:3]):
        publish_fixture(local, name)

    open_wallpaper()
    choose("BTWallpaperImage", NAMES[0])
    text_is("TVWallpaperState", "Preview ready · Apply to set wallpaper")
    for value in (0, 25, 50, 75, 100, 50):
        set_blur(value)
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
    adb("shell", "rm", *(f"/sdcard/Download/{name}" for name in NAMES[1:3]))
    restart_at_home()
    open_wallpaper()
    text_is("TVWallpaperState", "Custom image wallpaper")
    print("::notice::Corrupt image rejected; 1080p image preview, Apply and restart passed", flush=True)

    # Publish the one video after the image scenario. Other fixture rows should
    # not push the video out of the short landscape Downloads viewport.
    publish_fixture(files[3], NAMES[3])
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
