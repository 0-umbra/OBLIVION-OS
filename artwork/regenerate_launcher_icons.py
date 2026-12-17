#!/usr/bin/env python3
"""Regenerate legacy launcher PNGs from the reference-palette Horizon Crest.

Renders the emblem geometry (mirroring artwork/oblivion_horizon_emblem.svg)
with 4x supersampling and writes:
  mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher.png        (square, void bg)
  mipmap-*/ic_launcher_round.png                                 (circular, void bg)
  mipmap-*/ic_launcher_foreground.png                            (transparent bg)

Palette is the Zalith-reference extraction: periwinkle #BFC2FF on void
#14121E with moon accents (no Espresso/Copper/Ivory).
"""
import os
from PIL import Image, ImageDraw

ROOT = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "app/src/main/res")
SS = 4  # supersample factor

BG = (20, 18, 30, 255)             # #14121E void
HEX_STROKE = (191, 194, 255, 255)  # #BFC2FF periwinkle
SUN = (228, 225, 236, 255)         # #E4E1EC moon
MOUNTAIN = (199, 197, 208, 255)    # #C7C5D0 moon label
LEFT_FACE = (90, 95, 203, 255)     # #5A5FCB indigo
RIGHT_FACE = (191, 194, 255, 255)  # #BFC2FF periwinkle
SNOW = (250, 250, 252, 255)        # #FAFAFC
HORIZON = (23, 20, 31, 255)        # #17141F void surface
REFLECT = (90, 95, 203)            # #5A5FCB @ .23
REFLECT_HL = (199, 197, 208)       # #C7C5D0 @ .80
REFLECT_RT = (191, 194, 255)       # #BFC2FF @ .90
RIPPLE = (199, 197, 208)           # #C7C5D0 @ .50

# Emblem bounding box in SVG units including stroke extents.
BBOX = (126, 68, 898, 956)


def mapper(size):
    """SVG-unit -> pixel transform fitting the bbox into 80% of the canvas."""
    x0, y0, x1, y1 = BBOX
    f = 0.80 * size / (y1 - y0)
    w_px = (x1 - x0) * f
    off_x = (size - w_px) / 2
    off_y = (size - (y1 - y0) * f) / 2

    def m(x, y):
        return (off_x + (x - x0) * f, off_y + (y - y0) * f)

    return m, f


def draw_polyline(draw, pts, m, f, width, color):
    px = [m(x, y) for x, y in pts]
    w = max(1, round(width * f))
    draw.line(px, fill=color, width=w, joint="curve")
    r = w / 2
    for x, y in (px[0], px[-1]):
        draw.ellipse([x - r, y - r, x + r, y + r], fill=color)


def render_emblem(size):
    """Returns RGBA image of the emblem on a transparent background."""
    big = size * SS
    img = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    m, f = mapper(big)

    # 1. open hexagon frame
    draw_polyline(d, [(512, 92), (850, 288), (850, 454)], m, f, 48, HEX_STROKE)
    draw_polyline(d, [(850, 570), (850, 736), (512, 932), (174, 736), (174, 570)], m, f, 48, HEX_STROKE)
    draw_polyline(d, [(174, 454), (174, 288), (512, 92)], m, f, 48, HEX_STROKE)

    # 2. sun
    cx, cy = m(584, 351)
    r = 80 * f
    d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=SUN)

    # 3-6. mountains
    d.polygon([m(*p) for p in [(206, 574), (380, 366), (477, 478), (598, 304), (818, 574)]], fill=MOUNTAIN)
    d.polygon([m(*p) for p in [(380, 366), (477, 478), (412, 574), (206, 574)]], fill=LEFT_FACE)
    d.polygon([m(*p) for p in [(598, 304), (818, 574), (506, 574)]], fill=RIGHT_FACE)
    d.polygon([m(*p) for p in [(598, 304), (656, 449), (598, 407), (554, 477), (498, 557), (477, 478)]], fill=SNOW)

    # 7. horizon
    draw_polyline(d, [(174, 574), (850, 574)], m, f, 40, HORIZON)

    # 8-10. reflection (translucent shapes composited separately)
    def translucent(poly, color, alpha):
        layer = Image.new("RGBA", (big, big), (0, 0, 0, 0))
        ld = ImageDraw.Draw(layer)
        ld.polygon([m(*p) for p in poly], fill=color + (255,))
        a = layer.getchannel("A").point(lambda v: int(v * alpha))
        layer.putalpha(a)
        return layer

    img.alpha_composite(translucent(
        [(238, 622), (380, 774), (477, 664), (598, 840), (786, 622)], REFLECT, 0.23))
    img.alpha_composite(translucent(
        [(380, 774), (477, 664), (528, 738), (477, 804)], REFLECT_HL, 0.80))
    img.alpha_composite(translucent(
        [(598, 840), (786, 622), (506, 622)], REFLECT_RT, 0.90))

    # 11. ripples (translucent strokes)
    layer = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    ld = ImageDraw.Draw(layer)
    draw_polyline(ld, [(268, 696), (756, 696)], m, f, 22, RIPPLE + (255,))
    draw_polyline(ld, [(356, 770), (668, 770)], m, f, 22, RIPPLE + (255,))
    a = layer.getchannel("A").point(lambda v: int(v * 0.50))
    layer.putalpha(a)
    img.alpha_composite(layer)

    return img.resize((size, size), Image.LANCZOS)


def save_icons():
    sizes = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
    for density, size in sizes.items():
        emblem = render_emblem(size)

        # square icon: ivory background + emblem
        square = Image.new("RGBA", (size, size), BG)
        square.alpha_composite(emblem)
        square.save(os.path.join(ROOT, f"mipmap-{density}", "ic_launcher.png"))

        # round icon: same, masked to a circle
        mask = Image.new("L", (size * SS, size * SS), 0)
        ImageDraw.Draw(mask).ellipse([0, 0, size * SS - 1, size * SS - 1], fill=255)
        mask = mask.resize((size, size), Image.LANCZOS)
        round_img = square.copy()
        round_img.putalpha(mask)
        round_img.save(os.path.join(ROOT, f"mipmap-{density}", "ic_launcher_round.png"))

        # foreground: emblem only, transparent
        emblem.save(os.path.join(ROOT, f"mipmap-{density}", "ic_launcher_foreground.png"))
        print(f"{density}: {size}px written")


if __name__ == "__main__":
    save_icons()
