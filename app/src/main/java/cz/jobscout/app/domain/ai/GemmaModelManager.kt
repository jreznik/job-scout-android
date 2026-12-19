package cz.jobscout.app.domain.ai

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.StatFs
import android.os.storage.StorageManager
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import cz.jobscout.app.data.model.AiCoreStatus
import cz.jobscout.app.data.model.GemmaModelVariant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class StorageCheckResult(
    val sufficient: Boolean,
    val availableBytes: Long,
    val requiredBytes: Long
) {
    val missingBytes: Long get() = (requiredBytes - availableBytes).coerceAtLeast(0L)
}

data class InstalledModelInfo(
    val variant: GemmaModelVariant,
    val file: File?,
    val diskSizeBytes: Long,
    val partFileBytes: Long,
    val backendLabel: String,
    val installedVariants: Set<GemmaModelVariant> = emptySet(),
    val partVariants: Set<GemmaModelVariant> = emptySet()
) {
    fun isInstalled(target: GemmaModelVariant): Boolean =
        target != GemmaModelVariant.NONE && (target in installedVariants || variant == target)

    fun hasPartialDownload(target: GemmaModelVariant): Boolean =
        target != GemmaModelVariant.NONE && target in partVariants
}

data class ModelDownloadProgress(
    val variant: GemmaModelVariant,
    val state: String, // IDLE, RUNNING, PAUSED, SUCCEEDED, FAILED
    val downloadedBytes: Long,
    val totalBytes: Long,
    val message: String = ""
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

/**
 * Checks native on-device AICore availability via ML Kit GenAI Prompt API
 * (com.google.mlkit:genai-prompt:1.0.0) directly in the open-source build.
 * Falls back safely to UNAVAILABLE on devices without Google Play / AICore or in JVM tests.
 */
object AiCoreAvailabilityChecker {
    suspend fun checkStatus(): AiCoreStatus = withContext(Dispatchers.IO) {
        try {
            val client = com.google.mlkit.genai.prompt.Generation.getClient()
            when (client.checkStatus()) {
                3 -> AiCoreStatus.AVAILABLE
                2 -> AiCoreStatus.DOWNLOADING
                1 -> AiCoreStatus.DOWNLOADABLE
                else -> AiCoreStatus.UNAVAILABLE
            }
        } catch (_: Throwable) {
            AiCoreStatus.UNAVAILABLE
        }
    }
}

/**
 * Pre-download storage check requiring model size + 1 GB safety buffer.
 * Uses StorageManager.getAllocatableBytes (API 26+) with StatFs fallback.
 */
object StorageSpaceChecker {
    const val SAFETY_BUFFER_BYTES = 1_073_741_824L // 1 GB

    fun checkForSize(availableBytes: Long, modelSizeBytes: Long): StorageCheckResult {
        val required = modelSizeBytes + SAFETY_BUFFER_BYTES
        return StorageCheckResult(
            sufficient = availableBytes >= required,
            availableBytes = availableBytes,
            requiredBytes = required
        )
    }

    fun getAvailableBytes(context: Context, dir: File): Long {
        if (!dir.exists()) dir.mkdirs()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                val sm = context.getSystemService(Context.STORAGE_SERVICE) as StorageManager
                val uuid = sm.getUuidForPath(dir)
                return sm.getAllocatableBytes(uuid)
            }
        }
        return runCatching { StatFs(dir.absolutePath).availableBytes }.getOrDefault(0L)
    }

    fun check(context: Context, variant: GemmaModelVariant, dir: File): StorageCheckResult {
        val available = getAvailableBytes(context, dir)
        return checkForSize(available, variant.sizeBytes)
    }

    fun recommendedVariantForRam(totalRamBytes: Long): GemmaModelVariant {
        val gb = totalRamBytes / 1_073_741_824L
        return when {
            gb >= 12L -> GemmaModelVariant.E4B
            gb >= 7L -> GemmaModelVariant.E2B
            else -> GemmaModelVariant.NONE
        }
    }

    fun getTotalRamBytes(context: Context): Long = runCatching {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        mi.totalMem
    }.getOrDefault(0L)
}

/**
 * Pure, testable resumable download helper implementing HTTP Range: bytes=<offset>-,
 * HTTP 206 Partial Content vs 200 restart handling, SHA-256 verification, and atomic rename.
 */
object ResumableDownloadHelper {
    data class DownloadOutcome(
        val success: Boolean,
        val finalFile: File? = null,
        val bytesDownloaded: Long = 0L,
        val sha256: String = "",
        val errorMessage: String = ""
    )

    fun partFileFor(modelsDir: File, fileName: String): File = File(modelsDir, "$fileName.part")
    fun finalFileFor(modelsDir: File, fileName: String): File = File(modelsDir, fileName)

    fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        FileInputStream(file).use { fis ->
            while (true) {
                val read = fis.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun downloadWithResume(
        client: OkHttpClient,
        url: String,
        modelsDir: File,
        fileName: String,
        expectedSha256: String = "",
        expectedMinBytes: Long = 0L,
        isCancelled: () -> Boolean = { false },
        onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> }
    ): DownloadOutcome {
        if (!modelsDir.exists()) modelsDir.mkdirs()
        val partFile = partFileFor(modelsDir, fileName)
        val finalFile = finalFileFor(modelsDir, fileName)
        val existingOffset = if (partFile.exists()) partFile.length() else 0L

        val reqBuilder = Request.Builder().url(url)
        if (existingOffset > 0L) {
            reqBuilder.header("Range", "bytes=$existingOffset-")
        }

        client.newCall(reqBuilder.build()).execute().use { resp ->
            val code = resp.code
            if (code != 200 && code != 206) {
                return DownloadOutcome(
                    success = false,
                    bytesDownloaded = existingOffset,
                    errorMessage = "Server vrátil HTTP $code"
                )
            }

            val append = (code == 206 && existingOffset > 0L)
            val startOffset = if (append) existingOffset else 0L
            val contentLength = resp.body?.contentLength()?.coerceAtLeast(0L) ?: 0L
            val totalBytes = if (contentLength > 0L) startOffset + contentLength else expectedMinBytes

            val bodyStream = resp.body?.byteStream()
                ?: return DownloadOutcome(success = false, errorMessage = "Prázdná odpověď serveru")

            var downloaded = startOffset
            var lastEmit = 0L
            val buffer = ByteArray(64 * 1024)

            FileOutputStream(partFile, append).use { fos ->
                bodyStream.use { input ->
                    while (true) {
                        if (isCancelled()) {
                            return DownloadOutcome(
                                success = false,
                                bytesDownloaded = downloaded,
                                errorMessage = "Pozastaveno uživatelem"
                            )
                        }
                        val n = input.read(buffer)
                        if (n <= 0) break
                        fos.write(buffer, 0, n)
                        downloaded += n
                        if (downloaded - lastEmit >= 256 * 1024L || downloaded == totalBytes) {
                            lastEmit = downloaded
                            onProgress(downloaded, totalBytes)
                        }
                    }
                }
            }

            if (expectedMinBytes > 0L && partFile.length() < expectedMinBytes) {
                return DownloadOutcome(
                    success = false,
                    bytesDownloaded = partFile.length(),
                    errorMessage = "Neúplný soubor (" + partFile.length() + " / " + expectedMinBytes + " B)"
                )
            }

            val actualSha = computeSha256(partFile)
            if (expectedSha256.isNotBlank() && !actualSha.equals(expectedSha256.trim(), ignoreCase = true)) {
                partFile.delete()
                return DownloadOutcome(
                    success = false,
                    bytesDownloaded = 0L,
                    sha256 = actualSha,
                    errorMessage = "Chyba kontrolního součtu SHA-256 — poškozené stažení"
                )
            }

            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }

            onProgress(finalFile.length(), finalFile.length())
            return DownloadOutcome(
                success = true,
                finalFile = finalFile,
                bytesDownloaded = finalFile.length(),
                sha256 = actualSha
            )
        }
    }
}

class GemmaModelManager(private val context: Context) {
    val modelsDir: File = File(context.applicationContext.filesDir, "models")

    companion object {
        const val WORK_MODEL_DOWNLOAD = "jobscout_gemma_model_download"
        const val KEY_VARIANT = "variant"
        const val KEY_DOWNLOADED = "downloaded_bytes"
        const val KEY_TOTAL = "total_bytes"
        const val KEY_MESSAGE = "message"

        fun inspectInstalledIn(modelsDir: File): InstalledModelInfo {
            if (!modelsDir.exists()) {
                return InstalledModelInfo(GemmaModelVariant.NONE, null, 0L, 0L, "Pouze pravidla")
            }
            val variants = listOf(GemmaModelVariant.E4B, GemmaModelVariant.E2B)
            val installedSet = linkedSetOf<GemmaModelVariant>()
            val partSet = linkedSetOf<GemmaModelVariant>()
            var primaryVariant = GemmaModelVariant.NONE
            var primaryFile: File? = null
            var primarySize = 0L
            var primaryPartBytes = 0L
            var firstPartVariant: GemmaModelVariant? = null
            var firstPartBytes = 0L

            for (v in variants) {
                val file = ResumableDownloadHelper.finalFileFor(modelsDir, v.fileName)
                val part = ResumableDownloadHelper.partFileFor(modelsDir, v.fileName)
                val partLen = if (part.exists()) part.length() else 0L
                if (partLen > 0L) {
                    partSet += v
                    if (firstPartVariant == null) {
                        firstPartVariant = v
                        firstPartBytes = partLen
                    }
                }
                if (file.exists() && file.length() > 0L) {
                    installedSet += v
                    if (primaryVariant == GemmaModelVariant.NONE) {
                        primaryVariant = v
                        primaryFile = file
                        primarySize = file.length()
                        primaryPartBytes = partLen
                    }
                }
            }

            if (primaryVariant != GemmaModelVariant.NONE) {
                return InstalledModelInfo(
                    variant = primaryVariant,
                    file = primaryFile,
                    diskSizeBytes = primarySize,
                    partFileBytes = primaryPartBytes,
                    backendLabel = "LiteRT-LM (GPU → CPU)",
                    installedVariants = installedSet,
                    partVariants = partSet
                )
            }
            if (firstPartVariant != null) {
                return InstalledModelInfo(
                    variant = GemmaModelVariant.NONE,
                    file = null,
                    diskSizeBytes = 0L,
                    partFileBytes = firstPartBytes,
                    backendLabel = "Rozpracované stažení (" + firstPartVariant.id.uppercase() + ")",
                    installedVariants = emptySet(),
                    partVariants = partSet
                )
            }
            return InstalledModelInfo(GemmaModelVariant.NONE, null, 0L, 0L, "Pouze pravidla")
        }

        fun deleteModelIn(modelsDir: File, variant: GemmaModelVariant): Boolean {
            if (variant == GemmaModelVariant.NONE || !modelsDir.exists()) return false
            val finalFile = ResumableDownloadHelper.finalFileFor(modelsDir, variant.fileName)
            val partFile = ResumableDownloadHelper.partFileFor(modelsDir, variant.fileName)
            var deleted = false
            if (finalFile.exists() && finalFile.delete()) deleted = true
            if (partFile.exists() && partFile.delete()) deleted = true
            return deleted
        }
    }

    fun inspectInstalled(): InstalledModelInfo = inspectInstalledIn(modelsDir)

    fun isInstalled(variant: GemmaModelVariant): Boolean {
        if (variant == GemmaModelVariant.NONE || !modelsDir.exists()) return false
        val file = ResumableDownloadHelper.finalFileFor(modelsDir, variant.fileName)
        return file.exists() && file.length() > 0L
    }

    fun checkStorageFor(variant: GemmaModelVariant): StorageCheckResult =
        StorageSpaceChecker.check(context, variant, modelsDir)

    fun startOrResumeDownload(variant: GemmaModelVariant, allowMobileData: Boolean): StorageCheckResult {
        val storage = checkStorageFor(variant)
        if (!storage.sufficient || variant == GemmaModelVariant.NONE) {
            return storage
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (allowMobileData) NetworkType.CONNECTED else NetworkType.UNMETERED)
            .setRequiresStorageNotLow(true)
            .build()

        val req = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
            .setInputData(workDataOf(KEY_VARIANT to variant.id))
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            WORK_MODEL_DOWNLOAD,
            ExistingWorkPolicy.KEEP,
            req
        )
        return storage
    }

    fun pauseDownload() {
        runCatching { WorkManager.getInstance(context).cancelUniqueWork(WORK_MODEL_DOWNLOAD) }
    }

    fun cancelAndCleanPartFiles() {
        runCatching { WorkManager.getInstance(context).cancelUniqueWork(WORK_MODEL_DOWNLOAD) }
        cleanupOrphanPartFiles()
    }

    fun deleteModel(variant: GemmaModelVariant): Boolean {
        if (variant == GemmaModelVariant.NONE) return false
        runCatching { WorkManager.getInstance(context).cancelUniqueWork(WORK_MODEL_DOWNLOAD) }
        return deleteModelIn(modelsDir, variant)
    }

    fun deleteInstalledModels() {
        runCatching { WorkManager.getInstance(context).cancelUniqueWork(WORK_MODEL_DOWNLOAD) }
        if (!modelsDir.exists()) return
        modelsDir.listFiles()?.forEach { it.delete() }
    }

    fun cleanupOrphanPartFiles() {
        if (!modelsDir.exists()) return
        modelsDir.listFiles()?.filter { it.name.endsWith(".part") }?.forEach { it.delete() }
    }

    fun observeDownloadProgress(): Flow<ModelDownloadProgress> {
        val wm = runCatching { WorkManager.getInstance(context) }.getOrNull()
        if (wm == null) {
            val installed = inspectInstalled()
            return flowOf(
                ModelDownloadProgress(
                    variant = installed.variant,
                    state = if (installed.partFileBytes > 0L) "PAUSED" else "IDLE",
                    downloadedBytes = installed.partFileBytes,
                    totalBytes = installed.variant.sizeBytes
                )
            )
        }
        return wm.getWorkInfosForUniqueWorkFlow(WORK_MODEL_DOWNLOAD)
            .map { infos ->
                val info = infos.firstOrNull()
                if (info == null) {
                    val installed = inspectInstalled()
                    ModelDownloadProgress(
                        variant = installed.variant,
                        state = if (installed.partFileBytes > 0L) "PAUSED" else "IDLE",
                        downloadedBytes = installed.partFileBytes,
                        totalBytes = installed.variant.sizeBytes
                    )
                } else {
                    val data = if (info.state == WorkInfo.State.RUNNING) info.progress else info.outputData
                    val v = GemmaModelVariant.fromId(data.getString(KEY_VARIANT))
                    val dl = data.getLong(KEY_DOWNLOADED, 0L)
                    val tot = data.getLong(KEY_TOTAL, v.sizeBytes)
                    val msg = data.getString(KEY_MESSAGE).orEmpty()
                    val stateStr = when (info.state) {
                        WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING -> "RUNNING"
                        WorkInfo.State.SUCCEEDED -> "SUCCEEDED"
                        WorkInfo.State.CANCELLED -> "PAUSED"
                        else -> "FAILED"
                    }
                    ModelDownloadProgress(v, stateStr, dl, tot, msg)
                }
            }
    }
}

class ModelDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        private const val CHANNEL_ID = "jobscout_model_download"
        private const val NOTIF_ID = 4041
    }

    override suspend fun doWork(): Result {
        val variant = GemmaModelVariant.fromId(inputData.getString(GemmaModelManager.KEY_VARIANT))
        if (variant == GemmaModelVariant.NONE || variant.downloadUrl.isBlank()) {
            return Result.failure(workDataOf(GemmaModelManager.KEY_MESSAGE to "Neplatná varianta modelu"))
        }

        val modelsDir = File(applicationContext.filesDir, "models")
        val storage = StorageSpaceChecker.check(applicationContext, variant, modelsDir)
        if (!storage.sufficient) {
            return Result.failure(
                workDataOf(
                    GemmaModelManager.KEY_VARIANT to variant.id,
                    GemmaModelManager.KEY_MESSAGE to "Nedostatek místa v úložišti (potřeba +1 GB rezerva)"
                )
            )
        }

        setForeground(createForegroundInfo(variant.displayName, 0))

        val client = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        return try {
            val outcome = ResumableDownloadHelper.downloadWithResume(
                client = client,
                url = variant.downloadUrl,
                modelsDir = modelsDir,
                fileName = variant.fileName,
                expectedSha256 = variant.expectedSha256,
                expectedMinBytes = 0L,
                isCancelled = { isStopped },
                onProgress = { dl, tot ->
                    val pct = if (tot > 0L) ((dl * 100L) / tot).toInt().coerceIn(0, 100) else 0
                    setProgressAsync(
                        workDataOf(
                            GemmaModelManager.KEY_VARIANT to variant.id,
                            GemmaModelManager.KEY_DOWNLOADED to dl,
                            GemmaModelManager.KEY_TOTAL to tot,
                            GemmaModelManager.KEY_MESSAGE to "Stahování $pct %"
                        )
                    )
                    setForegroundAsync(createForegroundInfo(variant.displayName, pct))
                }
            )
            if (outcome.success) {
                for (other in listOf(GemmaModelVariant.E2B, GemmaModelVariant.E4B)) {
                    if (other != variant) {
                        ResumableDownloadHelper.finalFileFor(modelsDir, other.fileName).delete()
                    }
                }
                Result.success(
                    workDataOf(
                        GemmaModelManager.KEY_VARIANT to variant.id,
                        GemmaModelManager.KEY_DOWNLOADED to outcome.bytesDownloaded,
                        GemmaModelManager.KEY_TOTAL to outcome.bytesDownloaded,
                        GemmaModelManager.KEY_MESSAGE to "Model připraven"
                    )
                )
            } else if (isStopped) {
                Result.failure(
                    workDataOf(
                        GemmaModelManager.KEY_VARIANT to variant.id,
                        GemmaModelManager.KEY_DOWNLOADED to outcome.bytesDownloaded,
                        GemmaModelManager.KEY_TOTAL to variant.sizeBytes,
                        GemmaModelManager.KEY_MESSAGE to "Pozastaveno"
                    )
                )
            } else {
                Result.retry()
            }
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private fun createForegroundInfo(title: String, progressPct: Int): ForegroundInfo {
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Stahování AI modelu Gemma 4",
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(ch)
        }
        val notif: Notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("JobScout — $title")
            .setContentText("Stahování lokálního modelu ($progressPct %)")
            .setProgress(100, progressPct, progressPct == 0)
            .setOngoing(true)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIF_ID, notif)
        }
    }
}
