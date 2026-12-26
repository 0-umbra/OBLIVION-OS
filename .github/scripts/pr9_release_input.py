#!/usr/bin/env python3
"""Same-host Android controls and signed-APK IME/PiP probes; disposable redroid only."""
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


def guest_handle(legacy='ToggleSessionDrawer'):
    return ui_target(f'{PKG}:id/ToggleSessionMenu') or ui_target(f'{PKG}:id/{legacy}')


def open_guest_panels(legacy='ToggleSessionDrawer'):
    tap(wait_for('accessible guest session control', lambda: guest_handle(legacy), 15))
    time.sleep(.35)  # Wait for both panel translations before reading tap bounds.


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
        ('displays', ('dumpsys','window','displays')),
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
    print(f'{stage}: {signature}', flush=True)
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
    open_guest_panels('ToggleInputDrawer'); click('menu_item_keyboard')
    time.sleep(2.5)
    delta = bottom_change(before,image('guest-stock-ime.png'))
    ime_state('stock-guest')
    now('stock-guest')
    notice(f'Stock IME on focused Win32 editor: lower-screen mean pixel change {delta}')
    key('KEYCODE_BACK')
    shell('ime','set',IME)
    # Back may dismiss the previous IME or toggle the input drawer. Do not accidentally invert it.
    if ui_target(f'{PKG}:id/menu_item_keyboard') is None:
        open_guest_panels('ToggleInputDrawer')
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
    (OUT/'win32-before-ime-assertion.txt').write_text(field(fixture))
    notice('Win32 characters after test IME: ' + repr([l for l in field(fixture).splitlines() if l.startswith('CHAR ')]))
    result = wait_for('Win32 EDIT received full committed text and Enter',
        lambda: data if 'TEXT orbit42' in (data := field(fixture)) and 'CHAR 13 ' in data else None, 12)
    (OUT/'win32-ime.txt').write_text(result)
    key('KEYCODE_BACK')
    wait_for('Back hides the touchable IME', lambda: True if 'mInputShown=false' in shell('dumpsys','input_method') and ui_target(text='Probe text') is None else None, 12)
    wait_for('guest desktop unobstructed', guest_handle, 12)
    after_back = image('ime-back-restored.png')
    assert bottom_change(before, after_back) < 16, 'desktop lower region did not recover after IME Back'
    notice('Win32 EDIT received real test-IME commitText and Enter; Android Back dismissed IME and restored desktop')
    exit_guest()


def activity_state(component):
    task = shell('dumpsys','activity','activities')
    return [line.strip() for line in task.splitlines() if 'mode=pinned' in line or component in line]


def pinned(component):
    return next((s for s in activity_state(component) if 'mode=pinned' in s and component.split('/')[0] in s), None)


def pip_bounds():
    raw = shell('dumpsys','activity','service','com.android.systemui/.SystemUIService')
    box = re.search(r'PipBoundsState\s+mBounds=Rect\((\d+),\s*(\d+)\s*-\s*(\d+),\s*(\d+)\)',raw)
    if not box: return None
    x,y,r,b = map(int,box.groups())
    return (x,y,r,b) if r>x and b>y else None


def center(bounds):
    l,t,r,b = bounds
    return ((l+r)//2,(t+b)//2)


def pip_center():
    bounds = pip_bounds()
    return center(bounds) if bounds else None


def outside(bounds, point):
    x,y = point
    l,t,r,b = bounds
    return not (l <= x < r and t <= y < b)


def launcher_bounds():
    node = rid(ui_tree(),'BTSelectedLaunch')
    return coords(node) if node is not None and node.get('text') == 'Return to session' else None


def open_unobstructed_part(button, pip):
    l,t,r,b = button
    y = (t+b)//2
    x = (l+r)//2
    for point in ((l+12,y),(r-12,y),(x,t+12),(x,b-12)):
        if l < point[0] < r and t < point[1] < b and outside(pip, point):
            return point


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
    wait_for('guest drawers visible after return',lambda: guest_handle('ToggleInputDrawer'),12)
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
    w,h = before.size
    # The exec-path guest uses relative touchpad mode by default. Drive from the
    # left edge into the edit control instead of assuming physical tap == guest cursor.
    shell('input','swipe',str(w//2),str(h//2),'20',str(h//2),'240')
    shell('input','swipe',str(w//2),str(h//2),str(w//2),'20','240')
    shell('input','swipe','100','100',str(100+w//3),str(100+h//5),'400')
    tap((w//2,h//4))
    shell('input','keyevent','KEYCODE_X')
    wait_for('new Win32 cursor motion, click and x character',lambda: True if
             all(k in field(fixture)[len(old):] for k in ('MOUSE ','CLICK ','CHAR 120 ')) else None,12)
    notice(f'{label}: same Wine PID, live rendered frame changes, Win32 mouse/click/key after fullscreen return')



def pip_audit(apk, exe, fixed=False):
    home = f'{CONTROL}/.ControlHome'
    shell('am','start','-n',home)
    wait_for('native control launcher',lambda: foreground(home),18)
    tap(text_target('Control return to session'))
    wait_for('native singleTask activity fullscreen',lambda: foreground(COMP),18)
    tap(text_target('Control PiP'))
    wait_for('native control pinned',lambda: pinned(COMP),18)
    now('audit-control-pinned')
    wait_for('native launcher foreground beneath PiP',lambda: foreground(home),18)
    tap(text_target('Control return to session'))
    control_result = try_ui(lambda: wait_for('native launch restores fullscreen',lambda: True if restored(COMP) else None,12))
    now('audit-control-after-launch')
    notice(f'Native singleTask ordinary relaunch restored fullscreen: {control_result}')
    if control_result is not True:
        control_expand = try_ui(lambda: system_restore(COMP,'audit-control'))
        now('audit-control-after-systemui')
        notice(f'Native control SystemUI expansion: {control_expand}')
    # Move the disposable control to the background; never touch the guest task to do this.
    shell('am','force-stop',CONTROL)
    fixture = start_guest(apk,exe)
    unified = ui_target(f'{PKG}:id/ToggleSessionMenu')
    moved = None
    if unified:
        x,y = unified
        h = image('handle-before-drag.png').height
        shell('input','swipe',str(x),str(y),str(x+115),str(y + (100 if y < h//2 else -100)),'650')
        moved = wait_for('dragged handle moved without opening either drawer', lambda: (
            p if (p := ui_target(f'{PKG}:id/ToggleSessionMenu')) is not None
                 and abs(p[0]-x) >= 65 and abs(p[1]-y) >= 65 else None))
        assert ui_target(f'{PKG}:id/menu_item_keyboard') is None
        import xml.etree.ElementTree as ET
        prefs = ET.fromstring(adb('exec-out','run-as',PKG,'cat',f'shared_prefs/{PKG}_preferences.xml'))
        positions = {p.get('name'):float(p.get('value')) for p in prefs if p.get('name','').startswith('session_handle_fraction_')}
        assert positions.keys() == {'session_handle_fraction_x','session_handle_fraction_y'}, positions
        assert all(0 < value < 1 for value in positions.values()), positions
        open_guest_panels()
        assert wait_for('Input controls and Session are both open',lambda: (
            ui_target(f'{PKG}:id/menu_item_keyboard') and ui_target(f'{PKG}:id/menu_item_pip_mode')))
        screenshot('unified-handle-two-panels.png')
        def panels_closed():
            return True if (ui_target(f'{PKG}:id/menu_item_keyboard') is None
                    and ui_target(f'{PKG}:id/menu_item_pip_mode') is None and guest_handle()) else None
        def centre_dismiss(label):
            target = f'{PKG}:id/SessionCentreDismiss'
            centre = wait_for('centre dismissal touch target', lambda: ui_target(target))
            def guest_events():
                return [line for line in field(fixture).splitlines() if line.startswith(('MOUSE','CLICK','BUTTON'))]
            before_input = guest_events()
            tap(centre)
            wait_for('centre tap dismisses both panels', panels_closed)
            assert not ui_target(target), 'dismissal view leaked into closed guest'
            assert guest_events() == before_input, 'dismissal gesture reached the guest'
            screenshot(label+'.png')
            require_same_desktop(fixture, ticks(fixture), label+'-guest-input')
            open_guest_panels()
        if fixed:
            centre_dismiss('unified-handle-centre-dismissed')
            old_scale = shell('settings','get','global','animator_duration_scale').strip()
            shell('settings','put','global','animator_duration_scale','0')
            try:
                centre_dismiss('unified-handle-centre-dismissed-no-system-motion')
            finally:
                if old_scale == 'null': shell('settings','delete','global','animator_duration_scale')
                else: shell('settings','put','global','animator_duration_scale',old_scale)
            notice('Centre tap closed both drawers without guest events, and normal guest input worked again, including with animations disabled')
        key('KEYCODE_BACK')
        wait_for('Back dismisses both panels', panels_closed)
        # The final ACTION_UP and the next layout may settle by a pixel after the captured MOVE.
        settled = guest_handle()
        assert settled and max(abs(a-b) for a,b in zip(moved, settled)) <= 6, (moved, settled)
        moved = settled
        notice(f'Unified handle drag moved from {unified} to {moved}; both real panels open and dismiss together')
    original = ticks(fixture)
    original_pid = shell('pidof',PKG).strip()
    failures = []

    def capture(stage):
        now(stage)
        result = shell('pidof',PKG).strip()
        data = field(fixture)
        (OUT/f'{stage}-win32.txt').write_text(data)
        (OUT/f'{stage}-android-pid.txt').write_text(result+'\n')
        assert result == original_pid, (original_pid,result)
        summary = [l.strip() for l in (OUT/f'{stage}-activity.txt').read_text().splitlines()
                   if 'topResumedActivity=' in l or re.search(r'Hist\s+#', l) and GUEST in l]
        print(f'{stage}: {summary}; Android PID {result}; Win32 {ticks(fixture)}',flush=True)
        return summary

    for cycle in (1,2):
        capture(f'audit-before-{cycle}')
        if moved:
            def settled_handle():
                p = guest_handle()
                return p if p and max(abs(a-b) for a,b in zip(p,moved)) <= 6 else None
            actual = wait_for(f'handle settling to its saved fullscreen position {moved}',settled_handle,12)
            notice(f'Cycle {cycle}: persisted handle settled at {actual} (expected {moved})')
        open_guest_panels(); click('menu_item_pip_mode')
        wait_for('actual guest pinned',lambda: pinned(GUEST),18)
        capture(f'audit-pinned-{cycle}')
        progress = increasing(fixture,original)
        notice(f'Cycle {cycle}: Win32 PID {progress[1]} still running while pinned')
        wait_for('launcher foreground beneath PiP',lambda: foreground(f'{PKG}/.MainActivity'),15)
        button = wait_for('Return to session actual view bounds',launcher_bounds)
        pip_before_tap = pip_bounds()
        point = center(button)
        print(f'audit cycle {cycle}: button={button}; PiP={pip_before_tap}; center tap={point}',flush=True)
        if fixed:
            assert pip_before_tap and outside(pip_before_tap,point), (button,pip_before_tap,point)
        capture(f'audit-launcher-before-tap-{cycle}')
        tap(point)
        result = try_ui(lambda: wait_for('launcher to restore guest fullscreen',lambda: True if restored(GUEST) else None,12))
        capture(f'audit-after-launcher-{cycle}')
        notice(f'Cycle {cycle}: actual Return to session restored fullscreen: {result}')
        if not fixed and result is not True and pip_before_tap and not outside(pip_before_tap,point):
            # Distinguish app intent behavior from a tap intercepted by the floating window.
            # Keep the PiP task alive and use a definitely exposed part of the same button.
            fresh_button = launcher_bounds() or button
            fresh_pip = pip_bounds() or pip_before_tap
            exposed = open_unobstructed_part(fresh_button,fresh_pip)
            if exposed:
                tap(exposed)
                result = try_ui(lambda: wait_for('exposed launcher button restores guest',lambda: True if restored(GUEST) else None,12))
                capture(f'audit-after-exposed-launcher-{cycle}')
            notice(f'Cycle {cycle}: center {point} in PiP {pip_before_tap}; exposed area tap {exposed} restored: {result}')
        if result is not True:
            failures.append(f'launcher cycle {cycle}')
            if fixed: break
            if not pinned(GUEST): break
            result = try_ui(lambda: system_restore(GUEST,f'audit-guest-{cycle}'))
            capture(f'audit-after-systemui-{cycle}')
            notice(f'Cycle {cycle}: SystemUI restored fullscreen: {result}')
            if result is not True:
                failures.append(f'SystemUI cycle {cycle}')
                break
        desktop = try_ui(lambda: require_same_desktop(fixture,original,f'audit-cycle-{cycle}'))
        if desktop is not None:
            notice(f'Cycle {cycle} guest interaction check: {desktop}')
            failures.append(f'interaction cycle {cycle}')
        history = capture(f'audit-after-interaction-{cycle}')
        assert sum(bool(re.search(r'Hist\s+#', line)) for line in history)==1, history
    assert not failures, failures
    notice('Two launcher returns restored the same interactive Win32 desktop without duplicate guest Activities')


if __name__ == '__main__':
    OUT.mkdir(parents=True,exist_ok=True)
    mode,apk,exe = sys.argv[2:5]
    try:
        {'keyboard':keyboard,'pip-audit':pip_audit,'pip-fixed':lambda apk,exe: pip_audit(apk,exe,True)}[mode](apk,exe)
    except Exception as exc:
        now(f'{mode}-failure')
        print(f'::error::{mode}: {str(exc).splitlines()[0]}',flush=True)
        raise
