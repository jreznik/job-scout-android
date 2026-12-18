package cz.jobscout.app.domain.network

import cz.jobscout.app.data.db.DataUsageDao
import cz.jobscout.app.data.db.DataUsageEntity
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response

data class DataUsageSourceTag(
    val sourceId: String,
    val sourceName: String
)

fun Request.Builder.tagDataUsageSource(sourceId: String, sourceName: String): Request.Builder =
    tag(DataUsageSourceTag::class.java, DataUsageSourceTag(sourceId, sourceName))

data class DataUsageSummary(
    val wifiBytes: Long,
    val mobileBytes: Long,
    val totalRequests: Int,
    val total304Saved: Int,
    val bySource: List<SourceDataUsageRow>
) {
    val totalBytes: Long get() = wifiBytes + mobileBytes
}

data class SourceDataUsageRow(
    val sourceId: String,
    val sourceName: String,
    val wifiBytes: Long,
    val mobileBytes: Long,
    val requestCount: Int,
    val notModified304Count: Int
) {
    val totalBytes: Long get() = wifiBytes + mobileBytes
}

/**
 * OkHttp interceptor that records exact bytes sent/received, request count, and HTTP 304 cache hits
 * per (sourceId, networkType: WIFI|MOBILE, dayEpoch).
 * Callers tag requests via internal headers [HEADER_SOURCE_ID] and [HEADER_SOURCE_NAME],
 * which are stripped before sending over the network.
 */
class DataUsageInterceptor(
    private val recorder: DataUsageRecorder,
    private val networkStateProvider: NetworkStateProvider,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) : Interceptor {

    companion object {
        const val HEADER_SOURCE_ID = "X-JobScout-Source-Id"
        const val HEADER_SOURCE_NAME = "X-JobScout-Source-Name"
        const val NETWORK_WIFI = "WIFI"
        const val NETWORK_MOBILE = "MOBILE"
        const val MILLIS_PER_DAY = 86_400_000L

        fun dayEpoch(nowMs: Long): Long = nowMs / MILLIS_PER_DAY

        fun summarize(entries: List<DataUsageEntity>, sinceDayEpoch: Long = 0L): DataUsageSummary {
            val filtered = if (sinceDayEpoch > 0L) entries.filter { it.dayEpoch >= sinceDayEpoch } else entries
            var wifiBytes = 0L
            var mobileBytes = 0L
            var totalReq = 0
            var total304 = 0

            val bySourceMap = linkedMapOf<String, MutableList<DataUsageEntity>>()
            for (e in filtered) {
                val bytes = e.bytesReceived + e.bytesSent
                if (e.networkType == NETWORK_WIFI) wifiBytes += bytes else mobileBytes += bytes
                totalReq += e.requestCount
                total304 += e.notModified304Count
                bySourceMap.getOrPut(e.sourceId) { mutableListOf() }.add(e)
            }

            val rows = bySourceMap.map { (sourceId, list) ->
                val name = list.firstOrNull { it.sourceName.isNotBlank() }?.sourceName ?: sourceId
                var w = 0L
                var m = 0L
                var r = 0
                var c304 = 0
                for (item in list) {
                    val b = item.bytesReceived + item.bytesSent
                    if (item.networkType == NETWORK_WIFI) w += b else m += b
                    r += item.requestCount
                    c304 += item.notModified304Count
                }
                SourceDataUsageRow(
                    sourceId = sourceId,
                    sourceName = name,
                    wifiBytes = w,
                    mobileBytes = m,
                    requestCount = r,
                    notModified304Count = c304
                )
            }.sortedByDescending { it.totalBytes }

            return DataUsageSummary(
                wifiBytes = wifiBytes,
                mobileBytes = mobileBytes,
                totalRequests = totalReq,
                total304Saved = total304,
                bySource = rows
            )
        }

        fun formatBytes(bytes: Long): String = when {
            bytes < 1024L -> "$bytes B"
            bytes < 1_048_576L -> String.format("%.1f KB", bytes / 1024.0)
            bytes < 1_073_741_824L -> String.format("%.2f MB", bytes / 1_048_576.0)
            else -> String.format("%.2f GB", bytes / 1_073_741_824.0)
        }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val tag = original.tag(DataUsageSourceTag::class.java)
        val sourceId = tag?.sourceId?.takeIf { it.isNotBlank() }
            ?: original.header(HEADER_SOURCE_ID)
            ?: original.url.host
        val sourceName = tag?.sourceName?.takeIf { it.isNotBlank() }
            ?: original.header(HEADER_SOURCE_NAME)
            ?: sourceId
        val cleanRequest = if (original.header(HEADER_SOURCE_ID) != null || original.header(HEADER_SOURCE_NAME) != null) {
            original.newBuilder()
                .removeHeader(HEADER_SOURCE_ID)
                .removeHeader(HEADER_SOURCE_NAME)
                .build()
        } else {
            original
        }

        val reqHeaderBytes = cleanRequest.headers.toString().length.toLong() + cleanRequest.url.toString().length.toLong()
        val reqBodyBytes = runCatching { cleanRequest.body?.contentLength()?.coerceAtLeast(0L) ?: 0L }.getOrDefault(0L)
        val bytesSent = reqHeaderBytes + reqBodyBytes

        val response = chain.proceed(cleanRequest)

        val respHeaderBytes = response.headers.toString().length.toLong()
        val contentLength = response.body?.contentLength() ?: -1L
        val respBodyBytes = if (contentLength >= 0L) {
            contentLength
        } else {
            // Peek without consuming the stream (up to 4 MB cap)
            runCatching { response.peekBody(4L * 1024L * 1024L).bytes().size.toLong() }.getOrDefault(0L)
        }
        val bytesReceived = respHeaderBytes + respBodyBytes
        val is304 = response.code == 304
        val netType = if (networkStateProvider.isOnWifi()) NETWORK_WIFI else NETWORK_MOBILE
        val day = dayEpoch(clockMs())

        runCatching {
            recorder.record(
                sourceId = sourceId,
                sourceName = sourceName,
                networkType = netType,
                dayEpoch = day,
                bytesReceived = bytesReceived,
                bytesSent = bytesSent,
                is304 = is304
            )
        }
        return response
    }
}

interface DataUsageRecorder {
    fun record(
        sourceId: String,
        sourceName: String,
        networkType: String,
        dayEpoch: Long,
        bytesReceived: Long,
        bytesSent: Long,
        is304: Boolean
    )
}

class RoomDataUsageRecorder(private val dao: DataUsageDao) : DataUsageRecorder {
    override fun record(
        sourceId: String,
        sourceName: String,
        networkType: String,
        dayEpoch: Long,
        bytesReceived: Long,
        bytesSent: Long,
        is304: Boolean
    ) {
        runBlocking {
            val existing = dao.getEntry(sourceId, networkType, dayEpoch)
            val updated = if (existing == null) {
                DataUsageEntity(
                    sourceId = sourceId,
                    sourceName = sourceName,
                    networkType = networkType,
                    dayEpoch = dayEpoch,
                    bytesReceived = bytesReceived,
                    bytesSent = bytesSent,
                    requestCount = 1,
                    notModified304Count = if (is304) 1 else 0
                )
            } else {
                existing.copy(
                    sourceName = sourceName.ifBlank { existing.sourceName },
                    bytesReceived = existing.bytesReceived + bytesReceived,
                    bytesSent = existing.bytesSent + bytesSent,
                    requestCount = existing.requestCount + 1,
                    notModified304Count = existing.notModified304Count + if (is304) 1 else 0
                )
            }
            dao.upsert(updated)
        }
    }
}
