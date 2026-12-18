package cz.jobscout.app.domain.ai

import android.content.Context
import android.content.SharedPreferences
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import com.google.mlkit.genai.prompt.Generation
import cz.jobscout.app.data.model.GemmaModelVariant
import cz.jobscout.app.domain.ai.cloud.AiCompletionResult
import kotlinx.coroutines.CancellationException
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
    fun disabledReasonCz(): String? = null
    suspend fun complete(
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int = 512
    ): AiCompletionResult
    fun close() {}
}

/**
 * Synchronous persistent key-value store for the native crash circuit breaker.
 * On Android, MUST use SharedPreferences.Editor.commit() (synchronous flush) so the sentinel
 * survives an immediate native SIGABRT/SIGSEGV inside JNI C++ code.
 */
interface NativeCrashStore {
    fun getString(key: String): String?
    fun putStringSync(key: String, value: String?)
}

class SharedPrefsNativeCrashStore(private val prefs: SharedPreferences) : NativeCrashStore {
    override fun getString(key: String): String? = prefs.getString(key, null)
    override fun putStringSync(key: String, value: String?) {
        val editor = prefs.edit()
        if (value == null) editor.remove(key) else editor.putString(key, value)
        editor.commit()
    }

    companion object {
        private const val PREFS_NAME = "jobscout_native_ai_guard"
        fun create(context: Context): SharedPrefsNativeCrashStore =
            SharedPrefsNativeCrashStore(
                context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            )
    }
}

class InMemoryNativeCrashStore : NativeCrashStore {
    private val map = linkedMapOf<String, String>()
    override fun getString(key: String): String? = synchronized(map) { map[key] }
    override fun putStringSync(key: String, value: String?) {
        synchronized(map) {
            if (value == null) map.remove(key) else map[key] = value
        }
    }
}

/**
 * Persistent circuit breaker that detects native C++/JNI crashes (SIGABRT/SIGSEGV/OOM kill)
 * inside LiteRT-LM. Writes an in-flight sentinel synchronously before entering native code and
 * clears it immediately on return. If the app process dies mid-call, the next launch sees the
 * unclosed sentinel, disables local LiteRT-LM for that model+SDK combination with a clear Czech
 * message, and falls back to rules/cloud so the app never enters a crash loop.
 */
class NativeCrashCircuitBreaker(
    private val store: NativeCrashStore,
    private val runtimeVersionTag: String = LITERTLM_VERSION_TAG
) {
    private val lock = Any()

    fun modelKey(modelPath: String): String = "$runtimeVersionTag:$modelPath"

    /**
     * Checks whether a previous process crashed natively while running [modelKey].
     * If so, promotes the unclosed in-flight sentinel to a tripped breaker state.
     */
    fun checkAndTripIfPreviousCrash(modelKey: String): Boolean = synchronized(lock) {
        val inFlight = store.getString(KEY_IN_FLIGHT)
        if (!inFlight.isNullOrBlank()) {
            store.putStringSync(KEY_IN_FLIGHT, null)
            store.putStringSync(KEY_TRIPPED_MODEL, inFlight)
            store.putStringSync(KEY_TRIPPED_REASON, DEFAULT_CRASH_REASON_CZ)
        }
        store.getString(KEY_TRIPPED_MODEL) == modelKey
    }

    fun isTripped(modelKey: String): Boolean = checkAndTripIfPreviousCrash(modelKey)

    fun trippedReasonCz(modelKey: String? = null): String? = synchronized(lock) {
        val inFlight = store.getString(KEY_IN_FLIGHT)
        if (!inFlight.isNullOrBlank()) {
            store.putStringSync(KEY_IN_FLIGHT, null)
            store.putStringSync(KEY_TRIPPED_MODEL, inFlight)
            store.putStringSync(KEY_TRIPPED_REASON, DEFAULT_CRASH_REASON_CZ)
        }
        val tripped = store.getString(KEY_TRIPPED_MODEL) ?: return null
        if (modelKey != null && tripped != modelKey) return null
        store.getString(KEY_TRIPPED_REASON) ?: DEFAULT_CRASH_REASON_CZ
    }

    fun beginNativeCall(modelKey: String) = synchronized(lock) {
        store.putStringSync(KEY_IN_FLIGHT, modelKey)
    }

    fun endNativeCallSuccess() = synchronized(lock) {
        store.putStringSync(KEY_IN_FLIGHT, null)
    }

    fun tripManually(modelKey: String, reasonCz: String = DEFAULT_CRASH_REASON_CZ) = synchronized(lock) {
        store.putStringSync(KEY_IN_FLIGHT, null)
        store.putStringSync(KEY_TRIPPED_MODEL, modelKey)
        store.putStringSync(KEY_TRIPPED_REASON, reasonCz)
    }

    fun reset() = synchronized(lock) {
        store.putStringSync(KEY_IN_FLIGHT, null)
        store.putStringSync(KEY_TRIPPED_MODEL, null)
        store.putStringSync(KEY_TRIPPED_REASON, null)
    }

    companion object {
        const val LITERTLM_VERSION_TAG = "litertlm-0.16.1"
        private const val KEY_IN_FLIGHT = "native_in_flight_model"
        private const val KEY_TRIPPED_MODEL = "native_tripped_model"
        private const val KEY_TRIPPED_REASON = "native_tripped_reason"

        const val DEFAULT_CRASH_REASON_CZ =
            "Lokální běh modelu Gemma 4 minule způsobil pád nativní knihovny LiteRT-LM (nedostatek RAM nebo nekompatibilita zařízení). Lokální model byl bezpečně pozastaven a aplikace běží dál přes pravidla / cloudové AI."
    }
}

/**
 * Real on-device Gemma 4 inference via Google's LiteRT-LM Android SDK 0.16.1 (Apache-2.0).
 * Loads the downloaded .litertlm model file from [GemmaModelManager] lazily, caches a single
 * synchronized [Engine] behind a Mutex + native lock, and guards every native JNI call with
 * [NativeCrashCircuitBreaker] so a native SIGABRT/SIGSEGV can never cause a crash loop.
 */
class LiteRtLmInferenceEngine(
    private val gemmaModelManager: GemmaModelManager,
    private val cacheDir: File,
    val crashBreaker: NativeCrashCircuitBreaker = NativeCrashCircuitBreaker(InMemoryNativeCrashStore())
) : TextInferenceBackend {
    private val mutex = Mutex()
    private val engineLock = Any()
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
            GemmaModelVariant.E4B -> "LiteRT-LM"
            GemmaModelVariant.E2B -> "LiteRT-LM"
            GemmaModelVariant.NONE -> ""
        }

    override fun disabledReasonCz(): String? {
        val info = gemmaModelManager.inspectInstalled()
        val f = info.file ?: return crashBreaker.trippedReasonCz(null)
        return crashBreaker.trippedReasonCz(crashBreaker.modelKey(f.absolutePath))
    }

    fun resetCrashBreaker() {
        crashBreaker.reset()
    }

    override suspend fun isReady(): Boolean = withContext(Dispatchers.IO) {
        val info = gemmaModelManager.inspectInstalled()
        val f = info.file
        if (info.variant == GemmaModelVariant.NONE || f == null || !f.exists() || f.length() <= 1_000_000L) {
            return@withContext false
        }
        val key = crashBreaker.modelKey(f.absolutePath)
        !crashBreaker.isTripped(key)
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
        val modelKey = crashBreaker.modelKey(modelFile.absolutePath)
        if (crashBreaker.isTripped(modelKey)) {
            return@withContext AiCompletionResult.Failure(
                crashBreaker.trippedReasonCz(modelKey) ?: NativeCrashCircuitBreaker.DEFAULT_CRASH_REASON_CZ
            )
        }
        val activeAiEngine = if (info.variant == GemmaModelVariant.E4B) AiEngine.GEMMA_E4B else AiEngine.GEMMA_E2B
        val start = System.currentTimeMillis()

        mutex.withLock {
            try {
                withTimeout(45_000L) {
                    crashBreaker.beginNativeCall(modelKey)
                    try {
                        val replyText = synchronized(engineLock) {
                            val eng = ensureEngineLocked(modelFile, info.variant)
                            val sysContents = if (systemPrompt.isNotBlank()) Contents.of(systemPrompt) else null
                            val convConfig = ConversationConfig(
                                systemInstruction = sysContents,
                                samplerConfig = SamplerConfig(
                                    topK = 40,
                                    topP = 0.95,
                                    temperature = 0.2
                                ),
                                maxOutputToken = maxTokens.coerceIn(64, 1024),
                                thinkingConfig = ThinkingConfig(enableThinking = false)
                            )
                            eng.createConversation(convConfig).use { conversation ->
                                val reply = conversation.sendMessage(Message.user(userPrompt))
                                extractMessageText(reply).trim()
                            }
                        }
                        val latencyMs = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                        if (replyText.isBlank()) {
                            AiCompletionResult.Failure("Model Gemma 4 vrátil prázdnou odpověď.")
                        } else {
                            AiCompletionResult.Success(
                                text = replyText,
                                engine = activeAiEngine,
                                modelId = info.variant.displayName,
                                latencyMs = latencyMs
                            )
                        }
                    } finally {
                        crashBreaker.endNativeCallSuccess()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: OutOfMemoryError) {
                releaseEngineSafe()
                crashBreaker.tripManually(
                    modelKey,
                    "Nedostatek paměti RAM pro lokální běh " + info.variant.displayName + ". Lokální model byl bezpečně pozastaven."
                )
                AiCompletionResult.Failure("Nedostatek paměti RAM pro běh modelu " + info.variant.displayName + ".")
            } catch (_: UnsatisfiedLinkError) {
                releaseEngineSafe()
                crashBreaker.tripManually(
                    modelKey,
                    "Nativní knihovna LiteRT-LM není na tomto zařízení podporována. Aplikace běží dál přes pravidla / cloudové AI."
                )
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
            backend = Backend.CPU(),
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

    private fun releaseEngineSafe() {
        synchronized(engineLock) {
            releaseEngineLocked()
        }
    }

    override fun close() {
        releaseEngineSafe()
    }

    private fun extractMessageText(message: Message): String {
        val parts = message.contents.contents.filterIsInstance<Content.Text>().map { it.text }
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
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            AiCompletionResult.Failure("AICore selhal: " + (e.message?.take(80) ?: "nedostupný"))
        }
    }
}
