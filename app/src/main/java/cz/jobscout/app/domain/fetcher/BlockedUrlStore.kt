package cz.jobscout.app.domain.fetcher

import android.content.Context
import android.content.SharedPreferences
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.domain.security.SafeUrlValidator

/**
 * Lightweight persistent store of the last URL that triggered a CAPTCHA / authwall / 429
 * per portal, so "Vyřešit ověření" opens the exact challenge page in PortalWebViewActivity.
 */
interface BlockedUrlStore {
    fun saveBlockedUrl(portalId: String, url: String)
    fun getBlockedUrl(portalId: String): String?
    fun clearBlockedUrl(portalId: String)

    companion object {
        private const val LINKEDIN_GUEST_PREFIX = "https://www.linkedin.com/jobs-guest/jobs/api/seeMoreJobPostings/search"
        private const val LINKEDIN_WEB_SEARCH_PREFIX = "https://www.linkedin.com/jobs/search/"

        /**
         * Resolves a safe, human-navigable URL to open in PortalWebViewActivity for CAPTCHA/login.
         * Maps LinkedIn guest HTML-fragment API URLs to the regular interactive LinkedIn search page.
         */
        fun resolveVerificationUrl(portal: PortalId, blockedUrl: String?): String {
            val candidate = blockedUrl?.trim().orEmpty()
            if (candidate.isNotBlank() && SafeUrlValidator.isSafeWebUrl(candidate, allowHttp = true)) {
                if (candidate.startsWith(LINKEDIN_GUEST_PREFIX, ignoreCase = true)) {
                    val query = candidate.substringAfter("?", "")
                    val mapped = if (query.isNotBlank()) "$LINKEDIN_WEB_SEARCH_PREFIX?$query" else LINKEDIN_WEB_SEARCH_PREFIX
                    if (SafeUrlValidator.isSafeWebUrl(mapped, allowHttp = true)) return mapped
                }
                return candidate
            }
            return portal.searchUrls.firstOrNull { SafeUrlValidator.isSafeWebUrl(it, allowHttp = true) }
                ?: portal.loginUrl
        }
    }
}

class SharedPrefsBlockedUrlStore(private val prefs: SharedPreferences) : BlockedUrlStore {
    override fun saveBlockedUrl(portalId: String, url: String) {
        if (!SafeUrlValidator.isSafeWebUrl(url, allowHttp = true)) return
        prefs.edit().putString(KEY_PREFIX + portalId, url).apply()
    }

    override fun getBlockedUrl(portalId: String): String? =
        prefs.getString(KEY_PREFIX + portalId, null)?.takeIf { SafeUrlValidator.isSafeWebUrl(it, allowHttp = true) }

    override fun clearBlockedUrl(portalId: String) {
        prefs.edit().remove(KEY_PREFIX + portalId).apply()
    }

    companion object {
        private const val PREFS_NAME = "jobscout_blocked_urls"
        private const val KEY_PREFIX = "blocked_url_"

        fun create(context: Context): SharedPrefsBlockedUrlStore =
            SharedPrefsBlockedUrlStore(
                context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            )
    }
}

class InMemoryBlockedUrlStore : BlockedUrlStore {
    private val map = linkedMapOf<String, String>()
    override fun saveBlockedUrl(portalId: String, url: String) {
        if (!SafeUrlValidator.isSafeWebUrl(url, allowHttp = true)) return
        synchronized(map) { map[portalId] = url }
    }
    override fun getBlockedUrl(portalId: String): String? = synchronized(map) { map[portalId] }
    override fun clearBlockedUrl(portalId: String) { synchronized(map) { map.remove(portalId) } }
}
