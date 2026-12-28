package com.kurulabs.autoearphone

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight

/**
 * Fixed palette, not dynamic colour: green must always mean "routing" and amber "fix me",
 * whatever the wallpaper is.
 */
data class ToneColors(val container: Color, val onContainer: Color, val fill: Color, val onFill: Color)

fun toneColors(tone: Tone, dark: Boolean): ToneColors = when (tone) {
    Tone.OFF -> if (dark) {
        ToneColors(Color(0xFF302E4C), Color(0xFFF7F1E6), Color(0xFFBCB8D2), Color(0xFF14142A))
    } else {
        ToneColors(Color(0xFFF1E4C9), Color(0xFF1C1B2E), Color(0xFF58547A), Color.White)
    }
    Tone.BUSY -> if (dark) {
        ToneColors(Color(0xFF333A75), Color(0xFFE6E9FF), Color(0xFFA5B4FC), Color(0xFF1A1D4A))
    } else {
        ToneColors(Color(0xFFDCE1FC), Color(0xFF252B66), Color(0xFF4452B8), Color.White)
    }
    Tone.GOOD -> if (dark) {
        ToneColors(Color(0xFF134B3A), Color(0xFFD8F7E7), Color(0xFF3FD69B), Color(0xFF04291C))
    } else {
        ToneColors(Color(0xFFCDF0DC), Color(0xFF07432D), Color(0xFF0E7750), Color.White)
    }
    Tone.PROBLEM -> if (dark) {
        ToneColors(Color(0xFF543A0E), Color(0xFFFFE4A8), Color(0xFFFFC247), Color(0xFF2B1B00))
    } else {
        ToneColors(Color(0xFFFFE3A6), Color(0xFF522D00), Color(0xFFF2A71F), Color(0xFF2B1B00))
    }
}

/** The videos' indigo-blue and mustard: decoration and glyph backgrounds, never behind small text. */
val Indigo = Color(0xFF6F7FE3)
val Mustard = Color(0xFFD9962B)

/** Cream clay by day, indigo night, as on the website. */
val LightColors = lightColorScheme(
    primary = Color(0xFF4452B8),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE2E6FD),
    onPrimaryContainer = Color(0xFF252B66),
    background = Color(0xFFFBF3E4),
    onBackground = Color(0xFF1C1B2E),
    surface = Color(0xFFFBF3E4),
    onSurface = Color(0xFF1C1B2E),
    onSurfaceVariant = Color(0xFF514D6B),
    surfaceContainer = Color(0xFFFFFAF1),
    surfaceContainerHigh = Color(0xFFFFFAF1),
    surfaceContainerHighest = Color(0xFFFFFAF1),
    outline = Color(0xFF6E6989),
    outlineVariant = Color(0xFFE5D8BD),
)

val DarkColors = darkColorScheme(
    primary = Color(0xFFA5B4FC),
    onPrimary = Color(0xFF1A1D4A),
    primaryContainer = Color(0xFF3A3F74),
    onPrimaryContainer = Color(0xFFE6E9FF),
    background = Color(0xFF14142A),
    onBackground = Color(0xFFF7F1E6),
    surface = Color(0xFF14142A),
    onSurface = Color(0xFFF7F1E6),
    onSurfaceVariant = Color(0xFFC4BED6),
    surfaceContainer = Color(0xFF23243F),
    surfaceContainerHigh = Color(0xFF2E2C4A),
    surfaceContainerHighest = Color(0xFF2E2C4A),
    outline = Color(0xFF938FB0),
    outlineVariant = Color(0xFF3B3959),
)

/** The videos' and website's face, for headings and buttons only; running text stays the system's. */
private val Jakarta = FontFamily(Font(R.font.plus_jakarta_sans_extrabold, FontWeight.ExtraBold))

private val AppTypography = Typography().run {
    fun TextStyle.heading() = copy(fontFamily = Jakarta, fontWeight = FontWeight.ExtraBold)
    copy(headlineSmall = headlineSmall.heading(), titleLarge = titleLarge.heading(), titleMedium = titleMedium.heading())
}

@Composable
fun AppTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
    typography = AppTypography,
    content = content,
)
