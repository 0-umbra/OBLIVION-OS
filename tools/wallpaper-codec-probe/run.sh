#!/usr/bin/env bash
# Use a disposable Android test host and an explicit local AVC fixture.
set -euo pipefail
: "${ANDROID_HOME:?Set ANDROID_HOME to an Android SDK with platform 35 and build tools 35.0.0}"
fixture="${1:?usage: run.sh <clip.mp4> [decoder]}"
decoder="${2:-c2.android.avc.decoder}"
[[ "$decoder" =~ ^[a-zA-Z0-9_.-]+$ ]] || { echo 'Invalid MediaCodec name' >&2; exit 2; }
platform="$ANDROID_HOME/platforms/android-35/android.jar"
work=$(mktemp -d)
remote="/data/local/tmp/oblivion-codec-probe-$$"
adb shell mkdir "$remote"
trap 'adb shell rm -rf "$remote" >/dev/null 2>&1 || true; rm -rf "$work"' EXIT
javac --release 8 -cp "$platform" -d "$work" "$(dirname "$0")/WallpaperCodecProbe.java"
"$ANDROID_HOME/build-tools/35.0.0/d8" --min-api 26 --lib "$platform" --output "$work" "$work/WallpaperCodecProbe.class"
adb push "$work/classes.dex" "$remote/classes.dex"
adb push "$fixture" "$remote/fixture.mp4"
adb shell "CLASSPATH=$remote/classes.dex app_process /system/bin WallpaperCodecProbe $remote/fixture.mp4 ${decoder}"
