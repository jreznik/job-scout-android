package cz.jobscout.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object ScoutColors {
    val PaperBg = Color(0xFFF8F7F4)
    val CardSurface = Color(0xFFFFFFFF)
    val CardBorder = Color(0xFFE6E2D8)
    val InkPrimary = Color(0xFF1F2421)
    val InkMuted = Color(0xFF5C635E)
    val ForestPrimary = Color(0xFF1B5E4B)
    val ForestLight = Color(0xFFE6F4EE)
    val ForestDark = Color(0xFF134E3A)
    val SalaryBg = Color(0xFFFBF6E8)
    val SalaryInk = Color(0xFF6B4E16)
    val SalaryBorder = Color(0xFFEBDDB8)
    val WarnBg = Color(0xFFFDF1EE)
    val WarnInk = Color(0xFF9C3B2B)
    val WarnBorder = Color(0xFFF2CFC7)
}

private val EditorialLightScheme = lightColorScheme(
    primary = ScoutColors.ForestPrimary,
    onPrimary = Color.White,
    primaryContainer = ScoutColors.ForestLight,
    onPrimaryContainer = ScoutColors.ForestDark,
    secondary = Color(0xFF476359),
    onSecondary = Color.White,
    background = ScoutColors.PaperBg,
    onBackground = ScoutColors.InkPrimary,
    surface = ScoutColors.CardSurface,
    onSurface = ScoutColors.InkPrimary,
    surfaceVariant = Color(0xFFF0EDE6),
    onSurfaceVariant = ScoutColors.InkMuted,
    outline = ScoutColors.CardBorder,
    error = ScoutColors.WarnInk
)

private val ReadableTypography = Typography(
    headlineMedium = TextStyle(
        fontSize = 25.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.Bold,
        color = ScoutColors.InkPrimary
    ),
    titleLarge = TextStyle(
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.SemiBold,
        color = ScoutColors.InkPrimary
    ),
    titleMedium = TextStyle(
        fontSize = 17.sp,
        lineHeight = 23.sp,
        fontWeight = FontWeight.SemiBold,
        color = ScoutColors.InkPrimary
    ),
    bodyLarge = TextStyle(
        fontSize = 16.sp,
        lineHeight = 23.sp,
        fontWeight = FontWeight.Normal,
        color = ScoutColors.InkPrimary
    ),
    bodyMedium = TextStyle(
        fontSize = 15.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.Normal,
        color = ScoutColors.InkMuted
    ),
    labelLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Medium
    ),
    labelMedium = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Medium
    )
)

@Composable
fun JobScoutTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = EditorialLightScheme,
        typography = ReadableTypography,
        content = content
    )
}

/** Distinct violet palette reserved for real AI-model provenance badges. */
object AiBadgeColors {
    val Bg = androidx.compose.ui.graphics.Color(0xFFF1ECFB)
    val Border = androidx.compose.ui.graphics.Color(0xFFCDBDF0)
    val Ink = androidx.compose.ui.graphics.Color(0xFF4B2E83)
}
