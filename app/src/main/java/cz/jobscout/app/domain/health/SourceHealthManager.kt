package cz.jobscout.app.domain.health

import cz.jobscout.app.data.db.SourceHealthEntity
import cz.jobscout.app.data.model.SourceCooldownOption
import cz.jobscout.app.data.model.SourceHealthState
import cz.jobscout.app.domain.fetcher.ParseFailureReason
import cz.jobscout.app.domain.fetcher.ParseTier

sealed class SourceSkipDecision {
    data object Allow : SourceSkipDecision()
    data class Skip(val state: SourceHealthState, val reasonCz: String) : SourceSkipDecision()
}

/**
 * Per-parser health monitoring & circuit breaker with configurable per-source cooldown
 * (6 h / 24 h / 72 h / manual). Pure Kotlin so it is 100% deterministic and unit-testable.
 */
object SourceHealthManager {

    const val TRANSIENT_FAILURES_TO_PAUSE = 2

    fun shouldSkipSource(health: SourceHealthEntity?, nowMs: Long): SourceSkipDecision {
        if (health == null) return SourceSkipDecision.Allow
        val state = SourceHealthState.fromName(health.state)
        return when (state) {
            SourceHealthState.DISABLED_BY_USER ->
                SourceSkipDecision.Skip(state, "Zdroj je ručně vypnutý")

            SourceHealthState.PAUSED_COOLDOWN -> {
                if (health.cooldownUntilAt == Long.MAX_VALUE) {
                    SourceSkipDecision.Skip(
                        state,
                        "Pozastaveno do ručního obnovení (${health.lastErrorMessage.ifBlank { health.lastFailureReason }})"
                    )
                } else if (health.cooldownUntilAt > nowMs) {
                    val minsLeft = ((health.cooldownUntilAt - nowMs) / 60_000L).coerceAtLeast(1L)
                    val label = if (minsLeft >= 60) "~${(minsLeft + 59) / 60} h" else "$minsLeft min"
                    SourceSkipDecision.Skip(
                        state,
                        "Dočasně pozastaveno ($label) — ${health.lastErrorMessage.ifBlank { health.lastFailureReason }}"
                    )
                } else {
                    // Cooldown expired — allow a probe attempt
                    SourceSkipDecision.Allow
                }
            }

            SourceHealthState.HEALTHY, SourceHealthState.DEGRADED -> SourceSkipDecision.Allow
        }
    }

    fun recordSuccess(
        existing: SourceHealthEntity?,
        sourceId: String,
        sourceName: String,
        sourceType: String,
        parserVersion: Int,
        extractedCount: Int,
        tierUsed: ParseTier,
        nowMs: Long
    ): SourceHealthEntity {
        val prevSuccesses = existing?.totalSuccesses ?: 0
        val prevBaseline = existing?.baselineMedianCount ?: 0
        val newBaseline = when {
            extractedCount <= 0 -> prevBaseline
            prevBaseline <= 0 -> extractedCount
            else -> ((prevBaseline * 3) + extractedCount) / 4
        }

        val sharpDrop = prevBaseline >= 5 && extractedCount == 0
        val nextState = when {
            tierUsed == ParseTier.TIER3_LLM -> SourceHealthState.DEGRADED
            sharpDrop -> SourceHealthState.DEGRADED
            else -> SourceHealthState.HEALTHY
        }

        return SourceHealthEntity(
            sourceId = sourceId,
            sourceName = sourceName,
            sourceType = sourceType,
            parserVersion = parserVersion,
            state = nextState.name,
            consecutiveFailures = 0,
            totalSuccesses = prevSuccesses + 1,
            totalFailures = existing?.totalFailures ?: 0,
            lastSuccessAt = nowMs,
            lastFailureAt = existing?.lastFailureAt ?: 0L,
            lastFailureReason = if (nextState == SourceHealthState.DEGRADED) {
                if (tierUsed == ParseTier.TIER3_LLM) "TIER3_FALLBACK" else "COUNT_DROP"
            } else {
                ParseFailureReason.NONE.name
            },
            lastErrorMessage = if (nextState == SourceHealthState.DEGRADED) {
                if (tierUsed == ParseTier.TIER3_LLM) "Použit záložní AI parser (změna struktury)" else "Náhlý pokles počtu nabídek na 0"
            } else {
                ""
            },
            cooldownUntilAt = 0L,
            lastExtractedCount = extractedCount,
            baselineMedianCount = newBaseline,
            lastTierUsed = tierUsed.name
        )
    }

    fun recordFailure(
        existing: SourceHealthEntity?,
        sourceId: String,
        sourceName: String,
        sourceType: String,
        parserVersion: Int,
        reason: ParseFailureReason,
        errorMessage: String,
        cooldownOption: SourceCooldownOption,
        nowMs: Long
    ): SourceHealthEntity {
        val nextConsecutive = (existing?.consecutiveFailures ?: 0) + 1
        val nextTotalFailures = (existing?.totalFailures ?: 0) + 1

        val shouldPause = reason.isHardBlock ||
            reason == ParseFailureReason.TIER3_MODEL_NOT_INSTALLED ||
            nextConsecutive >= TRANSIENT_FAILURES_TO_PAUSE

        val nextState = if (shouldPause) SourceHealthState.PAUSED_COOLDOWN else SourceHealthState.DEGRADED
        val cooldownUntil = if (shouldPause) {
            if (cooldownOption == SourceCooldownOption.MANUAL_ONLY) {
                Long.MAX_VALUE
            } else {
                nowMs + cooldownOption.durationMs
            }
        } else {
            0L
        }

        val cleanMessage = errorMessage.ifBlank { reason.labelCz }.take(200)

        return SourceHealthEntity(
            sourceId = sourceId,
            sourceName = sourceName,
            sourceType = sourceType,
            parserVersion = parserVersion,
            state = nextState.name,
            consecutiveFailures = nextConsecutive,
            totalSuccesses = existing?.totalSuccesses ?: 0,
            totalFailures = nextTotalFailures,
            lastSuccessAt = existing?.lastSuccessAt ?: 0L,
            lastFailureAt = nowMs,
            lastFailureReason = reason.name,
            lastErrorMessage = cleanMessage,
            cooldownUntilAt = cooldownUntil,
            lastExtractedCount = 0,
            baselineMedianCount = existing?.baselineMedianCount ?: 0,
            lastTierUsed = existing?.lastTierUsed ?: ParseTier.NONE.name
        )
    }

    fun retryNow(existing: SourceHealthEntity, nowMs: Long): SourceHealthEntity =
        existing.copy(
            state = SourceHealthState.HEALTHY.name,
            consecutiveFailures = 0,
            cooldownUntilAt = 0L,
            lastFailureReason = ParseFailureReason.NONE.name,
            lastErrorMessage = "",
            lastSuccessAt = existing.lastSuccessAt.takeIf { it > 0L } ?: nowMs
        )

    fun disableByUser(existing: SourceHealthEntity): SourceHealthEntity =
        existing.copy(
            state = SourceHealthState.DISABLED_BY_USER.name,
            cooldownUntilAt = 0L
        )

    fun enableByUser(existing: SourceHealthEntity): SourceHealthEntity =
        existing.copy(
            state = SourceHealthState.HEALTHY.name,
            consecutiveFailures = 0,
            cooldownUntilAt = 0L
        )
}
