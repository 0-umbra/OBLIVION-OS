#!/usr/bin/env python3
"""Generate tiny, moving, synthetic clips. Requires FFmpeg with libx264/libx265."""
from pathlib import Path
import subprocess
import sys

OUT = Path(__file__).resolve().parent / 'wallpaper-compat'
OUT.mkdir(exist_ok=True)
FFMPEG = sys.argv[1] if len(sys.argv) > 1 else 'ffmpeg'


def render(name, size, fps, seconds, codec='libx264', pix='yuv420p'):
    w, h = size
    # The entire canvas changes color twice per second so fit/crop, orientation and
    # seeking through a long clip don't confound motion measurement at its center.
    pattern = (f'color=c=0x234b68:s={w}x{h}:r={fps}:d={seconds},'
               "drawbox=x=0:y=0:w=iw:h=ih:color=0xe8bc4a:t=fill:enable='gte(mod(t,1),0.5)'")
    flags = ['-preset', 'ultrafast', '-threads', '2']
    if codec == 'libx265':
        flags += ['-x265-params', 'pools=1:frame-threads=1:log-level=error', '-tag:v', 'hvc1']
    subprocess.run([FFMPEG, '-v', 'error', '-y', '-f', 'lavfi', '-i', pattern, '-an', '-pix_fmt', pix,
                    '-c:v', codec, *flags, '-movflags', '+faststart', str(OUT / (name + '.mp4'))], check=True)


render('avc-480p24', (854, 480), 24, 2)
render('avc-1080p30', (1920, 1080), 30, 2)
render('avc-1080p60', (1920, 1080), 60, 2)
render('avc-1440p30', (2560, 1440), 30, 2)
render('avc-4k30', (3840, 2160), 30, 2)
render('avc-480p90', (854, 480), 90, 2)
render('hevc-720p30', (1280, 720), 30, 2, 'libx265')
render('avc-exactly-30s', (640, 480), 24, 30)
render('avc-over-30s', (640, 480), 24, 31)
render('avc-rotated', (1440, 1080), 60, 2)
rotate = OUT / 'rotate-tmp.mp4'
subprocess.run([FFMPEG, '-v', 'error', '-y', '-display_rotation', '90', '-i', str(OUT / 'avc-rotated.mp4'),
                '-c', 'copy', '-movflags', '+faststart', str(rotate)], check=True)
rotate.replace(OUT / 'avc-rotated.mp4')
