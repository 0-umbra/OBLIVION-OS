#!/usr/bin/env bash
# Captures the redesigned OBLIVION OS launcher screens on a booted emulator.
# Navigation taps resolve real view bounds via uiautomator (no hardcoded
# coordinates), so the shots track layout changes.
set -euo pipefail
set -E
STEP="init"
trap 'echo "::error::capture_screenshots failed at step: ${STEP} (exit $?)"' ERR

PKG="com.oblivion.os"
OUT="screenshots"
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
  local dump_out
  dump_out="$(adb shell uiautomator dump /sdcard/ui.xml 2>&1 || true)"
  if ! adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1; then
    echo "::error::uiautomator pull failed for $id: ${dump_out//$'\n'/ | }"
    exit 1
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
    exit 1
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

STEP="shot_containers"; # 1. Containers home: nav rail + list + selected-state launch card.
shot "01_containers_home.png"

# 2. Navigation transition to Shortcuts (rail active state changes).
STEP="nav_shortcuts"; tap_id "RailShortcuts"
shot "02_navigation_shortcuts.png"

# 3. Settings with the category rail (Mouse section).
STEP="nav_settings"; tap_id "RailSettings"
shot "03_settings_mouse.png"

# 4. Wallpaper category: preview + choose/restore + dim.
STEP="nav_wallpaper"; tap_id "RailWallpaper"
shot "04_settings_wallpaper.png"

# 5. About dialog (product page + open-source licenses button).
STEP="nav_about"; tap_id "RailAbout"
shot "05_about.png"

# 6. Legal notices: upstream attribution + credits preserved.
STEP="open_legal"; tap_id "BTOpenLicenses"
shot "06_legal_notices.png"

echo "Done:"
ls -la "$OUT"
