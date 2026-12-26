#!/usr/bin/env python3
"""Capture matching real Android routes before and after installing PR #9."""
from collections import Counter
from io import BytesIO
import re
import sys
from PIL import Image, ImageChops
from pr9_release_workstation import click, node, sidebar, shown, rect, swipe, open_home
import time
from test_arm64_guest_about import OUT, PKG, adb, create_container, screenshot, tap, ui_target, ui_tree, wait_for


def visible(name):
    return ui_target(f'{PKG}:id/{name}')


def rail(name):
    if not visible(name):
        l,t,r,b = rect('WorkspaceSidebarScroll')
        swipe((l+r)//2,b-12,t+12)
    click(name)


def routes(prefix):
    screenshot(prefix+'-desktop.png')
    sidebar()
    screenshot(prefix+'-settings.png')
    if prefix == 'after':
        if not shown('RailWallpaper'):
            l,t,r,b = rect('SettingsTabs')
            adb('shell','input','swipe',str(r-12),str((t+b)//2),str(l+12),str((t+b)//2),'480')
        click('RailWallpaper')
        wait_for('Wallpaper manager', lambda: shown('WallpaperPreview'))
        screenshot('after-wallpaper-manager.png')
    for route, signature in [('Containers','BTSelectedLaunch'),('Shortcuts','TVEmptyText'),
                             ('InputControls','SProfile'),('Diagnostics','TVDiagnosticLog'),('About','BTOpenLicenses')]:
        rail('Rail'+route)
        wait_for(signature,lambda: visible(signature))
        screenshot(f'{prefix}-{route.lower()}.png')
        if route == 'Containers':
            click('BTSelectedEdit')
            wait_for('container detail editor',lambda: visible('BTConfirm'))
            screenshot(f'{prefix}-container-editor.png')
            click('WorkspaceBack')
    open_home()


def gallery_pick(label):
    def tile():
        for child in ui_tree().iter('node'):
            if child.get('content-desc') == label:
                x1,y1,x2,y2 = map(int,re.findall(r'\d+',child.get('bounds')))
                if (x2-x1)*(y2-y1)>0:
                    return (x1+x2)//2,(y1+y2)//2
    for _ in range(6):
        point = tile()
        if point:
            tap(point)
            return
        l,t,r,b = rect('AppearanceScroll')
        swipe((l+r)//2,b-15,t+15)
    raise AssertionError(f'Missing gallery tile: {label}')


def restart():
    adb('shell','am','force-stop',PKG)
    adb('shell','am','start','-a','android.intent.action.MAIN','-c','android.intent.category.LAUNCHER','-n',f'{PKG}/.MainActivity')
    wait_for('desktop after launch',lambda: shown('BTSelectedLaunch'),40)


def crop_brand(name, mark='AboutBrandMark'):
    x1,y1,x2,y2 = rect(mark)
    return Image.open(BytesIO(screenshot(name))).convert('RGB').crop((x1,y1,x2,y2))


def capture_gallery(prefix, full=False):
    wait_for('appearance gallery is visible',lambda: shown('AppearanceScroll'))
    time.sleep(.3)
    screenshot(prefix+'.png')
    if full:
        l,t,r,b = rect('AppearanceScroll')
        x = (l+r)//2
        for i in range(1,6):
            swipe(x,b-15,t+15)
            time.sleep(.25)
            screenshot(f'{prefix}-page-{i}.png')
        for _ in range(6): swipe(x,t+15,b-15)


def changed_theme(name, expected_surface):
    click('BTPremiumTheme')
    capture_gallery('gallery-themes-'+name.lower().replace(' ','-'), name == 'Champagne Graphite')
    gallery_pick(name)
    wait_for(f'{name} applied without Save Settings',lambda: ui_target(text='Theme palette: '+name),35)
    rail('RailAbout')
    wait_for('About surface after applying palette',lambda: shown('BTOpenLicenses'))
    pixels = Counter(Image.open(BytesIO(screenshot('applied-'+name.lower().replace(' ','-')+'.png'))).convert('RGB').getdata())
    assert pixels[expected_surface] > 2500, (name,expected_surface,pixels.most_common(4))


def appearance():
    sidebar(); click('RailSystem'); click('RBDark')
    changed_theme('Champagne Graphite',(40,38,34))
    before = crop_brand('logo-original.png')
    sidebar_original = crop_brand('sidebar-original.png','SidebarBrandMark')
    open_home()
    desktop_original = crop_brand('desktop-original.png','DesktopHeroMark')
    sidebar()
    rail('RailSettings'); click('BTPremiumLogo')
    capture_gallery('gallery-logos',full=True)
    gallery_pick('Aperture')
    wait_for('Aperture applied without Save Settings',lambda: ui_target(text='OBLIVION OS mark: Aperture'),35)
    sidebar_aperture = crop_brand('sidebar-aperture.png','SidebarBrandMark')
    assert ImageChops.difference(sidebar_original,sidebar_aperture).getbbox(), 'sidebar logo did not change'
    open_home()
    assert ImageChops.difference(desktop_original,crop_brand('desktop-aperture.png','DesktopHeroMark')).getbbox(), 'desktop logo did not change'
    sidebar(); rail('RailAbout')
    first = crop_brand('logo-aperture.png')
    assert ImageChops.difference(before,first).getbbox(), 'About logo did not change'
    rail('RailSettings'); click('BTPremiumLogo'); gallery_pick('Wayfinder')
    wait_for('Wayfinder applied without Save Settings',lambda: ui_target(text='OBLIVION OS mark: Wayfinder'),35)
    rail('RailAbout')
    second = crop_brand('logo-wayfinder.png')
    assert ImageChops.difference(first,second).getbbox(), 'alternating symbols did not change the rendered icon'
    rail('RailSettings'); changed_theme('Forest Graphite',(32,45,40))
    rail('RailSettings'); changed_theme('Arctic Teal',(23,51,54))
    restart(); screenshot('restarted-arctic-wayfinder-desktop.png'); sidebar()
    wait_for('theme and logo persisted',lambda: ui_target(text='Theme palette: Arctic Teal') and ui_target(text='OBLIVION OS mark: Wayfinder'))
    print('::notice::Verified real theme and logo galleries, three rendered About palettes, three branded surfaces and cold persistence',flush=True)


def adaptive_desktop(landscape_only=False):
    # Test landscape and both stacked and expanded layouts. Touch targets must
    # be reachable, not merely present in the hierarchy.
    try:
        for size, dpi, rotation, label, should_split in [
                ('720x1600', '320', '1', 'phone-landscape', True),
                ('720x1600', '320', '0', 'phone-portrait', False),
                ('1600x2560', '240', '1', 'tablet', True)]:
            if landscape_only and rotation == '0':
                continue
            adb('shell','wm','size',size); adb('shell','wm','density',dpi)
            adb('shell','settings','put','system','user_rotation',rotation)
            time.sleep(2)
            restart()
            art, console, launch = (rect(id) for id in ('StationWallpaperStage','LaunchConsole','BTSelectedLaunch'))
            if should_split:
                assert art[2] <= console[0] and art[1] == console[1], (label,art,console)
            else:
                assert art[3] <= console[1] and art[0] == console[0], (label,art,console)
            assert console[0] <= launch[0] < launch[2] <= console[2], (label,console,launch)
            screenshot('after-home-'+label+'.png')
            click('DesktopContainers'); wait_for('Containers route', lambda: shown('BTLibraryCreate'))
            assert node('RailContainers').get('selected') == 'true'
            open_home()
    finally:
        adb('shell','wm','size','reset'); adb('shell','wm','density','reset')
        adb('shell','settings','put','system','user_rotation','1')
        time.sleep(2)
    print('::notice::Split landscape/tablet' + ('' if landscape_only else ' and stacked portrait') + ' launcher geometry and navigation passed',flush=True)


def after(landscape_only=False):
    restart()
    wait_for('new desktop taskbar',lambda: shown('DesktopContainers'))
    routes('after')
    adaptive_desktop(landscape_only)
    appearance()
    # Preserve functional route, export and adaptive-layout checks on the exact new build.
    rail('RailShortcuts'); rail('RailInputControls'); click('WorkspaceBack')
    assert node('RailShortcuts').get('selected') == 'true'
    rail('RailDiagnostics'); click('BTDiagnosticsExport')
    wait_for('Android share chooser', lambda: re.search(r'(?:topResumedActivity|mResumedActivity).*?(?:ChooserActivity|ResolverActivity)',
             adb('shell','dumpsys','activity','activities').decode(errors='replace')),18)
    adb('shell','input','keyevent','KEYCODE_BACK')
    rail('RailAbout'); click('BTOpenLicenses')
    wait_for('legal body',lambda: shown('TVLegalBody')); click('WorkspaceBack')
    for size,dpi,label in [('620x960','320','compact'),('1000x1760','240','expanded')]:
        adb('shell','wm','size',size); adb('shell','wm','density',dpi)
        time.sleep(2)
        l,t,r,b = rect('WorkspaceContent')
        assert r-l > r//2 and shown('WorkspaceBack') and shown('WorkspaceHome')
        screenshot(f'after-{label}-about.png')
    adb('shell','wm','size','reset'); adb('shell','wm','density','reset')
    for route in ('desktop','settings','containers','shortcuts','inputcontrols','diagnostics','about','container-editor'):
        a,b = (Image.open(OUT/f'{prefix}-{route}.png').convert('RGB') for prefix in ('before','after'))
        assert a.size == b.size and ImageChops.difference(a,b).getbbox(), route
    print('::notice::Matched before/after Android screenshots, three visibly applied themes, alternating rendered About logos and cold persistence passed',flush=True)


if __name__ == '__main__':
    OUT.mkdir(parents=True,exist_ok=True)
    try:
        if sys.argv[2]=='before':
            create_container()
            screenshot('before-default-desktop.png')
            # The previous signed APK already defaults to Dark. Saving an
            # unchanged mode navigates Home rather than recreating Settings.
            routes('before')
        elif sys.argv[2]=='appearance':
            create_container(); appearance()
        else: after(sys.argv[2] == 'landscape-after')
    except Exception as exc:
        screenshot(sys.argv[2]+'-failure.png')
        print(f'::error::{exc}',flush=True)
        raise
