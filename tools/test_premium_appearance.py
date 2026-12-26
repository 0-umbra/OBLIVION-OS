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


def backing_for(ink):
    # Independent test model of the renderer's polarity and minimum safe alpha.
    black = contrast(ink, '#000000') >= contrast(ink, '#ffffff')
    for alpha in range(256):
        channel = 255-alpha if black else alpha
        if contrast(ink, '#' + f'{channel:02x}'*3) >= 4.5:
            # Ignore the wrong side of the luminance curve while moving toward the endpoint.
            candidate = '#' + f'{channel:02x}'*3
            at_pole = contrast(candidate, '#000000' if black else '#ffffff')
            ink_at_pole = contrast(ink, '#000000' if black else '#ffffff')
            if at_pole < ink_at_pole:
                return black, min(255, alpha+2)
    raise AssertionError(ink)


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
            use_backing = resource not in ('glass_accent_fill', 'glass_accent_pressed')
            if use_backing:
                self.assertEqual(opacity, 0, resource)
            for name, base, accent in PALETTES:
                for dark in (False, True):
                    colors = tokens(base, accent, dark)
                    for backdrop in (0, 255):
                        composite = '#' + ''.join(f'{round(int(colors[bg][i:i+2],16)*opacity + backdrop*(1-opacity)):02x}'
                                                  for i in (1, 3, 5))
                        for attr in text_attrs:
                            with self.subTest(resource=resource, palette=name, dark=dark, backdrop=backdrop, attr=attr):
                                effective = composite
                                if use_backing:
                                    black, alpha = backing_for(colors[attr])
                                    channel = (backdrop*(255-alpha)+254)//255 if black else (255*alpha+backdrop*(255-alpha))//255
                                    effective = '#' + f'{channel:02x}'*3
                                self.assertGreaterEqual(contrast(effective, colors[attr]), 4.5)

    def test_transparent_resource_contract(self):
        ns = '{http://schemas.android.com/apk/res/android}'
        for name in ('glass_disabled_fill', 'glass_editor_wash'):
            item = ET.parse(RES/'color'/f'{name}.xml').getroot().find('item')
            self.assertEqual(float(item.attrib[ns+'alpha']), 0)
        for name in ('styles', 'premium_appearance'):
            values = ET.parse(RES/'values'/f'{name}.xml').getroot()
            for token in ('glassTop', 'glassBottom'):
                items = values.findall(f'.//item[@name="{token}"]')
                self.assertTrue(items)
                self.assertTrue(all(item.text == '#00000000' for item in items))
        rail = ET.parse(RES/'drawable'/'rail_glass.xml').getroot()
        self.assertEqual(rail.find('solid').attrib[ns+'color'], '#00000000')
        self.assertIsNotNone(rail.find('stroke'))

    def test_emblem_resources(self):
        self.assertEqual(len(MARKS), 20)
        self.assertEqual(len({path for _,path in MARKS}), 20)
        for idx in range(1,21):
            self.assertEqual(ET.parse(RES/'drawable'/f'premium_mark_{idx:02}.xml').getroot().tag, 'vector')


if __name__ == '__main__': unittest.main()
