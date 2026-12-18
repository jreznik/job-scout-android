package cz.jobscout.app.domain.scoring

import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.JobSortOption
import cz.jobscout.app.data.model.TextNorm
import cz.jobscout.app.domain.dedup.JobDeduplicator
import cz.jobscout.app.domain.filter.JobFilterEngine

data class JobScoreResult(
    val score: Int,
    val reasons: List<String>,
    val dealBreakerTriggered: Boolean = false
)

/**
 * Deterministic 0..100 per-listing scoring engine based on the active [FilterConfig]
 * (field + custom keyword relevance, must-have / nice-to-have / deal-breaker rules,
 * salary, location, Home office, direct employer preference, and freshness) + listing sorting.
 */
object JobScoringEngine {

    fun score(
        job: JobListingEntity,
        config: FilterConfig,
        nowMs: Long = System.currentTimeMillis()
    ): JobScoreResult {
        val fullWords = TextNorm.words(
            listOf(job.title, job.company, job.location, job.snippet, job.salaryText).joinToString(" ")
        )
        val titleWords = TextNorm.words(job.title)

        // 1. Deal-breaker check (Vyloučit) -> immediate 0
        val triggeredDealBreaker = config.dealBreakerKeywords
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .firstOrNull { kw -> TextNorm.matchesKeyword(fullWords, kw) }
        if (triggeredDealBreaker != null) {
            return JobScoreResult(
                score = 0,
                reasons = listOf("Vyloučeno: $triggeredDealBreaker"),
                dealBreakerTriggered = true
            )
        }

        var points = 45
        val reasons = mutableListOf<String>()

        // 1b. Domain & keyword relevance boost (prioritizes title + intersection hits)
        val selectedFields = config.fields()
        val fieldHitTitle = selectedFields.any { f -> f.keywords.any { kw -> TextNorm.matchesKeyword(titleWords, kw) } }
        val fieldHitAny = fieldHitTitle || selectedFields.any { f -> f.keywords.any { kw -> TextNorm.matchesKeyword(fullWords, kw) } }

        val customTerms = (config.fieldKeywords + config.customPositiveKeywords)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        val customHitTitle = customTerms.any { kw -> JobFilterEngine.matchesKeywordOrSynonym(titleWords, kw) }
        val customHitAny = customHitTitle || customTerms.any { kw -> JobFilterEngine.matchesKeywordOrSynonym(fullWords, kw) }

        if (selectedFields.isNotEmpty() && customTerms.isNotEmpty()) {
            if (fieldHitAny && customHitAny) {
                points += if (fieldHitTitle || customHitTitle) 24 else 16
                reasons += "Přesná shoda oboru a zaměření"
            } else if (fieldHitAny || customHitAny) {
                points -= 12
            }
        } else if (selectedFields.isNotEmpty() && fieldHitAny) {
            points += if (fieldHitTitle) 12 else 6
            reasons += "Shoda s oborem"
        } else if (customTerms.isNotEmpty() && customHitAny) {
            points += if (customHitTitle) 14 else 8
            reasons += "Shoda klíčového slova"
        }

        // 2. Must-have keywords (Musí platit)
        val mustHaves = config.mustHaveKeywords.map { it.trim() }.filter { it.isNotEmpty() }
        if (mustHaves.isNotEmpty()) {
            val matched = mustHaves.count { kw ->
                JobFilterEngine.matchesKeywordOrSynonym(fullWords, kw)
            }
            if (matched == mustHaves.size) {
                points += 18
                reasons += "Splňuje povinná pravidla"
            } else {
                val missing = mustHaves.size - matched
                points -= (missing * 18).coerceAtMost(36)
                reasons += "Chybí povinné ($missing)"
            }
        }

        // 3. Nice-to-have keywords (Výhoda)
        val niceToHaves = config.niceToHaveKeywords.map { it.trim() }.filter { it.isNotEmpty() }
        if (niceToHaves.isNotEmpty()) {
            val matched = niceToHaves.filter { kw ->
                JobFilterEngine.matchesKeywordOrSynonym(fullWords, kw)
            }
            if (matched.isNotEmpty()) {
                val bonus = (matched.size * 7).coerceAtMost(15)
                points += bonus
                reasons += "Výhoda: " + matched.first()
            }
        }

        // 4. Salary match
        val bestSalary = job.salaryMax ?: job.salaryMin
        if (bestSalary != null) {
            if (config.salaryFilterEnabled && bestSalary >= config.minSalaryCzk) {
                val ratio = bestSalary.toDouble() / config.minSalaryCzk.coerceAtLeast(1)
                points += if (ratio >= 1.2) 15 else 11
                reasons += if (ratio >= 1.2) "Nadprůměrná mzda" else "Mzda v rozmezí"
            } else if (!config.salaryFilterEnabled) {
                points += 8
                reasons += "Uvedena mzda"
            } else {
                points -= 8
            }
        }

        // 5. Home office match
        if (job.hasHomeOffice) {
            points += if (config.homeOfficeModes.isNotEmpty() || config.allowWiderAreaWithHomeOffice) 10 else 6
            reasons += "Home office"
        }

        // 6. Direct employer bonus
        val isDirect = job.isDirectEmployer || job.portalId.startsWith("company:")
        if (isDirect) {
            points += 9
            reasons += "Přímo od firmy"
        }

        // 7. Location match bonus
        val locLower = JobDeduplicator.stripDiacritics(job.location).lowercase()
        val cityHit = config.localityCities.any { city ->
            val normCity = JobDeduplicator.stripDiacritics(city).lowercase()
            normCity.isNotEmpty() && locLower.contains(normCity)
        }
        if (cityHit || config.wholeCzechia) {
            points += 8
        }

        // 8. Freshness bonus (within 24h / 72h)
        val ageHours = ((nowMs - job.fetchedAt).coerceAtLeast(0L)) / 3_600_000L
        if (ageHours <= 24L) {
            points += 6
            reasons += "Nové (dnes)"
        } else if (ageHours <= 72L) {
            points += 3
        } else if (ageHours > 24L * 14L) {
            points -= 5
        }

        val finalScore = points.coerceIn(0, 100)
        val topReasons = reasons.distinct().take(3)
        return JobScoreResult(
            score = finalScore,
            reasons = if (topReasons.isEmpty()) listOf("Shoda s profilem") else topReasons,
            dealBreakerTriggered = false
        )
    }

    fun sortJobs(jobs: List<JobListingEntity>, sortOption: JobSortOption): List<JobListingEntity> =
        when (sortOption) {
            JobSortOption.MATCH_SCORE -> jobs.sortedWith(
                compareByDescending<JobListingEntity> { it.matchScore }
                    .thenByDescending { it.fetchedAt }
            )
            JobSortOption.NEWEST -> jobs.sortedWith(
                compareByDescending<JobListingEntity> { it.fetchedAt }
                    .thenByDescending { it.matchScore }
            )
            JobSortOption.SALARY_DESC -> jobs.sortedWith(
                compareByDescending<JobListingEntity> { it.salaryMax ?: it.salaryMin ?: -1 }
                    .thenByDescending { it.matchScore }
                    .thenByDescending { it.fetchedAt }
            )
        }
}
