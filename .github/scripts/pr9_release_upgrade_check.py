#!/usr/bin/env python3
"""Use the exact installed candidate and adb install -r on a disposable ARM64 host."""
from pathlib import Path
import hashlib
import sys

from test_arm64_guest_about import PKG, adb, create_container, ui_target, wait_for


def install_time():
    dump = adb('shell','dumpsys','package',PKG).decode()
    return next(s.strip() for s in dump.splitlines() if 'firstInstallTime=' in s)


out, prior, update = sys.argv[1:]
report = Path(out, 'compatible-update.txt')
report.parent.mkdir(parents=True, exist_ok=True)
adb('install','-g',prior)
drive = create_container()
initial = install_time()
target = drive + '/windows/pr9-signing-continuity.txt'
marker = b'oblivion-same-signer-in-place-check'
adb('shell','run-as',PKG,'sh','-c',f'\'printf %s {marker.decode()} > "{target}"\'')
installed = adb('install','-r',update)
assert b'Success' in installed, installed
assert install_time() == initial
assert adb('exec-out','run-as',PKG,'cat',target) == marker
adb('shell','am','start','-n',f'{PKG}/.MainActivity')
wait_for('existing container still selected after update',lambda: ui_target(f'{PKG}:id/BTSelectedLaunch'),35)
data = 'adb install -r succeeded; firstInstallTime, selected container and Wine C: marker preserved.\n'
for label,path in [('prior',prior),('update',update)]:
    with open(path,'rb') as f:
        data += f'{label} raw SHA-256: {hashlib.file_digest(f,"sha256").hexdigest()}\n'
report.write_text(data)
print('::notice::'+data.splitlines()[0],flush=True)
