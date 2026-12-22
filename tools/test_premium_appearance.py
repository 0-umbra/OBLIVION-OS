#!/usr/bin/env python3
"""Check source palette contrast, catalog uniqueness and resource reproducibility."""
import unittest
import xml.etree.ElementTree as ET
from generate_premium_appearance import MARKS, PALETTES, RES, tokens


def contrast(a,b):
    def luma(v):
        values = [int(v[i:i+2],16)/255 for i in (1,3,5)]
        return sum(w*(x/12.92 if x <= .04045 else ((x+.055)/1.055)**2.4)
                   for w,x in zip((.2126,.7152,.0722),values))
    lo, hi = sorted((luma(a),luma(b)))
    return (hi+.05)/(lo+.05)


class PremiumAppearanceTest(unittest.TestCase):
    def test_palette_identity_and_contrast(self):
        self.assertEqual(len(PALETTES), 20)
        self.assertEqual(len({(base,accent) for _,base,accent in PALETTES}), 20)
        for name, base, accent in PALETTES[1:]:
            for dark in (False, True):
                with self.subTest(name=name, dark=dark):
                    values = tokens(base,accent,dark)
                    for surface in ('colorPrimarySurface','colorSecondarySurface','colorElevatedSurface'):
                        for text in ('colorPrimaryText','colorSecondaryText','colorSecondaryAccent'):
                            self.assertGreaterEqual(contrast(values[surface],values[text]), 4.5, (surface,text))
                    self.assertGreaterEqual(contrast(values['colorAccent'],values['colorOnAccent']),4.5)

    def test_glass_text_at_compositing_extremes(self):
        ns = '{http://schemas.android.com/apk/res/android}'
        cases = {
            'glass_card_fill': ('colorPrimaryText',),
            'glass_panel_fill': ('colorPrimaryText', 'colorSecondaryText', 'colorSecondaryAccent'),
            'glass_modal_fill': ('colorPrimaryText', 'colorSecondaryText', 'colorSecondaryAccent'),
            'glass_raised_fill': ('colorPrimaryText',),
            'glass_accent_fill': ('colorOnAccent',),
            'glass_accent_pressed': ('colorOnAccent',),
        }
        for resource, text_attrs in cases.items():
            item = ET.parse(RES/'color'/f'{resource}.xml').getroot().find('item')
            opacity = float(item.attrib[ns+'alpha'])
            bg = item.attrib[ns+'color'].removeprefix('?attr/')
            self.assertLess(opacity, 1, resource)
            for name, base, accent in PALETTES:
                for dark in (False, True):
                    colors = tokens(base, accent, dark)
                    for backdrop in (0, 255):
                        composite = '#' + ''.join(f'{round(int(colors[bg][i:i+2],16)*opacity + backdrop*(1-opacity)):02x}'
                                                  for i in (1, 3, 5))
                        for attr in text_attrs:
                            with self.subTest(resource=resource, palette=name, dark=dark, backdrop=backdrop, attr=attr):
                                self.assertGreaterEqual(contrast(composite, colors[attr]), 4.5)

    def test_emblem_resources(self):
        self.assertEqual(len(MARKS), 20)
        self.assertEqual(len({path for _,path in MARKS}), 20)
        for idx in range(1,21):
            self.assertEqual(ET.parse(RES/'drawable'/f'premium_mark_{idx:02}.xml').getroot().tag, 'vector')


if __name__ == '__main__': unittest.main()
