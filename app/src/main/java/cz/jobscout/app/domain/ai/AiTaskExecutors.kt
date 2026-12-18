package cz.jobscout.app.domain.ai

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import cz.jobscout.app.data.db.JobListingEntity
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
            "Nevymýšlej nabídky, které v textu nejsou. Maximálně 20 položek."
        val userPrompt = "Zdroj: " + sourceId + "\nBase URL: " + baseUrl + "\n\nHTML kostra:\n" + htmlSkeleton.take(5500)

        return when (val res = router.complete(systemPrompt, userPrompt, maxTokens = 1024, budget = budgetProvider())) {
            is AiCompletionResult.Failure -> LlmFallbackResult.Failed(res.reasonCz)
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
 * Every executor falls back gracefully to deterministic rules and NEVER fakes AI provenance.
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
            "Žádný další text."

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

        val userPrompt = buildString {
            append("Profil uchazeče: ").append(profileSummary).append("\n\n")
            append("Nabídka:\n")
            append("Pozice: ").append(job.title).append("\n")
            append("Firma: ").append(job.company).append("\n")
            append("Lokalita: ").append(job.location).append("\n")
            if (job.salaryText.isNotBlank()) append("Mzda: ").append(job.salaryText).append("\n")
            if (job.snippet.isNotBlank()) append("Popis: ").append(job.snippet.take(700)).append("\n")
            append("Aktuální pravidlové skóre: ").append(job.matchScore).append("/100")
        }

        val res = router.complete(systemPrompt, userPrompt, maxTokens = 200, budget = budget)
        if (res !is AiCompletionResult.Success) return null

        val obj = AiJsonHelper.extractJsonObject(res.text) ?: return null
        val delta = (obj.intOrNull("scoreDelta") ?: 0).coerceIn(-15, 15)
        val reason = obj.get("reasonCz")?.asStringOrNull()?.trim()?.take(130).orEmpty()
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
                statusNoteCz = resolution.statusNoteCz.ifBlank {
                    "AI model není momentálně připraven — zobrazuji pravidlový přehled."
                }
            )
        }

        val systemPrompt = "Jsi upřímný český překladač pracovních inzerátů a HR newspeaku. " +
            "Vrať POUZE JSON objekt: {" +
            "\"summaryCz\":\"stručné věcné shrnutí pozice, plusů a případných rizik v češtině (2–3 věty)\"," +
            "\"translations\":[{\"phrase\":\"fráze z inzerátu\",\"meaning\":\"co to reálně znamená česky\"}]," +
            "\"unclearCriteria\":[\"co v inzerátu chybí nebo na co se zeptat na pohovoru\"]" +
            "}. Nepiš nic mimo JSON."

        val userPrompt = buildString {
            append("Pozice: ").append(job.title).append("\n")
            append("Firma: ").append(job.company).append("\n")
            append("Lokalita: ").append(job.location).append("\n")
            append("Mzda: ").append(job.salaryText.ifBlank { "neuvedena" }).append("\n")
            append("Home office: ").append(if (job.hasHomeOffice) "ano" else "neuvedeno").append("\n")
            append("Text inzerátu: ").append(job.snippet.take(1200))
        }

        val res = router.complete(systemPrompt, userPrompt, maxTokens = 512, budget = null)
        if (res is AiCompletionResult.Failure) {
            return rulesFallback.copy(
                statusNoteCz = res.reasonCz.ifBlank {
                    "AI vysvětlení se nepodařilo dokončit — zobrazuji pravidlový přehled."
                }
            )
        }
        val success = res as AiCompletionResult.Success

        val obj = AiJsonHelper.extractJsonObject(success.text)
        if (obj != null) {
            val summary = obj.get("summaryCz")?.asStringOrNull()?.trim().orEmpty()
            val translations = mutableListOf<HrJargonTranslation>()
            obj.getAsJsonArray("translations")?.forEach { el ->
                if (el.isJsonObject) {
                    val o = el.asJsonObject
                    val phrase = o.get("phrase")?.asStringOrNull()?.trim().orEmpty()
                    val meaning = o.get("meaning")?.asStringOrNull()?.trim().orEmpty()
                    if (phrase.isNotBlank() && meaning.isNotBlank()) {
                        translations += HrJargonTranslation(phrase, meaning)
                    }
                }
            }
            val unclear = mutableListOf<String>()
            obj.getAsJsonArray("unclearCriteria")?.forEach { el ->
                val s = el.asStringOrNull()?.trim().orEmpty()
                if (s.isNotBlank()) unclear += s
            }
            if (summary.isNotBlank() || translations.isNotEmpty() || unclear.isNotEmpty()) {
                return HrJargonReport(
                    translations = if (translations.isNotEmpty()) translations else rulesFallback.translations,
                    unclearCriteriaNotes = if (unclear.isNotEmpty()) unclear else rulesFallback.unclearCriteriaNotes,
                    engine = success.engine,
                    modelId = success.modelId,
                    summaryCz = summary,
                    statusNoteCz = ""
                )
            }
        }

        // Resilient fallback: if Gemma 4 returns coherent plain Czech text (or fenced prose)
        // instead of strict JSON, surface it as summaryCz instead of discarding it silently.
        val plainText = AiJsonHelper.stripMarkdownFences(success.text).trim()
        val looksLikeBrokenEmptyJson = plainText == "{}" || plainText == "[]" || plainText.length < 15
        if (!looksLikeBrokenEmptyJson) {
            return HrJargonReport(
                translations = rulesFallback.translations,
                unclearCriteriaNotes = rulesFallback.unclearCriteriaNotes,
                engine = success.engine,
                modelId = success.modelId,
                summaryCz = plainText.take(1200),
                statusNoteCz = ""
            )
        }

        return rulesFallback.copy(
            statusNoteCz = "Model " + success.engine.shortLabel + " vrátil prázdnou nebo nečitelnou odpověď — zobrazuji pravidlový přehled."
        )
    }

    /**
     * Hook 4: Natural-language Czech prompt -> full structured [FilterConfig]
     * (including fields, locality, radius, salary, home office, agency exclusion,
     * and Must-Have / Nice-to-Have / Deal-Breaker rules) for both Wizard and Saved-Search Editor.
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
            "}\nNevymýšlej nic, co uživatel nechtěl."

        val res = router.complete(systemPrompt, prompt.take(1200), maxTokens = 640, budget = null)
        if (res !is AiCompletionResult.Success) return rulesFallback

        val obj = AiJsonHelper.extractJsonObject(res.text) ?: return rulesFallback
        val base = rulesFallback.config

        val aiFields = obj.stringList("fields").filter { id -> JobField.entries.any { it.id == id } }
        val aiCities = obj.stringList("cities")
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
        val positiveKw = obj.stringList("positiveKeywords")
        val negativeKw = obj.stringList("negativeKeywords")
        val mustHave = obj.stringList("mustHave")
        val niceToHave = obj.stringList("niceToHave")
        val dealBreakers = obj.stringList("dealBreakers")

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

        val suggestedName = obj.get("suggestedName")?.asStringOrNull()?.trim()
            ?.takeIf { it.isNotBlank() } ?: rulesFallback.suggestedName
        val aiHighlights = obj.stringList("highlights")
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
            "Žádný jiný text."

        val res = router.complete(systemPrompt, htmlSkeleton.take(5500), maxTokens = 256, budget = null)
        if (res !is AiCompletionResult.Success) return null

        val obj = AiJsonHelper.extractJsonObject(res.text) ?: return null
        val card = obj.get("cardSelector")?.asStringOrNull()?.trim().orEmpty()
        val title = obj.get("titleSelector")?.asStringOrNull()?.trim().orEmpty()
        val link = obj.get("linkSelector")?.asStringOrNull()?.trim().orEmpty().ifBlank { "a[href]" }
        if (card.isBlank() || title.isBlank()) return null

        val rules = SelectorRuleSet(
            parserVersion = currentVersion + 1,
            cardSelectors = listOf(card),
            titleSelectors = listOf(title),
            companySelectors = listOfNotNull(obj.get("companySelector")?.asStringOrNull()?.trim()?.takeIf { it.isNotBlank() })
                .ifEmpty { listOf("[class*='company']", "span") },
            locationSelectors = listOfNotNull(obj.get("locationSelector")?.asStringOrNull()?.trim()?.takeIf { it.isNotBlank() })
                .ifEmpty { listOf("[class*='location']", "[class*='locality']") },
            salarySelectors = listOfNotNull(obj.get("salarySelector")?.asStringOrNull()?.trim()?.takeIf { it.isNotBlank() })
                .ifEmpty { listOf("[class*='salary']") },
            linkSelectors = listOf(link)
        )
        return rules to res.engine
    }
}

internal object AiJsonHelper {
    private const val FENCE = "~~~"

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
            val title = o.get("title")?.asStringOrNull()?.trim().orEmpty()
            if (title.length < 3) continue
            val company = o.get("company")?.asStringOrNull()?.trim().orEmpty().ifBlank { "Neuvedeno" }
            val location = o.get("location")?.asStringOrNull()?.trim().orEmpty()
            val salaryText = o.get("salaryText")?.asStringOrNull()?.trim().orEmpty()
            val rawUrl = o.get("url")?.asStringOrNull()?.trim().orEmpty()
            val url = resolveUrl(baseUrl, rawUrl)
            val snippet = o.get("snippet")?.asStringOrNull()?.trim().orEmpty()
            val id = stableId(sourceId, url.ifBlank { title + "|" + company })
            out += ParsedJobListing(
                id = id,
                portalId = portal,
                title = title,
                company = company,
                location = location,
                salaryText = salaryText,
                url = url.ifBlank { baseUrl },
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
