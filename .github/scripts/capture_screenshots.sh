#!/usr/bin/env bash
# Captures the redesigned OBLIVION OS launcher screens on a booted emulator.
# Navigation taps resolve real view bounds via uiautomator (no hardcoded
# coordinates), so the shots track layout changes.
set -euo pipefail
set -E
STEP="init"
on_error() {
  local code="$1"
  trap - ERR
  echo "::error::capture_screenshots failed at step: ${STEP} (exit ${code})"
  adb logcat -b crash -d -t 35 2>/dev/null | while IFS= read -r line; do
    echo "::error::logcat: ${line//%/%25}"
  done || true
  exit "$code"
}
trap 'on_error "$?"' ERR

PKG="com.oblivion.os"
OUT="${RUNNER_TEMP:-/tmp}/oblivion-ui-captures"
mkdir -p "$OUT"

APK="$(ls app/build/outputs/apk/debug/*.apk)"
STEP="wait-boot"; echo "Waiting for boot + package manager"
adb wait-for-device
for i in $(seq 1 30); do
  boot="$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)"
  [ "$boot" = "1" ] && break
  sleep 2
done
echo "boot_completed=$boot"
adb shell pm wait-for-handler 2>/dev/null || true

# Reference-sized viewport: 1600x720 at 320dpi -> 800x360dp so both rails
# fit and screenshots line up with the 1600x720 reference captures.
adb shell wm size 1600x720 >/dev/null
adb shell wm density 320 >/dev/null
sleep 2

STEP="install"; echo "Installing $APK ($(du -h "$APK" | cut -f1))"
echo "device storage: $(adb shell df /data | tail -1)"
# Push + pm install: streamed adb install hides the real failure reason.
install_ok=0
install_out=""
for i in 1 2 3; do
  adb push "$APK" /data/local/tmp/ui.apk >/dev/null 2>&1 || true
  if install_out="$(adb shell pm install -r /data/local/tmp/ui.apk 2>&1)"; then
    install_ok=1
    echo "$install_out"
    break
  fi
  echo "install attempt $i failed: $install_out"
  sleep 5
done
adb shell rm -f /data/local/tmp/ui.apk >/dev/null 2>&1 || true
if [ "$install_ok" != "1" ]; then
  echo "::error::pm install failed: ${install_out}"
  echo "::error::adb devices: $(adb devices | tr '\n' ' ')"
  exit 1
fi
STEP="verify-install"
adb shell pm list packages | grep -q "package:$PKG" || { echo "::error::package $PKG not installed"; exit 1; }

# Landscape explicitly (the activity also requests landscape itself).
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 1

# Resolve the center of a view by resource-id and tap it.
tap_id() {
  local id="$1"
  case "$id" in
    RailContainers|RailShortcuts|RailInputControls|RailSettings|RailDiagnostics|RailAbout)
      if ! adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 ||
        ! adb exec-out cat /sdcard/ui.xml | grep -q "com.oblivion.os:id/$id"; then
        tap_id LauncherSettings
      fi ;;
  esac
  local dump_out
  dump_out="$(adb shell uiautomator dump /sdcard/ui.xml 2>&1 || true)"
  if ! adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1; then
    echo "::error::uiautomator pull failed for $id: ${dump_out//$'\n'/ | }"
    on_error 1
  fi
  local center
  local pyerr="/tmp/taperr-$id.txt"
  if ! center="$(python3 - "$id" 2>"$pyerr" <<'PY'
import re, sys
xml = open('/tmp/ui.xml', encoding='utf-8', errors='ignore').read()
rid = 'com.oblivion.os:id/' + sys.argv[1]
for node in re.findall(r'<node[^>]*>', xml):
    if 'resource-id="%s"' % rid in node:
        m = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node)
        if m:
            x = (int(m.group(1)) + int(m.group(3))) // 2
            y = (int(m.group(2)) + int(m.group(4))) // 2
            print('%d %d' % (x, y))
            break
else:
    ids = sorted(set(re.findall(r'resource-id="([^"]+)"', xml)))
    sys.stderr.write('node not found: ' + rid + ' | present: ' + ', '.join(ids) + '\n')
    sys.exit(1)
PY
)"; then
    echo "::error::tap_id $id failed: $(cat "$pyerr")"
    echo "::error::dump said: ${dump_out//$'\n'/ | }"
    on_error 1
  fi
  echo "tap $id -> $center"
  # shellcheck disable=SC2086
  adb shell input tap $center
  sleep 2
}

# Grants whatever runtime permission the launcher requests on startup so the
# real UI is visible (the permissioncontroller dialog covers everything).
dismiss_permission_dialogs() {
  local round center msg
  for round in 1 2 3 4 5; do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true
    adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1 || true
    if ! center="$(python3 - <<'PY'
import re, sys
try:
    xml = open('/tmp/ui.xml', encoding='utf-8', errors='ignore').read()
except Exception:
    sys.exit(1)
for node in re.findall(r'<node[^>]*>', xml):
    if 'permission_allow_button' in node:
        m = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node)
        if m:
            print('%d %d' % ((int(m.group(1)) + int(m.group(3))) // 2,
                             (int(m.group(2)) + int(m.group(4))) // 2))
            sys.exit(0)
sys.exit(1)
PY
)"; then
      break
    fi
    msg="$(python3 - <<'PY'
import re, sys
try:
    xml = open('/tmp/ui.xml', encoding='utf-8', errors='ignore').read()
except Exception:
    sys.exit(0)
m = re.search(r'resource-id="[^"]*permission_message[^"]*"[^>]*text="([^"]*)"', xml)
if not m:
    m = re.search(r'text="([^"]*)"[^>]*resource-id="[^"]*permission_message', xml)
print(m.group(1) if m else 'unknown permission')
PY
)"
    echo "::notice::permission dialog round $round: $msg -> tapping allow at $center"
    # shellcheck disable=SC2086
    adb shell input tap $center
    sleep 2
  done
}

shot() {
  sleep 2
  adb exec-out screencap -p > "$OUT/$1"
  echo "captured $1"
}

STEP="launch"; echo "Launching $PKG"
adb shell am start -n "$PKG/.MainActivity"
sleep 8
STEP="verify-running"
pid="$(adb shell pidof "$PKG" 2>/dev/null | tr -d '\r' || true)"
if [ -z "$pid" ]; then
  echo "::error::app process not running after launch (crashed on startup)"
  adb logcat -d -t 200 2>/dev/null | grep -E "FATAL|AndroidRuntime|UnsatisfiedLink|oblivion" | tail -20 | while IFS= read -r line; do
    echo "::error::logcat: ${line//%/%25}"
  done
  exit 1
fi
echo "app running with pid $pid"
STEP="permissions"
dismiss_permission_dialogs

# First launch on a fresh device installs the system/rootfs files behind a
# progress dialog; wait for it to finish before capturing anything.
STEP="wait-system-install"
install_done=0
for i in $(seq 1 60); do
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true
  adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1 || true
  if [ ! -f "$OUT/22_install_system_progress.png" ] && grep -Fq 'Installing System' /tmp/ui.xml; then
    adb exec-out screencap -p > "$OUT/22_install_system_progress.png"
  fi
  if python3 - <<'PY'
import sys
try:
    xml = open('/tmp/ui.xml', encoding='utf-8', errors='ignore').read()
except Exception:
    sys.exit(1)
if 'Installing System' in xml:
    sys.exit(1)          # still installing
sys.exit(0 if 'com.oblivion.os:id/BTEmptyCreate' in xml else 1)
PY
  then
    install_done=1
    break
  fi
  # The install dialog can swallow the permission prompt; keep granting.
  dismiss_permission_dialogs
  sleep 5
done
if [ "$install_done" != "1" ]; then
  echo "::error::system install did not finish within 300s"
  exit 1
fi
echo "system install complete"
sleep 3

STEP="shot_empty"; shot "00_empty_workspace.png"

# Seed the first launcher row on this disposable emulator. The editor test
# creates and edits real prefixes using the x86_64 registry/GPU JNI bridge;
# it never runs those prefixes or launches an ARM64 guest.
STEP="seed_container_fixture"
adb shell am force-stop "$PKG"
adb shell run-as "$PKG" mkdir -p files/rootfs/home/xuser-1/.wine/drive_c/users/xuser/Desktop
adb shell -T "run-as $PKG sh -c 'cat > files/rootfs/home/xuser-1/.container'" <<'JSON'
{"id":1,"name":"Container-1","screenSize":"1280x720"}
JSON
adb shell am start -n "$PKG/.MainActivity"
# A cold seeded process can still be building its first layout after am start.
ready=0
for _ in $(seq 1 10); do
  if adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 &&
     adb shell cat /sdcard/ui.xml | grep -F 'com.oblivion.os:id/BTSelectedLaunch' >/dev/null; then
    ready=1
    break
  fi
  sleep 1
done
if [ "$ready" != 1 ]; then
  shot "seed-fixture-failure.png"
  adb shell cat /sdcard/ui.xml > "$OUT/seed-fixture.xml" || true
  exit 1
fi
pid="$(adb shell pidof "$PKG" | tr -d '\r')"
case "${1:-launcher}" in
  drive)
    STEP="drive_dialogs_review"
    python3 .github/scripts/test_launcher_wallpaper.py "$OUT" --drive-review
    exit 0 ;;
  editor)
    STEP="container_editor_integration"
    python3 .github/scripts/test_launcher_wallpaper.py "$OUT" --editor-only
    exit 0 ;;
  recovery)
    STEP="wallpaper_memory_recovery"
    python3 .github/scripts/test_launcher_wallpaper.py "$OUT" --memory-recovery
    exit 0 ;;
  quality)
    STEP="detailed_wallpaper_measurements"
    python3 .github/scripts/test_launcher_wallpaper.py "$OUT" --detail-quality
    exit 0 ;;
  details)
    STEP="visual_detail_acceptance"
    python3 .github/scripts/test_launcher_wallpaper.py "$OUT" --visual-details
    exit 0 ;;
  visual)
    STEP="extended_visual_review"
    python3 .github/scripts/test_launcher_wallpaper.py "$OUT" --visual-review
    exit 0 ;;
esac
STEP="shot_containers"; shot "01_containers_home.png"

STEP="container_picker"; tap_id "BTWorkspacePicker"
shot "13_container_picker.png"
STEP="container_menu"; tap_id "BTMenu"
shot "14_container_context.png"
adb shell input keyevent KEYCODE_BACK
adb shell input keyevent KEYCODE_BACK
STEP="nav_shortcuts"; tap_id "RailShortcuts"
shot "02_navigation_shortcuts.png"
STEP="nav_controls"; tap_id "RailInputControls"
shot "15_input_profiles.png"
STEP="nav_settings"; tap_id "RailSettings"
shot "03_settings_mouse.png"
for rail in Controllers Sound System Advanced; do
  STEP="settings_$rail"; tap_id "Rail$rail"
  shot "16_settings_$rail.png"
done
STEP="nav_wallpaper"; tap_id "RailWallpaper"
shot "04_settings_wallpaper.png"
STEP="wallpaper_preview"; tap_id "BTWallpaperPreview"
tap_id "BTDialogBack"

# About -> Legal -> Back -> About -> Back must leave the same Wallpaper panel.
STEP="nav_about"; tap_id "RailAbout"
shot "05_about.png"
STEP="open_legal"; tap_id "BTOpenLicenses"
shot "06_legal_notices.png"
tap_id "BTDialogBack"
tap_id "BTDialogBack"
STEP="back_to_wallpaper"; tap_id "BTWallpaperPreview"
tap_id "BTDialogBack"

STEP="nav_diagnostics"; tap_id "RailDiagnostics"
shot "07_diagnostics.png"
tap_id "BTDialogBack"
STEP="back_again"; tap_id "BTWallpaperPreview"
tap_id "BTDialogBack"

# Exercise another landscape viewport and a system cutout overlay when present.
STEP="narrow_landscape"; adb shell wm size 1280x640
sleep 3
cutout=com.android.internal.display.cutout.emulation.tall
if adb shell cmd overlay list | grep -q "$cutout"; then
  adb shell cmd overlay enable "$cutout"
  sleep 3
fi
tap_id "RailContainers"
shot "08_landscape_cutout.png"
STEP="cutout_about_visibility"
tap_id LauncherSettings
shot "launcher-navigation.png"
python3 - <<'PY_CHECK'
import subprocess
import xml.etree.ElementTree as ET
import re
subprocess.run(['adb','shell','uiautomator','dump','/sdcard/ui.xml'], check=True, capture_output=True)
root = ET.fromstring(subprocess.check_output(['adb','exec-out','cat','/sdcard/ui.xml']))
entries = {n.get('resource-id','').rsplit('/',1)[-1]: n for n in root.iter('node')}
for name in ('RailContainers','RailShortcuts','RailInputControls','RailSettings','RailDiagnostics','RailAbout'):
    x1,y1,x2,y2 = map(int,re.findall(r'\d+',entries[name].get('bounds')))
    assert min(x2-x1,y2-y1) >= 94, (name, (x1,y1,x2,y2)) # 48dp at 320dpi, with rounding tolerance.
PY_CHECK
tap_id "RailAbout"
shot "21_about_narrow_cutout.png"
tap_id "BTDialogBack"

adb shell cmd overlay disable "$cutout" >/dev/null 2>&1 || true
STEP="no_launcher_crash"
[ "$(adb shell pidof "$PKG" | tr -d '\r')" = "$pid" ]
if adb logcat -b crash -d | grep -F "Process: $PKG,"; then
  echo "::error::App crash captured by Android"
  exit 1
fi
# Run real launcher-only media tests after the existing same-PID checks.
STEP="wallpaper_document_integration"
if ! command -v ffprobe >/dev/null; then
  sudo apt-get update -qq
  sudo apt-get install -y --no-install-recommends ffmpeg
fi
python3 .github/scripts/test_launcher_wallpaper.py "$OUT"
echo "Done:"
ls -la "$OUT"
