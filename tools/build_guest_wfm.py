#!/usr/bin/env python3
"""Build the bundled x86-64 Windows app from the checked-in WFM sources."""
import argparse
from pathlib import Path
import shutil
import struct
import subprocess
import tempfile

import pefile

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "guest/wfm"
ASSET = ROOT / "app/src/main/assets/file-explorer/oblivion-wfm.exe"


def run(*args, cwd=ROOT):
    subprocess.run([str(arg) for arg in args], cwd=cwd, check=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--zig", default="zig", help="Zig 0.14.1 binary")
    parser.add_argument("--update", action="store_true", help="replace the checked-in guest executable")
    args = parser.parse_args()
    compiler = shutil.which(args.zig)
    if compiler is None or subprocess.check_output([compiler, "version"], text=True).strip() != "0.14.1":
        parser.error("Zig 0.14.1 must be available")
    with tempfile.TemporaryDirectory(prefix="oblivion-guest-wfm-") as directory:
        out = Path(directory)
        run("python3", "tools/brand_file_explorer.py", "--check", "--runtime-dir", out)
        lib = pefile.PE(str(out / "libcdio.dll"))
        exports = "\n".join(symbol.name.decode("ascii") for symbol in lib.DIRECTORY_ENTRY_EXPORT.symbols if symbol.name)
        (out / "cdio.def").write_text(f"LIBRARY libcdio.dll\nEXPORTS\n{exports}\n")
        run(compiler, "dlltool", "-m", "i386:x86-64", "-d", out / "cdio.def", "-l", out / "libcdio.a")
        run(compiler, "rc", "/Iinclude", "/Ires", f"/fo{out}/resource.o", "res/resource.rc", cwd=SOURCE)
        run("make", "-j2", f"OUT={out}", f"CDIO={out}/libcdio.a", f"CC={compiler} cc -target x86_64-windows-gnu",
            "LDFLAGS=-s", cwd=SOURCE)
        binary = bytearray((out / "oblivion-wfm.exe").read_bytes())
        pe = pefile.PE(data=bytes(binary), fast_load=True)
        # LLD inserts the wall-clock COFF timestamp. Normalize just this metadata field.
        struct.pack_into("<I", binary, pe.FILE_HEADER.get_field_absolute_offset("TimeDateStamp"), 0)
        if args.update:
            ASSET.write_bytes(binary)
        elif ASSET.read_bytes() != binary:
            raise SystemExit("Bundled Windows executable does not match its source build")


if __name__ == "__main__":
    main()
