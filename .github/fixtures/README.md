# Launcher media regression fixture

`launcher-wallpaper.mp4` is a two-second, 1920×1080 silent H.264 clip with synthetic color bars. The middle bar changes color after one second. There are no user files or downloaded videos in the fixture. `.github/scripts/test_launcher_wallpaper.py` generates its own light-weight 4K, 1080p and deliberately corrupt PNG inputs.

To regenerate the video with FFmpeg and libx264:

```sh
ffmpeg -f lavfi -i 'color=c=0x234b68:s=1920x1080:r=12:d=2,drawbox=x=0:y=0:w=640:h=1080:color=0xd9842b:t=fill,drawbox=x=1280:y=0:w=640:h=1080:color=0x5dadbd:t=fill,drawbox=x=640:y=0:w=640:h=1080:color=0xe8bc4a:t=fill:enable=gte(t\,1)' \
  -an -pix_fmt yuv420p -c:v libx264 -crf 28 -profile:v baseline -level 4.0 -movflags +faststart launcher-wallpaper.mp4
```
