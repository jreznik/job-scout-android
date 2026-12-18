package cz.jobscout.app.domain.ai

import cz.jobscout.app.data.db.AiProvenanceRow
import cz.jobscout.app.data.db.JobListingEntity

/**
 * Which backend actually executed a processing step. Only [isModel] engines may ever
 * mark a job as AI-assisted; [RULES] is the deterministic fallback and never produces a badge.
 */
enum class AiEngine(
    val shortLabel: String,
    val runtimeLabel: String,
    val isModel: Boolean,
    val isCloud: Boolean = false
) {
    GEMMA_E2B("Gemma 4 E2B", "LiteRT-LM", true, false),
    GEMMA_E4B("Gemma 4 E4B", "LiteRT-LM", true, false),
    AICORE("AICore", "Gemini Nano", true, false),
    CLAUDE("Claude", "Anthropic", true, true),
    GEMINI("Gemini", "Google AI", true, true),
    OPENAI("ChatGPT", "OpenAI", true, true),
    GROK("Grok", "xAI", true, true),
    RULES("Pravidla", "", false, false);

    companion object {
        fun fromLabel(label: String): AiEngine? {
            val cleaned = label.trim()
            return entries.firstOrNull { it.shortLabel == cleaned }
        }
    }
}

enum class AiContribution(val labelCz: String) {
    PARSING("Parsování"),
    SCORING("Hodnocení"),
    SUMMARY("Shrnutí"),
    RECOMMENDATION("Doporučení");

    companion object {
        fun fromLabel(label: String): AiContribution? = entries.firstOrNull { it.labelCz == label.trim() }
    }
}

data class AiUsageSummary(
    val assistedJobs: Int,
    val byContribution: Map<AiContribution, Int>,
    val models: List<String>
) {
    companion object {
        val EMPTY = AiUsageSummary(0, emptyMap(), emptyList())
    }
}

object AiProvenance {
    private const val SEP = "|"

    fun parseContributions(raw: String): List<AiContribution> =
        raw.split(SEP).mapNotNull { AiContribution.fromLabel(it) }.distinct().sortedBy { it.ordinal }

    fun parseModels(raw: String): List<String> =
        raw.split(",").map { it.trim() }.filter { AiEngine.fromLabel(it)?.isModel == true }.distinct()

    fun mergeContributions(existing: String, added: Collection<AiContribution>): String =
        (parseContributions(existing) + added).distinct().sortedBy { it.ordinal }.joinToString(SEP) { it.labelCz }

    fun mergeModels(existing: String, engine: AiEngine): String =
        (parseModels(existing) + engine.shortLabel).distinct().joinToString(", ")

    /** Records a real model contribution. A deterministic engine leaves the job untouched. */
    fun record(job: JobListingEntity, engine: AiEngine, vararg contributions: AiContribution): JobListingEntity {
        if (!engine.isModel || contributions.isEmpty()) return job
        return job.copy(
            aiModelUsed = mergeModels(job.aiModelUsed, engine),
            aiContributions = mergeContributions(job.aiContributions, contributions.toList())
        )
    }

    fun recordByLabel(job: JobListingEntity, engineLabel: String, vararg contributions: AiContribution): JobListingEntity {
        val engine = AiEngine.fromLabel(engineLabel) ?: return job
        return record(job, engine, *contributions)
    }

    /** Merges provenance from another stored copy of the same job (e.g. a dedup merge or a re-fetch). */
    fun carryOver(target: JobListingEntity, source: JobListingEntity?): JobListingEntity {
        if (source == null) return target
        val models = (parseModels(target.aiModelUsed) + parseModels(source.aiModelUsed)).distinct()
        if (models.isEmpty()) return target
        return target.copy(
            aiModelUsed = models.joinToString(", "),
            aiContributions = mergeContributions(target.aiContributions, parseContributions(source.aiContributions))
        )
    }

    fun isAiAssisted(job: JobListingEntity): Boolean =
        parseModels(job.aiModelUsed).isNotEmpty() && parseContributions(job.aiContributions).isNotEmpty()

    /** Compact badge for the job card, or null when no model really helped. */
    fun jobCardBadge(job: JobListingEntity): String? {
        if (!isAiAssisted(job)) return null
        return "✦ " + parseModels(job.aiModelUsed).joinToString(", ") + " · " +
            parseContributions(job.aiContributions).joinToString(", ") { it.labelCz }
    }

    /** Line shown above every AI-assistant output. */
    fun outputProvenanceLine(engine: AiEngine, modelDetail: String = ""): String = when (engine) {
        AiEngine.GEMMA_E2B, AiEngine.GEMMA_E4B ->
            "✦ Zpracováno lokálním modelem: " + engine.shortLabel + " (" + engine.runtimeLabel + ")"
        AiEngine.AICORE ->
            "✦ Zpracováno přes systémový AICore (Gemini Nano)"
        AiEngine.CLAUDE, AiEngine.GEMINI, AiEngine.OPENAI, AiEngine.GROK -> {
            val suffix = modelDetail.ifBlank { engine.runtimeLabel }
            "✦ Zpracováno cloudovým modelem: " + engine.shortLabel + " (" + suffix + ")"
        }
        AiEngine.RULES -> "Pravidlové zpracování (bez AI modelu)"
    }

    fun czechJobsCount(n: Int): String = if (n == 1) "1 nabídky" else "$n nabídek"

    /** Suffix for the check-result banner. */
    fun checkBannerSuffix(models: Collection<String>, assistedJobs: Int, contributions: Collection<AiContribution>): String {
        val realModels = models.filter { AiEngine.fromLabel(it)?.isModel == true }.distinct()
        if (realModels.isEmpty() || assistedJobs <= 0) return "zpracováno pravidly (bez AI modelu)"
        val what = contributions.distinct().sortedBy { it.ordinal }.joinToString("/") { it.labelCz.lowercase() }
        val verb = when {
            realModels.size > 1 -> "pomohly"
            realModels.first().startsWith("Gemma") -> "pomohla"
            else -> "pomohl"
        }
        return realModels.joinToString(", ") + " " + verb +
            " u " + czechJobsCount(assistedJobs) + (if (what.isNotBlank()) " ($what)" else "")
    }

    fun summarize(rows: List<AiProvenanceRow>): AiUsageSummary {
        val valid = rows.filter { parseModels(it.aiModelUsed).isNotEmpty() && parseContributions(it.aiContributions).isNotEmpty() }
        val counts = AiContribution.entries.associateWith { c -> valid.count { c in parseContributions(it.aiContributions) } }
            .filterValues { it > 0 }
        return AiUsageSummary(valid.size, counts, valid.flatMap { parseModels(it.aiModelUsed) }.distinct())
    }

    fun activeEngineLabel(engine: AiEngine, modelDetail: String = ""): String {
        if (!engine.isModel) return "Jen pravidla (AI neaktivní)"
        val detail = modelDetail.trim().ifBlank { engine.runtimeLabel }
        if (detail.equals(engine.shortLabel, ignoreCase = true) || detail.startsWith(engine.shortLabel + " ", ignoreCase = true) || detail.startsWith(engine.shortLabel + "(", ignoreCase = true)) return detail
        return engine.shortLabel + (if (detail.isNotBlank()) " ($detail)" else "")
    }

    fun parserFixOrigin(generatedBy: String): String {
        val engine = AiEngine.fromLabel(generatedBy)
        return if (engine != null && engine.isModel) "✦ Návrh opravy vytvořil model " + engine.shortLabel
        else "Návrh opravy vytvořila strukturální heuristika (bez AI modelu)"
    }
}
