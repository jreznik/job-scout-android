package cz.jobscout.app.domain.fetcher

import cz.jobscout.app.data.model.PortalId
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.security.MessageDigest
import java.text.Normalizer

data class ParsedJobListing(
    val id: String,
    val portalId: PortalId,
    val title: String,
    val company: String,
    val location: String,
    val salaryText: String,
    val url: String,
    val snippet: String,
    val publishedText: String,
    val sourceId: String = portalId.id,
    val isDirectEmployerHint: Boolean? = null,
    val extractedByTier: ParseTier = ParseTier.TIER2_CSS,
    /** Label of the AI model that extracted this listing (Tier 3 only); empty = deterministic. */
    val aiModelUsed: String = ""
)

object PortalHtmlParser {

    /**
     * Hardened multi-selector rules for all 9 supported Czech/international job portals.
     * Each field has ordered fallback selectors so minor markup changes do not break extraction.
     */
    fun defaultRulesFor(portal: PortalId): SelectorRuleSet = when (portal) {
        PortalId.JOBS_CZ -> SelectorRuleSet(
            parserVersion = 2,
            cardSelectors = listOf(
                "article.SearchResultCard",
                "article[data-test='serp-card']",
                "article[data-jobad-id]",
                "div.SearchResultCard",
                "article"
            ),
            linkSelectors = listOf(
                "a.SearchResultCard__titleLink[href]",
                "h2 a[href]",
                "h3 a[href]",
                "a[data-test='serp-card-title'][href]",
                "a[href*='/rpd/']",
                "a[href*='/pd/']",
                "a[href]"
            ),
            titleSelectors = listOf(
                "h2.SearchResultCard__title",
                ".SearchResultCard__title",
                "[data-test='serp-card-title']",
                "h2",
                "h3"
            ),
            companySelectors = listOf(
                "[data-test='serp-card-company']",
                "span[translate='no']",
                ".SearchResultCard__footerItem:first-of-type",
                ".SearchResultCard__company",
                "[class*='company']",
                "[class*='employer']"
            ),
            locationSelectors = listOf(
                "[data-test='serp-locality']",
                "li[data-test='serp-locality']",
                ".SearchResultCard__footerItem[data-test='serp-locality']",
                ".SearchResultCard__locality",
                "[class*='locality']",
                "[class*='location']"
            ),
            salarySelectors = listOf(
                "[data-test='serp-salary']",
                ".Tag--success",
                ".SearchResultCard__salary",
                "[class*='salary']",
                "[class*='mzda']"
            ),
            publishedSelectors = listOf(
                "time",
                "[data-test='serp-card-date']",
                ".SearchResultCard__status",
                "[class*='date']"
            ),
            snippetSelectors = listOf(
                ".SearchResultCard__body",
                ".SearchResultCard__perex",
                "p"
            ),
            agencyBadgeSelectors = listOf("[data-test='agency-badge']", ".Tag--agency"),
            directBadgeSelectors = listOf("[data-test='direct-employer']", ".Tag--direct"),
            jobUrlHints = listOf("/rpd/", "/pd/")
        )

        PortalId.PRACE_CZ -> SelectorRuleSet(
            parserVersion = 2,
            cardSelectors = listOf(
                "li.search-result__advert",
                "article.search-result__advert",
                "div.search-result__advert",
                "article[data-advert-id]",
                "article"
            ),
            linkSelectors = listOf(
                "a.search-result__advert__title__link[href]",
                "h3 a[href]",
                "h2 a[href]",
                "a[href*='/nabidka/']",
                "a[href]"
            ),
            titleSelectors = listOf(
                "h3.search-result__advert__title",
                ".search-result__advert__title",
                "h3",
                "h2"
            ),
            companySelectors = listOf(
                ".search-result__advert__company",
                "[data-test='advert-company']",
                ".company",
                "[class*='company']",
                "[class*='employer']"
            ),
            locationSelectors = listOf(
                ".search-result__advert__locality",
                "[data-test='advert-locality']",
                ".locality",
                "[class*='locality']",
                "[class*='location']"
            ),
            salarySelectors = listOf(
                ".search-result__advert__salary",
                "[data-test='advert-salary']",
                ".salary",
                "[class*='salary']",
                "[class*='mzda']"
            ),
            publishedSelectors = listOf(
                ".search-result__advert__valid-from",
                "time",
                "[class*='date']"
            ),
            snippetSelectors = listOf(".search-result__advert__perex", "p"),
            jobUrlHints = listOf("/nabidka/")
        )

        PortalId.JENPRACE_CZ -> SelectorRuleSet(
            parserVersion = 2,
            cardSelectors = listOf(
                "article.offer-card",
                "div.offer-item",
                "div.offer",
                "article[data-offer-id]",
                "article"
            ),
            linkSelectors = listOf(
                "a.offer-card__title[href]",
                "h2 a[href]",
                "h3 a[href]",
                "a[href*='/nabidka/']",
                "a[href]"
            ),
            titleSelectors = listOf(
                ".offer-card__title",
                ".offer-title",
                "h2",
                "h3"
            ),
            companySelectors = listOf(
                ".offer-card__company",
                ".company",
                ".employer",
                "[class*='company']",
                "[class*='employer']"
            ),
            locationSelectors = listOf(
                ".offer-card__location",
                ".location",
                ".locality",
                "[class*='location']",
                "[class*='locality']"
            ),
            salarySelectors = listOf(
                ".offer-card__salary",
                ".salary",
                "[class*='salary']",
                "[class*='mzda']",
                "[class*='wage']"
            ),
            publishedSelectors = listOf("time", ".offer-card__date", "[class*='date']"),
            snippetSelectors = listOf(".offer-card__perex", ".offer-description", "p"),
            jobUrlHints = listOf("/nabidka/")
        )

        PortalId.LINKEDIN -> SelectorRuleSet(
            parserVersion = 2,
            cardSelectors = listOf(
                "div.base-card",
                "li.jobs-search-results__list-item",
                "div.job-search-card",
                "div.base-search-card"
            ),
            linkSelectors = listOf(
                "a.base-card__full-link[href]",
                "a.job-card-list__title[href]",
                "a[href*='/jobs/view/']",
                "h3 a[href]",
                "h2 a[href]",
                "a[href]"
            ),
            titleSelectors = listOf(
                ".base-search-card__title",
                "h3.base-search-card__title",
                ".job-card-list__title",
                "h3",
                "h2"
            ),
            companySelectors = listOf(
                ".base-search-card__subtitle",
                "h4.base-search-card__subtitle",
                ".job-card-container__company-name",
                "[class*='company']"
            ),
            locationSelectors = listOf(
                ".job-search-card__location",
                ".job-card-container__metadata-item",
                "[class*='location']"
            ),
            salarySelectors = listOf(
                ".job-search-card__salary-info",
                "[class*='salary']"
            ),
            publishedSelectors = listOf(
                "time.job-search-card__listdate",
                "time.job-search-card__listdate--new",
                "time"
            ),
            snippetSelectors = listOf(".job-search-card__snippet", "p"),
            jobUrlHints = listOf("/jobs/view/")
        )

        PortalId.INDEED_CZ -> SelectorRuleSet(
            parserVersion = 2,
            cardSelectors = listOf(
                "div.job_seen_beacon",
                "td.resultContent",
                "div.cardOutline",
                "li.css-5lfssm"
            ),
            linkSelectors = listOf(
                "a.jcs-JobTitle[href]",
                "a[data-jk][href]",
                "h2.jobTitle a[href]",
                "h2 a[href]",
                "a[href*='/viewjob']",
                "a[href]"
            ),
            titleSelectors = listOf(
                "h2.jobTitle span[title]",
                "h2.jobTitle",
                ".jobTitle",
                "h2",
                "h3"
            ),
            companySelectors = listOf(
                "[data-testid='company-name']",
                ".companyName",
                "span.companyName",
                "[class*='company']"
            ),
            locationSelectors = listOf(
                "[data-testid='text-location']",
                ".companyLocation",
                "[class*='location']"
            ),
            salarySelectors = listOf(
                ".salary-snippet-container",
                ".salary-snippet",
                "[data-testid='attribute_snippet_testid']",
                "[class*='salary']"
            ),
            publishedSelectors = listOf(
                "span.date",
                "[data-testid='myJobsStateDate']",
                "time",
                "[class*='date']"
            ),
            snippetSelectors = listOf(".job-snippet", "div[class*='snippet']", "ul"),
            jobUrlHints = listOf("/viewjob", "jk=")
        )

        PortalId.JOOBLE -> SelectorRuleSet(
            parserVersion = 2,
            cardSelectors = listOf(
                "article[data-test-name='_jobCard']",
                "div[data-test-name='_jobCard']",
                "article.vacancy-card",
                "article"
            ),
            linkSelectors = listOf(
                "a[data-test-name='_jobTitle'][href]",
                "h2 a[href]",
                "h3 a[href]",
                "a[href*='/desc/']",
                "a[href*='/jdp/']",
                "a[href]"
            ),
            titleSelectors = listOf(
                "[data-test-name='_jobTitle']",
                "h2",
                "h3"
            ),
            companySelectors = listOf(
                "[data-test-name='_companyName']",
                ".company",
                "[class*='company']",
                "[class*='employer']"
            ),
            locationSelectors = listOf(
                "[data-test-name='_location']",
                ".location",
                "[class*='location']"
            ),
            salarySelectors = listOf(
                "[data-test-name='_salary']",
                ".salary",
                "[class*='salary']"
            ),
            publishedSelectors = listOf(
                "[data-test-name='_date']",
                "time",
                "[class*='date']"
            ),
            snippetSelectors = listOf("[data-test-name='_snippet']", "p"),
            jobUrlHints = listOf("/desc/", "/jdp/")
        )

        PortalId.PROFESIA_CZ -> SelectorRuleSet(
            parserVersion = 2,
            cardSelectors = listOf(
                "li.list-row",
                "article.offer",
                "div.offer-row",
                "li[data-offer-id]"
            ),
            linkSelectors = listOf(
                "h2 a[href]",
                "a.title[href]",
                "a[id^='offer'][href]",
                "a[href*='/O']",
                "a[href]"
            ),
            titleSelectors = listOf(
                "h2 a .title",
                ".title",
                "h2",
                "h3"
            ),
            companySelectors = listOf(
                "span.employer",
                ".employer",
                "[class*='company']"
            ),
            locationSelectors = listOf(
                "span.job-location",
                ".job-location",
                ".location",
                "[class*='location']"
            ),
            salarySelectors = listOf(
                "span.label-group a",
                ".salary",
                "[class*='salary']",
                "[class*='mzda']"
            ),
            publishedSelectors = listOf(
                "div.info",
                "time",
                "[class*='date']"
            ),
            snippetSelectors = listOf(".offer-description", "p"),
            jobUrlHints = listOf("/o", "/prace/")
        )

        PortalId.VOLNAMISTA_CZ -> SelectorRuleSet(
            parserVersion = 2,
            cardSelectors = listOf(
                "article.job-item",
                "div.job-card",
                "div.vacancy-item",
                "tr.job-row",
                "article"
            ),
            linkSelectors = listOf(
                "h2 a[href]",
                "h3 a[href]",
                "a.job-title[href]",
                "a[href*='/detail']",
                "a[href*='/nabidka']",
                "a[href]"
            ),
            titleSelectors = listOf(
                ".job-title",
                "h2",
                "h3"
            ),
            companySelectors = listOf(
                ".job-company",
                ".employer",
                ".company",
                "[class*='company']",
                "[class*='employer']"
            ),
            locationSelectors = listOf(
                ".job-location",
                ".location",
                ".locality",
                "[class*='location']",
                "[class*='locality']"
            ),
            salarySelectors = listOf(
                ".job-salary",
                ".salary",
                "[class*='salary']",
                "[class*='mzda']"
            ),
            publishedSelectors = listOf("time", ".job-date", "[class*='date']"),
            snippetSelectors = listOf(".job-perex", ".job-description", "p"),
            jobUrlHints = listOf("/detail", "/nabidka")
        )

        PortalId.PRACE_ZA_ROHEM -> SelectorRuleSet(
            parserVersion = 2,
            cardSelectors = listOf(
                "article.job-card",
                "div.job-card",
                "article[data-test='job-card']",
                "article"
            ),
            linkSelectors = listOf(
                "h2 a[href]",
                "h3 a[href]",
                "a[href*='/nabidka/']",
                "a[href]"
            ),
            titleSelectors = listOf(
                ".job-card__title",
                "h2",
                "h3"
            ),
            companySelectors = listOf(
                ".job-card__company",
                ".company",
                ".employer",
                "[class*='company']",
                "[class*='employer']"
            ),
            locationSelectors = listOf(
                ".job-card__locality",
                ".location",
                ".locality",
                "[class*='locality']",
                "[class*='location']"
            ),
            salarySelectors = listOf(
                ".job-card__salary",
                ".salary",
                "[class*='salary']",
                "[class*='mzda']"
            ),
            publishedSelectors = listOf("time", ".job-card__date", "[class*='date']"),
            snippetSelectors = listOf(".job-card__perex", "p"),
            jobUrlHints = listOf("/nabidka/")
        )
    }

    /**
     * Backward-compatible convenience entry point returning parsed listings.
     * Blocked, CAPTCHA, login-wall, or malformed pages ALWAYS return emptyList().
     */
    fun parse(portal: PortalId, html: String, baseUrl: String): List<ParsedJobListing> =
        parseDetailed(portal, html, baseUrl).listings

    /**
     * Detailed parse returning structured listings, tier used, and explicit failure classification.
     */
    fun parseDetailed(
        portal: PortalId,
        html: String,
        baseUrl: String,
        httpStatus: Int = 200,
        ruleOverride: SelectorRuleSet? = null
    ): ParseResult {
        val start = System.currentTimeMillis()
        val preFailure = ResponseClassifier.classifyBeforeParse(httpStatus, html, portal)
        if (preFailure != null) {
            return ParseResult(
                sourceId = portal.id,
                listings = emptyList(),
                tierUsed = ParseTier.NONE,
                failureReason = preFailure,
                httpStatus = httpStatus,
                diagnostics = "Pre-parse classification: ${preFailure.name}",
                durationMs = System.currentTimeMillis() - start
            )
        }

        val rules = ruleOverride ?: defaultRulesFor(portal)
        val listings = parseWithRules(
            sourceId = portal.id,
            portal = portal,
            html = html,
            baseUrl = baseUrl,
            rules = rules
        )

        if (listings.isNotEmpty()) {
            return ParseResult(
                sourceId = portal.id,
                listings = listings,
                tierUsed = ParseTier.TIER2_CSS,
                failureReason = ParseFailureReason.NONE,
                httpStatus = httpStatus,
                diagnostics = "Parsed ${listings.size} cards with parserVersion=${rules.parserVersion}",
                durationMs = System.currentTimeMillis() - start
            )
        }

        val zeroReason = ResponseClassifier.classifyZeroListings(html)
        return ParseResult(
            sourceId = portal.id,
            listings = emptyList(),
            tierUsed = ParseTier.TIER2_CSS,
            failureReason = zeroReason,
            httpStatus = httpStatus,
            diagnostics = "Zero cards matched (classified as ${zeroReason.name})",
            durationMs = System.currentTimeMillis() - start
        )
    }

    /**
     * Reusable CSS selector extractor driven by a versioned [SelectorRuleSet].
     * Used both by the 9 portals and by direct company career pages (html_list / recruitis).
     */
    fun parseWithRules(
        sourceId: String,
        portal: PortalId,
        html: String,
        baseUrl: String,
        rules: SelectorRuleSet,
        defaultCompany: String = "",
        defaultDirectEmployer: Boolean? = null
    ): List<ParsedJobListing> {
        if (html.isBlank()) return emptyList()
        val doc = Jsoup.parse(html, baseUrl)

        val cards = rules.cardSelectors.asSequence()
            .map { sel -> runCatching { doc.select(sel) }.getOrNull() }
            .firstOrNull { it != null && it.isNotEmpty() }
            ?: emptyList()

        val results = mutableListOf<ParsedJobListing>()
        val seenIds = mutableSetOf<String>()

        for (card in cards) {
            val parsed = extractCard(sourceId, portal, card, rules, defaultCompany, defaultDirectEmployer) ?: continue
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
                if (!looksLikeJobUrl(portal, href, rules.jobUrlHints)) continue
                if (isNonJobPromoOrBoilerplate(title, href)) continue
                val parentText = link.parent()?.text()?.trim().orEmpty()
                val normUrl = normalizeUrl(href)
                val id = stableId(sourceId, normUrl, title, defaultCompany)
                if (seenIds.add(id)) {
                    results += ParsedJobListing(
                        id = id,
                        portalId = portal,
                        title = title,
                        company = firstNonBlank(extractLabeledCompanyFallback(parentText), defaultCompany),
                        location = extractLabeledLocationFallback(parentText),
                        salaryText = extractSalaryFallback(parentText),
                        url = normUrl,
                        snippet = parentText.take(400),
                        publishedText = "",
                        sourceId = sourceId,
                        isDirectEmployerHint = defaultDirectEmployer ?: detectDirectEmployerHint(null, parentText, rules),
                        extractedByTier = ParseTier.TIER2_CSS
                    )
                }
                if (results.size >= 40) break
            }
        }

        return results
    }

    private fun extractCard(
        sourceId: String,
        portal: PortalId,
        card: Element,
        rules: SelectorRuleSet,
        defaultCompany: String,
        defaultDirectEmployer: Boolean?
    ): ParsedJobListing? {
        val linkEl = if (card.tagName().equals("a", ignoreCase = true) && card.hasAttr("href")) {
            card
        } else {
            selectFirstMatching(card, rules.linkSelectors + listOf("h2 a[href]", "h3 a[href]", "a[href]"))
        } ?: return null

        val url = normalizeUrl(linkEl.absUrl("href"))
        if (url.isBlank() || !url.startsWith("http")) return null

        val title = firstNonBlank(
            selectFirstText(card, rules.titleSelectors),
            linkEl.attr("title").takeIf { it.length >= 3 },
            linkEl.text()
        )
        if (title.length < 3) return null
        if (isNonJobPromoOrBoilerplate(title, url)) return null

        val cardText = card.text().replace(Regex("[\\s\\u00A0\\u202F\\u2009]+"), " ").trim()
        val rawSnippet = firstNonBlank(
            selectFirstText(card, rules.snippetSelectors),
            cardText
        ).replace(Regex("[\\s\\u00A0\\u202F\\u2009]+"), " ").trim().take(500)

        val company = firstNonBlank(
            selectFirstText(card, rules.companySelectors),
            extractLabeledCompanyFallback(cardText),
            defaultCompany
        )

        val location = firstNonBlank(
            selectFirstText(card, rules.locationSelectors),
            extractLabeledLocationFallback(cardText)
        )

        val salaryText = firstNonBlank(
            selectFirstText(card, rules.salarySelectors),
            extractSalaryFallback(cardText),
            extractSalaryFallback(rawSnippet)
        )

        val publishedText = selectFirstText(card, rules.publishedSelectors)
        val directHint = defaultDirectEmployer ?: detectDirectEmployerHint(card, rawSnippet, rules)
        val id = stableId(sourceId, url, title, company)

        return ParsedJobListing(
            id = id,
            portalId = portal,
            title = title,
            company = company,
            location = location,
            salaryText = salaryText,
            url = url,
            snippet = rawSnippet,
            publishedText = publishedText,
            sourceId = sourceId,
            isDirectEmployerHint = directHint,
            extractedByTier = ParseTier.TIER2_CSS
        )
    }

    private fun detectDirectEmployerHint(card: Element?, text: String, rules: SelectorRuleSet): Boolean? {
        if (card != null) {
            if (rules.directBadgeSelectors.isNotEmpty() && selectFirstMatching(card, rules.directBadgeSelectors) != null) {
                return true
            }
            if (rules.agencyBadgeSelectors.isNotEmpty() && selectFirstMatching(card, rules.agencyBadgeSelectors) != null) {
                return false
            }
        }
        val lower = text.lowercase()
        return when {
            lower.contains("přímý zaměstnavatel") || lower.contains("direct employer") -> true
            lower.contains("personální agentura") || lower.contains("obsazujeme pro klienta") || lower.contains("pro našeho klienta") -> false
            else -> null
        }
    }

    internal fun extractLabeledCompanyFallback(text: String): String {
        val normalized = text.replace(Regex("[\\s\\u00A0\\u202F\\u2009]+"), " ").trim()
        val m = Regex(
            "(?:Název firmy|Zaměstnavatel|Firma)\\s*:\\s*(.+?)(?=\\s+(?:Typ úvazku|Plat|Mzda|Lokalita|Možnost práce|Dnešní|Včerejší|Přidáno|Kontakt|Nástup|Směnnost|Vzdělání)(?:\\s*:|\\b)|$)",
            RegexOption.IGNORE_CASE
        ).find(normalized)
        return m?.groupValues?.getOrNull(1)?.trim()?.trimEnd(',', ';', '·', '-')?.take(120).orEmpty()
    }

    internal fun extractLabeledLocationFallback(text: String): String {
        val normalized = text.replace(Regex("[\\s\\u00A0\\u202F\\u2009]+"), " ").trim()
        val m = Regex(
            "(?:Lokalita|Místo výkonu práce)\\s*:\\s*(.+?)(?=\\s+(?:Název firmy|Zaměstnavatel|Firma|Typ úvazku|Plat|Mzda|Možnost práce|Dnešní|Včerejší|Přidáno)(?:\\s*:|\\b)|$)",
            RegexOption.IGNORE_CASE
        ).find(normalized)
        return m?.groupValues?.getOrNull(1)?.trim()?.trimEnd(',', ';', '·', '-')?.take(120).orEmpty()
    }

    internal fun extractSalaryFallback(text: String): String {
        val normalized = text.replace(Regex("[\\s\\u00A0\\u202F\\u2009]+"), " ").trim()
        val labeled = Regex(
            "(?:Plat|Mzda)\\s*:\\s*(.+?)(?=\\s+(?:Možnost práce|Typ úvazku|Lokalita|Název firmy|Zaměstnavatel|Směnnost|Vzdělání|Nástup|Dnešní|Včerejší|Přidáno)(?:\\s*:|\\b)|$)",
            RegexOption.IGNORE_CASE
        ).find(normalized)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        if (labeled.any { it.isDigit() }) {
            return labeled.take(80)
        }
        val m = Regex(
            "((?:od\\s+|až\\s+)?\\d{1,3}(?:[\\s\\u00A0\\u202F\\u2009]\\d{3})+(?:\\s*[-–—]\\s*\\d{1,3}(?:[\\s\\u00A0\\u202F\\u2009]\\d{3})+)?\\s*(?:Kč|CZK|EUR|€)(?:\\s*/\\s*(?:měsíc|mesic|měs\\.?|hod\\.?|hodinu|rok)|\\s+(?:měsíčně|hodinově))?)",
            RegexOption.IGNORE_CASE
        ).find(normalized)
        return m?.value?.trim().orEmpty()
    }

    private fun selectFirstMatching(root: Element, selectors: List<String>): Element? {
        for (sel in selectors) {
            if (sel.isBlank()) continue
            val el = runCatching { root.selectFirst(sel) }.getOrNull()
            if (el != null) return el
        }
        return null
    }

    private fun selectFirstText(root: Element, selectors: List<String>): String {
        for (sel in selectors) {
            if (sel.isBlank()) continue
            val el = runCatching { root.selectFirst(sel) }.getOrNull()
            val t = el?.text()?.trim()
            if (!t.isNullOrBlank()) return t
        }
        return ""
    }

    private fun looksLikeJobUrl(portal: PortalId, url: String, customHints: List<String>): Boolean {
        val u = url.lowercase()
        if (customHints.isNotEmpty()) {
            return customHints.any { hint -> u.contains(hint.lowercase()) }
        }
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
        return clean.replace(Regex("[?&](utm_[^&]+|fbclid=[^&]+|refId=[^&]+|trackingId=[^&]+|gclid=[^&]+)"), "")
    }

    fun stableId(portal: PortalId, url: String, title: String, company: String): String =
        stableId(portal.id, url, title, company)

    fun stableId(sourceId: String, url: String, title: String, company: String): String {
        val key = if (url.isNotBlank()) {
            normalizeUrl(url).lowercase()
        } else {
            "$sourceId|${title.lowercase().trim()}|${company.lowercase().trim()}"
        }
        val bytes = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        return bytes.take(12).joinToString("") { "%02x".format(it) }
    }

    private val NON_JOB_TITLE_PATTERNS = listOf(
        "nechte si zasilat",
        "hlidaci pes",
        "hlidaciho psa",
        "vytvorit hlidaciho",
        "nastavit hlidaciho",
        "dostavejte nove nabidky",
        "dostavat nove nabidky",
        "dostavejte upozorneni",
        "upozorneni na nove nabidky",
        "upozorneni na nove inzeraty",
        "upozorneni e-mailem",
        "upozorneni emailem",
        "novinky podle vasich kriterii",
        "novinky e-mailem",
        "novinky emailem",
        "novinky do e-mailu",
        "novinky do emailu",
        "prihlasit se k odberu",
        "odber novinek",
        "create job alert",
        "get job alerts",
        "save this search",
        "ulozit hledani",
        "ulozit toto hledani",
        "nahrat zivotopis",
        "nahrajte zivotopis",
        "vlozit zivotopis",
        "vlozte svuj zivotopis",
        "inzerujte u nas",
        "vlozit inzerat",
        "hledate zamestnance"
    )

    private val NON_JOB_URL_SEGMENTS = listOf(
        "/hlidaci-pes",
        "/job-alert",
        "/jobalert",
        "/agent/",
        "/newsletter",
        "/prihlaseni",
        "/registrace",
        "/login",
        "/signin",
        "/signup",
        "/ochrana-osobnich-udaju",
        "/podminky-pouziti",
        "/cookies"
    )

    fun isNonJobPromoOrBoilerplate(title: String, url: String, description: String = ""): Boolean {
        val normTitle = Normalizer.normalize(title.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (NON_JOB_TITLE_PATTERNS.any { normTitle.contains(it) }) {
            return true
        }
        val normUrlPath = url.lowercase().substringBefore("?").substringBefore("#")
        if (NON_JOB_URL_SEGMENTS.any { normUrlPath.contains(it) }) {
            return true
        }
        if (description.isNotBlank() && normTitle.length < 40) {
            val normDesc = Normalizer.normalize(description.lowercase(), Normalizer.Form.NFD)
                .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (NON_JOB_TITLE_PATTERNS.any { normDesc.contains(it) }) {
                return true
            }
        }
        return false
    }

    private fun firstNonBlank(vararg values: String?): String =
        values.firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()
}
