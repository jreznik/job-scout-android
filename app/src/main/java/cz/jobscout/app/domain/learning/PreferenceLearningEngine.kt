package cz.jobscout.app.domain.learning

import cz.jobscout.app.data.db.JobApplicationEntity
import cz.jobscout.app.data.db.JobFeedbackEntity
import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.db.LearnedPreferenceEntity
import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.HomeOfficeMode
import cz.jobscout.app.data.model.JobField
import cz.jobscout.app.data.model.PreferredRemoteMode
import cz.jobscout.app.data.model.ProcessStage
import cz.jobscout.app.data.model.ProfileJsonCodec
import cz.jobscout.app.data.model.WorkProfileSnapshot
import cz.jobscout.app.domain.filter.CzechCities
import cz.jobscout.app.data.model.CzechRegion
import cz.jobscout.app.domain.filter.JobSearchSynonyms
import kotlin.math.abs
import kotlin.math.roundToInt

data class LearnedScoreBonus(
    val deltaPoints: Int,
    val reasons: List<String>
) {
    val isActive: Boolean get() = deltaPoints != 0 || reasons.isNotEmpty()

    companion object {
        val ZERO = LearnedScoreBonus(0, emptyList())
    }
}

data class DerivedAutomaticSummary(
    val hasEnoughSignals: Boolean,
    val positiveCount: Int,
    val negativeCount: Int,
    val topKeywords: List<String>,
    val topFields: List<JobField>,
    val topLocations: List<String>,
    val remotePreferenceLabel: String,
    val typicalMinSalary: Int?,
    val profileLicenses: List<String>,
    val profileSkills: List<String>,
    val provenanceLabel: String,
    val aiTasteSummary: String
)

/**
 * 100% deterministic, offline-capable preference learning engine.
 *
 * ANTI-DISCRIMINATION GUARANTEE:
 * Accepts ONLY [WorkProfileSnapshot] (role, education, skills, languages, licenses, work preferences).
 * Personal attributes (name, age, gender) cannot be passed in and never affect weights, filters, or scores.
 */
object PreferenceLearningEngine {

    const val SIGNAL_LIKE = "LIKE"
    const val SIGNAL_DISMISS = "DISMISS"
    const val PROVENANCE_RULES = "RULES"
    const val PROVENANCE_AI_PLUS_RULES = "AI_PLUS_RULES"
    const val MIN_POSITIVE_FOR_COLD_START = 3

    private const val DAY_MS = 86_400_000.0

    private val CZECH_STOP_WORDS = setOf(
        "pro", "s", "z", "v", "k", "o", "u", "a", "i", "na", "do", "od", "po", "za", "se", "si",
        "ve", "ke", "ze", "je", "jsou", "bude", "jako", "nebo", "ale", "aby", "kde", "kdy", "co",
        "nas", "vas", "nam", "vam", "muj", "tvoje", "nase", "vase", "tato", "tento", "tuto",
        "prace", "pozice", "nabidka", "hledame", "kolegu", "kolegyni", "tymu", "tym", "spolecnost",
        "firma", "kancelar", "praxe", "zkusenosti", "mzda", "plat", "benefity", "uvazek", "plny",
        "czk", "mesic", "mesicne", "rocne", "brno", "praha", "ostrava", "plzen", "liberec", "olomouc",
        "the", "and", "for", "with", "from", "that", "this", "your", "our", "are", "you", "will",
        "job", "role", "position", "team", "company", "work", "full", "time", "junior", "senior", "mid",
        "medior", "specialista", "specialist", "pracovnik", "asistent", "asistentka", "manazer", "manager"
    )

    fun canonicalKeyFor(job: JobListingEntity): String {
        val group = job.dedupGroupKey.trim()
        return if (group.isNotEmpty()) group else job.id
    }

    fun feedbackFromJob(job: JobListingEntity, signal: String, nowMs: Long = System.currentTimeMillis()): JobFeedbackEntity {
        val isAgency = !job.isDirectEmployer &&
            (job.company.contains("agentur", ignoreCase = true) ||
                job.company.contains("personnel", ignoreCase = true) ||
                job.company.contains("randstad", ignoreCase = true) ||
                job.company.contains("manpower", ignoreCase = true) ||
                job.company.contains("grafton", ignoreCase = true) ||
                job.company.contains("adecco", ignoreCase = true) ||
                job.company.contains("hays", ignoreCase = true))
        return JobFeedbackEntity(
            canonicalKey = canonicalKeyFor(job),
            jobId = job.id,
            signal = signal,
            title = job.title.take(180),
            company = job.company.take(120),
            location = job.location.take(120),
            snippet = job.snippet.take(400),
            salaryMin = job.salaryMin ?: job.salaryMax,
            isRemote = job.hasHomeOffice,
            isAgency = isAgency,
            createdAtEpochMs = nowMs
        )
    }

    fun hasEnoughSignals(workProfile: WorkProfileSnapshot, learned: LearnedPreferenceEntity?): Boolean {
        if (workProfile.hasWorkData()) return true
        return (learned?.positiveCount ?: 0) >= MIN_POSITIVE_FOR_COLD_START
    }

    fun recompute(
        signals: List<JobFeedbackEntity>,
        applications: List<Pair<JobListingEntity, JobApplicationEntity>>,
        workProfile: WorkProfileSnapshot,
        existingAiSummary: String = "",
        existingProvenance: String = PROVENANCE_RULES,
        nowMs: Long = System.currentTimeMillis()
    ): LearnedPreferenceEntity {
        val kwRaw = mutableMapOf<String, Double>()
        val fieldRaw = mutableMapOf<String, Double>()
        val locRaw = mutableMapOf<String, Double>()
        val compRaw = mutableMapOf<String, Double>()

        var remoteWeightedSum = 0.0
        var remoteWeightTotal = 0.0
        var directWeightedSum = 0.0
        var directWeightTotal = 0.0
        val positiveSalaries = mutableListOf<Int>()

        var positiveCount = 0
        var negativeCount = 0

        val appByCanonical = applications.associateBy { canonicalKeyFor(it.first) }
        val seenPositiveKeys = mutableSetOf<String>()

        fun applyWeightedJob(
            title: String,
            company: String,
            location: String,
            snippet: String,
            salaryMin: Int?,
            isRemote: Boolean,
            isAgency: Boolean,
            weight: Double,
            timestampMs: Long
        ) {
            val ageDays = ((nowMs - timestampMs).coerceAtLeast(0L)) / DAY_MS
            val decay = 1.0 / (1.0 + ageDays / 45.0)
            val w = weight * decay

            for (tok in tokenize(title)) {
                kwRaw[tok] = (kwRaw[tok] ?: 0.0) + w * 2.0
            }
            for (tok in tokenize(snippet)) {
                kwRaw[tok] = (kwRaw[tok] ?: 0.0) + w * 0.7
            }

            val combined = title + " " + snippet
            for (field in detectFields(combined)) {
                fieldRaw[field.id] = (fieldRaw[field.id] ?: 0.0) + w * 1.5
            }

            val locNorm = normalizeCityName(location)
            if (locNorm.isNotEmpty()) {
                locRaw[locNorm] = (locRaw[locNorm] ?: 0.0) + w * 1.2
            }

            val compNorm = company.trim().lowercase()
            if (compNorm.length >= 2) {
                compRaw[compNorm] = (compRaw[compNorm] ?: 0.0) + w
            }

            val absW = abs(w)
            if (isRemote) {
                remoteWeightedSum += w
            } else if (w > 0) {
                remoteWeightedSum -= w * 0.15
            }
            remoteWeightTotal += absW

            if (!isAgency) {
                directWeightedSum += w * 0.6
            } else {
                directWeightedSum -= w * 0.8
            }
            directWeightTotal += absW

            if (weight > 0 && salaryMin != null && salaryMin in 15_000..400_000) {
                positiveSalaries += salaryMin
            }
        }

        // 1. Process explicit feedback signals (❤️ / ✕)
        for (sig in signals) {
            val appPair = appByCanonical[sig.canonicalKey]
            when (sig.signal) {
                SIGNAL_LIKE -> {
                    positiveCount++
                    seenPositiveKeys += sig.canonicalKey
                    val stageBoost = appPair?.second?.stage?.let { stageWeight(ProcessStage.fromId(it)) } ?: 1.0
                    applyWeightedJob(
                        title = sig.title,
                        company = sig.company,
                        location = sig.location,
                        snippet = sig.snippet,
                        salaryMin = sig.salaryMin,
                        isRemote = sig.isRemote,
                        isAgency = sig.isAgency,
                        weight = stageBoost,
                        timestampMs = sig.createdAtEpochMs
                    )
                }
                SIGNAL_DISMISS -> {
                    negativeCount++
                    applyWeightedJob(
                        title = sig.title,
                        company = sig.company,
                        location = sig.location,
                        snippet = sig.snippet,
                        salaryMin = sig.salaryMin,
                        isRemote = sig.isRemote,
                        isAgency = sig.isAgency,
                        weight = -0.65,
                        timestampMs = sig.createdAtEpochMs
                    )
                }
            }
        }

        // 2. Include V procesu items without an explicit LIKE signal yet (e.g. migrated from v0.6)
        for ((job, app) in applications) {
            val key = canonicalKeyFor(job)
            if (key in seenPositiveKeys) continue
            val stage = ProcessStage.fromId(app.stage)
            if (stage == ProcessStage.CLOSED_WITHDRAWN) continue
            positiveCount++
            seenPositiveKeys += key
            applyWeightedJob(
                title = job.title,
                company = job.company,
                location = job.location,
                snippet = job.snippet,
                salaryMin = job.salaryMin ?: job.salaryMax,
                isRemote = job.hasHomeOffice,
                isAgency = !job.isDirectEmployer && job.company.contains("agentur", ignoreCase = true),
                weight = stageWeight(stage),
                timestampMs = app.updatedAtEpochMs.takeIf { it > 0L } ?: job.fetchedAt
            )
        }

        // 3. Seed baseline positive weights from sanitized WorkProfileSnapshot (NEVER personal fields!)
        if (workProfile.hasWorkData()) {
            for (tok in tokenize(workProfile.lastOrTargetRole)) {
                kwRaw[tok] = (kwRaw[tok] ?: 0.0) + 2.4
            }
            for (skill in workProfile.skills) {
                for (tok in tokenize(skill)) {
                    kwRaw[tok] = (kwRaw[tok] ?: 0.0) + 1.8
                }
            }
            for (lic in workProfile.licenses) {
                for (tok in tokenize(lic)) {
                    kwRaw[tok] = (kwRaw[tok] ?: 0.0) + 1.2
                }
            }
            val profileText = (listOf(workProfile.lastOrTargetRole) + workProfile.skills).joinToString(" ")
            for (field in detectFields(profileText)) {
                fieldRaw[field.id] = (fieldRaw[field.id] ?: 0.0) + 2.0
            }
            for (loc in workProfile.preferredLocations) {
                val clean = normalizeCityName(loc)
                if (clean.isNotEmpty()) {
                    locRaw[clean] = (locRaw[clean] ?: 0.0) + 2.2
                }
            }
            when (workProfile.preferredRemoteMode) {
                PreferredRemoteMode.REMOTE -> {
                    remoteWeightedSum += 2.0
                    remoteWeightTotal += 2.0
                }
                PreferredRemoteMode.HYBRID -> {
                    remoteWeightedSum += 1.2
                    remoteWeightTotal += 2.0
                }
                PreferredRemoteMode.ONSITE -> {
                    remoteWeightedSum -= 1.2
                    remoteWeightTotal += 2.0
                }
                PreferredRemoteMode.ANY -> Unit
            }
            workProfile.minExpectedSalary?.let { positiveSalaries += it }
        }

        val typicalMinSalary = workProfile.minExpectedSalary
            ?: positiveSalaries.sorted().takeIf { it.isNotEmpty() }?.let { list ->
                val p25 = list[(list.size * 0.25).toInt().coerceIn(0, list.lastIndex)]
                ((p25 / 1000) * 1000).coerceAtLeast(20_000)
            }

        val remoteScore = if (remoteWeightTotal > 0.0) {
            (remoteWeightedSum / remoteWeightTotal).toFloat().coerceIn(-1f, 1f)
        } else 0f

        val directScore = if (directWeightTotal > 0.0) {
            (directWeightedSum / directWeightTotal).toFloat().coerceIn(-1f, 1f)
        } else 0f

        return LearnedPreferenceEntity(
            id = 1,
            positiveCount = positiveCount,
            negativeCount = negativeCount,
            keywordWeightsJson = ProfileJsonCodec.encodeFloatMap(normalizeTopWeights(kwRaw, maxEntries = 30)),
            fieldWeightsJson = ProfileJsonCodec.encodeFloatMap(normalizeTopWeights(fieldRaw, maxEntries = 10)),
            locationWeightsJson = ProfileJsonCodec.encodeFloatMap(normalizeTopWeights(locRaw, maxEntries = 12)),
            companyWeightsJson = ProfileJsonCodec.encodeFloatMap(normalizeTopWeights(compRaw, maxEntries = 20)),
            remotePreferenceScore = remoteScore,
            directEmployerScore = directScore,
            typicalMinSalary = typicalMinSalary,
            aiTasteSummary = existingAiSummary,
            provenance = if (existingAiSummary.isNotBlank() && existingProvenance == PROVENANCE_AI_PLUS_RULES) {
                PROVENANCE_AI_PLUS_RULES
            } else {
                PROVENANCE_RULES
            },
            updatedAtEpochMs = nowMs
        )
    }

    /**
     * Builds a virtual [FilterConfig] for the system "Automatické" saved search.
     */
    fun buildAutomaticFilterConfig(
        workProfile: WorkProfileSnapshot,
        learned: LearnedPreferenceEntity?
    ): FilterConfig {
        val kwWeights = ProfileJsonCodec.decodeFloatMap(learned?.keywordWeightsJson)
        val fieldWeights = ProfileJsonCodec.decodeFloatMap(learned?.fieldWeightsJson)
        val locWeights = ProfileJsonCodec.decodeFloatMap(learned?.locationWeightsJson)

        val topPositiveKeywords = kwWeights.entries
            .filter { it.value >= 0.25f }
            .sortedByDescending { it.value }
            .take(10)
            .map { it.key }

        val topFields = fieldWeights.entries
            .filter { it.value >= 0.25f }
            .sortedByDescending { it.value }
            .take(3)
            .map { it.key }

        val topLocations = (workProfile.preferredLocations.map { it.trim() }.filter { it.isNotEmpty() } +
            locWeights.entries
                .filter { it.value >= 0.25f }
                .sortedByDescending { it.value }
                .take(4)
                .map { it.key.replaceFirstChar { c -> c.uppercase() } })
            .distinctBy { JobSearchSynonyms.normalize(it) }
            .take(5)

        val regions = topLocations.mapNotNull { loc ->
            val n = JobSearchSynonyms.normalize(loc)
            CzechRegion.entries.firstOrNull { r -> r.keywords.any { kw -> JobSearchSynonyms.normalize(kw) == n } }?.id
        }.distinct()

        val remoteScore = learned?.remotePreferenceScore ?: 0f
        val hoModes = when {
            workProfile.preferredRemoteMode == PreferredRemoteMode.REMOTE -> listOf(HomeOfficeMode.FULL_REMOTE.id)
            workProfile.preferredRemoteMode == PreferredRemoteMode.HYBRID -> listOf(HomeOfficeMode.HYBRID.id, HomeOfficeMode.FULL_REMOTE.id)
            remoteScore >= 0.65f -> listOf(HomeOfficeMode.FULL_REMOTE.id, HomeOfficeMode.HYBRID.id)
            else -> emptyList()
        }

        val minSalary = workProfile.minExpectedSalary ?: learned?.typicalMinSalary
        val employmentTypes = workProfile.preferredContractTypes.ifEmpty { emptyList() }
        val postingLanguages = workProfile.languages.mapNotNull { lang ->
            val n = JobSearchSynonyms.normalize(lang)
            when {
                n.contains("cestin") || n.contains("czech") -> "cs"
                n.contains("anglic") || n.contains("english") -> "en"
                n.contains("nemcin") || n.contains("german") -> "de"
                n.contains("sloven") || n.contains("slovak") -> "sk"
                else -> null
            }
        }.distinct()

        return FilterConfig.blank().copy(
            locationFilterEnabled = topLocations.isNotEmpty() && workProfile.preferredRemoteMode != PreferredRemoteMode.REMOTE,
            selectedRegions = regions,
            localityCities = topLocations,
            wholeCzechia = topLocations.isEmpty() || workProfile.preferredRemoteMode == PreferredRemoteMode.REMOTE,
            allowWiderAreaWithHomeOffice = true,
            homeOfficeModes = hoModes,
            employmentTypes = employmentTypes,
            excludeDrivingLicence = false,
            postingLanguages = postingLanguages,
            fieldFilterEnabled = topFields.isNotEmpty() || topPositiveKeywords.isNotEmpty(),
            selectedFields = topFields,
            fieldKeywords = topPositiveKeywords,
            salaryFilterEnabled = minSalary != null,
            requireStatedSalary = false,
            minSalaryCzk = minSalary ?: 0,
            excludeAgencies = (learned?.directEmployerScore ?: 0f) >= 0.35f,
            niceToHaveKeywords = (workProfile.skills + workProfile.licenses).distinct().take(12)
        )
    }

    /**
     * Applies user's work profile as sensible defaults when creating a new manual saved search.
     */
    fun applyDefaultProfileToFilter(base: FilterConfig, workProfile: WorkProfileSnapshot): FilterConfig {
        if (!workProfile.hasWorkData()) return base
        val locations = workProfile.preferredLocations.filter { it.isNotBlank() }
        val regions = locations.mapNotNull { loc ->
            val n = JobSearchSynonyms.normalize(loc)
            CzechRegion.entries.firstOrNull { r -> r.keywords.any { kw -> JobSearchSynonyms.normalize(kw) == n } }?.id
        }.distinct()
        val hoModes = when (workProfile.preferredRemoteMode) {
            PreferredRemoteMode.REMOTE -> listOf(HomeOfficeMode.FULL_REMOTE.id)
            PreferredRemoteMode.HYBRID -> listOf(HomeOfficeMode.HYBRID.id, HomeOfficeMode.FULL_REMOTE.id)
            PreferredRemoteMode.ONSITE -> listOf(HomeOfficeMode.ONSITE.id)
            PreferredRemoteMode.ANY -> base.homeOfficeModes
        }
        val extraKeywords = (listOf(workProfile.lastOrTargetRole) + workProfile.skills.take(5))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        val detectedFields = detectFields(extraKeywords.joinToString(" ")).map { it.id }

        return base.copy(
            locationFilterEnabled = locations.isNotEmpty() || base.locationFilterEnabled,
            localityCities = locations.ifEmpty { base.localityCities },
            selectedRegions = regions.ifEmpty { base.selectedRegions },
            wholeCzechia = workProfile.preferredRemoteMode == PreferredRemoteMode.REMOTE || base.wholeCzechia,
            homeOfficeModes = hoModes,
            employmentTypes = workProfile.preferredContractTypes.ifEmpty { base.employmentTypes },
            excludeDrivingLicence = if (workProfile.hasDrivingLicense()) false else base.excludeDrivingLicence,
            selectedFields = detectedFields.ifEmpty { base.selectedFields },
            fieldKeywords = extraKeywords.ifEmpty { base.fieldKeywords },
            fieldFilterEnabled = detectedFields.isNotEmpty() || extraKeywords.isNotEmpty() || base.fieldFilterEnabled,
            salaryFilterEnabled = workProfile.minExpectedSalary != null || base.salaryFilterEnabled,
            minSalaryCzk = workProfile.minExpectedSalary ?: base.minSalaryCzk,
            niceToHaveKeywords = (base.niceToHaveKeywords + workProfile.skills.take(6) + workProfile.licenses.take(4)).distinct()
        )
    }

    /**
     * Computes a bounded score adjustment (-15..+20) + concise Czech explanation reasons.
     * Returns [LearnedScoreBonus.ZERO] whenever learning is disabled or has insufficient data.
     */
    fun scoreLearnedBonus(
        job: JobListingEntity,
        workProfile: WorkProfileSnapshot,
        learned: LearnedPreferenceEntity?,
        settings: AppSettings,
        isAutomaticSearch: Boolean
    ): LearnedScoreBonus {
        if (!settings.learningEnabled) return LearnedScoreBonus.ZERO
        if (!isAutomaticSearch && !settings.learningAffectsManualSearchRanking) return LearnedScoreBonus.ZERO
        if (!hasEnoughSignals(workProfile, learned)) return LearnedScoreBonus.ZERO

        val kwWeights = ProfileJsonCodec.decodeFloatMap(learned?.keywordWeightsJson)
        val fieldWeights = ProfileJsonCodec.decodeFloatMap(learned?.fieldWeightsJson)
        val locWeights = ProfileJsonCodec.decodeFloatMap(learned?.locationWeightsJson)
        val compWeights = ProfileJsonCodec.decodeFloatMap(learned?.companyWeightsJson)

        val titleTokens = tokenize(job.title).toSet()
        val snippetTokens = tokenize(job.snippet).toSet()
        val allTextNorm = JobSearchSynonyms.normalize(job.title + " " + job.snippet)

        var rawDelta = 0.0

        var kwPos = 0.0
        var kwNeg = 0.0
        for (tok in titleTokens) {
            val w = kwWeights[tok] ?: continue
            if (w > 0f) kwPos += w * 4.5 else kwNeg += w * 3.5
        }
        for (tok in snippetTokens - titleTokens) {
            val w = kwWeights[tok] ?: continue
            if (w > 0f) kwPos += w * 1.8 else kwNeg += w * 1.2
        }
        rawDelta += kwPos.coerceAtMost(12.0) + kwNeg.coerceAtLeast(-10.0)

        val jobFields = detectFields(job.title + " " + job.snippet)
        val fieldBoost = jobFields.sumOf { (fieldWeights[it.id] ?: 0f).toDouble() * 4.0 }.coerceIn(-5.0, 6.0)
        rawDelta += fieldBoost

        val jobCity = normalizeCityName(job.location)
        val locBoost = if (jobCity.isNotEmpty()) {
            ((locWeights[jobCity] ?: 0f).toDouble() * 4.0).coerceIn(-4.0, 5.0)
        } else 0.0
        rawDelta += locBoost

        val compKey = job.company.trim().lowercase()
        val compBoost = ((compWeights[compKey] ?: 0f).toDouble() * 4.0).coerceIn(-5.0, 5.0)
        rawDelta += compBoost

        val remoteScore = learned?.remotePreferenceScore ?: 0f
        if (job.hasHomeOffice && remoteScore >= 0.35f) {
            rawDelta += 3.0
        }

        val matchedSkills = workProfile.skills.filter { skill ->
            val norm = JobSearchSynonyms.normalize(skill)
            norm.length >= 2 && allTextNorm.contains(norm)
        }
        val matchedLicenses = workProfile.licenses.filter { lic ->
            matchesLicense(allTextNorm, lic)
        }
        if (matchedSkills.isNotEmpty()) {
            rawDelta += (matchedSkills.size * 3.5).coerceAtMost(8.0)
        }
        if (matchedLicenses.isNotEmpty()) {
            rawDelta += (matchedLicenses.size * 3.0).coerceAtMost(5.0)
        }

        val bounded = rawDelta.roundToInt().coerceIn(-15, 20)
        val reasons = mutableListOf<String>()

        if (matchedSkills.isNotEmpty() || matchedLicenses.isNotEmpty()) {
            val parts = (matchedSkills.take(2) + matchedLicenses.take(1)).joinToString(", ")
            reasons += "Sedí k tvému profilu (" + parts + ")"
        }
        if (bounded >= 4 && (learned?.positiveCount ?: 0) > 0) {
            reasons += "Podobné tvým oblíbeným (+" + bounded + " %)"
        } else if (bounded <= -4 && (learned?.negativeCount ?: 0) > 0) {
            reasons += "Méně podobné tvým volbám (" + bounded + " %)"
        }

        return LearnedScoreBonus(deltaPoints = bounded, reasons = reasons.take(2))
    }

    fun summarizeAutomaticSearch(
        workProfile: WorkProfileSnapshot,
        learned: LearnedPreferenceEntity?
    ): DerivedAutomaticSummary {
        val kwWeights = ProfileJsonCodec.decodeFloatMap(learned?.keywordWeightsJson)
        val fieldWeights = ProfileJsonCodec.decodeFloatMap(learned?.fieldWeightsJson)
        val locWeights = ProfileJsonCodec.decodeFloatMap(learned?.locationWeightsJson)

        val topKw = kwWeights.entries
            .filter { it.value >= 0.25f }
            .sortedByDescending { it.value }
            .take(8)
            .map { it.key }
        val topFields = fieldWeights.entries
            .filter { it.value >= 0.25f }
            .sortedByDescending { it.value }
            .take(3)
            .mapNotNull { JobField.byId(it.key) }
        val topLocs = (workProfile.preferredLocations + locWeights.entries
            .filter { it.value >= 0.25f }
            .sortedByDescending { it.value }
            .take(4)
            .map { it.key.replaceFirstChar { c -> c.uppercase() } })
            .distinctBy { JobSearchSynonyms.normalize(it) }
            .take(5)

        val remoteLabel = when {
            workProfile.preferredRemoteMode != PreferredRemoteMode.ANY -> workProfile.preferredRemoteMode.labelCz
            (learned?.remotePreferenceScore ?: 0f) >= 0.5f -> "Preferuješ práci z domova"
            (learned?.remotePreferenceScore ?: 0f) <= -0.4f -> "Preferuješ pracoviště"
            else -> "Bez vyhraněné preference"
        }

        val provLabel = if (learned?.provenance == PROVENANCE_AI_PLUS_RULES && learned.aiTasteSummary.isNotBlank()) {
            "AI + pravidlový profil"
        } else {
            "Pravidlový profil (offline)"
        }

        return DerivedAutomaticSummary(
            hasEnoughSignals = hasEnoughSignals(workProfile, learned),
            positiveCount = learned?.positiveCount ?: 0,
            negativeCount = learned?.negativeCount ?: 0,
            topKeywords = topKw,
            topFields = topFields,
            topLocations = topLocs,
            remotePreferenceLabel = remoteLabel,
            typicalMinSalary = workProfile.minExpectedSalary ?: learned?.typicalMinSalary,
            profileLicenses = workProfile.licenses,
            profileSkills = workProfile.skills.take(8),
            provenanceLabel = provLabel,
            aiTasteSummary = learned?.aiTasteSummary.orEmpty()
        )
    }

    private fun stageWeight(stage: ProcessStage): Double = when (stage) {
        ProcessStage.INTERESTED -> 1.0
        ProcessStage.CV_SENT -> 1.6
        ProcessStage.INTERVIEW -> 2.2
        ProcessStage.OFFER -> 2.5
        ProcessStage.ACCEPTED, ProcessStage.CONTRACT_SIGNED, ProcessStage.STARTED -> 2.8
        ProcessStage.CLOSED_REJECTED -> 1.1
        ProcessStage.CLOSED_WITHDRAWN -> 0.2
    }

    private fun matchesLicense(normalizedText: String, license: String): Boolean {
        val normLic = JobSearchSynonyms.normalize(license)
        return when {
            normLic.contains("rp") && normLic.contains("b") ->
                normalizedText.contains("ridicsk") || normalizedText.contains("rp b") || normalizedText.contains("sk. b") || normalizedText.contains("skupiny b")
            normLic.contains("rp") && normLic.contains("c") ->
                normalizedText.contains("sk. c") || normalizedText.contains("skupiny c") || normalizedText.contains("rp c")
            normLic.contains("vzv") ->
                normalizedText.contains("vzv") || normalizedText.contains("vysokozdviz")
            normLic.contains("194") || normLic.contains("50") ->
                normalizedText.contains("194") || normalizedText.contains("vyhlask") || normalizedText.contains("elektro")
            normLic.contains("svarec") ->
                normalizedText.contains("svarec")
            normLic.contains("potravin") ->
                normalizedText.contains("potravinar")
            else -> normLic.length >= 3 && normalizedText.contains(normLic)
        }
    }

    private fun detectFields(text: String): List<JobField> {
        val norm = JobSearchSynonyms.normalize(text)
        return JobField.entries.filter { field ->
            field.keywords.any { kw ->
                val nKw = JobSearchSynonyms.normalize(kw)
                nKw.length >= 3 && norm.contains(nKw)
            }
        }
    }

    private fun normalizeCityName(location: String): String {
        val trimmed = location.trim()
        if (trimmed.isEmpty()) return ""
        val firstPart = trimmed.split(',', '-', '–', '/').firstOrNull()?.trim().orEmpty()
        val norm = JobSearchSynonyms.normalize(firstPart)
        if (norm.length < 3 || norm.contains("remote") || norm.contains("domova") || norm.contains("cela cr")) return ""
        return CzechCities.ALL.firstOrNull { JobSearchSynonyms.normalize(it.name) == norm }?.name?.lowercase() ?: norm
    }

    internal fun tokenize(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        val norm = JobSearchSynonyms.normalize(text)
        return norm.split(Regex("""[^a-z0-9+#]+"""))
            .filter { it.length >= 3 && it !in CZECH_STOP_WORDS && !it.all(Char::isDigit) }
    }

    private fun normalizeTopWeights(raw: Map<String, Double>, maxEntries: Int): Map<String, Float> {
        if (raw.isEmpty()) return emptyMap()
        val maxAbs = raw.values.maxOfOrNull { abs(it) }?.takeIf { it > 0.0 } ?: return emptyMap()
        return raw.entries
            .sortedByDescending { abs(it.value) }
            .take(maxEntries)
            .associate { (k, v) -> k to (v / maxAbs).toFloat().coerceIn(-1f, 1f) }
    }
}
