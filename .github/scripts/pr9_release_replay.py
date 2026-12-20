#!/usr/bin/env python3
"""Focused UI checks only on fresh hosted devices; never clears an installation."""
import re
import sys
import time
from io import BytesIO

from PIL import Image
from test_arm64_guest_about import OUT, PKG, adb, create_container, foreground_guest, screenshot, tap, ui_target, ui_tree, wait_for
from test_arm64_wfm_touch import drawer_geometry


def click(name):
    tap(wait_for(name, lambda: ui_target(f"{PKG}:id/{name}")))


def key(name):
    adb("shell", "input", "keyevent", name)


def notice(message):
    print(f"::notice::{message}", flush=True)


def rid(tree, name):
    return next((n for n in tree.iter('node') if n.get('resource-id') == f'{PKG}:id/{name}'), None)


def coords(node):
    return tuple(map(int, re.findall(r'\d+', node.get('bounds'))))


def seed_android13(apk):
    assert adb('shell', 'getprop', 'ro.build.version.sdk').strip() == b'33'
    adb('install', '-g', apk)
    adb('shell', 'settings', 'put', 'secure', 'immersive_mode_confirmations', 'confirmed')
    adb('shell', 'wm', 'size', '1600x720')
    adb('shell', 'wm', 'density', '320')
    adb('shell', 'am', 'start', '-n', f'{PKG}/.MainActivity')
    wait_for('system installation on disposable Android 13 (420s)',
             lambda: ui_target(f'{PKG}:id/BTEmptyCreate'), 420)
    click('BTEmptyCreate')
    click('BTConfirm')
    wait_for('new disposable container', lambda: ui_target(f'{PKG}:id/BTSelectedLaunch'), 120)


def storage_menu(theme):
    if ui_target(f'{PKG}:id/BTMenu') is None:
        click('BTWorkspacePicker')
    click('BTMenu')
    item = ui_target(text='Storage Info')
    if item is None:
        # Platform popup may clip its last row. Scroll entirely within its
        # ListView, never from a system gesture edge; then address the real row.
        tree = ui_tree()
        (OUT / f'storage-{theme}-popup.xml').write_text(__import__('xml.etree.ElementTree', fromlist=['tostring']).tostring(tree, encoding='unicode'))
        listing = next((n for n in tree.iter('node') if n.get('class') == 'android.widget.ListView'), None)
        if listing is not None:
            x1, y1, x2, y2 = coords(listing)
            middle = (x1+x2)//2
            height = y2-y1
            adb('shell', 'input', 'swipe', str(middle), str(y1+height*3//4), str(middle), str(y1+height//4), '440')
        item = ui_target(text='Storage Info')
    if item is None:
        for _ in range(6):
            key('KEYCODE_DPAD_DOWN')
        item = wait_for('Storage Info reachable in the real container row menu', lambda: ui_target(text='Storage Info'), 12)
    tap(item)


def luminance(color):
    rgb = [v/255 for v in color]
    return sum(w*(v/12.92 if v <= .04045 else ((v+.055)/1.055)**2.4)
               for w,v in zip((.2126, .7152, .0722), rgb))


def inspect_storage(theme, ink, viewport=None, carbon=False):
    label = f"{theme}-{viewport}" if viewport else theme
    storage_menu(label)
    wait_for('Storage Info Drive C value', lambda: ui_target(f'{PKG}:id/TVDriveCSize'))
    tree = ui_tree()
    ids = ('TVDriveCSize', 'TVCacheSize', 'TVTotalSize', 'TVUsedSpace')
    fields = {name: rid(tree, name) for name in ids}
    assert all(n is not None and re.search(r'\d', n.get('text', '')) for n in fields.values()), fields
    assert re.fullmatch(r'\d+%', fields['TVUsedSpace'].get('text', '')), fields['TVUsedSpace'].attrib
    image = Image.open(BytesIO(screenshot(f'storage-{label}.png'))).convert('RGB')
    if viewport:
        from pr9_storage_ring import assert_ring
        x1, y1, x2, y2 = coords(fields['TVUsedSpace'])
        assert image.size == ((960, 720) if viewport == 'narrow' else (1600, 720)), image.size
        width, height = assert_ring(image, ((x1+x2)//2, (y1+y2)//2), 124, theme, carbon=carbon)
        notice(f'Storage {label}: complete rendered circular ring {width}x{height}px')
    ratios = []
    reference = coords(fields[ids[0]])
    reference_height = reference[3] - reference[1]
    for name in ids[:3]:
        box = coords(fields[name])
        if box[3] - box[1] < reference_height:
            # The dialog body scrolls independently of its header and footer.
            scroll = next(n for n in tree.iter('node') if n.get('class') == 'android.widget.ScrollView'
                          and rid(n, name) is not None)
            x1, y1, x2, y2 = coords(scroll)
            x = (x1 + x2) // 2
            adb('shell', 'input', 'swipe', str(x), str(y1 + (y2-y1)*4//5), str(x), str(y1 + (y2-y1)//5), '450')
            box = coords(rid(ui_tree(), name))
            image = Image.open(BytesIO(screenshot(f'storage-{label}-scrolled.png'))).convert('RGB')
        assert box[3] - box[1] >= reference_height, (name, box, reference_height)
        assert 0 <= box[0] < box[2] <= image.width and 0 <= box[1] < box[3] <= image.height, box
        crop = image.crop(box)
        colors = crop.getcolors(crop.width*crop.height)
        # Bold text can be the most common color in the tight text bounds.
        # Match its expected theme ink, then use the dominant non-ink pixels
        # as the surface instead of accidentally comparing ink to itself.
        def near_ink(color):
            return max(abs(a-b) for a,b in zip(color,ink)) < 5
        assert sum(n for n,c in colors if near_ink(c)) >= 4, (name, box)
        bg_count, background = max((n,c) for n,c in colors if not near_ink(c))
        assert bg_count >= 8, (name, box, bg_count)
        low, high = sorted((luminance(background), luminance(ink)))
        ratios.append((high+.05)/(low+.05))
    assert min(ratios) >= 4.5, ratios
    key('KEYCODE_BACK')
    wait_for('Storage Info dismissed', lambda: True if ui_target(f'{PKG}:id/TVDriveCSize') is None else None)
    wait_for('return to Containers from Storage Info via Android Back', lambda: ui_target(f'{PKG}:id/BTWorkspacePicker'))
    notice(f'Storage {label}: values {[n.get("text") for n in fields.values()]}, contrast {[round(r,2) for r in ratios]}, Android Back passed')


def storage(apk):
    seed_android13(apk)
    inspect_storage('light', bytes.fromhex('17171f'))
    click('LauncherSettings'); click('RailSettings'); click('RailSystem'); click('RBDark'); click('BTConfirm')
    wait_for('return to Containers after saving dark theme', lambda: ui_target(f'{PKG}:id/BTWorkspacePicker'))
    inspect_storage('dark', bytes.fromhex('e4e1ec'))


def storage_ring(apk, arm=False, carbon=False):
    if arm:
        adb('install', '-g', apk)
        create_container()
        adb('shell', 'wm', 'density', '320')
    else:
        seed_android13(apk)
    palettes = (('light','242628'),('dark','f4f1ea')) if carbon else (('light','17171f'),('dark','e4e1ec'))
    for theme, ink in palettes:
        for viewport, size in (('normal', '720x1600' if arm else '1600x720'), ('narrow', '720x960' if arm else '960x720')):
            adb('shell', 'wm', 'size', size)
            wait_for(f'launcher after resize to {size}', lambda: ui_target(f'{PKG}:id/BTSelectedLaunch'))
            inspect_storage(theme, bytes.fromhex(ink), viewport, carbon=carbon)
        if theme == 'light':
            click('LauncherSettings'); click('RailSettings'); click('RailSystem'); click('RBDark'); click('BTConfirm')
            if carbon:
                click('WorkspaceHome')
            wait_for('return to Containers after saving dark theme', lambda: ui_target(f'{PKG}:id/BTWorkspacePicker'))


def ui():
    create_container()
    click('BTSelectedLaunch')
    wait_for('guest foreground', foreground_guest, 90)
    wait_for('session edge controls', lambda: ui_target(f'{PKG}:id/ToggleSessionDrawer'), 70)
    original_size = adb('shell', 'wm', 'size').decode()
    override = re.search(r'Override size: (\d+x\d+)', original_size)
    try:
        adb('shell', 'wm', 'size', '480x960')
        time.sleep(2)
        click('ToggleInputDrawer'); click('ToggleSessionDrawer')
        drawer_geometry(True, True)
        image = Image.open(BytesIO(screenshot('narrow-drawers-both.png')))
        assert 0 < image.height <= 500 and image.width > image.height, image.size
        click('ToggleInputDrawer'); click('ToggleSessionDrawer')
        drawer_geometry(False, False)
        notice('Narrow landscape: independent drawers kept center clear')
    finally:
        adb('shell', 'wm', 'size', override[1] if override else 'reset')
    click('ToggleSessionDrawer')
    assert ui_target(f'{PKG}:id/menu_item_logs') is None
    notice('Conditional Logs is hidden when debug logging is disabled')
    click('ToggleSessionDrawer')
    click('ToggleInputDrawer'); click('menu_item_keyboard')
    time.sleep(2)
    ime = adb('shell', 'dumpsys', 'input_method').decode()
    (OUT / 'soft-keyboard.txt').write_text(ime)
    keyboard_shown = bool(re.search(r'mInputShown=true|mIsInputViewShown=true', ime))
    screenshot('soft-keyboard.png')
    if keyboard_shown:
        notice('Keyboard action opened the Android IME (Win32 text entry not asserted)')
        key('KEYCODE_BACK')
    click('ToggleSessionDrawer'); click('menu_item_pip_mode')
    wait_for('guest task in pinned window mode', lambda: 'mode=pinned' in adb('shell', 'dumpsys', 'activity', 'activities').decode() or None, 20)
    screenshot('guest-pip.png')
    notice('Session PiP action entered the Android pinned window mode')
    assert keyboard_shown, 'Keyboard action did not show an Android IME on this redroid host'


if __name__ == '__main__':
    OUT.mkdir(parents=True, exist_ok=True)
    try:
        if sys.argv[2] == 'storage':
            storage(sys.argv[3])
        elif sys.argv[2] in ('ring', 'ring-arm', 'ring-carbon'):
            storage_ring(sys.argv[3], arm=sys.argv[2] != 'ring', carbon=sys.argv[2] == 'ring-carbon')
        else:
            ui()
    except Exception as error:
        screenshot('replay-failure.png')
        print(f'::error::{str(error).splitlines()[0]}', flush=True)
        raise
