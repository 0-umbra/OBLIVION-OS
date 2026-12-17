#!/usr/bin/env bash
# Captures the redesigned OBLIVION OS launcher screens on a booted emulator.
# Navigation taps resolve real view bounds via uiautomator (no hardcoded
# coordinates), so the shots track layout changes.
set -euo pipefail

PKG="com.oblivion.os"
OUT="screenshots"
mkdir -p "$OUT"

APK="$(ls app/build/outputs/apk/debug/*.apk)"
echo "Installing $APK"
adb install -r "$APK"

# Landscape explicitly (the activity also requests landscape itself).
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 1

# Resolve the center of a view by resource-id and tap it.
tap_id() {
  local id="$1"
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null
  adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null
  local center
  center="$(python3 - "$id" <<'PY'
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
    sys.exit('node not found: ' + rid)
PY
)"
  echo "tap $id -> $center"
  # shellcheck disable=SC2086
  adb shell input tap $center
  sleep 2
}

shot() {
  sleep 2
  adb exec-out screencap -p > "$OUT/$1"
  echo "captured $1"
}

echo "Launching $PKG"
adb shell am start -n "$PKG/.MainActivity"
sleep 8

# 1. Containers home: nav rail + list + selected-state launch card.
shot "01_containers_home.png"

# 2. Navigation transition to Shortcuts (rail active state changes).
tap_id "RailShortcuts"
shot "02_navigation_shortcuts.png"

# 3. Settings with the category rail (Mouse section).
tap_id "RailSettings"
shot "03_settings_mouse.png"

# 4. Wallpaper category: preview + choose/restore + dim.
tap_id "RailWallpaper"
shot "04_settings_wallpaper.png"

# 5. About dialog (product page + open-source licenses button).
tap_id "RailAbout"
shot "05_about.png"

# 6. Legal notices: upstream attribution + credits preserved.
tap_id "BTOpenLicenses"
shot "06_legal_notices.png"

echo "Done:"
ls -la "$OUT"
