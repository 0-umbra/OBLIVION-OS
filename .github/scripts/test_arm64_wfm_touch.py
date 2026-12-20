#!/usr/bin/env python3
"""Exercise WFM via Android touchscreen events and verify actual disposable guest files.

OCR only locates visible touch targets. File assertions independently read drive_c
as the app user. No Win32 messages are injected by this test.
"""
import csv
import io
import re
import subprocess
import sys
import tempfile
import time
from collections import defaultdict
from pathlib import Path

from PIL import Image, ImageChops, ImageStat
from test_arm64_guest_about import PKG, OUT, adb, create_container, exit_guest, open_session_drawer, foreground_guest, screenshot, tap, ui_target, ui_tree, wait_for

FIRST = b"alpha\r\nunchanged\x00bytes\xff"
SECOND = b"bravo\nother bytes\x01"
LABEL = "TouchFixture"


def notice(msg):
    print(f"::notice::{msg}", flush=True)


def norm(s):
    return re.sub(r"[^a-z0-9:]", "", s.lower())


def scan(label="current"):
    original = Image.open(io.BytesIO(screenshot(label + ".png"))).convert("RGB")
    enlarged = original.resize((original.width * 3, original.height * 3))
    data = io.BytesIO()
    enlarged.save(data, "PNG")
    raw = subprocess.check_output(["tesseract", "stdin", "stdout", "--psm", "11", "tsv"],
                                  input=data.getvalue(), stderr=subprocess.DEVNULL, timeout=15).decode()
    (OUT / (label + ".tsv")).write_text(raw)
    groups = defaultdict(list)
    for row in csv.DictReader(io.StringIO(raw), delimiter="\t"):
        if not row.get("text", "").strip():
            continue
        line = tuple(row[k] for k in ("block_num", "par_num", "line_num"))
        groups[line].append((row["text"], *(int(row[k]) // 3 for k in ("left", "top", "width", "height"))))
    return groups.values()


def options(lines, text):
    wanted = norm(text)
    for line in lines:
        for i in range(len(line)):
            for j in range(i + 1, len(line) + 1):
                cells = line[i:j]
                observed = "".join(c[0] for c in cells)
                # The short extension is sometimes rasterized as .tet or .t<t.
                # The unique fixture basename locates the row; ADB checks the
                # exact extension and bytes independently.
                same_fixture = (text.endswith(".txt") and len(cells) == 1
                                and norm(observed.split(".", 1)[0]) == norm(text[:-4]))
                if norm(observed) == wanted or same_fixture:
                    _, x, y, _, h = cells[0]
                    yield (x + (cells[-1][1] + cells[-1][3] - x) // 2, y + h // 2)


def locate(text, *, label="current", region=lambda p: True, last=False, timeout=20):
    def lookup():
        matches = sorted((p for p in options(scan(label), text) if region(p)), key=lambda p: (p[1], p[0]))
        return matches[-1 if last else 0] if matches else None
    point = wait_for(f"visible guest label {text!r} ({label})", lookup, timeout)
    print(f"{label}: {text} -> {point}", flush=True)
    return point


def double_tap(point):
    x, y = point
    adb("shell", f"input touchscreen tap {x} {y}; input touchscreen tap {x} {y}")


def hold(point):
    x, y = map(str, point)
    adb("shell", "input", "touchscreen", "swipe", x, y, x, y, "1400")


def menu(point, command, label):
    hold(point)
    # For menus shown from a file pane use a menu label beneath the toolbar.
    tap(locate(command, label=label, region=lambda p: p[1] >= point[1] - 8 and p[0] >= point[0] - 10))


def back_to(parent):
    tap(locate("Up", label="up-to-" + parent))


def folder(name):
    name_header = locate("Name")
    point = locate(name, label="folder-" + name, last=True,
                   region=lambda p: p[1] > name_header[1] and p[0] >= name_header[0] - 20)
    double_tap(point)


def enter_fixture(folder_name="Source"):
    # OCR of short drive labels depends on device DPI and often mistakes the
    # drive icon plus C: for letters. Drive the normal address edit instead.
    _, top = locate("Name")
    crumb = locate("Computer", label="computer-address", last=True,
                   region=lambda p: 0 < top - p[1] < 55)
    tap((crumb[0] + 100, crumb[1]))
    adb("shell", "input", "text", f"'C:\\TouchFixture\\{folder_name}'")
    adb("shell", "input", "keyevent", "KEYCODE_ENTER")


def verify(path, data):
    parent, leaf = path.rsplit("/", 1)

    def check():
        if data is None:
            # Insist on a successful parent listing: a shell-quoting error,
            # missing directory or permission denial must not count as absence.
            listing = adb("exec-out", "run-as", PKG, "ls", "-1A", parent).decode().splitlines()
            return True if leaf not in listing else None
        return True if adb("exec-out", "run-as", PKG, "cat", path) == data else None

    try:
        wait_for(f"expected guest bytes at {path}" if data is not None else f"absence of {path}", check, 15)
    finally:
        files = adb("exec-out", "run-as", PKG, "ls", "-1A", parent).decode().splitlines()
        print(f"Guest directory {parent.rsplit('/', 1)[-1]} listing: {files}", flush=True)


def view_bounds(tree, name):
    n = next((n for n in tree.iter("node") if n.get("resource-id") == f"{PKG}:id/{name}"), None)
    return tuple(map(int, re.findall(r"\d+", n.get("bounds")))) if n is not None else None


def tap_view(name):
    tap(wait_for(name, lambda: ui_target(f"{PKG}:id/{name}")))


def drawer_geometry(left, right):
    tree = ui_tree()
    root = view_bounds(tree, "SessionRoot") or view_bounds(tree, "FLXServerDisplay")
    if root is None:
        width, height = Image.open(io.BytesIO(adb("exec-out", "screencap", "-p"))).size
        root = (0, 0, width, height)
    l = view_bounds(tree, "NavigationView")
    r = view_bounds(tree, "SessionActions")
    assert bool(l) == left and bool(r) == right, (l, r)
    width = root[2] - root[0]
    if l:
        assert l[0] - root[0] < width * .12 and l[2] < root[0] + width * .45, (l, root)
    if r:
        assert root[2] - r[2] < width * .12 and r[0] > root[0] + width * .55, (r, root)


def verify_navigation_back_contrast():
    tap_view("LauncherSettings")
    button_id = "android:id/button2"
    point = wait_for("launcher navigation Back", lambda: ui_target(button_id))
    button = next(n for n in ui_tree().iter("node") if n.get("resource-id") == button_id)
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", button.get("bounds")))
    # Exclude the outside edge/ripple and sample the rendered label and surface.
    dx, dy = (x2 - x1) // 10, (y2 - y1) // 4
    image = Image.open(io.BytesIO(screenshot("release-launcher-navigation-back.png"))).convert("RGB")
    crop = image.crop((x1 + dx, y1 + dy, x2 - dx, y2 - dy))
    colors = crop.getcolors(crop.width * crop.height)

    def luminance(rgb):
        return sum(weight * (v / 12.92 if v <= 0.04045 else ((v + 0.055) / 1.055) ** 2.4)
                   for weight, channel in zip((0.2126, 0.7152, 0.0722), rgb) for v in [channel / 255])

    surface = luminance(max(colors)[1]) + 0.05
    ratio = max(max(surface / (luminance(rgb) + 0.05), (luminance(rgb) + 0.05) / surface)
                for count, rgb in colors if count >= 8)
    assert ratio >= 4.5, f"Launcher navigation Back has only {ratio:.2f}:1 contrast"
    tap(point)
    wait_for("launcher navigation closed with Back", lambda: True if ui_target(button_id) is None else None)
    notice(f"Launcher navigation Back measured {ratio:.2f}:1 contrast and dismissed the dialog")


def verify_navigation():
    verify_navigation_back_contrast()
    for destination, target, dismiss in (
        ("Shortcuts", "menu_item_view_style", None),
        ("InputControls", "BTImportProfile", None),
        ("Settings", "SettingsScroll", None),
        ("Diagnostics", "TVDiagnosticLog", "BTDialogBack"),
        ("About", "BTOpenLicenses", "BTDialogBack"),
        ("Containers", "BTWorkspacePicker", None),
    ):
        tap_view("LauncherSettings")
        if destination == "Shortcuts":
            wait_for("navigation panel fully visible", lambda: ui_target(f"{PKG}:id/RailAbout"))
            screenshot("release-launcher-navigation.png")
        tap_view("Rail" + destination)
        wait_for(destination + " view", lambda: ui_target(f"{PKG}:id/{target}"))
        if dismiss:
            tap_view(dismiss)
    notice("Launcher gear opened all six existing destinations and returned to Containers")


def verify_drawers():
    desktop = Image.open(io.BytesIO(adb("exec-out", "screencap", "-p"))).convert("RGB")
    tap_view("ToggleInputDrawer")
    tap_view("ToggleSessionDrawer")
    drawer_geometry(True, True)
    both = Image.open(io.BytesIO(screenshot("release-drawers-both.png"))).convert("RGB")
    w, h = desktop.size
    center = (w * 45 // 100, h // 3, w * 55 // 100, h * 2 // 3)
    assert max(ImageStat.Stat(ImageChops.difference(desktop.crop(center), both.crop(center))).mean) < 4, "guest center was dimmed or covered"
    tap_view("ToggleSessionDrawer")
    drawer_geometry(True, False)
    screenshot("release-drawer-input-left.png")
    tap_view("ToggleSessionDrawer")
    tap_view("ToggleInputDrawer")
    drawer_geometry(False, True)
    screenshot("release-drawer-session-right.png")
    tap_view("ToggleSessionDrawer")
    drawer_geometry(False, False)
    notice("Both guest drawers independently toggled, with the center unoccupied")
    for toggle, action, result, dismiss in (
        ("ToggleInputDrawer", "active_windows", "BTConfirm", "BTConfirm"),
        ("ToggleInputDrawer", "screen_effect", "SBBrightness", "BTCancel"),
        ("ToggleInputDrawer", "magnifier", "BTHide", "BTHide"),
        ("ToggleInputDrawer", "touchpad_help", "BTConfirm", "BTConfirm"),
        ("ToggleSessionDrawer", "task_manager", "BTConfirm", "BTConfirm"),
        ("ToggleSessionDrawer", "diagnostics", "TVDiagnosticLog", "BTDialogBack"),
        ("ToggleSessionDrawer", "legal_notices", "TVLegalBody", "BTDialogBack"),
    ):
        tap_view(toggle)
        tap_view("menu_item_" + action)
        wait_for(action + " dialog or overlay", lambda: ui_target(f"{PKG}:id/{result}"))
        tap_view(dismiss)
        if action == "touchpad_help":
            tap_view(toggle)
        notice("Opened and dismissed original " + action + " action")
    for _ in range(2):
        tap_view("ToggleInputDrawer")
        tap_view("menu_item_toggle_fullscreen")
        drawer_geometry(False, False)
    notice("Toggled fullscreen twice without ending the guest session")


def open_drawer_wfm():
    open_session_drawer()
    explorer = wait_for("File Explorer drawer action", lambda: ui_target(f"{PKG}:id/menu_item_file_explorer"), 25)
    screenshot("in-session-action-panes.png")
    tap(explorer)
    locate("Name", label="drawer-wfm", timeout=45)


def relative_mode(on):
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    tap(wait_for("Input Controls drawer action", lambda: ui_target(f"{PKG}:id/menu_item_input_controls")))
    control = f"{PKG}:id/CBRelativeMouseMovement"
    checkbox = wait_for("Relative Mouse Movement checkbox", lambda: ui_target(control))
    node = next(node for node in ui_tree().iter("node") if node.get("resource-id") == control)
    if (node.get("checked") == "true") != on:
        tap(checkbox)
    screenshot("relative-dialog-" + str(on).lower() + ".png")
    tap(wait_for("Input Controls confirm", lambda: ui_target(f"{PKG}:id/BTConfirm")))
    time.sleep(.6)


def test_virtual_cursor():
    # Move the virtual cursor to the file without clicking. After toggling
    # relative input, a touch far from the file must click at the cursor,
    # not at the finger. The selected-count label proves where it landed.
    # Copied now contains only Bravo.txt, verified on disk below. Its only
    # file row can be located by the Type cell even when OCR omits its name.
    name_x, heading_y = locate("Name")
    _, y = locate("TXT File", label="virtual-cursor-target", region=lambda p: p[1] > heading_y)
    x = name_x + 18
    adb("shell", "input", "touchscreen", "swipe", str(x + 65), str(y + 32), str(x), str(y), "350")
    relative_mode(True)
    tap((x + 90, y + 95))
    locate("1 selected", label="virtual-cursor-selection")
    notice("Relative virtual cursor selected the guest file when tapped away from its screen position")
    relative_mode(False)


ELF_FIXTURE = bytes([127, 69, 76, 70, 2, 1, 1] + [0] * 11 + [62, 0] + [0] * 44)


def safe_open_checks(directory):
    enter_fixture("LaunchCheck")
    # Both entry points exercise the same on-screen File Manager in the same running guest.
    for route in ("double-tap", "context-open"):
        row = locate("LinuxProof.exe", label="elf-row-" + route)
        if route == "double-tap":
            double_tap(row)
        else:
            menu(row, "Open", "elf-menu")
        locate("Linux/Unix ELF", label="elf-warning-" + route)
        locate("x86-64", label="elf-warning-" + route)
        tap(locate("OK", label="elf-warning-" + route))
        assert foreground_guest(), "unsafe Open closed the guest"
        verify(directory + "/LinuxProof.exe", ELF_FIXTURE)
    double_tap(locate("BlenderTest.tar.xz", label="archive-row"))
    locate("XZ", label="archive-extraction-offer")
    tap(locate("No", label="archive-extraction-offer"))
    assert foreground_guest()
    screenshot("safe-open-existing-guest-alive.png")
    notice("ELF double-tap and context Open were blocked without changing bytes; XZ offered extraction; same guest stayed alive")


def main():
    base = create_container() + "/" + LABEL
    tree = ui_tree()
    assert view_bounds(tree, "LauncherSettings") and view_bounds(tree, "BTWorkspacePicker")
    assert not view_bounds(tree, "BTMoveWorkspace") and not view_bounds(tree, "TVSelectedState")
    assert not any(n.get("text") == "Stopped" for n in tree.iter("node"))
    screenshot("release-launcher.png")
    verify_navigation()
    subprocess.run([sys.executable, ".github/scripts/test_launcher_wallpaper.py", str(OUT), "--dock-only"], check=True)
    source, copied, moved, launch_check = (base + "/" + part for part in ("Source", "Copied", "Moved", "LaunchCheck"))
    adb("shell", "run-as", PKG, "mkdir", "-p", source, copied, moved, launch_check)
    import io as binary_io
    import tarfile
    archive = binary_io.BytesIO()
    with tarfile.open(fileobj=archive, mode="w:xz") as tar:
        entry = tarfile.TarInfo("readme.txt")
        entry.size = 4
        tar.addfile(entry, binary_io.BytesIO(b"test"))
    with tempfile.TemporaryDirectory() as tmp:
        for name, bytes_, directory in (("Alpha.txt", FIRST, source), ("Bravo.txt", SECOND, source),
                                         ("LinuxProof.exe", ELF_FIXTURE, launch_check),
                                         ("BlenderTest.tar.xz", archive.getvalue(), launch_check)):
            local = Path(tmp) / name
            local.write_bytes(bytes_)
            remote = "/data/local/tmp/oblivion-" + name
            adb("push", str(local), remote)
            adb("shell", "run-as", PKG, "cp", remote, directory + "/" + name)
    tap(wait_for("the selected container launch", lambda: ui_target(f"{PKG}:id/BTSelectedLaunch")))
    wait_for("guest desktop", foreground_guest, 80)
    time.sleep(8)
    verify_drawers()
    open_drawer_wfm()
    safe_open_checks(launch_check)
    verify(launch_check + "/BlenderTest.tar.xz", archive.getvalue())
    # Use the actual Computer breadcrumb to return to the same initial state.
    # Do not navigate by repeatedly OCR-reading the short Up or Source labels.
    _, top = locate("Name")
    tap(locate("Computer", label="return-to-computer", last=True,
               region=lambda p: 0 < top - p[1] < 55))
    enter_fixture()

    point = locate("Alpha.txt", label="touch-source")
    hold(point)
    locate("Select", label="touch-long-press", region=lambda p: p[1] >= point[1] - 8)
    # Tap a blank part of the screen outside this popup, then re-open it.
    tap((point[0] - 65, point[1] + 165))
    time.sleep(.4)
    assert not list(options(scan("touch-dismissed"), "Clear Selection")), "context menu did not dismiss"
    notice("Touch long-press opened the actual context menu; outside touch dismissed it")
    menu(locate("Alpha.txt"), "Select", "touch-select")
    tap(locate("Bravo.txt", label="touch-add-selection"))
    locate("2 selected", label="touch-two-selected")
    notice("Touch multi-selection selected both guest items")
    # The selected-row accent can make file labels unreadable to OCR. The
    # item layout did not move, so use the already observed Alpha hit-test.
    menu(point, "Copy", "touch-multi-copy")
    back_to(LABEL)
    folder("Copied")
    heading = locate("Name")
    menu((heading[0] + 45, heading[1] + 65), "Paste", "touch-copy-paste")
    for path in (source, copied):
        verify(path + "/Alpha.txt", FIRST)
        verify(path + "/Bravo.txt", SECOND)
    screenshot("touch-copied.png")
    notice("Touch selected two items and copied both between guest folders with identical bytes")

    menu(locate("Alpha.txt"), "Cut", "touch-cut")
    verify(copied + "/Alpha.txt", FIRST)
    back_to(LABEL)
    folder("Moved")
    heading = locate("Name")
    menu((heading[0] + 45, heading[1] + 65), "Paste", "touch-move-paste")
    verify(moved + "/Alpha.txt", FIRST)
    verify(copied + "/Alpha.txt", None)
    verify(copied + "/Bravo.txt", SECOND)
    screenshot("touch-moved.png")
    notice("Touch cut/paste moved the guest file and preserved its bytes")

    menu(locate("Alpha.txt"), "Rename", "touch-rename-menu")
    locate("New name", label="touch-rename-dialog")
    adb("shell", "input", "text", "Renamed")
    tap(locate("OK", label="touch-rename-submit"))
    verify(moved + "/Renamed.txt", FIRST)
    verify(moved + "/Alpha.txt", None)
    screenshot("touch-renamed.png")
    notice("Touch selected Rename; fixture bytes and its .txt extension were preserved")

    menu(locate("Renamed.txt"), "Delete", "touch-delete-menu")
    locate("Permanently delete", label="touch-delete-confirmation")
    verify(moved + "/Renamed.txt", FIRST)
    tap(locate("Yes", label="touch-delete-confirmation"))
    verify(moved + "/Renamed.txt", None)
    verify(source + "/Alpha.txt", FIRST)
    verify(source + "/Bravo.txt", SECOND)
    assert foreground_guest(), "guest stopped during touch operations"
    screenshot("touch-after-delete.png")
    notice("Touch confirmed deletion; only the intended guest file was removed")
    back_to(LABEL)
    folder("Copied")
    verify(copied + "/Bravo.txt", SECOND)
    try:
        test_virtual_cursor()
    except Exception:
        scan("virtual-cursor-failure")
        raise
    finally:
        exit_guest()
        screenshot("touch-android-exit.png")
        notice("Android Exit returned the touch test to the same launcher")


if __name__ == "__main__":
    try:
        main()
    except Exception as error:
        lines = scan("touch-failure")
        words = " | ".join(" ".join(cell[0] for cell in line) for line in lines)
        print("::notice::Failure screenshot OCR: " + words[:1450].replace("%", "%25"), flush=True)
        print(f"::error::Touch verification: {error}", flush=True)
        raise
    finally:
        (OUT / "touch-logcat.txt").write_bytes(adb("logcat", "-d", "-t", "1500"))
