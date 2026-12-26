#!/usr/bin/env python3
"""Exercise the tabbed menu against a genuine Wine session on landscape Android."""
from io import BytesIO
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

from PIL import Image
from pr9_release_input import field, guest_handle, require_same_desktop, start_guest, ticks
from pr9_release_workstation import click, rect, shown
from test_arm64_guest_about import OUT, PKG, adb, screenshot, tap, ui_target, wait_for


def prefs():
    xml = ET.fromstring(adb('exec-out','run-as',PKG,'cat',f'shared_prefs/{PKG}_preferences.xml'))
    return {node.get('name'): node.get('value') for node in xml}


def opened():
    return shown('menu_item_pip_mode')


def closed():
    return True if guest_handle() and not opened() and not shown('SessionCentreDismiss') else None


def scroll_to(target, toward_top=False, minimum_height=0):
    for _ in range(22):
        point = shown(target)
        if point:
            l,t,r,b = rect(target)
            if b-t >= minimum_height:
                return point
        l,t,r,b = rect('DeckSessionScroll')
        x=(l+r)//2
        hi, lo = t + (b-t)*4//5, t + (b-t)//3
        if toward_top: hi, lo = lo, hi
        adb('shell','input','swipe',str(x),str(hi),str(x),str(lo),'460')
    raise AssertionError(f'{target} not reachable in session scroll')


def demo():
    remote='/sdcard/pr9-session-deck.mp4'
    recording = subprocess.Popen(['adb','shell','screenrecord','--time-limit','15','--size','960x540',remote],
                                 stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    try:
        time.sleep(1)
        tap(guest_handle()); time.sleep(1)
        click('DeckTabMouse'); time.sleep(.5)
        click('DeckTabGestures'); time.sleep(.5)
        click('DeckTabInput'); time.sleep(.5)
        tap(shown('SessionCentreDismiss'))
        wait_for('closed deck after demonstration',closed)
        if recording.wait(timeout=25) == 0:
            path=OUT/'session-deck-android13.mp4'
            adb('pull',remote,str(path))
            if path.stat().st_size < 3000: path.unlink()
            else: print(f'::notice::Captured live Android 13 menu recording: {path.name} ({path.stat().st_size} bytes)',flush=True)
    except (subprocess.SubprocessError, OSError):
        print('::warning::Android screen recording was unavailable; real PNG evidence still captured',flush=True)
    finally:
        if recording.poll() is None: recording.terminate()
        try: adb('shell','rm','-f',remote)
        except subprocess.SubprocessError: pass


def test():
    apk, exe = sys.argv[2:4]
    release = adb('shell','getprop','ro.build.version.release').decode().strip()
    assert adb('shell','getprop','ro.build.version.sdk').strip() == b'33', release
    fixture=start_guest(apk,exe)
    original=ticks(fixture)
    click('ToggleSessionMenu')
    wait_for('both native decks open',lambda: shown('menu_item_keyboard') and opened())
    shot=Image.open(BytesIO(screenshot('deck-open.png')))
    assert shot.width > shot.height
    left,right=rect('NavigationView'),rect('SessionActions')
    assert 0 <= left[0] < left[2] < right[0] < right[2] <= shot.width, (left,right,shot.size)
    assert all(0 < r[1] < r[3] <= shot.height for r in (left,right)), (left,right,shot.size)
    click('DeckTabMouse')
    wait_for('mouse slider visible and session unchanged',lambda: shown('DeckCursorSpeed') and opened())
    screenshot('deck-mouse.png')
    click('DeckTabGestures'); click('DeckFourFingerMenu')
    wait_for('gesture toggle saved while both decks stay open',lambda: opened() and prefs().get('guest_four_finger_menu')=='false')
    screenshot('deck-gestures.png')
    click('DeckFourFingerMenu'); click('DeckTabInput')
    click('menu_item_input_controls')
    wait_for('real guest profile selector',lambda: shown('SProfile'))
    screenshot('deck-profile-chooser.png')
    click('SProfile')
    tap(wait_for('installed RTS layout', lambda: ui_target(text='RTS')))
    click('BTConfirm'); wait_for('returned to guest with real profile',closed)
    click('ToggleSessionMenu')
    wait_for('active profile status', lambda: ui_target(text='Active layout: RTS'))
    click('DeckStudio')
    wait_for('existing transactional Control Studio', lambda: shown('BTStudioPreview'))
    screenshot('deck-open-studio.png')
    click('BTStudioCancel'); wait_for('return from unchanged Studio',closed)
    click('ToggleSessionMenu'); click('menu_item_input_controls'); click('SProfile')
    tap(wait_for('disabled option', lambda: ui_target(text='-- Disabled --')))
    click('BTConfirm'); wait_for('returned to normal input',closed)
    demo()
    click('ToggleSessionMenu')
    wait_for('session open',opened)
    before=[line for line in field(fixture).splitlines() if line.startswith(('MOUSE','CLICK','BUTTON'))]
    click('SessionCentreDismiss')
    wait_for('centre closes both native decks',closed)
    after=[line for line in field(fixture).splitlines() if line.startswith(('MOUSE','CLICK','BUTTON'))]
    assert before==after,'centre guest input leaked'
    require_same_desktop(fixture,original,'deck-closed-android13')
    click('ToggleSessionMenu'); wait_for('session reopened',opened)
    tap(scroll_to('menu_item_handle_settings'))
    density = int(adb('shell','wm','density').decode().split()[-1])
    for name, pref, default in (('DeckHandleSize','session_handle_size_dp',48),
                                ('DeckHandleOpacity','session_handle_opacity_percent',78)):
        scroll_to(name, minimum_height=round(47*density/160))
        l,t,r,b=rect(name)
        tap((r-(r-l)//6,(t+b)//2))
        wait_for(f'{name} saved after a visible slider tap', lambda: int(prefs().get(pref,default)) != default or None)

    values=prefs()
    assert int(values['session_handle_size_dp'])>48 and int(values['session_handle_opacity_percent'])!=78, values
    screenshot('deck-handle-settings.png')
    # Returning to the same session after Back preserves the enlarged drag target.
    adb('shell','input','keyevent','KEYCODE_BACK')
    wait_for('Back closes both decks',closed)
    l,t,r,b=rect('ToggleSessionMenu'); x,y=(l+r)//2,(t+b)//2
    adb('shell','input','swipe',str(x),str(y),str(x+110),str(y+105 if y<shot.height//2 else y-105),'650')
    wait_for('handle drag settles without opening the deck',lambda: closed() and abs(guest_handle()[0]-x)>65)
    stored=prefs()
    assert all(0 < float(stored['session_handle_fraction_'+axis]) < 1 for axis in ('x','y')), stored
    before_relaunch=guest_handle()
    click('ToggleSessionMenu'); tap(scroll_to('menu_item_exit', toward_top=True)); click('BTConfirm')
    wait_for('launcher restored after exiting Wine',lambda: shown('BTSelectedLaunch'),55)
    adb('shell','settings','put','system','user_rotation','0')
    time.sleep(1)
    home=Image.open(BytesIO(screenshot('deck-return-landscape.png')))
    assert home.width > home.height, home.size
    click('BTSelectedLaunch')
    def same_handle():
        p=guest_handle()
        return p if p and max(abs(a-b) for a,b in zip(p,before_relaunch))<=7 else None
    wait_for('saved handle position after launching a new guest',same_handle,95)
    assert rect('ToggleSessionMenu')[2]-rect('ToggleSessionMenu')[0] == r-l
    print('::notice::Native Android 13 landscape: tabs, simultaneous decks, active controls, gesture prefs, handle sizing/opacity, saved drag position, centre without Wine input, Back, guest input, exit and landscape relaunch passed',flush=True)


if __name__ == '__main__':
    OUT.mkdir(parents=True,exist_ok=True)
    try: test()
    except Exception as exc:
        screenshot('deck-failure.png')
        print(f'::error::{exc}',flush=True)
        raise
