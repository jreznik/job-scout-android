package cz.jobscout.app

import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.domain.ai.AiEngine
import cz.jobscout.app.domain.ai.AiInferenceRouter
import cz.jobscout.app.domain.ai.AiProvenance
import cz.jobscout.app.domain.ai.InMemoryNativeCrashStore
import cz.jobscout.app.domain.ai.NativeCrashCircuitBreaker
import cz.jobscout.app.domain.ai.TextInferenceBackend
import cz.jobscout.app.domain.ai.cloud.AiCompletionResult
import cz.jobscout.app.domain.ai.cloud.AiProviderType
import cz.jobscout.app.domain.ai.cloud.CloudAiClient
import cz.jobscout.app.domain.ai.cloud.CloudAiProvider
import cz.jobscout.app.domain.ai.cloud.JvmAesGcmCipher
import cz.jobscout.app.domain.ai.cloud.KeyValueStore
import cz.jobscout.app.domain.ai.cloud.SecureApiKeyStore
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.KeyGenerator

class NativeCrashCircuitBreakerTest {

    @Test
    fun successfulNativeCallClearsSentinelAndNeverTrips() {
        val store = InMemoryNativeCrashStore()
        val breaker = NativeCrashCircuitBreaker(store, "litertlm-0.16.1")
        val key = breaker.modelKey("/data/gemma-4-E2B-it.litertlm")

        assertFalse(breaker.isTripped(key))
        breaker.beginNativeCall(key)
        breaker.endNativeCallSuccess()

        assertFalse(breaker.isTripped(key))
        assertNull(breaker.trippedReasonCz(key))
    }

    @Test
    fun unclosedInFlightSentinelSimulatesNativeCrashAndTripsBreakerOnNextLaunch() {
        val store = InMemoryNativeCrashStore()
        val firstRun = NativeCrashCircuitBreaker(store, "litertlm-0.16.1")
        val key = firstRun.modelKey("/data/gemma-4-E2B-it.litertlm")

        // Process enters native JNI and dies before endNativeCallSuccess()
        firstRun.beginNativeCall(key)

        // Next process launch instantiates a fresh breaker backed by the same persistent store
        val nextRun = NativeCrashCircuitBreaker(store, "litertlm-0.16.1")
        assertTrue(nextRun.isTripped(key))
        val reason = nextRun.trippedReasonCz(key)
        assertNotNull(reason)
        assertTrue(reason!!.contains("LiteRT-LM"))

        // Upgrading runtime version starts fresh without false-tripping
        val upgradedRun = NativeCrashCircuitBreaker(store, "litertlm-0.17.0")
        assertFalse(upgradedRun.isTripped(upgradedRun.modelKey("/data/gemma-4-E2B-it.litertlm")))

        // Explicit user reset re-enables the model
        nextRun.reset()
        assertFalse(nextRun.isTripped(key))
        assertNull(nextRun.trippedReasonCz(key))
    }

    @Test
    fun routerFallsBackCleanlyInAutoAndSurfacesCzechCrashNoteInLocalGemma() = runBlocking {
        val crashedGemma = object : TextInferenceBackend {
            override val engine = AiEngine.GEMMA_E2B
            override val modelId = "LiteRT-LM"
            override suspend fun isReady(): Boolean = false
            override fun disabledReasonCz(): String = NativeCrashCircuitBreaker.DEFAULT_CRASH_REASON_CZ
            override suspend fun complete(systemPrompt: String, userPrompt: String, maxTokens: Int): AiCompletionResult =
                AiCompletionResult.Failure(disabledReasonCz())
        }
        val noAiCore = object : TextInferenceBackend {
            override val engine = AiEngine.AICORE
            override val modelId = "Gemini Nano"
            override suspend fun isReady(): Boolean = false
            override suspend fun complete(systemPrompt: String, userPrompt: String, maxTokens: Int): AiCompletionResult =
                AiCompletionResult.Failure("unavailable")
        }
        val kv = object : KeyValueStore {
            val map = mutableMapOf<String, String>()
            override fun getString(key: String): String? = map[key]
            override fun putString(key: String, value: String) { map[key] = value }
            override fun remove(key: String) { map.remove(key) }
        }
        val kg = KeyGenerator.getInstance("AES").apply { init(256) }
        val keyStore = SecureApiKeyStore(kv, JvmAesGcmCipher(kg.generateKey()))
        keyStore.saveKey(CloudAiProvider.CLAUDE, "sk-ant-test-fallback-key-123456")

        var settings = AppSettings.defaults().copy(aiProviderType = AiProviderType.LOCAL_GEMMA)
        val router = AiInferenceRouter(
            settingsProvider = { settings },
            localGemma = crashedGemma,
            localAiCore = noAiCore,
            cloudClient = CloudAiClient(OkHttpClient()),
            apiKeyStore = keyStore
        )

        val localRes = router.resolveActiveEngine()
        assertFalse(localRes.ready)
        assertEquals(AiEngine.RULES, localRes.engine)
        assertTrue(localRes.statusNoteCz.contains("LiteRT-LM"))

        // In AUTO mode, tripped Gemma cleanly falls back to configured cloud provider
        settings = settings.copy(aiProviderType = AiProviderType.AUTO)
        val autoRes = router.resolveActiveEngine()
        assertTrue(autoRes.ready)
        assertEquals(AiEngine.CLAUDE, autoRes.engine)
    }

    @Test
    fun activeEngineLabelNeverDuplicatesGemmaModelName() {
        assertEquals(
            "Gemma 4 E2B (LiteRT-LM)",
            AiProvenance.activeEngineLabel(AiEngine.GEMMA_E2B, "Gemma 4 E2B (LiteRT-LM)")
        )
        assertEquals(
            "Gemma 4 E2B (LiteRT-LM)",
            AiProvenance.activeEngineLabel(AiEngine.GEMMA_E2B, "LiteRT-LM")
        )
        assertEquals(
            "Gemma 4 E2B (LiteRT-LM)",
            AiProvenance.activeEngineLabel(AiEngine.GEMMA_E2B, "")
        )
        assertEquals(
            "Claude (claude-sonnet-4-6)",
            AiProvenance.activeEngineLabel(AiEngine.CLAUDE, "claude-sonnet-4-6")
        )
    }
}
