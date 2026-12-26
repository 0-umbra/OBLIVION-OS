#!/usr/bin/env python3
"""Check the rendered track/arc, not just the indicator's layout bounds."""
from PIL import Image


def assert_ring(image, center, radius, theme, carbon=False):
    track = {'light': (201, 201, 212), 'dark': (58, 56, 72)}[theme]
    arc = (191, 194, 255)
    if carbon:
        track = {'light': (200,194,182), 'dark': (67,71,74)}[theme]
        arc = (213,208,197)
    x, y = center
    roi = image.crop((x-radius, y-radius, x+radius+1, y+radius+1)).convert('RGB')
    pixels = [(i % roi.width, i // roi.width) for i, color in enumerate(roi.getdata())
              if color in (track, arc) and ((i % roi.width-radius)**2 + (i // roi.width-radius)**2 <= radius**2)]
    assert pixels, f'{theme}: no rendered usage ring'
    left, right = min(p[0] for p in pixels), max(p[0] for p in pixels)
    top, bottom = min(p[1] for p in pixels), max(p[1] for p in pixels)
    width, height = right-left+1, bottom-top+1
    assert min(width, height) >= radius * .55, (theme, width, height, radius)
    assert .965 <= width / height <= 1.035, f'{theme}: clipped ring bbox {width}x{height}'
    # A circle has only a short arc at its extreme columns, not a flat chord.
    for col in (left+1, right-1):
        ys = [py for px, py in pixels if px == col]
        assert ys and max(ys)-min(ys) < height*.28, (theme, col, height, ys)
    assert abs(left+right-2*radius) <= 4 and abs(top+bottom-2*radius) <= 5, (theme, center, width, height)
    return width, height


if __name__ == '__main__':
    from pathlib import Path
    # These are the actual pre-fix renders, not a synthetic negative fixture.
    fixtures = Path('screenshots/review/pr9-pinned-storage')
    for theme in ('light', 'dark'):
        with Image.open(fixtures / f'storage-{theme}.png') as image:
            try:
                assert_ring(image, (914, 323), 122, theme)
            except AssertionError as error:
                assert 'clipped ring bbox' in str(error), error
                print(f'{theme}: correctly rejected historical clipping: {error}')
            else:
                raise AssertionError(f'{theme}: regression failed to catch historical clipping')
