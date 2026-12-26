#!/usr/bin/env python3
"""Real editor actions on the exact signed ARM64 candidate and real profile files."""
import json
from io import BytesIO
from PIL import Image
from pr9_release_workstation import click, node, rect, shown, swipe
from test_arm64_guest_about import OUT, PKG, adb, create_container, screenshot, tap, ui_target, wait_for

NAME = 'Studio integration test'


def profile():
    files = adb('shell','run-as',PKG,'ls','files/profiles').decode().splitlines()
    for filename in files:
        if filename.endswith('.icp'):
            data = json.loads(adb('exec-out','run-as',PKG,'cat','files/profiles/'+filename))
            if data['name']==NAME:
                return data
    raise AssertionError('Test profile was not written')


def open_studio():
    for _ in range(5):
        btn = shown('BTControlsEditor')
        if btn:
            tap(btn)
            wait_for('real Control Studio profile', lambda: shown('TVProfileName'))
            return
        target = 'InputControlsScroll' if node('InputControlsScroll') is not None else 'WorkspaceContent'
        wait_for('Input Controls workspace', lambda: shown('RailInputControls'))
        l,t,r,b = rect(target)
        swipe((l+r)//2,b-14,t+12)
    raise AssertionError('Cannot open Control Studio')


def main():
    create_container()
    click('LauncherSettings')
    click('RailInputControls')
    click('BTAddProfile')
    click('EditText')
    adb('shell','input','text', NAME.replace(' ','%s'))
    # The immersive IME can cover the dialog's accessible Confirm bounds.
    adb('shell','input','keyevent','KEYCODE_BACK')
    wait_for('keyboard hidden before profile confirmation', lambda: True if b'mInputShown=false' in adb('shell','dumpsys','input_method') else None, 20)
    click('BTConfirm')
    wait_for('created profile visible', lambda: ui_target(text=NAME))
    screenshot('studio-created-profile.png')
    open_studio()
    frame = Image.open(BytesIO(screenshot('studio-empty.png')))
    w,h = frame.size
    x,y = int(.42*w),int(.47*h)
    tap((x,y)); click('BTAddElement')
    wait_for('unsaved control enables saving', lambda: shown('BTStudioSave'))
    assert not profile()['elements'], 'Canvas edit escaped the draft'
    adb('shell','input','swipe',str(x),str(y),str(int(.52*w)),str(int(.58*h)),'440')
    click('BTStudioDuplicate')
    click('BTStudioUndo'); click('BTStudioRedo')
    wait_for('redo restores two-control draft', lambda: shown('BTStudioUndo'))
    screenshot('studio-draft-two-controls.png')
    click('BTStudioPreview'); click('BTStudioCancel')  # Back exits preview first.
    click('BTStudioPreview')
    wait_for('preview hides the editing toolbar', lambda: True if not node('BTAddElement') else None)
    screenshot('studio-preview-no-grid.png')
    click('BTStudioSave')
    wait_for('editor closed', lambda: shown('BTControlsEditor'))
    saved=profile()
    assert len(saved['elements']) == 2, saved
    assert abs(saved['elements'][0]['x'] - .52) < .03, saved
    assert abs(saved['elements'][0]['y'] - .58) < .03, saved
    assert saved['elements'][1]['x'] != saved['elements'][0]['x'], saved
    open_studio()
    wait_for('saved canvas reloads',lambda: shown('TVStudioState'))
    screenshot('studio-reopened-saved.png')
    tap((x,y)); click('BTAddElement'); click('BTStudioCancel'); click('BTConfirm')
    wait_for('discarded layout returns to input settings',lambda: shown('BTControlsEditor'))
    assert saved == profile(), 'Cancel wrote the draft'
    adb('shell','am','force-stop',PKG)
    adb('shell','am','start','-n',f'{PKG}/.MainActivity')
    wait_for('cold launcher restart',lambda: shown('BTSelectedLaunch'),40)
    assert saved == profile(), 'Saved profile did not persist after cold restart'
    print('::notice::Control Studio created and edited a real layout, moved and duplicated controls, undid/redid, previewed without guides, saved, discarded a later draft and verified cold persistence',flush=True)


if __name__ == '__main__':
    OUT.mkdir(parents=True, exist_ok=True)
    try:
        main()
    except Exception as exc:
        screenshot('studio-failure.png')
        print(f'::error::{exc}',flush=True)
        raise
