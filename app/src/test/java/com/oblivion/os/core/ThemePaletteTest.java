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

/**
 * Gates the Zalith-reference-derived OBLIVION OS palette: exact dark-theme
 * hexes extracted from the reference screenshots, semantic token binding in
 * both themes, accessibility contrast, and the complete absence of the
 * rejected Espresso/Copper/Ivory and legacy ocean palettes.
 */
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

    /** Exact hexes measured from the Drive reference screenshots. */
    private static final String REFERENCE_ACCENT = "#BFC2FF";          // Launch / Add Game Folder buttons
    private static final String REFERENCE_ON_ACCENT = "#272B60";       // Launch label
    private static final String REFERENCE_SELECTED = "#444559";        // All(2) pill, Release chip, Download pill
    private static final String REFERENCE_TEXT_PRIMARY = "#E4E1EC";    // row titles
    private static final String REFERENCE_TEXT_SECONDARY = "#B2B2C3";  // row subtitles
    private static final String REFERENCE_LABEL = "#C7C5D0";           // app name, chip labels
    private static final String REFERENCE_BORDER = "#46464F";          // chip outlines
    private static final String REFERENCE_BADGE = "#E8B9D5";           // Release badge fill
    private static final String REFERENCE_SCRIM_CARD = "#B814121E";    // rows over wallpaper
    private static final String REFERENCE_SCRIM_STATUS = "#590E0D14";  // status-bar scrim
    private static final String REFERENCE_VOID_BG = "#0E0D14";

    /** Espresso/Copper/Ivory tokens (rejected for user-facing UI). */
    private static final String[] REJECTED_ESPRESSO_COPPER_IVORY_HEXES = {
        "#171411", "#29231E", "#352D26", "#3F362E", "#4B4036",
        "#F0E9DF", "#BAABA0", "#F5EFE8", "#FDFBF8", "#EBE2D7",
        "#E2D7C9", "#D5C8B8", "#221B16", "#635448", "#B77D55",
        "#C69069", "#935E3A", "#77492B", "#6E5540", "#C9B69B"
    };

    private static final String[] LEGACY_OCEAN_HEXES = {
        "#3478B9", "#285F94", "#DCEEFF", "#F8FAFC", "#0F1822",
        "#172432", "#203142", "#34495B", "#8CC5E8", "#39AFA0"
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
    public void darkThemeUsesExactReferencePalette() throws Exception {
        Map<String, String> colors = loadColors();
        Map<String, String> dark = loadStyleItems("AppThemeDark");
        Map<String, String> base = loadStyleItems("AppThemeBase");

        assertEquals(REFERENCE_VOID_BG, resolveColorHex(dark.get("colorPrimarySurface"), colors));
        assertEquals("#17141F", resolveColorHex(dark.get("colorSecondarySurface"), colors));
        assertEquals("#17141F", resolveColorHex(dark.get("colorPrimary"), colors));
        assertEquals(REFERENCE_ACCENT, resolveColorHex(dark.get("colorAccent"), colors));
        assertEquals(REFERENCE_LABEL, resolveColorHex(dark.get("colorSecondaryAccent"), colors));
        assertEquals(REFERENCE_TEXT_PRIMARY, resolveColorHex(dark.get("colorPrimaryText"), colors));
        assertEquals(REFERENCE_TEXT_SECONDARY, resolveColorHex(dark.get("colorSecondaryText"), colors));
        assertEquals(REFERENCE_ON_ACCENT, resolveColorHex(dark.get("colorOnAccent"), colors));
        assertEquals("#E4E1EC", resolveColorHex(dark.get("colorPrimaryVariant"), colors));
        assertEquals("@color/oblivion_scrim_status", base.get("android:statusBarColor"));
        assertEquals("false", base.get("android:windowLightStatusBar"));
    }

    @Test
    public void referenceTokensArePresentAndExact() throws Exception {
        Map<String, String> colors = loadColors();
        assertEquals(REFERENCE_ACCENT, colors.get("oblivion_periwinkle"));
        assertEquals(REFERENCE_ON_ACCENT, colors.get("oblivion_ink"));
        assertEquals(REFERENCE_SELECTED, colors.get("oblivion_selected_surface"));
        assertEquals(REFERENCE_TEXT_PRIMARY, colors.get("oblivion_moon"));
        assertEquals(REFERENCE_TEXT_SECONDARY, colors.get("oblivion_moon_muted"));
        assertEquals(REFERENCE_LABEL, colors.get("oblivion_moon_label"));
        assertEquals(REFERENCE_BORDER, colors.get("oblivion_border_strong"));
        assertEquals(REFERENCE_BADGE, colors.get("oblivion_badge_pink"));
        assertEquals(REFERENCE_SCRIM_CARD, colors.get("oblivion_scrim_card"));
        assertEquals(REFERENCE_SCRIM_STATUS, colors.get("oblivion_scrim_status"));
        assertEquals(REFERENCE_VOID_BG, colors.get("oblivion_wallpaper_fallback"));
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
        // (The periwinkle accent itself is shared: it is the reference brand
        // color in both themes.)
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
                // The periwinkle accent is foreground-usable on the dark void.
                assertTrue("dark accent on bg >= 4.5", contrastRatio(accent, bg) >= 4.5);
            }
            else {
                // Light theme controls (checkbox/radio) use the deeper
                // indigo so they clear the 3:1 UI-component threshold.
                String control = resolveColorHex(t.get("colorControlActivated"), colors);
                assertTrue("light controlActivated on bg >= 3", contrastRatio(control, bg) >= 3);
            }
        }
    }

    @Test
    public void noLegacyOceanPaletteValuesRemain() throws Exception {
        Map<String, String> colors = loadColors();
        for (String legacyHex : LEGACY_OCEAN_HEXES) {
            assertFalse("Legacy ocean color still present in colors.xml: " + legacyHex,
                    colors.containsValue(legacyHex));
        }
    }

    @Test
    public void noRejectedEspressoCopperIvoryValuesRemain() throws Exception {
        Map<String, String> colors = loadColors();
        for (String rejectedHex : REJECTED_ESPRESSO_COPPER_IVORY_HEXES) {
            assertFalse("Rejected Espresso/Copper/Ivory color still present in colors.xml: " + rejectedHex,
                    colors.containsValue(rejectedHex));
        }
    }
}
