package cz.jobscout.app

import cz.jobscout.app.data.db.PortalStateEntity
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.domain.antiblock.AntiBlockPolicy
import cz.jobscout.app.domain.antiblock.FetchDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class AntiBlockPolicyTest {
    private val policy = AntiBlockPolicy(
        minIntervalMs = 35_000L,
        maxJitterMs = 10_000L,
        dailyCapPerPortal = 3,
        blocksToTripCircuit = 2,
        basePauseHours = 6L,
        maxPauseHours = 24L,
        random = Random(42)
    )

    @Test
    fun authenticatedPortalsUseConsistentUserAgent() {
        val ua1 = policy.userAgentFor(PortalId.JOBS_CZ)
        val ua2 = policy.userAgentFor(PortalId.PRACE_CZ)
        assertEquals(AntiBlockPolicy.CONSISTENT_ANDROID_CHROME_UA, ua1)
        assertEquals(AntiBlockPolicy.CONSISTENT_ANDROID_CHROME_UA, ua2)
    }

    @Test
    fun enforcesRateLimitAndDailyCap() {
        val now = 1_700_000_000_000L
        var state = PortalStateEntity(portalId = PortalId.JOBS_CZ.id, enabled = true)

        val d1 = policy.canRequest(PortalId.JOBS_CZ, state, now)
        assertTrue(d1 is FetchDecision.Allow)
        assertEquals(0L, (d1 as FetchDecision.Allow).waitMs)

        state = policy.recordSuccess(state, now, 5)
        val d2 = policy.canRequest(PortalId.JOBS_CZ, state, now + 5_000L)
        assertTrue(d2 is FetchDecision.Allow)
        assertTrue((d2 as FetchDecision.Allow).waitMs >= 30_000L)

        // Hit daily cap (3)
        state = policy.recordSuccess(state, now + 60_000L, 5)
        state = policy.recordSuccess(state, now + 120_000L, 5)
        val dCap = policy.canRequest(PortalId.JOBS_CZ, state, now + 180_000L)
        assertTrue(dCap is FetchDecision.Skip)
    }

    @Test
    fun tripsCircuitBreakerOnRepeatedBlocksAndDetectsCaptcha() {
        assertTrue(policy.isBlockedResponse(429, ""))
        assertTrue(policy.isBlockedResponse(503, ""))
        assertTrue(policy.isBlockedResponse(200, "Please complete g-recaptcha to continue"))

        val now = 1_700_000_000_000L
        var state = PortalStateEntity(portalId = PortalId.LINKEDIN.id, enabled = true)

        // First block -> 15 min backoff
        state = policy.recordBlock(state, now, 429)
        assertEquals(1, state.consecutiveBlocks)
        assertEquals(now + 15L * 60_000L, state.pausedUntilMs)

        // Second consecutive block -> 6h circuit breaker
        state = policy.recordBlock(state, now + 1_000_000L, 429)
        assertEquals(2, state.consecutiveBlocks)
        assertEquals(now + 1_000_000L + 6L * 3_600_000L, state.pausedUntilMs)

        val decision = policy.canRequest(PortalId.LINKEDIN, state, now + 2_000_000L)
        assertTrue(decision is FetchDecision.Skip)
    }
}
