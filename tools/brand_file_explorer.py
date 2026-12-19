#!/usr/bin/env python3
"""Reproduce the branding-only overlay for the exact bundled WFM 1.6 build.

The available upstream WFM source identifies itself as 1.5. Do not replace the
bundled 1.6 executable with a downgrade. The offsets below are specific to the
SHA-256-pinned unsigned x64 executable from rootfs_patches.tzst.
"""
import argparse
import hashlib
from pathlib import Path
import struct
import tarfile

import pefile
import zstandard

SOURCE_SHA256 = "334e8c401e361b57416b108426f355c0d17dd2fde04f0e4af25a0d4667d21eb2"
ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "app/src/main/assets"


def bundled_files():
    with (ASSETS / "rootfs_patches.tzst").open("rb") as source, \
            zstandard.ZstdDecompressor().stream_reader(source) as stream, \
            tarfile.open(fileobj=stream, mode="r|") as tar:
        return {member.name.rsplit("/", 1)[-1]: tar.extractfile(member).read()
                for member in tar if member.name in (
                    "./home/xuser/.wine/drive_c/windows/wfm.exe",
                    "./home/xuser/.wine/drive_c/windows/libcdio.dll",
                    "./opt/apps/winaddons.exe") and member.isfile()}


def wide(text):
    return (text + "\0").encode("utf-16le")


def brand(source):
    if hashlib.sha256(source).hexdigest() != SOURCE_SHA256:
        raise ValueError("Unknown WFM build; review the new executable before applying branding")
    pe = pefile.PE(data=source)
    out = bytearray(source)
    section = next(s for s in pe.sections if s.Name.rstrip(b"\0") == b".rdata")
    strings = section.VirtualAddress + section.Misc_VirtualSize
    string_offset = section.PointerToRawData + section.Misc_VirtualSize
    name = wide("OBLIVION OS File Manager")
    integration = wide("OBLIVION OS integration by 0_umbra")
    version = strings + len(name) + len(integration)
    payload = name + integration + wide("Version 1.0")
    assert len(payload) <= section.SizeOfRawData - section.Misc_VirtualSize
    assert not any(out[string_offset:string_offset + len(payload)])
    out[string_offset:string_offset + len(payload)] = payload
    struct.pack_into("<I", out, section.get_field_absolute_offset("Misc_VirtualSize"),
                     section.Misc_VirtualSize + len(payload))

    # Redirect only the RIP-relative LEAs initializing the display name and the
    # English/Portuguese/Russian About version and integration credits. Do not touch registry keys or behavior.
    for opcode, old, new in [(0x206F, 0xF5F8, strings), (0x1D39, 0xEF94, strings + len(name)),
                             (0x2855, 0xE04C, strings + len(name)), (0x2BA6, 0xE7C6, strings + len(name)),
                             (0x1D23, 0xEF7C, version), (0x283F, 0xE036, version),
                             (0x2B90, 0xE7B0, version)]:
        offset = pe.get_offset_from_rva(opcode)
        assert out[offset:offset + 3] == b"\x48\x8d\x05"
        assert opcode + 7 + struct.unpack_from("<i", out, offset + 3)[0] == old
        struct.pack_into("<i", out, offset + 3, new - (opcode + 7))
    # Widen the actual IDD_ABOUT DIALOGEX template; shift icon/OK and widen the labels.
    dialog = pe.get_offset_from_rva(0x50FD8)
    for offset, before, after in [(22, 153, 218), (88, 125, 190), (128, 116, 181),
                                   (172, 116, 181), (216, 114, 181), (256, 51, 84)]:
        assert struct.unpack_from("<h", out, dialog + offset)[0] == before, offset
        struct.pack_into("<h", out, dialog + offset, after)

    branded = pefile.PE(data=bytes(out))
    struct.pack_into("<I", out, pe.OPTIONAL_HEADER.get_field_absolute_offset("CheckSum"),
                     branded.generate_checksum())
    return out


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="verify the committed overlay")
    parser.add_argument("--runtime-dir", type=Path, help="extract branded WFM and the original libcdio DLL for a Wine test")
    args = parser.parse_args()
    files = bundled_files()
    branded = brand(files["wfm.exe"])
    asset = ASSETS / "file-explorer/wfm.exe"
    if args.check:
        if asset.read_bytes() != branded:
            raise SystemExit("Committed WFM branding overlay does not match the reproducible patch")
    else:
        asset.write_bytes(branded)
    if args.runtime_dir:
        args.runtime_dir.mkdir(parents=True, exist_ok=True)
        (args.runtime_dir / "wfm.exe").write_bytes(branded)
        (args.runtime_dir / "libcdio.dll").write_bytes(files["libcdio.dll"])
        (args.runtime_dir / "winaddons.exe").write_bytes(files["winaddons.exe"])


if __name__ == "__main__":
    main()
