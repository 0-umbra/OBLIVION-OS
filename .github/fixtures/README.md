# Launcher media regression fixture

`launcher-wallpaper.mp4` is a two-second, 1920×1080 silent H.264 clip with synthetic color bars. The middle bar changes color after one second. There are no user files or downloaded videos in the fixture. `.github/scripts/test_launcher_wallpaper.py` generates its own light-weight 4K, 1080p and deliberately corrupt PNG inputs.

To regenerate the video with FFmpeg and libx264:

```sh
ffmpeg -f lavfi -i 'color=c=0x234b68:s=1920x1080:r=12:d=2,drawbox=x=0:y=0:w=640:h=1080:color=0xd9842b:t=fill,drawbox=x=1280:y=0:w=640:h=1080:color=0x5dadbd:t=fill,drawbox=x=640:y=0:w=640:h=1080:color=0xe8bc4a:t=fill:enable=gte(t\,1)' \
  -an -pix_fmt yuv420p -c:v libx264 -crf 28 -profile:v baseline -level 4.0 -movflags +faststart launcher-wallpaper.mp4
```

The four `oblivion-*.mp4` files are encodes of the same two-second color pattern, not downloaded content. For each row, start with `ffmpeg -i launcher-wallpaper.mp4 -vf 'scale=WIDTH:HEIGHT,fps=RATE' -an -c:v libx264 -pix_fmt FORMAT -profile:v PROFILE -level:v LEVEL -movflags +faststart OUTPUT`:

| Output suffix | Width × height | Rate | Format | Profile / level |
|---|---|---|---|---|
| `baseline-360p15` | 640×360 | 15 | yuv420p | baseline / 3.0 |
| `main-720p30` | 1280×720 | 30 | yuv420p | main / 3.1 |
| `high-720p24` | 1280×720 | 24 | yuv420p | high / 3.1 |
| `high10-360p24` | 640×360 | 24 | yuv420p10le | high10 / 3.0 |

`launcher-wallpaper-native.webm` is a 640×360 VP8 derivative at the original 12 fps. The invalid MP4 is generated in the test; no package includes any copyrighted test footage.

`wallpaper-compat/` contains the outputs of `generate_wallpaper_compat.py` (FFmpeg 7, libx264 and libx265). The synthetic patterns alternate blue/yellow every half second. The files cover 480p/24, 720p HEVC/30, 1080p/30 and /60, 1440p/30, 4K/30, 480p/90, 90° orientation metadata on a 4:3 source, and exactly 30 vs 31 seconds. MP4s are disposable tests, not compatibility promises. Baseline/Main/High/High 10, deliberately corrupt MP4 and missing-stream JVM coverage are separate.
