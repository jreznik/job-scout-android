package cz.jobscout.app

import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.domain.ai.AiEngine
import cz.jobscout.app.domain.ai.AiInferenceRouter
import cz.jobscout.app.domain.ai.AiProvenance
import cz.jobscout.app.domain.ai.InMemoryNativeCrashStore
import cz.jobscout.app.domain.ai.LiteRtInitPolicy
import cz.jobscout.app.domain.ai.LiteRtPhase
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

    @Test
    fun signatureInvalidatesOnSdkUpgradeOrModelMetadataChange() {
        val store = InMemoryNativeCrashStore()
        val v16 = NativeCrashCircuitBreaker(store, "litertlm-0.16.1")
        val sig16 = v16.modelSignature("gemma-4-E2B-it.litertlm", 2_580_000_000L, 1_700_000_000_000L)

        // Native crash on 0.16.1
        v16.beginNativeCall(
            modelKey = sig16,
            phase = LiteRtPhase.ENGINE_INITIALIZE,
            backendLabel = "GPU (cache)",
            modelPath = "/data/user/0/cz.jobscout.app/files/models/gemma-4-E2B-it.litertlm",
            modelSizeBytes = 2_580_000_000L,
            modelLastModified = 1_700_000_000_000L
        )
        assertTrue(v16.isTripped(sig16))

        // Upgrading LiteRT-LM SDK to 0.21.0 must automatically invalidate stale 0.16.1 crash flag
        val v21 = NativeCrashCircuitBreaker(store, "litertlm-0.21.0")
        val sig21 = v21.modelSignature("gemma-4-E2B-it.litertlm", 2_580_000_000L, 1_700_000_000_000L)
        assertFalse(v21.isTripped(sig21))
        assertNull(v21.trippedReasonCz(sig21))

        // Crash on 0.21.0, then re-downloading model (different size or mtime) must invalidate
        v21.beginNativeCall(sig21, phase = LiteRtPhase.ENGINE_INITIALIZE, backendLabel = "GPU (cache)")
        assertTrue(v21.isTripped(sig21))
        val sig21RedownloadedSize = v21.modelSignature("gemma-4-E2B-it.litertlm", 2_590_000_000L, 1_700_000_000_000L)
        assertFalse(v21.isTripped(sig21RedownloadedSize))

        v21.tripManually(sig21RedownloadedSize, phase = LiteRtPhase.SEND_MESSAGE, backendLabel = "CPU (no-cache)")
        assertTrue(v21.isTripped(sig21RedownloadedSize))
        val sig21RedownloadedMtime = v21.modelSignature("gemma-4-E2B-it.litertlm", 2_590_000_000L, 1_700_000_099_000L)
        assertFalse(v21.isTripped(sig21RedownloadedMtime))
    }

    @Test
    fun diagnosticTracePersistsAcrossPhasesAndSurvivesSimulatedNativeCrashAndReset() {
        val store = InMemoryNativeCrashStore()
        val run1 = NativeCrashCircuitBreaker(store, "litertlm-0.21.0")
        val sig = run1.modelSignature("gemma-4-E2B-it.litertlm", 2_580_123_456L, 1_734_500_000_000L)

        run1.beginNativeCall(
            modelKey = sig,
            phase = LiteRtPhase.ENGINE_CREATE,
            backendLabel = "GPU (cache)",
            modelPath = "/data/models/gemma-4-E2B-it.litertlm",
            modelSizeBytes = 2_580_123_456L,
            modelLastModified = 1_734_500_000_000L,
            deviceInfo = "Google Pixel 8 | API 34 | ABI=[arm64-v8a] | RAM=2400/7600 MB"
        )
        run1.recordAttempt("Start GPU (cache) [cacheDir=litertlm-0.21.0]")
        run1.updatePhase(LiteRtPhase.ENGINE_INITIALIZE, "GPU (cache)")
        // Simulate sudden native SIGSEGV inside Engine.initialize() — endNativeCallSuccess() never runs

        // Next process launch inspects diagnostics
        val run2 = NativeCrashCircuitBreaker(store, "litertlm-0.21.0")
        assertTrue(run2.isTripped(sig))
        val diag = run2.snapshotDiagnostics()
        assertTrue(diag.breakerTripped)
        assertEquals("0.21.0", diag.sdkVersion)
        assertEquals(LiteRtPhase.ENGINE_INITIALIZE.id, diag.trippedPhase)
        assertEquals("GPU (cache)", diag.trippedBackend)
        assertTrue(diag.deviceInfo.contains("arm64-v8a"))
        assertTrue(diag.attemptLog.any { it.contains("Start GPU (cache)") })
        assertTrue(diag.attemptLog.any { it.contains("NATIVNÍ PÁD") })

        val display = diag.formatForDisplay()
        assertTrue(display.contains("LiteRT-LM SDK: 0.21.0"))
        assertTrue(display.contains("engine_initialize"))
        assertTrue(display.contains("GPU (cache)"))
        assertTrue(display.contains("Google Pixel 8"))

        // Resetting after a GPU crash clears the breaker AND records CPU-first preference
        run2.reset(sig)
        assertFalse(run2.isTripped(sig))
        assertTrue(run2.preferCpuFirst(sig))
        val afterReset = run2.snapshotDiagnostics()
        assertFalse(afterReset.breakerTripped)
        assertTrue(afterReset.attemptLog.any { it.contains("resetována") })
    }

    @Test
    fun appUpdateTimeChangeAutoResetsTrippedAndInFlightCrashGuard() {
        val store = InMemoryNativeCrashStore()
        val oldApk = NativeCrashCircuitBreaker(store, "litertlm-0.21.0", appUpdateTimeMs = 1_700_000_000_000L)
        val oldSig = oldApk.modelSignature("gemma-4-E2B-it.litertlm", 2_481_831_936L, 1_797_628_737_227L)

        // Simulate APK install killing an in-flight native send_message call
        oldApk.beginNativeCall(
            modelKey = oldSig,
            phase = LiteRtPhase.SEND_MESSAGE,
            backendLabel = "GPU (cache)"
        )
        assertTrue(oldApk.isTripped(oldSig))

        // After installing a newer APK, PackageInfo.lastUpdateTime changes -> crash guard auto-resets
        val newApk = NativeCrashCircuitBreaker(store, "litertlm-0.21.0", appUpdateTimeMs = 1_700_000_500_000L)
        val newSig = newApk.modelSignature("gemma-4-E2B-it.litertlm", 2_481_831_936L, 1_797_628_737_227L)
        assertFalse("New APK update timestamp must produce a fresh signature", oldSig == newSig)
        assertFalse("Installing a new APK must automatically clear the old crash guard", newApk.isTripped(newSig))
    }

    @Test
    fun chooseMaxNumTokensForAvailableRamMbScalesAcrossAllThreeTiers() {
        // Tier 1: < 3.0 GB (< 3072 MB) -> 2048
        assertEquals(2048, LiteRtInitPolicy.chooseMaxNumTokensForAvailableRamMb(1500L))
        assertEquals(2048, LiteRtInitPolicy.chooseMaxNumTokensForAvailableRamMb(3071L))
        // Tier 2: 3.0 GB .. 4.5 GB (3072..4607 MB) -> 2560
        assertEquals(2560, LiteRtInitPolicy.chooseMaxNumTokensForAvailableRamMb(3072L))
        assertEquals(2560, LiteRtInitPolicy.chooseMaxNumTokensForAvailableRamMb(3800L))
        assertEquals(2560, LiteRtInitPolicy.chooseMaxNumTokensForAvailableRamMb(4607L))
        // Tier 3: >= 4.5 GB (>= 4608 MB) -> 4096
        assertEquals(4096, LiteRtInitPolicy.chooseMaxNumTokensForAvailableRamMb(4608L))
        assertEquals(4096, LiteRtInitPolicy.chooseMaxNumTokensForAvailableRamMb(8192L))
        // Unknown RAM fallback -> 2560
        assertEquals(2560, LiteRtInitPolicy.chooseMaxNumTokensForAvailableRamMb(null))
    }
}
