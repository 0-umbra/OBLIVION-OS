#!/usr/bin/env python3
"""Static, local inspection. Does not execute, install, extract, or upload the package."""
import argparse
import hashlib
import hmac
import json
import re
import zipfile
from pathlib import Path, PurePosixPath


MACHINE = {0x14C: "Windows x86", 0x8664: "Windows x64", 0xAA64: "Windows ARM64",
           0xA641: "Windows ARM64EC", 0xA64E: "Windows ARM64X"}
MAX_PE_BYTES = 256 << 20


def inspect_pe(data):
    import pefile

    pe = pefile.PE(data=data, fast_load=True)
    try:
        directories = ("IMPORT", "DELAY_IMPORT", "RESOURCE")
        pe.parse_data_directories(directories=[pefile.DIRECTORY_ENTRY[f"IMAGE_DIRECTORY_ENTRY_{d}"] for d in directories])
        version = getattr(pe, "VS_FIXEDFILEINFO", [])
        if version:
            ms, ls = version[0].FileVersionMS, version[0].FileVersionLS
            version = f"{ms >> 16}.{ms & 65535}.{ls >> 16}.{ls & 65535}"
        code = pe.FILE_HEADER.Machine
        return {"machine": MACHINE.get(code, "unknown"), "machine_hex": hex(code), "file_version": version or None,
                "required_imports": sorted({entry.dll.decode("ascii", "replace") for entry in getattr(pe, "DIRECTORY_ENTRY_IMPORT", [])}),
                "delay_imports": sorted({entry.dll.decode("ascii", "replace") for entry in getattr(pe, "DIRECTORY_ENTRY_DELAY_IMPORT", [])})}
    finally:
        pe.close()


def pe_bytes(stream):
    data = stream.read(MAX_PE_BYTES + 1)
    if len(data) > MAX_PE_BYTES:
        raise ValueError("Executable exceeds static inspection limit")
    return data


def inspect(path, expected_sha=None):
    with path.open("rb") as stream:
        signature = stream.read(8)
        stream.seek(0)
        sha = hashlib.file_digest(stream, "sha256").hexdigest()
    info = {"package": path.name, "bytes": path.stat().st_size, "sha256": sha,
            "matches_official_sha256": hmac.compare_digest(sha, expected_sha.lower()) if expected_sha else None}
    if signature.startswith(b"MZ"):
        with path.open("rb") as stream:
            info.update(kind="Windows PE", executable=inspect_pe(pe_bytes(stream)))
    elif signature.startswith(b"PK\x03\x04"):
        with zipfile.ZipFile(path) as archive:
            entries = [entry for entry in archive.infolist() if not entry.is_dir()
                       and PurePosixPath(entry.filename).name.lower() == "blender.exe"]
            if len(entries) != 1 or entries[0].file_size > MAX_PE_BYTES:
                raise ValueError("Expected one bounded blender.exe in the ZIP")
            with archive.open(entries[0]) as stream:
                info.update(kind="Windows portable ZIP", executable=inspect_pe(pe_bytes(stream)))
    elif signature == b"\xd0\xcf\x11\xe0\xa1\xb1\x1a\xe1":
        import olefile

        with olefile.OleFileIO(path) as msi:
            if not any("\u4840" in element[0] for element in msi.listdir() if element):
                raise ValueError("OLE document does not contain MSI tables")
            template = msi.getproperties("\x05SummaryInformation").get(7, b"")
            if isinstance(template, bytes):
                template = template.decode("ascii", "replace")
        platform = template.partition(";")[0].lower()
        info.update(kind="MSI", template=template,
                    installer_machine={"intel": "Windows x86", "x64": "Windows x64", "arm64": "Windows ARM64"}.get(platform, "unknown"),
                    note="MSI platform only. Inspect the payload blender.exe separately for its file version and imports.")
    elif signature.startswith(b"\x7fELF"):
        info.update(kind="ELF executable (not Windows PE)")
    else:
        info.update(kind="unrecognized; no Windows architecture inferred")
    return info


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("download", type=Path)
    parser.add_argument("--official-sha256", help="Expected SHA-256 copied from Blender for this exact file")
    args = parser.parse_args()
    if args.official_sha256 and not re.fullmatch(r"[0-9a-fA-F]{64}", args.official_sha256):
        parser.error("--official-sha256 must be a 64-digit hexadecimal hash")
    report = inspect(args.download, args.official_sha256)
    print(json.dumps(report, indent=2))
    return 1 if report["matches_official_sha256"] is False else 0


if __name__ == "__main__":
    raise SystemExit(main())
