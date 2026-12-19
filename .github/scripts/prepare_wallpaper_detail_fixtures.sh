#!/usr/bin/env bash
# Fetch pinned upstream demonstration footage, then remux short silent excerpts.
# These are never bundled with the app or checked into this repo.
set -euo pipefail
output="${1:?fixture output directory}"
mkdir -p "$output"
revision=57978890822836f2b4743852f04f62fc511757e4
scratch=$(mktemp -d)
trap 'rm -rf "$scratch"' EXIT
for name in worker-zone-detection fruit-and-vegetable-detection; do
  curl --fail --location --retry 3 --silent --show-error \
    "https://raw.githubusercontent.com/intel-iot-devkit/sample-videos/$revision/$name.mp4" \
    --output "$scratch/$name.mp4"
  ffmpeg -nostdin -hide_banner -loglevel error -y -i "$scratch/$name.mp4" -map 0:v:0 \
    -t 6 -c:v copy -movflags +faststart "$output/Detail-$name.mp4"
done
