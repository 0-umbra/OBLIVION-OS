#!/usr/bin/env python3
"""Exercise real guest error paths in a disposable redroid test container only."""
from contextlib import contextmanager
from concurrent.futures import ThreadPoolExecutor
import subprocess
import time

from test_arm64_guest_about import PKG, OUT, adb, exit_guest, foreground_guest, tap, ui_target, wait_for

ROOT = "files/rootfs"
WINE = ROOT + "/opt/wine/bin/wine"
WFM = ROOT + "/home/xuser-1/.wine/drive_c/windows/oblivion-wfm.exe"


@contextmanager
def unavailable(path):
    moved = path + ".pr9-review-backup"
    adb("shell", "run-as", PKG, "test", "-e", path)
    adb("shell", "run-as", PKG, "test", "!", "-e", moved)
    adb("shell", "run-as", PKG, "mv", path, moved)
    try:
        yield
    finally:
        adb("shell", "run-as", PKG, "mv", moved, path)
        adb("shell", "run-as", PKG, "test", "-e", path)


def diagnostic():
    return adb("exec-out", "run-as", PKG, "cat", "files/diagnostics/diagnostic.log").decode(errors="replace")


def capture_toast(purpose, expected, trigger, interval=35):
    def grab():
        until = time.monotonic() + interval
        while time.monotonic() < until:
            png = adb("exec-out", "screencap", "-p")
            text = subprocess.check_output(["tesseract", "stdin", "stdout", "--dpi", "96", "--psm", "11"],
                                           input=png, stderr=subprocess.DEVNULL, timeout=8).decode(errors="replace")
            if expected.casefold() in " ".join(text.casefold().split()):
                (OUT / f"{purpose}.png").write_bytes(png)
                (OUT / f"{purpose}-ocr.txt").write_text(text)
                return
            time.sleep(.15)
        raise AssertionError(f"No on-screen {purpose} toast verified by OCR: {expected}")

    with ThreadPoolExecutor(max_workers=1) as executor:
        capture = executor.submit(grab)
        trigger()
        capture.result()
    print(f"::notice::Verified genuine {purpose} toast in the native guest workflow", flush=True)


def launch():
    adb("shell", "am", "start", "-n", f"{PKG}/.XServerDisplayActivity", "--ei", "container_id", "1")


def main():
    assert adb("shell", "getprop", "ro.product.cpu.abi").strip() == b"arm64-v8a"
    before = set(diagnostic().splitlines())
    try:
        with unavailable(WINE):
            capture_toast("wine-startup-error", "Container startup failed", launch, 48)
            wait_for("safe return from Wine startup failure", lambda: ui_target(f"{PKG}:id/BTSelectedLaunch"), 45)
            assert any("STARTUP FAILURE" in line and line not in before for line in diagnostic().splitlines())
        launch()
        wait_for("guest entered after restoring Wine", foreground_guest, 45)
        # Don't confuse bridge-not-ready with a failed File Manager launch.
        wait_for("guest File Manager mapped", lambda: True if any(
            "First renderable window mapped; startup completed" in line and line not in before for line in diagnostic().splitlines()) else None, 60)
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        point = wait_for("File Manager drawer action", lambda: ui_target(f"{PKG}:id/menu_item_file_explorer"), 25)
        with unavailable(WFM):
            capture_toast("in-session-file-manager-error", "File Manager did not open", lambda: tap(point), 27)
            assert foreground_guest(), "File Manager open failure stopped the Windows session"
        exit_guest()
    finally:
        (OUT / "guest-error-review.log").write_text("\n".join(line for line in diagnostic().splitlines() if line not in before) + "\n")


if __name__ == "__main__":
    main()
