#!/usr/bin/env python3
"""Workstation paths on native disposable Android; real activity/views only."""
import re
import time
from test_arm64_guest_about import OUT, PKG, adb, create_container, screenshot, tap, ui_target, ui_tree, wait_for


def click(name):
    tap(wait_for(name, lambda: ui_target(f'{PKG}:id/{name}'), 35))


def shown(name):
    return ui_target(f'{PKG}:id/{name}')


def node(name):
    return next((n for n in ui_tree().iter('node') if n.get('resource-id') == f'{PKG}:id/{name}'), None)


def sidebar():
    click('LauncherSettings')
    wait_for('persistent sidebar visible', lambda: shown('WorkspaceHome'))


def rect(name):
    return tuple(map(int, re.findall(r'\d+', node(name).get('bounds'))))


def swipe(x, y, end_y):
    adb('shell','input','swipe',str(x),str(y),str(x),str(end_y),'500')


def open_home():
    click('WorkspaceHome')
    wait_for('desktop launch button',lambda: shown('BTSelectedLaunch'))
    assert not shown('WorkspaceHome')


def premium_appearance():
    from collections import Counter
    from io import BytesIO
    from PIL import Image

    def scroll_to(name):
        for _ in range(6):
            if shown(name):
                return
            l,t,r,b = rect('SettingsScroll')
            swipe((l+r)//2, b-18, t+18)
        raise AssertionError(f'{name} is not reachable in the real Settings scroll')

    def pick(description):
        def locate():
            for n in ui_tree().iter('node'):
                if n.get('content-desc') == description:
                    x1,y1,x2,y2 = map(int,re.findall(r'\d+',n.get('bounds')))
                    if x2>x1 and y2>y1:
                        return ((x1+x2)//2,(y1+y2)//2)
        tap(wait_for(description,locate))

    if shown('WorkspaceHome'):
        open_home()
    sidebar(); click('RailSystem')
    scroll_to('BTPremiumTheme'); click('BTPremiumTheme')
    screenshot('premium-theme-gallery.png')
    pick('Forest Graphite')
    scroll_to('BTPremiumLogo'); click('BTPremiumLogo')
    screenshot('premium-logo-gallery.png')
    pick('Aperture')
    click('BTConfirm')
    wait_for('workspace restored after saving theme and mark',lambda: shown('WorkspaceHome'))
    click('RailAbout')
    capture = screenshot('premium-forest-aperture-about.png')
    pixels = Counter(Image.open(BytesIO(capture)).convert('RGB').getdata())
    assert pixels[(32,45,40)] > 3000, 'Forest Graphite surface was not rendered'
    adb('shell','am','force-stop',PKG)
    adb('shell','am','start','-a','android.intent.action.MAIN','-c','android.intent.category.LAUNCHER','-n',f'{PKG}/.MainActivity')
    wait_for('launcher reopened from cold after premium selection',lambda: shown('BTSelectedLaunch'))
    sidebar(); click('RailSystem')
    scroll_to('BTPremiumTheme')
    assert node('BTPremiumTheme').get('text') == 'Theme palette: Forest Graphite'
    scroll_to('BTPremiumLogo')
    assert node('BTPremiumLogo').get('text') == 'OBLIVION OS mark: Aperture'
    print('::notice::Theme and logo galleries applied real selections; Forest Graphite rendered and both selections survived cold restart',flush=True)


def check():
    create_container()  # Fresh app, real RootFS and workspace creator; not a seeded mock.
    wait_for('normal desktop first launch',lambda: shown('BTSelectedLaunch'))
    screenshot('carbon-light-home.png')
    sidebar()
    click('RailShortcuts')
    wait_for('Shortcuts heading',lambda: ui_target(text='Shortcuts'))
    assert shown('WorkspaceHome')
    click('RailInputControls')
    assert shown('WorkspaceHome')
    click('WorkspaceBack')
    wait_for('back restores Shortcuts',lambda: node('RailShortcuts').get('selected')=='true')
    click('RailContainers')
    wait_for('Containers inside workspace',lambda: shown('BTSelectedLaunch'))
    assert shown('WorkspaceHome')
    click('RailDiagnostics')
    click('BTDiagnosticsExport')
    # Verify the real share route, then cancel without sending data anywhere.
    wait_for('Android share chooser', lambda: re.search(r'(?:topResumedActivity|mResumedActivity).*?(?:ChooserActivity|ResolverActivity)',
             adb('shell','dumpsys','activity','activities').decode(errors='replace')),18)
    adb('shell','input','keyevent','KEYCODE_BACK')
    wait_for('returned to Diagnostics',lambda: shown('TVDiagnosticLog'))
    screenshot('carbon-light-diagnostics.png')
    click('RailAbout')
    click('BTOpenLicenses')
    wait_for('legal page preserves licenses',lambda: shown('TVLegalBody'))
    assert shown('WorkspaceHome')
    click('WorkspaceBack')
    wait_for('back to About',lambda: shown('BTOpenLicenses'))
    open_home()
    print('::notice::Six real destinations, Back history, Home, Diagnostics share and inline legal notices passed',flush=True)

    sidebar()
    # Scroll content only; top-left sidebar actions must not drift.
    old = rect('WorkspaceHome')
    left,top,right,bottom = rect('SettingsScroll')
    assert bottom-top > 96, (left,top,right,bottom)
    swipe((left+right)//2,bottom-18,top+18)
    assert rect('WorkspaceHome') == old
    assert node('RailSettings').get('selected')=='true'
    click('RailSystem')  # horizontal category scroller at the standard viewport
    click('RBDark')
    click('CBReduceMotion')
    click('BTConfirm')
    wait_for('Settings restored after appearance recreation',lambda: shown('WorkspaceHome'),35)
    assert node('RailSettings').get('selected')=='true'
    click('RailSystem')
    wait_for('Dark and Reduce Motion persist after recreation',lambda: all(
        (n := node(name)) is not None and n.get('checked')=='true' for name in ('RBDark','CBReduceMotion')),30)
    screenshot('carbon-dark-settings.png')
    click('RailAbout')
    screenshot('carbon-dark-about.png')
    open_home()
    sidebar(); click('RailShortcuts')
    adb('shell','am','force-stop',PKG)
    adb('shell','am','start','-a','android.intent.action.MAIN','-c','android.intent.category.LAUNCHER','-n',f'{PKG}/.MainActivity')
    wait_for('cold launcher restart after visiting Shortcuts',lambda: shown('BTSelectedLaunch'))
    assert not shown('WorkspaceHome')
    print('::notice::Cold restart defaults to the desktop; dark appearance and Reduce Motion survive Activity recreation',flush=True)

    # Landscape compact-width/short-height and expanded landscape geometry.
    for size,dpi,label in [('620x960','320','compact'),('1000x1760','240','expanded')]:
        adb('shell','wm','size',size); adb('shell','wm','density',dpi)
        time.sleep(2)
        if not shown('WorkspaceHome'): sidebar()
        left,top,right,bottom = rect('WorkspaceContent')
        assert right-left > (right//2), (left,top,right,bottom)
        assert shown('WorkspaceBack') and shown('WorkspaceHome')
        l,t,r,b = rect('WorkspaceSidebarScroll')
        swipe((l+r)//2,b-12,t+12)
        assert rect('WorkspaceContent') == (left,top,right,bottom)
        if label == 'compact':
            click('RailAbout')
            assert shown('BTOpenLicenses') or shown('TVAboutRepository')
            assert rect('BTOpenLicenses')[2] <= right if shown('BTOpenLicenses') else True
        screenshot(f'carbon-dark-{label}.png')
    print('::notice::Compact and expanded landscapes keep the sidebar and content independently scrollable',flush=True)
    adb('shell','wm','size','720x1600'); adb('shell','wm','density','320')
    time.sleep(2)
    premium_appearance()


if __name__=='__main__':
    OUT.mkdir(parents=True,exist_ok=True)
    try: check()
    except Exception as exc:
        screenshot('workstation-failure.png')
        print(f'::error::{str(exc).splitlines()[0]}',flush=True)
        raise
