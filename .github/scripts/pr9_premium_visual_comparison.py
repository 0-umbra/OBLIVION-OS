#!/usr/bin/env python3
"""Capture matching real Android routes before and after installing PR #9."""
from collections import Counter
from io import BytesIO
import re
import sys
from PIL import Image, ImageChops
from pr9_release_workstation import click, sidebar, shown, rect, swipe, open_home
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
    for route, signature in [('Containers','BTSelectedLaunch'),('Shortcuts','RecyclerView'),
                             ('InputControls','SProfile'),('Diagnostics','TVDiagnosticLog'),('About','BTOpenLicenses')]:
        rail('Rail'+route)
        wait_for(signature,lambda: visible(signature))
        screenshot(f'{prefix}-{route.lower()}.png')
    open_home()


def gallery_pick(label):
    def tile():
        for child in ui_tree().iter('node'):
            if child.get('content-desc') == label:
                x1,y1,x2,y2 = map(int,re.findall(r'\d+',child.get('bounds')))
                if (x2-x1)*(y2-y1)>0:
                    return (x1+x2)//2,(y1+y2)//2
    tap(wait_for(label,tile))


def restart():
    adb('shell','am','force-stop',PKG)
    adb('shell','am','start','-a','android.intent.action.MAIN','-c','android.intent.category.LAUNCHER','-n',f'{PKG}/.MainActivity')
    wait_for('desktop after launch',lambda: shown('BTSelectedLaunch'),40)


def crop_brand(name):
    x1,y1,x2,y2 = rect('AboutBrandMark')
    return Image.open(BytesIO(screenshot(name))).convert('RGB').crop((x1,y1,x2,y2))


def changed_theme(name, expected_surface):
    click('BTPremiumTheme')
    screenshot('gallery-themes-'+name.lower().replace(' ','-')+'.png')
    gallery_pick(name)
    wait_for(f'{name} applied without Save Settings',lambda: ui_target(text='Theme palette: '+name),35)
    rail('RailAbout')
    pixels = Counter(Image.open(BytesIO(screenshot('applied-'+name.lower().replace(' ','-')+'.png'))).convert('RGB').getdata())
    assert pixels[expected_surface] > 2500, (name,expected_surface,pixels.most_common(4))


def after():
    restart()
    wait_for('new desktop taskbar',lambda: shown('PremiumTaskbar'))
    routes('after')
    sidebar(); click('RailSystem'); click('RBDark')
    changed_theme('Champagne Graphite',(40,38,34))
    before = crop_brand('logo-original.png')
    rail('RailSettings'); click('BTPremiumLogo')
    screenshot('gallery-logos.png')
    gallery_pick('Aperture')
    wait_for('Aperture applied without Save Settings',lambda: ui_target(text='OBLIVION OS mark: Aperture'),35)
    rail('RailAbout')
    first = crop_brand('logo-aperture.png')
    assert ImageChops.difference(before,first).getbbox(), 'About logo did not change'
    rail('RailSettings'); click('BTPremiumLogo'); gallery_pick('Wayfinder')
    wait_for('Wayfinder applied without Save Settings',lambda: ui_target(text='OBLIVION OS mark: Wayfinder'),35)
    rail('RailAbout')
    second = crop_brand('logo-wayfinder.png')
    assert ImageChops.difference(first,second).getbbox(), 'alternating symbols did not change the rendered icon'
    rail('RailSettings'); changed_theme('Forest Graphite',(32,45,40))
    rail('RailSettings'); changed_theme('Arctic Teal',(23,51,54))
    restart(); screenshot('restarted-artic-wayfinder-desktop.png'); sidebar()
    wait_for('theme and logo persisted',lambda: ui_target(text='Theme palette: Arctic Teal') and ui_target(text='OBLIVION OS mark: Wayfinder'))
    for route in ('desktop','settings','containers','shortcuts','inputcontrols','diagnostics','about'):
        a,b = (Image.open(OUT/f'{prefix}-{route}.png').convert('RGB') for prefix in ('before','after'))
        assert a.size == b.size and ImageChops.difference(a,b).getbbox(), route
    print('::notice::Matched before/after Android screenshots, three visibly applied themes, alternating rendered About logos and cold persistence passed',flush=True)


if __name__ == '__main__':
    OUT.mkdir(parents=True,exist_ok=True)
    try:
        if sys.argv[2]=='before':
            create_container(); routes('before')
        else: after()
    except Exception as exc:
        screenshot(sys.argv[2]+'-failure.png')
        print(f'::error::{exc}',flush=True)
        raise
