package cz.jobscout.app.domain.ai

import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.domain.ai.cloud.AiCompletionResult
import cz.jobscout.app.domain.ai.cloud.AiProviderType
import cz.jobscout.app.domain.ai.cloud.CloudAiClient
import cz.jobscout.app.domain.ai.cloud.CloudAiProvider
import cz.jobscout.app.domain.ai.cloud.SecureApiKeyStore
import java.util.concurrent.atomic.AtomicInteger

data class ActiveEngineResolution(
    val engine: AiEngine,
    val modelId: String,
    val ready: Boolean,
    val statusNoteCz: String
)

/**
 * Thread-safe per-check call budget so cloud API keys or battery aren't burned unexpectedly.
 */
class CheckBudget(val maxCalls: Int) {
    private val counter = AtomicInteger(0)

    fun tryConsume(): Boolean {
        while (true) {
            val current = counter.get()
            if (current >= maxCalls) return false
            if (counter.compareAndSet(current, current + 1)) return true
        }
    }

    fun used(): Int = counter.get()
    fun remaining(): Int = (maxCalls - counter.get()).coerceAtLeast(0)
}

/**
 * Unified AI router that selects between local Gemma 4 (LiteRT-LM), system AICore,
 * and BYOK cloud providers (Claude, Gemini, ChatGPT), with strict per-check budgeting
 * and clean deterministic fallback when AI is disabled or unavailable.
 */
class AiInferenceRouter(
    private val settingsProvider: suspend () -> AppSettings,
    private val localGemma: TextInferenceBackend,
    private val localAiCore: TextInferenceBackend,
    private val cloudClient: CloudAiClient,
    private val apiKeyStore: SecureApiKeyStore,
    private val isChargingProvider: () -> Boolean = { true }
) {
    fun modelFor(provider: CloudAiProvider, settings: AppSettings): String = when (provider) {
        CloudAiProvider.CLAUDE -> settings.claudeModel.ifBlank { provider.defaultModel }
        CloudAiProvider.GEMINI -> settings.geminiModel.ifBlank { provider.defaultModel }
        CloudAiProvider.OPENAI -> settings.openaiModel.ifBlank { provider.defaultModel }
        CloudAiProvider.GROK -> settings.grokModel.ifBlank { provider.defaultModel }
    }

    private fun localAllowedByCharging(settings: AppSettings): Boolean =
        !settings.requireChargingForAi || isChargingProvider()

    suspend fun resolveActiveEngine(settings: AppSettings? = null): ActiveEngineResolution {
        val s = settings ?: settingsProvider()
        return when (s.aiProviderType) {
            AiProviderType.DISABLED -> ActiveEngineResolution(
                engine = AiEngine.RULES,
                modelId = "",
                ready = false,
                statusNoteCz = "AI je vypnuté — aplikace běží spolehlivě v režimu pravidel."
            )

            AiProviderType.LOCAL_GEMMA -> resolveGemma(s)

            AiProviderType.LOCAL_AICORE -> resolveAiCore(s)

            AiProviderType.CLOUD_CLAUDE -> resolveCloud(CloudAiProvider.CLAUDE, s)
            AiProviderType.CLOUD_GEMINI -> resolveCloud(CloudAiProvider.GEMINI, s)
            AiProviderType.CLOUD_OPENAI -> resolveCloud(CloudAiProvider.OPENAI, s)
            AiProviderType.CLOUD_GROK -> resolveCloud(CloudAiProvider.GROK, s)

            AiProviderType.AUTO -> {
                val gemma = resolveGemma(s)
                if (gemma.ready) return gemma
                val aicore = resolveAiCore(s)
                if (aicore.ready) return aicore
                for (provider in CloudAiProvider.entries) {
                    val cloud = resolveCloud(provider, s)
                    if (cloud.ready) return cloud
                }
                val specificNote = when {
                    localGemma.isReady() && !localAllowedByCharging(s) -> gemma.statusNoteCz
                    localAiCore.isReady() && !localAllowedByCharging(s) -> aicore.statusNoteCz
                    !localGemma.disabledReasonCz().isNullOrBlank() -> gemma.statusNoteCz
                    else -> "Žádný lokální ani cloudový AI model není nastaven — běží pravidlový režim."
                }
                ActiveEngineResolution(
                    engine = AiEngine.RULES,
                    modelId = "",
                    ready = false,
                    statusNoteCz = specificNote
                )
            }
        }
    }

    private suspend fun resolveGemma(settings: AppSettings): ActiveEngineResolution {
        if (!localGemma.isReady()) {
            val disabledNote = localGemma.disabledReasonCz()
            return ActiveEngineResolution(
                engine = AiEngine.RULES,
                modelId = "",
                ready = false,
                statusNoteCz = disabledNote ?: "Gemma 4 zatím není stažená — probíhá pravidlový režim."
            )
        }
        if (!localAllowedByCharging(settings)) {
            return ActiveEngineResolution(
                engine = AiEngine.RULES,
                modelId = "",
                ready = false,
                statusNoteCz = CHARGING_REQUIRED_NOTE_CZ
            )
        }
        return ActiveEngineResolution(
            engine = localGemma.engine,
            modelId = localGemma.modelId,
            ready = true,
            statusNoteCz = "Gemma 4 je aktivní a připravená k běhu přes LiteRT-LM."
        )
    }

    private suspend fun resolveAiCore(settings: AppSettings): ActiveEngineResolution {
        if (!localAiCore.isReady()) {
            return ActiveEngineResolution(
                engine = AiEngine.RULES,
                modelId = "",
                ready = false,
                statusNoteCz = "Systémový AICore není na tomto zařízení dostupný."
            )
        }
        if (!localAllowedByCharging(settings)) {
            return ActiveEngineResolution(
                engine = AiEngine.RULES,
                modelId = "",
                ready = false,
                statusNoteCz = CHARGING_REQUIRED_NOTE_CZ
            )
        }
        return ActiveEngineResolution(
            engine = AiEngine.AICORE,
            modelId = localAiCore.modelId,
            ready = true,
            statusNoteCz = "Systémový AICore (Gemini Nano) je připraven."
        )
    }

    private fun resolveCloud(provider: CloudAiProvider, settings: AppSettings): ActiveEngineResolution {
        val model = modelFor(provider, settings)
        if (!apiKeyStore.hasKey(provider)) {
            return ActiveEngineResolution(
                engine = AiEngine.RULES,
                modelId = "",
                ready = false,
                statusNoteCz = "Pro " + provider.displayName + " není uložený API klíč — běží pravidlový režim."
            )
        }
        return ActiveEngineResolution(
            engine = provider.aiEngine,
            modelId = model,
            ready = true,
            statusNoteCz = "Cloudové AI " + provider.displayName + " (" + model + ") je připraveno."
        )
    }

    suspend fun complete(
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int = 512,
        budget: CheckBudget? = null
    ): AiCompletionResult {
        val settings = settingsProvider()
        if (settings.aiProviderType == AiProviderType.DISABLED) {
            return AiCompletionResult.Failure("AI asistent je vypnutý.")
        }
        if (budget != null && !budget.tryConsume()) {
            return AiCompletionResult.Failure("Vyčerpán limit AI dotazů pro tuto kontrolu (" + budget.maxCalls + ").")
        }

        return when (settings.aiProviderType) {
            AiProviderType.DISABLED -> AiCompletionResult.Failure("AI asistent je vypnutý.")
            AiProviderType.LOCAL_GEMMA -> callLocalIfReady(localGemma, settings, systemPrompt, userPrompt, maxTokens)
            AiProviderType.LOCAL_AICORE -> callLocalIfReady(localAiCore, settings, systemPrompt, userPrompt, maxTokens)
            AiProviderType.CLOUD_CLAUDE -> callCloudIfConfigured(CloudAiProvider.CLAUDE, settings, systemPrompt, userPrompt, maxTokens)
            AiProviderType.CLOUD_GEMINI -> callCloudIfConfigured(CloudAiProvider.GEMINI, settings, systemPrompt, userPrompt, maxTokens)
            AiProviderType.CLOUD_OPENAI -> callCloudIfConfigured(CloudAiProvider.OPENAI, settings, systemPrompt, userPrompt, maxTokens)
            AiProviderType.CLOUD_GROK -> callCloudIfConfigured(CloudAiProvider.GROK, settings, systemPrompt, userPrompt, maxTokens)
            AiProviderType.AUTO -> completeAuto(settings, systemPrompt, userPrompt, maxTokens)
        }
    }

    private suspend fun completeAuto(
        settings: AppSettings,
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int
    ): AiCompletionResult {
        var lastError: AiCompletionResult.Failure = AiCompletionResult.Failure("Žádný AI model není připraven.")

        val gemmaReady = localGemma.isReady()
        val aiCoreReady = localAiCore.isReady()
        if (!localAllowedByCharging(settings) && (gemmaReady || aiCoreReady)) {
            lastError = AiCompletionResult.Failure(CHARGING_REQUIRED_NOTE_CZ)
        } else if (!gemmaReady && !localGemma.disabledReasonCz().isNullOrBlank()) {
            lastError = AiCompletionResult.Failure(localGemma.disabledReasonCz()!!)
        }

        if (localAllowedByCharging(settings) && gemmaReady) {
            when (val r = localGemma.complete(systemPrompt, userPrompt, maxTokens)) {
                is AiCompletionResult.Success -> return r
                is AiCompletionResult.Failure -> lastError = r
            }
        }
        if (localAllowedByCharging(settings) && aiCoreReady) {
            when (val r = localAiCore.complete(systemPrompt, userPrompt, maxTokens)) {
                is AiCompletionResult.Success -> return r
                is AiCompletionResult.Failure -> lastError = r
            }
        }
        for (provider in CloudAiProvider.entries) {
            val key = apiKeyStore.getKey(provider) ?: continue
            val model = modelFor(provider, settings)
            when (val r = cloudClient.complete(provider, key, model, systemPrompt, userPrompt, maxTokens)) {
                is AiCompletionResult.Success -> return r
                is AiCompletionResult.Failure -> lastError = r
            }
        }
        return lastError
    }

    private suspend fun callLocalIfReady(
        backend: TextInferenceBackend,
        settings: AppSettings,
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int
    ): AiCompletionResult {
        if (!backend.isReady()) {
            return AiCompletionResult.Failure(
                backend.disabledReasonCz() ?: "Lokální AI model není připraven."
            )
        }
        if (!localAllowedByCharging(settings)) {
            return AiCompletionResult.Failure(CHARGING_REQUIRED_NOTE_CZ)
        }
        return backend.complete(systemPrompt, userPrompt, maxTokens)
    }

    companion object {
        const val CHARGING_REQUIRED_NOTE_CZ =
            "Lokální AI je nastavena jen při nabíjení — připoj nabíječku nebo vypni omezení v Nastavení."
    }

    private suspend fun callCloudIfConfigured(
        provider: CloudAiProvider,
        settings: AppSettings,
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int
    ): AiCompletionResult {
        val key = apiKeyStore.getKey(provider)
            ?: return AiCompletionResult.Failure("Pro " + provider.displayName + " není uložený API klíč.")
        val model = modelFor(provider, settings)
        return cloudClient.complete(provider, key, model, systemPrompt, userPrompt, maxTokens)
    }

    fun close() {
        localGemma.close()
        localAiCore.close()
    }
}
