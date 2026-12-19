package cz.jobscout.app.domain.fetcher

import android.webkit.CookieManager
import cz.jobscout.app.data.db.PortalStateDao
import cz.jobscout.app.data.db.PortalStateEntity
import cz.jobscout.app.data.db.SourceHealthDao
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.data.model.SourceCooldownOption
import cz.jobscout.app.domain.antiblock.AntiBlockPolicy
import cz.jobscout.app.domain.antiblock.FetchDecision
import cz.jobscout.app.domain.health.SourceHealthManager
import cz.jobscout.app.domain.health.SourceSkipDecision
import cz.jobscout.app.domain.network.tagDataUsageSource
import cz.jobscout.app.domain.packs.PortalSourceConfig
import cz.jobscout.app.domain.pipeline.PipelineRequest
import cz.jobscout.app.domain.pipeline.ResilientParsingPipeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

data class PortalFetchSummary(
    val portal: PortalId,
    val fetchedCount: Int,
    val skippedReason: String? = null,
    val blocked: Boolean = false,
    val notModified304: Boolean = false,
    val failureReason: ParseFailureReason = ParseFailureReason.NONE
)

class PortalFetcher(
    private val portalStateDao: PortalStateDao,
    private val sourceHealthDao: SourceHealthDao? = null,
    private val policy: AntiBlockPolicy = AntiBlockPolicy(),
    private val pipeline: ResilientParsingPipeline = ResilientParsingPipeline(),
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build(),
    private val onLayoutDrift: (suspend (sourceId: String, sourceName: String, baseUrl: String, html: String) -> Unit)? = null,
    private val blockedUrlStore: BlockedUrlStore? = null
) {
    /**
     * Fetches a single portal strictly sequentially, reusing WebView CookieManager cookies,
     * honoring AntiBlockPolicy + SourceHealthManager cooldowns, conditional HTTP 304 caching,
     * and parsing through the 3-tier ResilientParsingPipeline.
     */
    suspend fun fetchPortal(
        portal: PortalId,
        respectWaitDelay: Boolean = true,
        cooldownOption: SourceCooldownOption = SourceCooldownOption.HOURS_24,
        packConfig: PortalSourceConfig? = null,
        filterConfig: FilterConfig? = null
    ): Pair<List<ParsedJobListing>, PortalFetchSummary> = withContext(Dispatchers.IO) {
        val currentState = portalStateDao.getById(portal.id)
            ?: PortalStateEntity(portalId = portal.id, enabled = portal.defaultEnabled)

        val now = System.currentTimeMillis()
        val parserVersion = packConfig?.parserVersion ?: PortalHtmlParser.defaultRulesFor(portal).parserVersion

        // 1. Check configurable per-source health cooldown / manual disable first
        val existingHealth = sourceHealthDao?.getById(portal.id)
        when (val healthDecision = SourceHealthManager.shouldSkipSource(existingHealth, now)) {
            is SourceSkipDecision.Skip -> {
                portalStateDao.upsert(currentState.copy(lastStatusMessage = healthDecision.reasonCz))
                return@withContext emptyList<ParsedJobListing>() to PortalFetchSummary(
                    portal = portal,
                    fetchedCount = 0,
                    skippedReason = healthDecision.reasonCz,
                    blocked = true
                )
            }
            SourceSkipDecision.Allow -> Unit
        }

        // 2. Check human-like anti-block pacing & daily cap
        when (val decision = policy.canRequest(portal, currentState, now)) {
            is FetchDecision.Skip -> {
                val updated = currentState.copy(lastStatusMessage = decision.reasonCz)
                portalStateDao.upsert(updated)
                return@withContext emptyList<ParsedJobListing>() to PortalFetchSummary(
                    portal = portal,
                    fetchedCount = 0,
                    skippedReason = decision.reasonCz
                )
            }
            is FetchDecision.Allow -> {
                if (respectWaitDelay && decision.waitMs > 0L) {
                    delay(decision.waitMs)
                }

                val collected = mutableListOf<ParsedJobListing>()
                var workingState = currentState
                var workingHealth = existingHealth
                var any304 = false
                val defaultUrls = packConfig?.searchUrls?.takeIf { it.isNotEmpty() } ?: portal.searchUrls
                val hasLinkedInLoginCookie = if (portal == PortalId.LINKEDIN) {
                    runCatching {
                        CookieManager.getInstance().getCookie("https://www.linkedin.com")
                            ?.contains("li_at=") == true
                    }.getOrDefault(false)
                } else {
                    false
                }
                val searchUrls = PortalSearchUrlBuilder.buildUrls(portal, filterConfig, packConfig, hasLinkedInLoginCookie)
                val usingDefaultUrls = (searchUrls == defaultUrls)
                val selectorRules = packConfig?.selectorRules ?: PortalHtmlParser.defaultRulesFor(portal)

                for ((index, searchUrl) in searchUrls.withIndex()) {
                    if (index > 0) {
                        val nextNow = System.currentTimeMillis()
                        val nextDecision = policy.canRequest(portal, workingState, nextNow)
                        if (nextDecision !is FetchDecision.Allow) break
                        if (respectWaitDelay && nextDecision.waitMs > 0L) {
                            delay(nextDecision.waitMs)
                        }
                    }

                    val cookies = runCatching {
                        CookieManager.getInstance().getCookie(searchUrl)
                    }.getOrNull()

                    val reqBuilder = Request.Builder()
                        .url(searchUrl)
                        .tagDataUsageSource(portal.id, portal.displayName)
                        .header("User-Agent", decision.userAgent)
                        .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                        .header("Accept-Language", "cs-CZ,cs;q=0.9,en-US;q=0.8,en;q=0.7")
                        .header("Upgrade-Insecure-Requests", "1")

                    // Conditional HTTP headers to save battery & data (304 Not Modified),
                    // guarded so profile-specific query URLs never reuse another profile's ETag
                    if (index == 0 && usingDefaultUrls) {
                        workingHealth?.etag?.takeIf { it.isNotBlank() }?.let {
                            reqBuilder.header("If-None-Match", it)
                        }
                        workingHealth?.lastModifiedHeader?.takeIf { it.isNotBlank() }?.let {
                            reqBuilder.header("If-Modified-Since", it)
                        }
                    }

                    if (!cookies.isNullOrBlank()) {
                        reqBuilder.header("Cookie", cookies)
                    }

                    try {
                        client.newCall(reqBuilder.build()).execute().use { response ->
                            val code = response.code
                            val reqNow = System.currentTimeMillis()
                            val respEtag = response.header("ETag").orEmpty()
                            val respLastMod = response.header("Last-Modified").orEmpty()

                            if (code == 304) {
                                any304 = true
                                workingState = policy.recordSuccess(workingState, reqNow, collected.size)
                                    .copy(lastStatusMessage = "Beze změny (HTTP 304 — ušetřena data)")
                                portalStateDao.upsert(workingState)
                                val nextHealth = SourceHealthManager.recordSuccess(
                                    existing = workingHealth,
                                    sourceId = portal.id,
                                    sourceName = portal.displayName,
                                    sourceType = "portal",
                                    parserVersion = parserVersion,
                                    extractedCount = workingHealth?.lastExtractedCount ?: 0,
                                    tierUsed = ParseTier.TIER1_STRUCTURED,
                                    nowMs = reqNow
                                ).copy(
                                    etag = respEtag.ifBlank { workingHealth?.etag.orEmpty() },
                                    lastModifiedHeader = respLastMod.ifBlank { workingHealth?.lastModifiedHeader.orEmpty() }
                                )
                                workingHealth = nextHealth
                                sourceHealthDao?.upsert(nextHealth)
                                return@use
                            }

                            val body = response.body?.string().orEmpty()
                            val parseRes = pipeline.execute(
                                PipelineRequest(
                                    sourceId = portal.id,
                                    portalId = portal,
                                    baseUrl = searchUrl,
                                    rawBody = body,
                                    httpStatus = code,
                                    adapterType = "html_list",
                                    selectorRules = selectorRules
                                )
                            )

                            if (parseRes.failureReason.isFailure) {
                                val nextHealth = SourceHealthManager.recordFailure(
                                    existing = workingHealth,
                                    sourceId = portal.id,
                                    sourceName = portal.displayName,
                                    sourceType = "portal",
                                    parserVersion = parserVersion,
                                    reason = parseRes.failureReason,
                                    errorMessage = parseRes.failureReason.labelCz,
                                    cooldownOption = cooldownOption,
                                    nowMs = reqNow
                                )
                                workingHealth = nextHealth
                                sourceHealthDao?.upsert(nextHealth)

                                if (parseRes.failureReason == ParseFailureReason.LAYOUT_DRIFT && code in 200..299 && body.isNotBlank()) {
                                    runCatching { onLayoutDrift?.invoke(portal.id, portal.displayName, searchUrl, body) }
                                }

                                if (parseRes.failureReason.isHardBlock) {
                                    val hasFallbackRemaining = portal == PortalId.LINKEDIN && index + 1 < searchUrls.size
                                    if (hasFallbackRemaining) {
                                        return@use
                                    }
                                    blockedUrlStore?.saveBlockedUrl(portal.id, searchUrl)
                                    workingState = policy.recordBlock(workingState, reqNow, code)
                                        .copy(
                                            pausedUntilMs = nextHealth.cooldownUntilAt.takeIf { it > 0L } ?: workingState.pausedUntilMs,
                                            lastStatusMessage = parseRes.failureReason.labelCz
                                        )
                                    portalStateDao.upsert(workingState)
                                    return@withContext collected to PortalFetchSummary(
                                        portal = portal,
                                        fetchedCount = collected.size,
                                        skippedReason = parseRes.failureReason.labelCz,
                                        blocked = true,
                                        failureReason = parseRes.failureReason
                                    )
                                } else {
                                    workingState = policy.recordNetworkError(workingState, reqNow, parseRes.failureReason.labelCz)
                                    portalStateDao.upsert(workingState)
                                }
                            } else {
                                collected += parseRes.listings
                                blockedUrlStore?.clearBlockedUrl(portal.id)
                                workingState = policy.recordSuccess(workingState, reqNow, collected.size)
                                portalStateDao.upsert(workingState)

                                val nextHealth = SourceHealthManager.recordSuccess(
                                    existing = workingHealth,
                                    sourceId = portal.id,
                                    sourceName = portal.displayName,
                                    sourceType = "portal",
                                    parserVersion = parserVersion,
                                    extractedCount = parseRes.listings.size,
                                    tierUsed = parseRes.tierUsed,
                                    nowMs = reqNow
                                ).copy(
                                    etag = respEtag.ifBlank { workingHealth?.etag.orEmpty() },
                                    lastModifiedHeader = respLastMod.ifBlank { workingHealth?.lastModifiedHeader.orEmpty() }
                                )
                                workingHealth = nextHealth
                                sourceHealthDao?.upsert(nextHealth)
                            }
                        }
                        if (portal == PortalId.LINKEDIN && collected.isNotEmpty()) break
                    } catch (e: Exception) {
                        val reqNow = System.currentTimeMillis()
                        val msg = e.message ?: "Síťová chyba"
                        workingState = policy.recordNetworkError(workingState, reqNow, msg)
                        portalStateDao.upsert(workingState)

                        val nextHealth = SourceHealthManager.recordFailure(
                            existing = workingHealth,
                            sourceId = portal.id,
                            sourceName = portal.displayName,
                            sourceType = "portal",
                            parserVersion = parserVersion,
                            reason = ParseFailureReason.NETWORK,
                            errorMessage = "Chyba připojení: " + msg.take(100),
                            cooldownOption = cooldownOption,
                            nowMs = reqNow
                        )
                        workingHealth = nextHealth
                        sourceHealthDao?.upsert(nextHealth)
                        break
                    }
                }

                return@withContext collected to PortalFetchSummary(
                    portal = portal,
                    fetchedCount = collected.size,
                    notModified304 = any304
                )
            }
        }
    }
}
