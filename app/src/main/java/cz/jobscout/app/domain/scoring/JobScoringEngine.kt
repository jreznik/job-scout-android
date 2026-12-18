package cz.jobscout.app.domain.scoring

import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.JobSortOption
import cz.jobscout.app.data.model.TextNorm
import cz.jobscout.app.domain.dedup.JobDeduplicator
import cz.jobscout.app.domain.filter.CzechCities
import cz.jobscout.app.domain.filter.JobFilterEngine
import cz.jobscout.app.domain.filter.SalaryParser
import kotlin.math.roundToInt

data class JobScoreResult(
    val score: Int,
    val reasons: List<String>,
    val dealBreakerTriggered: Boolean = false
)

/**
 * Deterministic 0..100 per-listing scoring engine based on the active [FilterConfig]
 * (field + custom keyword relevance, must-have / nice-to-have / deal-breaker rules,
 * salary, location/distance, Home office, direct employer preference, and freshness)
 * + concrete Czech relevance reasons for first-glance display on job cards.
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

        // 1b. Domain & keyword relevance boost with concrete matched names
        val selectedFields = config.fields()
        val matchedFieldsTitle = selectedFields.filter { f -> f.keywords.any { kw -> TextNorm.matchesKeyword(titleWords, kw) } }
        val matchedFieldsAny = selectedFields.filter { f -> f.keywords.any { kw -> TextNorm.matchesKeyword(fullWords, kw) } }
        val fieldHitTitle = matchedFieldsTitle.isNotEmpty()
        val fieldHitAny = matchedFieldsAny.isNotEmpty()

        val customTerms = (config.fieldKeywords + config.customPositiveKeywords)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        val matchedCustomTitle = customTerms.filter { kw -> JobFilterEngine.matchesKeywordOrSynonym(titleWords, kw) }
        val matchedCustomAny = customTerms.filter { kw -> JobFilterEngine.matchesKeywordOrSynonym(fullWords, kw) }
        val customHitTitle = matchedCustomTitle.isNotEmpty()
        val customHitAny = matchedCustomAny.isNotEmpty()

        val primaryMatchedKw = (matchedCustomTitle.firstOrNull() ?: matchedCustomAny.firstOrNull())
        val primaryMatchedField = (matchedFieldsTitle.firstOrNull() ?: matchedFieldsAny.firstOrNull())

        if (selectedFields.isNotEmpty() && customTerms.isNotEmpty()) {
            if (fieldHitAny && customHitAny) {
                points += if (fieldHitTitle || customHitTitle) 24 else 16
                if (primaryMatchedKw != null) reasons += "Shoda: $primaryMatchedKw"
                if (primaryMatchedField != null) reasons += "Obor: ${primaryMatchedField.label}"
            } else if (fieldHitAny || customHitAny) {
                points -= 12
                if (primaryMatchedKw != null) reasons += "Shoda: $primaryMatchedKw"
                if (primaryMatchedField != null) reasons += "Obor: ${primaryMatchedField.label}"
            }
        } else if (selectedFields.isNotEmpty() && fieldHitAny) {
            points += if (fieldHitTitle) 12 else 6
            if (primaryMatchedField != null) reasons += "Obor: ${primaryMatchedField.label}"
        } else if (customTerms.isNotEmpty() && customHitAny) {
            points += if (customHitTitle) 14 else 8
            if (primaryMatchedKw != null) reasons += "Shoda: $primaryMatchedKw"
        }

        // 2. Must-have keywords (Musí platit)
        val mustHaves = config.mustHaveKeywords.map { it.trim() }.filter { it.isNotEmpty() }
        if (mustHaves.isNotEmpty()) {
            val matchedList = mustHaves.filter { kw ->
                JobFilterEngine.matchesKeywordOrSynonym(fullWords, kw)
            }
            if (matchedList.size == mustHaves.size) {
                points += 18
                reasons += "Shoda: " + matchedList.first()
            } else {
                val missing = mustHaves.size - matchedList.size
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

        // 4. Location / distance reason
        val locLower = JobDeduplicator.stripDiacritics(job.location).lowercase()
        val matchedCity = config.localityCities.firstOrNull { city ->
            val normCity = JobDeduplicator.stripDiacritics(city).lowercase()
            normCity.isNotEmpty() && locLower.contains(normCity)
        }
        if (config.radiusEnabled && config.residenceLat != null && config.residenceLng != null) {
            val place = CzechCities.locate(job.location, job.title + " " + job.snippet)
            if (place != null) {
                val km = CzechCities.haversineKm(config.residenceLat, config.residenceLng, place.lat, place.lng).roundToInt()
                points += 8
                reasons += "${place.name} · $km km"
            }
        } else if (matchedCity != null) {
            points += 8
            val displayCity = matchedCity.trim().replaceFirstChar { it.uppercase() }
            reasons += displayCity
        } else if (config.wholeCzechia) {
            points += 8
        }

        // 5. Salary match
        val bestSalary = job.salaryMax ?: job.salaryMin
        if (bestSalary != null) {
            if (config.salaryFilterEnabled && bestSalary >= config.minSalaryCzk) {
                val ratio = bestSalary.toDouble() / config.minSalaryCzk.coerceAtLeast(1)
                points += if (ratio >= 1.2) 15 else 11
                reasons += if (ratio >= 1.2) "Nadprůměrná mzda" else "Mzda odpovídá"
            } else if (!config.salaryFilterEnabled) {
                points += 8
                reasons += "Uvedena mzda"
            } else {
                points -= 8
            }
        }

        // 6. Home office match
        if (job.hasHomeOffice) {
            points += if (config.homeOfficeModes.isNotEmpty() || config.allowWiderAreaWithHomeOffice) 10 else 6
            reasons += "Home office"
        }

        // 7. Direct employer bonus
        val isDirect = job.isDirectEmployer || job.portalId.startsWith("company:")
        if (isDirect) {
            points += 9
            reasons += "Přímý zaměstnavatel"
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
        val topReasons = reasons.distinct().take(4)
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
                compareByDescending<JobListingEntity> { SalaryParser.sortableMonthlyValue(it.salaryMin, it.salaryMax, it.salaryText) }
                    .thenByDescending { it.matchScore }
                    .thenByDescending { it.fetchedAt }
            )
        }
}
