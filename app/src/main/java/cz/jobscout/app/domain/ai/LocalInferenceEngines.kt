package cz.jobscout.app.domain.ai

import android.app.ActivityManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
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
import cz.jobscout.app.domain.security.SecretRedactor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
 * Lifecycle phase inside native LiteRT-LM execution, persisted synchronously before each step
 * so even an immediate SIGSEGV/SIGABRT/OOM kill leaves an exact diagnostic breadcrumb.
 */
enum class LiteRtPhase(val id: String, val labelCz: String) {
    IDLE("idle", "nečinný"),
    ENGINE_CREATE("engine_create", "vytvoření enginu (EngineConfig)"),
    ENGINE_INITIALIZE("engine_initialize", "inicializace enginu (Engine.initialize)"),
    CONVERSATION_CREATE("conversation_create", "vytvoření konverzace"),
    SEND_MESSAGE("send_message", "generování odpovědi (sendMessage)"),
    COMPLETED("completed", "dokončeno");

    companion object {
        fun fromId(id: String?): LiteRtPhase =
            entries.firstOrNull { it.id == id } ?: IDLE
    }
}

/**
 * Structured, redacted diagnostics for the local Gemma 4 / LiteRT-LM runtime.
 * Persisted across process kills so the user can inspect and copy exact failure details.
 */
data class LocalAiDiagnostics(
    val sdkVersion: String = NativeCrashCircuitBreaker.LITERTLM_SDK_VERSION,
    val modelFileName: String = "",
    val modelPath: String = "",
    val modelSizeBytes: Long = 0L,
    val modelLastModified: Long = 0L,
    val signature: String = "",
    val breakerTripped: Boolean = false,
    val trippedPhase: String = "",
    val trippedBackend: String = "",
    val trippedReasonCz: String = "",
    val lastPhase: String = LiteRtPhase.IDLE.id,
    val lastTimestampMs: Long = 0L,
    val activeBackend: String = "",
    val preferCpuFirst: Boolean = false,
    val attemptLog: List<String> = emptyList(),
    val lastError: String = "",
    val deviceInfo: String = ""
) {
    fun hasAnyDiagnosticData(): Boolean =
        breakerTripped || lastError.isNotBlank() || attemptLog.isNotEmpty() || lastTimestampMs > 0L

    fun formatForDisplay(): String = buildString {
        appendLine("LiteRT-LM SDK: $sdkVersion")
        if (modelFileName.isNotBlank()) {
            val sizeMb = if (modelSizeBytes > 0L) {
                String.format(Locale.US, "%.1f MB (%d B)", modelSizeBytes / (1024.0 * 1024.0), modelSizeBytes)
            } else {
                "0 B"
            }
            val mtimeStr = if (modelLastModified > 0L) formatEpoch(modelLastModified) else "neznámé"
            appendLine("Model: $modelFileName ($sizeMb, upraveno $mtimeStr)")
        } else {
            appendLine("Model: nenainstalován")
        }
        if (modelPath.isNotBlank()) {
            appendLine("Cesta: ${SecretRedactor.redact(modelPath)}")
        }
        if (signature.isNotBlank()) {
            appendLine("Podpis pojistky: ${SecretRedactor.redact(signature)}")
        }
        appendLine(
            "Stav pojistky: " + if (breakerTripped) {
                val where = buildList {
                    if (trippedPhase.isNotBlank()) add("fáze=$trippedPhase")
                    if (trippedBackend.isNotBlank()) add("backend=$trippedBackend")
                }.joinToString(", ")
                if (where.isNotBlank()) "AKTIVNÍ / POZASTAVENO ($where)" else "AKTIVNÍ / POZASTAVENO"
            } else {
                "OK (povoleno)"
            }
        )
        if (preferCpuFirst) {
            appendLine("Priorita backendu: CPU první (po předchozím GPU pádu)")
        }
        if (activeBackend.isNotBlank()) {
            appendLine("Poslední backend: $activeBackend")
        }
        val phaseObj = LiteRtPhase.fromId(lastPhase)
        val tsStr = if (lastTimestampMs > 0L) " (${formatEpoch(lastTimestampMs)})" else ""
        appendLine("Poslední fáze: ${phaseObj.id} — ${phaseObj.labelCz}$tsStr")
        if (deviceInfo.isNotBlank()) {
            appendLine("Zařízení: ${SecretRedactor.redact(deviceInfo)}")
        }
        if (attemptLog.isNotEmpty()) {
            appendLine("Pokusy inicializace / běhu:")
            attemptLog.takeLast(12).forEach { line ->
                appendLine("  • ${SecretRedactor.redact(line)}")
            }
        }
        if (lastError.isNotBlank()) {
            appendLine("Poslední chyba:")
            appendLine(SecretRedactor.redact(lastError))
        }
    }.trimEnd()

    companion object {
        private fun formatEpoch(epochMs: Long): String {
            return runCatching {
                SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(epochMs))
            }.getOrDefault(epochMs.toString())
        }
    }
}

/**
 * Provides runtime device & memory metadata for diagnostics (testable on JVM without Robolectric).
 */
interface DeviceDiagnosticsProvider {
    fun describeDevice(): String
    fun availableRamMb(): Long? = null
}

object JvmDeviceDiagnosticsProvider : DeviceDiagnosticsProvider {
    override fun describeDevice(): String {
        val rt = Runtime.getRuntime()
        val maxMb = rt.maxMemory() / (1024L * 1024L)
        val usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L)
        return "JVM | heap=${usedMb}/${maxMb} MB"
    }
}

class AndroidDeviceDiagnosticsProvider(private val context: Context) : DeviceDiagnosticsProvider {
    override fun availableRamMb(): Long? {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return null
        return runCatching {
            val memInfo = ActivityManager.MemoryInfo()
            am.getMemoryInfo(memInfo)
            memInfo.availMem / (1024L * 1024L)
        }.getOrNull()
    }

    override fun describeDevice(): String {
        val appCtx = context.applicationContext
        val am = runCatching {
            appCtx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        }.getOrNull()
        val memInfo = ActivityManager.MemoryInfo()
        val ramPart = if (am != null) {
            runCatching {
                am.getMemoryInfo(memInfo)
                val totalMb = memInfo.totalMem / (1024L * 1024L)
                val availMb = memInfo.availMem / (1024L * 1024L)
                val low = if (memInfo.lowMemory) " [lowMemory]" else ""
                "RAM=${availMb}/${totalMb} MB$low"
            }.getOrDefault("RAM=neznámá")
        } else {
            "RAM=neznámá"
        }
        val rt = Runtime.getRuntime()
        val maxHeapMb = rt.maxMemory() / (1024L * 1024L)
        val usedHeapMb = (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L)
        val abis = runCatching { Build.SUPPORTED_ABIS?.joinToString(",") ?: "" }.getOrDefault("")
        val model = runCatching { "${Build.MANUFACTURER} ${Build.MODEL}".trim() }.getOrDefault("Android")
        val api = runCatching { Build.VERSION.SDK_INT }.getOrDefault(0)
        return "$model | API $api | ABI=[$abis] | $ramPart | heap=${usedHeapMb}/${maxHeapMb} MB"
    }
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
 * inside LiteRT-LM.
 *
 * Key properties:
 * - Scoped to `sdkVersion|modelFileName|modelSizeBytes|modelLastModified`, so upgrading
 *   `litertlm-android` or re-downloading the model automatically invalidates stale crash flags.
 * - Persists phase-by-phase breadcrumbs synchronously before entering each native JNI call
 *   (`engine_create`, `engine_initialize`, `conversation_create`, `send_message`), so even
 *   after an uncatchable native crash the user can inspect the exact failing phase, backend,
 *   device RAM/ABI, and attempt log.
 * - If a native crash happened on GPU, resetting the guard records a CPU-first preference for
 *   that signature so the retry does not immediately re-trigger the same GPU driver crash.
 */
class NativeCrashCircuitBreaker(
    private val store: NativeCrashStore,
    val runtimeVersionTag: String = LITERTLM_VERSION_TAG,
    val sdkVersion: String = extractSdkVersion(runtimeVersionTag),
    val appUpdateTimeMs: Long = 0L
) {
    private val lock = Any()

    /** Legacy path-only key (retained for compatibility with existing callers/tests). */
    fun modelKey(modelPath: String): String = "$runtimeVersionTag:$modelPath"

    /**
     * Full crash-guard signature scoped to LiteRT-LM SDK version + optional APK install/update
     * timestamp + model file name + size + mtime.
     * Including [appUpdateTimeMs] automatically invalidates a stale crash guard when the user
     * installs a new APK over a running process (which can kill an in-flight native call).
     */
    fun modelSignature(
        modelFileName: String,
        modelSizeBytes: Long,
        modelLastModified: Long,
        appUpdateTimeMs: Long = this.appUpdateTimeMs
    ): String =
        if (appUpdateTimeMs > 0L) {
            "$sdkVersion|$appUpdateTimeMs|$modelFileName|$modelSizeBytes|$modelLastModified"
        } else {
            "$sdkVersion|$modelFileName|$modelSizeBytes|$modelLastModified"
        }

    fun modelSignature(modelFile: File): String =
        modelSignature(modelFile.name, modelFile.length(), modelFile.lastModified(), appUpdateTimeMs)

    private fun promoteInFlightLocked(currentSignature: String?) {
        val inFlight = store.getString(KEY_IN_FLIGHT)
        if (!inFlight.isNullOrBlank()) {
            val phase = store.getString(KEY_IN_FLIGHT_PHASE).orEmpty()
            val backend = store.getString(KEY_IN_FLIGHT_BACKEND).orEmpty()
            clearInFlightLocked()

            if (currentSignature != null && inFlight != currentSignature) {
                // Stale in-flight marker from an older SDK version or older model file: discard.
                return
            }

            store.putStringSync(KEY_TRIPPED_MODEL, inFlight)
            store.putStringSync(KEY_TRIPPED_PHASE, phase.ifBlank { null })
            store.putStringSync(KEY_TRIPPED_BACKEND, backend.ifBlank { null })

            val phaseNote = buildString {
                if (phase.isNotBlank()) append("fáze: $phase")
                if (backend.isNotBlank()) {
                    if (isNotEmpty()) append(", ")
                    append("backend: $backend")
                }
            }
            val reason = if (phaseNote.isNotBlank()) {
                "$DEFAULT_CRASH_REASON_CZ ($phaseNote)"
            } else {
                DEFAULT_CRASH_REASON_CZ
            }
            store.putStringSync(KEY_TRIPPED_REASON, reason)
            appendAttemptLocked(
                "NATIVNÍ PÁD (SIGSEGV/SIGABRT/OOM) " +
                    if (phaseNote.isNotBlank()) "[$phaseNote]" else "[neznámá fáze]"
            )
            store.putStringSync(
                KEY_DIAG_LAST_ERROR,
                SecretRedactor.redact(
                    "Proces byl ukončen uvnitř nativní knihovny LiteRT-LM ($sdkVersion)" +
                        if (phaseNote.isNotBlank()) " ($phaseNote)." else "."
                )
            )
        }
    }

    private fun invalidateStaleTripIfNeededLocked(currentSignature: String?) {
        if (currentSignature == null) return
        val tripped = store.getString(KEY_TRIPPED_MODEL) ?: return
        if (tripped != currentSignature) {
            store.putStringSync(KEY_TRIPPED_MODEL, null)
            store.putStringSync(KEY_TRIPPED_REASON, null)
            store.putStringSync(KEY_TRIPPED_PHASE, null)
            store.putStringSync(KEY_TRIPPED_BACKEND, null)
            val preferCpuSig = store.getString(KEY_PREFER_CPU_SIG)
            if (preferCpuSig != null && preferCpuSig != currentSignature) {
                store.putStringSync(KEY_PREFER_CPU_SIG, null)
            }
        }
    }

    private fun clearInFlightLocked() {
        store.putStringSync(KEY_IN_FLIGHT, null)
        store.putStringSync(KEY_IN_FLIGHT_PHASE, null)
        store.putStringSync(KEY_IN_FLIGHT_BACKEND, null)
        store.putStringSync(KEY_IN_FLIGHT_STARTED_AT, null)
    }

    /**
     * Checks whether a previous process crashed natively while running [modelKey].
     * If so, promotes the unclosed in-flight sentinel to a tripped breaker state.
     * Automatically clears stale tripped flags from older SDK versions or older model files.
     */
    fun checkAndTripIfPreviousCrash(modelKey: String): Boolean = synchronized(lock) {
        promoteInFlightLocked(modelKey)
        invalidateStaleTripIfNeededLocked(modelKey)
        store.getString(KEY_TRIPPED_MODEL) == modelKey
    }

    fun isTripped(modelKey: String): Boolean = checkAndTripIfPreviousCrash(modelKey)

    fun trippedReasonCz(modelKey: String? = null): String? = synchronized(lock) {
        promoteInFlightLocked(modelKey)
        invalidateStaleTripIfNeededLocked(modelKey)
        val tripped = store.getString(KEY_TRIPPED_MODEL) ?: return null
        if (modelKey != null && tripped != modelKey) return null
        store.getString(KEY_TRIPPED_REASON) ?: DEFAULT_CRASH_REASON_CZ
    }

    fun preferCpuFirst(signature: String): Boolean = synchronized(lock) {
        store.getString(KEY_PREFER_CPU_SIG) == signature
    }

    fun beginNativeCall(
        modelKey: String,
        phase: LiteRtPhase = LiteRtPhase.ENGINE_CREATE,
        backendLabel: String = "",
        modelPath: String = "",
        modelSizeBytes: Long = 0L,
        modelLastModified: Long = 0L,
        deviceInfo: String = "",
        nowMs: Long = System.currentTimeMillis()
    ) = synchronized(lock) {
        store.putStringSync(KEY_DIAG_SDK_VERSION, sdkVersion)
        if (modelPath.isNotBlank()) {
            store.putStringSync(KEY_DIAG_MODEL_PATH, SecretRedactor.redact(modelPath))
            store.putStringSync(KEY_DIAG_MODEL_NAME, File(modelPath).name)
        }
        if (modelSizeBytes > 0L) store.putStringSync(KEY_DIAG_MODEL_SIZE, modelSizeBytes.toString())
        if (modelLastModified > 0L) store.putStringSync(KEY_DIAG_MODEL_MTIME, modelLastModified.toString())
        if (deviceInfo.isNotBlank()) store.putStringSync(KEY_DIAG_DEVICE_INFO, SecretRedactor.redact(deviceInfo))
        store.putStringSync(KEY_DIAG_ATTEMPT_LOG, "")
        store.putStringSync(KEY_DIAG_LAST_ERROR, null)
        store.putStringSync(KEY_DIAG_LAST_PHASE, phase.id)
        store.putStringSync(KEY_DIAG_LAST_TS, nowMs.toString())
        store.putStringSync(KEY_IN_FLIGHT, modelKey)
        store.putStringSync(KEY_IN_FLIGHT_PHASE, phase.id)
        store.putStringSync(KEY_IN_FLIGHT_BACKEND, backendLabel.ifBlank { null })
        store.putStringSync(KEY_IN_FLIGHT_STARTED_AT, nowMs.toString())
    }

    fun updatePhase(
        phase: LiteRtPhase,
        backendLabel: String = "",
        nowMs: Long = System.currentTimeMillis()
    ) = synchronized(lock) {
        store.putStringSync(KEY_IN_FLIGHT_PHASE, phase.id)
        if (backendLabel.isNotBlank()) {
            store.putStringSync(KEY_IN_FLIGHT_BACKEND, backendLabel)
            store.putStringSync(KEY_DIAG_ACTIVE_BACKEND, backendLabel)
        }
        store.putStringSync(KEY_DIAG_LAST_PHASE, phase.id)
        store.putStringSync(KEY_DIAG_LAST_TS, nowMs.toString())
    }

    fun recordAttempt(entry: String) = synchronized(lock) {
        appendAttemptLocked(entry)
    }

    fun recordSuccess(backendLabel: String, latencyMs: Long, nowMs: Long = System.currentTimeMillis()) = synchronized(lock) {
        store.putStringSync(KEY_DIAG_ACTIVE_BACKEND, backendLabel)
        store.putStringSync(KEY_DIAG_LAST_PHASE, LiteRtPhase.COMPLETED.id)
        store.putStringSync(KEY_DIAG_LAST_TS, nowMs.toString())
        store.putStringSync(KEY_DIAG_LAST_ERROR, null)
        appendAttemptLocked("OK ($backendLabel, ${latencyMs} ms)")
    }

    fun recordFailure(
        phase: LiteRtPhase,
        backendLabel: String,
        error: Throwable,
        nowMs: Long = System.currentTimeMillis()
    ) = synchronized(lock) {
        store.putStringSync(KEY_DIAG_LAST_PHASE, phase.id)
        store.putStringSync(KEY_DIAG_LAST_TS, nowMs.toString())
        val formatted = formatThrowableDetail(error)
        store.putStringSync(KEY_DIAG_LAST_ERROR, formatted)
        val where = if (backendLabel.isNotBlank()) "${phase.id} / $backendLabel" else phase.id
        appendAttemptLocked("CHYBA [$where]: ${error::class.java.simpleName}: ${LiteRtInitPolicy.sanitizeErrorBody(error.message)}")
    }

    fun endNativeCallSuccess() = synchronized(lock) {
        clearInFlightLocked()
    }

    fun tripManually(
        modelKey: String,
        reasonCz: String = DEFAULT_CRASH_REASON_CZ,
        phase: LiteRtPhase? = null,
        backendLabel: String = ""
    ) = synchronized(lock) {
        val prevPhase = phase?.id ?: store.getString(KEY_IN_FLIGHT_PHASE).orEmpty()
        val prevBackend = backendLabel.ifBlank { store.getString(KEY_IN_FLIGHT_BACKEND).orEmpty() }
        clearInFlightLocked()
        store.putStringSync(KEY_TRIPPED_MODEL, modelKey)
        store.putStringSync(KEY_TRIPPED_REASON, reasonCz)
        store.putStringSync(KEY_TRIPPED_PHASE, prevPhase.ifBlank { null })
        store.putStringSync(KEY_TRIPPED_BACKEND, prevBackend.ifBlank { null })
    }

    /**
     * Clears the crash-guard for the current signature so the user can retry without reinstalling.
     * If the previous crash happened on GPU, marks CPU-first for that signature so the retry
     * avoids immediately hitting the same GPU driver crash.
     */
    fun reset(currentSignature: String? = null) = synchronized(lock) {
        val trippedSig = store.getString(KEY_TRIPPED_MODEL) ?: currentSignature
        val trippedBackend = store.getString(KEY_TRIPPED_BACKEND).orEmpty()
        if (trippedSig != null && trippedBackend.startsWith("GPU", ignoreCase = true)) {
            store.putStringSync(KEY_PREFER_CPU_SIG, trippedSig)
            appendAttemptLocked("Pojistka resetována uživatelem — další pokus zkusí nejprve CPU.")
        } else {
            appendAttemptLocked("Pojistka resetována uživatelem.")
        }
        clearInFlightLocked()
        store.putStringSync(KEY_TRIPPED_MODEL, null)
        store.putStringSync(KEY_TRIPPED_REASON, null)
        store.putStringSync(KEY_TRIPPED_PHASE, null)
        store.putStringSync(KEY_TRIPPED_BACKEND, null)
    }

    fun snapshotDiagnostics(
        modelFile: File? = null,
        deviceInfoFallback: String = ""
    ): LocalAiDiagnostics = synchronized(lock) {
        val sig = modelFile?.let { modelSignature(it) }
        promoteInFlightLocked(sig)
        invalidateStaleTripIfNeededLocked(sig)

        val trippedModel = store.getString(KEY_TRIPPED_MODEL)
        val isTrippedNow = trippedModel != null && (sig == null || trippedModel == sig)
        val attemptRaw = store.getString(KEY_DIAG_ATTEMPT_LOG).orEmpty()
        val attempts = attemptRaw.lines().map { it.trim() }.filter { it.isNotBlank() }

        val resolvedPath = modelFile?.absolutePath ?: store.getString(KEY_DIAG_MODEL_PATH).orEmpty()
        val resolvedName = modelFile?.name ?: store.getString(KEY_DIAG_MODEL_NAME).orEmpty()
        val resolvedSize = modelFile?.length() ?: (store.getString(KEY_DIAG_MODEL_SIZE)?.toLongOrNull() ?: 0L)
        val resolvedMtime = modelFile?.lastModified() ?: (store.getString(KEY_DIAG_MODEL_MTIME)?.toLongOrNull() ?: 0L)
        val storedDevice = store.getString(KEY_DIAG_DEVICE_INFO).orEmpty()

        LocalAiDiagnostics(
            sdkVersion = store.getString(KEY_DIAG_SDK_VERSION) ?: sdkVersion,
            modelFileName = resolvedName,
            modelPath = resolvedPath,
            modelSizeBytes = resolvedSize,
            modelLastModified = resolvedMtime,
            signature = sig ?: trippedModel.orEmpty(),
            breakerTripped = isTrippedNow,
            trippedPhase = if (isTrippedNow) store.getString(KEY_TRIPPED_PHASE).orEmpty() else "",
            trippedBackend = if (isTrippedNow) store.getString(KEY_TRIPPED_BACKEND).orEmpty() else "",
            trippedReasonCz = if (isTrippedNow) store.getString(KEY_TRIPPED_REASON) ?: DEFAULT_CRASH_REASON_CZ else "",
            lastPhase = store.getString(KEY_DIAG_LAST_PHASE) ?: LiteRtPhase.IDLE.id,
            lastTimestampMs = store.getString(KEY_DIAG_LAST_TS)?.toLongOrNull() ?: 0L,
            activeBackend = store.getString(KEY_DIAG_ACTIVE_BACKEND).orEmpty(),
            preferCpuFirst = sig != null && store.getString(KEY_PREFER_CPU_SIG) == sig,
            attemptLog = attempts,
            lastError = store.getString(KEY_DIAG_LAST_ERROR).orEmpty(),
            deviceInfo = storedDevice.ifBlank { deviceInfoFallback }
        )
    }

    private fun appendAttemptLocked(line: String) {
        val clean = SecretRedactor.redact(line).replace(Regex("[\r\n]+"), " ").trim()
        if (clean.isBlank()) return
        val existing = store.getString(KEY_DIAG_ATTEMPT_LOG).orEmpty()
            .lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }
        val updated = (existing + clean).takeLast(MAX_ATTEMPT_LOG_LINES).joinToString("\n")
        store.putStringSync(KEY_DIAG_ATTEMPT_LOG, updated)
    }

    private fun formatThrowableDetail(error: Throwable): String {
        val sb = StringBuilder()
        sb.append(error::class.java.name)
        val msg = error.message?.takeIf { it.isNotBlank() }
        if (msg != null) sb.append(": ").append(msg)
        val cause = error.cause
        if (cause != null && cause !== error) {
            sb.append("\nCause: ").append(cause::class.java.name)
            cause.message?.takeIf { it.isNotBlank() }?.let { sb.append(": ").append(it) }
        }
        val frames = error.stackTrace.take(5)
        if (frames.isNotEmpty()) {
            sb.append("\nStack:")
            frames.forEach { f ->
                sb.append("\n  at ").append(f.className).append(".").append(f.methodName)
                    .append("(").append(f.fileName ?: "?").append(":").append(f.lineNumber).append(")")
            }
        }
        return SecretRedactor.redact(sb.toString()).take(1400)
    }

    companion object {
        const val LITERTLM_SDK_VERSION = "0.21.0"
        const val LITERTLM_VERSION_TAG = "litertlm-$LITERTLM_SDK_VERSION"

        private const val KEY_IN_FLIGHT = "native_in_flight_model"
        private const val KEY_IN_FLIGHT_PHASE = "native_in_flight_phase"
        private const val KEY_IN_FLIGHT_BACKEND = "native_in_flight_backend"
        private const val KEY_IN_FLIGHT_STARTED_AT = "native_in_flight_started_at"
        private const val KEY_TRIPPED_MODEL = "native_tripped_model"
        private const val KEY_TRIPPED_REASON = "native_tripped_reason"
        private const val KEY_TRIPPED_PHASE = "native_tripped_phase"
        private const val KEY_TRIPPED_BACKEND = "native_tripped_backend"
        private const val KEY_PREFER_CPU_SIG = "native_prefer_cpu_sig"

        private const val KEY_DIAG_SDK_VERSION = "diag_sdk_version"
        private const val KEY_DIAG_MODEL_PATH = "diag_model_path"
        private const val KEY_DIAG_MODEL_NAME = "diag_model_name"
        private const val KEY_DIAG_MODEL_SIZE = "diag_model_size"
        private const val KEY_DIAG_MODEL_MTIME = "diag_model_mtime"
        private const val KEY_DIAG_LAST_PHASE = "diag_last_phase"
        private const val KEY_DIAG_LAST_TS = "diag_last_ts"
        private const val KEY_DIAG_ACTIVE_BACKEND = "diag_active_backend"
        private const val KEY_DIAG_ATTEMPT_LOG = "diag_attempt_log"
        private const val KEY_DIAG_LAST_ERROR = "diag_last_error"
        private const val KEY_DIAG_DEVICE_INFO = "diag_device_info"

        private const val MAX_ATTEMPT_LOG_LINES = 16

        const val DEFAULT_CRASH_REASON_CZ =
            "Lokální běh modelu Gemma 4 minule způsobil pád nativní knihovny LiteRT-LM (nedostatek RAM nebo nekompatibilita zařízení). Lokální model byl bezpečně pozastaven a aplikace běží dál přes pravidla / cloudové AI."

        fun extractSdkVersion(runtimeVersionTag: String): String =
            runtimeVersionTag.removePrefix("litertlm-").ifBlank { LITERTLM_SDK_VERSION }
    }
}

enum class LiteRtBackendKind(val label: String) {
    GPU("GPU"),
    CPU("CPU")
}

data class LiteRtInitAttempt(
    val backend: LiteRtBackendKind,
    val useCacheDir: Boolean,
    val wipeCacheBeforeAttempt: Boolean
) {
    val label: String
        get() = "${backend.label} (${if (useCacheDir) "cache" else "no-cache"})"
}

/**
 * Pure, testable planner and diagnostic formatter for LiteRT-LM engine initialization:
 * - Isolates XNNPACK / GPU shader caches per SDK version so stale files from older LiteRT-LM
 *   releases never poison engine creation.
 * - Follows Google AI Edge Gallery's Gemma 4 recommendation (GPU primary for lower RAM & faster
 *   TTFT, automatic fallback to CPU for devices with incompatible OpenCL/OpenGL drivers).
 * - If initialization fails with a cache directory, wipes the versioned cache subdir and retries
 *   with `cacheDir = null` before falling back to the secondary backend.
 */
object LiteRtInitPolicy {
    const val MAX_ERROR_CHARS = 420

    /**
     * Dynamically picks the LiteRT-LM KV-cache / context window size based on currently
     * available device RAM to avoid GPU/native OOM kills on constrained devices:
     * - < 3.0 GB free (< 3072 MB): 2048 tokens
     * - 3.0 GB .. 4.5 GB free (3072..4607 MB): 2560 tokens
     * - >= 4.5 GB free (>= 4608 MB): 4096 tokens
     */
    fun chooseMaxNumTokensForAvailableRamMb(availableRamMb: Long?): Int = when {
        availableRamMb == null -> 2560
        availableRamMb < 3072L -> 2048
        availableRamMb < 4608L -> 2560
        else -> 4096
    }

    fun versionedCacheDir(baseCacheDir: File, runtimeVersionTag: String): File {
        val safeTag = runtimeVersionTag.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return File(baseCacheDir, safeTag)
    }

    fun buildAttemptPlan(primary: LiteRtBackendKind = LiteRtBackendKind.GPU): List<LiteRtInitAttempt> {
        val secondary = if (primary == LiteRtBackendKind.GPU) LiteRtBackendKind.CPU else LiteRtBackendKind.GPU
        return listOf(
            LiteRtInitAttempt(backend = primary, useCacheDir = true, wipeCacheBeforeAttempt = false),
            LiteRtInitAttempt(backend = primary, useCacheDir = false, wipeCacheBeforeAttempt = true),
            LiteRtInitAttempt(backend = secondary, useCacheDir = true, wipeCacheBeforeAttempt = false),
            LiteRtInitAttempt(backend = secondary, useCacheDir = false, wipeCacheBeforeAttempt = true)
        )
    }

    fun <T> initializeWithFallback(
        plan: List<LiteRtInitAttempt>,
        versionedCacheDir: File,
        wipeDir: (File) -> Unit = { dir -> runCatching { dir.deleteRecursively() } },
        prepareDir: (File) -> Unit = { dir -> if (!dir.exists()) dir.mkdirs() },
        onAttemptStart: (LiteRtInitAttempt, File?) -> Unit = { _, _ -> },
        onAttemptResult: (LiteRtInitAttempt, File?, Long, Throwable?) -> Unit = { _, _, _, _ -> },
        createAndInit: (LiteRtInitAttempt, File?) -> T
    ): Pair<LiteRtInitAttempt, T> {
        val errors = mutableListOf<String>()
        var lastError: Throwable? = null

        for (attempt in plan) {
            if (attempt.wipeCacheBeforeAttempt) {
                wipeDir(versionedCacheDir)
            }
            val cacheDirToUse = if (attempt.useCacheDir) {
                prepareDir(versionedCacheDir)
                versionedCacheDir
            } else {
                null
            }
            val attemptStart = System.currentTimeMillis()
            onAttemptStart(attempt, cacheDirToUse)
            try {
                val created = createAndInit(attempt, cacheDirToUse)
                val durationMs = (System.currentTimeMillis() - attemptStart).coerceAtLeast(1L)
                onAttemptResult(attempt, cacheDirToUse, durationMs, null)
                return attempt to created
            } catch (e: CancellationException) {
                throw e
            } catch (e: OutOfMemoryError) {
                val durationMs = (System.currentTimeMillis() - attemptStart).coerceAtLeast(1L)
                onAttemptResult(attempt, cacheDirToUse, durationMs, e)
                throw e
            } catch (e: UnsatisfiedLinkError) {
                val durationMs = (System.currentTimeMillis() - attemptStart).coerceAtLeast(1L)
                onAttemptResult(attempt, cacheDirToUse, durationMs, e)
                throw e
            } catch (e: Throwable) {
                val durationMs = (System.currentTimeMillis() - attemptStart).coerceAtLeast(1L)
                onAttemptResult(attempt, cacheDirToUse, durationMs, e)
                lastError = e
                val mode = if (attempt.useCacheDir) "cache" else "no-cache"
                val msg = sanitizeErrorBody(e.message)
                val summary = "${attempt.backend.label}($mode): $msg"
                if (errors.none { it == summary }) {
                    errors += summary
                }
            }
        }

        val combined = if (errors.isNotEmpty()) {
            errors.joinToString(" | ")
        } else {
            sanitizeErrorBody(lastError?.message)
        }
        throw IllegalStateException(combined, lastError)
    }

    fun formatFailureMessage(prefix: String, error: Throwable, maxChars: Int = MAX_ERROR_CHARS): String {
        val raw = error.message?.takeIf { it.isNotBlank() } ?: error::class.java.simpleName
        val cleaned = sanitizeErrorBody(raw)
        val clipped = if (cleaned.length > maxChars) cleaned.take(maxChars - 1) + "…" else cleaned
        return prefix + clipped
    }

    fun sanitizeErrorBody(raw: String?): String {
        val redacted = SecretRedactor.redact(raw.orEmpty())
            .replace(Regex("[\r\n\t]+"), " ")
            .replace(Regex(" {2,}"), " ")
            .trim()
        return redacted.ifBlank { "neznámá chyba" }
    }
}

/**
 * Real on-device Gemma 4 inference via Google's LiteRT-LM Android SDK 0.21.0 (Apache-2.0).
 * Loads the downloaded .litertlm model file from [GemmaModelManager] lazily, caches a single
 * synchronized [Engine] behind a Mutex + native lock, uses version-isolated cache directories
 * with automatic GPU <-> CPU and cache-wipe fallback, and guards every native JNI call with
 * [NativeCrashCircuitBreaker] so a native SIGABRT/SIGSEGV can never cause a crash loop.
 */
class LiteRtLmInferenceEngine(
    private val gemmaModelManager: GemmaModelManager,
    private val cacheDir: File,
    val crashBreaker: NativeCrashCircuitBreaker = NativeCrashCircuitBreaker(InMemoryNativeCrashStore()),
    private val deviceDiagnosticsProvider: DeviceDiagnosticsProvider = JvmDeviceDiagnosticsProvider
) : TextInferenceBackend {
    private val mutex = Mutex()
    private val engineLock = Any()
    private var loadedModelSignature: String? = null
    private var loadedVariant: GemmaModelVariant = GemmaModelVariant.NONE
    private var loadedBackendKind: LiteRtBackendKind? = null
    private var loadedMaxNumTokens: Int = 2560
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
        return crashBreaker.trippedReasonCz(crashBreaker.modelSignature(f))
    }

    fun getDiagnostics(): LocalAiDiagnostics {
        val info = gemmaModelManager.inspectInstalled()
        val deviceDesc = runCatching { deviceDiagnosticsProvider.describeDevice() }.getOrDefault("")
        return crashBreaker.snapshotDiagnostics(modelFile = info.file, deviceInfoFallback = deviceDesc)
    }

    fun resetCrashBreaker() {
        val f = gemmaModelManager.inspectInstalled().file
        val sig = f?.let { crashBreaker.modelSignature(it) }
        releaseEngineSafe()
        loadedBackendKind = null
        crashBreaker.reset(sig)
    }

    override suspend fun isReady(): Boolean = withContext(Dispatchers.IO) {
        val info = gemmaModelManager.inspectInstalled()
        val f = info.file
        if (info.variant == GemmaModelVariant.NONE || f == null || !f.exists() || f.length() <= 1_000_000L) {
            return@withContext false
        }
        val sig = crashBreaker.modelSignature(f)
        !crashBreaker.isTripped(sig)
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
        val modelSig = crashBreaker.modelSignature(modelFile)
        if (crashBreaker.isTripped(modelSig)) {
            return@withContext AiCompletionResult.Failure(
                crashBreaker.trippedReasonCz(modelSig) ?: NativeCrashCircuitBreaker.DEFAULT_CRASH_REASON_CZ
            )
        }
        val activeAiEngine = if (info.variant == GemmaModelVariant.E4B) AiEngine.GEMMA_E4B else AiEngine.GEMMA_E2B
        val start = System.currentTimeMillis()
        val deviceInfo = runCatching { deviceDiagnosticsProvider.describeDevice() }.getOrDefault("")

        var currentPhase = LiteRtPhase.ENGINE_CREATE
        var currentBackendLabel = ""

        mutex.withLock {
            try {
                withTimeout(60_000L) {
                    crashBreaker.beginNativeCall(
                        modelKey = modelSig,
                        phase = LiteRtPhase.ENGINE_CREATE,
                        backendLabel = loadedBackendKind?.label.orEmpty(),
                        modelPath = modelFile.absolutePath,
                        modelSizeBytes = modelFile.length(),
                        modelLastModified = modelFile.lastModified(),
                        deviceInfo = deviceInfo
                    )
                    try {
                        val replyText = synchronized(engineLock) {
                            val eng = ensureEngineLocked(
                                modelFile = modelFile,
                                modelSig = modelSig,
                                variant = info.variant,
                                onPhase = { phase, backend ->
                                    currentPhase = phase
                                    currentBackendLabel = backend
                                    crashBreaker.updatePhase(phase, backend)
                                }
                            )
                            currentBackendLabel = loadedBackendKind?.label ?: currentBackendLabel
                            currentPhase = LiteRtPhase.CONVERSATION_CREATE
                            crashBreaker.updatePhase(LiteRtPhase.CONVERSATION_CREATE, currentBackendLabel)

                            val sysContents = if (systemPrompt.isNotBlank()) Contents.of(systemPrompt) else null
                            val convConfig = ConversationConfig(
                                systemInstruction = sysContents,
                                samplerConfig = SamplerConfig(
                                    topK = 40,
                                    topP = 0.95,
                                    temperature = 0.2
                                ),
                                maxOutputToken = minOf(maxTokens, loadedMaxNumTokens / 2).coerceIn(64, 1024),
                                thinkingConfig = ThinkingConfig(enableThinking = false)
                            )
                            eng.createConversation(convConfig).use { conversation ->
                                currentPhase = LiteRtPhase.SEND_MESSAGE
                                crashBreaker.updatePhase(LiteRtPhase.SEND_MESSAGE, currentBackendLabel)
                                val reply = conversation.sendMessage(Message.user(userPrompt))
                                extractMessageText(reply).trim()
                            }
                        }
                        val latencyMs = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                        if (replyText.isBlank()) {
                            crashBreaker.recordAttempt("Prázdná odpověď (${latencyMs} ms, $currentBackendLabel)")
                            AiCompletionResult.Failure("Model Gemma 4 vrátil prázdnou odpověď.")
                        } else {
                            crashBreaker.recordSuccess(currentBackendLabel.ifBlank { "LiteRT-LM" }, latencyMs)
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
                crashBreaker.recordFailure(currentPhase, currentBackendLabel, e)
                throw e
            } catch (e: OutOfMemoryError) {
                releaseEngineSafe()
                crashBreaker.recordFailure(currentPhase, currentBackendLabel, e)
                crashBreaker.tripManually(
                    modelKey = modelSig,
                    reasonCz = "Nedostatek paměti RAM pro lokální běh " + info.variant.displayName + ". Lokální model byl bezpečně pozastaven.",
                    phase = currentPhase,
                    backendLabel = currentBackendLabel
                )
                AiCompletionResult.Failure("Nedostatek paměti RAM pro běh modelu " + info.variant.displayName + ".")
            } catch (e: UnsatisfiedLinkError) {
                releaseEngineSafe()
                crashBreaker.recordFailure(currentPhase, currentBackendLabel, e)
                crashBreaker.tripManually(
                    modelKey = modelSig,
                    reasonCz = "Nativní knihovna LiteRT-LM není na tomto zařízení podporována. Aplikace běží dál přes pravidla / cloudové AI.",
                    phase = currentPhase,
                    backendLabel = currentBackendLabel
                )
                AiCompletionResult.Failure("Nativní knihovna LiteRT-LM není na tomto zařízení podporována.")
            } catch (e: Throwable) {
                crashBreaker.recordFailure(currentPhase, currentBackendLabel, e)
                AiCompletionResult.Failure(
                    LiteRtInitPolicy.formatFailureMessage("Lokální model Gemma 4 selhal: ", e)
                )
            }
        }
    }

    private fun ensureEngineLocked(
        modelFile: File,
        modelSig: String,
        variant: GemmaModelVariant,
        onPhase: (LiteRtPhase, String) -> Unit
    ): Engine {
        val current = cachedEngine
        if (current != null && loadedModelSignature == modelSig && current.isInitialized()) {
            return current
        }
        releaseEngineLocked()

        val versionedDir = LiteRtInitPolicy.versionedCacheDir(cacheDir, crashBreaker.runtimeVersionTag)
        val preferredPrimary = when {
            loadedBackendKind != null -> loadedBackendKind!!
            crashBreaker.preferCpuFirst(modelSig) -> LiteRtBackendKind.CPU
            else -> LiteRtBackendKind.GPU
        }
        val plan = LiteRtInitPolicy.buildAttemptPlan(primary = preferredPrimary)
        val availRamMb = runCatching { deviceDiagnosticsProvider.availableRamMb() }.getOrNull()
        val chosenMaxNumTokens = LiteRtInitPolicy.chooseMaxNumTokensForAvailableRamMb(availRamMb)

        val (winningAttempt, eng) = LiteRtInitPolicy.initializeWithFallback(
            plan = plan,
            versionedCacheDir = versionedDir,
            onAttemptStart = { attempt, dir ->
                val cacheNote = dir?.name ?: "null"
                onPhase(LiteRtPhase.ENGINE_CREATE, attempt.label)
                crashBreaker.recordAttempt("Start ${attempt.label} [cacheDir=$cacheNote, maxTokens=$chosenMaxNumTokens]")
            },
            onAttemptResult = { attempt, _, durationMs, err ->
                if (err == null) {
                    crashBreaker.recordAttempt("Init OK ${attempt.label} (${durationMs} ms)")
                } else {
                    crashBreaker.recordAttempt(
                        "Init FAIL ${attempt.label} (${durationMs} ms): ${err::class.java.simpleName}: ${LiteRtInitPolicy.sanitizeErrorBody(err.message)}"
                    )
                }
            }
        ) { attempt, dir ->
            val backend = when (attempt.backend) {
                LiteRtBackendKind.GPU -> Backend.GPU()
                LiteRtBackendKind.CPU -> Backend.CPU()
            }
            val config = EngineConfig(
                modelPath = modelFile.absolutePath,
                backend = backend,
                maxNumTokens = chosenMaxNumTokens,
                cacheDir = dir?.absolutePath
            )
            val candidate = Engine(config)
            try {
                onPhase(LiteRtPhase.ENGINE_INITIALIZE, attempt.label)
                candidate.initialize()
                candidate
            } catch (t: Throwable) {
                runCatching { candidate.close() }
                throw t
            }
        }

        cachedEngine = eng
        loadedModelSignature = modelSig
        loadedVariant = variant
        loadedBackendKind = winningAttempt.backend
        loadedMaxNumTokens = chosenMaxNumTokens
        return eng
    }

    private fun releaseEngineLocked() {
        runCatching { cachedEngine?.close() }
        cachedEngine = null
        loadedModelSignature = null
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
            AiCompletionResult.Failure(
                LiteRtInitPolicy.formatFailureMessage("AICore selhal: ", e)
            )
        }
    }
}
