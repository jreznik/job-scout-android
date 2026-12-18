package cz.jobscout.app.domain.ai

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.mlkit.genai.prompt.Generation
import cz.jobscout.app.data.model.GemmaModelVariant
import cz.jobscout.app.domain.ai.cloud.AiCompletionResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File

/**
 * Common interface for any text inference backend (local Gemma 4, AICore, or test fake).
 */
interface TextInferenceBackend {
    val engine: AiEngine
    val modelId: String
    suspend fun isReady(): Boolean
    suspend fun complete(
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int = 512
    ): AiCompletionResult
    fun close() {}
}

/**
 * Real on-device Gemma 4 inference via Google's LiteRT-LM Android SDK (Apache-2.0).
 * Loads the downloaded .litertlm model file from [GemmaModelManager] lazily, caches the initialized
 * [Engine] behind a Mutex, and runs bounded prompts with timeout & deterministic conversation cleanup.
 */
class LiteRtLmInferenceEngine(
    private val gemmaModelManager: GemmaModelManager,
    private val cacheDir: File
) : TextInferenceBackend {
    private val mutex = Mutex()
    private var loadedModelPath: String? = null
    private var loadedVariant: GemmaModelVariant = GemmaModelVariant.NONE
    private var cachedEngine: Engine? = null

    override val engine: AiEngine
        get() = when (gemmaModelManager.inspectInstalled().variant) {
            GemmaModelVariant.E4B -> AiEngine.GEMMA_E4B
            GemmaModelVariant.E2B -> AiEngine.GEMMA_E2B
            GemmaModelVariant.NONE -> AiEngine.RULES
        }

    override val modelId: String
        get() = when (gemmaModelManager.inspectInstalled().variant) {
            GemmaModelVariant.E4B -> "Gemma 4 E4B (LiteRT-LM)"
            GemmaModelVariant.E2B -> "Gemma 4 E2B (LiteRT-LM)"
            GemmaModelVariant.NONE -> ""
        }

    override suspend fun isReady(): Boolean = withContext(Dispatchers.IO) {
        val info = gemmaModelManager.inspectInstalled()
        val f = info.file
        info.variant != GemmaModelVariant.NONE && f != null && f.exists() && f.length() > 1_000_000L
    }

    override suspend fun complete(
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int
    ): AiCompletionResult = withContext(Dispatchers.IO) {
        val info = gemmaModelManager.inspectInstalled()
        val modelFile = info.file
        if (info.variant == GemmaModelVariant.NONE || modelFile == null || !modelFile.exists()) {
            return@withContext AiCompletionResult.Failure("Lokální model Gemma 4 není stažený.")
        }
        val activeAiEngine = if (info.variant == GemmaModelVariant.E4B) AiEngine.GEMMA_E4B else AiEngine.GEMMA_E2B
        val start = System.currentTimeMillis()

        mutex.withLock {
            try {
                withTimeout(45_000L) {
                    val eng = ensureEngineLocked(modelFile, info.variant)
                    val sysMsg = if (systemPrompt.isNotBlank()) Message.of(systemPrompt) else null
                    val convConfig = ConversationConfig(
                        systemMessage = sysMsg,
                        samplerConfig = SamplerConfig(
                            topK = 40,
                            topP = 0.95,
                            temperature = 0.2
                        )
                    )
                    eng.createConversation(convConfig).use { conversation ->
                        val reply = conversation.sendMessage(Message.of(userPrompt))
                        val text = extractMessageText(reply).trim()
                        val latencyMs = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                        if (text.isBlank()) {
                            AiCompletionResult.Failure("Model Gemma 4 vrátil prázdnou odpověď.")
                        } else {
                            AiCompletionResult.Success(
                                text = text,
                                engine = activeAiEngine,
                                modelId = info.variant.displayName,
                                latencyMs = latencyMs
                            )
                        }
                    }
                }
            } catch (_: OutOfMemoryError) {
                releaseEngineLocked()
                AiCompletionResult.Failure("Nedostatek paměti RAM pro běh modelu " + info.variant.displayName + ".")
            } catch (_: UnsatisfiedLinkError) {
                releaseEngineLocked()
                AiCompletionResult.Failure("Nativní knihovna LiteRT-LM není na tomto zařízení podporována.")
            } catch (e: Throwable) {
                AiCompletionResult.Failure(
                    "Lokální model Gemma 4 selhal: " + (e.message?.take(80) ?: "neznámá chyba")
                )
            }
        }
    }

    private fun ensureEngineLocked(modelFile: File, variant: GemmaModelVariant): Engine {
        val current = cachedEngine
        if (current != null && loadedModelPath == modelFile.absolutePath && current.isInitialized()) {
            return current
        }
        releaseEngineLocked()
        if (!cacheDir.exists()) cacheDir.mkdirs()
        val config = EngineConfig(
            modelPath = modelFile.absolutePath,
            backend = Backend.CPU,
            maxNumTokens = 2048,
            cacheDir = cacheDir.absolutePath
        )
        val eng = Engine(config)
        eng.initialize()
        cachedEngine = eng
        loadedModelPath = modelFile.absolutePath
        loadedVariant = variant
        return eng
    }

    private fun releaseEngineLocked() {
        runCatching { cachedEngine?.close() }
        cachedEngine = null
        loadedModelPath = null
        loadedVariant = GemmaModelVariant.NONE
    }

    override fun close() {
        releaseEngineLocked()
    }

    private fun extractMessageText(message: Message): String {
        val parts = message.contents.filterIsInstance<Content.Text>().map { it.text }
        return if (parts.isNotEmpty()) parts.joinToString("") else message.toString()
    }
}

/**
 * Real on-device AICore (Gemini Nano) inference via ML Kit GenAI Prompt API.
 * Gracefully reports unavailable on devices without Google AICore or in JVM tests.
 */
class MlKitAiCoreInferenceEngine : TextInferenceBackend {
    override val engine: AiEngine = AiEngine.AICORE
    override val modelId: String = "Gemini Nano (AICore)"

    override suspend fun isReady(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val client = Generation.getClient()
            val status = client.checkStatus()
            status == 3 // FeatureStatus.AVAILABLE
        }.getOrDefault(false)
    }

    override suspend fun complete(
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int
    ): AiCompletionResult = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        try {
            withTimeout(30_000L) {
                val client = Generation.getClient()
                val status = client.checkStatus()
                if (status != 3) {
                    return@withTimeout AiCompletionResult.Failure("Systémový AICore není na tomto zařízení připraven.")
                }
                val combinedPrompt = buildString {
                    if (systemPrompt.isNotBlank()) {
                        append(systemPrompt.trim())
                        append("\n\n")
                    }
                    append(userPrompt.trim())
                }
                val response = client.generateContent(combinedPrompt)
                val text = response.candidates.firstOrNull()?.text?.trim().orEmpty()
                val latencyMs = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                if (text.isBlank()) {
                    AiCompletionResult.Failure("AICore vrátil prázdnou odpověď.")
                } else {
                    AiCompletionResult.Success(
                        text = text,
                        engine = AiEngine.AICORE,
                        modelId = "Gemini Nano",
                        latencyMs = latencyMs
                    )
                }
            }
        } catch (e: Throwable) {
            AiCompletionResult.Failure("AICore selhal: " + (e.message?.take(80) ?: "nedostupný"))
        }
    }
}
