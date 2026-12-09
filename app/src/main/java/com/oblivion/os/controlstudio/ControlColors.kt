package com.oblivion.os.controlstudio

import kotlin.math.roundToInt

/**
 * Colour parsing, validation and conversion for Control Studio controls. Pure Kotlin so
 * the validation rules are unit-testable without Android.
 *
 * Storage stays backward compatible: saved profiles keep their existing `#RRGGBB` /
 * `#AARRGGBB` strings unchanged. Valid hex (including the `#RGB` shorthand Android's
 * Color.parseColor accepts) is canonicalized to uppercase; any other legacy string is
 * preserved as-is so older profiles keep rendering exactly as before (the renderers fall
 * back to the default colours for values they cannot parse).
 */
object ControlColors {

    const val DEFAULT_FILL = "#282D41"
    const val DEFAULT_BORDER = "#A99AE8"
    const val DEFAULT_TEXT = "#F0F0F2"

    /**
     * Strictly parses `#RGB`, `#RRGGBB` or `#AARRGGBB` (any case, optional surrounding
     * whitespace) into an ARGB int. Everything else — missing `#`, wrong lengths, non-hex
     * digits, named colours — is invalid input and yields null.
     */
    fun parse(input: String): Int? {
        val text = input.trim()
        if (text.isEmpty() || text[0] != '#') return null
        val digits = text.substring(1)
        if (digits.isEmpty() || digits.length > 8) return null
        if (!digits.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        return when (digits.length) {
            3 -> {
                val r = digits[0].digitToInt(16) * 17
                val g = digits[1].digitToInt(16) * 17
                val b = digits[2].digitToInt(16) * 17
                (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            6 -> (0xFF shl 24) or digits.toInt(16)
            8 -> digits.toLong(16).toInt()
            else -> null
        }
    }

    /** True when [input] is one of the accepted hex forms. */
    fun isValid(input: String): Boolean = parse(input) != null

    /**
     * Canonical storage form of a valid colour: uppercase `#RRGGBB` (or `#AARRGGBB` when
     * the alpha channel is not fully opaque). Null for invalid input.
     */
    fun normalize(input: String): String? {
        val argb = parse(input) ?: return null
        val alpha = (argb ushr 24) and 0xFF
        val rgb = argb and 0xFFFFFF
        return if (alpha == 0xFF) "#%06X".format(rgb) else "#%08X".format(argb)
    }

    /** [normalize] when valid; otherwise the raw value (length-capped) for backward compatibility. */
    fun normalizeOrPreserved(raw: String): String = normalize(raw) ?: raw.take(9)

    /** Packs an ARGB int back into canonical hex form (with alpha only when not opaque). */
    fun toHex(argb: Int): String = normalize("#%08X".format(argb)) ?: DEFAULT_FILL

    /** Converts an ARGB int to `[hue (0..360), saturation (0..1), brightness (0..1)]`. */
    fun rgbToHsv(argb: Int): FloatArray {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val delta = max - min
        val hue = when {
            delta == 0f -> 0f
            max == r -> 60f * (((g - b) / delta) % 6f)
            max == g -> 60f * ((b - r) / delta + 2f)
            else -> 60f * ((r - g) / delta + 4f)
        }
        val saturation = if (max == 0f) 0f else delta / max
        return floatArrayOf((hue + 360f) % 360f, saturation, max)
    }

    /** Converts `[hue (0..360), saturation (0..1), brightness (0..1)]` to an opaque ARGB int. */
    fun hsvToRgb(hue: Float, saturation: Float, brightness: Float): Int {
        val h = ((hue % 360f) + 360f) % 360f
        val s = saturation.coerceIn(0f, 1f)
        val v = brightness.coerceIn(0f, 1f)
        val c = v * s
        val x = c * (1 - kotlin.math.abs((h / 60f) % 2 - 1))
        val m = v - c
        val (r, g, b) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val ri = ((r + m) * 255f).roundToInt().coerceIn(0, 255)
        val gi = ((g + m) * 255f).roundToInt().coerceIn(0, 255)
        val bi = ((b + m) * 255f).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
    }
}
