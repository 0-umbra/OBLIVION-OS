#!/usr/bin/env python3
"""Capture the real File Manager About from a connected ARM64 Android device.

A human first opens the guest dialog. This tool does not start a desktop Wine
substitute, install an APK, change device settings, or upload anything.
"""
import argparse
import hashlib
from io import BytesIO
from pathlib import Path
import re
import subprocess
import sys

PKG = "com.oblivion.os"
EXPECTED = ("OBLIVION OS File Manager", "Version 1.0", "OBLIVION OS integration by 0_umbra")
BRANDED_GUEST = Path(__file__).resolve().parents[1] / "app/src/main/assets/file-explorer/wfm.exe"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path, help="directory for the PNG, manifest, and OCR output")
    parser.add_argument("--serial", help="adb serial if multiple devices are connected (not written to evidence)")
    args = parser.parse_args()
    base = ["adb"] + (["-s", args.serial] if args.serial else [])

    def adb(*command):
        return subprocess.check_output(base + list(command), timeout=20)

    def shell(*command):
        return adb("shell", *command).decode(errors="replace").strip()

    abi = shell("getprop", "ro.product.cpu.abi")
    kernel_arch = shell("uname", "-m")
    if abi != "arm64-v8a" or kernel_arch != "aarch64":
        raise ValueError(f"This is not ARM64 Android (ABI {abi}, kernel {kernel_arch}).")
    sdk = shell("getprop", "ro.build.version.sdk")
    package = shell("dumpsys", "package", PKG)
    if not re.search(r"\bprimaryCpuAbi=arm64-v8a\b", package):
        raise ValueError("The installed APK is not running with the ARM64 app ABI.")
    version = re.search(r"\bversionName=(\S+)", package)

    def require_guest_foreground():
        activities = shell("dumpsys", "activity", "activities")
        if not any("ResumedActivity" in row and f"{PKG}/.XServerDisplayActivity" in row
                   for row in activities.splitlines()):
            raise ValueError("The Android-hosted Windows display is not the foreground activity.")

    require_guest_foreground()
    active = shell("run-as", PKG, "readlink", "files/rootfs/home/xuser")
    if not re.fullmatch(r"xuser-\d+", active):
        raise ValueError("Could not identify the currently active OBLIVION OS container.")
    guest = adb("exec-out", "run-as", PKG, "cat", f"files/rootfs/home/{active}/.wine/drive_c/windows/wfm.exe")
    guest_digest = hashlib.sha256(guest).hexdigest()
    if guest_digest != hashlib.sha256(BRANDED_GUEST.read_bytes()).hexdigest():
        raise ValueError("The running container does not contain this checkout's branded WFM binary.")

    require_guest_foreground()
    pixels = adb("exec-out", "screencap", "-p")
    require_guest_foreground()
    if not pixels.startswith(b"\x89PNG\r\n\x1a\n"):
        raise ValueError("adb did not return a PNG screenshot.")
    args.output.mkdir(parents=True, exist_ok=True)
    shot = args.output / "file-manager-about-android-arm64.png"
    shot.write_bytes(pixels)
    report = (f"Android SDK: {sdk}\nDevice ABI: {abi}\nKernel: {kernel_arch}\nApp ABI: arm64-v8a\n"
              f"App version: {version.group(1) if version else 'unknown'}\n"
              f"Container: {active}\nForeground: {PKG}/.XServerDisplayActivity\n"
              f"Branded WFM SHA-256: {guest_digest}\nScreenshot SHA-256: {hashlib.sha256(pixels).hexdigest()}\n")
    ocr_result = "not run (tesseract is unavailable)"
    matched = False
    try:
        samples = [("native", pixels)]
        try:
            from PIL import Image
            with Image.open(shot) as source:
                enlarged = source.resize((source.width * 2, source.height * 2), Image.Resampling.LANCZOS)
                buffer = BytesIO()
                enlarged.save(buffer, "PNG")
                samples.insert(0, ("2x", buffer.getvalue()))
        except ImportError:
            pass
        results = []
        for label, sample in samples:
            text = subprocess.check_output(["tesseract", "stdin", "stdout", "--dpi", "96", "--psm", "11"],
                                           input=sample, stderr=subprocess.DEVNULL, timeout=30).decode(errors="replace")
            results.append(f"--- {label} ---\n{text}")
            if all(line in " ".join(text.split()) for line in EXPECTED):
                matched = True
                break
        (args.output / "file-manager-about-ocr.txt").write_text("\n".join(results), encoding="utf-8")
        ocr_result = "all three expected lines matched" if matched else "not confirmed: inspect the screenshot manually"
    except (FileNotFoundError, subprocess.SubprocessError):
        pass
    (args.output / "file-manager-about-android-arm64.txt").write_text(report + f"Dialog text: {ocr_result}\n", encoding="utf-8")
    print(f"Saved {shot}. Dialog text: {ocr_result}.")
    # Even an OCR failure preserves raw device evidence, but is not a pass.
    return 0 if matched else 1


if __name__ == "__main__":
    try:
        sys.exit(main())
    except (OSError, ValueError, subprocess.SubprocessError) as error:
        sys.exit(str(error))
