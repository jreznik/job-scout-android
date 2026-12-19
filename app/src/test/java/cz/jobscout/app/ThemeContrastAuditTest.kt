package cz.jobscout.app

import androidx.compose.ui.graphics.Color
import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.data.model.ProcessStage
import cz.jobscout.app.data.model.ThemeMode
import cz.jobscout.app.ui.theme.DarkColors
import cz.jobscout.app.ui.theme.DarkScoutPalette
import cz.jobscout.app.ui.theme.LightColors
import cz.jobscout.app.ui.theme.LightScoutPalette
import cz.jobscout.app.ui.theme.ScoutPalette
import cz.jobscout.app.ui.theme.resolveDarkTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class ThemeContrastAuditTest {

    private fun srgbChannelToLinear(channel: Float): Double {
        val c = channel.toDouble()
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    private fun relativeLuminance(color: Color): Double =
        0.2126 * srgbChannelToLinear(color.red) +
            0.7152 * srgbChannelToLinear(color.green) +
            0.0722 * srgbChannelToLinear(color.blue)

    private fun contrastRatio(fg: Color, bg: Color): Double {
        val l1 = relativeLuminance(fg)
        val l2 = relativeLuminance(bg)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    private fun assertContrast(label: String, fg: Color, bg: Color, minRatio: Double) {
        val actual = contrastRatio(fg, bg)
        assertTrue(
            "$label contrast too low: %.2f:1 (required >= %.1f:1)".format(actual, minRatio),
            actual >= minRatio
        )
    }

    private fun auditPalette(mode: String, p: ScoutPalette) {
        // Text >= 4.5:1
        assertContrast("$mode inkPrimary/paperBg", p.inkPrimary, p.paperBg, 4.5)
        assertContrast("$mode inkPrimary/cardSurface", p.inkPrimary, p.cardSurface, 4.5)
        assertContrast("$mode inkMuted/paperBg", p.inkMuted, p.paperBg, 4.5)
        assertContrast("$mode inkMuted/cardSurface", p.inkMuted, p.cardSurface, 4.5)
        assertContrast("$mode inkMuted/surfaceVariant", p.inkMuted, p.surfaceVariant, 4.5)
        assertContrast("$mode onForestPrimary/forestPrimary", p.onForestPrimary, p.forestPrimary, 4.5)
        assertContrast("$mode forestDark/forestLight", p.forestDark, p.forestLight, 4.5)
        assertContrast("$mode freshInk/freshBg", p.freshInk, p.freshBg, 4.5)
        assertContrast("$mode salaryInk/salaryBg", p.salaryInk, p.salaryBg, 4.5)
        assertContrast("$mode warnInk/warnBg", p.warnInk, p.warnBg, 4.5)
        assertContrast("$mode warnInk/cardSurface", p.warnInk, p.cardSurface, 4.5)
        assertContrast("$mode onWarnInk/warnInk", p.onWarnInk, p.warnInk, 4.5)
        assertContrast("$mode aiInk/aiBg", p.aiInk, p.aiBg, 4.5)

        // All V procesu stage badges >= 4.5:1
        for (stage in ProcessStage.entries) {
            val badge = p.stageColors(stage)
            assertContrast("$mode stage ${stage.name} ink/bg", badge.ink, badge.bg, 4.5)
        }

        // UI controls & outlines >= 3.0:1
        assertContrast("$mode forestPrimary/cardSurface", p.forestPrimary, p.cardSurface, 3.0)
        assertContrast("$mode outline/cardSurface", p.outline, p.cardSurface, 3.0)
        assertContrast("$mode outline/surfaceVariant", p.outline, p.surfaceVariant, 3.0)
        assertContrast("$mode switchUncheckedThumb/track", p.switchUncheckedThumb, p.switchUncheckedTrack, 3.0)
        assertContrast("$mode switchUncheckedBorder/cardSurface", p.switchUncheckedBorder, p.cardSurface, 3.0)
    }

    @Test
    fun lightAndDarkScoutPalettesPassWcagAaContrast() {
        auditPalette("LIGHT", LightScoutPalette)
        auditPalette("DARK", DarkScoutPalette)
    }

    @Test
    fun materialColorSchemesPassWcagAaContrast() {
        for ((name, cs) in listOf("LightColors" to LightColors, "DarkColors" to DarkColors)) {
            assertContrast("$name onBackground/background", cs.onBackground, cs.background, 4.5)
            assertContrast("$name onSurface/surface", cs.onSurface, cs.surface, 4.5)
            assertContrast("$name onSurfaceVariant/surface", cs.onSurfaceVariant, cs.surface, 4.5)
            assertContrast("$name onSurfaceVariant/surfaceVariant", cs.onSurfaceVariant, cs.surfaceVariant, 4.5)
            assertContrast("$name onPrimary/primary", cs.onPrimary, cs.primary, 4.5)
            assertContrast("$name onPrimaryContainer/primaryContainer", cs.onPrimaryContainer, cs.primaryContainer, 4.5)
            assertContrast("$name onSecondaryContainer/secondaryContainer", cs.onSecondaryContainer, cs.secondaryContainer, 4.5)
            assertContrast("$name onError/error", cs.onError, cs.error, 4.5)
            assertContrast("$name onErrorContainer/errorContainer", cs.onErrorContainer, cs.errorContainer, 4.5)
            assertContrast("$name outline/surface", cs.outline, cs.surface, 3.0)
            assertContrast("$name outline/surfaceVariant", cs.outline, cs.surfaceVariant, 3.0)
            assertContrast("$name primary/surface", cs.primary, cs.surface, 3.0)
        }
    }

    @Test
    fun themeModePersistsAndResolvesCleanly() {
        assertEquals(ThemeMode.SYSTEM, AppSettings.defaults().themeMode)

        val darkSerialized = AppSettings(themeMode = ThemeMode.DARK).serialize()
        assertEquals(ThemeMode.DARK, AppSettings.deserialize(darkSerialized).themeMode)

        val lightSerialized = AppSettings(themeMode = ThemeMode.LIGHT).serialize()
        assertEquals(ThemeMode.LIGHT, AppSettings.deserialize(lightSerialized).themeMode)

        assertTrue(resolveDarkTheme(ThemeMode.SYSTEM, systemIsDark = true))
        assertFalse(resolveDarkTheme(ThemeMode.SYSTEM, systemIsDark = false))
        assertFalse(resolveDarkTheme(ThemeMode.LIGHT, systemIsDark = true))
        assertTrue(resolveDarkTheme(ThemeMode.DARK, systemIsDark = false))
    }
}
