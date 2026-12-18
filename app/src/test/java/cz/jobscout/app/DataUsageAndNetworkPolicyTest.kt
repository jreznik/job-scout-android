package cz.jobscout.app

import cz.jobscout.app.data.db.DataUsageEntity
import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.data.model.NetworkDataMode
import cz.jobscout.app.domain.network.DataUsageInterceptor
import cz.jobscout.app.domain.network.tagDataUsageSource
import cz.jobscout.app.domain.network.DataUsageRecorder
import cz.jobscout.app.domain.network.FetchSourceKind
import cz.jobscout.app.domain.network.NetworkFetchDecision
import cz.jobscout.app.domain.network.NetworkPolicyManager
import cz.jobscout.app.domain.network.NetworkStateProvider
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DataUsageAndNetworkPolicyTest {

    @Test
    fun enforcesWifiOnlyHybridAndWifiPlusMobileModes() {
        val wifiOnly = AppSettings(networkDataMode = NetworkDataMode.WIFI_ONLY, wifiOnly = true)
        assertTrue(NetworkPolicyManager.canFetch(FetchSourceKind.CLASSIC_PORTAL, isOnWifi = false, settings = wifiOnly) is NetworkFetchDecision.Skip)
        assertTrue(NetworkPolicyManager.canFetch(FetchSourceKind.CLASSIC_PORTAL, isOnWifi = true, settings = wifiOnly) is NetworkFetchDecision.Allow)

        val hybrid = AppSettings(networkDataMode = NetworkDataMode.HYBRID, wifiOnly = false)
        assertTrue(NetworkPolicyManager.canFetch(FetchSourceKind.CLASSIC_PORTAL, isOnWifi = false, settings = hybrid) is NetworkFetchDecision.Allow)
        assertTrue(NetworkPolicyManager.canFetch(FetchSourceKind.DIRECT_COMPANY, isOnWifi = false, settings = hybrid) is NetworkFetchDecision.Skip)
        assertTrue(NetworkPolicyManager.canFetch(FetchSourceKind.DIRECT_COMPANY, isOnWifi = true, settings = hybrid) is NetworkFetchDecision.Allow)

        val mobileAll = AppSettings(networkDataMode = NetworkDataMode.WIFI_AND_MOBILE, wifiOnly = false)
        assertTrue(NetworkPolicyManager.canFetch(FetchSourceKind.DIRECT_COMPANY, isOnWifi = false, settings = mobileAll) is NetworkFetchDecision.Allow)
        assertTrue(NetworkPolicyManager.canFetch(FetchSourceKind.MODEL_DOWNLOAD, isOnWifi = false, settings = mobileAll) is NetworkFetchDecision.Skip)
    }

    @Test
    fun enforcesMonthlyMobileDataCap() {
        val settings = AppSettings(networkDataMode = NetworkDataMode.WIFI_AND_MOBILE, monthlyMobileCapMb = 50)
        val under = NetworkPolicyManager.canFetch(FetchSourceKind.CLASSIC_PORTAL, isOnWifi = false, settings = settings, mobileBytesLast30d = 49L * 1_048_576L)
        val over = NetworkPolicyManager.canFetch(FetchSourceKind.CLASSIC_PORTAL, isOnWifi = false, settings = settings, mobileBytesLast30d = 50L * 1_048_576L)
        assertTrue(under is NetworkFetchDecision.Allow)
        assertTrue(over is NetworkFetchDecision.Skip)
    }

    @Test
    fun interceptorRecordsBytes304AndStripsInternalHeaders() {
        val recorded = mutableListOf<DataUsageEntity>()
        val recorder = object : DataUsageRecorder {
            override fun record(
                sourceId: String, sourceName: String, networkType: String,
                dayEpoch: Long, bytesReceived: Long, bytesSent: Long, is304: Boolean
            ) {
                recorded += DataUsageEntity(
                    sourceId = sourceId,
                    sourceName = sourceName,
                    networkType = networkType,
                    dayEpoch = dayEpoch,
                    bytesReceived = bytesReceived,
                    bytesSent = bytesSent,
                    requestCount = 1,
                    notModified304Count = if (is304) 1 else 0
                )
            }
        }
        var onWifi = true
        val netProvider = object : NetworkStateProvider {
            override fun isOnWifi(): Boolean = onWifi
        }
        var forwardedHeader: String? = "NOT_CALLED"
        var responseCode = 200
        var responsePayload = "Hello JobScout payload"

        val client = OkHttpClient.Builder()
            .addInterceptor(DataUsageInterceptor(recorder, netProvider, clockMs = { 100L * 86_400_000L }))
            .addInterceptor { chain ->
                forwardedHeader = chain.request().header(DataUsageInterceptor.HEADER_SOURCE_ID)
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(responseCode)
                    .message("OK")
                    .body(responsePayload.toResponseBody())
                    .build()
            }
            .build()

        // 1st request: HTTP 200 on Wi-Fi with Czech diacritics in display name
        client.newCall(
            Request.Builder()
                .url("https://www.jenprace.cz/test")
                .tagDataUsageSource("jenprace_cz", "JenPráce.cz")
                .build()
        ).execute().close()
        assertNull("Internal source header must never be sent over HTTP", forwardedHeader)

        // 2nd request: HTTP 304 on Mobile with Czech diacritics
        onWifi = false
        responseCode = 304
        responsePayload = ""
        client.newCall(
            Request.Builder()
                .url("https://www.jenprace.cz/test")
                .tagDataUsageSource("jenprace_cz", "JenPráce.cz")
                .build()
        ).execute().close()

        // 3rd request: direct employer with Czech diacritics
        client.newCall(
            Request.Builder()
                .url("https://www.csas.cz/kariera")
                .tagDataUsageSource("ceska_sporitelna", "Česká spořitelna")
                .build()
        ).execute().close()

        val summary = DataUsageInterceptor.summarize(recorded, sinceDayEpoch = 90L)
        assertEquals(3, summary.totalRequests)
        assertEquals(2, summary.total304Saved)
        assertTrue(summary.wifiBytes > 0L)
        assertTrue(summary.mobileBytes > 0L)
        assertEquals(2, summary.bySource.size)
        assertTrue(summary.bySource.any { it.sourceName == "JenPráce.cz" })
        assertTrue(summary.bySource.any { it.sourceName == "Česká spořitelna" })
    }
}
