#!/usr/bin/env python3
"""Compare the Android file-opening entry point with and without the new handler."""
import subprocess
import sys
import tempfile
import time
from pathlib import Path

from test_arm64_guest_about import PKG, OUT, adb, create_container, exit_guest, foreground_guest, screenshot, wait_for


def sample_pdf():
    data = bytearray(b"%PDF-1.4\n")
    offsets = []
    bodies = (b"<< /Type /Catalog /Pages 2 0 R >>",
              b"<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
              b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 200 200] /Resources << >> /Contents 4 0 R >>",
              b"<< /Length 0 >>\nstream\nendstream")
    for i, body in enumerate(bodies, 1):
        offsets.append(len(data))
        data += f"{i} 0 obj\n".encode() + body + b"\nendobj\n"
    xref = len(data)
    data += b"xref\n0 5\n0000000000 65535 f \n"
    for offset in offsets:
        data += f"{offset:010} 00000 n \n".encode()
    data += f"trailer\n<< /Size 5 /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n".encode()
    return data


def open_fixture(base, name, bytes_):
    target = f"{base}/{name}"
    remote = "/data/local/tmp/oblivion-document-fixture"
    with tempfile.TemporaryDirectory() as folder:
        fixture = Path(folder) / name
        fixture.write_bytes(bytes_)
        adb("push", str(fixture), remote)
    adb("shell", "run-as", PKG, "cp", remote, target)
    # Same extras as the Android browser. On the baseline the new document flag
    # is ignored, so it takes the original direct launch path.
    result = adb("shell", "am", "start", "-n", f"{PKG}/.XServerDisplayActivity", "--ei", "container_id", "1",
                 "--es", "exec_path", target, "--ez", "open_guest_document", "true").decode()
    if "Error" in result or "Exception" in result:
        raise RuntimeError(result)
    return target


def screen_contains(name, expected):
    pixels = screenshot(name)
    from PIL import Image
    from io import BytesIO
    with Image.open(BytesIO(pixels)) as im:
        enlarged = im.resize((im.width * 2, im.height * 2))
        buf = BytesIO()
        enlarged.save(buf, "PNG")
    text = subprocess.check_output(["tesseract", "stdin", "stdout", "--psm", "11"], input=buf.getvalue(),
                                   stderr=subprocess.DEVNULL, timeout=15).decode(errors="replace")
    (OUT / (name + ".txt")).write_text(text)
    return True if expected.casefold() in " ".join(text.casefold().split()) else None


def main():
    baseline = sys.argv[2] == "baseline"
    base = create_container()
    pdf = sample_pdf()
    target = open_fixture(base, "representative.pdf", pdf)
    if baseline:
        time.sleep(22)
        screenshot("baseline-pdf-result.png")
        if foreground_guest():
            print("::notice::Baseline: the representative PDF did not close the container within the observation window; Moto E13 crash not reproduced by this case.")
            exit_guest()
        else:
            print("::notice::Baseline: opening the representative PDF returned from the guest without an Android Exit action.")
    else:
        wait_for("the supported no-association warning in Android guest pixels",
                 lambda: screen_contains("android-entry-unsupported-pdf.png", "No Windows app is associated"), 75)
        assert foreground_guest(), "PDF handling closed the Android guest"
        print("::notice::Android entry: unsupported PDF showed a warning and kept the guest running.", flush=True)
        exit_guest()
        open_fixture(base, "representative.txt", b"OBLIVION DOCUMENT PROBE CONTENT\r\n")
        wait_for("the actual text document contents in the Windows app",
                 lambda: screen_contains("android-entry-opened-txt.png", "OBLIVION DOCUMENT PROBE CONTENT"), 75)
        assert foreground_guest(), "Opening the supported file closed the guest"
        print("::notice::Android entry: the associated Windows text application rendered the actual fixture contents.", flush=True)
        exit_guest()
    assert adb("exec-out", "run-as", PKG, "cat", target) == pdf, "PDF bytes changed"


try:
    main()
except Exception as error:
    print(f"::error::ARM64 Android file entry: {error}", flush=True)
    raise
finally:
    diagnostics = adb("exec-out", "run-as", PKG, "cat", "files/diagnostics/diagnostic.log")
    (OUT / "document-entry-diagnostics.log").write_bytes(diagnostics)
    for line in diagnostics.decode(errors="replace").splitlines()[-180:]:
        if any(word in line for word in ("Closing container:", "Guest launcher exited", "Wine session wait", "could not open")):
            print("::notice::" + line.replace("%", "%25"), flush=True)
