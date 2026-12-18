package cz.jobscout.app.domain.fetcher

import android.webkit.CookieManager
import cz.jobscout.app.data.db.PortalStateDao
import cz.jobscout.app.data.db.PortalStateEntity
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.domain.antiblock.AntiBlockPolicy
import cz.jobscout.app.domain.antiblock.FetchDecision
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
    val blocked: Boolean = false
)

class PortalFetcher(
    private val portalStateDao: PortalStateDao,
    private val policy: AntiBlockPolicy = AntiBlockPolicy()
) {
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /**
     * Fetches a single portal strictly sequentially, reusing WebView CookieManager cookies
     * and honoring the AntiBlockPolicy rate limit, jitter, daily cap, and circuit breaker.
     */
    suspend fun fetchPortal(
        portal: PortalId,
        respectWaitDelay: Boolean = true
    ): Pair<List<ParsedJobListing>, PortalFetchSummary> = withContext(Dispatchers.IO) {
        val currentState = portalStateDao.getById(portal.id)
            ?: PortalStateEntity(portalId = portal.id, enabled = portal.defaultEnabled)

        val now = System.currentTimeMillis()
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

                for ((index, searchUrl) in portal.searchUrls.withIndex()) {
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
                        .header("User-Agent", decision.userAgent)
                        .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                        .header("Accept-Language", "cs-CZ,cs;q=0.9,en-US;q=0.8,en;q=0.7")
                        .header("Upgrade-Insecure-Requests", "1")

                    if (!cookies.isNullOrBlank()) {
                        reqBuilder.header("Cookie", cookies)
                    }

                    try {
                        client.newCall(reqBuilder.build()).execute().use { response ->
                            val code = response.code
                            val body = response.body?.string().orEmpty()
                            val reqNow = System.currentTimeMillis()

                            if (policy.isBlockedResponse(code, body.take(4000))) {
                                workingState = policy.recordBlock(workingState, reqNow, code)
                                portalStateDao.upsert(workingState)
                                return@withContext collected to PortalFetchSummary(
                                    portal = portal,
                                    fetchedCount = collected.size,
                                    skippedReason = workingState.lastStatusMessage,
                                    blocked = true
                                )
                            }

                            if (response.isSuccessful) {
                                val parsed = PortalHtmlParser.parse(portal, body, searchUrl)
                                collected += parsed
                                workingState = policy.recordSuccess(workingState, reqNow, collected.size)
                                portalStateDao.upsert(workingState)
                            } else {
                                workingState = policy.recordNetworkError(workingState, reqNow, "HTTP $code")
                                portalStateDao.upsert(workingState)
                            }
                        }
                    } catch (e: Exception) {
                        val reqNow = System.currentTimeMillis()
                        workingState = policy.recordNetworkError(workingState, reqNow, e.message ?: "Síťová chyba")
                        portalStateDao.upsert(workingState)
                        break
                    }
                }

                return@withContext collected to PortalFetchSummary(
                    portal = portal,
                    fetchedCount = collected.size
                )
            }
        }
    }
}
