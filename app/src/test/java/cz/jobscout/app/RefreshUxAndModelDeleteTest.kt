package cz.jobscout.app

import cz.jobscout.app.data.model.GemmaModelVariant
import cz.jobscout.app.domain.ai.GemmaModelManager
import cz.jobscout.app.domain.background.CheckProgress
import cz.jobscout.app.domain.background.CheckProgressFormatter
import cz.jobscout.app.domain.background.NextCheckFormatter
import cz.jobscout.app.domain.background.NextCheckSchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime

class RefreshUxAndModelDeleteTest {

    @get:Rule
    val tempDir = TemporaryFolder()

    private val prague: ZoneId = ZoneId.of("Europe/Prague")

    private fun epoch(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, prague).toInstant().toEpochMilli()

    // --- NextCheckFormatter ---

    @Test
    fun nextCheck_todayFormatsNaturalTime() {
        val now = epoch(2026, 12, 19, 8, 0)
        val next = epoch(2026, 12, 19, 11, 55)
        val schedule = NextCheckSchedule(scheduled = true, nextRunAtMillis = next, isWifiOnly = true)

        assertEquals("Další kontrola v 11:55", NextCheckFormatter.format(schedule, now, prague, includeWifiHint = false))
        assertEquals("Další kontrola v 11:55 (Wi-Fi)", NextCheckFormatter.format(schedule, now, prague, includeWifiHint = true))
    }

    @Test
    fun nextCheck_tomorrowFormatsZitra() {
        val now = epoch(2026, 12, 19, 22, 15)
        val next = epoch(2026, 12, 20, 8, 0)
        val schedule = NextCheckSchedule(scheduled = true, nextRunAtMillis = next)

        assertEquals("Další kontrola zítra v 8:00", NextCheckFormatter.format(schedule, now, prague))
    }

    @Test
    fun nextCheck_laterDateFormatsDayAndMonth() {
        val now = epoch(2026, 12, 19, 10, 0)
        val next = epoch(2026, 12, 21, 8, 5)
        val schedule = NextCheckSchedule(scheduled = true, nextRunAtMillis = next)

        assertEquals("Další kontrola 21. 12. v 8:05", NextCheckFormatter.format(schedule, now, prague))
    }

    @Test
    fun nextCheck_underTwoMinutesFormatsZaChvili() {
        val now = epoch(2026, 12, 19, 10, 0)
        val next = now + 90_000L
        val schedule = NextCheckSchedule(scheduled = true, nextRunAtMillis = next)

        assertEquals("Další kontrola za chvíli", NextCheckFormatter.format(schedule, now, prague))
    }

    @Test
    fun nextCheck_unscheduledReportsDisabled() {
        val now = epoch(2026, 12, 19, 10, 0)
        val schedule = NextCheckSchedule(scheduled = false, nextRunAtMillis = null)

        assertEquals("Automatické kontroly vypnuty", NextCheckFormatter.format(schedule, now, prague))
    }

    @Test
    fun resolveNextCheckMillis_prefersWorkManagerAndFallsBackToLastCheckPlusInterval() {
        val now = epoch(2026, 12, 19, 10, 0)
        val wmNext = epoch(2026, 12, 19, 12, 30)
        val lastCheck = epoch(2026, 12, 19, 9, 0)

        assertEquals(wmNext, NextCheckFormatter.resolveNextCheckMillis(wmNext, lastCheck, 4, now))
        assertEquals(
            epoch(2026, 12, 19, 13, 0),
            NextCheckFormatter.resolveNextCheckMillis(null, lastCheck, 4, now)
        )
        assertNull(NextCheckFormatter.resolveNextCheckMillis(null, epoch(2026, 12, 19, 4, 0), 4, now))
    }

    // --- CheckProgress & CheckProgressFormatter ---

    @Test
    fun checkProgress_inProgressAndFraction() {
        assertEquals("Aktualizuji nabídky…", CheckProgressFormatter.formatInProgress(null))
        assertEquals("Aktualizuji nabídky…", CheckProgressFormatter.formatInProgress(CheckProgress(0, 0)))
        val p = CheckProgress(done = 5, total = 14)
        assertEquals("Aktualizuji nabídky… 5 z 14 zdrojů", CheckProgressFormatter.formatInProgress(p))
        assertEquals(5f / 14f, p.fraction, 0.0001f)
    }

    @Test
    fun checkProgress_czechPluralsForCompletionSummary() {
        assertEquals("Hotovo · nic nového", CheckProgressFormatter.formatCompletionSummary(0, 0))
        assertEquals("Hotovo · 1 nová nabídka", CheckProgressFormatter.formatCompletionSummary(1, 0))
        assertEquals("Hotovo · 2 nové nabídky", CheckProgressFormatter.formatCompletionSummary(2, 0))
        assertEquals("Hotovo · 4 nové nabídky", CheckProgressFormatter.formatCompletionSummary(4, 0))
        assertEquals("Hotovo · 5 nových nabídek", CheckProgressFormatter.formatCompletionSummary(5, 0))
        assertEquals("Hotovo · 12 nových nabídek", CheckProgressFormatter.formatCompletionSummary(12, 0))
        assertEquals("Hotovo · 1 portál čeká na ověření", CheckProgressFormatter.formatCompletionSummary(0, 1))
        assertEquals("Hotovo · 3 portály čekají na ověření", CheckProgressFormatter.formatCompletionSummary(0, 3))
        assertEquals("Hotovo · 5 portálů čeká na ověření", CheckProgressFormatter.formatCompletionSummary(0, 5))
        assertEquals("Hotovo · 2 nové nabídky · 1 portál čeká na ověření", CheckProgressFormatter.formatCompletionSummary(2, 1))
    }

    // --- Per-variant Gemma model inspection & deletion ---

    @Test
    fun gemmaModel_deletesOnlyTargetedVariant() {
        val dir = tempDir.newFolder("models")
        val e2b = File(dir, GemmaModelVariant.E2B.fileName).apply { writeText("e2b-bytes") }
        val e4b = File(dir, GemmaModelVariant.E4B.fileName).apply { writeText("e4b-bytes") }

        val both = GemmaModelManager.inspectInstalledIn(dir)
        assertTrue(both.isInstalled(GemmaModelVariant.E2B))
        assertTrue(both.isInstalled(GemmaModelVariant.E4B))

        assertTrue(GemmaModelManager.deleteModelIn(dir, GemmaModelVariant.E2B))
        assertFalse(e2b.exists())
        assertTrue(e4b.exists())

        val afterDeleteE2b = GemmaModelManager.inspectInstalledIn(dir)
        assertFalse(afterDeleteE2b.isInstalled(GemmaModelVariant.E2B))
        assertTrue(afterDeleteE2b.isInstalled(GemmaModelVariant.E4B))
        assertEquals(GemmaModelVariant.E4B, afterDeleteE2b.variant)

        assertTrue(GemmaModelManager.deleteModelIn(dir, GemmaModelVariant.E4B))
        val empty = GemmaModelManager.inspectInstalledIn(dir)
        assertFalse(empty.isInstalled(GemmaModelVariant.E4B))
        assertEquals(GemmaModelVariant.NONE, empty.variant)
    }

    // --- Favorites deduplication & snippet metadata backfill ---

    @Test
    fun favorites_sameJobOnJobsCzAndPraceCzCollapsesToSingleCardWithBothSources() {
        val snippet =
            "Referent/referentka zakázek Dnešní nabídka Lokalita:Vyškov-Město Název firmy:ELEKON, s.r.o. Typ úvazku:Plný úvazek Plat:45 000 – 55 000 Kč/měsíc Možnost práce z domova"
        val jobsCz = cz.jobscout.app.data.db.JobListingEntity(
            id = "job_jobs_1",
            portalId = "jobs_cz",
            title = "Referent/referentka zakázek",
            company = "",
            location = "",
            salaryText = "",
            salaryMin = null,
            salaryMax = null,
            url = "https://www.jobs.cz/rpd/123456/",
            snippet = snippet,
            hasHomeOffice = true,
            matchesFilters = true,
            filterReasons = "",
            isFavorite = true,
            fetchedAt = 1000L
        )
        val praceCz = cz.jobscout.app.data.db.JobListingEntity(
            id = "job_prace_1",
            portalId = "prace_cz",
            title = "Referent/referentka zakázek",
            company = "ELEKON, s.r.o.",
            location = "Vyškov-Město",
            salaryText = "",
            salaryMin = null,
            salaryMax = null,
            url = "https://www.prace.cz/nabidka/987654/",
            snippet = "Správa zakázek.",
            hasHomeOffice = false,
            matchesFilters = false,
            filterReasons = "",
            isFavorite = true,
            fetchedAt = 900L
        )

        val collapsed = cz.jobscout.app.domain.dedup.JobDeduplicator.deduplicateFavorites(listOf(jobsCz, praceCz))
        assertEquals(1, collapsed.size)
        val single = collapsed.first()
        assertTrue(single.isFavorite)
        assertTrue(single.hasHomeOffice)
        assertEquals("ELEKON, s.r.o.", single.company)
        assertEquals("Vyškov-Město", single.location)
        assertEquals("45 000 – 55 000 Kč/měsíc", single.salaryText)
        val sources = cz.jobscout.app.domain.dedup.JobDeduplicator.parseMergedSources(single.mergedSourcesJson)
        assertEquals(2, sources.size)
        assertEquals(setOf("jobs_cz", "prace_cz"), sources.map { it.sourceId }.toSet())
    }

    @Test
    fun computeGroupKey_emptyCompanyDoesNotCollideAcrossDifferentUrls() {
        val a = cz.jobscout.app.data.db.JobListingEntity(
            id = "a", portalId = "jobs_cz", title = "Referent/referentka zakázek", company = "", location = "Brno",
            salaryText = "", salaryMin = null, salaryMax = null, url = "https://www.jobs.cz/rpd/1/",
            snippet = "", hasHomeOffice = true, matchesFilters = true, filterReasons = ""
        )
        val b = a.copy(id = "b", portalId = "prace_cz", url = "https://www.prace.cz/nabidka/2/")
        assertFalse(
            cz.jobscout.app.domain.dedup.JobDeduplicator.computeGroupKey(a) ==
                cz.jobscout.app.domain.dedup.JobDeduplicator.computeGroupKey(b)
        )
    }
}
