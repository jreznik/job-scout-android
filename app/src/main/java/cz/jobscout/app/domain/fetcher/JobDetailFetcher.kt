package cz.jobscout.app.domain.fetcher

import com.google.gson.JsonParser
import cz.jobscout.app.domain.antiblock.AntiBlockPolicy
import cz.jobscout.app.domain.filter.JobSearchEngine
import cz.jobscout.app.domain.network.tagDataUsageSource
import cz.jobscout.app.domain.security.SafeUrlValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.IOException

data class FetchedJobDetail(
    val fullDescription: String,
    val contractType: String
)

/**
 * Fetches and extracts the full readable job description from a listing URL on demand.
 * Enforces HTTPS-only SSRF-safe URL validation, bounded body size (384 KB), and clean HTML parsing.
 */
class JobDetailFetcher(
    private val httpClient: OkHttpClient
) {
    companion object {
        private const val MAX_BODY_BYTES = 384 * 1024L
        private const val MAX_DESCRIPTION_CHARS = 4500
    }

    suspend fun fetchDetail(portalId: String, rawUrl: String): FetchedJobDetail? = withContext(Dispatchers.IO) {
        if (!SafeUrlValidator.isSafeForFetch(rawUrl)) return@withContext null
        val safeUrl = SafeUrlValidator.sanitizeWebUrl(rawUrl, allowHttp = false) ?: return@withContext null

        val request = Request.Builder()
            .url(safeUrl)
            .header("User-Agent", AntiBlockPolicy.CONSISTENT_ANDROID_CHROME_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "cs-CZ,cs;q=0.9,en;q=0.5")
            .tagDataUsageSource("detail:$portalId", "Detail inzerátu")
            .get()
            .build()

        try {
            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                if (contentType.isNotEmpty() && !contentType.contains("html") && !contentType.contains("json") && !contentType.contains("text")) {
                    return@withContext null
                }
                val html = resp.peekBody(MAX_BODY_BYTES).string()
                if (html.length < 120) return@withContext null
                parseDetailHtml(html, safeUrl)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            null
        } catch (_: Throwable) {
            null
        }
    }

    internal fun parseDetailHtml(html: String, baseUrl: String): FetchedJobDetail? {
        val doc = Jsoup.parse(html, baseUrl)

        val jsonLdText = extractJsonLdDescription(doc)
        if (!jsonLdText.isNullOrBlank() && jsonLdText.length >= 120) {
            val cleaned = normalizeParagraphs(jsonLdText).take(MAX_DESCRIPTION_CHARS)
            return FetchedJobDetail(
                fullDescription = cleaned,
                contractType = JobSearchEngine.detectContractType(cleaned)
            )
        }

        doc.select("script, style, noscript, nav, header, footer, aside, form, iframe, svg, button").remove()

        val candidateSelectors = listOf(
            "[data-test*='description']",
            "[class*='JobDescription']",
            "[class*='job-description']",
            "[class*='jobDescription']",
            "[class*='detail-description']",
            "[class*='offer-detail']",
            "[class*='DetailBody']",
            "article",
            "main",
            "[role='main']"
        )

        var bestText = ""
        for (sel in candidateSelectors) {
            val el = doc.select(sel).maxByOrNull { it.text().length } ?: continue
            val text = extractReadableText(el)
            if (text.length > bestText.length) {
                bestText = text
            }
            if (bestText.length >= 600) break
        }

        if (bestText.length < 120) {
            bestText = extractReadableText(doc.body())
        }

        val cleaned = normalizeParagraphs(bestText).take(MAX_DESCRIPTION_CHARS)
        if (cleaned.length < 80) return null
        return FetchedJobDetail(
            fullDescription = cleaned,
            contractType = JobSearchEngine.detectContractType(cleaned)
        )
    }

    private fun extractJsonLdDescription(doc: Document): String? {
        for (script in doc.select("script[type='application/ld+json']")) {
            val raw = script.data().trim()
            if (raw.isEmpty() || !raw.contains("JobPosting", ignoreCase = true)) continue
            val found = runCatching {
                val root = JsonParser.parseString(raw)
                findDescriptionInJson(root)
            }.getOrNull()
            if (!found.isNullOrBlank()) {
                return Jsoup.parse(found).wholeText()
            }
        }
        return null
    }

    private fun findDescriptionInJson(el: com.google.gson.JsonElement): String? {
        if (el.isJsonObject) {
            val obj = el.asJsonObject
            val typeStr = obj.get("@type")?.toString().orEmpty()
            if (typeStr.contains("JobPosting", ignoreCase = true)) {
                val desc = obj.get("description")?.takeIf { it.isJsonPrimitive }?.asString
                if (!desc.isNullOrBlank()) return desc
            }
            obj.get("@graph")?.let { findDescriptionInJson(it) }?.let { return it }
        } else if (el.isJsonArray) {
            for (item in el.asJsonArray) {
                findDescriptionInJson(item)?.let { return it }
            }
        }
        return null
    }

    private fun extractReadableText(element: org.jsoup.nodes.Element?): String {
        if (element == null) return ""
        val blocks = element.select("h1, h2, h3, h4, p, li")
        if (blocks.isEmpty()) return element.text()
        return blocks
            .map { el ->
                val t = el.text().trim()
                if (el.tagName() == "li" && t.isNotEmpty()) "• $t" else t
            }
            .filter { it.length >= 3 }
            .distinct()
            .joinToString("\n")
    }

    private fun normalizeParagraphs(raw: String): String =
        raw.replace("\r\n", "\n")
            .replace('\r', '\n')
            .lines()
            .map { it.trim().replace(Regex("""[ \t]+"""), " ") }
            .filter { it.isNotEmpty() }
            .joinToString("\n\n")
}
