package cz.jobscout.app

import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.domain.dedup.JobDeduplicator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JobDeduplicatorTest {

    private fun entity(
        id: String,
        portalId: String = "jobs_cz",
        title: String = "Finanční účetní",
        company: String = "Alfa Consulting s.r.o.",
        location: String = "Brno",
        salaryText: String = "",
        salaryMin: Int? = null,
        salaryMax: Int? = null,
        url: String = "https://www.jobs.cz/rpd/123/",
        snippet: String = "",
        hasHomeOffice: Boolean = false,
        isFavorite: Boolean = false,
        isHidden: Boolean = false,
        isRead: Boolean = false,
        userNote: String = "",
        fetchedAt: Long = 1_700_000_000_000L,
        isDirectEmployer: Boolean = false
    ) = JobListingEntity(
        id = id,
        portalId = portalId,
        title = title,
        company = company,
        location = location,
        salaryText = salaryText,
        salaryMin = salaryMin,
        salaryMax = salaryMax,
        url = url,
        snippet = snippet,
        hasHomeOffice = hasHomeOffice,
        matchesFilters = true,
        filterReasons = "",
        isFavorite = isFavorite,
        isHidden = isHidden,
        isRead = isRead,
        userNote = userNote,
        fetchedAt = fetchedAt,
        isDirectEmployer = isDirectEmployer
    )

    @Test
    fun canonicalizeUrlStripsTrackingAndUnwrapsRedirects() {
        val raw1 = "https://WWW.Jobs.cz/rpd/999/?utm_source=jooble&utm_medium=cpc&fbclid=abc123/"
        val raw2 = "https://cz.jooble.org/click?url=https%3A%2F%2Fwww.jobs.cz%2Frpd%2F999%2F%3Fref%3Dagg"
        assertEquals("https://jobs.cz/rpd/999", JobDeduplicator.canonicalizeUrl(raw1))
        assertEquals("https://jobs.cz/rpd/999", JobDeduplicator.canonicalizeUrl(raw2))
    }

    @Test
    fun normalizesCzechDiacriticsLegalFormsAndGenderNoise() {
        val key1 = JobDeduplicator.normalizedIdentityKey(
            company = "Škoda Auto a.s.",
            title = "Finanční účetní (m/ž) – Brno",
            location = "Brno-střed (hybridní)"
        )
        val key2 = JobDeduplicator.normalizedIdentityKey(
            company = "SKODA AUTO, spol. s r.o.",
            title = "Financni ucetni",
            location = "Brno"
        )
        assertEquals(key1, key2)
    }

    @Test
    fun fuzzyMatchesSlightlyRewordedRepostWithin30Days() {
        val now = 1_700_000_000_000L
        val a = entity(
            id = "a",
            portalId = "jobs_cz",
            title = "Senior finanční účetní pro mezinárodní tým",
            company = "Notino s.r.o.",
            location = "Brno",
            url = "https://www.jobs.cz/rpd/1",
            fetchedAt = now
        )
        val b = entity(
            id = "b",
            portalId = "prace_cz",
            title = "Senior finanční účetní mezinárodní tým",
            company = "Notino",
            location = "Brno-město",
            url = "https://www.prace.cz/nabidka/2",
            fetchedAt = now - 5L * 86_400_000L
        )
        val merged = JobDeduplicator.deduplicate(listOf(a, b))
        assertEquals(1, merged.size)
        val sources = JobDeduplicator.parseMergedSources(merged.first().mergedSourcesJson)
        assertEquals(2, sources.size)
    }

    @Test
    fun prefersDirectEmployerAndInheritsMissingMetadataAndUnifiedUserState() {
        val direct = entity(
            id = "dir1",
            portalId = "company:notino",
            title = "Finanční účetní",
            company = "Notino s.r.o.",
            location = "Brno",
            salaryText = "",
            salaryMin = null,
            url = "https://kariera.notino.cz/ucetni",
            snippet = "Krátký popis",
            hasHomeOffice = false,
            isFavorite = false,
            isRead = true,
            isDirectEmployer = true
        )
        val agg = entity(
            id = "agg1",
            portalId = "jobs_cz",
            title = "Finanční účetní (m/ž)",
            company = "Notino",
            location = "Brno",
            salaryText = "55 000 – 65 000 Kč",
            salaryMin = 55_000,
            salaryMax = 65_000,
            url = "https://www.jobs.cz/rpd/555",
            snippet = "Podrobný popis pozice s možností home office a 5 týdny dovolené.",
            hasHomeOffice = true,
            isFavorite = true,
            isRead = false,
            userNote = "Zajímavé"
        )

        val result = JobDeduplicator.deduplicate(listOf(agg, direct))
        assertEquals(1, result.size)
        val primary = result.first()
        assertEquals("dir1", primary.id)
        assertTrue(primary.isDirectEmployer)
        assertEquals("55 000 – 65 000 Kč", primary.salaryText)
        assertEquals(55_000, primary.salaryMin)
        assertEquals(65_000, primary.salaryMax)
        assertTrue(primary.hasHomeOffice)
        assertTrue(primary.isFavorite)
        assertFalse(primary.isRead) // read only if all copies are read
        assertEquals("Zajímavé", primary.userNote)
        assertTrue(primary.dedupGroupKey.startsWith("grp_"))

        val sources = JobDeduplicator.parseMergedSources(primary.mergedSourcesJson)
        assertEquals(2, sources.size)
        assertTrue(sources.first().directEmployer)
    }
}
