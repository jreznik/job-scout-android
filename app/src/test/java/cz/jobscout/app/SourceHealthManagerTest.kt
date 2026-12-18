package cz.jobscout.app

import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.SourceCooldownOption
import cz.jobscout.app.data.model.SourceHealthState
import cz.jobscout.app.domain.fetcher.ParseFailureReason
import cz.jobscout.app.domain.fetcher.ParseTier
import cz.jobscout.app.domain.health.SourceHealthManager
import cz.jobscout.app.domain.health.SourceSkipDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceHealthManagerTest {

    @Test
    fun respectsAllFourConfigurableCooldownDurations() {
        val now = 1_700_000_000_000L

        for (option in SourceCooldownOption.entries) {
            val failed = SourceHealthManager.recordFailure(
                existing = null,
                sourceId = "indeed_cz",
                sourceName = "Indeed.cz",
                sourceType = "portal",
                parserVersion = 2,
                reason = ParseFailureReason.HTTP_403_BLOCKED,
                errorMessage = "Blokováno (403)",
                cooldownOption = option,
                nowMs = now
            )

            assertEquals(SourceHealthState.PAUSED_COOLDOWN.name, failed.state)

            // During cooldown -> skipped
            val during = SourceHealthManager.shouldSkipSource(failed, now + 60_000L)
            assertTrue("Should skip during ${option.id}", during is SourceSkipDecision.Skip)

            if (option == SourceCooldownOption.MANUAL_ONLY) {
                assertEquals(Long.MAX_VALUE, failed.cooldownUntilAt)
                val farFuture = SourceHealthManager.shouldSkipSource(failed, now + 365L * 86_400_000L)
                assertTrue("MANUAL_ONLY must stay paused indefinitely", farFuture is SourceSkipDecision.Skip)
            } else {
                assertEquals(now + option.durationMs, failed.cooldownUntilAt)
                val afterExpiry = SourceHealthManager.shouldSkipSource(failed, now + option.durationMs + 1_000L)
                assertEquals("Should allow retry after ${option.id} expires", SourceSkipDecision.Allow, afterExpiry)
            }

            // Manual retry immediately clears cooldown
            val retried = SourceHealthManager.retryNow(failed, now + 120_000L)
            assertEquals(SourceHealthState.HEALTHY.name, retried.state)
            assertEquals(0L, retried.cooldownUntilAt)
            assertEquals(SourceSkipDecision.Allow, SourceHealthManager.shouldSkipSource(retried, now + 120_000L))
        }
    }

    @Test
    fun transientNetworkErrorsDegradeFirstThenPauseOnSecondFailure() {
        val now = 1_700_000_000_000L
        val first = SourceHealthManager.recordFailure(
            existing = null,
            sourceId = "jobs_cz",
            sourceName = "Jobs.cz",
            sourceType = "portal",
            parserVersion = 2,
            reason = ParseFailureReason.NETWORK,
            errorMessage = "Timeout",
            cooldownOption = SourceCooldownOption.HOURS_6,
            nowMs = now
        )
        assertEquals(SourceHealthState.DEGRADED.name, first.state)
        assertEquals(SourceSkipDecision.Allow, SourceHealthManager.shouldSkipSource(first, now + 1_000L))

        val second = SourceHealthManager.recordFailure(
            existing = first,
            sourceId = "jobs_cz",
            sourceName = "Jobs.cz",
            sourceType = "portal",
            parserVersion = 2,
            reason = ParseFailureReason.NETWORK,
            errorMessage = "Timeout 2",
            cooldownOption = SourceCooldownOption.HOURS_6,
            nowMs = now + 5_000L
        )
        assertEquals(SourceHealthState.PAUSED_COOLDOWN.name, second.state)
        assertTrue(SourceHealthManager.shouldSkipSource(second, now + 10_000L) is SourceSkipDecision.Skip)
    }

    @Test
    fun detectsDegradedOnTier3FallbackAndDisableByUser() {
        val now = 1_700_000_000_000L
        val tier3Ok = SourceHealthManager.recordSuccess(
            existing = null,
            sourceId = "prace_cz",
            sourceName = "Prace.cz",
            sourceType = "portal",
            parserVersion = 2,
            extractedCount = 5,
            tierUsed = ParseTier.TIER3_LLM,
            nowMs = now
        )
        assertEquals(SourceHealthState.DEGRADED.name, tier3Ok.state)

        val disabled = SourceHealthManager.disableByUser(tier3Ok)
        assertEquals(SourceHealthState.DISABLED_BY_USER.name, disabled.state)
        assertTrue(SourceHealthManager.shouldSkipSource(disabled, now + 1_000L) is SourceSkipDecision.Skip)

        val reEnabled = SourceHealthManager.enableByUser(disabled)
        assertEquals(SourceHealthState.HEALTHY.name, reEnabled.state)
        assertEquals(SourceSkipDecision.Allow, SourceHealthManager.shouldSkipSource(reEnabled, now + 1_000L))
    }

    @Test
    fun appSettingsAndFilterConfigPersistCooldownAndDirectCompanies() {
        val settings = AppSettings.defaults().copy(sourceCooldownOption = SourceCooldownOption.HOURS_72)
        val restoredSettings = AppSettings.deserialize(settings.serialize())
        assertEquals(SourceCooldownOption.HOURS_72, restoredSettings.sourceCooldownOption)

        val cfg = FilterConfig.defaults().copy(
            enabledDirectSectors = listOf("finance", "it_telco"),
            enabledDirectCompanies = listOf("bosch-cz", "lidl-cz")
        )
        val restoredCfg = FilterConfig.deserialize(cfg.serialize())
        assertEquals(listOf("finance", "it_telco"), restoredCfg.enabledDirectSectors)
        assertEquals(listOf("bosch-cz", "lidl-cz"), restoredCfg.enabledDirectCompanies)
    }
}
