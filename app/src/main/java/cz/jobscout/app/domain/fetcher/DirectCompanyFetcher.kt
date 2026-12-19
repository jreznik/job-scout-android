package cz.jobscout.app.domain.fetcher

import cz.jobscout.app.data.db.SourceHealthDao
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.data.model.SourceCooldownOption
import cz.jobscout.app.domain.antiblock.AntiBlockPolicy
import cz.jobscout.app.domain.health.SourceHealthManager
import cz.jobscout.app.domain.health.SourceSkipDecision
import cz.jobscout.app.domain.network.tagDataUsageSource
import cz.jobscout.app.domain.packs.DirectCompanySource
import cz.jobscout.app.domain.pipeline.PipelineRequest
import cz.jobscout.app.domain.pipeline.ResilientParsingPipeline
import cz.jobscout.app.domain.pipeline.StructuredFeedExtractors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

data class DirectCompanyFetchSummary(
    val companyId: String,
    val companyName: String,
    val fetchedCount: Int,
    val skippedReason: String? = null,
    val notModified304: Boolean = false,
    val failureReason: ParseFailureReason = ParseFailureReason.NONE
)

private data class HttpGetResult(
    val code: Int,
    val body: String,
    val etag: String,
    val lastModified: String
)

/**
 * Fetches job listings directly from a company career page defined in direct-companies-cz.json,
 * honoring per-source health cooldowns, conditional HTTP 304 caching, data telemetry,
 * and the 3-tier ResilientParsingPipeline.
 */
class DirectCompanyFetcher(
    private val sourceHealthDao: SourceHealthDao,
    private val pipeline: ResilientParsingPipeline = ResilientParsingPipeline(),
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build(),
    private val onLayoutDrift: (suspend (sourceId: String, sourceName: String, baseUrl: String, html: String) -> Unit)? = null
) {
    suspend fun fetchCompany(
        company: DirectCompanySource,
        cooldownOption: SourceCooldownOption = SourceCooldownOption.HOURS_24,
        maxSitemapDetails: Int = 15
    ): Pair<List<ParsedJobListing>, DirectCompanyFetchSummary> = withContext(Dispatchers.IO) {
        val sourceId = "company:" + company.id
        val now = System.currentTimeMillis()
        val existingHealth = sourceHealthDao.getById(sourceId)

        when (val decision = SourceHealthManager.shouldSkipSource(existingHealth, now)) {
            is SourceSkipDecision.Skip -> {
                return@withContext emptyList<ParsedJobListing>() to DirectCompanyFetchSummary(
                    companyId = company.id,
                    companyName = company.name,
                    fetchedCount = 0,
                    skippedReason = decision.reasonCz
                )
            }
            SourceSkipDecision.Allow -> Unit
        }

        if (company.adapterType == "webview_teamio" || company.adapterType == "webview_spa" || company.adapterType == "webview_generic") {
            return@withContext emptyList<ParsedJobListing>() to DirectCompanyFetchSummary(
                companyId = company.id,
                companyName = company.name,
                fetchedCount = 0,
                skippedReason = "Vyžaduje JS vykreslení — otevři v prohlížeči aplikace"
            )
        }

        try {
            if (company.adapterType == "sitemap_jsonld") {
                return@withContext fetchViaSitemapJsonLd(
                    company = company,
                    sourceId = sourceId,
                    existingHealth = existingHealth,
                    cooldownOption = cooldownOption,
                    maxSitemapDetails = maxSitemapDetails
                )
            }

            val targetUrl = company.adapterConfig["apiUrl"] ?: company.listUrl
            if (company.adapterType == "teamio_career_pages") {
                val teamioResp = fetchTeamioCapybaraGraphQl(company, sourceId)
                if (teamioResp != null) {
                    val reqNow = System.currentTimeMillis()
                    val hostOrigin = "https://" + (company.adapterConfig["host"]
                        ?: runCatching { java.net.URI(company.listUrl).host }.getOrNull().orEmpty())
                    val parseRes = pipeline.execute(
                        PipelineRequest(
                            sourceId = sourceId,
                            portalId = PortalId.JOBS_CZ,
                            baseUrl = hostOrigin,
                            rawBody = teamioResp.body,
                            httpStatus = teamioResp.code,
                            adapterType = "teamio_career_pages",
                            selectorRules = company.selectorRules,
                            defaultCompany = company.name,
                            directEmployer = company.directEmployer
                        )
                    )
                    if (!parseRes.failureReason.isFailure) {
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
                    }
                }
            }

            val isJsonAdapter = company.adapterType in setOf("ashby", "smartrecruiters", "json_fragment", "workday", "oracle_orc") ||
                company.adapterType.endsWith("_api")
            val resp = if (company.adapterType == "workday") {
                val searchText = company.adapterConfig["searchText"].orEmpty()
                val payload = """{"appliedFacets":{},"limit":20,"offset":0,"searchText":"$searchText"}"""
                executePostJson(
                    url = targetUrl,
                    jsonBody = payload,
                    sourceId = sourceId,
                    sourceName = company.name
                )
            } else {
                executeGet(
                    url = targetUrl,
                    sourceId = sourceId,
                    sourceName = company.name,
                    acceptJson = isJsonAdapter,
                    etag = existingHealth?.etag.orEmpty(),
                    lastModified = existingHealth?.lastModifiedHeader.orEmpty()
                )
            }
            val reqNow = System.currentTimeMillis()

            if (resp.code == 304) {
                val nextHealth = SourceHealthManager.recordSuccess(
                    existing = existingHealth,
                    sourceId = sourceId,
                    sourceName = company.name,
                    sourceType = "direct_company",
                    parserVersion = company.parserVersion,
                    extractedCount = existingHealth?.lastExtractedCount ?: 0,
                    tierUsed = ParseTier.TIER1_STRUCTURED,
                    nowMs = reqNow
                ).copy(
                    etag = resp.etag.ifBlank { existingHealth?.etag.orEmpty() },
                    lastModifiedHeader = resp.lastModified.ifBlank { existingHealth?.lastModifiedHeader.orEmpty() }
                )
                sourceHealthDao.upsert(nextHealth)
                return@withContext emptyList<ParsedJobListing>() to DirectCompanyFetchSummary(
                    companyId = company.id,
                    companyName = company.name,
                    fetchedCount = 0,
                    skippedReason = "Beze změny (HTTP 304)",
                    notModified304 = true
                )
            }

            val pipelineBaseUrl = if (company.adapterType == "oracle_orc") company.listUrl else targetUrl
            val parseRes = pipeline.execute(
                PipelineRequest(
                    sourceId = sourceId,
                    portalId = PortalId.JOBS_CZ,
                    baseUrl = pipelineBaseUrl,
                    rawBody = resp.body,
                    httpStatus = resp.code,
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
                if (parseRes.failureReason == ParseFailureReason.LAYOUT_DRIFT && resp.code in 200..299 && resp.body.isNotBlank()) {
                    runCatching { onLayoutDrift?.invoke(sourceId, company.name, targetUrl, resp.body) }
                }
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
            ).copy(
                etag = resp.etag.ifBlank { existingHealth?.etag.orEmpty() },
                lastModifiedHeader = resp.lastModified.ifBlank { existingHealth?.lastModifiedHeader.orEmpty() }
            )
            sourceHealthDao.upsert(nextHealth)
            return@withContext parseRes.listings to DirectCompanyFetchSummary(
                companyId = company.id,
                companyName = company.name,
                fetchedCount = parseRes.listings.size
            )
        } catch (e: Exception) {
            val reqNow = System.currentTimeMillis()
            val msg = "Chyba připojení: " + (e.message ?: "neznámá chyba").take(100)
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
        val resp = executeGet(
            url = sitemapUrl,
            sourceId = sourceId,
            sourceName = company.name,
            acceptJson = false,
            etag = existingHealth?.etag.orEmpty(),
            lastModified = existingHealth?.lastModifiedHeader.orEmpty()
        )
        val reqNow = System.currentTimeMillis()

        if (resp.code == 304) {
            val nextHealth = SourceHealthManager.recordSuccess(
                existing = existingHealth,
                sourceId = sourceId,
                sourceName = company.name,
                sourceType = "direct_company",
                parserVersion = company.parserVersion,
                extractedCount = existingHealth?.lastExtractedCount ?: 0,
                tierUsed = ParseTier.TIER1_STRUCTURED,
                nowMs = reqNow
            )
            sourceHealthDao.upsert(nextHealth)
            return emptyList<ParsedJobListing>() to DirectCompanyFetchSummary(
                companyId = company.id,
                companyName = company.name,
                fetchedCount = 0,
                skippedReason = "Beze změny (HTTP 304)",
                notModified304 = true
            )
        }

        val preFailure = ResponseClassifier.classifyBeforeParse(resp.code, resp.body)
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

        val entries = StructuredFeedExtractors.parseJobSitemapXml(resp.body, urlFilter).take(maxSitemapDetails)
        val collected = mutableListOf<ParsedJobListing>()
        for (entry in entries) {
            val detailResp = runCatching {
                executeGet(entry.url, sourceId, company.name, acceptJson = false)
            }.getOrNull() ?: continue
            if (detailResp.code !in 200..299) continue
            val res = pipeline.execute(
                PipelineRequest(
                    sourceId = sourceId,
                    portalId = PortalId.JOBS_CZ,
                    baseUrl = entry.url,
                    rawBody = detailResp.body,
                    httpStatus = detailResp.code,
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
        ).copy(
            etag = resp.etag.ifBlank { existingHealth?.etag.orEmpty() },
            lastModifiedHeader = resp.lastModified.ifBlank { existingHealth?.lastModifiedHeader.orEmpty() }
        )
        sourceHealthDao.upsert(nextHealth)
        return collected to DirectCompanyFetchSummary(
            companyId = company.id,
            companyName = company.name,
            fetchedCount = collected.size
        )
    }

    private fun fetchTeamioCapybaraGraphQl(
        company: DirectCompanySource,
        sourceId: String
    ): HttpGetResult? {
        val pageResp = executeGet(
            url = company.listUrl,
            sourceId = sourceId,
            sourceName = company.name,
            acceptJson = false
        )
        if (pageResp.code !in 200..299 || pageResp.body.isBlank()) return null

        val host = company.adapterConfig["host"]
            ?: runCatching { java.net.URI(company.listUrl).host }.getOrNull().orEmpty()
        if (host.isBlank()) return null
        val origin = "https://$host"

        var widgetCfg = extractTeamioWidgetConfig(pageResp.body)
        if (widgetCfg == null) {
            val scriptUrls = extractSameOriginScriptUrls(pageResp.body, origin)
            for (scriptUrl in scriptUrls.take(4)) {
                val jsResp = runCatching {
                    executeGet(scriptUrl, sourceId, company.name, acceptJson = false)
                }.getOrNull()
                if (jsResp != null && jsResp.code in 200..299) {
                    widgetCfg = extractTeamioWidgetConfig(jsResp.body)
                    if (widgetCfg != null) break
                }
            }
        }
        val (widgetId, apiKey) = widgetCfg ?: return null

        val query = TEAMIO_CAPYBARA_LISTING_QUERY
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
        val payload = """{"query":"$query","variables":{"widgetId":"$widgetId","page":1,"filters":[],"useExampleData":false,"host":"$host","rps":50}}"""
        return executePostJson(
            url = TEAMIO_CAPYBARA_GRAPHQL_URL,
            jsonBody = payload,
            sourceId = sourceId,
            sourceName = company.name,
            extraHeaders = mapOf(
                "X-API-KEY" to apiKey,
                "Origin" to origin,
                "Referer" to company.listUrl
            )
        )
    }

    private fun executePostJson(
        url: String,
        jsonBody: String,
        sourceId: String,
        sourceName: String,
        extraHeaders: Map<String, String> = emptyMap()
    ): HttpGetResult {
        val reqBuilder = Request.Builder()
            .url(url)
            .tagDataUsageSource(sourceId, sourceName)
            .header("User-Agent", AntiBlockPolicy.CONSISTENT_ANDROID_CHROME_UA)
            .header("Accept", "application/json,text/plain,*/*")
            .header("Accept-Language", "cs-CZ,cs;q=0.9,en-US;q=0.8,en;q=0.7")
        extraHeaders.forEach { (k, v) -> reqBuilder.header(k, v) }
        val request = reqBuilder
            .post(jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        client.newCall(request).execute().use { resp ->
            return HttpGetResult(
                code = resp.code,
                body = resp.body?.string().orEmpty(),
                etag = resp.header("ETag").orEmpty(),
                lastModified = resp.header("Last-Modified").orEmpty()
            )
        }
    }

    private fun executeGet(
        url: String,
        sourceId: String,
        sourceName: String,
        acceptJson: Boolean,
        etag: String = "",
        lastModified: String = ""
    ): HttpGetResult {
        val builder = Request.Builder()
            .url(url)
            .tagDataUsageSource(sourceId, sourceName)
            .header("User-Agent", AntiBlockPolicy.CONSISTENT_ANDROID_CHROME_UA)
            .header(
                "Accept",
                if (acceptJson) "application/json,text/plain,*/*" else "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
            )
            .header("Accept-Language", "cs-CZ,cs;q=0.9,en-US;q=0.8,en;q=0.7")
        if (etag.isNotBlank()) builder.header("If-None-Match", etag)
        if (lastModified.isNotBlank()) builder.header("If-Modified-Since", lastModified)
        client.newCall(builder.build()).execute().use { resp ->
            return HttpGetResult(
                code = resp.code,
                body = if (resp.code == 304) "" else (resp.body?.string().orEmpty()),
                etag = resp.header("ETag").orEmpty(),
                lastModified = resp.header("Last-Modified").orEmpty()
            )
        }
    }

    companion object {
        const val TEAMIO_CAPYBARA_GRAPHQL_URL = "https://api.capybara.lmc.cz/api/graphql/widget"

        const val TEAMIO_CAPYBARA_LISTING_QUERY =
            "query LISTING_QUERY(\$widgetId: ID!, \$page: Int, \$filters: [JobAdFilter!]!, \$useExampleData: Boolean!, \$host: String, \$rps: Int) {" +
                " widget(id: \$widgetId, useExampleData: \$useExampleData, host: \$host) {" +
                " jobAdList(page: \$page, filters: \$filters, rps: \$rps) {" +
                " paginator { totalNumberOfItems }" +
                " groupedJobAds {" +
                " jobAds { id title validFrom teaser locations { city region } salary { min max period currency } }" +
                " groups { jobAds { id title validFrom teaser locations { city region } salary { min max period currency } }" +
                " groups { jobAds { id title validFrom teaser locations { city region } salary { min max period currency } } } }" +
                " } } } }"

        private val WIDGET_ID_THEN_KEY = Regex(
            """["']?(?:widgetId|id)["']?\s*:\s*["']([0-9a-fA-F-]{36})["'][^}]{0,300}?["']?apiKey["']?\s*:\s*["']([0-9a-fA-F]{32,})["']"""
        )
        private val WIDGET_KEY_THEN_ID = Regex(
            """["']?apiKey["']?\s*:\s*["']([0-9a-fA-F]{32,})["'][^}]{0,300}?["']?(?:widgetId|id)["']?\s*:\s*["']([0-9a-fA-F-]{36})["']"""
        )
        private val SCRIPT_SRC_REGEX = Regex("""<script[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)

        fun extractTeamioWidgetConfig(text: String): Pair<String, String>? {
            WIDGET_ID_THEN_KEY.find(text)?.let { m ->
                return m.groupValues[1] to m.groupValues[2]
            }
            WIDGET_KEY_THEN_ID.find(text)?.let { m ->
                return m.groupValues[2] to m.groupValues[1]
            }
            return null
        }

        fun extractSameOriginScriptUrls(html: String, origin: String): List<String> {
            val host = runCatching { java.net.URI(origin).host.orEmpty() }.getOrDefault("")
            val cleanOrigin = origin.trimEnd('/')
            return SCRIPT_SRC_REGEX.findAll(html)
                .map { it.groupValues[1].trim() }
                .filter { src ->
                    (src.startsWith("/") && !src.startsWith("//")) ||
                        (host.isNotBlank() && src.contains(host, ignoreCase = true))
                }
                .filterNot { src ->
                    val lower = src.lowercase()
                    lower.contains("react") || lower.contains("jquery") ||
                        lower.contains("vendor") || lower.contains("cookie") ||
                        lower.contains("atmoskop") || lower.contains("gtm")
                }
                .map { src ->
                    if (src.startsWith("http://") || src.startsWith("https://")) src
                    else cleanOrigin + src
                }
                .distinct()
                .toList()
        }
    }
}
