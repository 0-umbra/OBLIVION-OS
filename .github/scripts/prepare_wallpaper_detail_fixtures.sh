#!/usr/bin/env bash
# Pinned 6-second silent remuxes; no upscale or re-encode at fixture creation.
# Original footage isn't bundled with the app or checked into this repo.
set -euo pipefail
output="${1:?fixture output directory}"
mkdir -p "$output"
scratch=$(mktemp -d)
trap 'rm -rf "$scratch"' EXIT
intel=57978890822836f2b4743852f04f62fc511757e4
bunny=c4c7ec6aa5d68944d32faa28f332f999c8866cbc
remux() {
  local name="$1" start="$2" url="$3"
  curl --fail --location --retry 3 --silent --show-error "$url" --output "$scratch/$name.mp4"
  ffmpeg -nostdin -hide_banner -loglevel error -y -ss "$start" -i "$scratch/$name.mp4" -map 0:v:0 \
    -t 6 -c:v copy -movflags +faststart "$output/Detail-$name.mp4"
}
# Keyframes are at (or just after) these cuts. Choose moving scenes, not blank leader.
remux worker-zone-detection 7.874 \
  "https://raw.githubusercontent.com/intel-iot-devkit/sample-videos/$intel/worker-zone-detection.mp4"
remux store-aisle-detection 22.639 \
  "https://raw.githubusercontent.com/intel-iot-devkit/sample-videos/$intel/store-aisle-detection.mp4"
# Big Buck Bunny © 2008 Blender Foundation, CC BY 3.0. www.bigbuckbunny.org
remux bunny-landscape 12.483 \
  "https://raw.githubusercontent.com/bower-media-samples/big-buck-bunny-1080p-60fps-30s/$bunny/video.mp4"
