package com.oblivion.os.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.xml.parsers.DocumentBuilderFactory;

/** Checks Carbon & Platinum brand anchors, semantic bindings and accessible text contrast. */
public class ThemePaletteTest {
    private static final String[] SEMANTIC_THEME_ATTRS = {
        "colorAccent",
        "android:colorAccent",
        "colorAccentPressed",
        "colorSecondaryAccent",
        "colorControlActivated",
        "android:colorControlActivated",
        "colorControlHighlight",
        "colorPrimary",
        "colorPrimaryDark",
        "colorControlNormal",
        "colorPrimaryText",
        "colorSecondaryText",
        "colorPrimarySurface",
        "colorSecondarySurface",
        "colorElevatedSurface",
        "colorPrimaryVariant",
        "colorSecondaryVariant",
        "colorOutline",
        "colorOnAccent",
        "colorStatusBadgeBackground",
        "colorSuccess",
        "colorWarning",
        "colorError",
        "popupMenuBackground",
        "toolboxBackground",
        "panelBackground",
        "preloaderBackground",
        "progressBarIndeterminateImage"
    };

    private static final String[] CUSTOM_ATTRS = {
        "colorPrimaryText",
        "colorSecondaryText",
        "colorPrimarySurface",
        "colorSecondarySurface",
        "colorPrimaryVariant",
        "colorSecondaryVariant",
        "colorOutline",
        "colorElevatedSurface",
        "colorOnAccent",
        "colorAccentPressed",
        "colorSecondaryAccent",
        "colorStatusBadgeBackground",
        "colorSuccess",
        "colorWarning"
    };

    private static final String[] REJECTED_ACCENTS = {
        "#BFC2FF", "#A6AAF0", "#272B60", "#444559", "#3D4180", "#5A5FCB"
    };

    private static File resolveResFile(String relativePath) {
        File direct = new File("src/main/res/" + relativePath);
        if (direct.isFile()) return direct;
        File fromRoot = new File("app/src/main/res/" + relativePath);
        if (fromRoot.isFile()) return fromRoot;
        throw new IllegalStateException("Cannot find resource file: " + relativePath);
    }

    private static Document parseXml(String relativePath) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(false);
        return factory.newDocumentBuilder().parse(resolveResFile(relativePath));
    }

    private static Map<String, String> loadColors() throws Exception {
        Document doc = parseXml("values/colors.xml");
        NodeList nodes = doc.getElementsByTagName("color");
        Map<String, String> colors = new HashMap<>();
        for (int i = 0; i < nodes.getLength(); i++) {
            Element el = (Element) nodes.item(i);
            colors.put(el.getAttribute("name"), el.getTextContent().trim().toUpperCase(Locale.ROOT));
        }
        return colors;
    }

    private static Map<String, String> loadStyleItems(String styleName) throws Exception {
        Document doc = parseXml("values/styles.xml");
        NodeList styles = doc.getElementsByTagName("style");
        for (int i = 0; i < styles.getLength(); i++) {
            Element style = (Element) styles.item(i);
            if (!styleName.equals(style.getAttribute("name"))) continue;
            Map<String, String> items = new HashMap<>();
            NodeList itemNodes = style.getElementsByTagName("item");
            for (int j = 0; j < itemNodes.getLength(); j++) {
                Element item = (Element) itemNodes.item(j);
                items.put(item.getAttribute("name"), item.getTextContent().trim());
            }
            return items;
        }
        throw new IllegalStateException("Style not found: " + styleName);
    }

    private static Set<String> loadDeclaredAttrs() throws Exception {
        Document doc = parseXml("values/attrs.xml");
        NodeList attrs = doc.getElementsByTagName("attr");
        Set<String> names = new HashSet<>();
        for (int i = 0; i < attrs.getLength(); i++) {
            Element el = (Element) attrs.item(i);
            names.add(el.getAttribute("name"));
        }
        return names;
    }

    private static String resolveColorHex(String value, Map<String, String> colors) {
        assertNotNull("Missing color value", value);
        if (value.startsWith("@color/")) {
            String key = value.substring("@color/".length());
            String hex = colors.get(key);
            assertNotNull("Unknown color resource: " + key, hex);
            return hex;
        }
        return value.toUpperCase(Locale.ROOT);
    }

    private static double relativeLuminance(String hex) {
        String clean = hex.startsWith("#") ? hex.substring(1) : hex;
        assertEquals("Expected #RRGGBB hex color: " + hex, 6, clean.length());
        double[] linear = new double[3];
        for (int i = 0; i < 3; i++) {
            double c = Integer.parseInt(clean.substring(i * 2, i * 2 + 2), 16) / 255.0;
            linear[i] = c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * linear[0] + 0.7152 * linear[1] + 0.0722 * linear[2];
    }

    private static double contrastRatio(String fgHex, String bgHex) {
        double l1 = relativeLuminance(fgHex);
        double l2 = relativeLuminance(bgHex);
        return (Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05);
    }

    @Test
    public void themesBindTheCarbonAndPlatinumBrandAnchors() throws Exception {
        Map<String, String> colors = loadColors();
        Map<String, String> dark = loadStyleItems("AppThemeDark");
        Map<String, String> light = loadStyleItems("AppThemeLight");
        Map<String, String> base = loadStyleItems("AppThemeBase");
        assertEquals("#282A2D", resolveColorHex(dark.get("modalTop"), colors));
        assertEquals("#00000000", dark.get("glassTop"));
        assertEquals("#00000000", dark.get("glassBottom"));
        assertEquals("#00000000", light.get("glassTop"));
        assertEquals("#00000000", light.get("glassBottom"));
        assertEquals("#D5D0C5", resolveColorHex(dark.get("colorAccent"), colors));
        assertEquals("#D5D0C5", resolveColorHex(light.get("colorAccent"), colors));
        assertEquals("#F4F1EA", resolveColorHex(light.get("colorPrimarySurface"), colors));
        assertEquals("#F4F1EA", resolveColorHex(dark.get("colorPrimaryText"), colors));
        assertEquals("@color/oblivion_scrim_status", base.get("android:statusBarColor"));
        assertEquals("false", base.get("android:windowLightStatusBar"));
    }

    @Test
    public void lightAndDarkThemesBindAllSemanticTokens() throws Exception {
        Set<String> declaredAttrs = loadDeclaredAttrs();
        for (String attr : CUSTOM_ATTRS) {
            assertTrue("Missing attribute declaration in attrs.xml: " + attr, declaredAttrs.contains(attr));
        }

        Map<String, String> light = loadStyleItems("AppThemeLight");
        Map<String, String> dark = loadStyleItems("AppThemeDark");

        for (String attr : SEMANTIC_THEME_ATTRS) {
            assertTrue("AppThemeLight missing " + attr, light.containsKey(attr));
            assertTrue("AppThemeDark missing " + attr, dark.containsKey(attr));
        }

        // Theme switching must change surfaces, text and icon-tint tokens.
        // Platinum is the shared brand accent.
        Map<String, String> colors = loadColors();
        assertFalse(resolveColorHex(light.get("colorPrimarySurface"), colors)
                .equals(resolveColorHex(dark.get("colorPrimarySurface"), colors)));
        assertFalse(resolveColorHex(light.get("colorSecondarySurface"), colors)
                .equals(resolveColorHex(dark.get("colorSecondarySurface"), colors)));
        assertFalse(resolveColorHex(light.get("colorPrimaryText"), colors)
                .equals(resolveColorHex(dark.get("colorPrimaryText"), colors)));
        assertFalse(resolveColorHex(light.get("colorPrimaryVariant"), colors)
                .equals(resolveColorHex(dark.get("colorPrimaryVariant"), colors)));
        assertFalse(resolveColorHex(light.get("colorControlActivated"), colors)
                .equals(resolveColorHex(dark.get("colorControlActivated"), colors)));
        assertEquals("@drawable/progress_bar_indeterminate_light", light.get("progressBarIndeterminateImage"));
        assertEquals("@drawable/progress_bar_indeterminate_dark", dark.get("progressBarIndeterminateImage"));

        // Ensure Dialog and Fullscreen styles still inherit from AppThemeLight/AppThemeDark.
        assertFalse(loadStyleItems("ContentDialogLight").containsKey("colorPrimarySurface"));
        assertFalse(loadStyleItems("ContentDialogDark").containsKey("colorPrimarySurface"));
    }

    @Test
    public void bothThemesMeetAccessibilityContrastTargets() throws Exception {
        Map<String, String> colors = loadColors();
        Map<String, String> light = loadStyleItems("AppThemeLight");
        Map<String, String> dark = loadStyleItems("AppThemeDark");

        for (String themeName : new String[]{"light", "dark"}) {
            Map<String, String> t = "light".equals(themeName) ? light : dark;
            String bg = resolveColorHex(t.get("colorPrimarySurface"), colors);
            String surface = resolveColorHex(t.get("colorSecondarySurface"), colors);
            String elevated = resolveColorHex(t.get("colorElevatedSurface"), colors);
            String text = resolveColorHex(t.get("colorPrimaryText"), colors);
            String muted = resolveColorHex(t.get("colorSecondaryText"), colors);
            String accent = resolveColorHex(t.get("colorAccent"), colors);
            String accentPressed = resolveColorHex(t.get("colorAccentPressed"), colors);
            String secondaryAccent = resolveColorHex(t.get("colorSecondaryAccent"), colors);
            String onAccent = resolveColorHex(t.get("colorOnAccent"), colors);
            String success = resolveColorHex(t.get("colorSuccess"), colors);
            String warning = resolveColorHex(t.get("colorWarning"), colors);
            String error = resolveColorHex(t.get("colorError"), colors);

            assertTrue(themeName + " text on bg >= 4.5", contrastRatio(text, bg) >= 4.5);
            assertTrue(themeName + " text on surface >= 4.5", contrastRatio(text, surface) >= 4.5);
            assertTrue(themeName + " muted on bg >= 4.5", contrastRatio(muted, bg) >= 4.5);
            assertTrue(themeName + " muted on surface >= 4.5", contrastRatio(muted, surface) >= 4.5);
            assertTrue(themeName + " muted on elevated >= 4.5", contrastRatio(muted, elevated) >= 4.5);
            assertTrue(themeName + " onAccent on accent >= 4.5", contrastRatio(onAccent, accent) >= 4.5);
            assertTrue(themeName + " onAccent on pressed accent >= 4.5", contrastRatio(onAccent, accentPressed) >= 4.5);
            assertTrue(themeName + " secondaryAccent on surface >= 4.5", contrastRatio(secondaryAccent, surface) >= 4.5);
            assertTrue(themeName + " success on surface >= 4.5", contrastRatio(success, surface) >= 4.5);
            assertTrue(themeName + " warning on surface >= 4.5", contrastRatio(warning, surface) >= 4.5);
            assertTrue(themeName + " error on surface >= 4.5", contrastRatio(error, surface) >= 4.5);

            if ("dark".equals(themeName)) {
                // Platinum is foreground-usable on the dark surface.
                assertTrue("dark accent on bg >= 4.5", contrastRatio(accent, bg) >= 4.5);
            }
            else {
                // Light theme controls (checkbox/radio) use the deeper
                // steel accent so they clear the 3:1 UI-component threshold.
                String control = resolveColorHex(t.get("colorControlActivated"), colors);
                assertTrue("light controlActivated on bg >= 3", contrastRatio(control, bg) >= 3);
            }
        }
    }

    @Test
    public void installedPaletteForegroundsClearContrastOnTransparentSurfaces() throws Exception {
        Map<String, String> colors = loadColors();
        for (String name : new String[]{"AppThemeLight", "AppThemeDark"}) {
            Map<String, String> theme = loadStyleItems(name);
            for (String attr : new String[]{"colorPrimaryText", "colorSecondaryText", "colorSecondaryAccent"}) {
                assertProtectedForeground(resolveColorHex(theme.get(attr), colors), name + "/" + attr);
            }
        }
        NodeList styles = parseXml("values/premium_appearance.xml").getElementsByTagName("style");
        int count = 0;
        for (int i = 0; i < styles.getLength(); i++) {
            Element style = (Element)styles.item(i);
            String name = style.getAttribute("name");
            if (!name.startsWith("PremiumPalette")) continue;
            NodeList items = style.getElementsByTagName("item");
            for (int n = 0; n < items.getLength(); n++) {
                Element item = (Element)items.item(n);
                String attr = item.getAttribute("name");
                if (attr.equals("colorPrimaryText") || attr.equals("colorSecondaryText") || attr.equals("colorSecondaryAccent")) {
                    assertProtectedForeground(item.getTextContent().trim(), name + "/" + attr);
                    count++;
                }
            }
        }
        assertEquals(40 * 3, count);
    }

    private static void assertProtectedForeground(String ink, String description) {
        int rgb = Integer.parseInt(ink.substring(1), 16) | 0xff000000;
        int backing = ContrastInk.backing(rgb);
        for (int wallpaper : new int[]{0xff000000, 0xffffffff}) {
            int effective = ContrastInk.composite(backing, wallpaper);
            String resolved = String.format(Locale.ROOT, "#%06X", effective & 0xffffff);
            assertTrue(description + " should clear 4.5:1 over " + Integer.toHexString(wallpaper),
                    contrastRatio(ink, resolved) >= 4.5);
        }
    }

    @Test
    public void retiredPeriwinkleAccentsDoNotReappear() throws Exception {
        Map<String, String> colors = loadColors();
        for (String old : REJECTED_ACCENTS) assertFalse("Retired accent " + old, colors.containsValue(old));
    }
}
