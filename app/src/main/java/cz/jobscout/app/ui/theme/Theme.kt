package cz.jobscout.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import cz.jobscout.app.data.model.ProcessStage
import cz.jobscout.app.data.model.ThemeMode

@Immutable
data class BadgeColors(
    val bg: Color,
    val ink: Color,
    val border: Color
)

@Immutable
data class ScoutPalette(
    val isDark: Boolean,
    val paperBg: Color,
    val cardSurface: Color,
    val surfaceVariant: Color,
    val cardBorder: Color,
    val outline: Color,
    val inkPrimary: Color,
    val inkMuted: Color,
    val forestPrimary: Color,
    val onForestPrimary: Color,
    val forestLight: Color,
    val forestDark: Color,
    val forestBorder: Color,
    val freshBg: Color,
    val freshInk: Color,
    val freshBorder: Color,
    val salaryBg: Color,
    val salaryInk: Color,
    val salaryBorder: Color,
    val warnBg: Color,
    val warnInk: Color,
    val onWarnInk: Color,
    val warnBorder: Color,
    val aiBg: Color,
    val aiInk: Color,
    val aiBorder: Color,
    val switchUncheckedThumb: Color,
    val switchUncheckedTrack: Color,
    val switchUncheckedBorder: Color,
    val stageInterested: BadgeColors,
    val stageCvSent: BadgeColors,
    val stageInterview: BadgeColors,
    val stageOffer: BadgeColors,
    val stageSuccess: BadgeColors,
    val stageClosed: BadgeColors
) {
    fun stageColors(stage: ProcessStage): BadgeColors = when (stage) {
        ProcessStage.INTERESTED -> stageInterested
        ProcessStage.CV_SENT -> stageCvSent
        ProcessStage.INTERVIEW -> stageInterview
        ProcessStage.OFFER -> stageOffer
        ProcessStage.ACCEPTED,
        ProcessStage.CONTRACT_SIGNED,
        ProcessStage.STARTED -> stageSuccess
        ProcessStage.CLOSED_REJECTED -> BadgeColors(warnBg, warnInk, warnBorder)
        ProcessStage.CLOSED_WITHDRAWN -> stageClosed
    }
}

val LightScoutPalette = ScoutPalette(
    isDark = false,
    paperBg = Color(0xFFF8F7F4),
    cardSurface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFF0EDE6),
    cardBorder = Color(0xFFDDD8CE),
    outline = Color(0xFF6B665E),
    inkPrimary = Color(0xFF1F2421),
    inkMuted = Color(0xFF555C57),
    forestPrimary = Color(0xFF1B5E4B),
    onForestPrimary = Color(0xFFFFFFFF),
    forestLight = Color(0xFFE6F4EE),
    forestDark = Color(0xFF134E3A),
    forestBorder = Color(0xFFB4DEC9),
    freshBg = Color(0xFFE6F7EE),
    freshInk = Color(0xFF065F46),
    freshBorder = Color(0xFF9ADDC0),
    salaryBg = Color(0xFFFBF6E8),
    salaryInk = Color(0xFF6B4E16),
    salaryBorder = Color(0xFFE5D3A3),
    warnBg = Color(0xFFFDF1EE),
    warnInk = Color(0xFF9C3B2B),
    onWarnInk = Color(0xFFFFFFFF),
    warnBorder = Color(0xFFF0C3B8),
    aiBg = Color(0xFFF1ECFB),
    aiInk = Color(0xFF4B2E83),
    aiBorder = Color(0xFFCDBDF0),
    switchUncheckedThumb = Color(0xFF5C5852),
    switchUncheckedTrack = Color(0xFFE6E2DA),
    switchUncheckedBorder = Color(0xFF6F6A61),
    stageInterested = BadgeColors(Color(0xFFE6F4EE), Color(0xFF134E3A), Color(0xFFB4DEC9)),
    stageCvSent = BadgeColors(Color(0xFFEEF2FF), Color(0xFF3730A3), Color(0xFFC7D2FE)),
    stageInterview = BadgeColors(Color(0xFFFEF3C7), Color(0xFF78350F), Color(0xFFF5D08A)),
    stageOffer = BadgeColors(Color(0xFFE0F2FE), Color(0xFF075985), Color(0xFFBAE6FD)),
    stageSuccess = BadgeColors(Color(0xFFDCFCE7), Color(0xFF166534), Color(0xFF86EFAC)),
    stageClosed = BadgeColors(Color(0xFFF3F4F6), Color(0xFF4B5563), Color(0xFFD1D5DB))
)

val DarkScoutPalette = ScoutPalette(
    isDark = true,
    paperBg = Color(0xFF121513),
    cardSurface = Color(0xFF1A1E1C),
    surfaceVariant = Color(0xFF242A27),
    cardBorder = Color(0xFF333A36),
    outline = Color(0xFF8C948F),
    inkPrimary = Color(0xFFECEEEB),
    inkMuted = Color(0xFFB5BDB8),
    forestPrimary = Color(0xFF6CD4A8),
    onForestPrimary = Color(0xFF063322),
    forestLight = Color(0xFF144434),
    forestDark = Color(0xFFC8F2DF),
    forestBorder = Color(0xFF2A6B54),
    freshBg = Color(0xFF123D2D),
    freshInk = Color(0xFFA7F3D0),
    freshBorder = Color(0xFF266850),
    salaryBg = Color(0xFF3D2E10),
    salaryInk = Color(0xFFFBE2B4),
    salaryBorder = Color(0xFF6E5320),
    warnBg = Color(0xFF4F1A15),
    warnInk = Color(0xFFFFB4AB),
    onWarnInk = Color(0xFF4F0E0A),
    warnBorder = Color(0xFF8C332A),
    aiBg = Color(0xFF2E224A),
    aiInk = Color(0xFFDDD0FB),
    aiBorder = Color(0xFF59438A),
    switchUncheckedThumb = Color(0xFFB5BDB8),
    switchUncheckedTrack = Color(0xFF2E3531),
    switchUncheckedBorder = Color(0xFF8C948F),
    stageInterested = BadgeColors(Color(0xFF144434), Color(0xFFC8F2DF), Color(0xFF2A6B54)),
    stageCvSent = BadgeColors(Color(0xFF1E2652), Color(0xFFC7D2FE), Color(0xFF434E8F)),
    stageInterview = BadgeColors(Color(0xFF452C0A), Color(0xFFFDE68A), Color(0xFF805315)),
    stageOffer = BadgeColors(Color(0xFF0F344D), Color(0xFFBAE6FD), Color(0xFF25638A)),
    stageSuccess = BadgeColors(Color(0xFF123B22), Color(0xFFBBF7D0), Color(0xFF276E42)),
    stageClosed = BadgeColors(Color(0xFF2A2F2C), Color(0xFFCBD2CE), Color(0xFF4A524D))
)

val LightColors: ColorScheme = lightColorScheme(
    primary = LightScoutPalette.forestPrimary,
    onPrimary = LightScoutPalette.onForestPrimary,
    primaryContainer = LightScoutPalette.forestLight,
    onPrimaryContainer = LightScoutPalette.forestDark,
    secondary = Color(0xFF476359),
    onSecondary = Color.White,
    secondaryContainer = LightScoutPalette.salaryBg,
    onSecondaryContainer = LightScoutPalette.salaryInk,
    background = LightScoutPalette.paperBg,
    onBackground = LightScoutPalette.inkPrimary,
    surface = LightScoutPalette.cardSurface,
    onSurface = LightScoutPalette.inkPrimary,
    surfaceVariant = LightScoutPalette.surfaceVariant,
    onSurfaceVariant = LightScoutPalette.inkMuted,
    outline = LightScoutPalette.outline,
    outlineVariant = LightScoutPalette.cardBorder,
    error = LightScoutPalette.warnInk,
    onError = LightScoutPalette.onWarnInk,
    errorContainer = LightScoutPalette.warnBg,
    onErrorContainer = LightScoutPalette.warnInk
)

val DarkColors: ColorScheme = darkColorScheme(
    primary = DarkScoutPalette.forestPrimary,
    onPrimary = DarkScoutPalette.onForestPrimary,
    primaryContainer = DarkScoutPalette.forestLight,
    onPrimaryContainer = DarkScoutPalette.forestDark,
    secondary = Color(0xFFE0B870),
    onSecondary = Color(0xFF332300),
    secondaryContainer = Color(0xFF473411),
    onSecondaryContainer = Color(0xFFFBE2B4),
    background = DarkScoutPalette.paperBg,
    onBackground = DarkScoutPalette.inkPrimary,
    surface = DarkScoutPalette.cardSurface,
    onSurface = DarkScoutPalette.inkPrimary,
    surfaceVariant = DarkScoutPalette.surfaceVariant,
    onSurfaceVariant = DarkScoutPalette.inkMuted,
    outline = DarkScoutPalette.outline,
    outlineVariant = DarkScoutPalette.cardBorder,
    error = DarkScoutPalette.warnInk,
    onError = DarkScoutPalette.onWarnInk,
    errorContainer = DarkScoutPalette.warnBg,
    onErrorContainer = DarkScoutPalette.warnInk
)

val LocalScoutPalette = staticCompositionLocalOf { LightScoutPalette }

/** Theme-aware semantic tokens that adapt automatically between Light and Dark modes. */
object ScoutColors {
    val PaperBg: Color @Composable get() = LocalScoutPalette.current.paperBg
    val CardSurface: Color @Composable get() = LocalScoutPalette.current.cardSurface
    val SurfaceVariant: Color @Composable get() = LocalScoutPalette.current.surfaceVariant
    val CardBorder: Color @Composable get() = LocalScoutPalette.current.cardBorder
    val Outline: Color @Composable get() = LocalScoutPalette.current.outline
    val InkPrimary: Color @Composable get() = LocalScoutPalette.current.inkPrimary
    val InkMuted: Color @Composable get() = LocalScoutPalette.current.inkMuted
    val ForestPrimary: Color @Composable get() = LocalScoutPalette.current.forestPrimary
    val OnForestPrimary: Color @Composable get() = LocalScoutPalette.current.onForestPrimary
    val ForestLight: Color @Composable get() = LocalScoutPalette.current.forestLight
    val ForestDark: Color @Composable get() = LocalScoutPalette.current.forestDark
    val ForestBorder: Color @Composable get() = LocalScoutPalette.current.forestBorder
    val FreshBg: Color @Composable get() = LocalScoutPalette.current.freshBg
    val FreshInk: Color @Composable get() = LocalScoutPalette.current.freshInk
    val FreshBorder: Color @Composable get() = LocalScoutPalette.current.freshBorder
    val SalaryBg: Color @Composable get() = LocalScoutPalette.current.salaryBg
    val SalaryInk: Color @Composable get() = LocalScoutPalette.current.salaryInk
    val SalaryBorder: Color @Composable get() = LocalScoutPalette.current.salaryBorder
    val WarnBg: Color @Composable get() = LocalScoutPalette.current.warnBg
    val WarnInk: Color @Composable get() = LocalScoutPalette.current.warnInk
    val OnWarnInk: Color @Composable get() = LocalScoutPalette.current.onWarnInk
    val WarnBorder: Color @Composable get() = LocalScoutPalette.current.warnBorder

    @Composable
    fun stageColors(stage: ProcessStage): BadgeColors = LocalScoutPalette.current.stageColors(stage)
}

/** Distinct violet palette reserved for real AI-model provenance badges (Light & Dark). */
object AiBadgeColors {
    val Bg: Color @Composable get() = LocalScoutPalette.current.aiBg
    val Border: Color @Composable get() = LocalScoutPalette.current.aiBorder
    val Ink: Color @Composable get() = LocalScoutPalette.current.aiInk
}

/** High-contrast Material 3 Switch colors so unchecked toggles are unmistakably visible in Light & Dark modes. */
object JobScoutSwitchDefaults {
    @Composable
    fun colors(): SwitchColors {
        val p = LocalScoutPalette.current
        return SwitchDefaults.colors(
            checkedThumbColor = p.onForestPrimary,
            checkedTrackColor = p.forestPrimary,
            checkedBorderColor = p.forestPrimary,
            uncheckedThumbColor = p.switchUncheckedThumb,
            uncheckedTrackColor = p.switchUncheckedTrack,
            uncheckedBorderColor = p.switchUncheckedBorder
        )
    }
}

private val ReadableTypography = Typography(
    headlineMedium = TextStyle(
        fontSize = 25.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.Bold
    ),
    titleLarge = TextStyle(
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.SemiBold
    ),
    titleMedium = TextStyle(
        fontSize = 17.sp,
        lineHeight = 23.sp,
        fontWeight = FontWeight.SemiBold
    ),
    bodyLarge = TextStyle(
        fontSize = 16.sp,
        lineHeight = 23.sp,
        fontWeight = FontWeight.Normal
    ),
    bodyMedium = TextStyle(
        fontSize = 15.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.Normal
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

fun resolveDarkTheme(themeMode: ThemeMode, systemIsDark: Boolean): Boolean = when (themeMode) {
    ThemeMode.SYSTEM -> systemIsDark
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Suppress("DEPRECATION")
@Composable
fun JobScoutTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val darkTheme = resolveDarkTheme(themeMode, isSystemInDarkTheme())
    val palette = if (darkTheme) DarkScoutPalette else LightScoutPalette
    val colorScheme = if (darkTheme) DarkColors else LightColors

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                window.statusBarColor = palette.paperBg.toArgb()
                window.navigationBarColor = palette.cardSurface.toArgb()
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(LocalScoutPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = ReadableTypography,
            content = content
        )
    }
}
