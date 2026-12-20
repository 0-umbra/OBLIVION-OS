#!/usr/bin/env python3
"""Same-host Android controls and signed-APK IME/PiP probes; disposable redroid only."""
import json
import re
import subprocess
import sys
import time
from io import BytesIO

from PIL import Image, ImageChops, ImageStat
from pr9_release_replay import click, coords, key, notice, rid
from review_gamepad_live import launch_probe
from test_arm64_guest_about import (OUT, PKG, adb, create_container, exit_guest,
                                   screenshot, tap, ui_target, ui_tree, wait_for)

CONTROL = 'org.oblivion.testcontrols'
COMP = f'{CONTROL}/.Control'
GUEST = f'{PKG}/.XServerDisplayActivity'
IME = f'{CONTROL}/.ProbeIme'


def shell(*args):
    return adb('shell', *args).decode(errors='replace')


def try_ui(fn):
    try:
        return fn()
    except (AssertionError, RuntimeError, subprocess.SubprocessError) as exc:
        return str(exc)


def image(name):
    return Image.open(BytesIO(screenshot(name))).convert('RGB')


def now(stage):
    for name, command in (
        ('activity', ('dumpsys','activity','activities')),
        ('window', ('dumpsys','window','windows')),
        ('ime', ('dumpsys','input_method')),
        ('systemui', ('dumpsys','activity','service','com.android.systemui/.SystemUIService')),
    ):
        try:
            (OUT/f'{stage}-{name}.txt').write_text(shell(*command))
        except subprocess.SubprocessError as exc:
            (OUT/f'{stage}-{name}.txt').write_text(str(exc))
    screenshot(f'{stage}.png')


def foreground(component):
    return re.search(r'(?im)^.*(?:mResumedActivity|topResumedActivity|ResumedActivity):.*' + re.escape(component),
                     shell('dumpsys','activity','activities'))


def text_target(text):
    return wait_for(text, lambda: ui_target(text=text), 12)


def start_control():
    shell('am','start','-n',COMP)
    wait_for('Android control foreground', lambda: foreground(COMP), 18)
    def oriented():
        frame = image('control-orientation.png')
        return True if frame.width > frame.height else None
    wait_for('control landscape rotation to settle', oriented, 16)


def field(fixture, name='pr9-input-session.txt'):
    return adb('exec-out','run-as',PKG,'cat',f'{fixture}/{name}').decode(errors='replace')


def ticks(fixture):
    hits = re.findall(r'TICK (\d+) PID (\d+)', field(fixture))
    return tuple(map(int,hits[-1])) if hits else None


def increasing(fixture, original):
    old, pid = original
    def check():
        current = ticks(fixture)
        if current:
            assert current[1] == pid, (original, current)
            return current if current[0] > old else None
    return wait_for('same Win32 process advances its timer', check, 10)


def start_guest(apk, exe):
    adb('install','-g',apk)
    drive = create_container()
    fixture = launch_probe(drive,exe)
    wait_for('Win32 edit focus and timer', lambda: ticks(fixture) if 'FOCUS edit' in field(fixture) else None, 75)
    return fixture


def ime_state(stage):
    state = shell('dumpsys','input_method')
    relevant = [s.strip() for s in state.splitlines() if re.search(
        r'mCurAttribute|mCurMethodId|mShowRequested|mInputShown|mIsInputViewShown|mCurFocusedWindow|mServedView|inputType=|packageName=', s)]
    signature = '\n'.join(relevant[:28])
    (OUT/f'{stage}-ime-summary.txt').write_text(signature+'\n')
    for line in relevant[:14]:
        notice(f'{stage}: {line}')
    return signature


def bottom_change(before, after):
    assert before.size == after.size, (before.size, after.size)
    r = (before.width//5, before.height*2//3, before.width*4//5, before.height-15)
    return round(sum(ImageStat.Stat(ImageChops.difference(before.crop(r),after.crop(r))).mean)/3, 2)


def probe_key(label):
    def locate():
        try:
            point = ui_target(text=label)
            if point: return point
        except (subprocess.SubprocessError, RuntimeError, ValueError):
            pass
        # Read the fixture IME's solid outer panel, not the keyboard's visibility bit.
        # The two fixture buttons each span exactly half of this panel.
        frame = image('probe-key-search.png')
        mask = ImageChops.difference(frame, Image.new('RGB',frame.size,(204,215,235)))
        w,h = frame.size
        ys = [y for y in range(h//2,h) if all(max(mask.getpixel((x,y))) <= 3 for x in (w//10,w//2,w*9//10))]
        if len(ys)<4: return None
        anchor = frame.getpixel((w//10,ys[0]))
        for y in range(ys[0]+12,min(ys[0]+90,h-8)):
            x = w*(1 if label=='Probe text' else 3)//4
            if max(abs(a-b) for a,b in zip(anchor,frame.getpixel((x,y)))) > 6:
                return x,y
    return wait_for(f'rendered fixture IME key {label}', locate, 15)


def keyboard(apk, exe):
    # Native stock IME control first, then a visible test IME that sends real InputConnection calls.
    stock = shell('settings','get','secure','default_input_method').strip()
    shell('settings','put','secure','show_ime_with_hard_keyboard','1')
    start_control()
    baseline = image('stock-control-before.png')
    tap(text_target('Android control editor'))
    time.sleep(2.0)
    delta = bottom_change(baseline,image('stock-control-after.png'))
    ime_state('stock-control')
    now('stock-control')
    notice(f'Stock IME {stock}: Android editor lower-screen mean pixel change {delta}')
    key('KEYCODE_BACK')
    shell('ime','enable',IME)
    shell('ime','set',IME)
    tap(text_target('Android control editor'))
    tap(probe_key('Probe text'))
    wait_for('real Android editor received orbit42 via commitText',lambda: ui_target(text='orbit42'),15)
    now('test-ime-control')
    notice('Touchable test IME rendered and committed orbit42 to the real Android control editor')
    key('KEYCODE_BACK')
    if stock and stock != 'null':
        shell('ime','set',stock)
    fixture = start_guest(apk, exe)
    before = image('guest-before-stock-ime.png')
    click('ToggleInputDrawer'); click('menu_item_keyboard')
    time.sleep(2.5)
    delta = bottom_change(before,image('guest-stock-ime.png'))
    ime_state('stock-guest')
    now('stock-guest')
    notice(f'Stock IME on focused Win32 editor: lower-screen mean pixel change {delta}')
    key('KEYCODE_BACK')
    shell('ime','set',IME)
    # Back may dismiss the previous IME or toggle the input drawer. Do not accidentally invert it.
    if ui_target(f'{PKG}:id/menu_item_keyboard') is None:
        click('ToggleInputDrawer')
    click('menu_item_keyboard')
    try:
        touch = probe_key('Probe text')
        now('test-ime-guest')
        ime_state('test-ime-guest')
        tap(touch)
        tap(probe_key('Probe Enter'))
    finally:
        now('test-ime-guest-after')
        trace = shell('logcat','-d','-s','PR9ProbeIme:I','PR9Control:I')
        (OUT/'input-control-logcat.txt').write_text(trace)
        for line in trace.splitlines()[-14:]: notice(line)
    result = wait_for('Win32 EDIT received full committed text and Enter',
        lambda: data if 'TEXT orbit42' in (data := field(fixture)) and 'CHAR 13 ' in data else None, 12)
    (OUT/'win32-ime.txt').write_text(result)
    key('KEYCODE_BACK')
    wait_for('Back hides the touchable IME', lambda: True if ui_target(text='Probe text') is None else None, 12)
    wait_for('guest desktop unobstructed', lambda: ui_target(f'{PKG}:id/ToggleSessionDrawer'), 12)
    screenshot('ime-back-restored.png')
    notice('Win32 EDIT received real test-IME commitText and Enter; Android Back dismissed IME and restored desktop')
    exit_guest()


def activity_state(component):
    task = shell('dumpsys','activity','activities')
    return [line.strip() for line in task.splitlines() if 'mode=pinned' in line or component in line]


def pinned(component):
    return next((s for s in activity_state(component) if 'mode=pinned' in s and component.split('/')[0] in s), None)


def pip_center():
    raw = shell('dumpsys','activity','service','com.android.systemui/.SystemUIService')
    box = re.search(r'PipBoundsState\s+mBounds=Rect\((\d+),\s*(\d+)\s*-\s*(\d+),\s*(\d+)\)',raw)
    if not box: return None
    x,y,r,b = map(int,box.groups())
    return (x+r)//2,(y+b)//2 if b>y else y


def restored(component):
    return foreground(component) and not pinned(component)


def system_restore(component, label):
    point = wait_for('SystemUI PiP bounds',pip_center,10)
    tap(point)
    time.sleep(.65)
    now(f'{label}-systemui-menu')
    # The platform's expand button sits at the center of the PiP menu. Prefer its node;
    # redroid may draw the menu surface without adding it to the accessibility window tree.
    candidates = [n for n in ui_tree().iter('node') if n.get('resource-id','').endswith(':id/expand_button')]
    if candidates:
        l,t,r,b = coords(candidates[0]); point = ((l+r)//2,(t+b)//2)
    else:
        point = pip_center() or point
    tap(point)
    return wait_for('system PiP restore to fullscreen',lambda: True if restored(component) else None,13)


def require_same_desktop(fixture, original, label):
    increasing(fixture,original)
    wait_for('guest drawers visible after return',lambda: ui_target(f'{PKG}:id/ToggleInputDrawer'),12)
    colors = set()
    palette = ((32,145,211),(230,139,35))
    for idx in range(9):
        before = image(f'{label}-desktop-{idx}.png')
        counts = before.crop((0,0,before.width//3,before.height//3)).getcolors(before.width*before.height)
        if counts:
            for target in palette:
                if sum(n for n,rgb in counts if max(abs(a-b) for a,b in zip(rgb,target)) < 15) > 300:
                    colors.add(target)
        if len(colors)==2: break
        time.sleep(.42)
    assert len(colors)==2, f'Win32 timer running but did not see both probe paint colors: {colors}'
    old = field(fixture)
    # EDIT lies within the upper middle of the fullscreen probe. Use touch to focus it, then a
    # separate Android hardware-style key event, not as a substitute for the IME acceptance.
    tap((before.width*(46 if label.endswith("1") else 54)//100,before.height//4))
    shell('input','keyevent','KEYCODE_X')
    wait_for('new Win32 cursor motion, click and x character',lambda: True if
             all(k in field(fixture)[len(old):] for k in ('MOUSE ','CLICK ','CHAR 120 ')) else None,12)
    notice(f'{label}: same Wine PID, live rendered frame changes, Win32 mouse/click/key after fullscreen return')


def pip(apk,exe):
    start_control()
    tap(text_target('Control PiP'))
    wait_for('control pinned',lambda: pinned(COMP),15)
    now('control-pinned')
    control_result = try_ui(lambda: system_restore(COMP,'control'))
    now('control-after-restore')
    notice(f'Native Android control SystemUI expansion: {control_result}')
    fixture = start_guest(apk,exe)
    original = ticks(fixture)
    for cycle in (1,2):
        click('ToggleSessionDrawer');click('menu_item_pip_mode')
        current = wait_for('actual OBLIVION pinned task',lambda: pinned(GUEST),18)
        now(f'guest-pinned-{cycle}')
        progressing = increasing(fixture,original)
        notice(f'cycle {cycle}: pinned task recorded; same Win32 PID {original[1]} tick advanced {original[0]}→{progressing[0]}')
        result = try_ui(lambda: system_restore(GUEST,f'guest-{cycle}'))
        if result is not True:
            now(f'guest-{cycle}-after-systemui')
            # Separate experiment: launcher action, followed (only when still stuck) by explicitly
            # asking Android for fullscreen placement. Never count the latter as normal app restore.
            shell('am','start','-n',f'{PKG}/.MainActivity')
            try_ui(lambda: tap(text_target('Return to session')))
            normal = try_ui(lambda: wait_for('app Return to session',lambda: True if restored(GUEST) else None,12))
            now(f'guest-{cycle}-after-launcher')
            notice(f'cycle {cycle}: SystemUI={result}; app Return to session={normal}')
            if normal is not True:
                explicit = shell('am','start','--windowingMode','1','-n',GUEST)
                (OUT/f'guest-{cycle}-explicit-start.txt').write_text(explicit)
                diagnostic = try_ui(lambda: wait_for('explicit-fullscreen framework control',lambda: True if restored(GUEST) else None,12))
                now(f'guest-{cycle}-after-explicit')
                notice(f'cycle {cycle}: explicit fullscreen diagnostic={diagnostic}')
                if diagnostic is True:
                    require_same_desktop(fixture,original,'diagnostic-only')
                raise AssertionError(f'Normal PiP return not confirmed (Android control={control_result}, explicit={diagnostic})')
        notice(f'cycle {cycle}: Android SystemUI restored the guest fullscreen')
        require_same_desktop(fixture,original,f'cycle-{cycle}')
        activities = '\n'.join(activity_state(GUEST))
        history = re.findall(r'(?m)^.*Hist #\d+.*'+re.escape(GUEST)+r'.*$',activities)
        assert len(history) == 1, history
    (OUT/'win32-pip.txt').write_text(field(fixture))
    exit_guest()
    notice('Two normal PiP round trips preserved the same existing, interactive Wine desktop')


if __name__ == '__main__':
    OUT.mkdir(parents=True,exist_ok=True)
    mode,apk,exe = sys.argv[2:5]
    try:
        {'keyboard':keyboard,'pip':pip}[mode](apk,exe)
    except Exception as exc:
        now(f'{mode}-failure')
        print(f'::error::{mode}: {str(exc).splitlines()[0]}',flush=True)
        raise
