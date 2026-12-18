package cz.jobscout.app.domain.antiblock

import cz.jobscout.app.data.db.PortalStateEntity
import cz.jobscout.app.data.model.PortalId
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.min
import kotlin.random.Random

sealed class FetchDecision {
    data class Allow(val waitMs: Long, val userAgent: String) : FetchDecision()
    data class Skip(val reasonCz: String) : FetchDecision()
}

/**
 * Human-like anti-blocking policy:
 * - Per-portal minimum interval 30–60s + random jitter
 * - Daily request cap per portal
 * - Exponential backoff on 429/503/CAPTCHA
 * - Persistent circuit breaker pausing a portal 6–24h after repeated blocks
 * - Consistent Android Chrome UA for authenticated portals; gentle realistic UA rotation for public portals
 */
class AntiBlockPolicy(
    private val minIntervalMs: Long = 35_000L,
    private val maxJitterMs: Long = 25_000L,
    private val dailyCapPerPortal: Int = 24,
    private val blocksToTripCircuit: Int = 2,
    private val basePauseHours: Long = 6L,
    private val maxPauseHours: Long = 24L,
    private val random: Random = Random.Default
) {
    companion object {
        const val CONSISTENT_ANDROID_CHROME_UA =
            "Mozilla/5.0 (Linux; Android 14; motorola edge 40) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.6478.122 Mobile Safari/537.36"

        val PUBLIC_UA_POOL = listOf(
            CONSISTENT_ANDROID_CHROME_UA,
            "Mozilla/5.0 (Linux; Android 13; Moto G73 5G) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.6422.165 Mobile Safari/537.36",
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.6478.134 Mobile Safari/537.36"
        )

        private val CAPTCHA_MARKERS = listOf(
            "captcha", "g-recaptcha", "hcaptcha", "cf-challenge",
            "just a moment...", "unusual traffic", "verify you are human",
            "access denied", "too many requests"
        )

        private val DAY_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    }

    fun dayKey(nowMs: Long): String =
        Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault()).format(DAY_FORMATTER)

    fun userAgentFor(portal: PortalId): String =
        if (portal.requiresLogin) {
            CONSISTENT_ANDROID_CHROME_UA
        } else {
            PUBLIC_UA_POOL[random.nextInt(PUBLIC_UA_POOL.size)]
        }

    fun canRequest(portal: PortalId, state: PortalStateEntity, nowMs: Long): FetchDecision {
        if (!state.enabled) {
            return FetchDecision.Skip("Portál je vypnutý")
        }

        if (state.pausedUntilMs > nowMs) {
            val hoursLeft = ((state.pausedUntilMs - nowMs) / 3_600_000L) + 1
            return FetchDecision.Skip("Dočasně pozastaveno jističem (~${hoursLeft} h) kvůli ochraně účtu")
        }

        val today = dayKey(nowMs)
        val usedToday = if (state.requestsDayKey == today) state.requestsToday else 0
        if (usedToday >= dailyCapPerPortal) {
            return FetchDecision.Skip("Dosažen denní šetrný limit ($dailyCapPerPortal požadavků)")
        }

        val elapsed = nowMs - state.lastRequestAt
        val jitter = if (maxJitterMs > 0) random.nextLong(0, maxJitterMs) else 0L
        val requiredInterval = minIntervalMs + jitter
        val waitMs = if (state.lastRequestAt > 0 && elapsed < requiredInterval) {
            requiredInterval - elapsed
        } else {
            0L
        }

        return FetchDecision.Allow(waitMs = waitMs, userAgent = userAgentFor(portal))
    }

    fun isBlockedResponse(httpCode: Int, bodySnippet: String): Boolean {
        if (httpCode == 429 || httpCode == 503 || httpCode == 403) return true
        val lower = bodySnippet.lowercase()
        return CAPTCHA_MARKERS.any { lower.contains(it) }
    }

    fun recordSuccess(state: PortalStateEntity, nowMs: Long, foundCount: Int): PortalStateEntity {
        val today = dayKey(nowMs)
        val usedToday = if (state.requestsDayKey == today) state.requestsToday + 1 else 1
        return state.copy(
            lastCheckAt = nowMs,
            lastSuccessAt = nowMs,
            lastRequestAt = nowMs,
            requestsToday = usedToday,
            requestsDayKey = today,
            consecutiveBlocks = 0,
            pausedUntilMs = 0L,
            lastStatusMessage = "V pořádku (staženo $foundCount nabídek)"
        )
    }

    fun recordBlock(state: PortalStateEntity, nowMs: Long, httpCode: Int): PortalStateEntity {
        val today = dayKey(nowMs)
        val usedToday = if (state.requestsDayKey == today) state.requestsToday + 1 else 1
        val newBlocks = state.consecutiveBlocks + 1

        val pauseMs = if (newBlocks >= blocksToTripCircuit) {
            val multiplier = 1L shl min(newBlocks - blocksToTripCircuit, 2)
            val hours = min(basePauseHours * multiplier, maxPauseHours)
            hours * 3_600_000L
        } else {
            15L * 60_000L
        }

        val pausedUntil = nowMs + pauseMs
        val statusMsg = if (newBlocks >= blocksToTripCircuit) {
            val hours = pauseMs / 3_600_000L
            "Pozastaveno na ${hours} h (ochrana účtu, kód $httpCode)"
        } else {
            "Zpomaleno na 15 min (server vrátil $httpCode)"
        }

        return state.copy(
            lastCheckAt = nowMs,
            lastRequestAt = nowMs,
            requestsToday = usedToday,
            requestsDayKey = today,
            consecutiveBlocks = newBlocks,
            pausedUntilMs = pausedUntil,
            lastStatusMessage = statusMsg
        )
    }

    fun recordNetworkError(state: PortalStateEntity, nowMs: Long, message: String): PortalStateEntity {
        return state.copy(
            lastCheckAt = nowMs,
            lastRequestAt = nowMs,
            lastStatusMessage = "Chyba připojení: ${message.take(60)}"
        )
    }
}
