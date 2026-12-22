package com.sicmatik.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sicmatik.app.R

@Immutable
data class Palette(
    val background: Color,
    val card: Color,
    /** Things that float above cards: the tab bar and the switch's thumb. */
    val raised: Color,
    val line: Color,
    val text: Color,
    val faint: Color,
    val shit: Color,
    val shitDeep: Color,
    val onShit: Color,
    val piss: Color,
    val pissDeep: Color,
    val onPiss: Color,
    val alert: Color,
)

private val Light = Palette(
    background = Color(0xFFFFF4DF),
    card = Color(0xFFFFFCF5),
    raised = Color(0xFFFFFCF5),
    line = Color(0xFFEEDDBF),
    text = Color(0xFF43281A),
    faint = Color(0xFF85674F),
    shit = Color(0xFF8A5530),
    shitDeep = Color(0xFF5F371C),
    onShit = Color(0xFFFFF4DF),
    piss = Color(0xFFFFC531),
    pissDeep = Color(0xFFF0A000),
    onPiss = Color(0xFF43281A),
    alert = Color(0xFFB93A1E),
)

private val Dark = Light.copy(
    background = Color(0xFF1C120B),
    card = Color(0xFF2B1D13),
    raised = Color(0xFF5A4130),
    line = Color(0xFF443022),
    text = Color(0xFFFCEBD0),
    faint = Color(0xFFBFA184),
    alert = Color(0xFFFF8E6E),
)

val LocalPalette = staticCompositionLocalOf { Light }

val palette: Palette
    @Composable get() = LocalPalette.current

val Baloo = FontFamily(
    Font(R.font.baloo2_medium, FontWeight(500)),
    Font(R.font.baloo2_semibold, FontWeight(600)),
    Font(R.font.baloo2_bold, FontWeight(700)),
    Font(R.font.baloo2_extrabold, FontWeight(800)),
)

private fun style(size: Int, weight: Int, line: Int = (size * 1.25f).toInt()) = TextStyle(
    fontFamily = Baloo,
    fontWeight = FontWeight(weight),
    fontSize = size.sp,
    lineHeight = line.sp,
    platformStyle = PlatformTextStyle(includeFontPadding = false),
    // Baloo sits high in its line, this centres it.
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

private val type = Typography(
    displayLarge = style(44, 800),
    headlineLarge = style(30, 800),
    headlineMedium = style(24, 700),
    titleLarge = style(20, 700),
    titleMedium = style(17, 700),
    bodyLarge = style(17, 500),
    bodyMedium = style(15, 500),
    labelLarge = style(16, 700),
    labelMedium = style(14, 600),
    labelSmall = style(12, 600),
)

val CardShape = RoundedCornerShape(28.dp)
val PillShape = RoundedCornerShape(50)

@Composable
fun SicmatikTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val p = if (dark) Dark else Light
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = if (dark) p.piss else p.shit,
        onPrimary = if (dark) p.onPiss else p.onShit,
        primaryContainer = p.piss,
        onPrimaryContainer = p.onPiss,
        secondaryContainer = p.piss,
        onSecondaryContainer = p.onPiss,
        tertiaryContainer = p.piss,
        onTertiaryContainer = p.onPiss,
        background = p.background,
        onBackground = p.text,
        surface = p.background,
        onSurface = p.text,
        onSurfaceVariant = p.faint,
        surfaceContainerLow = p.background,
        surfaceContainerHigh = p.card,
        surfaceContainerHighest = p.line,
        outline = p.faint,
        outlineVariant = p.line,
        error = p.alert,
    )
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = scheme, typography = type, content = content)
    }
}
