package cz.jobscout.app

import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.JobSortOption
import cz.jobscout.app.domain.scoring.JobScoringEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JobScoringEngineTest {

    private fun job(
        id: String,
        title: String = "Finanční účetní",
        salaryMin: Int? = 50_000,
        salaryMax: Int? = 60_000,
        hasHomeOffice: Boolean = true,
        isDirect: Boolean = false,
        snippet: String = "Práce v SAP, angličtina výhodou, multisport",
        fetchedAt: Long = 1_700_000_000_000L,
        matchScore: Int = 0
    ) = JobListingEntity(
        id = id,
        portalId = if (isDirect) "company:firma" else "jobs_cz",
        title = title,
        company = "Firma a.s.",
        location = "Brno",
        salaryText = if (salaryMin != null) "$salaryMin Kč" else "",
        salaryMin = salaryMin,
        salaryMax = salaryMax,
        url = "https://example.invalid/$id",
        snippet = snippet,
        hasHomeOffice = hasHomeOffice,
        matchesFilters = true,
        filterReasons = "",
        fetchedAt = fetchedAt,
        isDirectEmployer = isDirect,
        matchScore = matchScore
    )

    @Test
    fun scoresHighWhenMustHaveNiceToHaveDirectAndSalaryMatch() {
        val now = 1_700_000_000_000L
        val cfg = FilterConfig.defaults().copy(
            mustHaveKeywords = listOf("SAP"),
            niceToHaveKeywords = listOf("multisport", "angličtina"),
            dealBreakerKeywords = listOf("call centrum"),
            minSalaryCzk = 45_000
        )
        val res = JobScoringEngine.score(
            job("1", salaryMin = 55_000, salaryMax = 65_000, hasHomeOffice = true, isDirect = true, fetchedAt = now - 3_600_000L),
            cfg,
            now
        )
        assertFalse(res.dealBreakerTriggered)
        assertTrue("Expected high score >= 85, got " + res.score, res.score >= 85)
        assertTrue(res.reasons.isNotEmpty())
        assertTrue(res.reasons.size in 1..4)
    }

    @Test
    fun dealBreakerForcesScoreZero() {
        val cfg = FilterConfig.defaults().copy(dealBreakerKeywords = listOf("call centrum"))
        val res = JobScoringEngine.score(
            job("2", snippet = "Práce v call centrum na směny"),
            cfg
        )
        assertTrue(res.dealBreakerTriggered)
        assertEquals(0, res.score)
        assertTrue(res.reasons.first().contains("Vyloučeno"))
    }

    @Test
    fun missingMustHaveReducesScore() {
        val cfg = FilterConfig.defaults().copy(mustHaveKeywords = listOf("SAP", "IFRS"))
        val withAll = JobScoringEngine.score(job("a", snippet = "SAP a IFRS nutností"), cfg)
        val missingBoth = JobScoringEngine.score(job("b", snippet = "Běžná administrativa"), cfg)
        assertTrue(withAll.score > missingBoth.score + 20)
    }

    @Test
    fun sortsByScoreNewestAndSalary() {
        val j1 = job("j1", salaryMax = 45_000, fetchedAt = 100L, matchScore = 92)
        val j2 = job("j2", salaryMax = 75_000, fetchedAt = 200L, matchScore = 65)
        val j3 = job("j3", salaryMax = 55_000, fetchedAt = 300L, matchScore = 80)

        assertEquals(listOf("j1", "j3", "j2"), JobScoringEngine.sortJobs(listOf(j1, j2, j3), JobSortOption.MATCH_SCORE).map { it.id })
        assertEquals(listOf("j3", "j2", "j1"), JobScoringEngine.sortJobs(listOf(j1, j2, j3), JobSortOption.NEWEST).map { it.id })
        assertEquals(listOf("j2", "j3", "j1"), JobScoringEngine.sortJobs(listOf(j1, j2, j3), JobSortOption.SALARY_DESC).map { it.id })
    }
}
