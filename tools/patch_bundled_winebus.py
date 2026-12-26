#!/usr/bin/env python3
"""Reproduce the 10.10 Wine bus unsigned-USB-ID backport (requires zstandard)."""
import argparse
import hashlib
from pathlib import Path
import tarfile

import zstandard

ROOT = Path(__file__).resolve().parents[1]
WINEBUS = './opt/wine/lib/wine/x86_64-unix/winebus.so'
ORIGINAL = 'aa3d963ec7a96ac30658dc84038f38ef2e801b819d726b085a09869e6696a827'
OUTPUT = ROOT / 'app/src/main/assets/wine-fixes/winebus.so'
# gamepad_create (inlined): VID/PID LE word -> 32-bit device_desc fields.
# Change only MOVSX r32,r/m16 to MOVZX r32,r/m16. The other signed loads
# include signed controller axis samples and are deliberately not changed.
LOADS = {0x3098: bytes.fromhex('0f bf 45 fb'), 0x30b2: bytes.fromhex('0f bf 45 fd')}


def backport(original):
    if hashlib.sha256(original).hexdigest() != ORIGINAL:
        raise ValueError('unknown Wine bus build; review the new binary before applying this backport')
    result = bytearray(original)
    for offset, instruction in LOADS.items():
        if original[offset:offset + len(instruction)] != instruction:
            raise ValueError(f'wrong USB ID load at {offset:#x}')
        result[offset + 1] = 0xb7
    return bytes(result)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true', help='verify the packaged asset instead of rewriting it')
    args = parser.parse_args()
    with (ROOT / 'app/src/main/assets/rootfs.tzst').open('rb') as compressed:
        with zstandard.ZstdDecompressor().stream_reader(compressed) as stream:
            with tarfile.open(fileobj=stream, mode='r|') as rootfs:
                bus = next(member for member in rootfs if member.name == WINEBUS)
                patched = backport(rootfs.extractfile(bus).read())
    if args.check:
        if OUTPUT.read_bytes() != patched:
            raise SystemExit('packaged Wine bus does not match the unsigned-ID backport')
    else:
        OUTPUT.write_bytes(patched)
    print(f'Wine bus SHA-256: {hashlib.sha256(patched).hexdigest()}')


if __name__ == '__main__':
    main()
