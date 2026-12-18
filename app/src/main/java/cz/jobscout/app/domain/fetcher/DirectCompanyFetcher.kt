package cz.jobscout.app.domain.fetcher

import cz.jobscout.app.data.db.SourceHealthDao
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.data.model.SourceCooldownOption
import cz.jobscout.app.domain.antiblock.AntiBlockPolicy
import cz.jobscout.app.domain.health.SourceHealthManager
import cz.jobscout.app.domain.health.SourceSkipDecision
import cz.jobscout.app.domain.packs.DirectCompanySource
import cz.jobscout.app.domain.pipeline.PipelineRequest
import cz.jobscout.app.domain.pipeline.ResilientParsingPipeline
import cz.jobscout.app.domain.pipeline.StructuredFeedExtractors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

data class DirectCompanyFetchSummary(
    val companyId: String,
    val companyName: String,
    val fetchedCount: Int,
    val skippedReason: String? = null,
    val failureReason: ParseFailureReason = ParseFailureReason.NONE
)

/**
 * Fetches job listings directly from company career pages defined in direct-companies-cz.json.
 * Uses ResilientParsingPipeline (Tier 1 APIs / Sitemaps + JSON-LD -> Tier 2 CSS -> Tier 3 LLM)
 * and tracks per-source health + configurable cooldowns in SourceHealthDao.
 */
class DirectCompanyFetcher(
    private val sourceHealthDao: SourceHealthDao,
    private val pipeline: ResilientParsingPipeline = ResilientParsingPipeline()
) {
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun fetchCompany(
        company: DirectCompanySource,
        cooldownOption: SourceCooldownOption = SourceCooldownOption.HOURS_24,
        maxSitemapDetails: Int = 8
    ): Pair<List<ParsedJobListing>, DirectCompanyFetchSummary> = withContext(Dispatchers.IO) {
        val sourceId = "company:${company.id}"
        val now = System.currentTimeMillis()
        val existingHealth = sourceHealthDao.getById(sourceId)

        if (!company.enabled) {
            return@withContext emptyList<ParsedJobListing>() to DirectCompanyFetchSummary(
                companyId = company.id,
                companyName = company.name,
                fetchedCount = 0,
                skippedReason = "Zdroj je v balíčku dočasně vypnutý (${company.verification})"
            )
        }

        when (val skip = SourceHealthManager.shouldSkipSource(existingHealth, now)) {
            is SourceSkipDecision.Skip -> {
                return@withContext emptyList<ParsedJobListing>() to DirectCompanyFetchSummary(
                    companyId = company.id,
                    companyName = company.name,
                    fetchedCount = 0,
                    skippedReason = skip.reasonCz
                )
            }
            SourceSkipDecision.Allow -> Unit
        }

        try {
            if (company.adapterType == "sitemap_jsonld") {
                return@withContext fetchViaSitemapJsonLd(company, sourceId, existingHealth, cooldownOption, maxSitemapDetails)
            }

            val targetUrl = company.listUrl.ifBlank { company.careersUrl }
            val (code, body) = executeGet(targetUrl, acceptJson = company.adapterType in setOf("smartrecruiters", "ashby", "json_fragment"))
            val reqNow = System.currentTimeMillis()

            val parseRes = pipeline.execute(
                PipelineRequest(
                    sourceId = sourceId,
                    portalId = PortalId.JOBS_CZ,
                    baseUrl = targetUrl,
                    rawBody = body,
                    httpStatus = code,
                    adapterType = company.adapterType,
                    selectorRules = company.selectorRules,
                    defaultCompany = company.name,
                    directEmployer = company.directEmployer,
                    countryFilter = company.adapterConfig["countryFilter"] ?: "Czech"
                )
            )

            if (parseRes.failureReason.isFailure) {
                val nextHealth = SourceHealthManager.recordFailure(
                    existing = existingHealth,
                    sourceId = sourceId,
                    sourceName = company.name,
                    sourceType = "direct_company",
                    parserVersion = company.parserVersion,
                    reason = parseRes.failureReason,
                    errorMessage = parseRes.failureReason.labelCz,
                    cooldownOption = cooldownOption,
                    nowMs = reqNow
                )
                sourceHealthDao.upsert(nextHealth)
                return@withContext emptyList<ParsedJobListing>() to DirectCompanyFetchSummary(
                    companyId = company.id,
                    companyName = company.name,
                    fetchedCount = 0,
                    skippedReason = parseRes.failureReason.labelCz,
                    failureReason = parseRes.failureReason
                )
            }

            val nextHealth = SourceHealthManager.recordSuccess(
                existing = existingHealth,
                sourceId = sourceId,
                sourceName = company.name,
                sourceType = "direct_company",
                parserVersion = company.parserVersion,
                extractedCount = parseRes.listings.size,
                tierUsed = parseRes.tierUsed,
                nowMs = reqNow
            )
            sourceHealthDao.upsert(nextHealth)
            return@withContext parseRes.listings to DirectCompanyFetchSummary(
                companyId = company.id,
                companyName = company.name,
                fetchedCount = parseRes.listings.size
            )
        } catch (e: Exception) {
            val reqNow = System.currentTimeMillis()
            val msg = "Chyba připojení: ${(e.message ?: "neznámá chyba").take(100)}"
            val nextHealth = SourceHealthManager.recordFailure(
                existing = existingHealth,
                sourceId = sourceId,
                sourceName = company.name,
                sourceType = "direct_company",
                parserVersion = company.parserVersion,
                reason = ParseFailureReason.NETWORK,
                errorMessage = msg,
                cooldownOption = cooldownOption,
                nowMs = reqNow
            )
            sourceHealthDao.upsert(nextHealth)
            return@withContext emptyList<ParsedJobListing>() to DirectCompanyFetchSummary(
                companyId = company.id,
                companyName = company.name,
                fetchedCount = 0,
                skippedReason = msg,
                failureReason = ParseFailureReason.NETWORK
            )
        }
    }

    private suspend fun fetchViaSitemapJsonLd(
        company: DirectCompanySource,
        sourceId: String,
        existingHealth: cz.jobscout.app.data.db.SourceHealthEntity?,
        cooldownOption: SourceCooldownOption,
        maxSitemapDetails: Int
    ): Pair<List<ParsedJobListing>, DirectCompanyFetchSummary> {
        val sitemapUrl = company.adapterConfig["sitemapUrl"] ?: company.listUrl
        val urlFilter = company.adapterConfig["detailUrlPattern"]
        val (code, xml) = executeGet(sitemapUrl, acceptJson = false)
        val reqNow = System.currentTimeMillis()

        val preFailure = ResponseClassifier.classifyBeforeParse(code, xml)
        if (preFailure != null) {
            val nextHealth = SourceHealthManager.recordFailure(
                existing = existingHealth,
                sourceId = sourceId,
                sourceName = company.name,
                sourceType = "direct_company",
                parserVersion = company.parserVersion,
                reason = preFailure,
                errorMessage = preFailure.labelCz,
                cooldownOption = cooldownOption,
                nowMs = reqNow
            )
            sourceHealthDao.upsert(nextHealth)
            return emptyList<ParsedJobListing>() to DirectCompanyFetchSummary(
                companyId = company.id,
                companyName = company.name,
                fetchedCount = 0,
                skippedReason = preFailure.labelCz,
                failureReason = preFailure
            )
        }

        val entries = StructuredFeedExtractors.parseJobSitemapXml(xml, urlFilter).take(maxSitemapDetails)
        val collected = mutableListOf<ParsedJobListing>()
        for (entry in entries) {
            val detailResp = runCatching { executeGet(entry.url, acceptJson = false) }.getOrNull() ?: continue
            val (dCode, dBody) = detailResp
            if (dCode !in 200..299) continue
            val res = pipeline.execute(
                PipelineRequest(
                    sourceId = sourceId,
                    portalId = PortalId.JOBS_CZ,
                    baseUrl = entry.url,
                    rawBody = dBody,
                    httpStatus = dCode,
                    adapterType = "html_list",
                    defaultCompany = company.name,
                    directEmployer = company.directEmployer
                )
            )
            collected += res.listings
        }

        val nextHealth = SourceHealthManager.recordSuccess(
            existing = existingHealth,
            sourceId = sourceId,
            sourceName = company.name,
            sourceType = "direct_company",
            parserVersion = company.parserVersion,
            extractedCount = collected.size,
            tierUsed = ParseTier.TIER1_STRUCTURED,
            nowMs = System.currentTimeMillis()
        )
        sourceHealthDao.upsert(nextHealth)
        return collected to DirectCompanyFetchSummary(
            companyId = company.id,
            companyName = company.name,
            fetchedCount = collected.size
        )
    }

    private fun executeGet(url: String, acceptJson: Boolean): Pair<Int, String> {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", AntiBlockPolicy.CONSISTENT_ANDROID_CHROME_UA)
            .header(
                "Accept",
                if (acceptJson) "application/json,text/plain,*/*" else "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
            )
            .header("Accept-Language", "cs-CZ,cs;q=0.9,en-US;q=0.8,en;q=0.7")
            .build()
        client.newCall(req).execute().use { resp ->
            return resp.code to (resp.body?.string().orEmpty())
        }
    }
}
