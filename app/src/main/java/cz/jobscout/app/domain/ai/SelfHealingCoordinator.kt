package cz.jobscout.app.domain.ai

import cz.jobscout.app.data.db.PendingParserFixDao
import cz.jobscout.app.data.db.PendingParserFixEntity
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.domain.fetcher.PortalHtmlParser
import cz.jobscout.app.domain.fetcher.SelectorRuleSet
import cz.jobscout.app.domain.pipeline.HtmlSkeletonBuilder
import org.jsoup.Jsoup
import java.util.UUID

data class DryRunValidationResult(
    val valid: Boolean,
    val sampleTitles: List<String>,
    val sampleCount: Int,
    val notes: String
)

class SelfHealingCoordinator(
    private val fixDao: PendingParserFixDao,
    private val aiRouter: AiInferenceRouter? = null
) {
    companion object {
        private val NAV_GARBAGE_TERMS = setOf(
            "přihlásit", "registrace", "kontakt", "o nás", "cookies", "kariéra",
            "ochrana osobních údajů", "login", "sign in", "menu", "hledat"
        )

        fun proposeCandidateRules(html: String, currentVersion: Int = 1): SelectorRuleSet? {
            val doc = Jsoup.parse(html)
            val candidateCardSelectors = listOf(
                "article",
                "[data-test*='job']",
                "[class*='job-card']",
                "[class*='offer']",
                "[class*='vacancy']",
                "[class*='position']",
                "li.job",
                "tr.job",
                ".card"
            )

            for (cardSel in candidateCardSelectors) {
                val cards = doc.select(cardSel)
                if (cards.size < 2) continue
                val withTitleLink = cards.count { card ->
                    val link = card.selectFirst("h2 a[href], h3 a[href], a[href]")
                    val text = link?.text()?.trim().orEmpty()
                    text.length in 5..140 && text.lowercase() !in NAV_GARBAGE_TERMS
                }
                if (withTitleLink >= 2) {
                    return SelectorRuleSet(
                        parserVersion = currentVersion + 1,
                        cardSelectors = listOf(cardSel),
                        linkSelectors = listOf("h2 a[href]", "h3 a[href]", "a[href]"),
                        titleSelectors = listOf("h2", "h3", "a[href]"),
                        companySelectors = listOf("[class*='company']", "[class*='employer']", ".company"),
                        locationSelectors = listOf("[class*='location']", "[class*='city']", ".location"),
                        salarySelectors = listOf("[class*='salary']", "[class*='wage']", ".salary")
                    )
                }
            }
            return null
        }

        fun dryRunValidate(
            html: String,
            baseUrl: String,
            rules: SelectorRuleSet,
            portalId: PortalId = PortalId.JOBS_CZ
        ): DryRunValidationResult {
            val parsed = PortalHtmlParser.parseWithRules(
                html = html,
                portal = portalId,
                baseUrl = baseUrl,
                rules = rules,
                sourceId = portalId.id
            )
            val validListings = parsed.filter { item ->
                val t = item.title.trim()
                t.length >= 4 &&
                    t.lowercase() !in NAV_GARBAGE_TERMS &&
                    (item.url.startsWith("http://") || item.url.startsWith("https://"))
            }
            val garbageRatio = if (parsed.isEmpty()) 1.0 else {
                (parsed.size - validListings.size).toDouble() / parsed.size.toDouble()
            }
            val isValid = validListings.size >= 2 && garbageRatio <= 0.35
            val notes = when {
                validListings.size < 2 -> "Nalezeno příliš málo platných pozic (" + validListings.size + ")"
                garbageRatio > 0.35 -> "Vysoký podíl neplatných/navigačních odkazů"
                else -> "Dry-run OK: " + validListings.size + " platných pozic"
            }
            return DryRunValidationResult(
                valid = isValid,
                sampleTitles = validListings.take(5).map { it.title },
                sampleCount = validListings.size,
                notes = notes
            )
        }

        fun serializeRules(rules: SelectorRuleSet): String = buildString {
            append("{")
            append("\"parserVersion\":").append(rules.parserVersion).append(",")
            append("\"cardSelectors\":").append(jsonArray(rules.cardSelectors)).append(",")
            append("\"linkSelectors\":").append(jsonArray(rules.linkSelectors)).append(",")
            append("\"titleSelectors\":").append(jsonArray(rules.titleSelectors)).append(",")
            append("\"companySelectors\":").append(jsonArray(rules.companySelectors)).append(",")
            append("\"locationSelectors\":").append(jsonArray(rules.locationSelectors)).append(",")
            append("\"salarySelectors\":").append(jsonArray(rules.salarySelectors))
            append("}")
        }

        fun exportFixJson(entity: PendingParserFixEntity): String = buildString {
            append("{\n")
            append("  \"sourceId\": \"").append(esc(entity.sourceId)).append("\",\n")
            append("  \"sourceName\": \"").append(esc(entity.sourceName)).append("\",\n")
            append("  \"dryRunValid\": ").append(entity.dryRunValid).append(",\n")
            append("  \"sampleCount\": ").append(entity.sampleCount).append(",\n")
            append("  \"selectorRules\": ").append(entity.proposedRulesJson).append("\n")
            append("}")
        }

        private fun jsonArray(items: List<String>): String =
            items.joinToString(prefix = "[", postfix = "]") { "\"" + esc(it) + "\"" }

        private fun esc(s: String): String = s
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", " ")
    }

    suspend fun analyzeAndQueueProposal(
        sourceId: String,
        sourceName: String,
        baseUrl: String,
        html: String,
        currentVersion: Int = 1
    ): PendingParserFixEntity? {
        val skeleton = HtmlSkeletonBuilder.build(html, maxChars = 6_000)
        val portal = PortalId.fromId(sourceId) ?: PortalId.JOBS_CZ

        var candidate: SelectorRuleSet? = null
        var dryRun: DryRunValidationResult? = null
        var generatedByLabel = ""

        if (aiRouter != null) {
            val aiProposal = AiTaskExecutors.suggestSelectorRules(skeleton, currentVersion, aiRouter)
            if (aiProposal != null) {
                val (aiRules, aiEngine) = aiProposal
                val aiDryRun = dryRunValidate(html, baseUrl, aiRules, portal)
                if (aiDryRun.valid && aiDryRun.sampleCount > 0) {
                    candidate = aiRules
                    dryRun = aiDryRun
                    generatedByLabel = aiEngine.shortLabel
                }
            }
        }

        if (candidate == null || dryRun == null) {
            candidate = proposeCandidateRules(html, currentVersion) ?: return null
            dryRun = dryRunValidate(html, baseUrl, candidate, portal)
            generatedByLabel = "" // structural heuristic, no model involved
        }

        val entity = PendingParserFixEntity(
            id = "fix_" + UUID.randomUUID().toString().take(8),
            sourceId = sourceId,
            sourceName = sourceName,
            proposedRulesJson = serializeRules(candidate),
            sampleListingsJson = jsonArray(dryRun.sampleTitles),
            sampleCount = dryRun.sampleCount,
            dryRunValid = dryRun.valid,
            dryRunNotes = dryRun.notes,
            createdAt = System.currentTimeMillis(),
            status = "PENDING",
            generatedBy = generatedByLabel
        )
        fixDao.upsert(entity)
        return entity
    }

    suspend fun approveFix(fixId: String): PendingParserFixEntity? {
        val fix = fixDao.getById(fixId) ?: return null
        fixDao.setStatus(fixId, "APPROVED")
        return fix.copy(status = "APPROVED")
    }

    suspend fun rejectFix(fixId: String) {
        fixDao.setStatus(fixId, "REJECTED")
    }
}
