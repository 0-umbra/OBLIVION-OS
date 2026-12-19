#!/usr/bin/env python3
"""Boot the disposable client with a single host uinput device and verify guest XInput."""
from collections import Counter
from contextlib import contextmanager
import os
from pathlib import Path
import re
import select
import subprocess
import sys
import time

from test_arm64_guest_about import OUT, PKG, adb, create_container, exit_guest, foreground_guest, screenshot, tap, ui_target, ui_tree, wait_for

NAME = "PR9 Review USB Gamepad"
WINEBUS = "files/rootfs/opt/wine/lib/wine/x86_64-unix/winebus.so"
WINEBUS_BEFORE = "aa3d963ec7a96ac30658dc84038f38ef2e801b819d726b085a09869e6696a827"
WINEBUS_AFTER = "9c6c45dafb79374eaaa684f85872297c620d436ad5842b8ee44da376e8cb08d6"


def installed_winebus():
    return adb("exec-out", "run-as", PKG, "sha256sum", WINEBUS).decode().split()[0]



def report_ready(process, expected):
    ready, _, _ = select.select([process.stdout], [], [], 8)
    assert ready, f"No reply from USB gamepad fixture: {expected!r}"
    actual = process.stdout.readline().strip()
    assert actual == expected, (expected, actual)


def kernel_node():
    for event in sorted(Path("/sys/class/input").glob("event*")):
        try:
            if (event / "device/name").read_text().strip() == NAME:
                major, minor = (event / "dev").read_text().strip().split(":")
                assert re.fullmatch(r"event\d+", event.name) and major.isdigit() and minor.isdigit()
                return event.name, major, minor
        except FileNotFoundError:
            continue
    return None


def prepare(proc, probe_apk):
    report_ready(proc, b"ready")
    event, major, minor = wait_for("host kernel node for the exact virtual gamepad name", kernel_node, 15)
    print(f"::notice::Linux uinput created {NAME} as {event} ({major}:{minor})", flush=True)
    env = dict(os.environ, ANDROID_SERIAL="127.0.0.1:5555")
    os.environ["ANDROID_SERIAL"] = env["ANDROID_SERIAL"]
    subprocess.run(["bash", ".github/scripts/prepare_arm64_android.sh"], check=True, env=env)
    remote, device_id = publish_node((event, major, minor))
    adb("install", "-g", probe_apk)
    return remote, device_id


def publish_node(host_node, previous_id=None):
    event, major, minor = host_node
    remote = "/dev/input/" + event
    # redroid does not create host uinput nodes at the Android EventHub path.
    # Capture the pre-publication state, including the actual reader service
    # credentials. Root getevent can read nodes that EventHub cannot open.
    discovery = adb("shell", "ls -ldZ /dev/input /dev/event* /dev/input/event* 2>&1; "
                    "getenforce; p=$(pidof system_server); "
                    "if [ -n \"$p\" ]; then grep -E '^(Uid|Gid|Groups):' /proc/$p/status; "
                    "cat /proc/$p/attr/current; fi; true")
    (OUT / "virtual-android-before.txt").write_bytes(discovery)
    (OUT / "virtual-android-before-input.txt").write_bytes(adb("shell", "dumpsys", "input"))
    (OUT / "virtual-android-ueventd.txt").write_bytes(adb("shell", "cat /system/etc/ueventd.rc"))
    if adb("shell", f"test -c {remote} && echo present || echo absent").strip() == b"absent":
        # Publish only this fixture's node. On this disposable permissive image
        # stage ownership/mode before EventHub sees its IN_CREATE notification.
        # Renaming an already published node does not emit IN_CREATE, and a
        # chown after mknod can race EventHub's initial O_RDWR open.
        enforcement = adb("shell", "getenforce").strip()
        assert enforcement in (b"Permissive", b"Disabled"), "Use standard HID discovery on enforcing Android"
        adb("shell", "mkdir", "-p", "/dev/input")
        stage = "/dev/pr9-review-" + event
        adb("shell", "mknod", "-m", "660", stage, "c", major, minor)
        try:
            adb("shell", "chown", "0:1004", stage)
            adb("shell", "ln", stage, remote)
        finally:
            adb("shell", "rm", stage)
        print(f"::notice::Published mode 0660 root:input fixture as {remote} with one create notification", flush=True)
    (OUT / "virtual-android-input-nodes.txt").write_bytes(adb("shell", "ls", "-lZ", "/dev/input"))
    try:
        caps = adb("shell", "getevent", "-lp", remote)
    except subprocess.CalledProcessError as error:
        reason = b"\n".join((error.output or b"", error.stderr or b"")).strip().decode(errors="replace")
        (OUT / "virtual-android-kernel-device.txt").write_text(reason + "\n")
        raise RuntimeError(f"Android cannot read {remote}: {reason or error}") from error
    (OUT / "virtual-android-kernel-device.txt").write_bytes(caps)
    assert NAME.encode() in caps, f"{remote} is not the named kernel fixture"
    def device():
        # The real service logs its assigned ID and Android source classes.
        # Do not depend on dumpsys indentation/section names across images.
        logs = adb("shell", "logcat", "-d", "-s", "EventHub", "InputReader", "InputDispatcher", "ueventd")
        (OUT / "virtual-android-discovery-log.txt").write_bytes(logs)
        lines = logs.decode(errors="replace").splitlines()
        added = next((line for line in reversed(lines) if "InputReader: Device added" in line and NAME in line), None)
        if added is None:
            return None
        match = re.search(r"Device added: id=(\d+),", added)
        assert match is not None and "GAMEPAD" in added and "JOYSTICK" in added, added
        device_id = int(match.group(1))
        return device_id if device_id != previous_id else None
    try:
        device_id = wait_for("Android InputReader enumeration of the known kernel gamepad", device, 35)
        print(f"::notice::Android InputReader assigned device ID {device_id} with GAMEPAD and JOYSTICK sources", flush=True)
    finally:
        report = adb("shell", "dumpsys", "input")
        (OUT / "virtual-android-input-reader.txt").write_bytes(report)
        lines = (OUT / "virtual-android-discovery-log.txt").read_text(errors="replace").splitlines()
        for row in lines:
            if remote in row or NAME in row:
                print(f"::notice::{row}", flush=True)
    return remote, device_id


@contextmanager
def observe_bridge():
    """Read only the known Windows bridge UDP port on the disposable container's loopback."""
    pid = subprocess.check_output(["docker", "inspect", "-f", "{{.State.Pid}}", "oblivion-android"], text=True).strip()
    assert pid.isdigit() and int(pid) > 1, pid
    path = OUT / "windows-bridge-loopback.txt"
    with path.open("wb") as log:
        capture = subprocess.Popen(["sudo", "-n", "nsenter", "--target", pid, "--net", "tcpdump",
                                    "-i", "lo", "-nn", "-l", "-x", "-s", "96", "-c", "500",
                                    "ip", "and", "udp", "and", "port", "7947"], stdout=log, stderr=subprocess.STDOUT)
        try:
            yield
        finally:
            capture.terminate()
            capture.wait(timeout=8)
            summarize_bridge(path)


def summarize_bridge(path):
    # IPv4 + UDP header precede the first bridge byte. Summarize metadata
    # only; the artifact keeps a capped capture for further diagnosis.
    counts = Counter()
    devices = Counter()
    identities = set()
    states = []
    packets = re.split(r"(?m)(?=^\d{2}:\d{2}:\d{2}\.)", path.read_text(errors="replace"))
    for packet in packets:
        raw = b"".join(bytes.fromhex(row) for row in re.findall(r"(?m)^\s+0x[0-9a-f]+:\s+([0-9a-f ]+)$", packet))
        offset = ((raw[0] & 15) * 4) if raw else 0
        if offset < 20 or len(raw) < offset + 9:
            continue
        source = int.from_bytes(raw[offset:offset+2], "big")
        code = raw[offset+8]
        if code not in (1, 8, 9):
            continue
        direction = "Android->Wine" if source == 7947 else "Wine->Android"
        counts[direction, code] += 1
        if direction == "Android->Wine" and code == 8 and len(raw) > offset + 9:
            data = raw[offset+9:]
            devices[data[0]] += 1
            if len(data) >= 9 and data[0] == 1:
                vid = int.from_bytes(data[4:6], "little")
                pid = int.from_bytes(data[6:8], "little")
                name = data[9:9+data[8]].decode(errors="replace")
                identities.add((vid, pid, data[1], data[2], data[3], name))
        if direction == "Android->Wine" and code == 9 and len(raw) >= offset + 17:
            data = raw[offset+9:]
            buttons = int.from_bytes(data[1:3], "little")
            x = int.from_bytes(data[4:6], "little", signed=True)
            y = int.from_bytes(data[6:8], "little", signed=True)
            state = f"slot={data[0]} buttons=0x{buttons:04x} lx={x} ly={y}"
            if not states or states[-1] != state:
                states.append(state)
    print(f"::notice::Loopback bridge INIT/GET_GAMEPAD/GET_GAMEPAD_STATE counts: {dict(counts)}; slot-0 presence bytes: {dict(devices)}", flush=True)
    for vid, pid, buttons, axis_mode, vibration, name in sorted(identities):
        print(f"::notice::Bridge slot 0 identity={vid:04x}:{pid:04x} buttons={buttons} axisMode={axis_mode} vibration={vibration} name={name}", flush=True)
    for state in states[:16]:
        print(f"::notice::Android emitted Wine bridge state: {state}", flush=True)


def launch_probe(drive, path):
    windows = drive + "/windows"
    target = windows + "/pr9-gamepad-probe.exe"
    adb("push", path, "/data/local/tmp/pr9-gamepad-probe.exe")
    adb("shell", "run-as", PKG, "cp", "/data/local/tmp/pr9-gamepad-probe.exe", target)
    launch = adb("shell", "am", "start", "-n", f"{PKG}/.XServerDisplayActivity", "--ei", "container_id", "1", "--es", "exec_path", target)
    print(launch.decode(errors="replace").strip(), flush=True)
    assert b"Error" not in launch and b"Exception" not in launch, launch
    wait_for("Wine probe's guest Activity", foreground_guest, 65)
    return windows


def guest_report(windows, name):
    content = adb("exec-out", "run-as", PKG, "cat", f"{windows}/{name}")
    (OUT / name).write_bytes(content)
    return content.decode(errors="replace")


def verify_guest_drive(apk, path):
    os.environ["ANDROID_SERIAL"] = "127.0.0.1:5555"
    subprocess.run(["bash", ".github/scripts/prepare_arm64_android.sh"], check=True)
    adb("install", "-g", apk)
    drive = create_container()
    subprocess.run([sys.executable, ".github/scripts/test_launcher_wallpaper.py", str(OUT), "--drive-save-only"], check=True)
    local = OUT / "pr9-drive-sentinel.txt"
    local.write_bytes(b"OBLIVION PR9 UI-saved F drive\n")
    adb("push", str(local), "/data/local/tmp/pr9-drive-sentinel.txt")
    adb("shell", "run-as", PKG, "cp", "/data/local/tmp/pr9-drive-sentinel.txt", f"{drive}/{local.name}")
    windows = launch_probe(drive, path)
    def read_drive():
        # adb exec-out can report the remote cat failure as ordinary stdout.
        # Only a record written by the Win32 process is a terminal result.
        report = guest_report(windows, "pr9-guest-drive.txt").strip()
        return report if report.startswith(("PASS F:", "FAIL F:", "NO F:")) else None
    proof = wait_for("Win32 process to read the UI-saved F: sentinel", read_drive, 100)
    print(f"::notice::Windows drive result: {proof}", flush=True)
    assert proof == "PASS F: guest read exact sentinel", proof
    dosdevices = drive.rsplit("/", 1)[0] + "/dosdevices/f:"
    link = adb("shell", "run-as", PKG, "readlink", dosdevices)
    (OUT / "guest-saved-drive-link.txt").write_bytes(link)
    screenshot("windows-drive-saved.png")
    try:
        (OUT / "android-document-providers.txt").write_bytes(adb("shell", "dumpsys", "package", "providers"))
    except subprocess.SubprocessError as error:
        print(f"::warning::Could not collect optional Android provider inventory: {error}", flush=True)
    exit_guest()


def set_xbox_bridge_model():
    def pick(label, resource=None, text=None):
        tap(wait_for(label, lambda: ui_target(f"{PKG}:id/{resource}" if resource else None, text)))
    pick("Launcher settings and navigation", "LauncherSettings")
    pick("Settings destination", "RailSettings")
    pick("Controllers rail", "RailControllers")
    pick("gamepad model chooser", "SGamepadModel")
    pick("existing Xbox 360 controller option", text="Xbox 360 For Windows")
    pick("save existing controller settings", "BTConfirm")
    wait_for("container list after saving gamepad model", lambda: ui_target(f"{PKG}:id/BTSelectedLaunch"))
    prefs = adb("exec-out", "run-as", PKG, "cat", f"shared_prefs/{PKG}_preferences.xml")
    assert b'name="gamepad_model">VID_045E&amp;PID_028E</string>' in prefs, "Xbox 360 bridge model was not saved"
    print("::notice::Saved the existing Xbox 360 model via Settings; the host fixture remains FACE:0009", flush=True)


def open_fixture(mode):
    extra = [mode] if mode in ("xbox-id", "high-pid") else []
    return subprocess.Popen(["sudo", "-n", sys.argv[2], *extra], stdin=subprocess.PIPE, stdout=subprocess.PIPE)


def stop_fixture(proc):
    if proc.poll() is not None:
        assert proc.returncode == 0, proc.returncode
        return
    proc.stdin.write(b"q\n")
    proc.stdin.flush()
    assert proc.wait(timeout=8) == 0, proc.returncode


def verify_player_hotplug(fixture, remote, device_id):
    def pick(resource):
        tap(wait_for(resource, lambda: ui_target(f"{PKG}:id/{resource}")))

    def status(text):
        wait_for(text, lambda: ui_target(f"{PKG}:id/TVControllerConnection", text), 25)

    def player_one():
        for n in ui_tree().iter("node"):
            if n.get("content-desc") == "Player #1" and n.get("clickable") == "true":
                x, y, right, bottom = map(int, re.findall(r"\d+", n.get("bounds")))
                if x < right and y < bottom:
                    return (x + right) // 2, (y + bottom) // 2
        return None

    pick("LauncherSettings")
    pick("RailSettings")
    pick("RailControllers")
    tap(wait_for("Player #1 controller config", player_one))
    pick("RBExternalController")
    status("External controllers available")
    pick("SSource")
    tap(wait_for("select the synthetic controller in the player draft", lambda: ui_target(text=NAME)))
    status("Selected controller connected")
    screenshot("android-player-controller-connected.png")
    stop_fixture(fixture)
    adb("shell", "rm", "-f", remote)
    status("Selected controller disconnected")
    assert ui_target(text=NAME) is not None, "unplug replaced the player's draft selection"
    screenshot("android-player-controller-disconnected.png")
    reconnected = open_fixture("generic")
    try:
        report_ready(reconnected, b"ready")
        node = wait_for("fixture republished while player dialog is open", kernel_node)
        _, reopened_id = publish_node(node, previous_id=device_id)
        status("Selected controller connected")
        assert ui_target(text=NAME) is not None, "replug replaced the player's draft selection"
        screenshot("android-player-controller-reconnected.png")
        pick("BTCancel")
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        prefs = adb("exec-out", "run-as", PKG, "cat", f"shared_prefs/{PKG}_preferences.xml")
        assert b'name="gamepad_player0"' not in prefs and b'name="gamepad_model"' not in prefs
        print(f"::notice::Android player dialog hotplug passed ({device_id} -> {reopened_id}); unsaved selection preserved", flush=True)
    finally:
        stop_fixture(reconnected)


def observed_dinput(report):
    stages = []
    phase = 0
    for row in report.splitlines():
        m = re.match(r"DINPUT STATE x=(-?\d+) y=(-?\d+) buttons=0x([0-9a-f]+)", row)
        if not m:
            continue
        x, y, buttons = int(m[1]), int(m[2]), int(m[3], 16)
        center = abs(x) < 3000 and abs(y) < 3000
        conditions = (buttons == 1 and center, buttons == 0 and center,
                      buttons == 0 and x > 16000 and abs(y) < 3000, buttons == 0 and center,
                      buttons == 0 and abs(x) < 3000 and y < -16000, buttons == 0 and center)
        if conditions[phase]:
            stages.append(row)
            phase += 1
            if phase == len(conditions):
                return stages
    return None


def probe(proc, path, remote, device_id, mode):
    drive = create_container()
    if mode == "xbox-model":
        set_xbox_bridge_model()
    else:
        prefs = adb("exec-out", "run-as", PKG, "cat", f"shared_prefs/{PKG}_preferences.xml")
        assert b'name="gamepad_model"' not in prefs, "expected the default identity (no override)"
    before = installed_winebus()
    assert before == WINEBUS_BEFORE, before
    windows = launch_probe(drive, path)
    expected_id = {"generic": (0xface, 9), "high-pid": (0x1a2b, 0xbeef),
                   "xbox-id": (0x045e, 0x028e), "xbox-model": (0x045e, 0x028e)}[mode]
    pnp = f"WINEBUS\\VID_{expected_id[0]:04X}&PID_{expected_id[1]:04X}\\"
    product_guid = expected_id[1] << 16 | expected_id[0]

    def read_stack():
        return guest_report(windows, "pr9-wine-input-stack.txt")

    def mark(phrase, timeout=22, after=""):
        def read():
            report = guest_report(windows, "pr9-gamepad-probe.txt")
            (OUT / "windows-xinput-probe.txt").write_text(report)
            if "FAIL" in report:
                raise AssertionError(report)
            match = report.partition(after)[2] if after else report
            return report if phrase in match else None
        return wait_for(f"Windows XInput event {phrase}", read, timeout)

    def send(key, fixture=proc):
        fixture.stdin.write((key + "\n").encode())
        fixture.stdin.flush()
        report_ready(fixture, f"sent {key}".encode())

    guest_exited = False
    with (OUT / "android-gamepad-events.txt").open("wb") as log:
        capture = subprocess.Popen(["adb", "shell", "-tt", "getevent", "-lt", remote], stdout=log, stderr=subprocess.STDOUT)
        try:
            try:
                mark("START Win32", 100)
                mark("DLL xinput", 95)
                mark("WINDOW Win32", 45)
                mark("READY slot=", 95)
            except (RuntimeError, AssertionError):
                report = OUT / "windows-xinput-probe.txt"
                if report.is_file():
                    for line in report.read_text().splitlines()[-12:]:
                        print(f"::notice::Guest probe: {line}", flush=True)
                else:
                    print("::notice::No Windows probe report was found", flush=True)
                # Capture Android's real routing independently from guest slot
                # negotiation. These events cannot make the guest test pass.
                # Give DirectInput a fresh sequence too; its result must not
                # satisfy the independent XInput acceptance requirement.
                for key in ("a", "r", "u"):
                    send(key)
                    time.sleep(.35)
                raise
            after = installed_winebus()
            assert after == WINEBUS_AFTER, after
            (OUT / "bundled-winebus-sha256.txt").write_text(f"before={before}\nafter={after}\n")
            print(f"::notice::Bundled Wine bus updated in place: {after}", flush=True)
            screenshot("windows-gamepad-ready.png")
            def interfaces_ready(start=0):
                stack = read_stack()[start:]
                return (any(pnp in line and "service=xinput" in line for line in stack.splitlines()) and
                        f"productGuidData1={product_guid:08x}" in stack and
                        "WINEXINPUT SUMMARY present=1 described=1 controllers=1" in stack) or None

            def verify_events(fixture, after="", stack_start=0):
                for key, expected in (("a", "A_UP"), ("r", "RIGHT_CENTER"), ("u", "UP_CENTER")):
                    send(key, fixture)
                    mark("PASS " + expected, after=after)
                result = mark("PASS HOTPLUG COMPLETE" if after else "PASS COMPLETE", after=after)
                for line in (result.partition(after)[2] if after else result).splitlines():
                    if line.startswith("PASS "):
                        print(f"::notice::Guest XInput {line}", flush=True)
                dinput = wait_for("DirectInput A down/up, right/center and up/center",
                                  lambda: observed_dinput(read_stack()[stack_start:]), 12)
                for line in dinput:
                    print(f"::notice::Guest DirectInput {line}", flush=True)

            wait_for(f"correct PnP identity and DirectInput device {pnp}", interfaces_ready, 25)
            print(f"::notice::Registered {pnp} through Wine xinput and DirectInput product {product_guid:08x}", flush=True)
            verify_events(proc)
            screenshot("windows-gamepad-complete.png")
            if mode in ("generic", "xbox-id"):
                removed_at = len(read_stack())
                stop_fixture(proc)
                adb("shell", "rm", "-f", remote)
                mark("DISCONNECTED slot=", 30)
                wait_for("no attached DirectInput controllers after removal",
                         lambda: ("DINPUT SUMMARY controllers=0 hr=00000000" in read_stack()[removed_at:]) or None, 25)
                screenshot("windows-gamepad-unplugged.png")
                start = len(read_stack())
                replacement = open_fixture(mode)
                try:
                    report_ready(replacement, b"ready")
                    new_node = wait_for("reconnected uinput kernel node", kernel_node, 15)
                    new_remote, new_id = publish_node(new_node, previous_id=device_id)
                    assert new_id != device_id, (device_id, new_id)
                    mark("RECONNECTED slot=", 30)
                    wait_for("reconnected PnP and DirectInput with the same VID/PID", lambda: interfaces_ready(start), 25)
                    verify_events(replacement, "RECONNECTED slot=", start)
                    screenshot("windows-gamepad-reconnected.png")
                    print(f"::notice::Hotplug passed in the same Windows process: Android input {device_id} -> {new_id}", flush=True)
                    if mode == "generic":
                        exit_guest()
                        guest_exited = True
                        verify_player_hotplug(replacement, new_remote, new_id)
                finally:
                    stop_fixture(replacement)
        finally:
            capture.terminate()
            capture.wait(timeout=6)
            for name in ("pr9-gamepad-probe.txt", "pr9-wine-input-stack.txt"):
                try:
                    evidence = guest_report(windows, name)
                    lines = list(dict.fromkeys(line for line in evidence.splitlines() if " PATH " not in line))
                    for line in lines[:42]:
                        print(f"::notice::{name}: {line}", flush=True)
                except subprocess.SubprocessError:
                    print(f"::notice::Guest did not produce {name}", flush=True)
            try:
                dispatch = adb("shell", "dumpsys", "input")
                (OUT / "android-gamepad-dispatch.txt").write_bytes(dispatch)
                (OUT / "windows-probe-android-startup.txt").write_bytes(adb("shell", "logcat", "-d", "-s", "OBLIVION-Startup", "AndroidRuntime"))
                for row in dispatch.decode(errors="replace").splitlines():
                    if ("KeyEvent(" in row and ("BUTTON_A" in row or "keyCode=96" in row)) or ("MotionEvent(" in row and re.search(r"source=0x0*1000010\b", row, flags=re.I)):
                        print(f"::notice::Android input dispatch: {row.strip()}", flush=True)
                screenshot("windows-gamepad-last-state.png")
            except (subprocess.SubprocessError, OSError) as error:
                print(f"::warning::Could not collect final input diagnostics: {error}", flush=True)
    kernel = (OUT / "android-gamepad-events.txt").read_text()
    assert any(label in kernel for label in ("BTN_SOUTH", "BTN_A", "BTN_GAMEPAD")) and "ABS_X" in kernel and "ABS_Y" in kernel, kernel
    if not guest_exited:
        exit_guest()
    print("::notice::Verified Android's virtual gamepad and guest XInput A/down-up, right/center, up/center", flush=True)


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    mode = sys.argv[5] if len(sys.argv) > 5 else "generic"
    if mode == "drive":
        try:
            verify_guest_drive(sys.argv[3], sys.argv[4])
        except Exception as error:
            detail = getattr(error, "stderr", b"") or b""
            if isinstance(detail, bytes): detail = detail.decode(errors="replace").strip()
            line = f"{type(error).__name__}: {error} {detail}".splitlines()[0]
            print(f"::error::Native drive verification stopped: {line}", flush=True)
            raise
        return
    assert mode in ("generic", "high-pid", "xbox-id", "xbox-model"), mode
    process = open_fixture(mode)
    try:
        remote, device_id = prepare(process, sys.argv[3])
        with observe_bridge():
            probe(process, sys.argv[4], remote, device_id, mode)
    except Exception as error:
        line = str(error).splitlines()[0] if str(error) else type(error).__name__
        print(f"::error::Guest gamepad verification stopped: {line}", flush=True)
        raise
    finally:
        try:
            stop_fixture(process)
        except (BrokenPipeError, subprocess.TimeoutExpired):
            process.terminate()
            process.wait(timeout=8)


if __name__ == "__main__":
    main()
