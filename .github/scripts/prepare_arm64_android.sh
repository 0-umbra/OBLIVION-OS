#!/usr/bin/env bash
set -euo pipefail
test "$(uname -m)" = aarch64
sudo apt-get update -qq
sudo apt-get install -y --no-install-recommends adb tesseract-ocr
python3 -m pip install --user Pillow
if ! grep -qw binder /proc/filesystems; then sudo modprobe binder_linux devices=binder,hwbinder,vndbinder; fi
grep -qw binder /proc/filesystems
mkdir -p "$RUNNER_TEMP/arm64-evidence"
# Keep adb on loopback. This is a fresh Android instance with no host data mounts.
image=redroid/redroid@sha256:5a42a569ee1d7c71796c0385e906cbaa4c3e0a162a56d9f26b29bdb1befac13b
# Session-deck verification also checks the requested Android API on the guest.
if [ "${OBLIVION_ANDROID13:-0}" = 1 ]; then image=redroid/redroid:13.0.0-latest; fi
docker pull --platform linux/arm64 "$image"
image_id=$(docker image inspect --format '{{index .RepoDigests 0}}' "$image")
echo "::notice::Native ARM64 Android image: $image_id"
printf 'Android image: %s\nHost architecture: %s\n' "$image_id" "$(uname -m)" | tee "$RUNNER_TEMP/arm64-evidence/host.txt"
docker run -d --name oblivion-android --privileged --platform linux/arm64 \
  -p 127.0.0.1:5555:5555 "$image_id" androidboot.use_memfd=1 \
  androidboot.redroid_width=720 androidboot.redroid_height=1280 androidboot.redroid_dpi=240 \
  androidboot.redroid_gpu_mode=guest
export ANDROID_SERIAL=127.0.0.1:5555
echo "ANDROID_SERIAL=$ANDROID_SERIAL" >> "$GITHUB_ENV"
for attempt in $(seq 1 60); do
  adb connect "$ANDROID_SERIAL" || true
  if [ "$(timeout 5 adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; then break; fi
  if [ "$(docker inspect -f '{{.State.Running}}' oblivion-android)" != true ]; then break; fi
  sleep 2
done
if [ "$(timeout 5 adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" != 1 ]; then
  echo '::error::Native ARM64 Android did not boot; the File Manager dialog was not tested.'
  exit 1
fi
test "$(adb shell getprop ro.product.cpu.abi | tr -d '\r')" = arm64-v8a
sdk=$(adb shell getprop ro.build.version.sdk | tr -d '\r')
echo "::notice::Android SDK $sdk on native ARM64"
printf 'Android SDK: %s\n' "$sdk" >> "$RUNNER_TEMP/arm64-evidence/host.txt"
if [ "${OBLIVION_ANDROID13:-0}" = 1 ]; then test "$sdk" = 33; fi
# Root adb is scoped to this fresh, loopback-only Android host. It
# permits the harness to launch the private guest activity without
# exporting that production activity or changing the signed APK.
adb root
for attempt in $(seq 1 15); do
  adb connect "$ANDROID_SERIAL" || true
  if [ "$(timeout 3 adb shell id -u 2>/dev/null | tr -d '\r')" = 0 ]; then break; fi
  sleep 1
done
test "$(timeout 5 adb shell id -u | tr -d '\r')" = 0
