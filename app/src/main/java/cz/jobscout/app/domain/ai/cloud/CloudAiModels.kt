package cz.jobscout.app.domain.ai.cloud

import cz.jobscout.app.domain.ai.AiEngine

/**
 * User-selectable AI engine preference.
 */
enum class AiProviderType(val id: String, val labelCz: String) {
    AUTO("auto", "Automaticky"),
    LOCAL_GEMMA("local_gemma", "Gemma 4 (lokálně)"),
    LOCAL_AICORE("local_aicore", "AICore"),
    CLOUD_CLAUDE("cloud_claude", "Claude"),
    CLOUD_GEMINI("cloud_gemini", "Gemini"),
    CLOUD_OPENAI("cloud_openai", "ChatGPT"),
    CLOUD_GROK("cloud_grok", "Grok (xAI)"),
    DISABLED("disabled", "Vypnuto (jen pravidla)");

    companion object {
        fun fromId(id: String?): AiProviderType =
            entries.firstOrNull { it.id == id } ?: AUTO
    }
}

/**
 * Supported BYOK cloud AI providers.
 */
enum class CloudAiProvider(
    val id: String,
    val displayName: String,
    val vendorName: String,
    val aiEngine: AiEngine,
    val defaultModel: String,
    val presetModels: List<String>,
    val keyHint: String
) {
    CLAUDE(
        id = "claude",
        displayName = "Claude",
        vendorName = "Anthropic",
        aiEngine = AiEngine.CLAUDE,
        defaultModel = "claude-sonnet-4-6",
        presetModels = listOf("claude-sonnet-4-6", "claude-haiku-4-5", "claude-opus-4-6"),
        keyHint = "sk-ant-..."
    ),
    GEMINI(
        id = "gemini",
        displayName = "Gemini",
        vendorName = "Google",
        aiEngine = AiEngine.GEMINI,
        defaultModel = "gemini-2.5-flash",
        presetModels = listOf("gemini-2.5-flash", "gemini-2.5-pro", "gemini-2.5-flash-lite"),
        keyHint = "AIza..."
    ),
    OPENAI(
        id = "openai",
        displayName = "ChatGPT",
        vendorName = "OpenAI",
        aiEngine = AiEngine.OPENAI,
        defaultModel = "gpt-4o-mini",
        presetModels = listOf("gpt-4o-mini", "gpt-4.1-mini", "gpt-4o"),
        keyHint = "sk-..."
    ),
    GROK(
        id = "grok",
        displayName = "Grok",
        vendorName = "xAI",
        aiEngine = AiEngine.GROK,
        defaultModel = "grok-4-1-fast-non-reasoning",
        presetModels = listOf("grok-4-1-fast-non-reasoning", "grok-4", "grok-3-mini"),
        keyHint = "xai-..."
    );

    companion object {
        fun fromId(id: String?): CloudAiProvider? = entries.firstOrNull { it.id == id }
    }
}

sealed class AiCompletionResult {
    data class Success(
        val text: String,
        val engine: AiEngine,
        val modelId: String,
        val latencyMs: Long
    ) : AiCompletionResult()

    data class Failure(
        val reasonCz: String,
        val httpCode: Int? = null
    ) : AiCompletionResult()
}

sealed class ConnectionTestResult {
    data class Connected(
        val latencyMs: Long,
        val modelId: String,
        val messageCz: String
    ) : ConnectionTestResult()

    data class Failed(
        val messageCz: String,
        val httpCode: Int? = null
    ) : ConnectionTestResult()
}
