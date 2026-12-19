#!/usr/bin/env python3
"""Inventory tracked references without executing packaged content. --assets needs zstandard."""
import argparse
import csv
import re
import subprocess
import sys
import tarfile
import zipfile
from pathlib import Path

NAME = re.compile(rb"winlator|w\0i\0n\0l\0a\0t\0o\0r\0", re.I)
ROOT = Path(__file__).resolve().parents[1]


def git(*args, cwd=ROOT):
    return subprocess.check_output(["git", *args], cwd=cwd)


def classification(path, value):
    if path.startswith(("gladio/", "vortek/")):
        return "Technical dependency", "Retained pinned dependency"
    if path.endswith("LegalNoticesDialog.java") or "license" in path.lower() or path.endswith("file_explorer_notice.txt"):
        return "Legal attribution", "Retained upstream notice"
    if path == "README.md" and ("LGPL" in value and "upstream" not in value.lower() or "©" in value):
        return "Legal attribution", "Retained factual upstream and license credit"
    if path.startswith(("README", "docs/")):
        return "Historical documentation", "Retained provenance/verification or compatibility documentation"
    if path.startswith(".github/"):
        return "Technical dependency", "Retained regression oracle for identity or compatibility"
    if path.endswith("/resource.h") and 'APP_NAME L"Winlator' in value:
        return "Product branding", "Replaced in managed WFM source with OBLIVION OS File Manager"
    if ".tzst!" in path or ".zip!" in path or "byte offset" in value:
        return "Technical dependency", "Retained packaged upstream or compatibility bytes; see audit exceptions"
    if path.endswith("GLXExtension.java") or "winlator" in path.lower() or path.endswith("app/build.gradle"):
        return "Technical dependency", "Retained native build path, symbol or protocol value"
    if re.search(r'winlator\.FGS|Winlator:ForegroundService|winlator_foreground_service|\.winlator|com\.winlator|'
                 r'loadLibrary\("winlator"\)|brunodev85/winlator|\\+Winlator\\|Software\\+Winlator|Winlator.s RootFS', value, re.I):
        return "Technical dependency", "Retained runtime identifier, upstream endpoint or compatibility test"
    if path.startswith("app/src/main/cpp/"):
        return "Technical dependency", "Retained native include or linkage name"
    return "UNCLASSIFIED", "Review before release"


def offsets(stream):
    # Carry enough bytes to find matches spanning chunk boundaries exactly once.
    tail, offset = b"", 0
    for block in iter(lambda: stream.read(1024 * 1024), b""):
        data = tail + block
        for match in NAME.finditer(data):
            if match.end() > len(tail):
                yield offset - len(tail) + match.start()
        offset += len(block)
        tail = data[-15:]


def audit(writer, specs, assets):
    unknown = 0
    seen = set()

    def report(path, location, value):
        nonlocal unknown
        category, disposition = classification(path, value)
        writer.writerow((path, location, category, disposition, value))
        unknown += category == "UNCLASSIFIED"

    def binary(path, stream):
        for offset in offsets(stream):
            report(path, str(offset), "byte offset (ASCII or UTF-16LE reference)")

    for folder, prefix, rev in specs:
        names = git("ls-tree", "-r", "--name-only", "-z", rev, cwd=folder).decode().split("\0")
        for name in names:
            if not name:
                continue
            path = prefix + name
            if path in seen or path.startswith(("docs/branding-audit", "tools/audit_branding.py")):
                continue  # The report and its generator describe the audited word by design.
            seen.add(path)
            if "winlator" in path.lower():
                report(path, "path", path)
            local = folder / name
            if not local.is_file():
                continue  # Gitlinks are inventoried separately.
            if local.suffix == ".tzst":
                if assets:
                    import zstandard
                    with local.open("rb") as source, zstandard.ZstdDecompressor().stream_reader(source) as stream:
                        with tarfile.open(fileobj=stream, mode="r|") as archive:
                            for entry in archive:
                                if NAME.search(entry.name.encode()):
                                    report(path + "!" + entry.name, "member path", "archive member")
                                if entry.isfile():
                                    with archive.extractfile(entry) as member:
                                        binary(path + "!" + entry.name, member)
                continue
            if local.suffix == ".zip" and assets:
                with zipfile.ZipFile(local) as archive:
                    for entry in archive.infolist():
                        if NAME.search(entry.filename.encode()):
                            report(path + "!" + entry.filename, "member path", "archive member")
                        if not entry.is_dir():
                            with archive.open(entry) as member:
                                binary(path + "!" + entry.filename, member)
                continue
            with local.open("rb") as source:
                header = source.read(8192)
                source.seek(0)
                if b"\0" in header:
                    if assets:
                        binary(path, source)
                else:
                    for no, line in enumerate(source, 1):
                        for match in NAME.finditer(line):
                            report(path, f"{no}:{match.start()+1}", line.decode("utf-8", "replace").rstrip())
    return unknown


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--assets", action="store_true")
    parser.add_argument("--check", action="store_true", help="Fail for any unclassified tracked reference")
    args = parser.parse_args()
    specs = [(ROOT, "", "HEAD")]
    for name in ("gladio", "vortek"):
        if (ROOT / name / ".git").exists():
            specs.append((ROOT / name, name + "/", "HEAD"))
        else:
            print(f"Skipped uninitialized submodule: {name}", file=sys.stderr)
    writer = csv.writer(sys.stdout, delimiter="\t", lineterminator="\n")
    writer.writerow(("path", "line:column or offset", "classification", "disposition", "context"))
    unknown = audit(writer, specs, args.assets)
    if args.check and unknown:
        raise SystemExit(f"{unknown} reference(s) need classification")


if __name__ == "__main__":
    main()
