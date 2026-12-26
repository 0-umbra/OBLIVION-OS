#!/usr/bin/env python3
"""Exercise real launcher Apply and Android 13 DocumentsUI on a disposable emulator.

Run after the stock screenshot script has seeded its presentation-only container.
This is a launcher test; it cannot start Wine or serve as ARM64 device evidence.
"""
from io import BytesIO
from statistics import median

from PIL import Image, ImageChops, ImageStat

import json
import math
import os
from concurrent.futures import ThreadPoolExecutor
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

FIXTURES = Path(__file__).resolve().parents[1] / "fixtures"
MATRIX = ("oblivion-baseline-360p15.mp4", "oblivion-main-720p30.mp4", "oblivion-high-720p24.mp4",
          "oblivion-high10-360p24.mp4")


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


LAUNCHER_DESTINATIONS = {"RailContainers", "RailShortcuts", "RailInputControls", "RailSettings", "RailDiagnostics", "RailAbout"}


def tap_id(id):
    if id in LAUNCHER_DESTINATIONS and node(ui(), id) is None:
        tap_id("LauncherSettings")

    def enabled(tree):
        view = node(tree, id)
        return view if view is not None and view.get("enabled") == "true" else None
    tap(wait_for(enabled, id))


def text_is(id, text, timeout=28):
    return wait_for(lambda tree: node(tree, id, text=text), text, timeout)


def container_row(name):
    """The height-bounded picker intentionally shows only a few rows at once."""
    tree = wait_for(lambda t: t if node(t, "RecyclerView") is not None else None, "opened container picker")
    for _ in range(12):
        row = node(tree, "TVTitle", text=name)
        if row is not None:
            return row
        x1, y1, x2, y2 = bounds(node(tree, "RecyclerView"))
        x = (x1 + x2) // 2
        distance = y2 - y1
        assert distance > 20, "Container picker has no scrollable viewport"
        adb("shell", "input", "swipe", str(x), str(y2 - distance // 5), str(x), str(y1 + distance // 5), "320")
        time.sleep(.3)
        tree = ui()
        if node(tree, "RecyclerView") is None:
            tree = wait_for(lambda t: t if node(t, "RecyclerView") is not None else None, "picker after scroll")
    raise AssertionError(f"Container {name!r} was missing after scrolling the picker")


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


def choose(id, name, picker_capture=None):
    print(f"Wallpaper test: choosing {name} through DocumentsUI", flush=True)
    if id is not None:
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
    if picker_capture is not None:
        screenshot(picker_capture)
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


def capture():
    data = adb("exec-out", "screencap", "-p")
    return data, Image.open(BytesIO(data)).convert("RGB")


def video_changes(label, timeout=32):
    # The fixture's center bar alternates blue/yellow; the two outer bars are
    # static. Read actual compositor pixels, not timestamps or decoder logs.
    phases = []
    observed = set()
    start = time.monotonic()
    end = start + timeout
    phase_times = []
    while time.monotonic() < end:
        data, frame = capture()
        x, y = frame.width // 2, frame.height * 53 // 100
        r, g, b = [median(pixel[i] for pixel in frame.crop((x - 8, y - 8, x + 8, y + 8)).getdata())
                   for i in range(3)]
        observed.add((r, g, b))
        # Home adds a translucent launcher scrim on top of the dim overlay.
        phase = "blue" if b - r > 12 else "yellow" if r - b > 30 and g - b > 18 else None
        if phase and (not phases or phase != phases[-1]):
            phases.append(phase)
            phase_times.append(round(time.monotonic() - start, 2))
            evidence = OUT / "motion"
            evidence.mkdir(exist_ok=True)
            (evidence / f"{label}-{len(phases)}-{phase}.png").write_bytes(data)
            if len(phases) == 4:
                print(f"::notice::{label} composited video frames: {' → '.join(phases)}", flush=True)
                return {"displayed_phases": phases, "capture_times_s": phase_times}
        time.sleep(.18)
    pid = adb("shell", "pidof", PKG).decode().strip()
    events = adb("logcat", "-d", "--pid", pid, "-s", "OBLIVION-Wallpaper:D").decode().splitlines()[-10:]
    raise AssertionError(f"{label}: expected four alternating displayed frames, saw {phases}; "
                         f"RGB samples {sorted(observed)[:24]}; frame log {events}")


def trace_since(previous, role):
    return [line.split(f": {role} ", 1)[1] for line in media_trace()
            if line not in previous and f": {role} " in line]


def wait_trace(previous, role, text, timeout=45):
    end = time.monotonic() + timeout
    while True:
        events = trace_since(previous, role)
        result = next((event for event in events if text in event), None)
        if result is not None:
            return result
        assert time.monotonic() < end, (role, text, events)
        time.sleep(.25)


def critical_cycle(role):
    previous = set(media_trace())
    out = adb("shell", "am", "send-trim-memory", PKG, "RUNNING_CRITICAL").decode()
    assert "error" not in out.lower(), out
    wait_trace(previous, role, "trim using still, Android level=15", 10)
    # The buffer must be destroyed, not just covered by the poster.
    wait_trace(previous, role, "surface destroyed matched=false", 10)
    # Check that the critical path really releases before any recreation.
    time.sleep(1.5)
    assert not any(line.startswith("attach ") for line in trace_since(previous, role))
    wait_trace(previous, role, "trim recovery resuming saved source")
    wait_trace(previous, role, "advancing texture")
    events = trace_since(previous, role)
    for stage in ("release ", "trim using still", "trim recovery", "attach ", "advancing texture"):
        assert any(line.startswith(stage) for line in events), (stage, events)
    indices = [next(i for i, row in enumerate(events) if row.startswith(stage)) for stage in (
        "release ", "trim using still", "trim recovery", "attach ", "advancing texture")]
    assert indices == sorted(indices), events
    assert "valid=true" in events[indices[3]], events
    assert not any("compatibility export" in line for line in events), events
    print(f"::notice::{role} critical trim released decoder/texture, waited for memory, then latched fresh frames", flush=True)
    return events


def verify_memory_recovery():
    source = FIXTURES / "launcher-wallpaper.mp4"
    evidence = {}
    try:
        publish_fixture(source, NAMES[3])
        open_wallpaper()
        choose("BTWallpaperVideo", NAMES[3])
        outcome = wait_for(import_outcome, "terminal direct video import", 115)
        assert playable_preview(outcome), ("Preview was not playable", outcome, media_trace()[-15:])
        evidence["preview_before"] = video_changes("recovery-preview-before")
        evidence["preview_events"] = critical_cycle("preview")
        text_is("TVWallpaperPreviewHint", "Muted looping video")
        evidence["preview_after"] = video_changes("recovery-preview-after")
        tap_id("BTDialogBack")
        stored = apply(2)
        original = source.read_bytes()
        assert adb("exec-out", "run-as", PKG, "cat", stored) == original, "Recovery fixture should keep original bytes"
        adb("shell", "rm", "-f", f"/sdcard/Download/{NAMES[3]}")
        # Fresh process makes the second OS-injected trim independent of any
        # ActivityManager trim level remembered from the Preview case.
        restart_at_home()
        pid = adb("shell", "pidof", PKG).strip()
        evidence["home_before"] = video_changes("recovery-home-before")
        evidence["home_events"] = critical_cycle("home")
        evidence["home_after"] = video_changes("recovery-home-after")
        previous = set(media_trace())
        adb("shell", "input", "keyevent", "KEYCODE_HOME")
        wait_trace(previous, "home", "surface destroyed", 12)
        foreground_launcher()
        assert adb("shell", "pidof", PKG).strip() == pid
        wait_for(lambda t: node(t, "BTSelectedLaunch"), "Home restored after background")
        wait_trace(previous, "home", "advancing texture")
        evidence["home_resume"] = video_changes("recovery-home-resumed")
        evidence["home_resume_events"] = trace_since(previous, "home")
        assert adb("exec-out", "run-as", PKG, "cat", stored) == original
        assert preferences()["home_wallpaper_uri"].endswith(stored.split("/")[-1])

        # Repeat with an actual Media3 conversion. Remove the DocumentsUI copy
        # before recovery so reading the import document cannot satisfy the test.
        input_video = FIXTURES / "wallpaper-compat" / "avc-1080p60.mp4"
        publish_fixture(input_video, input_video.name)
        open_wallpaper()
        choose("BTWallpaperVideo", input_video.name)
        outcome = wait_for(import_outcome, "prepared video import", 115)
        assert playable_preview(outcome), ("Prepared recovery fixture not playable", outcome)
        tap_id("BTDialogBack")
        prepared_path = apply(2)
        prepared = adb("exec-out", "run-as", PKG, "cat", prepared_path)
        assert prepared != input_video.read_bytes() and len(prepared) > 1000
        adb("shell", "rm", "-f", f"/sdcard/Download/{input_video.name}")
        restart_at_home()
        previous = set(media_trace())
        # The composited source is abstract, so compare visible pixel changes
        # rather than expecting the blue/yellow phases of the original fixture.
        evidence["prepared_before"] = detailed_motion("memory-prepared-before.png")
        evidence["prepared_events"] = critical_cycle("home")
        assert not any("compatibility export" in line for line in media_trace() if line not in previous)
        evidence["prepared_after"] = detailed_motion("memory-prepared-after.png")
        assert adb("exec-out", "run-as", PKG, "cat", prepared_path) == prepared
        assert preferences()["home_wallpaper_uri"].endswith(prepared_path.split("/")[-1])
    finally:
        (OUT / "wallpaper-memory-recovery.json").write_text(json.dumps(evidence, indent=2) + "\n")
        (OUT / "wallpaper-memory.log").write_text("\n".join(media_trace()) + "\n")
        adb("shell", "rm", "-f", f"/sdcard/Download/{NAMES[3]}")


def compare_sharp_image(original):
    # Samples lie inside color runs (edges can legitimately be filtered).
    # Account for the default 14% dim layer separately from blur.
    source = Image.open(original).convert("RGB")
    colors = set(source.crop((0, 0, source.width, 1)).getdata())
    dim = 255 - (14 * 255 // 100)
    expected = [tuple(round(value * dim / 255) for value in c) for c in colors]
    data, frame = capture()
    pixels = [frame.getpixel((x, frame.height // 2)) for x in range(frame.width // 10, frame.width * 9 // 10)]
    counts = [sum(max(abs(a - b) for a, b in zip(rgb, color)) <= 2 for rgb in pixels) for color in expected]
    assert min(counts) > len(pixels) / 8 and sum(counts) > len(pixels) * .9, (expected, counts, len(pixels))
    (OUT / "11_wallpaper_sharp_comparison.png").write_bytes(data)
    print(f"::notice::Sharp 0% blur render matched original PNG stripe colors (2-channel-value tolerance): {counts}", flush=True)


def foreground_launcher():
    # Match a launcher-icon launch so Android brings the existing task forward.
    return adb("shell", "am", "start", "-W", "-a", "android.intent.action.MAIN", "-c",
               "android.intent.category.LAUNCHER", "-f", "0x10200000", "-n", f"{PKG}/.MainActivity")


def restart_at_home():
    adb("shell", "am", "force-stop", PKG)
    foreground_launcher()
    wait_for(lambda tree: node(tree, "BTSelectedLaunch"), "launcher after restart")


def open_wallpaper():
    tap_id("RailSettings")
    tap_id("RailWallpaper")


def publish_fixture(local, name):
    remote = f"/sdcard/Download/{name}"
    adb("push", str(local), remote)
    adb("shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE", "-d", f"file://{remote}")


def density_scale():
    values = re.findall(rb"(?:Physical|Override) density:\s*(\d+)", adb("shell", "wm", "density"))
    assert values, "Android did not report its display density"
    return int(values[-1]) / 160


def assert_about_links(tree):
    scale = density_scale()
    url = bounds(node(tree, "TVAboutRepository"))
    licenses = bounds(node(tree, "BTOpenLicenses"))
    # The style is 48dp, not 96px on every display. Allow one pixel for
    # display rounding without accepting actually clipped hit targets.
    assert licenses[3] - licenses[1] >= round(48 * scale) - 1, (licenses, scale)
    assert url[3] - url[1] >= round(12 * scale) and url[3] <= licenses[1], (url, licenses, scale)


def verify_android_about():
    tap_id("RailAbout")
    dialog = wait_for(lambda tree: tree if node(tree, "BTOpenLicenses") is not None else None, "About OBLIVION OS")
    texts = [n.get("text", "") for n in dialog.iter("node")]
    for text in ("About OBLIVION OS", "OBLIVION OS", "A focused Android workspace for running compatible Windows software.",
                 "https://github.com/0-umbra/OBLIVION-OS", "Developed by 0_umbra"):
        assert text in texts, texts
    assert node(dialog, "TVAppVersion").get("text"), texts
    assert_about_links(dialog)
    assert not any("winlator" in t.lower() for t in texts), texts
    tap_id("BTOpenLicenses")
    wait_for(lambda tree: next((n for n in tree.iter("node") if "LGPL" in n.get("text", "")), None), "upstream LGPL attribution")
    tap_id("BTDialogBack")
    tap_id("BTDialogBack")
    print("::notice::Android About product identity and separate upstream notices passed", flush=True)


def ensure_landscape(label):
    data, frame = capture()
    (OUT / "orientation").mkdir(exist_ok=True)
    (OUT / "orientation" / f"{label}.png").write_bytes(data)
    assert frame.width > frame.height, (label, frame.size)
    return frame


def is_branded_start_frame(frame):
    w, h = frame.size
    # The real starting window is flat void with a bright central lockup.
    # Ignore system bars and don't mistake the home task or a black flash for it.
    edge_points = [(w // 8, h // 4), (w * 7 // 8, h // 4),
                   (w // 8, h * 3 // 4), (w * 7 // 8, h * 3 // 4)]
    void = (14, 13, 20)
    if not all(max(abs(a - b) for a, b in zip(frame.getpixel(p), void)) <= 5 for p in edge_points):
        return False
    center = frame.crop((w // 3, h // 4, w * 2 // 3, h * 3 // 4)).resize((120, 120))
    return sum(min(r, g, b) > 150 for r, g, b in center.getdata()) >= 38


def launch_and_sample(label):
    directory = OUT / "startup"
    directory.mkdir(exist_ok=True)
    for mode in ("cold", "warm"):
        if mode == "cold":
            adb("shell", "am", "force-stop", PKG)
        else:
            adb("shell", "input", "keyevent", "KEYCODE_HOME")
        branded = False
        with ThreadPoolExecutor(max_workers=1) as executor:
            start = executor.submit(foreground_launcher)
            for index in range(10):
                if index >= 4 and start.done():
                    break
                data, frame = capture()
                (directory / f"{label}-{mode}-{index}.png").write_bytes(data)
                if not branded and is_branded_start_frame(frame):
                    branded = True
                    (directory / f"{label}-{mode}-system-lockup.png").write_bytes(data)
            (directory / f"{label}-{mode}-am.txt").write_bytes(start.result())
        if mode == "cold":
            print(f"::notice::{label} cold-start platform lockup sampled: {branded}", flush=True)
        wait_for(lambda t: node(t, "LauncherSettings"), "ready launcher after " + mode + " start")
        ensure_landscape(f"startup-{label}-{mode}")


def verify_movable_dock(vertical_only=False):
    targets = ("BTWorkspacePicker", "BTSelectedLaunch", "WorkspaceViewport", "WorkspaceDockColumn")
    tree = wait_for(lambda t: t if all(node(t, id) is not None for id in targets) else None,
                    "launcher panel and its viewport")
    assert node(tree, "BTMoveWorkspace") is None and node(tree, text="Stopped") is None
    assert node(tree, "LauncherSettings") is not None and node(tree, "RailSettings") is None and node(tree, "PremiumTaskbar") is None
    x, y = center(bounds(node(tree, "BTWorkspacePicker")))
    old_launch = center(bounds(node(tree, "BTSelectedLaunch")))
    left, top, right, bottom = bounds(node(tree, "WorkspaceViewport"))
    dl, dt, dr, db = bounds(node(tree, "WorkspaceDockColumn"))
    # Move into the largest available gap measured inside the app window,
    # which can differ from global display coordinates on redroid.
    gaps = [(dt - top, 1, -1), (bottom - db, 1, 1)]
    if not vertical_only:
        gaps.extend(((dl - left, 0, -1), (right - dr, 0, 1)))
    room, axis, direction = max(gaps)
    assert room > 90, (room, (left, top, right, bottom), (dl, dt, dr, db))
    travel = min(260, room // 2)
    endpoint = [x, y]
    endpoint[axis] += direction * travel
    adb("shell", "input", "swipe", str(x), str(y), str(endpoint[0]), str(endpoint[1]), "460")
    still = ui()
    assert node(still, text="Choose a container") is None
    assert center(bounds(node(still, "BTSelectedLaunch"))) == old_launch, "quick movement dragged the dock"
    ex, ey = endpoint
    adb("shell", f"input motionevent DOWN {x} {y}; sleep 1.2; "
                 f"input motionevent MOVE {ex} {ey}; input motionevent UP {ex} {ey}")
    assert center(bounds(node(ui(), "BTSelectedLaunch"))) == old_launch, "1.2s hold dragged too early"
    adb("shell", f"input motionevent DOWN {x} {y}; sleep 2.2; "
                 f"input motionevent MOVE {ex} {ey}; input motionevent UP {ex} {ey}")

    def displaced(tree):
        button = node(tree, "BTSelectedLaunch")
        if button is None:
            return None
        position = center(bounds(button))
        return position if (position[axis] - old_launch[axis]) * direction > travel * .3 else None

    moved_launch = wait_for(displaced, f"launch action to move together with its panel (axis={axis}, room={room})")
    key = ("launcher_dock_x", "launcher_dock_y")[axis]
    recorded = preferences()[key]
    assert 0 < float(recorded) < 1, recorded
    screenshot("home_dock_dragged.png")
    tap_id("RailSettings")
    tap_id("WorkspaceHome")
    wait_for(displaced, "persisted launcher position after navigation")
    assert preferences()[key] == recorded
    print(f"::notice::Whole launcher panel moved from {old_launch} to {moved_launch} with normalized position persisted", flush=True)


def verify_editor(native=False):
    drag_failure = None
    # wm user-rotation writes WindowManager's display policy directly. Writing
    # Settings.System.USER_ROTATION can leave the emulator's existing lock in effect.
    adb("shell", "wm", "set-ignore-orientation-request", "false")
    adb("shell", "wm", "fixed-to-user-rotation", "disabled")
    adb("shell", "wm", "size", "720x1600")
    try:
        for orientation, rotation in (("landscape-device", "1"), ("portrait-device", "0")):
            adb("shell", "wm", "user-rotation", "lock", rotation)
            time.sleep(1)
            launch_and_sample(orientation)
            ensure_landscape(f"launcher-{orientation}")
            if rotation == "1":
                try:
                    verify_movable_dock()
                except AssertionError as failure:
                    if not native:
                        raise
                    # Keep this orthogonal check from suppressing device codec evidence.
                    drag_failure = failure
                    print(f"::error::Native dock drag failed: {failure}", flush=True)
            for operation, entry, title in (("create", "menu_item_add", "Build your Windows space"),
                                             ("edit", "BTSelectedEdit", "Refine this space")):
                print(f"Checking {operation} with {orientation} rotation", flush=True)
                tap_id(entry)
                text_is("TVFormTitle", title)
                screen = ensure_landscape(f"editor-{operation}-{orientation}")
                tree = wait_for(lambda t: t if node(t, "ETName") is not None and node(t, "BTConfirm") is not None else None,
                                "Essentials name field and action dock")
                name_field = node(tree, "ETName")
                x1, y1, x2, y2 = bounds(node(tree, "ContainerEditor"))
                assert x2 - x1 >= screen.width * .75, (screen.size, (x1,y1,x2,y2))
                assert y2 - y1 >= screen.height * .75, (screen.size, (x1,y1,x2,y2))
                (OUT / f"editor_{operation}_{orientation}.xml").write_bytes(ET.tostring(tree, encoding="utf-8"))
                if operation == "create":
                    created = name_field.get("text")
                    identifier = int(created.rsplit("-", 1)[1])
                    saved_name = created
                else:
                    assert name_field.get("text") == created, name_field.attrib
                    tap(name_field)
                    adb("shell", "input", "keyevent", "KEYCODE_MOVE_END")
                    adb("shell", "input", "text", "-edited")
                    saved_name = created + "-edited"
                    text_is("ETName", saved_name)
                    if b"mInputShown=true" in adb("shell", "dumpsys", "input_method"):
                        adb("shell", "input", "keyevent", "KEYCODE_BACK")
                screenshot(f"editor_{operation}_{orientation}.png")
                ax1, ay1, ax2, ay2 = bounds(node(tree, "BTConfirm"))
                tx1,ty1,tx2,ty2 = bounds(node(tree, "Toolbar"))
                assert (tx1+tx2)//2 < ax1 < ax2 <= tx2 and ty1 <= ay1 < ay2 <= ty2 <= y1
                assert node(tree, "BTCancel") is None

                wine = wait_for(lambda tree: next((n for n in tree.iter("node") if
                              n.get("content-desc") == "Wine Configuration" or n.get("text") == "WINE CONFIGURATION"), None), "pinned Wine tab")
                tap(wine)
                tree = wait_for(lambda t: t if node(t, "ETName") is None and node(t, "BTConfirm") is not None else None,
                                "Wine tab with persistent action dock")
                assert node(tree, "BTCancel") is None
                tap_id("BTConfirm")
                wait_for(lambda t: node(t, "BTWorkspacePicker"), "container dock after save", 60)
                tap_id("BTWorkspacePicker")
                row = container_row(saved_name)
                data = adb("exec-out", "run-as", PKG, "cat", f"files/rootfs/home/xuser-{identifier}/.container")
                assert json.loads(data)["name"] == saved_name, data
                screenshot(f"container_picker_{operation}_{orientation}.png")
                if operation == "create":
                    tap(row)
                    text_is("TVSelectedName", created)
                else:
                    adb("shell", "input", "keyevent", "KEYCODE_BACK")
                wait_for(lambda t: t if node(t, text="Choose a container") is None else None,
                         "closed picker after selection or Back")
                assert node(ui(), text="Stopped") is None
                screenshot(f"home_dock_{operation}_{orientation}.png")
            tap_id("RailSettings")
            settings = wait_for(lambda t: t if node(t, "SettingsScroll") is not None and node(t, "BTConfirm") is not None else None,
                                "settings scroll and separate Save action")
            assert bounds(node(settings, "BTConfirm"))[2] <= bounds(node(settings, "SettingsTabs"))[0], "Save must be in the workspace rail"
            ensure_landscape(f"settings-{orientation}")
            tap_id("RailAbout")
            wait_for(lambda t: node(t, "BTDialogBack"), "About dialog")
            about = wait_for(lambda t: t if node(t, "BTOpenLicenses") is not None and node(t, "TVAboutRepository") is not None
                             else None, "initial About links")
            ensure_landscape(f"dialog-{orientation}")
            assert_about_links(about)
            tap_id("BTDialogBack")
            tap_id("RailContainers")
            ensure_landscape(f"return-to-launcher-{orientation}")
            # Probe system gestures in a separate, unsaved editor. On gesture
            # navigation this may legitimately send the task Home; it must
            # not contaminate the Create/Save assertions above.
            print(f"Checking the bottom system gesture with {orientation} rotation", flush=True)
            tap_id("BTSelectedEdit")
            text_is("TVFormTitle", "Refine this space")
            _, editor = capture()
            (OUT / f"navigation-{orientation}.txt").write_bytes(
                adb("shell", "settings", "get", "secure", "navigation_mode") + b"\n"
                + adb("shell", "dumpsys", "window", "displays"))
            x = str(editor.width // 2)
            adb("shell", "input", "swipe", x, str(editor.height - 1), x, str(editor.height - 90), "270")
            # Give Android's gesture/Recents transition time to settle before
            # bringing the task forward, otherwise Home can win the race.
            time.sleep(1)
            (OUT / f"editor_navigation_{orientation}.png").write_bytes(capture()[0])
            (OUT / f"editor_navigation_resume_{orientation}.txt").write_bytes(foreground_launcher())
            text_is("TVFormTitle", "Refine this space")
            ensure_landscape(f"editor-after-system-edge-gesture-{orientation}")
            adb("shell", "input", "keyevent", "KEYCODE_BACK")
            print(f"::notice::Create, Edit, Settings, About and launcher stayed landscape with {orientation} rotation", flush=True)
    finally:
        adb("shell", "wm", "user-rotation", "lock", "1")
        adb("shell", "wm", "size", "1600x720")

    return drag_failure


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
    assert adb("exec-out", "run-as", PKG, "cat", stored) == files[0].read_bytes()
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
    assert adb("exec-out", "run-as", PKG, "cat", stored) == files[1].read_bytes()
    adb("shell", "rm", *(f"/sdcard/Download/{name}" for name in NAMES[1:3]))
    restart_at_home()
    open_wallpaper()
    text_is("TVWallpaperState", "Custom image wallpaper")
    tap_id("BTWallpaperPreview")
    time.sleep(1)
    compare_sharp_image(files[1])
    tap_id("BTDialogBack")
    print("Corrupt image rejected; 1080p image preview, Apply and restart passed", flush=True)

    # Publish the one video after the image scenario. Other fixture rows should
    # not push the video out of the short landscape Downloads viewport.
    publish_fixture(files[3], NAMES[3])
    choose("BTWallpaperVideo", NAMES[3])
    outcome = wait_for(import_outcome, "terminal direct video import", 115)
    assert playable_preview(outcome), outcome
    video_changes("preview")
    screenshot("10_wallpaper_video_preview.png")
    tap_id("BTDialogBack")
    stored = apply(2)
    assert adb("exec-out", "run-as", PKG, "cat", stored) == files[3].read_bytes()
    adb("shell", "rm", f"/sdcard/Download/{NAMES[3]}")
    tap_id("RailContainers")
    wait_for(lambda tree: node(tree, "BTSelectedLaunch"), "Containers after applying video")
    video_changes("home-after-apply")
    pid = adb("shell", "pidof", PKG).strip()
    adb("shell", "input", "keyevent", "KEYCODE_HOME")
    time.sleep(2)
    foreground_launcher()
    assert adb("shell", "pidof", PKG).strip() == pid, "Expected a same-process resume"
    wait_for(lambda tree: node(tree, "BTSelectedLaunch"), "Containers after resume")
    video_changes("home-after-background-resume")
    open_wallpaper()
    tap_id("RailContainers")
    video_changes("home-after-settings")
    adb("shell", "input", "keyevent", "KEYCODE_SLEEP")
    time.sleep(1)
    power = adb("shell", "dumpsys", "power")
    (OUT / "wallpaper-locked-power.txt").write_bytes(power)
    assert b"mWakefulness=Asleep" in power or b"mWakefulness=Dozing" in power, "Display did not enter sleep/doze"
    adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
    adb("shell", "wm", "dismiss-keyguard")
    foreground_launcher()
    wait_for(lambda tree: node(tree, "BTSelectedLaunch"), "Containers after waking display")
    video_changes("home-after-display-wake")
    restart_at_home()
    video_changes("home-after-process-restart")
    open_wallpaper()
    # A supported extension with invalid video bytes must leave the applied
    # source intact. Use the real picker, not a mocked storage error.
    corrupt = files[2].with_suffix(".mp4")
    corrupt.write_bytes(b"OBLIVION intentionally invalid MP4 fixture\n")
    publish_fixture(corrupt, corrupt.name)
    choose("BTWallpaperVideo", corrupt.name)
    def rejected(tree):
        state = node(tree, "TVWallpaperState")
        if state is not None and any(word in state.get("text", "").lower() for word in ("could not", "cannot play")):
            return state
        return None
    wait_for(rejected, "rejected corrupt MP4 with a visible message")
    assert adb("exec-out", "run-as", PKG, "cat", stored) == files[3].read_bytes()
    screenshot("12_corrupt_video_rollback.png")
    adb("shell", "rm", f"/sdcard/Download/{corrupt.name}")
    print("::notice::Corrupt MP4 rejected without replacing the applied video", flush=True)
    for strength in (25, 50, 0):
        set_blur(strength)
        tap_id("BTWallpaperPreview")
        text_is("TVWallpaperPreviewHint", "Muted looping video")
        video_changes(f"preview-blur-{strength}")
        tap_id("BTDialogBack")
        assert apply(2, blur=strength) == stored, "Blur must not rewrite the applied video"
        assert adb("exec-out", "run-as", PKG, "cat", stored) == files[3].read_bytes()
        tap_id("RailContainers")
        video_changes(f"home-blur-{strength}")
        open_wallpaper()

    # Test a fresh playback interval. The preceding image/video and UI-dump
    # workload can trigger its own genuine low-memory notification in CI.
    restart_at_home()
    open_wallpaper()
    tap_id("BTWallpaperPreview")
    text_is("TVWallpaperPreviewHint", "Muted looping video")
    before_trim = set(media_trace())
    adb("shell", "am", "send-trim-memory", PKG, "RUNNING_CRITICAL")
    # Use release/teardown evidence here. A UI dump on a loaded runner can
    # arrive after the temporary poster has already recovered to live video.
    wait_trace(before_trim, "preview", "trim using still, Android level=15", 10)
    wait_trace(before_trim, "preview", "surface destroyed matched=false", 10)
    tap_id("BTDialogBack")
    print("1080p video Apply, restart, and critical decoder release passed", flush=True)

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
    print("Missing private video and default reset passed", flush=True)
    verify_android_about()
    profile_matrix()
    compatibility_matrix()


def media_trace():
    return adb("logcat", "-d", "-s", "OBLIVION-Wallpaper:D").decode(errors="replace").splitlines()


def import_outcome(tree):
    state = node(tree, "TVWallpaperState")
    if state is None:
        return None
    text = state.get("text", "")
    if text.startswith(("Preview ready", "Preview this video", "Could not", "This device cannot",
                        "This video exceeds", "This video could not", "Video wallpapers can", "The video did not", "Not enough memory")):
        return text
    return None


def playable_preview(outcome):
    """Inspect the real dialog if staged; never call a successful open playback."""
    if not outcome.startswith(("Preview ready", "Preview this video")):
        return False
    if outcome.startswith("Preview this video"):
        assert node(ui(), "BTWallpaperApply").get("enabled") == "false", "Unverified source must not be applicable"
    tap_id("BTWallpaperPreview")
    def playback_state(tree):
        hint = node(tree, "TVWallpaperPreviewHint")
        text = hint.get("text", "") if hint is not None else ""
        if text.startswith(("Muted looping video", "Could not start video", "Showing a still frame")):
            return text
        return None
    result = wait_for(playback_state, "terminal attached-preview result", 42)
    if result == "Muted looping video":
        return True
    tap_id("BTDialogBack")
    if outcome.startswith("Preview this video"):
        assert node(ui(), "BTWallpaperApply").get("enabled") == "false", "Failed preview enabled Apply"
    return False


def profile_matrix():
    # This suite runs in a fresh CI emulator, never on an existing user phone.
    # Keep one accepted source in place for testing rollback of the optional High 10 clip.
    matrix_file = OUT / "wallpaper-profile-matrix.json"
    results = []
    for filename in MATRIX:
        clip = FIXTURES / filename
        report = {"fixture": filename}
        results.append(report)
        before = media_trace()
        previous_uri = preferences().get("home_wallpaper_uri")
        try:
            publish_fixture(clip, filename)
            assert adb("exec-out", "cat", f"/sdcard/Download/{filename}") == clip.read_bytes()
            choose("BTWallpaperVideo", filename)
            outcome = wait_for(import_outcome, "terminal import result", 115)
            report["import"] = outcome
            if not playable_preview(outcome):
                report["preview"] = "refused or no advancing attached preview"
                assert filename == MATRIX[-1], f"Mandatory fixture rejected: {filename}: {outcome}"
                assert preferences().get("home_wallpaper_uri") == previous_uri
                tap_id("RailContainers")
                report["previous_wallpaper_home"] = video_changes(f"{clip.stem}-rollback")
                print(f"::notice::{filename}: unsupported on this host; prior wallpaper still moving", flush=True)
            else:
                report["preview"] = video_changes(f"{clip.stem}-preview")
                tap_id("BTDialogBack")
                stored = apply(2)
                stored_bytes = adb("exec-out", "run-as", PKG, "cat", stored)
                report["path"] = "original" if stored_bytes == clip.read_bytes() else "prepared"
                assert adb("exec-out", "cat", f"/sdcard/Download/{filename}") == clip.read_bytes()
                tap_id("RailContainers")
                report["home"] = video_changes(f"{clip.stem}-home")
                # Allow the trace to capture and report a complete quality sample.
                time.sleep(1.5)
                pid = adb("shell", "pidof", PKG).strip()
                adb("shell", "input", "keyevent", "KEYCODE_HOME")
                time.sleep(1)
                foreground_launcher()
                assert adb("shell", "pidof", PKG).strip() == pid
                report["resume"] = video_changes(f"{clip.stem}-resume")
            open_wallpaper()
        finally:
            end = media_trace()
            report["pipeline_trace"] = end[len(before):] if end[:len(before)] == before else end
            matrix_file.write_text(json.dumps(results, indent=2) + "\n")
            adb("shell", "rm", "-f", f"/sdcard/Download/{filename}")
    # Avoid one notice per frame sample hiding the aggregate due to check annotation quotas.
    summary = ", ".join(row["fixture"] + ("=moving preview/home/resume" if "resume" in row else "=refused; previous home still moves") for row in results)
    print("::warning::Android 13 profile matrix result: " + summary, flush=True)


def staged_files():
    return set(adb("exec-out", "run-as", PKG, "ls", "-1", "files/launcher-wallpapers").decode().splitlines())


def measured_video(data):
    """Read the actual bytes applied by Android, not the encoder request."""
    with tempfile.NamedTemporaryFile(suffix=".mp4") as file:
        file.write(data)
        file.flush()
        info = json.loads(subprocess.check_output([
            "ffprobe", "-v", "error", "-select_streams", "v:0",
            "-show_entries", "stream=width,height,avg_frame_rate,codec_name,profile,pix_fmt,bit_rate,duration:format=bit_rate",
            "-of", "json", file.name,
        ], timeout=20))
    return {**info["streams"][0], "container_bit_rate": info.get("format", {}).get("bit_rate"), "bytes": len(data)}


def compatibility_matrix():
    # A decoder may legitimately reject optional hardware-specific cases. A
    # regression cannot pass the matrix without exercising an actual export.
    cases = (
        ("avc-480p24", "original"), ("avc-1080p30", "original"),
        ("avc-1080p60", "prepared"), ("avc-1440p30", "optional"),
        ("avc-4k30", "optional"), ("avc-480p90", "optional"),
        ("hevc-720p30", "optional"), ("avc-rotated", "optional"),
        ("avc-exactly-30s", "original"), ("avc-over-30s", "duration limit"),
    )
    report = []
    for name, expected in cases:
        source = FIXTURES / "wallpaper-compat" / (name + ".mp4")
        original = source.read_bytes()
        remote = f"/sdcard/Download/{source.name}"
        before = preferences().get("home_wallpaper_uri")
        before_files = staged_files()
        result = {"sample": name, "expected": expected}
        report.append(result)
        try:
            publish_fixture(source, source.name)
            choose("BTWallpaperVideo", source.name)
            outcome = wait_for(import_outcome, f"import outcome for {name}", 115)
            result["import"] = outcome
            if playable_preview(outcome):
                assert expected != "duration limit", f"Accepted overlong video: {outcome}"
                result["preview"] = video_changes(name + "-preview")
                tap_id("BTDialogBack")
                stored = apply(2)
                actual = adb("exec-out", "run-as", PKG, "cat", stored)
                result["route"] = "original" if original == actual else "prepared"
                if expected != "optional":
                    assert result["route"] == expected, result
                result["source_metadata"] = measured_video(original)
                result["applied_metadata"] = measured_video(actual)
                if result["route"] == "prepared":
                    output = result["applied_metadata"]
                    assert output["codec_name"] == "h264" and output["width"] > 0 and output["height"] > 0, result
                    assert int(output.get("bit_rate", 0)) > 0, result
                remaining = staged_files()
                leaf = stored.rsplit("/", 1)[-1]
                assert remaining <= {leaf, leaf + ".poster"}, f"Uncollected wallpaper files: {remaining}"
                tap_id("RailContainers")
                result["home"] = video_changes(name + "-home")
            else:
                assert expected in ("optional", "duration limit"), f"Required case failed: {result}"
                if expected == "duration limit":
                    assert outcome.startswith("Video wallpapers can be up to 30 seconds"), outcome
                assert preferences().get("home_wallpaper_uri") == before
                tap_id("RailContainers")
                result["previous_home"] = video_changes(name + "-rollback")
                assert staged_files() == before_files, "Failed import left temporary assets"
            assert adb("exec-out", "cat", remote) == original, "Picker original changed"
            open_wallpaper()
        finally:
            (OUT / "wallpaper-compatibility-matrix.json").write_text(json.dumps(report, indent=2) + "\n")
            adb("shell", "rm", "-f", remote)
    measurements = {row["sample"]: row["applied_metadata"] for row in report if row.get("route") == "prepared"}
    # Keep measured output reachable through GitHub annotations even when artifact redirects fail.
    print("::notice::Measured applied compatibility outputs (ffprobe): " + json.dumps(measurements), flush=True)
    print("::warning::Compatibility matrix: " + ", ".join(f"{row['sample']}={row.get('route', 'refused safely')}" for row in report), flush=True)


def model_crop_sampling(prepared_frame, viewports=((1600, 720), (1472, 328))):
    """Offline resampling comparison of the same prepared pixels, not GPU inference."""
    src = Image.open(prepared_frame).convert("L")
    w, h = src.size
    rows = []
    for vw, vh in viewports:
        fill = max(vw / w, vh / h)
        fit = min(vw / w, vh / h)
        cw, ch = vw / fill, vh / fill
        box = ((w - cw) / 2, (h - ch) / 2, (w + cw) / 2, (h + ch) / 2)
        lanczos = src.resize((vw, vh), Image.Resampling.LANCZOS, box=box)
        linear = src.resize((vw, vh), Image.Resampling.BILINEAR, box=box)
        # Hypothetical optimization that downsizes a sharp layer first. It
        # restores the same framing, but cannot recover the discarded details.
        half = src.resize((w // 2, h // 2), Image.Resampling.BILINEAR)
        staged = half.resize((vw, vh), Image.Resampling.BILINEAR, box=tuple(n / 2 for n in box))
        def psnr(candidate):
            rms, = ImageStat.Stat(ImageChops.difference(lanczos, candidate)).rms
            return round(20 * math.log10(255 / rms), 2) if rms else None
        rows.append({"viewport": [vw, vh], "source_box": [round(x, 3) for x in box],
                     "fill_scale": round(fill, 4), "fit_scale": round(fit, 4),
                     "fit_empty_pct": round(100 * (1 - w * h * fit * fit / (vw * vh)), 2),
                     "single_bilinear_psnr_vs_lanczos": psnr(linear),
                     "half_layer_then_bilinear_psnr_vs_lanczos": psnr(staged)})
    return rows


def compare_detail_frames(source, prepared, report, tag):
    output = report["applied_metadata"]
    width, height = output["width"], output["height"]
    source_filter = f"fps=30:start_time=0,scale={width}:{height}:flags=bilinear,setsar=1,format=yuv420p"
    output_filter = "fps=30:start_time=0,setsar=1,format=yuv420p"
    # Evaluate aligned, same-resolution frames (not a lossless comparison to full source size).
    args = ["ffmpeg", "-nostdin", "-hide_banner", "-filter_complex_threads", "1", "-i", str(source), "-i", str(prepared)]
    seconds = min(5.0, float(report["source_metadata"]["duration"]), float(output["duration"]))
    report["metric_window_s"] = seconds
    for metric in ("psnr", "ssim"):
        graph = (f"[0:v]{source_filter}[reference];[1:v]{output_filter}[result];"
                 f"[result][reference]{metric}=shortest=1")
        proc = subprocess.run(args + ["-filter_complex", graph, "-t", str(seconds), "-f", "null", "-"],
                              check=True, capture_output=True, text=True, timeout=70)
        log = next(line for line in reversed(proc.stderr.splitlines()) if f"Parsed_{metric}" in line)
        key = "average" if metric == "psnr" else "All"
        report[metric] = float(re.search(rf"{key}:([0-9.]+)", log)[1])
    timestamps = (1, 3) if seconds > 3.2 else (round(seconds / 4, 2), round(seconds * 3 / 4, 2))
    for timestamp in timestamps:
        for name, path, filters in (("source", source, source_filter), ("prepared", prepared, output_filter)):
            subprocess.run(["ffmpeg", "-nostdin", "-hide_banner", "-loglevel", "error", "-y", "-ss", str(timestamp),
                            "-i", str(path), "-vf", filters, "-frames:v", "1", "-q:v", "2",
                            str(OUT / f"detail-{tag}-{timestamp}s-{name}.jpg")], check=True, timeout=40)
    report["software_crop_comparison"] = model_crop_sampling(OUT / f"detail-{tag}-{timestamps[0]}s-prepared.jpg")


def detail_quality_matrix():
    folder = Path(os.environ["OBLIVION_DETAIL_FIXTURES"])
    results = []
    adb("logcat", "-c")
    open_wallpaper()
    sources = sorted(folder.glob("Detail-*.mp4"))
    assert len(sources) == 3, "Expected all three pinned detailed fixtures"
    sources.append(FIXTURES / "wallpaper-compat" / "avc-1080p60.mp4")
    for source in sources:
        tag = source.stem.removeprefix("Detail-")
        adb("logcat", "-c")
        original = source.read_bytes()
        row = {"sample": tag, "source_metadata": measured_video(original)}
        results.append(row)
        publish_fixture(source, source.name)
        try:
            choose("BTWallpaperVideo", source.name, f"detail-{tag}-picker.png")
            if source == sources[0]:
                # Sample real import UI; don't pause or fake progress if export ends first.
                current = ui()
                state = node(current, "TVWallpaperState")
                row["initial_import_status"] = state.get("text") if state is not None else None
                if (row["initial_import_status"] or "").startswith("Preparing wallpaper"):
                    screenshot("detail-import-progress.png")
            outcome = wait_for(import_outcome, f"detailed footage import: {tag}", 115)
            assert playable_preview(outcome), (tag, outcome)
            row["preview_motion_rgb"] = detailed_motion(f"detail-{tag}-preview.png", preview=True)
            tap_id("BTDialogBack")
            stored = apply(2)
            actual = adb("exec-out", "run-as", PKG, "cat", stored)
            assert actual != original, f"{tag} did not exercise conversion"
            row["applied_metadata"] = measured_video(actual)
            with tempfile.NamedTemporaryFile(suffix=".mp4") as prepared:
                prepared.write(actual)
                prepared.flush()
                compare_detail_frames(source, Path(prepared.name), row, tag)
            before_home = set(media_trace())
            tap_id("RailContainers")
            wait_for(lambda t: node(t, "BTSelectedLaunch"), "Home container dock before video capture")
            # Scrim or Settings-to-Home transitions can change screenshot pixels
            # even when a video is stalled. Require a new advancing decoder surface
            # and sample subsequent compositor frames from the actual Home screen.
            deadline = time.monotonic() + 25
            while not any("home advancing texture" in line for line in media_trace() if line not in before_home):
                assert time.monotonic() < deadline, (tag, "no fresh Home decoder surface")
                time.sleep(.3)
            row["home_motion_rgb"] = detailed_motion(f"detail-{tag}-home.png")
            assert adb("exec-out", "cat", f"/sdcard/Download/{source.name}") == original
            open_wallpaper()
        finally:
            row["trace"] = [line for line in media_trace() if any(key in line for key in
                ("compatibility", "first texture latch", "first render", "layer=", "surface ready", "advancing texture", "four-second sample", "geometry"))]
            native_trace = adb("logcat", "-d", "-s", "CCodec", "CCodecConfig", "ACodec", "MediaCodec").decode(errors="replace")
            codec_rate = re.compile(r"bit[- ._]?rate|bitrate|avc.encoder", re.IGNORECASE)
            row["platform_encoder_trace"] = [line for line in native_trace.splitlines() if codec_rate.search(line)][:100]
            (OUT / "detailed-wallpaper-results.json").write_text(json.dumps(results, indent=2) + "\n")
            adb("shell", "rm", "-f", f"/sdcard/Download/{source.name}")


def detailed_motion(filename, preview=False):
    region = bounds(wait_for(lambda t: node(t, "DialogWallpaperPreview"), "preview image bounds")) if preview else None
    raw, first = capture()
    (OUT / filename).write_bytes(raw)
    if region is None:
        region = (first.width // 6, first.height // 8, first.width * 95 // 100, first.height * 55 // 100)
    reference = first.crop(region)
    changes = []
    end = time.monotonic() + 20
    while time.monotonic() < end:
        time.sleep(.33)
        _, next_frame = capture()
        delta = sum(ImageStat.Stat(ImageChops.difference(reference, next_frame.crop(region))).mean) / 3
        if delta > .3:
            changes.append(delta)
            reference = next_frame.crop(region)
            if len(changes) >= 2:
                return round(min(changes), 2)
    raise AssertionError(f"Not enough visible frame changes: {filename}, observed={changes}")


def open_drive_editor():
    tap_id("RailContainers")
    tap_id("BTSelectedEdit")
    for _ in range(4):
        tree = ui()
        tab = next((item for item in tree.iter("node") if item.get("enabled") == "true"
                    and any(item.get(attribute, "").casefold() == "drives" for attribute in ("text", "content-desc"))
                    and bounds(item)[2] - bounds(item)[0] >= 60), None)
        if tab is not None:
            tap(tab)
            break
        x1, y1, x2, y2 = bounds(node(tree, "TabLayout"))
        y = (y1 + y2) // 2
        adb("shell", "input", "swipe", str(x2 - 70), str(y), str(x1 + 80), str(y), "350")
    else:
        (OUT / "review-drive-tabs.xml").write_bytes(ET.tostring(tree, encoding="utf-8"))
        raise AssertionError("Drive mapping tab is not reachable by accessible text or description")
    return wait_for(lambda t: t if node(t, "BTSearch") is not None else None, "drive mapping form")


def review_drive_dialogs(label="", dialogs=True):
    form = open_drive_editor()
    paths = [n.get("text") for n in form.iter("node") if n.get("resource-id") == f"{PKG}:id/EditText"]
    assert "/storage/emulated/0/Download" in paths, paths
    screenshot(f"review-drive-mapping-form{label}.png")
    if not dialogs:
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        return
    tap_id("BTSearch")
    locations = wait_for(lambda t: node(t, text="Locations"), "drive locations submenu")
    screenshot("review-drive-search-menu.png")
    tap(locations)
    wait_for(lambda t: node(t, text="Internal Storage"), "drive location targets")
    screenshot("review-drive-locations.png")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    if node(ui(), text="Open Directory") is None:
        tap_id("BTSearch")
    tap(wait_for(lambda t: node(t, text="Open Directory"), "open directory action"))
    wait_for(lambda t: next((n for n in t.iter("node") if "documentsui" in n.get("package", "")), None),
             "Android document-tree picker")
    screenshot("review-drive-document-tree.png")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    wait_for(lambda t: node(t, "BTSearch"), "return to unchanged drive mappings")
    screenshot("review-drive-mapping-form.png")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")


def drive_control(find, description):
    for _ in range(6):
        tree = ui()
        scroll = node(tree, "ContainerEditorScroll")
        assert scroll is not None, "Drive editor scroll view missing"
        x1, y1, x2, y2 = bounds(scroll)
        target = find(tree)
        if target is not None:
            a, b, c, d = bounds(target)
            if c > a and min(y2, d) - max(y1, b) >= 30:
                return target
        x = str((x1 + x2) // 2)
        adb("shell", "input", "swipe", x, str(y2 - 32), x, str(y1 + 28), "350")
    raise AssertionError(f"Drive editor did not show {description}")


def drive_row(tree, letter):
    for row in tree.iter("node"):
        selection = node(row, "Spinner")
        path = node(row, "EditText")
        if selection is None or path is None or node(selection, text=letter) is None:
            continue
        # Find the individual row, not an ancestor containing all the drives.
        if sum(1 for n in row.iter("node") if n.get("resource-id") == f"{PKG}:id/Spinner") == 1:
            if node(row, "BTRemove") is not None:
                return row
    return None


def verify_drive_save():
    config_path = "files/rootfs/home/xuser-1/.container"
    def config():
        return json.loads(adb("exec-out", "run-as", PKG, "cat", config_path))
    original = config()
    # The launcher fixture may omit the drives field, in which case the real
    # editor supplies Container.DEFAULT_DRIVES. Still check both exact targets.
    d = "/storage/emulated/0/Download"
    e = f"/data/data/{PKG}/storage"
    initial = f"D:{d}E:{e}"
    assert original.get("drives", initial) == initial, original
    open_drive_editor()
    tap(drive_control(lambda t: node(t, "BTAddDrive"), "Add drive"))
    def on_f(t, control):
        row = drive_row(t, "F:")
        return node(row, control) if row is not None else None
    tap(drive_control(lambda t: on_f(t, "BTSearch"), "F: search action"))
    tap(wait_for(lambda t: node(t, text="Locations"), "F: Locations menu"))
    location = f"{original['name']} (Drive C:)"
    tap(wait_for(lambda t: node(t, text=location), "fixture's C: location"))
    path = f"/data/data/{PKG}/files/rootfs/home/xuser-1/.wine/drive_c"
    field = drive_control(lambda t: on_f(t, "EditText"), "selected F: target")
    # Android presents /data/user/0 and /data/data as aliases; keep and assert
    # the exact path produced by the editor in its persisted config.
    selected = field.get("text")
    assert selected in (path, path.replace("/data/data/", "/data/user/0/")), selected
    tap_id("BTConfirm")
    wait_for(lambda t: node(t, "BTSelectedEdit"), "container list after Save changes")
    saved = initial + "F:" + selected
    assert config()["drives"] == saved, config()
    restart_at_home()
    open_drive_editor()
    field = drive_control(lambda t: on_f(t, "EditText"), "persisted F: target after reopening")
    assert field.get("text") == selected, field.attrib
    screenshot("review-drive-saved-reopened.png")
    tap(drive_control(lambda t: on_f(t, "BTRemove"), "remove F: for unsaved deletion"))
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    wait_for(lambda t: node(t, "BTSelectedEdit"), "container list after Cancel")
    assert config()["drives"] == saved, config()
    open_drive_editor()
    field = drive_control(lambda t: on_f(t, "EditText"), "F: still present after Cancel")
    assert field.get("text") == selected, field.attrib
    (OUT / "drive-save-persistence.json").write_text(json.dumps({
        "original_mappings": {"D:": d, "E:": e}, "added_mapping": {"F:": selected},
        "config_after_save": saved, "reopened_after_process_restart": True,
        "cancelled_unsaved_removal": True,
    }, indent=2) + "\n")
    print("::notice::Drive save persisted F: and preserved D:/E: across process restart and reopening; Cancel discarded an unsaved removal", flush=True)


def review_drive_contrast():
    with tempfile.TemporaryDirectory() as directory:
        for name, colors in (("bright", [(250, 248, 218), (213, 242, 250), (255, 255, 255)]),
                             ("dark", [(16, 21, 35), (38, 27, 64), (8, 8, 16)])):
            image_file = Path(directory) / f"DriveReview-{name}.png"
            image(image_file, 1440, 720, colors)
            publish_fixture(image_file, image_file.name)
            open_wallpaper()
            choose("BTWallpaperImage", image_file.name)
            text_is("TVWallpaperState", "Preview ready · Apply to set wallpaper")
            apply(1)
            review_drive_dialogs(f"-{name}", dialogs=name == "bright")
            adb("shell", "rm", "-f", f"/sdcard/Download/{image_file.name}")
    verify_drive_save()


def verify_visual_details():
    # Populate the actual Android Shortcuts/File Manager with disposable
    # container files; do not launch an ARM64 guest from this UI-only APK.
    root = "files/rootfs/home/xuser-1/.wine/drive_c"
    desktop = root + "/users/xuser/Desktop"
    adb("shell", "run-as", PKG, "mkdir", "-p", desktop + "/Review Tools", root + "/Projects")
    for name in ("First Review Utility", "Second Review Utility with a deliberately long display name", "Third Review Utility"):
        subprocess.run(["adb", "shell", "-T", f"run-as {PKG} tee '{desktop}/{name}.desktop'"],
                       input=b"[Desktop Entry]\nType=Application\nExec=wine notepad.exe\n", check=True, capture_output=True)
    for name in ("A-review-notes.txt", "B-release-checklist.txt", "C-long-filename-for-scaled-file-manager.txt"):
        subprocess.run(["adb", "shell", "-T", f"run-as {PKG} tee '{root}/{name}'"],
                       input=b"dummy review file\n" * 100, check=True, capture_output=True)

    def back():
        adb("shell", "input", "keyevent", "KEYCODE_BACK")

    def storage(theme, ink):
        tap_id("RailContainers")
        tap_id("BTWorkspacePicker")
        tap_id("BTMenu")
        menu = ui()
        if node(menu, text="Storage Info") is None:
            # The popup can fit only some rows when anchored near the bottom.
            listing = next((n for n in menu.iter("node") if n.get("scrollable") == "true"), None)
            if listing is not None:
                x1, y1, x2, y2 = bounds(listing)
                x = (x1 + x2) // 2
                adb("shell", "input", "swipe", str(x), str(y2 - 12), str(x), str(y1 + 12), "350")
        tap(wait_for(lambda t: node(t, text="Storage Info"), "Storage Info menu"))
        item = wait_for(lambda t: node(t, "TVDriveCSize"), "Storage Info value")
        assert item.get("text"), item.attrib
        data, shot = capture()
        fg = tuple(bytes.fromhex(ink))
        crop = shot.convert("RGB").crop(bounds(item))
        colors = crop.getcolors(crop.width * crop.height)
        assert sum(count for count, color in colors if max(abs(a - b) for a, b in zip(color, fg)) < 5) >= 4, (theme, fg)
        bg = max(colors)[1]
        def luminance(rgb):
            return sum(w * (v / 12.92 if v <= .04045 else ((v + .055) / 1.055) ** 2.4)
                       for w, v in zip((.2126, .7152, .0722), (n / 255 for n in rgb)))
        light, dark = sorted((luminance(bg), luminance(fg)), reverse=True)
        ratio = (light + .05) / (dark + .05)
        assert ratio >= 4.5, (theme, ratio, fg, bg)
        (OUT / f"details-storage-{theme}.png").write_bytes(data)
        print(f"::notice::Storage {theme} numeric foreground/background contrast {ratio:.2f}:1", flush=True)
        tap_id("BTConfirm")
        restart_at_home()

    def find_in_list(predicate, description):
        for _ in range(7):
            tree = ui()
            match = predicate(tree)
            if match is not None:
                x1, y1, x2, y2 = bounds(match)
                if x2 - x1 >= 30 and y2 - y1 >= 32:
                    return match
            area = node(tree, "RecyclerView")
            if area is None:
                time.sleep(.4)
                continue
            a, b, c, d = bounds(area)
            x = (a + c) // 2
            # Advance by part of a viewport so a partly visible tile becomes tappable.
            adb("shell", "input", "swipe", str(x), str(b + (d-b)*4//5), str(x), str(b + (d-b)*2//5), "450")
        return wait_for(predicate, description)

    def title_on_screen(title):
        return find_in_list(lambda t: node(t, "TVTitle", text=title), title)

    def row_control(title, control):
        def find(tree):
            for parent in tree.iter("node"):
                titles = [n for n in parent.iter("node") if n.get("resource-id") == f"{PKG}:id/TVTitle"]
                if len(titles) == 1 and titles[0].get("text") == title:
                    button = node(parent, control)
                    if button is not None:
                        return button
            return None
        return find_in_list(find, f"{control} for {title}")

    def switch_view_style():
        tap(wait_for(lambda t: next((n for n in t.iter("node") if n.get("resource-id") == f"{PKG}:id/menu_item_view_style" or n.get("content-desc") == "View Style"), None), "file view-style action"))

    def show_shortcuts(tag, second=True):
        tap_id("RailShortcuts")
        title_on_screen("First Review Utility")
        if second:
            assert len([n for n in ui().iter("node") if n.get("resource-id") == f"{PKG}:id/TVTitle"]) >= 2
        screenshot(f"details-shortcuts-{tag}.png")

    def open_android_files():
        tap_id("RailContainers")
        tap_id("BTWorkspacePicker")
        tap_id("BTMenu")
        tap(wait_for(lambda t: node(t, text="OBLIVION OS File Manager"), "Android File Manager"))
        tap(row_control("Drive (C:)", "BTRun"))
        title_on_screen("A-review-notes.txt")

    storage("light", "17171f")
    show_shortcuts("grid")
    switch_view_style()
    title_on_screen("First Review Utility")
    screenshot("details-shortcuts-list.png")
    tap(row_control("First Review Utility", "BTMenu"))
    wait_for(lambda t: node(t, text="Settings"), "shortcut context actions")
    screenshot("details-shortcuts-context.png")
    back()
    open_android_files()
    screenshot("details-file-grid.png")
    switch_view_style()
    title_on_screen("A-review-notes.txt")
    screenshot("details-file-list.png")
    tap(row_control("A-review-notes.txt", "BTMenu"))
    screenshot("details-file-context.png")
    back()
    restart_at_home()

    tap_id("RailSettings")
    tap_id("RailSystem")
    tap_id("RBDark")
    tap_id("BTConfirm")
    wait_for(lambda t: node(t, "BTSelectedLaunch"), "dark theme applied")
    storage("dark", "e4e1ec")

    tap_id("RailSettings")
    tap_id("RailAdvanced")
    current = wait_for(lambda t: node(t, "SBox64Version"), "installed Box64 selector")
    selected = next(n.get("text") for n in current.iter("node") if n.get("text"))
    tap(current)
    screenshot("details-component-inventory.png")
    back()
    adb("shell", "cmd", "connectivity", "airplane-mode", "enable")
    adb("shell", "svc", "wifi", "disable")
    adb("shell", "svc", "data", "disable")
    try:
        tap_id("BTInstallBox64")
        tap(wait_for(lambda t: node(t, text="Download File"), "component download menu"))
        text_is("TVMessage", "Could not load the component catalog. Check your connection and try again. Installed components are still available.", 45)
        screenshot("details-component-offline.png")
        tap_id("BTConfirm")
        restored = wait_for(lambda t: node(t, "SBox64Version"), "installed component after offline error")
        assert selected in [n.get("text") for n in restored.iter("node")], selected
        screenshot("details-component-offline-return.png")
    finally:
        adb("shell", "cmd", "connectivity", "airplane-mode", "disable")
        adb("shell", "svc", "wifi", "enable")
        adb("shell", "svc", "data", "enable")

    previous_scale = adb("shell", "settings", "get", "system", "font_scale").decode().strip()
    try:
        adb("shell", "wm", "size", "1280x640")
        adb("shell", "settings", "put", "system", "font_scale", "1.3")
        restart_at_home()
        show_shortcuts("compact-large-text", second=False)
        open_android_files()
        screenshot("details-file-compact-large-text.png")
        restart_at_home()
        storage("dark-scaled", "e4e1ec")
    finally:
        adb("shell", "wm", "size", "1600x720")
        if previous_scale == "null":
            adb("shell", "settings", "delete", "system", "font_scale")
        else:
            adb("shell", "settings", "put", "system", "font_scale", previous_scale)
    print("::notice::Populated launcher lists, component offline recovery and compact 130% text captured", flush=True)


def verify_visual_review():
    with tempfile.TemporaryDirectory() as directory:
        for name, colors in (("Bright", [(250, 248, 218), (213, 242, 250), (255,255,255)]),
                             ("Dark", [(16, 21, 35), (38, 27, 64), (8, 8, 16)])):
            source = Path(directory) / f"Review-{name}.png"
            image(source, 1440, 720, colors)
            publish_fixture(source, source.name)
            open_wallpaper()
            choose("BTWallpaperImage", source.name, f"review-{name}-document-picker.png")
            text_is("TVWallpaperState", "Preview ready · Apply to set wallpaper")
            apply(1)
            tap_id("RailInputControls")
            wait_for(lambda t: node(t, "SProfile"), "Input Profiles over wallpaper")
            screenshot(f"review-{name}-input-profiles.png")
            tap_id("RailSettings")
            tap_id("RailControllers")
            tap_id("SGamepadModel")
            screenshot(f"review-{name}-gamepad-models.png")
            adb("shell", "input", "keyevent", "KEYCODE_BACK")
            adb("shell", "rm", "-f", f"/sdcard/Download/{source.name}")
    with tempfile.TemporaryDirectory() as directory:
        bad = Path(directory) / "Review-corrupt.mp4"
        bad.write_bytes(b"not an MP4")
        before = preferences()["home_wallpaper_uri"]
        open_wallpaper()
        publish_fixture(bad, bad.name)
        choose("BTWallpaperVideo", bad.name)
        rejected = wait_for(import_outcome, "corrupt wallpaper error")
        assert rejected.startswith(("Could not", "This device cannot", "This video could not")), rejected
        assert preferences()["home_wallpaper_uri"] == before
        screenshot("review-wallpaper-import-error.png")
        adb("shell", "rm", "-f", f"/sdcard/Download/{bad.name}")
    tap_id("RailContainers")
    tap_id("BTWorkspacePicker")
    tap_id("BTMenu")
    tap(wait_for(lambda t: node(t, text="Storage Info"), "storage details menu entry"))
    wait_for(lambda t: node(t, "TVTotalSize"), "storage details values")
    screenshot("review-container-storage-info.png")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    tap_id("RailInputControls")
    tap_id("BTAddProfile")
    wait_for(lambda t: node(t, "EditText"), "profile-name prompt")
    screenshot("review-controller-profile-prompt.png")
    tap_id("EditText")
    adb("shell", "input", "text", "Review-Profile")
    text_is("EditText", "Review-Profile")
    if b"mInputShown=true" in adb("shell", "dumpsys", "input_method"):
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
    tap_id("BTConfirm")
    for _ in range(4):
        tree = ui()
        editor = node(tree, "BTControlsEditor")
        if editor is not None:
            rect = bounds(editor)
            if rect[3] - rect[1] >= 40:
                break
        _, screen = capture()
        x = screen.width * 3 // 4
        adb("shell", "input", "swipe", str(x), str(screen.height * 8 // 10), str(x), str(screen.height // 3), "400")
    tap_id("BTControlsEditor")
    tap_id("BTAddElement")
    screenshot("review-controls-editor.png")
    tap_id("BTElementSettings")
    wait_for(lambda t: next((n for n in t.iter("node") if n.get("resource-id", "").endswith(":id/SType")), None), "control element settings")
    screenshot("review-controls-element-settings.png")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    scroll_to_profile_control("BTImportProfile")
    tap_id("BTImportProfile")
    with tempfile.TemporaryDirectory() as directory:
        source = Path(directory) / "Review-disconnected-profile.json"
        source.write_text(json.dumps({"id": 1, "name": "Review Saved Bindings", "cursorSpeed": 1.0,
           "elements": [], "controllers": [{"id": "fixture-not-connected", "name": "Review Gamepad (Disconnected)",
                          "controllerBindings": [{"keyCode": 96, "binding": "KEY_A"},
                                                 {"keyCode": 97, "binding": "KEY_SPACE"}]}]}))
        publish_fixture(source, source.name)
        tap(wait_for(lambda t: node(t, text="Open File"), "Import profile's file picker option"))
        choose(None, source.name, "review-controller-import-picker.png")
        # DocumentsUI returns to the previous scroll position, where the
        # selected-profile spinner can be offscreen. The saved controller row
        # is visible proof the new profile was loaded (not just picked).
        pad = scroll_to_profile_control("TVTitle", text="Review Gamepad (Disconnected)")
        wait_for(lambda t: node(t, text="2 bindings"), "imported controller binding count")
        screenshot("review-saved-controller-list.png")
        tap(pad)
        wait_for(lambda t: node(t, "SBindingType"), "saved controller bindings")
        screenshot("review-controller-bindings.png")
        tap_id("SBindingType")
        screenshot("review-controller-binding-types.png")
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        tap(wait_for(lambda t: node(t, desc="Navigate up"), "leave saved binding editor"))
        adb("shell", "rm", "-f", f"/sdcard/Download/{source.name}")
    review_drive_dialogs()


def scroll_to_profile_control(id, text=None):
    for _ in range(5):
        item = node(ui(), id, text=text)
        if item is not None:
            rect = bounds(item)
            if rect[3] - rect[1] >= 32:
                return item
        _, screen = capture()
        x = screen.width * 3 // 4
        adb("shell", "input", "swipe", str(x), str(screen.height * 8 // 10), str(x), str(screen.height // 3), "400")
    raise AssertionError(f"Input Profiles control is not visible after scrolling: {id}, {text}")


def native_launcher():
    # Run on the freshly provisioned signed ARM64 APK, not the UI-only x86 build.
    from test_arm64_guest_about import create_container
    create_container()
    drag_failure = verify_editor(native=True)
    with tempfile.TemporaryDirectory(prefix="native-wallpaper-") as directory:
        photo = Path(directory) / NAMES[1]
        image(photo, 1920, 1080, [(15, 49, 78), (32, 131, 138), (234, 173, 69)])
        adb("shell", "mkdir", "-p", "/sdcard/Download")
        publish_fixture(photo, NAMES[1])
        open_wallpaper()
        choose("BTWallpaperImage", NAMES[1])
        text_is("TVWallpaperState", "Preview ready · Apply to set wallpaper")
        path = apply(1)
        previous_bytes = photo.read_bytes()
        assert adb("exec-out", "run-as", PKG, "cat", path) == previous_bytes
        tap_id("RailContainers")
        ensure_landscape("native-home-applied-image")
        observed = {}
        for filename in ("launcher-wallpaper-native.webm", MATRIX[0]):
            clip = FIXTURES / filename
            publish_fixture(clip, filename)
            assert adb("exec-out", "cat", f"/sdcard/Download/{filename}") == clip.read_bytes()
            open_wallpaper()
            prior = preferences()["home_wallpaper_uri"]
            choose("BTWallpaperVideo", filename)
            outcome = wait_for(import_outcome, "terminal native import status", 115)
            if not playable_preview(outcome):
                observed[filename] = "refused or no advancing attached preview; prior bytes intact"
                assert preferences()["home_wallpaper_uri"] == prior
                assert adb("exec-out", "run-as", PKG, "cat", path) == previous_bytes
                ensure_landscape(f"native-rejected-{clip.stem}")
                tap_id("RailContainers")
            else:
                tag = f"native-{clip.stem}"
                video_changes(f"{tag}-preview")
                tap_id("BTDialogBack")
                path = apply(2)
                previous_bytes = adb("exec-out", "run-as", PKG, "cat", path)
                assert adb("exec-out", "cat", f"/sdcard/Download/{filename}") == clip.read_bytes()
                tap_id("RailContainers")
                video_changes(f"{tag}-home")
                pid = adb("shell", "pidof", PKG).strip()
                adb("shell", "input", "keyevent", "KEYCODE_HOME")
                time.sleep(2)
                foreground_launcher()
                assert adb("shell", "pidof", PKG).strip() == pid
                video_changes(f"{tag}-resume")
                restart_at_home()
                video_changes(f"{tag}-restart")
                observed[filename] = "moving preview/home/resume/restart"
            adb("shell", "rm", "-f", f"/sdcard/Download/{filename}")
        (OUT / "native-video-results.json").write_text(json.dumps(observed, indent=2) + "\n")
        print("::warning::Native wallpaper fixture result: " + str(observed), flush=True)
        assert any(value.startswith("moving") for value in observed.values()), "No native ARM64 wallpaper fixture moved; full pipeline evidence retained"
        if drag_failure is not None:
            raise drag_failure


if "--glass-workspace" in sys.argv[2:]:
    def report_glass_failure(kind, error, trace):
        detail = str(error).splitlines()
        print(f"::error::{kind.__name__}: {(detail[0] if detail else 'see traceback')[:600]}", flush=True)
        sys.__excepthook__(kind, error, trace)
    sys.excepthook = report_glass_failure

    # Import a deliberately mismatched-aspect diagnostic image through DocumentsUI.
    # The unsaturated outer regions are also visible through chrome on this device.
    def reveal(id, scroll="SettingsScroll"):
        for _ in range(12):
            tree = ui()
            item = node(tree, id)
            host = node(tree, scroll)
            if item is not None:
                l,t,r,b = bounds(item)
                if r-l > 30 and b-t >= (12 if id == "TVWallpaperState" else 28):
                    return item
            l,t,r,b = bounds(host)
            x = str((l+r)//2)
            adb("shell", "input", "swipe", x, str(b-18), x, str(t+20), "350")
        raise AssertionError(f"Missing visible Workspace control {id}")

    def workspace():
        tree = ui()
        if node(tree, "RailSettings") is None:
            tap_id("LauncherSettings")
        elif node(tree, "SettingsTabs") is None:
            tap_id("RailSettings")
        for _ in range(4):
            tree = ui()
            if node(tree, "RailWallpaper") is not None:
                break
            l,t,r,b = bounds(node(tree, "SettingsTabs"))
            x = str((l+r)//2)
            adb("shell", "input", "swipe", x, str(b-18), x, str(t+18), "400")
        text_is("RailWallpaper", "Workspace")
        tap_id("RailWallpaper")
        wait_for(lambda t: node(t, "SectionWallpaper"), "Workspace controls inside Settings")

    fresh = preferences()
    assert not ({"workspace_palette", "launcher_dock_x", "launcher_dock_y"} & fresh.keys()), fresh
    # The selected Settings marker resolves colorSecondaryAccent from the active theme.
    # Positive buttons have a fixed glass color, so they are not palette probes.
    tap_id("RailSettings")
    def has_moonstone(tree):
        rail = node(tree, "SettingsTabs")
        if rail is None:
            return None
        l,t,r,b = bounds(rail)
        data, im = capture()
        near = sum(max(abs(v-c) for v,c in zip(rgb, (192,205,229))) <= 2
                   for rgb in im.crop((l,t,min(l+8,r),b)).getdata())
        return data if near >= 16 else None
    (OUT / "moonstone-settings.png").write_bytes(wait_for(has_moonstone, "rendered Moonstone Settings marker"))
    print("::notice::Fresh preference unset and Moonstone accent rendered in Settings marker", flush=True)

    colors = [(22, 66, 118), (171, 102, 61), (190, 188, 110)]
    with tempfile.TemporaryDirectory(prefix="pr9-glass-") as directory:
        sample = Path(directory) / "Oblivion-glass-viewport.png"
        fixture = Image.new("RGB", (1200, 900))
        for i, color in enumerate(colors):
            fixture.paste(color, (i * 400, 0, (i + 1) * 400, 900))
        # Center crop must discard these bands on a landscape display.
        fixture.paste((245, 5, 220), (0, 0, 1200, 75))
        fixture.paste((245, 5, 220), (0, 825, 1200, 900))
        fixture.save(sample)
        publish_fixture(sample, sample.name)
        workspace()
        reveal("BTWallpaperImage")
        choose("BTWallpaperImage", sample.name)
        text_is("TVWallpaperState", "Preview ready · Apply to set wallpaper")
        reveal("BTWallpaperApply")
        tap_id("BTWallpaperApply")
        wait_for(lambda _: preferences().get("home_wallpaper_uri") or None,
                 "saved wallpaper preference", 45)
        prefs = preferences()
        assert prefs["home_wallpaper_type"] == "1" and prefs["home_wallpaper_blur"] == "0", prefs
        stored = "files/launcher-wallpapers/" + prefs["home_wallpaper_uri"].split(":", 1)[1]
        assert adb("exec-out", "run-as", PKG, "cat", stored) == sample.read_bytes()
        restart_at_home()
        def edges(_):
            data, im = capture()
            w,h = im.size
            assert w > h, im.size
            # Check raw continuous backdrop on all four sides. Expected values
            # include stored dim and the uniform theme wash, not chrome pixels.
            points = [(1,h//2,0),(w-2,h//2,2),(w//2,1,1),(w//2,h-2,1)]
            px = [im.getpixel((x,y))[:3] for x,y,_ in points]
            if not all(max(abs(a-b*0.77) for a,b in zip(p,colors[i])) < 18
                       for p,(_,_,i) in zip(px,points)):
                return None
            return data, im, px
        data, desktop, edge_pixels = wait_for(edges, "imported wallpaper on all four display edges", 45)
        (OUT / "glass-desktop.png").write_bytes(data)
        print(f"::notice::Landscape viewport {desktop.size}; measured backdrop pixels L/R/T/B {edge_pixels}", flush=True)
        tree = ui()
        assert node(tree, text="OBLIVION OS") is not None
        l,t,r,b = bounds(node(tree, "Toolbar"))
        # Bare toolbar pixels match the same wallpaper bands just outside chrome.
        for x in (l+(r-l)//4, r-(r-l)//4):
            actual, reference = desktop.getpixel((x,t+8)), desktop.getpixel((x,1))
            assert max(abs(a-b) for a,b in zip(actual,reference)) <= 3, (actual,reference)
        for hidden in ("StationIdentity", "PremiumTaskbar", "DesktopContainers", "DesktopShortcuts", "DesktopInput", "DesktopSettings", "WorkspaceSidebar", "RailSettings"):
            assert node(tree, hidden) is None, hidden
        assert node(tree, "LauncherSettings") is not None
        panel = bounds(node(tree, "SelectedPanel"))
        console = bounds(node(tree, "LaunchConsole"))
        assert 0 <= console[2]-panel[2] <= 40 and 0 <= console[3]-panel[3] <= 16, (panel,console)
        print("::notice::Desktop dock and sidebar hidden, toolbar Settings available, and fresh console at bottom-right", flush=True)
        # Sample empty pixels inside the selected-container panel at the exact
        # same x as its uncovered wallpaper: only glyph areas may have backing.
        px = panel[2] - 14
        # The toolbar gear covers the top edge at this x; compare wallpaper
        # immediately above the panel, below all toolbar controls.
        assert panel[1] - 16 > b, (panel, b)
        expected = desktop.getpixel((px,panel[1]-16))
        assert max(abs(u-v) for u,v in zip(expected, edge_pixels[1])) <= 3, (expected, edge_pixels[1])
        interior = [desktop.getpixel((px,y)) for y in range(panel[1]+30,panel[3]-18)]
        exposed = sum(max(abs(u-v) for u,v in zip(vv,expected)) <= 2 for vv in interior)
        assert interior and exposed >= len(interior) * .5, (expected, exposed, len(interior), interior[:10])
        print("::notice::Selected container panel exposes the wallpaper through its interior", flush=True)
        tap_id("BTWorkspacePicker")
        wait_for(lambda t: node(t, "RecyclerView"), "live container picker")
        screenshot("glass-container-picker.png")
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        tap_id("BTSelectedEdit")
        text_is("TVFormTitle", "Refine this space")
        editor = ui()
        el,et,er,eb = bounds(node(editor, "ContainerEditor"))
        al,at,ar,ab = bounds(node(editor, "BTConfirm"))
        xl,xt,xr,xb = bounds(node(editor, "Toolbar"))
        assert (xl+xr)//2 < al < ar <= xr and xt <= at < ab <= xb <= et, (xl,xt,xr,xb,al,at,ar,ab,et)
        assert bounds(node(editor, "ContainerEditorScroll"))[3] >= desktop.height - 12
        assert node(editor, "LauncherSettings") is not None
        assert node(editor, "BTCancel") is None and node(editor, "ContainerEditorActions") is None
        screenshot("refinement-container-editor.png")
        config_path = "files/rootfs/home/xuser-1/.container"
        original = json.loads(adb("exec-out", "run-as", PKG, "cat", config_path))
        tap_id("ETName")
        adb("shell", "input", "keyevent", "KEYCODE_MOVE_END")
        adb("shell", "input", "text", "-refined")
        text_is("ETName", original["name"] + "-refined")
        if b"mInputShown=true" in adb("shell", "dumpsys", "input_method"):
            adb("shell", "input", "keyevent", "KEYCODE_BACK")
        tap_id("BTConfirm")
        text_is("TVSelectedName", original["name"] + "-refined")
        saved_config = json.loads(adb("exec-out", "run-as", PKG, "cat", config_path))
        assert saved_config["name"] == original["name"] + "-refined", saved_config
        print("::notice::Container toolbar Save persisted a real edit; the scrollable editor reaches the bottom and has no action bar there", flush=True)
        tap_id("RailSettings")
        screenshot("glass-settings.png")
        settings = ui()
        assert node(settings, "SidebarBrandMark") is not None
        nl,nt,nr,nb = bounds(node(settings, "WorkspaceSidebar"))
        tl,tt,tr,tb = bounds(node(settings, "SettingsRailSurface"))
        hl,ht,hr,hb = bounds(node(settings, "SettingsRailTitle"))
        sl,st,sr,sb = bounds(node(settings, "SettingsScroll"))
        al,at,ar,ab = bounds(node(settings, "BTConfirm"))
        assert node(settings, "Toolbar") is None
        assert nl <= al < ar <= nr < tl <= hl < hr <= tr <= sl < sr, (nl,nr,al,ar,tl,tr,sl,sr)
        assert abs(tt-st) <= 3 and abs(tb-sb) <= 3 and tt <= ht < hb <= bounds(node(settings, "SettingsTabs"))[1]
        assert at >= nt + (nb-nt)*.8 and ab <= nb, (nt,nb,at,ab)
        assert sum(n.get("resource-id") == f"{PKG}:id/BTConfirm" for n in settings.iter("node")) == 1
        print("::notice::Settings title is attached to the category rail; content starts alongside it and the sole Save is at the bottom of the far-left sidebar", flush=True)
        workspace()
        reveal("TVWallpaperState")
        text_is("TVWallpaperState", "Custom image wallpaper")
        screenshot("glass-workspace.png")
        reveal("BTPremiumTheme")
        text_is("BTPremiumTheme", "Theme palette: Moonstone")
        reveal("BTPremiumLogo")
        tap_id("BTPremiumLogo")
        wait_for(lambda t: node(t, "AppearanceScroll"), "real logo dialog")
        screenshot("glass-brand-dialog.png")
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        reveal("SPremiumMotion")
        tap_id("SPremiumMotion")
        screenshot("glass-workspace-dropdown.png")
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        tap_id("BTConfirm")
        wait_for(lambda t: node(t, "BTSelectedLaunch"), "returned to the desktop after sidebar Save")
        saved = preferences()
        assert saved.get("workspace_palette") == "14" and saved.get("home_wallpaper_uri") == prefs.get("home_wallpaper_uri"), saved
        verify_movable_dock(vertical_only=True)
        tap_id("RailShortcuts")
        wait_for(lambda t: node(t, text="Launch or manage the programs you have linked from your containers."),
                 "Shortcuts workspace")
        screenshot("transparent-shortcuts.png")
        tap_id("RailInputControls")
        wait_for(lambda t: node(t, "InputControlsScroll"), "Input Controls workspace")
        screenshot("transparent-input-controls.png")
        assert capture()[1].width > capture()[1].height
        print("::notice::DocumentsUI import, durable bytes, cold restart, transparent toolbar, vertical Settings, sidebar Save, Workspace, dialog and dropdown passed", flush=True)
    sys.exit(0)


if "--workstation-image-only" in sys.argv[2:]:
    # Use the platform picker and the existing store, not seeded app preferences.
    adb("shell", "wm", "size", "720x1600")
    with tempfile.TemporaryDirectory(prefix="oblivion-workstation-wallpaper-") as directory:
        sample = Path(directory) / "Oblivion-workstation-coast.png"
        image(sample, 1280, 720, [(13, 43, 52), (41, 104, 122), (184, 151, 101)])
        publish_fixture(sample, sample.name)
        try:
            open_wallpaper()
            choose("BTWallpaperImage", sample.name)
            text_is("TVWallpaperState", "Preview ready · Apply to set wallpaper")
            screenshot("workstation-wallpaper-draft.png")
            stored = apply(1)
            assert adb("exec-out", "run-as", PKG, "cat", stored) == sample.read_bytes()
            restart_at_home()
            stage = node(ui(), "StationWallpaperStage")
            if stage is not None:
                # The imported stripe colors must appear in the actual home bay,
                # not merely be stored or visible in the Settings preview.
                l, t, r, b = bounds(stage)
                def artwork_rendered(_):
                    data, frame = capture()
                    y = t + (b - t) // 4
                    colors = {frame.getpixel((x, y)) for x in range(l + 6, r - 6, 3)}
                    expected = [(13, 43, 52), (41, 104, 122), (184, 151, 101)]
                    return data if all(any(max(abs(a-b) for a,b in zip(pixel, target)) < 35 for pixel in colors)
                                       for target in expected) else None
                png = wait_for(artwork_rendered, "actual imported stripes in the workstation bay")
                (OUT / "workstation-wallpaper-home.png").write_bytes(png)
            else:
                screenshot("workstation-wallpaper-home.png")
            open_wallpaper()
            text_is("TVWallpaperState", "Custom image wallpaper")
            screenshot("workstation-wallpaper-restored.png")
            print("::notice::Actual DocumentsUI image import, Apply, durable asset bytes and cold restart passed", flush=True)
        except Exception as exc:
            print(f"::error::{str(exc).splitlines()[0]}", flush=True)
            screenshot("workstation-wallpaper-failure.png")
            raise
    sys.exit(0)


if "--drive-save-only" in sys.argv[2:]:
    verify_drive_save()
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    sys.exit(0)


if "--drive-review" in sys.argv[2:]:
    try:
        review_drive_contrast()
    except Exception as error:
        print(f"::error::Drive dialog review failed: {error!s}", flush=True)
        screenshot("drive-review-failure.png")
        raise
    sys.exit(0)


if "--visual-details" in sys.argv[2:]:
    try:
        verify_visual_details()
    except Exception as error:
        print(f"::error::Visual details failed: {error}", flush=True)
        screenshot("details-failure.png")
        raise
    sys.exit(0)


if "--visual-review" in sys.argv[2:]:
    try:
        verify_visual_review()
    except Exception as error:
        print(f"::error::Extended visual review failed: {error}", flush=True)
        screenshot("review-failure.png")
        raise
    sys.exit(0)


if "--memory-recovery" in sys.argv[2:]:
    try:
        verify_memory_recovery()
    except Exception as error:
        traceback = error.__traceback__
        while traceback.tb_next is not None:
            traceback = traceback.tb_next
        detail = f"{type(error).__name__} in {traceback.tb_frame.f_code.co_name}, line {traceback.tb_lineno}: {error!s}"
        print(f"::error::Wallpaper memory recovery failed: {detail}", flush=True)
        screenshot("memory-recovery-failure.png")
        raise
    sys.exit(0)


if "--detail-quality" in sys.argv[2:]:
    try:
        detail_quality_matrix()
    except Exception as error:
        print(f"::error::Detailed wallpaper quality verification failed: {error}", flush=True)
        screenshot("detail-quality-failure.png")
        raise
    sys.exit(0)


if "--native-launcher" in sys.argv[2:]:
    try:
        native_launcher()
    except Exception as error:
        print(f"::error::Native launcher verification failed: {error}", flush=True)
        crash = adb("logcat", "-b", "crash", "-d").decode(errors="replace")
        (OUT / "native_launcher_crash.log").write_text(crash)
        playback = adb("logcat", "-d", "-s", "OBLIVION-Wallpaper", "MediaPlayer", "MediaExtractor", "MediaCodec").decode(errors="replace")
        (OUT / "native_launcher_playback.log").write_text(playback)
        for service in ("media.codec", "media.metrics", "SurfaceFlinger", "meminfo"):
            try:
                (OUT / f"native-{service}.txt").write_bytes(adb("shell", "dumpsys", service))
            except (subprocess.CalledProcessError, subprocess.TimeoutExpired):
                pass
        # One annotation preserves the latest stages even when Actions caps
        # the number of annotations from this step. The persistent trace also
        # survives Android logcat pruning (redroid has noisy service logs).
        try:
            private_trace = adb("exec-out", "run-as", PKG, "cat", "files/diagnostics/diagnostic.log").decode(errors="replace")
        except (subprocess.CalledProcessError, subprocess.TimeoutExpired):
            private_trace = ""
        (OUT / "native_launcher_diagnostics.log").write_text(private_trace)
        lines = [row.split("[WALLPAPER] ", 1)[-1] for row in private_trace.splitlines() if "[WALLPAPER] " in row]
        if not lines:
            lines = [row for row in playback.splitlines() if "OBLIVION-Wallpaper" in row]
        export_lines = [row for row in lines if "compatibility" in row or "decoder error" in row]
        print("::notice::Native codec comparison: " + " | ".join(export_lines[-10:]).replace("%", "%25"), flush=True)
        print("::notice::Native wallpaper tail: " + " | ".join(lines[-10:]).replace("%", "%25"), flush=True)
        screenshot("native_launcher_failure.png")
        raise
    sys.exit(0)


if "--dock-only" in sys.argv[2:]:
    verify_movable_dock()
    sys.exit(0)


if "--editor-only" in sys.argv[2:]:
    try:
        verify_editor()
    except Exception as error:
        print(f"::error::Container editor verification failed: {error}", flush=True)
        (OUT / "editor_crash.log").write_bytes(adb("logcat", "-b", "crash", "-d"))
        (OUT / "editor_activity.txt").write_bytes(adb("shell", "dumpsys", "activity", "activities"))
        screenshot("99_editor_test_failure.png")
        raise
    finally:
        adb("shell", "rm", "-f", REMOTE_XML)
    sys.exit(0)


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
        (OUT / "wallpaper_logcat.txt").write_bytes(adb("logcat", "-d", "-s", "OBLIVION-Wallpaper", "AndroidRuntime", "MediaPlayer", "ActivityManager"))
        screenshot("99_wallpaper_test_failure.png")
        raise
    finally:
        (OUT / "wallpaper-pipeline.log").write_text("\n".join(media_trace()) + "\n")
        adb("shell", "rm", "-f", REMOTE_XML, *(f"/sdcard/Download/{name}" for name in NAMES))
