package cz.jobscout.app.domain.pipeline

import cz.jobscout.app.domain.ai.AiEngine
import cz.jobscout.app.domain.fetcher.ParsedJobListing

sealed class LlmFallbackResult {
    data class Extracted(val listings: List<ParsedJobListing>, val engine: AiEngine) : LlmFallbackResult()
    data object ModelNotInstalled : LlmFallbackResult()
    data class Failed(val reason: String) : LlmFallbackResult()
}

/**
 * Clean Tier 3 hook for the on-device Gemma 4 (LiteRT-LM) extraction engine (Phase 2).
 * Invoked only when Tier 1 (structured) and Tier 2 (CSS) fail on a live HTTP 200 page.
 */
interface LlmExtractionFallback {
    /** Backend that really runs when [extractListings] is called. */
    val engine: AiEngine
    fun isModelReady(): Boolean
    suspend fun extractListings(
        sourceId: String,
        baseUrl: String,
        htmlSkeleton: String
    ): LlmFallbackResult
}

object NoOpLlmExtractionFallback : LlmExtractionFallback {
    override val engine: AiEngine = AiEngine.RULES
    override fun isModelReady(): Boolean = false

    override suspend fun extractListings(
        sourceId: String,
        baseUrl: String,
        htmlSkeleton: String
    ): LlmFallbackResult = LlmFallbackResult.ModelNotInstalled
}
