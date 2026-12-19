#!/usr/bin/env python3
"""Focused ARM64 Android/Windows acceptance on the unchanged signed APK."""
from io import BytesIO
from pathlib import Path
import hashlib
import ipaddress
import json
import re
import subprocess
import sys
import tarfile
import time

from PIL import Image
from test_arm64_guest_about import OUT, PKG, adb, create_container, exit_guest, screenshot, tap, ui_target, ui_tree, wait_for
from review_gamepad_live import guest_report, launch_probe, observed_dinput

GAMEPAD = 'pr9-gamepad-probe.txt'
COMPAT = 'pr9-guest-compatibility.txt'
BOX64 = '0.4.5'
BOX_ARCHIVE = f'files/installed_components/box64/box64-{BOX64}.tzst'
BOX_LIVE = 'files/rootfs/usr/local/bin/box64'
PREFS = f'shared_prefs/{PKG}_preferences.xml'


def pick(key=None, text=None):
    tap(wait_for(key or text, lambda: ui_target(f'{PKG}:id/{key}' if key else None, text)))


def back():
    adb('shell', 'input', 'keyevent', 'KEYCODE_BACK')


def report(windows, filename, marker, timeout=30):
    def read():
        data = guest_report(windows, filename)
        if filename == GAMEPAD and 'FAIL ' in data:
            raise AssertionError(data)
        return data if marker in data else None
    return wait_for(f'{filename}: {marker}', read, timeout)


def image_size(name):
    return Image.open(BytesIO(screenshot(name))).size


def verify_overlay(drive, exe):
    # No /dev/uinput controller, Bluetooth device or Android gamepad key event.
    source = Path('app/src/main/assets/inputcontrols/profiles/controls-3.icp')
    profile = json.loads(source.read_text())
    assert profile['name'] == 'Virtual Gamepad'
    before = adb('shell', 'dumpsys', 'input')
    (OUT / 'overlay-android-input-devices.txt').write_bytes(before)
    assert b'PR9 Review USB Gamepad' not in before
    assert b'name="gamepad_model"' not in adb('exec-out', 'run-as', PKG, 'cat', PREFS)
    windows = launch_probe(drive, exe)
    report(windows, GAMEPAD, 'WINDOW Win32', 90)
    back()
    pick('menu_item_input_controls')
    pick('SProfile')
    pick(text='Virtual Gamepad')
    pick('BTConfirm')
    report(windows, GAMEPAD, 'READY slot=', 35)
    wait_for('DirectInput acquired the on-screen device', lambda:
             re.search(r'DINPUT STATE x=', guest_report(windows, 'pr9-wine-input-stack.txt')), 20)
    width, height = image_size('overlay-ready.png')
    assert width > height, (width, height)
    # Render/hit-test share the stock profile's normalized positions, snapped
    # to the short grid. The gesture starts at each rendered element center.
    def point(binding):
        e = next(e for e in profile['elements'] if binding in e['bindings'])
        return round(e['x'] * width), round(e['y'] * height)
    ax, ay = point('GAMEPAD_BUTTON_A')
    x, y = point('GAMEPAD_LEFT_THUMB_RIGHT')
    shift = round(width * .06)
    def swipe(x1, y1, x2, y2):
        adb('shell', 'input', 'touchscreen', 'swipe', *map(str, (x1, y1, x2, y2, 650)))
    swipe(ax, ay, ax, ay)
    report(windows, GAMEPAD, 'PASS A_UP')
    swipe(x, y, x + shift, y)
    report(windows, GAMEPAD, 'PASS RIGHT_CENTER')
    swipe(x, y, x, y - shift)
    result = report(windows, GAMEPAD, 'PASS COMPLETE')
    for line in result.splitlines():
        if line.startswith('PASS '):
            print(f'::notice::On-screen XInput {line}', flush=True)
    dinput = wait_for('actual DirectInput button and stick events', lambda: observed_dinput(
        guest_report(windows, 'pr9-wine-input-stack.txt')), 15)
    print('::notice::On-screen DirectInput ' + ' | '.join(dinput), flush=True)
    screenshot('overlay-windows-events-complete.png')
    exit_guest()


def set_dpi_fixture(drive, dpi):
    # Modify only the disposable prefix, using the same LogPixels value as
    # the container's Wine Configuration slider. Android density is not changed.
    registry = drive.rsplit('/', 1)[0] + '/user.reg'
    data = adb('exec-out', 'run-as', PKG, 'cat', registry).decode()
    header = re.search(r'^\[Control Panel\\\\Desktop\][^\n]*\n', data, re.M)
    assert header, 'missing Wine Desktop registry section'
    start = header.end()
    end = data.find('\n[', start)
    assert end > start
    section = re.sub(r'^"LogPixels"=.*\n?', '', data[start:end], flags=re.M)
    text = data[:start] + section.rstrip("\n") + f'\n"LogPixels"=dword:{dpi:08x}\n' + data[end:]
    file = OUT / f'dpi-{dpi}-desktop-registry.txt'
    file.write_text(text[start:text.find('\n[', start)])
    subprocess.run(['adb', 'shell', '-T', f'run-as {PKG} tee {registry} >/dev/null'], input=text.encode(), check=True)


def verify_dpi(drive, exe):
    for dpi in (120, 144):
        set_dpi_fixture(drive, dpi)
        adb("shell", "run-as", PKG, "rm", "-f", f"{drive}/windows/{COMPAT}")
        windows = launch_probe(drive, exe)
        result = report(windows, COMPAT, 'WINDOW DPI', 85)
        assert f'WINDOW DPI x={dpi} y={dpi}' in result, result
        screenshot(f'guest-{dpi}-dpi.png')
        (OUT / f'guest-{dpi}-dpi-report.txt').write_text(result)
        print(f'::notice::Wine {dpi} DPI: ' + ' | '.join(result.splitlines()), flush=True)
        exit_guest()
        adb('shell', 'am', 'force-stop', PKG)
        adb('shell', 'am', 'start', '-n', f'{PKG}/.MainActivity')
        wait_for('Android launcher after full guest teardown', lambda: ui_target(f'{PKG}:id/BTSelectedLaunch'), 35)


def get_installed():
    data = adb('exec-out', 'run-as', PKG, 'cat', BOX_ARCHIVE)
    return data if data.startswith(bytes.fromhex('28b52ffd')) else None


def spinner_contains(text):
    return next((n for n in ui_tree().iter('node') if n.get('resource-id') == f'{PKG}:id/SBox64Version'
                 and any(k.get('text') == text for k in n.iter('node'))), None)


def verify_component(drive, exe):
    def setup():
        pick('RailSettings')
        pick('RailAdvanced')
    # Prime the container: first launch applies the existing RootFS defaults.
    initial = launch_probe(drive, exe)
    report(initial, COMPAT, 'WINDOW DPI', 90)
    baseline = hashlib.sha256(adb('exec-out', 'run-as', PKG, 'cat', BOX_LIVE)).hexdigest()
    exit_guest()
    adb('shell', 'run-as', PKG, 'rm', '-f', f'{initial}/{COMPAT}')
    setup()
    wait_for('bundled inventory', lambda: spinner_contains('0.4.4'))
    pick('BTInstallBox64')
    pick(text='Download File')
    pick(text=f'Box64 {BOX64}')
    screenshot('component-remote-catalog.png')
    pick('BTConfirm')
    wait_for('downloaded selectable component', lambda: spinner_contains(BOX64), 75)
    archive = wait_for('downloaded component archive', get_installed, 20)
    # Validate the archive rather than counting a menu selection/download start.
    with tarfile.open(fileobj=BytesIO(subprocess.run(['zstd', '-dc'], input=archive, check=True,
                                                     capture_output=True).stdout)) as tar:
        matches = [m for m in tar.getmembers() if m.isfile() and Path(m.name).name == 'box64']
        assert len(matches) == 1, [m.name for m in matches]
        executable = tar.extractfile(matches[0]).read()
    assert executable.startswith(b'\x7fELF')
    digest = hashlib.sha256(executable).hexdigest()
    archive_digest = hashlib.sha256(archive).hexdigest()
    screenshot('component-downloaded-selected.png')
    pick('BTConfirm')
    wait_for('settings saved', lambda: ui_target(f'{PKG}:id/BTSelectedLaunch'))
    assert f'name="box64_version">{BOX64}</string>'.encode() in adb('exec-out', 'run-as', PKG, 'cat', PREFS)
    windows = launch_probe(drive, exe)
    report(windows, COMPAT, 'WINDOW DPI', 95)
    live = hashlib.sha256(adb('exec-out', 'run-as', PKG, 'cat', BOX_LIVE)).hexdigest()
    # The app deliberately rewrites the two legacy RootFS prefixes in the
    # extracted ELF. Read its actual alias marker and prove exact byte equality
    # after that one normal relocation, not just that some Box64 is present.
    marker = adb('exec-out', 'run-as', PKG, 'cat', 'files/rootfs/.winlator/.oblivion-path-relocation-v1')
    alias = marker.strip().rsplit(b'|', 1)[-1]
    previous = b'/data/data/com.winlator/files/rootfs'
    assert len(previous) == len(alias) and alias.endswith(b'f') and b'/com.oblivion.os/.r' in alias, marker
    expected_live = hashlib.sha256(executable.replace(previous, alias)).hexdigest()
    assert expected_live == live and live != baseline, (digest, expected_live, live, baseline, marker)
    summary = (f'Box64 {BOX64} archive SHA-256 {archive_digest}; relocated active executable SHA-256 {live}; '
               f'replaced prior {baseline}; Win32 window started')
    print(f'::notice::{summary}', flush=True)
    (OUT / 'component-installed.txt').write_text(summary + '\n')
    screenshot('component-installed-win32-window.png')
    exit_guest()
    setup()
    wait_for('downloaded component still selected', lambda: spinner_contains(BOX64))
    # Android Wi-Fi toggles do not affect Docker Ethernet, and this
    # Android image could not install an owner rule in its own namespace.
    # Block only HTTPS originating from this disposable bridge container
    # at the Linux host. The published ADB connection on 5555 stays up.
    details = json.loads(subprocess.check_output(['docker', 'inspect', 'oblivion-android']))[0]
    network = details['NetworkSettings']['Networks']['bridge']
    address = str(ipaddress.IPv4Address(network['IPAddress']))
    assert not network['GlobalIPv6Address'], 'unexpected IPv6-enabled redroid bridge'
    command = ['sudo', 'iptables', '-w']
    rule = ['DOCKER-USER', '-s', address, '-p', 'tcp', '--dport', '443', '-j', 'REJECT', '--reject-with', 'tcp-reset']
    subprocess.run(command + ['-I'] + rule, check=True, timeout=15)
    try:
        print('::notice::Offline test blocked redroid HTTPS on the Docker host without disabling ADB', flush=True)
        pick('BTInstallBox64')
        pick(text='Download File')
        tap(wait_for('offline catalog error', lambda: ui_target(text='Could not load the component catalog. '
                     'Check your connection and try again. Installed components are still available.'), 45))
        screenshot('component-installed-offline-error.png')
        pick('BTConfirm')
        wait_for('downloaded component still selected after offline error', lambda: spinner_contains(BOX64))
        assert hashlib.sha256(get_installed()).hexdigest() == archive_digest
        pick('SBox64Version')
        wait_for('built-in and installed component options', lambda: ui_target(text='0.4.4'))
        assert ui_target(text=BOX64)
        screenshot('component-offline-inventory.png')
        back()
        print('::notice::Offline catalog failure preserved built-in and installed Box64 inventory and archive bytes', flush=True)
    finally:
        subprocess.run(command + ['-D'] + rule, check=True, timeout=15)


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    apk, gamepad, compat, mode = sys.argv[2:6]
    adb('install', '-g', apk)
    drive = create_container()
    try:
        {'overlay': verify_overlay, 'dpi': verify_dpi, 'component': verify_component}[mode](
            drive, gamepad if mode == 'overlay' else compat)
    except Exception as exc:
        print(f'::error::{mode} verification stopped: {exc!s}'.splitlines()[0], flush=True)
        screenshot(f'{mode}-failure.png')
        if mode != 'overlay':
            (OUT / f'{mode}-last-win32-report.txt').write_text(guest_report(f'{drive}/windows', COMPAT))
        (OUT / f'{mode}-startup.txt').write_bytes(adb('logcat', '-d', '-s', 'OBLIVION-Startup', 'AndroidRuntime', 'EventHub', 'InputReader'))
        raise


if __name__ == '__main__':
    main()
