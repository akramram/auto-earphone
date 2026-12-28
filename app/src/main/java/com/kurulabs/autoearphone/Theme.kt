package com.kurulabs.autoearphone

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Fixed palette, not dynamic colour: green must always mean "routing" and amber "fix me",
 * whatever the wallpaper is.
 */
data class ToneColors(val container: Color, val onContainer: Color, val fill: Color, val onFill: Color)

fun toneColors(tone: Tone, dark: Boolean): ToneColors = when (tone) {
    Tone.OFF -> if (dark) {
        ToneColors(Color(0xFF2A2940), Color(0xFFE8E7F5), Color(0xFF94A3B8), Color(0xFF0F172A))
    } else {
        ToneColors(Color(0xFFE2E8F0), Color(0xFF1E293B), Color(0xFF475569), Color.White)
    }
    Tone.BUSY -> if (dark) {
        ToneColors(Color(0xFF312E81), Color(0xFFE0E7FF), Color(0xFFA5B4FC), Color(0xFF1E1B4B))
    } else {
        ToneColors(Color(0xFFE0E7FF), Color(0xFF312E81), Color(0xFF4F46E5), Color.White)
    }
    Tone.GOOD -> if (dark) {
        ToneColors(Color(0xFF064E3B), Color(0xFFD1FAE5), Color(0xFF34D399), Color(0xFF022C22))
    } else {
        ToneColors(Color(0xFFD1FAE5), Color(0xFF064E3B), Color(0xFF047857), Color.White)
    }
    Tone.PROBLEM -> if (dark) {
        ToneColors(Color(0xFF4A3005), Color(0xFFFDE68A), Color(0xFFFBBF24), Color(0xFF2A1A00))
    } else {
        ToneColors(Color(0xFFFEF3C7), Color(0xFF78350F), Color(0xFF92400E), Color.White)
    }
}

val LightColors = lightColorScheme(
    primary = Color(0xFF4F46E5),
    onPrimary = Color.White,
    background = Color(0xFFF7F6FF),
    onBackground = Color(0xFF1E1B3A),
    surface = Color(0xFFF7F6FF),
    onSurface = Color(0xFF1E1B3A),
    onSurfaceVariant = Color(0xFF475569),
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color.White,
    outline = Color(0xFF64748B),
    outlineVariant = Color(0xFFD9DCF0),
)

val DarkColors = darkColorScheme(
    primary = Color(0xFFA5B4FC),
    onPrimary = Color(0xFF1E1B4B),
    background = Color(0xFF100F1C),
    onBackground = Color(0xFFE8E7F5),
    surface = Color(0xFF100F1C),
    onSurface = Color(0xFFE8E7F5),
    onSurfaceVariant = Color(0xFFB4B3C7),
    surfaceContainer = Color(0xFF1C1B2D),
    surfaceContainerHigh = Color(0xFF25243A),
    surfaceContainerHighest = Color(0xFF25243A),
    outline = Color(0xFF8E8DA8),
    outlineVariant = Color(0xFF34334D),
)

@Composable
fun AppTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors, content = content)
