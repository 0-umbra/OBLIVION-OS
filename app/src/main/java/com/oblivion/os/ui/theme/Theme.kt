package com.oblivion.os.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Violet = Color(0xFFB5A5E8)
val Blue = Color(0xFF8FBFE8)
val Graphite = Color(0xFF101018)
val Panel = Color(0xFF20202D)
val Muted = Color(0xFFA7A5B7)

private val DarkColors = darkColorScheme(primary = Violet, secondary = Blue, background = Graphite, surface = Panel, onSurface = Color(0xFFF2F0F8))
private val LightColors = lightColorScheme(primary = Color(0xFF67558F), secondary = Color(0xFF416A8D), background = Color(0xFFF4F2F8), surface = Color.White)

@Composable
fun OblivionTheme(darkTheme: Boolean = true, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) DarkColors else LightColors, content = content)
}
