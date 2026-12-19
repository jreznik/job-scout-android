package cz.jobscout.app.domain.profile

import cz.jobscout.app.domain.antiblock.AntiBlockPolicy
import cz.jobscout.app.domain.network.tagDataUsageSource
import cz.jobscout.app.domain.security.SafeUrlValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URI

sealed class LinkedInFetchResult {
    data class Success(val profile: ExtractedCvProfile, val rawText: String, val normalizedUrl: String) : LinkedInFetchResult()
    data class AuthWallRequired(val normalizedUrl: String, val reasonCz: String) : LinkedInFetchResult()
    data class InvalidUrl(val reasonCz: String) : LinkedInFetchResult()
}

class LinkedInProfileFetcher(
    private val httpClient: OkHttpClient
) {
    companion object {
        private const val MAX_BODY_BYTES = 384 * 1024L

        fun normalizeLinkedInProfileUrl(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            val withScheme = if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
                trimmed
            } else {
                "https://" + trimmed
            }
            val safe = SafeUrlValidator.sanitizeWebUrl(withScheme, allowHttp = false) ?: return null
            val host = runCatching { URI(safe).host?.lowercase().orEmpty() }.getOrDefault("")
            val path = runCatching { URI(safe).path?.lowercase().orEmpty() }.getOrDefault("")
            if (!(host == "linkedin.com" || host.endsWith(".linkedin.com"))) return null
            if (!path.startsWith("/in/")) return null
            return safe
        }
    }

    suspend fun fetchPublicProfile(rawUrl: String): LinkedInFetchResult = withContext(Dispatchers.IO) {
        val normalized = normalizeLinkedInProfileUrl(rawUrl)
            ?: return@withContext LinkedInFetchResult.InvalidUrl(
                "Zadej platný odkaz na LinkedIn profil ve tvaru https://www.linkedin.com/in/jmeno"
            )
        if (!SafeUrlValidator.isSafeForFetch(normalized)) {
            return@withContext LinkedInFetchResult.InvalidUrl("Odkaz neprošel bezpečnostní kontrolou.")
        }

        val request = Request.Builder()
            .url(normalized)
            .header("User-Agent", AntiBlockPolicy.CONSISTENT_ANDROID_CHROME_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "cs-CZ,cs;q=0.9,en;q=0.7")
            .tagDataUsageSource("profile:linkedin", "Import LinkedIn profilu")
            .get()
            .build()

        try {
            httpClient.newCall(request).execute().use { resp ->
                if (resp.code == 999 || resp.code == 401 || resp.code == 403 || resp.code == 429) {
                    return@withContext LinkedInFetchResult.AuthWallRequired(
                        normalizedUrl = normalized,
                        reasonCz = "LinkedIn vyžaduje přihlášení (HTTP " + resp.code + "). Otevři profil ve vestavěném prohlížeči a klepni na „Načíst profil z této stránky“."
                    )
                }
                if (!resp.isSuccessful) {
                    return@withContext LinkedInFetchResult.AuthWallRequired(
                        normalizedUrl = normalized,
                        reasonCz = "Veřejnou stránku se nepodařilo načíst přímo (HTTP " + resp.code + "). Zkus ji otevřít ve vestavěném prohlížeči."
                    )
                }
                val html = resp.peekBody(MAX_BODY_BYTES).string()
                when (val parsed = CvProfileExtractor.extractFromLinkedInHtml(html)) {
                    is LinkedInParseResult.Extracted ->
                        LinkedInFetchResult.Success(parsed.profile, parsed.rawText, normalized)
                    is LinkedInParseResult.AuthWallDetected ->
                        LinkedInFetchResult.AuthWallRequired(normalized, parsed.reasonCz)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            LinkedInFetchResult.AuthWallRequired(
                normalizedUrl = normalized,
                reasonCz = "Nepodařilo se spojit s LinkedInem přímo. Zkus stránku otevřít ve vestavěném prohlížeči."
            )
        }
    }
}
