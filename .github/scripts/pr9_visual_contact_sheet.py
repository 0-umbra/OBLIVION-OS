#!/usr/bin/env python3
"""Make matched review sheets from actual ADB captures, never from mockups."""
import base64
from io import BytesIO
from pathlib import Path
import sys

from PIL import Image, ImageDraw, ImageOps

out = Path(sys.argv[1])


def contact_sheet(name, rows, width=544):
    if len(sys.argv) > 3 and name != sys.argv[3]:
        return
    width = int(width)
    height = round(width * 9/16)
    gap, label_height = 12, 24
    rows = [[(label, out / path) for label, path in row] for row in rows]
    rows = [row for row in rows if all(path.is_file() for _, path in row)]
    if not rows:
        return
    cols = max(map(len, rows))
    page = Image.new('RGB', (cols*(width+gap)+gap, len(rows)*(height+label_height+gap)+gap), '#1a1b1e')
    draw = ImageDraw.Draw(page)
    for i, row in enumerate(rows):
        for j, (label, path) in enumerate(row):
            x, y = gap + j * (width+gap), gap + i * (height+label_height+gap)
            draw.text((x,y+4), label, fill='#ead1a6')
            with Image.open(path) as source:
                page.paste(ImageOps.pad(source.convert('RGB'),(width,height),color='#101114'), (x,y+label_height))
    page.save(out / (name+'.jpg'),quality=91)
    # A bounded preview for environments that can read checks but cannot reach the artifact CDN.
    page.thumbnail((760,820))
    while True:
        encoded = BytesIO()
        page.save(encoded, format='JPEG', quality=60, optimize=True)
        data = base64.b64encode(encoded.getvalue()).decode('ascii')
        if len(data) <= 31500:
            break
        page.thumbnail(tuple(max(1, int(size * .86)) for size in page.size))
    parts = [data[i:i+3500] for i in range(0,len(data),3500)]
    for i, part in enumerate(parts, 1):
        print(f'::notice::PR9-PREVIEW {name} {i}/{len(parts)} {part}',flush=True)



if sys.argv[2]=='workstation':
    routes = [('Desktop','desktop'),('Containers','containers'),('Settings','settings'),('Input','inputcontrols'),
              ('Shortcuts','shortcuts'),('Diagnostics','diagnostics'),('About','about'),('Container editor','container-editor')]
    for i in range(0,len(routes),4):
        contact_sheet(f'matched-workstation-{i//4+1}', [[(label+' / Before',f'before-{route}.png'),
            (label+' / After',f'after-{route}.png')] for label,route in routes[i:i+4]])
    contact_sheet('appearance', [[('Theme gallery','gallery-themes-champagne-graphite.png'),('Logo gallery','gallery-logos.png')],
        [('Champagne Graphite','applied-champagne-graphite.png'),('Forest Graphite','applied-forest-graphite.png')],
        [('Arctic Teal','applied-arctic-teal.png'),('Arctic Teal desktop / Restarted','restarted-arctic-wayfinder-desktop.png')]])
elif sys.argv[2]=='home':
    contact_sheet('station-user-comparison', [[('Installed OBLIVION OS / supplied by user','user-before.jpg'),('New signed APK / Android capture','after-desktop.png')]])
    contact_sheet('station-home', [[('Previous signed APK','before-desktop.png'),('New signed APK','after-desktop.png')]])
    contact_sheet('station-adaptive', [[('Landscape phone','after-home-phone-landscape.png'),('Portrait phone','after-home-phone-portrait.png'),('Tablet','after-home-tablet.png')]])
elif sys.argv[2]=='glass':
    contact_sheet('transparent-desktop', [[('Desktop / transparent glass','glass-desktop.png')]])
    contact_sheet('glass-launcher', [[('Desktop / imported crop fixture','glass-desktop.png'),('Container picker','glass-container-picker.png')],
        [('Settings / sidebar Save','glass-settings.png'),('Edit Container / toolbar Save','refinement-container-editor.png')]])
    contact_sheet('glass-workspace', [[('Workspace within Settings','glass-workspace.png')]])
    contact_sheet('transparent-routes', [[('Main menu / Settings','glass-settings.png'),('Input Controls','transparent-input-controls.png'),('Shortcuts','transparent-shortcuts.png')]])
    contact_sheet('glass-popups', [[('Logo dialog','glass-brand-dialog.png'),('Motion dropdown','glass-workspace-dropdown.png')]])
elif sys.argv[2]=='deck':
    contact_sheet('session-deck', [[('Both panels','deck-open.png'),('Cursor and mouse tab','deck-mouse.png')],
        [('Gesture tab','deck-gestures.png'),('Handle settings','deck-handle-settings.png')]])
    contact_sheet('session-deck-failure', [[('Android test stopped here','deck-failure.png')]])
elif sys.argv[2]=='studio':
    contact_sheet('control-studio', [[('Editing real controls','studio-draft-two-controls.png'),('Preview without grid','studio-preview-no-grid.png')],
                                    [('Saved layout reopened','studio-reopened-saved.png')]])
    contact_sheet('studio-failure', [[('Control Studio test stopped here','studio-failure.png')]])
else:
    contact_sheet('centre-dismissal', [[('Both panels open','unified-handle-two-panels.png'),
        ('After centre tap','unified-handle-centre-dismissed.png')]])
