package cz.jobscout.app.domain.pipeline

import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.domain.fetcher.ParseFailureReason
import cz.jobscout.app.domain.fetcher.ParseResult
import cz.jobscout.app.domain.fetcher.ParseTier
import cz.jobscout.app.domain.fetcher.PortalHtmlParser
import cz.jobscout.app.domain.fetcher.ResponseClassifier
import cz.jobscout.app.domain.fetcher.SelectorRuleSet

data class PipelineRequest(
    val sourceId: String,
    val portalId: PortalId,
    val baseUrl: String,
    val rawBody: String,
    val httpStatus: Int = 200,
    val adapterType: String = "html_list",
    val selectorRules: SelectorRuleSet? = null,
    val defaultCompany: String = "",
    val directEmployer: Boolean? = null,
    val countryFilter: String? = "Czech"
)

/**
 * 3-tier resilient parsing pipeline (cheapest & most stable first):
 * - Pre-parse classification (403/429/503, Cloudflare/CAPTCHA, login wall, malformed HTML)
 * - Tier 1: Structured feeds (SmartRecruiters API, Ashby API, Phenom embedded JSON, Kofola JSON fragment, JSON-LD JobPosting)
 * - Tier 2: Deterministic versioned CSS selectors (Jsoup)
 * - Tier 3: Bounded on-device Gemma 4 fallback over sanitized HTML skeleton
 */
class ResilientParsingPipeline(
    private val llmFallback: LlmExtractionFallback = DEFAULT_LLM_FALLBACK,
    private val skeletonMaxChars: Int = 4_000
) {
    companion object {
        /** The Tier-3 backend wired into production fetchers. Currently no inference runtime is bundled. */
        val DEFAULT_LLM_FALLBACK: LlmExtractionFallback = NoOpLlmExtractionFallback
    }

    suspend fun execute(request: PipelineRequest): ParseResult {
        val start = System.currentTimeMillis()
        val preFailure = ResponseClassifier.classifyBeforeParse(
            httpStatus = request.httpStatus,
            body = request.rawBody,
            portal = request.portalId
        )
        if (preFailure != null) {
            return ParseResult(
                sourceId = request.sourceId,
                listings = emptyList(),
                tierUsed = ParseTier.NONE,
                failureReason = preFailure,
                httpStatus = request.httpStatus,
                diagnostics = "Blocked/invalid response before parse: ${preFailure.name}",
                durationMs = System.currentTimeMillis() - start
            )
        }

        // --- TIER 1: Structured feeds / APIs / JSON-LD ---
        val tier1Listings = when (request.adapterType) {
            "smartrecruiters" -> StructuredFeedExtractors.parseSmartRecruitersJson(
                sourceId = request.sourceId,
                json = request.rawBody,
                companyName = request.defaultCompany,
                portal = request.portalId
            )
            "ashby" -> StructuredFeedExtractors.parseAshbyJson(
                sourceId = request.sourceId,
                json = request.rawBody,
                companyName = request.defaultCompany,
                countryFilter = request.countryFilter,
                portal = request.portalId
            )
            "workday" -> StructuredFeedExtractors.parseWorkdayJson(
                sourceId = request.sourceId,
                json = request.rawBody,
                baseUrl = request.baseUrl,
                companyName = request.defaultCompany,
                countryFilter = request.countryFilter,
                portal = request.portalId
            )
            "teamio_career_pages" -> StructuredFeedExtractors.parseTeamioCapybaraJson(
                sourceId = request.sourceId,
                json = request.rawBody,
                hostOrigin = request.baseUrl,
                companyName = request.defaultCompany,
                portal = request.portalId
            )
            "oracle_orc" -> StructuredFeedExtractors.parseOracleOrcJson(
                sourceId = request.sourceId,
                json = request.rawBody,
                careersBaseUrl = request.baseUrl,
                companyName = request.defaultCompany,
                countryFilter = request.countryFilter,
                portal = request.portalId
            )
            "phenom" -> StructuredFeedExtractors.parsePhenomEmbeddedJson(
                sourceId = request.sourceId,
                html = request.rawBody,
                baseUrl = request.baseUrl,
                companyName = request.defaultCompany,
                portal = request.portalId
            )
            "json_fragment" -> StructuredFeedExtractors.parseJsonHtmlFragment(
                sourceId = request.sourceId,
                json = request.rawBody,
                baseUrl = request.baseUrl,
                rules = request.selectorRules ?: PortalHtmlParser.defaultRulesFor(request.portalId),
                companyName = request.defaultCompany,
                portal = request.portalId
            )
            else -> StructuredFeedExtractors.extractJsonLdJobPostings(
                sourceId = request.sourceId,
                portal = request.portalId,
                html = request.rawBody,
                baseUrl = request.baseUrl,
                defaultCompany = request.defaultCompany,
                directEmployer = request.directEmployer
            )
        }

        if (tier1Listings.isNotEmpty()) {
            return ParseResult(
                sourceId = request.sourceId,
                listings = tier1Listings,
                tierUsed = ParseTier.TIER1_STRUCTURED,
                failureReason = ParseFailureReason.NONE,
                httpStatus = request.httpStatus,
                diagnostics = "Tier 1 (${request.adapterType}) extracted ${tier1Listings.size} listings",
                durationMs = System.currentTimeMillis() - start
            )
        }

        if (StructuredFeedExtractors.isValidEmptyJsonFeed(request.adapterType, request.rawBody)) {
            return ParseResult(
                sourceId = request.sourceId,
                listings = emptyList(),
                tierUsed = ParseTier.TIER1_STRUCTURED,
                failureReason = ParseFailureReason.EMPTY_RESULTS,
                httpStatus = request.httpStatus,
                diagnostics = "Tier 1 (${request.adapterType}) valid JSON feed with 0 matching listings",
                durationMs = System.currentTimeMillis() - start
            )
        }

        // --- TIER 2: Deterministic versioned CSS selectors ---
        val rules = request.selectorRules ?: PortalHtmlParser.defaultRulesFor(request.portalId)
        val tier2Listings = PortalHtmlParser.parseWithRules(
            sourceId = request.sourceId,
            portal = request.portalId,
            html = request.rawBody,
            baseUrl = request.baseUrl,
            rules = rules,
            defaultCompany = request.defaultCompany,
            defaultDirectEmployer = request.directEmployer
        )

        if (tier2Listings.isNotEmpty()) {
            return ParseResult(
                sourceId = request.sourceId,
                listings = tier2Listings,
                tierUsed = ParseTier.TIER2_CSS,
                failureReason = ParseFailureReason.NONE,
                httpStatus = request.httpStatus,
                diagnostics = "Tier 2 (CSS v${rules.parserVersion}) extracted ${tier2Listings.size} listings",
                durationMs = System.currentTimeMillis() - start
            )
        }

        // Distinguish valid empty results from layout drift before invoking Tier 3
        val zeroReason = ResponseClassifier.classifyZeroListings(request.rawBody)
        if (zeroReason == ParseFailureReason.EMPTY_RESULTS || zeroReason == ParseFailureReason.MALFORMED_HTML) {
            return ParseResult(
                sourceId = request.sourceId,
                listings = emptyList(),
                tierUsed = ParseTier.TIER2_CSS,
                failureReason = zeroReason,
                httpStatus = request.httpStatus,
                diagnostics = "Zero listings classified as ${zeroReason.name}",
                durationMs = System.currentTimeMillis() - start
            )
        }

        // --- TIER 3: Bounded AI fallback (Gemma 4 / AICore / Cloud) ---
        val skeleton = HtmlSkeletonBuilder.build(request.rawBody, skeletonMaxChars)
        if (!llmFallback.isModelReady()) {
            return ParseResult(
                sourceId = request.sourceId,
                listings = emptyList(),
                tierUsed = ParseTier.TIER2_CSS,
                failureReason = ParseFailureReason.LAYOUT_DRIFT,
                httpStatus = request.httpStatus,
                diagnostics = "Layout drift detected (skeleton=${skeleton.length} chars); deterministic rules only",
                durationMs = System.currentTimeMillis() - start
            )
        }

        return when (val llmRes = llmFallback.extractListings(request.sourceId, request.baseUrl, skeleton)) {
            is LlmFallbackResult.Extracted -> {
                if (llmRes.listings.isNotEmpty()) {
                    ParseResult(
                        sourceId = request.sourceId,
                        listings = llmRes.listings.map {
                            it.copy(
                                extractedByTier = ParseTier.TIER3_LLM,
                                aiModelUsed = if (llmRes.engine.isModel) llmRes.engine.shortLabel else ""
                            )
                        },
                        tierUsed = ParseTier.TIER3_LLM,
                        failureReason = ParseFailureReason.NONE,
                        httpStatus = request.httpStatus,
                        diagnostics = "Tier 3 LLM fallback extracted ${llmRes.listings.size} listings",
                        durationMs = System.currentTimeMillis() - start
                    )
                } else {
                    ParseResult(
                        sourceId = request.sourceId,
                        listings = emptyList(),
                        tierUsed = ParseTier.TIER3_LLM,
                        failureReason = ParseFailureReason.LAYOUT_DRIFT,
                        httpStatus = request.httpStatus,
                        diagnostics = "Tier 3 LLM fallback returned 0 listings",
                        durationMs = System.currentTimeMillis() - start
                    )
                }
            }
            is LlmFallbackResult.ModelNotInstalled -> ParseResult(
                sourceId = request.sourceId,
                listings = emptyList(),
                tierUsed = ParseTier.TIER3_LLM,
                failureReason = ParseFailureReason.TIER3_MODEL_NOT_INSTALLED,
                httpStatus = request.httpStatus,
                diagnostics = "Tier 3 model not installed",
                durationMs = System.currentTimeMillis() - start
            )
            is LlmFallbackResult.Failed -> ParseResult(
                sourceId = request.sourceId,
                listings = emptyList(),
                tierUsed = ParseTier.TIER3_LLM,
                failureReason = ParseFailureReason.LAYOUT_DRIFT,
                httpStatus = request.httpStatus,
                diagnostics = "Tier 3 LLM fallback failed: ${llmRes.reason}",
                durationMs = System.currentTimeMillis() - start
            )
        }
    }
}
