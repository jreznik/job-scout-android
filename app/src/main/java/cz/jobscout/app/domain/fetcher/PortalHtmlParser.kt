package cz.jobscout.app.domain.fetcher

import cz.jobscout.app.data.model.PortalId
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.security.MessageDigest

data class ParsedJobListing(
    val id: String,
    val portalId: PortalId,
    val title: String,
    val company: String,
    val location: String,
    val salaryText: String,
    val url: String,
    val snippet: String,
    val publishedText: String
)

object PortalHtmlParser {

    fun parse(portal: PortalId, html: String, baseUrl: String): List<ParsedJobListing> {
        if (html.isBlank()) return emptyList()
        val doc = Jsoup.parse(html, baseUrl)

        val cardSelectors = when (portal) {
            PortalId.JOBS_CZ -> listOf("article.SearchResultCard", "article[data-test='serp-card']", "article")
            PortalId.PRACE_CZ -> listOf("li.search-result__advert", "article.search-result__advert", "article")
            PortalId.JENPRACE_CZ -> listOf("article.offer-card", "div.offer-item", "article")
            PortalId.LINKEDIN -> listOf("div.base-card", "li.jobs-search-results__list-item", "div.job-search-card")
            PortalId.INDEED_CZ -> listOf("div.job_seen_beacon", "td.resultContent", "div.cardOutline")
            PortalId.JOOBLE -> listOf("article[data-test-name='_jobCard']", "article")
            PortalId.PROFESIA_CZ -> listOf("li.list-row", "article.offer")
            PortalId.VOLNAMISTA_CZ -> listOf("article.job-item", "div.job-card", "article")
            PortalId.PRACE_ZA_ROHEM -> listOf("article", "div.job-card")
        }

        val cards = cardSelectors.asSequence()
            .map { sel -> doc.select(sel) }
            .firstOrNull { it.isNotEmpty() }
            ?: emptyList()

        val results = mutableListOf<ParsedJobListing>()
        val seenIds = mutableSetOf<String>()

        for (card in cards) {
            val parsed = extractCard(portal, card) ?: continue
            if (seenIds.add(parsed.id)) {
                results += parsed
            }
        }

        // Graceful fallback: scan prominent job links if portal changed card markup
        if (results.isEmpty()) {
            val links = doc.select("a[href]")
            for (link in links) {
                val href = link.absUrl("href")
                val title = link.text().trim()
                if (title.length < 6 || title.length > 140) continue
                if (!looksLikeJobUrl(portal, href)) continue
                val parentText = link.parent()?.text()?.trim().orEmpty()
                val id = stableId(portal, href, title, "")
                if (seenIds.add(id)) {
                    results += ParsedJobListing(
                        id = id,
                        portalId = portal,
                        title = title,
                        company = "",
                        location = "",
                        salaryText = "",
                        url = normalizeUrl(href),
                        snippet = parentText.take(400),
                        publishedText = ""
                    )
                }
                if (results.size >= 30) break
            }
        }

        return results
    }

    private fun extractCard(portal: PortalId, card: Element): ParsedJobListing? {
        val linkEl = card.selectFirst(
            "h2 a[href], h3 a[href], a.SearchResultCard__titleLink[href], a.base-card__full-link[href], a[data-jk][href], a[href]"
        ) ?: return null

        val url = normalizeUrl(linkEl.absUrl("href"))
        if (url.isBlank() || !url.startsWith("http")) return null

        val title = firstNonBlank(
            card.selectFirst("h2, h3, .SearchResultCard__title, .base-search-card__title, .jobTitle")?.text(),
            linkEl.text()
        )
        if (title.length < 3) return null

        val company = firstNonBlank(
            card.selectFirst("[data-test='serp-card-company'], .SearchResultCard__footerItem, .base-search-card__subtitle, .companyName, .employer, [class*='company'], [class*='employer']")?.text()
        )

        val location = firstNonBlank(
            card.selectFirst("[data-test='serp-locality'], .job-search-card__location, .companyLocation, .location, [class*='locality'], [class*='location']")?.text()
        )

        val salaryText = firstNonBlank(
            card.selectFirst("[data-test='serp-salary'], .salary-snippet, .salary, [class*='salary'], [class*='wage'], [class*='mzda']")?.text()
        )

        val publishedText = firstNonBlank(
            card.selectFirst("time, [class*='date'], [class*='time']")?.text()
        )

        val snippet = card.text().replace(Regex("\\s+"), " ").trim().take(500)
        val id = stableId(portal, url, title, company)

        return ParsedJobListing(
            id = id,
            portalId = portal,
            title = title,
            company = company,
            location = location,
            salaryText = salaryText,
            url = url,
            snippet = snippet,
            publishedText = publishedText
        )
    }

    private fun looksLikeJobUrl(portal: PortalId, url: String): Boolean {
        val u = url.lowercase()
        return when (portal) {
            PortalId.JOBS_CZ -> u.contains("/rpd/") || u.contains("/pd/")
            PortalId.PRACE_CZ -> u.contains("/nabidka/")
            PortalId.JENPRACE_CZ -> u.contains("/nabidka/")
            PortalId.LINKEDIN -> u.contains("/jobs/view/")
            PortalId.INDEED_CZ -> u.contains("/viewjob") || u.contains("jk=")
            PortalId.JOOBLE -> u.contains("/desc/") || u.contains("/jdp/")
            PortalId.PROFESIA_CZ -> u.contains("/o") && u.contains("profesia.cz")
            PortalId.VOLNAMISTA_CZ -> u.contains("/detail") || u.contains("/nabidka")
            PortalId.PRACE_ZA_ROHEM -> u.contains("/nabidka/")
        }
    }

    fun normalizeUrl(raw: String): String {
        val clean = raw.trim().substringBefore("#")
        return clean.replace(Regex("[?&](utm_[^&]+|fbclid=[^&]+|refId=[^&]+|trackingId=[^&]+)"), "")
    }

    fun stableId(portal: PortalId, url: String, title: String, company: String): String {
        val key = if (url.isNotBlank()) {
            normalizeUrl(url).lowercase()
        } else {
            "${portal.id}|${title.lowercase().trim()}|${company.lowercase().trim()}"
        }
        val bytes = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        return bytes.take(12).joinToString("") { "%02x".format(it) }
    }

    private fun firstNonBlank(vararg values: String?): String =
        values.firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()
}
