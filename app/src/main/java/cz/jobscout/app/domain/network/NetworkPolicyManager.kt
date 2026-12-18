package cz.jobscout.app.domain.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.data.model.NetworkDataMode

enum class FetchSourceKind {
    CLASSIC_PORTAL,
    DIRECT_COMPANY,
    MODEL_DOWNLOAD
}

sealed class NetworkFetchDecision {
    data object Allow : NetworkFetchDecision()
    data class Skip(val reasonCz: String) : NetworkFetchDecision()
}

/**
 * Enforces user-selected [NetworkDataMode] (Wi-Fi only / Hybrid / Wi-Fi + mobile)
 * and optional monthly mobile-data cap before any HTTP request is issued.
 */
object NetworkPolicyManager {
    const val BYTES_PER_MB = 1_048_576L

    fun canFetch(
        sourceKind: FetchSourceKind,
        isOnWifi: Boolean,
        settings: AppSettings,
        mobileBytesLast30d: Long = 0L
    ): NetworkFetchDecision {
        if (isOnWifi) return NetworkFetchDecision.Allow

        // Model downloads follow their own Wi-Fi-only default
        if (sourceKind == FetchSourceKind.MODEL_DOWNLOAD) {
            return if (settings.allowModelDownloadOnMobile) {
                checkMobileCap(settings, mobileBytesLast30d)
            } else {
                NetworkFetchDecision.Skip("Stahování AI modelu je povoleno jen na Wi-Fi")
            }
        }

        val mode = settings.effectiveNetworkMode
        when (mode) {
            NetworkDataMode.WIFI_ONLY -> {
                return NetworkFetchDecision.Skip("Režim Jen Wi-Fi — přeskočeno na mobilních datech")
            }
            NetworkDataMode.HYBRID -> {
                if (sourceKind == FetchSourceKind.DIRECT_COMPANY) {
                    return NetworkFetchDecision.Skip("Hybridní režim — firemní stránky se stahují jen na Wi-Fi")
                }
            }
            NetworkDataMode.WIFI_AND_MOBILE -> Unit
        }

        return checkMobileCap(settings, mobileBytesLast30d)
    }

    private fun checkMobileCap(settings: AppSettings, mobileBytesLast30d: Long): NetworkFetchDecision {
        val capMb = settings.monthlyMobileCapMb
        if (capMb > 0) {
            val capBytes = capMb.toLong() * BYTES_PER_MB
            if (mobileBytesLast30d >= capBytes) {
                val usedMb = mobileBytesLast30d / BYTES_PER_MB
                return NetworkFetchDecision.Skip(
                    "Dosažen měsíční limit mobilních dat ($usedMb / $capMb MB)"
                )
            }
        }
        return NetworkFetchDecision.Allow
    }
}

interface NetworkStateProvider {
    fun isOnWifi(): Boolean
}

class AndroidNetworkStateProvider(private val context: Context) : NetworkStateProvider {
    override fun isOnWifi(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }
}
