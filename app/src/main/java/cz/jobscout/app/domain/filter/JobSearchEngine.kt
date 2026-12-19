package cz.jobscout.app.domain.filter

import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.model.TextNorm
import cz.jobscout.app.domain.dedup.JobDeduplicator

/**
 * Full-text diacritics-insensitive search (with optional offline/AI synonym expansion),
 * freshness classification, and Czech contract-type detection.
 */
object JobSearchEngine {

    fun matchesQuery(job: JobListingEntity, rawQuery: String): Boolean =
        matchesQuery(
            job = job,
            rawQuery = rawQuery,
            includeSynonyms = false,
            activeExtraTerms = emptySet(),
            disabledOfflineSynonyms = emptySet()
        )

    fun matchesQuery(
        job: JobListingEntity,
        rawQuery: String,
        includeSynonyms: Boolean,
        activeExtraTerms: Set<String> = emptySet(),
        disabledOfflineSynonyms: Set<String> = emptySet()
    ): Boolean {
        val expansion = JobSearchSynonyms.expandQuery(
            rawQuery = rawQuery,
            includeSynonyms = includeSynonyms,
            activeExtraTerms = activeExtraTerms,
            disabledOfflineSynonyms = disabledOfflineSynonyms
        )
        if (expansion.requiredGroups.isEmpty()) return true
        return JobSearchSynonyms.matchesExpansion(buildSearchHaystack(job), expansion)
    }

    fun buildSearchHaystack(job: JobListingEntity): String {
        val sourceNames = buildString {
            append(JobDeduplicator.sourceDisplayName(job.portalId))
            val merged = JobDeduplicator.parseMergedSources(job.mergedSourcesJson)
            for (s in merged) {
                append(' ').append(s.sourceName)
            }
        }
        return JobSearchSynonyms.normalize(
            listOf(
                job.title,
                job.company,
                job.location,
                job.snippet,
                job.fullDescription,
                job.salaryText,
                job.scoreReasons,
                job.contractType,
                sourceNames
            ).joinToString(" ")
        )
    }

    fun isFreshToday(job: JobListingEntity, nowMs: Long = System.currentTimeMillis()): Boolean {
        val ageMs = (nowMs - job.fetchedAt).coerceAtLeast(0L)
        if (ageMs <= 24L * 3_600_000L) return true
        val pubFolded = TextNorm.fold(job.publishedText)
        return pubFolded.contains("dnes") || (pubFolded.contains("pred ") && (pubFolded.contains("hod") || pubFolded.contains("min")))
    }

    fun detectContractType(text: String): String {
        if (text.isBlank()) return ""
        val folded = TextNorm.fold(text)
        val found = mutableListOf<String>()
        if (Regex("""\b(hpp|plny uvazek|pracovni pomer|hlavni pracovni pomer|full[- ]?time)\b""").containsMatchIn(folded)) {
            found += "HPP"
        }
        if (Regex("""\b(zkraceny uvazek|castecny uvazek|part[- ]?time)\b""").containsMatchIn(folded)) {
            found += "Zkrácený úvazek"
        }
        if (Regex("""\b(ico|osvc|zivnost\w*|b2b|kontrakt)\b""").containsMatchIn(folded)) {
            found += "IČO"
        }
        if (Regex("""\b(dpp|dpc|brigada|staz|internship)\b""").containsMatchIn(folded)) {
            found += "DPP / DPČ"
        }
        return found.distinct().take(2).joinToString(" / ")
    }
}
