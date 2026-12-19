package cz.jobscout.app.domain.ai

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.model.EducationLevel
import cz.jobscout.app.data.model.PreferredRemoteMode
import cz.jobscout.app.data.model.WorkProfileSnapshot
import cz.jobscout.app.domain.profile.CvProfileExtractor
import cz.jobscout.app.domain.profile.CvAiTailoringAdvice
import cz.jobscout.app.domain.profile.CvTailoringAdvisor
import cz.jobscout.app.domain.profile.ExtractedCvProfile
import cz.jobscout.app.data.model.EmploymentType
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.HomeOfficeMode
import cz.jobscout.app.data.model.JobField
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.domain.ai.cloud.AiCompletionResult
import cz.jobscout.app.domain.fetcher.ParsedJobListing
import cz.jobscout.app.domain.fetcher.SelectorRuleSet
import cz.jobscout.app.domain.filter.CzechCities
import cz.jobscout.app.domain.pipeline.LlmExtractionFallback
import cz.jobscout.app.domain.pipeline.LlmFallbackResult
import cz.jobscout.app.domain.security.AiPromptGuard
import cz.jobscout.app.domain.security.SafeUrlValidator
import cz.jobscout.app.domain.security.SecretRedactor
import java.net.URI
import java.security.MessageDigest

/**
 * Real Tier-3 extraction fallback wired to [AiInferenceRouter].
 * Runs only when Tier 1 (structured feeds) and Tier 2 (CSS selectors) fail on a live HTTP 200 page.
 */
class RoutedLlmExtractionFallback(
    private val router: AiInferenceRouter,
    private val budgetProvider: () -> CheckBudget? = { null }
) : LlmExtractionFallback {

    @Volatile
    private var lastResolvedEngine: AiEngine = AiEngine.RULES

    override val engine: AiEngine
        get() = lastResolvedEngine

    override fun isModelReady(): Boolean = lastResolvedEngine.isModel

    suspend fun refreshResolvedEngine(): ActiveEngineResolution {
        val res = router.resolveActiveEngine()
        lastResolvedEngine = if (res.ready) res.engine else AiEngine.RULES
        return res
    }

    override suspend fun extractListings(
        sourceId: String,
        baseUrl: String,
        htmlSkeleton: String
    ): LlmFallbackResult {
        val resolution = refreshResolvedEngine()
        if (!resolution.ready) return LlmFallbackResult.ModelNotInstalled

        val systemPrompt = "Jsi extraktor pracovních nabídek z HTML kostry. Vrať POUZE platný JSON objekt ve tvaru " +
            "{\"jobs\":[{\"title\":\"\",\"company\":\"\",\"location\":\"\",\"salaryText\":\"\",\"url\":\"\",\"snippet\":\"\"}]}. " +
            "Nevymýšlej nabídky, které v textu nejsou. Maximálně 20 položek.\n" +
            AiPromptGuard.UNTRUSTED_DATA_RULE_CZ
        val userPrompt = "Zdroj: " + AiPromptGuard.sanitizeAiText(sourceId, 80) +
            "\nBase URL: " + (SafeUrlValidator.sanitizeWebUrl(baseUrl, allowHttp = true) ?: "") +
            "\n\n" + AiPromptGuard.wrapUntrusted("html_skeleton", htmlSkeleton, 5500)

        return when (val res = router.complete(systemPrompt, userPrompt, maxTokens = 1024, budget = budgetProvider())) {
            is AiCompletionResult.Failure -> LlmFallbackResult.Failed(SecretRedactor.redact(res.reasonCz))
            is AiCompletionResult.Success -> {
                val parsed = AiJsonHelper.parseExtractedJobs(res.text, sourceId, baseUrl, res.engine)
                if (parsed.isEmpty()) {
                    LlmFallbackResult.Failed("AI nenašlo žádné strukturované nabídky.")
                } else {
                    LlmFallbackResult.Extracted(parsed, res.engine)
                }
            }
        }
    }
}

/**
 * High-level AI task executors for scoring enrichment, HR jargon & summary translation,
 * natural-language profile creation (wizard + editor), and self-healing CSS selector repair.
 * Every executor wraps untrusted external text in explicit delimiters, sanitizes outputs,
 * falls back gracefully to deterministic rules, and NEVER fakes AI provenance.
 */
object AiTaskExecutors {

    data class SemanticScoreEnrichment(
        val updatedJob: JobListingEntity,
        val engine: AiEngine,
        val modelId: String
    )

    /**
     * Hook 2: Semantic relevance calibration & concrete Czech "Proč je relevantní" insight.
     */
    suspend fun enrichJobRelevance(
        job: JobListingEntity,
        config: FilterConfig,
        router: AiInferenceRouter,
        budget: CheckBudget?
    ): SemanticScoreEnrichment? {
        val systemPrompt = "Jsi kariérní analytik pro český pracovní trh. Porovnej nabídku práce s preferencemi uchazeče. " +
            "Vrať POUZE JSON objekt: {\"scoreDelta\": číslo od -15 do 15, \"reasonCz\": \"jedna věcná česká věta max 110 znaků, proč se nabídka hodí nebo na co dát pozor\"}. " +
            "Žádný další text.\n" + AiPromptGuard.UNTRUSTED_DATA_RULE_CZ

        val profileSummary = buildString {
            if (config.selectedFields.isNotEmpty()) {
                append("Obory: ").append(config.fields().joinToString(", ") { it.label }).append(". ")
            }
            if (config.localityCities.isNotEmpty()) {
                append("Lokalita: ").append(config.localityCities.take(5).joinToString(", ")).append(". ")
            }
            if (config.salaryFilterEnabled && config.minSalaryCzk > 0) {
                append("Min. mzda: ").append(config.minSalaryCzk).append(" Kč. ")
            }
            if (config.mustHaveKeywords.isNotEmpty()) {
                append("Musí platit: ").append(config.mustHaveKeywords.joinToString(", ")).append(". ")
            }
            if (config.niceToHaveKeywords.isNotEmpty()) {
                append("Výhoda: ").append(config.niceToHaveKeywords.joinToString(", ")).append(". ")
            }
            if (config.dealBreakerKeywords.isNotEmpty()) {
                append("Vyloučit: ").append(config.dealBreakerKeywords.joinToString(", ")).append(". ")
            }
            if (config.customPositiveKeywords.isNotEmpty()) {
                append("Klíčová slova: ").append(config.customPositiveKeywords.joinToString(", ")).append(". ")
            }
        }.ifBlank { "Obecné hledání práce v ČR." }

        val bestDescription = job.fullDescription.ifBlank { job.snippet }
        val jobBlock = buildString {
            append("Pozice: ").append(job.title).append("\n")
            append("Firma: ").append(job.company).append("\n")
            append("Lokalita: ").append(job.location).append("\n")
            if (job.salaryText.isNotBlank()) append("Mzda: ").append(job.salaryText).append("\n")
            if (bestDescription.isNotBlank()) append("Popis: ").append(bestDescription.take(900)).append("\n")
            append("Aktuální pravidlové skóre: ").append(job.matchScore).append("/100")
        }

        val userPrompt = "Profil uchazeče: " + profileSummary + "\n\n" +
            AiPromptGuard.wrapUntrusted("job_listing", jobBlock, 1400)

        val res = router.complete(systemPrompt, userPrompt, maxTokens = 200, budget = budget)
        if (res !is AiCompletionResult.Success) return null

        val obj = AiJsonHelper.extractJsonObject(res.text) ?: return null
        val delta = (obj.intOrNull("scoreDelta") ?: 0).coerceIn(-15, 15)
        val reason = AiPromptGuard.sanitizeAiText(obj.get("reasonCz")?.asStringOrNull(), 130)
        if (reason.isBlank()) return null

        val newScore = (job.matchScore + delta).coerceIn(0, 100)
        val existingReasons = job.scoreReasons.split("|").map { it.trim() }.filter { it.isNotBlank() }
        val mergedReasons = (listOf(reason) + existingReasons.filterNot { it == reason }).take(6).joinToString("|")
        val updated = AiProvenance.record(
            job.copy(matchScore = newScore, scoreReasons = mergedReasons),
            res.engine,
            AiContribution.SCORING
        )
        return SemanticScoreEnrichment(updated, res.engine, res.modelId)
    }

    /**
     * Hook 3: HR newspeak translator & plain-Czech summary (pros, cons, red flags).
     * Uses cached [JobListingEntity.fullDescription] when available for higher-quality analysis.
     * Falls back seamlessly to [OnDeviceJobOrchestrator.evaluateHrJargon] if AI is off or fails.
     */
    suspend fun explainJobAndHrJargon(
        job: JobListingEntity,
        router: AiInferenceRouter
    ): HrJargonReport {
        val rulesFallback = OnDeviceJobOrchestrator.evaluateHrJargon(job)
        val resolution = router.resolveActiveEngine()
        if (!resolution.ready) {
            return rulesFallback.copy(
                statusNoteCz = SecretRedactor.redact(
                    resolution.statusNoteCz.ifBlank {
                        "AI model není momentálně připraven — zobrazuji pravidlový přehled."
                    }
                )
            )
        }

        val systemPrompt = "Jsi upřímný český překladač pracovních inzerátů a HR newspeaku. " +
            "Vrať POUZE JSON objekt: {" +
            "\"summaryCz\":\"stručné věcné shrnutí pozice, plusů a rizik česky (max 2–3 krátké věty)\"," +
            "\"translations\":[{\"phrase\":\"krátká HR fráze z inzerátu (max 6 slov)\",\"meaning\":\"co to reálně znamená, jedna krátká věta\"}]," +
            "\"unclearCriteria\":[\"krátká otázka na pohovor nebo co chybí\"]" +
            "}. translations max 5 položek, jen skutečný HR žargon (ne výčet technologií). unclearCriteria max 3 krátké body. " +
            "Buď stručný, odpověď musí být kompletní a platný JSON. Nepiš nic mimo JSON.\n" + AiPromptGuard.UNTRUSTED_DATA_RULE_CZ

        val bodyText = job.fullDescription.ifBlank { job.snippet }
        val listingPayload = buildString {
            append("Pozice: ").append(job.title).append("\n")
            append("Firma: ").append(job.company).append("\n")
            append("Lokalita: ").append(job.location).append("\n")
            append("Mzda: ").append(job.salaryText.ifBlank { "neuvedena" }).append("\n")
            append("Home office: ").append(if (job.hasHomeOffice) "ano" else "neuvedeno").append("\n")
            if (job.contractType.isNotBlank()) append("Úvazek: ").append(job.contractType).append("\n")
            append("Text inzerátu: ").append(bodyText.take(2200))
        }

        val userPrompt = AiPromptGuard.wrapUntrusted("job_listing", listingPayload, 2600)

        val res = router.complete(systemPrompt, userPrompt, maxTokens = 1024, budget = null)
        if (res is AiCompletionResult.Failure) {
            return rulesFallback.copy(
                statusNoteCz = SecretRedactor.redact(
                    res.reasonCz.ifBlank {
                        "AI vysvětlení se nepodařilo dokončit — zobrazuji pravidlový přehled."
                    }
                )
            )
        }
        val success = res as AiCompletionResult.Success

        val obj = AiJsonHelper.extractJsonObject(success.text)
        if (obj != null) {
            val summary = AiPromptGuard.sanitizeAiText(obj.get("summaryCz")?.asStringOrNull(), 900)
            val translations = mutableListOf<HrJargonTranslation>()
            obj.getAsJsonArray("translations")?.forEach { el ->
                if (el.isJsonObject) {
                    val o = el.asJsonObject
                    val phrase = AiPromptGuard.sanitizeAiText(o.get("phrase")?.asStringOrNull(), 120)
                    val meaning = AiPromptGuard.sanitizeAiText(o.get("meaning")?.asStringOrNull(), 220)
                    if (phrase.isNotBlank() && meaning.isNotBlank()) {
                        translations += HrJargonTranslation(phrase, meaning)
                    }
                }
            }
            val unclear = mutableListOf<String>()
            obj.getAsJsonArray("unclearCriteria")?.forEach { el ->
                val s = AiPromptGuard.sanitizeAiText(el.asStringOrNull(), 200)
                if (s.isNotBlank()) unclear += s
            }
            if (summary.isNotBlank() || translations.isNotEmpty() || unclear.isNotEmpty()) {
                return HrJargonReport(
                    translations = if (translations.isNotEmpty()) translations.take(8) else rulesFallback.translations,
                    unclearCriteriaNotes = if (unclear.isNotEmpty()) unclear.take(6) else rulesFallback.unclearCriteriaNotes,
                    engine = success.engine,
                    modelId = success.modelId,
                    summaryCz = summary,
                    statusNoteCz = ""
                )
            }
        }

        val stripped = AiJsonHelper.stripMarkdownFences(success.text)
        if (AiJsonHelper.looksLikeJson(stripped)) {
            val partial = AiJsonHelper.recoverPartialHrJargon(stripped)
            val summary = AiPromptGuard.sanitizeAiText(partial.summary, 900)
            val translations = partial.translations.mapNotNull { (ph, me) ->
                val phrase = AiPromptGuard.sanitizeAiText(ph, 120)
                val meaning = AiPromptGuard.sanitizeAiText(me, 220)
                if (phrase.isNotBlank() && meaning.isNotBlank()) HrJargonTranslation(phrase, meaning) else null
            }
            val unclear = partial.unclear.map { AiPromptGuard.sanitizeAiText(it, 200) }.filter { it.isNotBlank() }
            if (summary.isNotBlank() || translations.isNotEmpty() || unclear.isNotEmpty()) {
                return HrJargonReport(
                    translations = if (translations.isNotEmpty()) translations.take(8) else rulesFallback.translations,
                    unclearCriteriaNotes = if (unclear.isNotEmpty()) unclear.take(6) else rulesFallback.unclearCriteriaNotes,
                    engine = success.engine,
                    modelId = success.modelId,
                    summaryCz = summary,
                    statusNoteCz = ""
                )
            }
            return rulesFallback.copy(
                statusNoteCz = "Model " + success.engine.shortLabel + " vrátil neúplnou odpověď — zobrazuji pravidlový přehled."
            )
        }
        val plainText = AiPromptGuard.sanitizeAiText(stripped, 1200)
        val looksLikeBrokenEmptyJson = plainText == "{}" || plainText == "[]" || plainText.length < 15
        if (!looksLikeBrokenEmptyJson) {
            return HrJargonReport(
                translations = rulesFallback.translations,
                unclearCriteriaNotes = rulesFallback.unclearCriteriaNotes,
                engine = success.engine,
                modelId = success.modelId,
                summaryCz = plainText,
                statusNoteCz = ""
            )
        }

        return rulesFallback.copy(
            statusNoteCz = "Model " + success.engine.shortLabel + " vrátil prázdnou nebo nečitelnou odpověď — zobrazuji pravidlový přehled."
        )
    }

    /**
     * Hook 4: Natural-language Czech prompt -> full structured [FilterConfig].
     */
    suspend fun parseNaturalLanguageProfile(
        prompt: String,
        router: AiInferenceRouter
    ): NaturalLanguageProfilePreview {
        val rulesFallback = OnDeviceJobOrchestrator.parseNaturalLanguageProfile(prompt)
        val resolution = router.resolveActiveEngine()
        if (!resolution.ready) return rulesFallback

        val validFieldIds = JobField.entries.joinToString(", ") { it.id }
        val systemPrompt = "Jsi asistent pro nastavení filtru hledání práce v ČR. Z českého popisu uchazeče vrať POUZE JSON objekt:\n" +
            "{\n" +
            "  \"suggestedName\": \"krátký český název hledání\",\n" +
            "  \"fields\": [vyber z: " + validFieldIds + "],\n" +
            "  \"cities\": [\"města\"],\n" +
            "  \"wholeCzechia\": false,\n" +
            "  \"radiusKm\": 25,\n" +
            "  \"minSalaryCzk\": 0,\n" +
            "  \"homeOfficeMode\": \"any|hybrid|full_remote\",\n" +
            "  \"employmentTypes\": [\"full_time_hpp\"|\"part_time\"|\"ico_osvc\"|\"dpp_dpc\"],\n" +
            "  \"excludeAgencies\": true,\n" +
            "  \"positiveKeywords\": [\"...\"],\n" +
            "  \"negativeKeywords\": [\"...\"],\n" +
            "  \"mustHave\": [\"...\"],\n" +
            "  \"niceToHave\": [\"...\"],\n" +
            "  \"dealBreakers\": [\"...\"],\n" +
            "  \"highlights\": [\"stručné shrnutí pravidla v češtině\"]\n" +
            "}\nNevymýšlej nic, co uživatel nechtěl.\n" + AiPromptGuard.UNTRUSTED_DATA_RULE_CZ

        val userPrompt = AiPromptGuard.wrapUntrusted("user_search_description", prompt, 1200)
        val res = router.complete(systemPrompt, userPrompt, maxTokens = 640, budget = null)
        if (res !is AiCompletionResult.Success) return rulesFallback

        val obj = AiJsonHelper.extractJsonObject(res.text) ?: return rulesFallback
        val base = rulesFallback.config

        val aiFields = obj.stringList("fields").filter { id -> JobField.entries.any { it.id == id } }
        val aiCities = obj.stringList("cities").map { AiPromptGuard.sanitizeAiText(it, 50) }.filter { it.isNotBlank() }
        val wholeCz = obj.boolOrNull("wholeCzechia") ?: base.wholeCzechia
        val radiusKm = (obj.intOrNull("radiusKm") ?: base.radiusKm).coerceIn(5, 150)
        val minSalary = (obj.intOrNull("minSalaryCzk") ?: 0).coerceIn(0, 500_000)
        val hoMode = obj.get("homeOfficeMode")?.asStringOrNull()?.lowercase().orEmpty()
        val hoModes = when (hoMode) {
            "full_remote" -> listOf(HomeOfficeMode.FULL_REMOTE.id)
            "hybrid" -> listOf(HomeOfficeMode.HYBRID.id, HomeOfficeMode.FULL_REMOTE.id)
            else -> base.homeOfficeModes
        }
        val empTypes = obj.stringList("employmentTypes").filter { id -> EmploymentType.entries.any { it.id == id } }
        val excludeAgencies = obj.boolOrNull("excludeAgencies") ?: base.excludeAgencies
        val positiveKw = obj.stringList("positiveKeywords").map { AiPromptGuard.sanitizeAiText(it, 60) }.filter { it.isNotBlank() }
        val negativeKw = obj.stringList("negativeKeywords").map { AiPromptGuard.sanitizeAiText(it, 60) }.filter { it.isNotBlank() }
        val mustHave = obj.stringList("mustHave").map { AiPromptGuard.sanitizeAiText(it, 60) }.filter { it.isNotBlank() }
        val niceToHave = obj.stringList("niceToHave").map { AiPromptGuard.sanitizeAiText(it, 60) }.filter { it.isNotBlank() }
        val dealBreakers = obj.stringList("dealBreakers").map { AiPromptGuard.sanitizeAiText(it, 60) }.filter { it.isNotBlank() }

        val mergedCities = (if (aiCities.isNotEmpty()) aiCities else base.localityCities).distinct()
        val primaryCity = mergedCities.firstOrNull()?.let { CzechCities.findByName(it) }
        val regions = base.selectedRegions.distinct()

        val mergedConfig = base.copy(
            wholeCzechia = wholeCz,
            locationFilterEnabled = !wholeCz,
            localityCities = if (wholeCz) emptyList() else mergedCities,
            selectedRegions = if (wholeCz) emptyList() else regions,
            radiusEnabled = !wholeCz && primaryCity != null && (obj.intOrNull("radiusKm") != null || base.radiusEnabled),
            residenceName = primaryCity?.name ?: base.residenceName,
            residenceLat = primaryCity?.lat ?: base.residenceLat,
            residenceLng = primaryCity?.lng ?: base.residenceLng,
            radiusKm = radiusKm,
            homeOfficeModes = hoModes,
            employmentTypes = if (empTypes.isNotEmpty()) empTypes else base.employmentTypes,
            fieldFilterEnabled = aiFields.isNotEmpty() || base.fieldFilterEnabled,
            selectedFields = if (aiFields.isNotEmpty()) aiFields else base.selectedFields,
            salaryFilterEnabled = minSalary > 0 || base.salaryFilterEnabled,
            minSalaryCzk = if (minSalary > 0) minSalary else base.minSalaryCzk,
            excludeAgencies = excludeAgencies,
            customPositiveKeywords = (positiveKw + base.customPositiveKeywords).distinct().take(15),
            customNegativeKeywords = (negativeKw + base.customNegativeKeywords).distinct().take(15),
            mustHaveKeywords = (mustHave + base.mustHaveKeywords).distinct().take(10),
            niceToHaveKeywords = (niceToHave + base.niceToHaveKeywords).distinct().take(10),
            dealBreakerKeywords = (dealBreakers + base.dealBreakerKeywords).distinct().take(10)
        )

        val suggestedName = AiPromptGuard.sanitizeAiText(obj.get("suggestedName")?.asStringOrNull(), 80)
            .takeIf { it.isNotBlank() } ?: rulesFallback.suggestedName
        val aiHighlights = obj.stringList("highlights").map { AiPromptGuard.sanitizeAiText(it, 120) }.filter { it.isNotBlank() }
        val highlights = (if (aiHighlights.isNotEmpty()) aiHighlights else rulesFallback.extractedHighlights).take(8)

        return NaturalLanguageProfilePreview(
            suggestedName = suggestedName,
            config = mergedConfig,
            extractedHighlights = highlights,
            usedOnDeviceLlm = !res.engine.isCloud,
            engine = res.engine,
            modelId = res.modelId
        )
    }

    /**
     * Hook 5: AI CSS selector repair proposal for [SelfHealingCoordinator].
     * Validates every proposed selector with Jsoup before accepting.
     */
    suspend fun suggestSelectorRules(
        htmlSkeleton: String,
        currentVersion: Int,
        router: AiInferenceRouter
    ): Pair<SelectorRuleSet, AiEngine>? {
        val resolution = router.resolveActiveEngine()
        if (!resolution.ready) return null

        val systemPrompt = "Jsi expert na CSS selektory pro parsování českých pracovních portálů. " +
            "Z HTML kostry navrhni CSS selektory pro karty pracovních nabídek a vrať POUZE JSON objekt: " +
            "{\"cardSelector\":\"...\",\"titleSelector\":\"...\",\"companySelector\":\"...\",\"locationSelector\":\"...\",\"salarySelector\":\"...\",\"linkSelector\":\"...\"}. " +
            "Žádný jiný text.\n" + AiPromptGuard.UNTRUSTED_DATA_RULE_CZ

        val userPrompt = AiPromptGuard.wrapUntrusted("html_skeleton", htmlSkeleton, 5500)
        val res = router.complete(systemPrompt, userPrompt, maxTokens = 256, budget = null)
        if (res !is AiCompletionResult.Success) return null

        val obj = AiJsonHelper.extractJsonObject(res.text) ?: return null
        val card = obj.get("cardSelector")?.asStringOrNull()?.trim().orEmpty()
        val title = obj.get("titleSelector")?.asStringOrNull()?.trim().orEmpty()
        val rawLink = obj.get("linkSelector")?.asStringOrNull()?.trim().orEmpty().ifBlank { "a[href]" }
        if (!AiPromptGuard.isValidCssSelector(card) || !AiPromptGuard.isValidCssSelector(title)) return null
        val link = if (AiPromptGuard.isValidCssSelector(rawLink)) rawLink else "a[href]"

        val companySel = obj.get("companySelector")?.asStringOrNull()?.trim()?.takeIf { AiPromptGuard.isValidCssSelector(it) }
        val locSel = obj.get("locationSelector")?.asStringOrNull()?.trim()?.takeIf { AiPromptGuard.isValidCssSelector(it) }
        val salSel = obj.get("salarySelector")?.asStringOrNull()?.trim()?.takeIf { AiPromptGuard.isValidCssSelector(it) }

        val rules = SelectorRuleSet(
            parserVersion = currentVersion + 1,
            cardSelectors = listOf(card),
            titleSelectors = listOf(title),
            companySelectors = listOfNotNull(companySel).ifEmpty { listOf("[class*='company']", "span") },
            locationSelectors = listOfNotNull(locSel).ifEmpty { listOf("[class*='location']", "[class*='locality']") },
            salarySelectors = listOfNotNull(salSel).ifEmpty { listOf("[class*='salary']") },
            linkSelectors = listOf(link)
        )
        return rules to res.engine
    }

    data class AiSynonymResult(
        val terms: List<String>,
        val engine: AiEngine,
        val modelId: String = "",
        val errorCz: String? = null
    )

    /**
     * Asks the active AI engine (local Gemma 4 or Cloud AI) for 5–8 short Czech/English
     * alternative expressions used in job listings for the user's search query.
     * Falls back cleanly without faking AI provenance when no model is ready.
     */
    suspend fun suggestSearchSynonyms(
        rawQuery: String,
        existingSynonyms: List<String>,
        router: AiInferenceRouter
    ): AiSynonymResult {
        val cleanedQuery = rawQuery.trim()
        if (cleanedQuery.length < 2) {
            return AiSynonymResult(emptyList(), AiEngine.RULES, errorCz = "Zadej alespoň 2 znaky.")
        }
        val resolution = router.resolveActiveEngine()
        if (!resolution.ready) {
            return AiSynonymResult(
                terms = emptyList(),
                engine = AiEngine.RULES,
                errorCz = resolution.statusNoteCz.ifBlank { "AI není k dispozici." }
            )
        }

        val systemPrompt = "Jsi pomocník pro vyhledávání pracovních nabídek v Česku. " +
            "Pro zadaný výraz najdi 5 až 8 krátkých českých nebo běžných anglických podobných výrazů, " +
            "názvů pozic nebo benefitů, které firmy v inzerátech používají místo zadaného slova. " +
            "Vrať POUZE platné JSON pole řetězců, např. [\"výraz 1\", \"výraz 2\"]. " +
            "Bez dalšího textu, bez vysvětlování.\n" +
            AiPromptGuard.UNTRUSTED_DATA_RULE_CZ
        val existingHint = if (existingSynonyms.isNotEmpty()) {
            "\nUž zobrazené podobné výrazy (neopakuj je): " + existingSynonyms.take(12).joinToString(", ")
        } else ""
        val userPrompt = AiPromptGuard.wrapUntrusted("search_query", cleanedQuery, 120) + existingHint

        return when (val res = router.complete(systemPrompt, userPrompt, maxTokens = 180)) {
            is AiCompletionResult.Failure -> AiSynonymResult(
                terms = emptyList(),
                engine = AiEngine.RULES,
                errorCz = SecretRedactor.redact(res.reasonCz)
            )
            is AiCompletionResult.Success -> {
                val excluded = buildSet {
                    add(cz.jobscout.app.domain.filter.JobSearchSynonyms.normalize(cleanedQuery))
                    existingSynonyms.forEach { add(cz.jobscout.app.domain.filter.JobSearchSynonyms.normalize(it)) }
                }
                val parsed = AiJsonHelper.parseStringArray(res.text)
                    .map { AiPromptGuard.sanitizeAiText(it, 48) }
                    .filter { it.length in 2..48 }
                    .filter { cz.jobscout.app.domain.filter.JobSearchSynonyms.normalize(it) !in excluded }
                    .distinctBy { cz.jobscout.app.domain.filter.JobSearchSynonyms.normalize(it) }
                    .take(8)
                if (parsed.isEmpty()) {
                    AiSynonymResult(
                        terms = emptyList(),
                        engine = res.engine,
                        modelId = res.modelId,
                        errorCz = "AI nenašla další vhodné podobné výrazy."
                    )
                } else {
                    AiSynonymResult(
                        terms = parsed,
                        engine = res.engine,
                        modelId = res.modelId
                    )
                }
            }
        }
    }

    data class AiTasteProfileResult(
        val summaryCz: String,
        val extraKeywords: List<String> = emptyList(),
        val engine: AiEngine = AiEngine.RULES,
        val modelId: String = "",
        val errorCz: String = ""
    )

    data class AiCvProfileResult(
        val profile: ExtractedCvProfile,
        val usedAi: Boolean,
        val engine: AiEngine = AiEngine.RULES,
        val modelId: String = "",
        val statusNoteCz: String = ""
    )

    /**
     * Builds the prompt for AI taste profile synthesis.
     * Structurally accepts ONLY [WorkProfileSnapshot] — personal fields (name/age/gender) can NEVER enter this prompt.
     */
    fun buildTasteProfilePrompt(
        workProfile: WorkProfileSnapshot,
        likedTitles: List<String>,
        dismissedTitles: List<String>
    ): String {
        val sb = StringBuilder()
        if (workProfile.lastOrTargetRole.isNotBlank()) {
            sb.appendLine("Cílová / poslední pozice: " + AiPromptGuard.sanitizeAiText(workProfile.lastOrTargetRole, 90))
        }
        if (workProfile.educationLevel != EducationLevel.NONE) {
            sb.appendLine("Vzdělání: " + workProfile.educationLevel.labelCz)
        }
        if (workProfile.skills.isNotEmpty()) {
            sb.appendLine("Dovednosti: " + workProfile.skills.take(12).joinToString(", ") { AiPromptGuard.sanitizeAiText(it, 40) })
        }
        if (workProfile.languages.isNotEmpty()) {
            sb.appendLine("Jazyky: " + workProfile.languages.take(6).joinToString(", ") { AiPromptGuard.sanitizeAiText(it, 30) })
        }
        if (workProfile.licenses.isNotEmpty()) {
            sb.appendLine("Oprávnění: " + workProfile.licenses.take(8).joinToString(", ") { AiPromptGuard.sanitizeAiText(it, 40) })
        }
        if (workProfile.preferredLocations.isNotEmpty()) {
            sb.appendLine("Lokality: " + workProfile.preferredLocations.take(5).joinToString(", ") { AiPromptGuard.sanitizeAiText(it, 40) })
        }
        if (likedTitles.isNotEmpty()) {
            sb.appendLine("Oblíbené nabídky (❤️): " + likedTitles.take(12).joinToString(" | ") { AiPromptGuard.sanitizeAiText(it, 70) })
        }
        if (dismissedTitles.isNotEmpty()) {
            sb.appendLine("Odmítnuté nabídky (✕): " + dismissedTitles.take(8).joinToString(" | ") { AiPromptGuard.sanitizeAiText(it, 70) })
        }
        return sb.toString().trim()
    }

    suspend fun generateTasteProfileSummary(
        router: AiInferenceRouter,
        workProfile: WorkProfileSnapshot,
        likedTitles: List<String>,
        dismissedTitles: List<String>,
        budget: CheckBudget? = null
    ): AiTasteProfileResult {
        val resolution = router.resolveActiveEngine()
        if (!resolution.ready) {
            return AiTasteProfileResult(
                summaryCz = "",
                errorCz = resolution.statusNoteCz.ifBlank { "AI není připravená — používá se pravidlový profil." }
            )
        }
        val userPrompt = buildTasteProfilePrompt(workProfile, likedTitles, dismissedTitles)
        if (userPrompt.isBlank()) {
            return AiTasteProfileResult(summaryCz = "", errorCz = "Zatím chybí dostatek voleb nebo pracovní profil.")
        }
        val systemPrompt = "Jsi asistent pro hledání práce v ČR. Na základě pracovního profilu a označených pozic " +
            "vytvoř stručné 1–2 věté shrnutí v češtině (tykání, civilní tón, bez slova HR) jaké role uživatele zajímají, " +
            "a 3–6 souvisejících klíčových slov. Vrať POUZE JSON objekt: " +
            """{"summaryCz":"...","keywords":["..."]}.""" + "\n" +
            AiPromptGuard.UNTRUSTED_DATA_RULE_CZ

        return when (val res = router.complete(systemPrompt, userPrompt, maxTokens = 260, budget = budget)) {
            is AiCompletionResult.Failure -> AiTasteProfileResult(
                summaryCz = "",
                errorCz = SecretRedactor.redact(res.reasonCz)
            )
            is AiCompletionResult.Success -> {
                val parsed = AiJsonHelper.parseTasteProfile(res.text)
                if (parsed.first.isBlank()) {
                    AiTasteProfileResult(
                        summaryCz = "",
                        engine = res.engine,
                        modelId = res.modelId,
                        errorCz = "AI nevrátila čitelné shrnutí preferencí."
                    )
                } else {
                    AiTasteProfileResult(
                        summaryCz = AiPromptGuard.sanitizeAiText(parsed.first, 260),
                        extraKeywords = parsed.second.map { AiPromptGuard.sanitizeAiText(it, 36) }.filter { it.length >= 2 }.take(6),
                        engine = res.engine,
                        modelId = res.modelId
                    )
                }
            }
        }
    }

    suspend fun extractProfileFromCvWithAi(
        router: AiInferenceRouter,
        rawCvText: String,
        budget: CheckBudget? = null
    ): AiCvProfileResult {
        val offlineFallback = CvProfileExtractor.extractFromText(rawCvText)
        val redacted = CvProfileExtractor.redactPiiForAi(rawCvText)
        if (redacted.length < 30) {
            return AiCvProfileResult(
                profile = offlineFallback,
                usedAi = false,
                statusNoteCz = "Text životopisu je příliš krátký pro AI analýzu."
            )
        }
        val resolution = router.resolveActiveEngine()
        if (!resolution.ready) {
            return AiCvProfileResult(
                profile = offlineFallback,
                usedAi = false,
                statusNoteCz = resolution.statusNoteCz.ifBlank { "AI není připravená — použit offline parser." }
            )
        }

        val systemPrompt = "Jsi extraktor pracovního profilu ze životopisu v češtině. " +
            "NIKDY nevytahuj jméno, věk, pohlaví, e-mail, telefon ani adresu. " +
            "Vrať POUZE platný JSON objekt: " +
            """{"lastOrTargetRole":"","educationLevel":"NONE|PRIMARY|VOCATIONAL|HIGH_SCHOOL|HIGHER_VOCATIONAL|UNIVERSITY","skills":[],"languages":[],"licenses":[],"preferredLocations":[],"preferredRemoteMode":"ANY|ONSITE|HYBRID|REMOTE","preferredContractTypes":[]}.""" + "\n" +
            AiPromptGuard.UNTRUSTED_DATA_RULE_CZ
        val userPrompt = AiPromptGuard.wrapUntrusted("cv_text", redacted, 4500)

        return when (val res = router.complete(systemPrompt, userPrompt, maxTokens = 450, budget = budget)) {
            is AiCompletionResult.Failure -> AiCvProfileResult(
                profile = offlineFallback,
                usedAi = false,
                statusNoteCz = "AI selhala (" + SecretRedactor.redact(res.reasonCz) + ") — použit offline parser."
            )
            is AiCompletionResult.Success -> {
                val aiParsed = AiJsonHelper.parseExtractedCvProfile(res.text)
                if (aiParsed == null || !aiParsed.hasAnyData()) {
                    AiCvProfileResult(
                        profile = offlineFallback,
                        usedAi = false,
                        engine = res.engine,
                        modelId = res.modelId,
                        statusNoteCz = "AI nevrátila strukturovaný profil — použit offline parser."
                    )
                } else {
                    val merged = ExtractedCvProfile(
                        lastOrTargetRole = aiParsed.lastOrTargetRole.ifBlank { offlineFallback.lastOrTargetRole },
                        educationLevel = if (aiParsed.educationLevel != EducationLevel.NONE) aiParsed.educationLevel else offlineFallback.educationLevel,
                        skills = (aiParsed.skills + offlineFallback.skills).distinct().take(15),
                        languages = (aiParsed.languages + offlineFallback.languages).distinct().take(8),
                        licenses = (aiParsed.licenses + offlineFallback.licenses).distinct().take(10),
                        preferredLocations = (aiParsed.preferredLocations + offlineFallback.preferredLocations).distinct().take(5),
                        preferredRemoteMode = if (aiParsed.preferredRemoteMode != PreferredRemoteMode.ANY) aiParsed.preferredRemoteMode else offlineFallback.preferredRemoteMode,
                        preferredContractTypes = (aiParsed.preferredContractTypes + offlineFallback.preferredContractTypes).distinct()
                    )
                    AiCvProfileResult(
                        profile = merged,
                        usedAi = true,
                        engine = res.engine,
                        modelId = res.modelId,
                        statusNoteCz = "Návrh profilu připraven pomocí AI (" + res.modelId.ifBlank { res.engine.shortLabel } + "). Zkontroluj ho před uložením."
                    )
                }
            }
        }
    }

    /**
     * Builds the prompt for job-specific CV tailoring advice.
     * ANTI-DISCRIMINATION GUARANTEE: Structurally accepts ONLY [WorkProfileSnapshot],
     * so name, age, gender, and contact details can never enter the prompt.
     */
    fun buildCvTailoringPrompt(
        workProfile: WorkProfileSnapshot,
        job: JobListingEntity
    ): String {
        val offline = CvTailoringAdvisor.analyze(workProfile, job)
        val sb = StringBuilder()
        sb.appendLine("=== PRACOVNÍ PROFIL UCHAZEČE (bez osobních údajů) ===")
        if (workProfile.lastOrTargetRole.isNotBlank()) {
            sb.appendLine("Cílová / poslední pozice: " + AiPromptGuard.sanitizeAiText(workProfile.lastOrTargetRole, 100))
        }
        if (workProfile.educationLevel != EducationLevel.NONE) {
            sb.appendLine("Vzdělání: " + workProfile.educationLevel.labelCz)
        }
        if (workProfile.skills.isNotEmpty()) {
            sb.appendLine("Dovednosti: " + workProfile.skills.take(15).joinToString(", ") { AiPromptGuard.sanitizeAiText(it, 45) })
        }
        if (workProfile.languages.isNotEmpty()) {
            sb.appendLine("Jazyky: " + workProfile.languages.take(6).joinToString(", ") { AiPromptGuard.sanitizeAiText(it, 30) })
        }
        if (workProfile.licenses.isNotEmpty()) {
            sb.appendLine("Oprávnění: " + workProfile.licenses.take(8).joinToString(", ") { AiPromptGuard.sanitizeAiText(it, 40) })
        }
        if (offline.matchedHighlights.isNotEmpty()) {
            sb.appendLine("Už nalezené shody: " + offline.matchedHighlights.joinToString(", "))
        }
        if (offline.missingKeywords.isNotEmpty()) {
            sb.appendLine("Požadavky z inzerátu chybějící v profilu: " + offline.missingKeywords.joinToString(", "))
        }
        sb.appendLine()
        val jobBody = buildString {
            appendLine("Pozice: " + job.title)
            if (job.company.isNotBlank()) appendLine("Firma: " + job.company)
            if (job.location.isNotBlank()) appendLine("Lokalita: " + job.location)
            if (job.contractType.isNotBlank()) appendLine("Úvazek: " + job.contractType)
            if (job.hasHomeOffice) appendLine("Home office: ano")
            appendLine("Popis:")
            appendLine(job.fullDescription.ifBlank { job.snippet })
        }
        sb.append(AiPromptGuard.wrapUntrusted("job_posting", jobBody, 3500))
        return sb.toString().trim()
    }

    /**
     * Generates concrete Czech CV tailoring recommendations for a specific job posting.
     * Strictly uses [WorkProfileSnapshot] (no name, age, gender, or contact info).
     */
    suspend fun generateCvTailoringAdvice(
        workProfile: WorkProfileSnapshot,
        job: JobListingEntity,
        router: AiInferenceRouter,
        budget: CheckBudget? = null
    ): CvAiTailoringAdvice {
        if (!workProfile.hasWorkData()) {
            return CvAiTailoringAdvice(
                errorCz = "Nejprve vyplň alespoň pár dovedností nebo nahraj CV v sekci Můj profil."
            )
        }
        val resolution = router.resolveActiveEngine()
        if (!resolution.ready) {
            return CvAiTailoringAdvice(
                errorCz = resolution.statusNoteCz.ifBlank { "AI není k dispozici — používá se offline porovnání." }
            )
        }
        val systemPrompt = "Jsi praktický kariérní průvodce pro český pracovní trh. " +
            "Piš česky, tykej, klidným a lidským tónem, genderově neutrálně, bez klišé a NIKDY nepoužívej slovo HR. " +
            "Na základě pracovního profilu uchazeče a konkrétní nabídky práce navrhni úpravy životopisu. " +
            "Nevymýšlej si dovednosti, které uchazeč nemá. " +
            "Vrať POUZE platný JSON objekt se 3 poli krátkých praktických bodů (každé 1 až 3 body, max 130 znaků na bod): " +
            "{\"introHighlights\":[\"...\"],\"experienceTweaks\":[\"...\"],\"gapSuggestions\":[\"...\"]}. " +
            "introHighlights = Co vypíchnout do úvodu CV, experienceTweaks = Jak upravit popis zkušeností, gapSuggestions = Co případně doplnit. " +
            "Žádný jiný text mimo JSON.\n" + AiPromptGuard.UNTRUSTED_DATA_RULE_CZ
        val userPrompt = buildCvTailoringPrompt(workProfile, job)

        return when (val res = router.complete(systemPrompt, userPrompt, maxTokens = 450, budget = budget)) {
            is AiCompletionResult.Failure -> CvAiTailoringAdvice(
                errorCz = "AI doporučení se nepodařilo vygenerovat: " + SecretRedactor.redact(res.reasonCz)
            )
            is AiCompletionResult.Success -> {
                val parsed = AiJsonHelper.parseCvTailoringAdvice(res.text)
                if (parsed == null || !parsed.hasContent) {
                    CvAiTailoringAdvice(
                        engine = res.engine,
                        modelId = res.modelId,
                        errorCz = "AI nevrátila čitelná doporučení k úpravě CV."
                    )
                } else {
                    parsed.copy(engine = res.engine, modelId = res.modelId)
                }
            }
        }
    }
}

internal object AiJsonHelper {

    fun parseCvTailoringAdvice(raw: String): CvAiTailoringAdvice? {
        val cleaned = stripCodeFence(raw)
        val objStart = cleaned.indexOf('{')
        val objEnd = cleaned.lastIndexOf('}')
        if (objStart >= 0 && objEnd > objStart) {
            val obj = runCatching { JsonParser.parseString(cleaned.substring(objStart, objEnd + 1)).asJsonObject }.getOrNull()
            if (obj != null) {
                val intro = obj.stringList("introHighlights")
                    .map { AiPromptGuard.sanitizeAiText(it, 150) }
                    .filter { it.length >= 4 }.take(4)
                val exp = obj.stringList("experienceTweaks")
                    .map { AiPromptGuard.sanitizeAiText(it, 150) }
                    .filter { it.length >= 4 }.take(4)
                val gaps = obj.stringList("gapSuggestions")
                    .map { AiPromptGuard.sanitizeAiText(it, 150) }
                    .filter { it.length >= 4 }.take(4)
                if (intro.isNotEmpty() || exp.isNotEmpty() || gaps.isNotEmpty()) {
                    return CvAiTailoringAdvice(
                        introHighlights = intro,
                        experienceTweaks = exp,
                        gapSuggestions = gaps
                    )
                }
            }
        }
        return null
    }

    fun parseTasteProfile(raw: String): Pair<String, List<String>> {
        val cleaned = stripCodeFence(raw)
        val objStart = cleaned.indexOf('{')
        val objEnd = cleaned.lastIndexOf('}')
        if (objStart >= 0 && objEnd > objStart) {
            val obj = runCatching { JsonParser.parseString(cleaned.substring(objStart, objEnd + 1)).asJsonObject }.getOrNull()
            if (obj != null) {
                val summary = obj.get("summaryCz")?.asStringOrNull()?.trim().orEmpty()
                val kws = obj.stringList("keywords")
                return summary to kws
            }
        }
        return "" to emptyList()
    }

    fun parseExtractedCvProfile(raw: String): ExtractedCvProfile? {
        val cleaned = stripCodeFence(raw)
        val objStart = cleaned.indexOf('{')
        val objEnd = cleaned.lastIndexOf('}')
        if (objStart < 0 || objEnd <= objStart) return null
        val obj = runCatching { JsonParser.parseString(cleaned.substring(objStart, objEnd + 1)).asJsonObject }.getOrNull()
            ?: return null
        return ExtractedCvProfile(
            lastOrTargetRole = obj.get("lastOrTargetRole")?.asStringOrNull()?.trim()?.take(80).orEmpty(),
            educationLevel = EducationLevel.fromId(obj.get("educationLevel")?.asStringOrNull()),
            skills = obj.stringList("skills").map { it.take(40) }.take(15),
            languages = obj.stringList("languages").map { it.take(30) }.take(8),
            licenses = obj.stringList("licenses").map { it.take(40) }.take(10),
            preferredLocations = obj.stringList("preferredLocations").map { it.take(40) }.take(5),
            preferredRemoteMode = PreferredRemoteMode.fromId(obj.get("preferredRemoteMode")?.asStringOrNull()),
            preferredContractTypes = obj.stringList("preferredContractTypes")
        )
    }

    private const val FENCE = "~~~"


    fun parseStringArray(raw: String): List<String> {
        val cleaned = stripCodeFence(raw)
        val arrStart = cleaned.indexOf('[')
        val arrEnd = cleaned.lastIndexOf(']')
        if (arrStart >= 0 && arrEnd > arrStart) {
            val parsed = runCatching {
                JsonParser.parseString(cleaned.substring(arrStart, arrEnd + 1)).asJsonArray
                    .mapNotNull { it.asStringOrNull()?.trim()?.takeIf { s -> s.isNotBlank() } }
            }.getOrNull()
            if (!parsed.isNullOrEmpty()) return parsed
        }
        val obj = extractJsonObject(cleaned)
        if (obj != null) {
            for (key in listOf("synonyms", "terms", "vyrazy", "items")) {
                val list = obj.stringList(key)
                if (list.isNotEmpty()) return list
            }
        }
        return emptyList()
    }

    fun extractJsonObject(raw: String): JsonObject? {
        val cleaned = stripCodeFence(raw)
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching {
            JsonParser.parseString(cleaned.substring(start, end + 1)).asJsonObject
        }.getOrNull()
    }

    fun parseExtractedJobs(
        raw: String,
        sourceId: String,
        baseUrl: String,
        engine: AiEngine
    ): List<ParsedJobListing> {
        val obj = extractJsonObject(raw) ?: return emptyList()
        val arr = obj.getAsJsonArray("jobs") ?: return emptyList()
        val portal = PortalId.fromId(sourceId) ?: PortalId.JOBS_CZ
        val out = mutableListOf<ParsedJobListing>()
        for (el in arr) {
            if (!el.isJsonObject) continue
            val o = el.asJsonObject
            val title = AiPromptGuard.sanitizeAiText(o.get("title")?.asStringOrNull(), 180)
            if (title.length < 3) continue
            val company = AiPromptGuard.sanitizeAiText(o.get("company")?.asStringOrNull(), 120).ifBlank { "Neuvedeno" }
            val location = AiPromptGuard.sanitizeAiText(o.get("location")?.asStringOrNull(), 120)
            val salaryText = AiPromptGuard.sanitizeAiText(o.get("salaryText")?.asStringOrNull(), 80)
            val rawUrl = o.get("url")?.asStringOrNull()?.trim().orEmpty()
            val resolved = resolveUrl(baseUrl, rawUrl)
            val safeUrl = SafeUrlValidator.sanitizeWebUrl(resolved, allowHttp = true)
                ?: SafeUrlValidator.sanitizeWebUrl(baseUrl, allowHttp = true)
                ?: continue
            val snippet = AiPromptGuard.sanitizeAiText(o.get("snippet")?.asStringOrNull(), 360)
            out += ParsedJobListing(
                id = stableId(sourceId, safeUrl.ifBlank { "$title|$company" }),
                portalId = portal,
                title = title,
                company = company,
                location = location,
                salaryText = salaryText,
                url = safeUrl,
                snippet = snippet,
                publishedText = "",
                sourceId = sourceId,
                aiModelUsed = engine.shortLabel
            )
            if (out.size >= 20) break
        }
        return out
    }

    fun stripMarkdownFences(raw: String): String = stripCodeFence(raw)

    data class PartialHrJargon(
        val summary: String,
        val translations: List<Pair<String, String>>,
        val unclear: List<String>
    )

    fun looksLikeJson(text: String): Boolean {
        val t = text.trimStart()
        return t.startsWith("{") || t.startsWith("[") ||
            text.contains("\"summaryCz\"") || text.contains("\"translations\"") || text.contains("\"unclearCriteria\"")
    }

    /** Reads a JSON string literal starting at the opening quote; returns null if unterminated. */
    private fun readJsonString(text: String, openQuote: Int): Pair<String, Int>? {
        val sb = StringBuilder()
        var i = openQuote + 1
        while (i < text.length) {
            val c = text[i]
            when {
                c == '\\' && i + 1 < text.length -> {
                    val n = text[i + 1]
                    when (n) {
                        'n' -> sb.append('\n')
                        't' -> sb.append('\t')
                        'r' -> {}
                        'u' -> {
                            if (i + 5 < text.length) {
                                text.substring(i + 2, i + 6).toIntOrNull(16)?.let { sb.append(it.toChar()) }
                                i += 4
                            }
                        }
                        else -> sb.append(n)
                    }
                    i += 2
                }
                c == '"' -> return sb.toString() to i + 1
                else -> { sb.append(c); i++ }
            }
        }
        return null
    }

    private fun stringValueAfterKey(text: String, key: String, from: Int = 0): Pair<String, Int>? {
        val k = text.indexOf("\"" + key + "\"", from)
        if (k < 0) return null
        val colon = text.indexOf(':', k + key.length + 2)
        if (colon < 0) return null
        var q = colon + 1
        while (q < text.length && text[q].isWhitespace()) q++
        if (q >= text.length || text[q] != '"') return null
        return readJsonString(text, q)
    }

    /** Recovers complete fields from truncated / malformed HR jargon JSON. */
    fun recoverPartialHrJargon(text: String): PartialHrJargon {
        val summary = stringValueAfterKey(text, "summaryCz")?.first.orEmpty().trim()

        val translations = mutableListOf<Pair<String, String>>()
        val tKey = text.indexOf("\"translations\"")
        val uKey = text.indexOf("\"unclearCriteria\"")
        if (tKey >= 0) {
            val end = if (uKey > tKey) uKey else text.length
            val section = text.substring(tKey, end)
            var pos = 0
            while (true) {
                val ph = stringValueAfterKey(section, "phrase", pos) ?: break
                val me = stringValueAfterKey(section, "meaning", ph.second) ?: break
                val nextPhrase = section.indexOf("\"phrase\"", ph.second)
                if (nextPhrase in 0 until me.second && section.indexOf("\"meaning\"", ph.second) > nextPhrase) {
                    pos = nextPhrase; continue
                }
                translations += ph.first.trim() to me.first.trim()
                pos = me.second
            }
        }

        val unclear = mutableListOf<String>()
        if (uKey >= 0) {
            val open = text.indexOf('[', uKey)
            if (open >= 0) {
                var i = open + 1
                while (i < text.length) {
                    val c = text[i]
                    if (c == ']') break
                    if (c == '"') {
                        val r = readJsonString(text, i) ?: break
                        unclear += r.first.trim()
                        i = r.second
                    } else i++
                }
            }
        }
        return PartialHrJargon(summary, translations, unclear.filter { it.isNotBlank() })
    }

    private fun stripCodeFence(raw: String): String {
        val t = raw.trim()
        val backtickFence = "\u0060\u0060\u0060"
        val fence = when {
            t.contains(backtickFence) -> backtickFence
            t.contains(FENCE) -> FENCE
            else -> return t
        }
        val startIdx = t.indexOf(fence)
        val afterStart = t.substring(startIdx + fence.length)
        val firstNl = afterStart.indexOf('\n')
        val body = if (firstNl >= 0) afterStart.substring(firstNl + 1) else afterStart
        val endIdx = body.lastIndexOf(fence)
        return (if (endIdx >= 0) body.substring(0, endIdx) else body).trim()
    }

    private fun resolveUrl(baseUrl: String, href: String): String {
        if (href.isBlank()) return ""
        if (href.startsWith("http://") || href.startsWith("https://")) return href
        return runCatching { URI(baseUrl).resolve(href).toString() }.getOrDefault(href)
    }

    private fun stableId(sourceId: String, key: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest((sourceId + "|" + key).toByteArray())
        val hex = digest.take(8).joinToString("") { "%02x".format(it) }
        return sourceId + "_ai_" + hex
    }
}

private fun JsonElement.asStringOrNull(): String? =
    if (isJsonPrimitive) runCatching { asString }.getOrNull() else null

private fun JsonObject.stringList(key: String): List<String> {
    val arr = getAsJsonArray(key) ?: return emptyList()
    return arr.mapNotNull { it.asStringOrNull()?.trim()?.takeIf { s -> s.isNotBlank() } }.distinct()
}

private fun JsonObject.intOrNull(key: String): Int? =
    get(key)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asInt }.getOrNull() }

private fun JsonObject.boolOrNull(key: String): Boolean? =
    get(key)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asBoolean }.getOrNull() }
