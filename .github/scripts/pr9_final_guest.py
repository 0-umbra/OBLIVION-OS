#!/usr/bin/env python3
"""Fresh/upgrade and targeted Windows guest acceptance on disposable redroid."""
import hashlib
import json
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from io import BytesIO

from PIL import Image
from pr9_release_replay import click, coords, key, notice, rid
from review_gamepad_live import guest_report, launch_probe
from review_guest_compatibility import BOX_ARCHIVE, BOX_LIVE, PREFS, COMPAT, BOX64, report, verify_component
from test_arm64_guest_about import OUT, PKG, adb, create_container, exit_guest, foreground_guest, screenshot, tap, ui_target, ui_tree, wait_for

ROOT = 'files/rootfs'
HOME = ROOT + '/home/xuser-1'
CFG = HOME + '/.container'
DRIVE = HOME + '/.wine/drive_c'
BASE_APK_SHA = 'b950f94fe8107e27380507368109b180fe77106852d0a96d70a266c1a691d015'


def private(*args):
    return adb('exec-out', 'run-as', PKG, *args)


def read(path):
    return private('cat', path)


def sha(path):
    result = private('sha256sum', path).split()[0].decode()
    assert re.fullmatch('[0-9a-f]{64}', result), (path, result)
    return result


def prefs():
    try:
        return {n.get('name'): n.get('value', n.text) for n in ET.fromstring(read(PREFS))}
    except ET.ParseError:
        return {}


def version(expected):
    package = adb('shell', 'dumpsys', 'package', PKG).decode()
    assert re.search(rf'\bversionCode={expected}\b', package), package[:2500]
    return re.search(r'firstInstallTime=(.+)', package)[1]


def app_version_marker():
    cfg = json.loads(read(CFG))
    return cfg['extraData']['appVersion'] if 'extraData' in cfg else cfg['extra']['appVersion']


def mappings(config):
    return config.get('drives', f'D:/storage/emulated/0/DownloadE:/data/data/{PKG}/storage')


def first_guest(drive, compat):
    windows = launch_probe(drive, compat)
    report(windows, COMPAT, 'WINDOW DPI', 100)
    return windows


def fresh(apk, compat):
    assert b'package:' not in adb('shell', 'pm', 'list', 'packages', PKG)
    adb('install', '-g', apk)
    version(35)
    drive = create_container()
    assert read(ROOT + '/.winlator/.rfs_version').strip() == b'24'
    assert 'box64_version' not in prefs() and 'current_box64_version' not in prefs(), prefs()
    first_guest(drive, compat)
    wait_for('default Box64 activation', lambda: True if prefs().get('current_box64_version') == '0.4.4' else None)
    assert read(BOX_LIVE).startswith(b'\x7fELF')
    assert prefs().get('box64_version', '0.4.4') == '0.4.4'
    screenshot('fresh-default-win32.png')
    exit_guest()
    notice('Fresh v35 installation: RootFS 24, effective Box64 0.4.4, and real Win32 window launched')


def upgrade(old, apk, compat):
    with open(old, 'rb') as source:
        assert hashlib.file_digest(source, 'sha256').hexdigest() == BASE_APK_SHA
    assert b'package:' not in adb('shell', 'pm', 'list', 'packages', PKG)
    adb('install', '-g', old)
    installed_at = version(34)
    drive = create_container()
    # Install/select 0.4.5 through real Settings and prove activation, not only a pref.
    verify_component(drive, compat)
    key('KEYCODE_BACK')
    wait_for('launcher before signed in-place update', lambda: ui_target(f'{PKG}:id/BTSelectedLaunch'))
    prefix_marker = DRIVE + '/pr9-retained-user-file.txt'
    token = b'populated v34 Wine prefix: retained through v35\n'
    fixture = OUT / 'retained-user-file.txt'
    fixture.write_bytes(token)
    adb('push', str(fixture), '/data/local/tmp/pr9-retained-user-file.txt')
    adb('shell', 'run-as', PKG, 'cp', '/data/local/tmp/pr9-retained-user-file.txt', prefix_marker)
    preserved = {p: sha(p) for p in (BOX_ARCHIVE, BOX_LIVE, prefix_marker, ROOT + '/.winlator/.rfs_version')}
    original = json.loads(read(CFG))
    assert str(app_version_marker()) == '34'
    assert prefs().get('box64_version') == prefs().get('current_box64_version') == BOX64
    old_links = {letter: private('readlink', HOME + '/.wine/dosdevices/' + letter + ':') for letter in 'de'}
    adb('shell', 'am', 'force-stop', PKG)
    # Real same-package replacement on the same populated Android installation.
    adb('install', '-r', apk)
    assert version(35) == installed_at
    adb('shell', 'am', 'start', '-n', f'{PKG}/.MainActivity')
    wait_for('same populated launcher after update', lambda: ui_target(f'{PKG}:id/BTSelectedLaunch'), 60)
    assert all(sha(p) == digest for p, digest in preserved.items())
    assert prefs().get('box64_version') == BOX64 and str(app_version_marker()) == '34'
    # Clear only the old harness-generated report, not any user data.
    adb('shell', 'run-as', PKG, 'rm', '-f', f'{drive}/windows/{COMPAT}')
    first_guest(drive, compat)
    wait_for('v35 container startup marker committed', lambda: True if str(app_version_marker()) == '35' else None)
    assert prefs().get('box64_version') == prefs().get('current_box64_version') == BOX64, prefs()
    assert all(sha(p) == digest for p, digest in preserved.items()), preserved
    current = json.loads(read(CFG))
    assert current['name'] == original['name'] and mappings(current) == mappings(original)
    assert old_links == {letter: private('readlink', HOME + '/.wine/dosdevices/' + letter + ':') for letter in 'de'}
    assert read(prefix_marker) == token
    logs = adb('logcat', '-d', '-s', 'OBLIVION-Startup').decode()
    assert 'applyGeneralPatches (appVersion/rfsVersion changed or wineprefix updated)' in logs
    (OUT / 'upgrade.json').write_text(json.dumps({'before': 34, 'after': 35, 'box64': BOX64,
                                                 'preserved_sha256': preserved}, indent=2))
    screenshot('upgraded-box64-win32.png')
    exit_guest()
    notice('Signed v34→v35 in-place update passed: same install, container, RootFS marker, Wine C: fixture, D:/E:, and Box64 0.4.5 archive/executable bytes; Win32 launched')


def drive_ops(apk, probe):
    adb('install', '-g', apk)
    drive = create_container()
    subprocess.run([sys.executable, '.github/scripts/test_launcher_wallpaper.py', str(OUT), '--drive-save-only'], check=True)
    # Known runtime file for our disposable probe lives outside the test path on F:.
    windows = launch_probe(drive, probe)
    def drive_report():
        result = guest_report(windows, 'pr9-mapped-drive.txt')
        return result if result.startswith(('PASS F ', 'FAIL F ')) else None
    result = wait_for('actual Win32 mapped-drive report', drive_report, 100)
    assert result.strip() == 'PASS F write move read delete', result
    assert private('readlink', HOME + '/.wine/dosdevices/d:').strip() == b'/storage/emulated/0/Download'
    assert private('readlink', HOME + '/.wine/dosdevices/e:').strip() in (
        f'/data/user/0/{PKG}/storage'.encode(), f'/data/data/{PKG}/storage'.encode())
    assert mappings(json.loads(read(CFG))).startswith(f'D:/storage/emulated/0/DownloadE:/data/data/{PKG}/storageF:')
    screenshot('f-drive-win32-verified.png')
    notice('Win32 wrote, moved, read exact bytes and deleted a disposable F: file; D:/E: config and guest links retained')
    # A one-shot Win32 command may let the app return to the launcher itself.
    if not ui_target(f'{PKG}:id/BTSelectedLaunch'):
        try:
            exit_guest()
        except RuntimeError:
            if not ui_target(f'{PKG}:id/BTSelectedLaunch'):
                raise
    wait_for('clean return to launcher after mapped-drive probe', lambda: ui_target(f'{PKG}:id/BTSelectedLaunch'))


def pip(drive, compat):
    first_guest(drive, compat)
    click('ToggleSessionDrawer')
    assert ui_target(f'{PKG}:id/menu_item_logs') is None
    notice('Logs hidden with debugging disabled')
    click('menu_item_pip_mode')
    def pinned():
        data = adb('shell', 'dumpsys', 'activity', 'activities').decode()
        return data if 'mode=pinned' in data else None
    wait_for('Android pinned mode', pinned, 25)
    screenshot('guest-pip.png')
    # Tap real Android system PiP controls, using WM Shell's own current bounds.
    (OUT / 'pip-task.txt').write_text(pinned())
    shell_state = adb('shell', 'dumpsys', 'activity', 'service', 'com.android.systemui/.SystemUIService').decode()
    (OUT / 'pip-systemui.txt').write_text(shell_state)
    bounds = re.search(r'PipBoundsState\s+mBounds=Rect\((\d+),\s*(\d+)\s*-\s*(\d+),\s*(\d+)\)', shell_state)
    assert bounds, 'Pinned task entered, but SystemUI exposed no PiP window coordinates'
    x1, y1, x2, y2 = map(int, bounds.groups())
    frame = Image.open(BytesIO(screenshot('guest-pip-bounds.png')))
    assert 0 <= x1 < x2 <= frame.width and 0 <= y1 < y2 <= frame.height, bounds.groups()
    tap(((x1+x2)//2, (y1+y2)//2))
    def expand_button():
        for n in ui_tree().iter('node'):
            label = ' '.join(n.get(k, '') for k in ('resource-id', 'content-desc', 'text')).lower()
            if 'expand' in label or 'full screen' in label or 'fullscreen' in label:
                if n.get('package') in ('com.android.systemui', 'com.android.wm.shell'):
                    x1,y1,x2,y2 = coords(n)
                    return (x1+x2)//2, (y1+y2)//2
        return None
    tap(wait_for('system PiP expand control', expand_button, 20))
    wait_for('return from PiP in the existing foreground guest', lambda: foreground_guest() if not pinned() else None, 25)
    click('ToggleInputDrawer'); click('menu_item_active_windows')
    wait_for('restored guest Active Windows dialog', lambda: ui_target(f'{PKG}:id/BTConfirm'))
    click('BTConfirm')
    screenshot('guest-pip-restored.png')
    notice('Entered PiP and restored the existing guest to full screen')
    exit_guest()


def logs(drive, compat):
    first_guest(drive, compat)
    click('ToggleSessionDrawer')
    assert ui_target(f'{PKG}:id/menu_item_logs') is None
    click('ToggleSessionDrawer')
    exit_guest()
    click('LauncherSettings'); click('RailSettings'); click('RailAdvanced')
    for _ in range(6):
        target = ui_target(f'{PKG}:id/CBEnableWineDebug')
        if target:
            tap(target)
            break
        x1,y1,x2,y2 = coords(rid(ui_tree(), 'SettingsScroll'))
        x = str((x1+x2)//2)
        adb('shell', 'input', 'swipe', x, str(y2-35), x, str(y1+35), '450')
    else:
        raise AssertionError('Wine debug checkbox not reachable')
    click('BTConfirm')
    wait_for('saved Wine debug preference', lambda: True if prefs().get('enable_wine_debug') == 'true' else None)
    click('BTSelectedLaunch')
    wait_for('debug guest foreground', foreground_guest, 85)
    click('ToggleSessionDrawer'); click('menu_item_logs')
    wait_for('real Logs dialog', lambda: ui_target(text='Logs'))
    screenshot('logs-enabled.png')
    notice('Logs visible and dialog opens after enabling Wine debug in Settings')
    key('KEYCODE_BACK')
    exit_guest()


def keyboard(drive, compat):
    adb('shell', 'run-as', PKG, 'rm', '-f', f'{drive}/windows/{COMPAT}')
    first_guest(drive, compat)
    click('ToggleInputDrawer'); click('menu_item_keyboard')
    ime = wait_for('Android soft IME shown', lambda: state if re.search(r'mInputShown=true|mIsInputViewShown=true',
                   state := adb('shell', 'dumpsys', 'input_method').decode()) else None)
    (OUT / 'ime.txt').write_text(ime)
    image = Image.open(BytesIO(screenshot('ime-keyboard.png')))
    # OCR localizes actual on-screen letter keys. No shell input text/keyevent is used to type.
    crop = image.crop((0, image.height//2, image.width, image.height))
    crop.resize((crop.width*2, crop.height*2)).save(OUT / 'ime-keys.png')
    tsv = subprocess.check_output(['tesseract', str(OUT/'ime-keys.png'), 'stdout', '--psm', '11', 'tsv'], text=True)
    points = {}
    for row in tsv.splitlines()[1:]:
        fields = row.split('\t')
        if len(fields) == 12 and len(fields[11]) == 1 and fields[11].lower() in 'abc':
            x, y, w, h = map(int, fields[6:10]); points[fields[11].lower()] = (x//2+w//4, y//2+h//4+image.height//2)
    assert points.keys() >= set('abc'), f'Android IME keys could not be localized: {points}'
    for char in 'abc':
        tap(points[char])
    def text_received():
        chars = re.findall(rb'^CHAR code=(\d+)', read(f'{DRIVE}/windows/{COMPAT}'), re.M)
        text = ''.join(chr(int(c)) for c in chars)
        return text if text.lower().endswith('abc') else None
    text = wait_for('Win32 WM_CHAR from Android software keyboard taps', text_received, 15)
    assert text.lower().endswith('abc'), text
    notice(f'Win32 WM_CHAR received {text!r} from actual Android IME key taps')
    key('KEYCODE_BACK')
    exit_guest()


if __name__ == '__main__':
    OUT.mkdir(parents=True, exist_ok=True)
    mode, apk, *args = sys.argv[2:]
    try:
        if mode == 'fresh':
            fresh(apk, *args)
        elif mode == 'upgrade':
            upgrade(*args[:1], apk, *args[1:])
        elif mode == 'drive':
            drive_ops(apk, *args)
        else:
            adb('install', '-g', apk)
            drive = create_container()
            {'pip': pip, 'logs': logs, 'keyboard': keyboard}[mode](drive, *args)
    except Exception as exc:
        screenshot(f'{mode}-failure.png')
        print(f'::error::{mode}: {str(exc).splitlines()[0]}', flush=True)
        raise
