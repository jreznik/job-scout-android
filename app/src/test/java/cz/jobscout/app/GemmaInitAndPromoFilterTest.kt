package cz.jobscout.app

import cz.jobscout.app.data.JobScoutRepository
import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.domain.ai.InMemoryNativeCrashStore
import cz.jobscout.app.domain.ai.LiteRtBackendKind
import cz.jobscout.app.domain.ai.LiteRtInitPolicy
import cz.jobscout.app.domain.ai.NativeCrashCircuitBreaker
import cz.jobscout.app.domain.fetcher.PortalHtmlParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class GemmaInitAndPromoFilterTest {

    @Test
    fun versionTagBumpedTo0210AndIsolatesCacheDirectory() {
        assertEquals("litertlm-0.21.0", NativeCrashCircuitBreaker.LITERTLM_VERSION_TAG)

        val base = File("/tmp/jobscout-cache")
        val vDir = LiteRtInitPolicy.versionedCacheDir(base, NativeCrashCircuitBreaker.LITERTLM_VERSION_TAG)
        assertEquals(File(base, "litertlm-0.21.0"), vDir)

        // Upgrading from 0.16.1 does not inherit old crash sentinel
        val store = InMemoryNativeCrashStore()
        val oldBreaker = NativeCrashCircuitBreaker(store, "litertlm-0.16.1")
        oldBreaker.beginNativeCall(oldBreaker.modelKey("/data/gemma-4-E2B-it.litertlm"))

        val newBreaker = NativeCrashCircuitBreaker(store, NativeCrashCircuitBreaker.LITERTLM_VERSION_TAG)
        assertFalse(newBreaker.isTripped(newBreaker.modelKey("/data/gemma-4-E2B-it.litertlm")))
    }

    @Test
    fun attemptPlanTriesGpuCacheThenGpuNoCacheThenCpuCacheThenCpuNoCache() {
        val plan = LiteRtInitPolicy.buildAttemptPlan(LiteRtBackendKind.GPU)
        assertEquals(4, plan.size)
        assertEquals(LiteRtBackendKind.GPU, plan[0].backend)
        assertTrue(plan[0].useCacheDir)
        assertFalse(plan[0].wipeCacheBeforeAttempt)

        assertEquals(LiteRtBackendKind.GPU, plan[1].backend)
        assertFalse(plan[1].useCacheDir)
        assertTrue(plan[1].wipeCacheBeforeAttempt)

        assertEquals(LiteRtBackendKind.CPU, plan[2].backend)
        assertTrue(plan[2].useCacheDir)
        assertFalse(plan[2].wipeCacheBeforeAttempt)

        assertEquals(LiteRtBackendKind.CPU, plan[3].backend)
        assertFalse(plan[3].useCacheDir)
        assertTrue(plan[3].wipeCacheBeforeAttempt)
    }

    @Test
    fun fallbackWipesCacheAndFallsBackFromGpuToCpu() {
        val plan = LiteRtInitPolicy.buildAttemptPlan(LiteRtBackendKind.GPU)
        val cacheDir = File("/tmp/jobscout-test-litertlm-0.21.0")
        var wipeCount = 0
        val seenAttempts = mutableListOf<String>()

        val (winner, engineObj) = LiteRtInitPolicy.initializeWithFallback(
            plan = plan,
            versionedCacheDir = cacheDir,
            wipeDir = { wipeCount++ },
            prepareDir = { }
        ) { attempt, dir ->
            seenAttempts += "${attempt.backend.label}:${dir != null}"
            if (attempt.backend == LiteRtBackendKind.GPU) {
                throw IllegalStateException("OpenCL kernel build failed")
            }
            "CPU-ENGINE-OK"
        }

        assertEquals("CPU-ENGINE-OK", engineObj)
        assertEquals(LiteRtBackendKind.CPU, winner.backend)
        assertTrue(winner.useCacheDir)
        assertEquals(1, wipeCount)
        assertEquals(listOf("GPU:true", "GPU:false", "CPU:true"), seenAttempts)
    }

    @Test
    fun fallbackSurfacesCombinedGpuAndCpuDiagnosticsWhenAllAttemptsFail() {
        val plan = LiteRtInitPolicy.buildAttemptPlan(LiteRtBackendKind.GPU)
        val cacheDir = File("/tmp/jobscout-test-fail")
        try {
            LiteRtInitPolicy.initializeWithFallback(
                plan = plan,
                versionedCacheDir = cacheDir,
                wipeDir = { },
                prepareDir = { }
            ) { attempt, _ ->
                if (attempt.backend == LiteRtBackendKind.GPU) {
                    throw RuntimeException("Failed to create engine: GPU delegate unavailable")
                } else {
                    throw RuntimeException("Failed to create engine: XNNPACK weight mismatch")
                }
            }
            fail("Expected IllegalStateException when all attempts fail")
        } catch (e: IllegalStateException) {
            val formatted = LiteRtInitPolicy.formatFailureMessage("Lokální model Gemma 4 selhal: ", e)
            assertTrue("Should keep full GPU reason: $formatted", formatted.contains("GPU delegate unavailable"))
            assertTrue("Should keep full CPU reason: $formatted", formatted.contains("XNNPACK weight mismatch"))
        }
    }

    @Test
    fun fallbackDoesNotSwallowOutOfMemoryError() {
        val plan = LiteRtInitPolicy.buildAttemptPlan(LiteRtBackendKind.GPU)
        try {
            LiteRtInitPolicy.initializeWithFallback(
                plan = plan,
                versionedCacheDir = File("/tmp/oom"),
                wipeDir = { },
                prepareDir = { }
            ) { _, _ ->
                throw OutOfMemoryError("Direct buffer OOM")
            }
            fail("OutOfMemoryError must propagate")
        } catch (_: OutOfMemoryError) {
            // Expected
        }
    }

    @Test
    fun formatFailureMessagePreservesLongLiteRtErrorUpTo420CharsAndRedactsSecrets() {
        val longNativeMsg =
            "Failed to create engine: UNKNOWN: ERROR: [third_party/odml/litert_lm/runtime/executor/llm_litert_compiled_model_executor.cc:412] " +
                "Unsupported model section version or missing externalized weights for gemma-4-E2B-it.litertlm (Bearer secret_token_1234567890)"
        val formatted = LiteRtInitPolicy.formatFailureMessage(
            "Lokální model Gemma 4 selhal: ",
            RuntimeException(longNativeMsg)
        )
        assertTrue(formatted.length > 120)
        assertTrue(formatted.contains("llm_litert_compiled_model_executor.cc:412"))
        assertTrue(formatted.contains("missing externalized weights"))
        assertFalse(formatted.contains("secret_token_1234567890"))
        assertTrue(formatted.contains("[REDACTED]"))

        val hugeMsg = "X".repeat(600)
        val clipped = LiteRtInitPolicy.formatFailureMessage("Chyba: ", RuntimeException(hugeMsg))
        assertEquals("Chyba: ".length + LiteRtInitPolicy.MAX_ERROR_CHARS, clipped.length)
        assertTrue(clipped.endsWith("…"))
    }

    @Test
    fun praceCzJobAlertPromoBannerIsFilteredOutWhileRealJobsRemain() {
        val html = """
            <html><body>
              <ul>
                <li class="search-result__advert">
                  <h3 class="search-result__advert__title">
                    <a class="search-result__advert__title__link" href="/nabidka/2000111222/">Účetní junior / administrativa</a>
                  </h3>
                  <div class="search-result__advert__company">Brno Finance s.r.o.</div>
                  <div class="search-result__advert__locality">Brno-střed</div>
                  <div class="search-result__advert__salary">42 000 Kč</div>
                </li>
                <li class="search-result__advert">
                  <h3 class="search-result__advert__title">
                    <a href="/agent/vytvorit/">Nechte si zasílat novinky podle vašich kritérií:</a>
                  </h3>
                  <p>Dostávejte nové nabídky práce přímo do e-mailu.</p>
                </li>
                <li class="search-result__advert">
                  <h3 class="search-result__advert__title">
                    <a href="/hlidaci-pes/">Hlídací pes nových nabídek</a>
                  </h3>
                </li>
              </ul>
            </body></html>
        """.trimIndent()

        val listings = PortalHtmlParser.parse(
            portal = PortalId.PRACE_CZ,
            html = html,
            baseUrl = "https://www.prace.cz/nabidky/jihomoravsky-kraj/"
        )

        assertEquals(1, listings.size)
        assertEquals("Účetní junior / administrativa", listings.first().title)
        assertEquals("Brno Finance s.r.o.", listings.first().company)
        assertNull(listings.firstOrNull { it.title.contains("Nechte si zasílat", ignoreCase = true) })
        assertTrue(PortalHtmlParser.isNonJobPromoOrBoilerplate("Nechte si zasílat novinky podle vašich kritérií:", "https://www.prace.cz/nabidky/"))
        assertTrue(PortalHtmlParser.isNonJobPromoOrBoilerplate("Vytvořit hlídacího psa", "https://www.jobs.cz/prace/"))
        assertFalse(PortalHtmlParser.isNonJobPromoOrBoilerplate("Konzultant kybernetické bezpečnosti", "https://www.prace.cz/nabidka/12345/"))
    }

    @Test
    fun repositoryFilterRemovesStalePersistedPraceCzPromoRowWhileKeepingRealJobs() {
        val stalePromo = JobListingEntity(
            id = "stale-prace-promo-1",
            portalId = PortalId.PRACE_CZ.id,
            title = "Nechte si zasílat novinky podle vašich kritérií:",
            company = "",
            location = "",
            salaryText = "",
            salaryMin = null,
            salaryMax = null,
            url = "https://www.prace.cz/nabidky/jihomoravsky-kraj/",
            snippet = "Dostávejte nové nabídky e-mailem",
            hasHomeOffice = false,
            matchesFilters = true,
            filterReasons = "",
            isFavorite = false,
            isHidden = false,
            isRead = false,
            userNote = "",
            fetchedAt = 1_700_000_000_000L
        )
        val realJob = stalePromo.copy(
            id = "real-prace-job-1",
            title = "Security Engineer (CRA / Linux)",
            company = "Red Hat Czech",
            location = "Brno",
            url = "https://www.prace.cz/nabidka/2000999888/",
            snippet = "Kybernetická bezpečnost a otevřené technologie"
        )

        val cleaned = JobScoutRepository.filterOutNonJobPromo(listOf(stalePromo, realJob))
        assertEquals(1, cleaned.size)
        assertEquals("real-prace-job-1", cleaned.first().id)
    }
}
