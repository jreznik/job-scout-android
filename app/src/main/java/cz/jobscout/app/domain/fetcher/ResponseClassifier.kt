package cz.jobscout.app.domain.fetcher

import cz.jobscout.app.data.model.PortalId

/**
 * Classifies HTTP responses and HTML bodies to distinguish valid empty searches
 * from blocks (403/429/503), Cloudflare/CAPTCHA challenges, login walls,
 * malformed/truncated HTML, and silent layout drift.
 */
object ResponseClassifier {

    private val CAPTCHA_MARKERS = listOf(
        "just a moment...",
        "just a moment",
        "cf-browser-verification",
        "cf-challenge",
        "challenge-platform",
        "attention required! | cloudflare",
        "checking your browser",
        "enable javascript and cookies to continue",
        "g-recaptcha",
        "hcaptcha",
        "captcha",
        "unusual traffic",
        "verify you are human",
        "are you a robot",
        "ddos-guard",
        "bot protection",
        "access denied"
    )

    private val LOGIN_WALL_MARKERS = listOf(
        "authwall",
        "/uas/login",
        "sign in to view",
        "sign in to linkedin",
        "join linkedin",
        "přihlaste se pro zobrazení",
        "pro zobrazení nabídek se přihlaste",
        "musíte být přihlášeni",
        "session expired"
    )

    private val EMPTY_RESULT_MARKERS = listOf(
        "žádné nabídky",
        "nenalezeny žádné",
        "nenašli jsme žádné",
        "nebyla nalezena žádná",
        "žádné výsledky",
        "0 nabídek",
        "0 výsledků",
        "0 pracovních nabídek",
        "bohužel jsme nenašli",
        "zkuste upravit filtr",
        "no matching jobs",
        "no jobs found",
        "didn't match any jobs",
        "did not match any jobs",
        "0 jobs found",
        "momentálně nemáme žádné volné pozice",
        "aktuálně nemáme otevřené pozice",
        "aktuálně nemáme žádné",
        "žádné volné pozice",
        "žádná pracovní nabídka",
        "nenašli jsme žádnou pozici",
        "momentálně nenabízíme",
        "0 pozic",
        "0 volných pozic",
        "není žádná pozice"
    )

    private val JOB_SIGNAL_KEYWORDS = listOf(
        "mzda", "kč", "úvazek", "plný úvazek", "zkrácený úvazek",
        "nabídka práce", "pracovní pozice", "volná místa", "volné pozice",
        "home office", "zaměstnavatel", "nástup", "apply now", "full-time", "salary"
    )

    /**
     * Pre-parse classification of HTTP status and raw body.
     * Returns null when the response looks parseable and should proceed to Tier 1/2/3.
     */
    fun classifyBeforeParse(
        httpStatus: Int,
        body: String,
        portal: PortalId? = null
    ): ParseFailureReason? {
        if (httpStatus == 403) return ParseFailureReason.HTTP_403_BLOCKED
        if (httpStatus == 429) return ParseFailureReason.HTTP_429_RATE_LIMIT
        if (httpStatus == 503) return ParseFailureReason.HTTP_503_UNAVAILABLE
        if (httpStatus >= 400) return ParseFailureReason.HTTP_ERROR

        val trimmed = body.trim()
        if (trimmed.isEmpty()) return ParseFailureReason.MALFORMED_HTML

        val sample = trimmed.take(12_000).lowercase()

        // Explicit Cloudflare / CAPTCHA / bot challenge detection
        if (isCaptchaOrBotChallenge(sample, trimmed.length)) {
            return ParseFailureReason.CAPTCHA_CHALLENGE
        }

        // Login wall detection (especially LinkedIn authwall or forced login pages)
        if (isLoginWall(sample, portal)) {
            return ParseFailureReason.LOGIN_WALL
        }

        // Malformed / severely truncated HTML (ignore valid JSON or XML feeds)
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[") && !trimmed.startsWith("<?xml") && !trimmed.startsWith("<urlset")) {
            if (isMalformedHtml(trimmed)) {
                return ParseFailureReason.MALFORMED_HTML
            }
        }

        return null
    }

    /**
     * Post-parse classification when Tier 1 & Tier 2 produced 0 listings from an HTTP 200 HTML page.
     * Distinguishes valid empty search results from probable layout drift.
     */
    fun classifyZeroListings(html: String): ParseFailureReason {
        val lower = html.lowercase()
        if (EMPTY_RESULT_MARKERS.any { lower.contains(it) }) {
            return ParseFailureReason.EMPTY_RESULTS
        }
        val plainTextLen = html.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim().length
        val signalHits = JOB_SIGNAL_KEYWORDS.count { lower.contains(it) }
        return if (plainTextLen >= 250 && signalHits >= 2) {
            ParseFailureReason.LAYOUT_DRIFT
        } else if (plainTextLen < 40) {
            ParseFailureReason.MALFORMED_HTML
        } else {
            ParseFailureReason.EMPTY_RESULTS
        }
    }

    fun isCaptchaOrBotChallenge(lowerBody: String, fullBodyLength: Int = lowerBody.length): Boolean {
        if (lowerBody.contains("cf-browser-verification") ||
            lowerBody.contains("cf-challenge") ||
            lowerBody.contains("challenge-platform") ||
            lowerBody.contains("attention required! | cloudflare") ||
            lowerBody.contains("verify you are human") ||
            lowerBody.contains("unusual traffic") ||
            lowerBody.contains("ddos-guard")
        ) {
            return true
        }
        // "just a moment" + cloudflare / challenge / tiny page
        if (lowerBody.contains("just a moment") &&
            (lowerBody.contains("cloudflare") || lowerBody.contains("challenge") || lowerBody.length < 8_000)
        ) {
            return true
        }
        // Explicit captcha widgets on small challenge interstitials (large career pages often
        // embed Google reCAPTCHA scripts for newsletter/application forms and are not bot walls)
        val isSmallChallengePage = fullBodyLength < 45_000
        val hasCaptchaWidget = isSmallChallengePage && (
            lowerBody.contains("g-recaptcha") ||
                lowerBody.contains("hcaptcha") ||
                lowerBody.contains("captcha")
            )
        val hasAccessDenied = lowerBody.contains("access denied") && lowerBody.length < 4_000
        return hasCaptchaWidget || hasAccessDenied
    }

    fun isLoginWall(lowerBody: String, portal: PortalId?): Boolean {
        if (lowerBody.contains("authwall") || lowerBody.contains("/uas/login")) return true
        if (portal == PortalId.LINKEDIN &&
            (lowerBody.contains("sign in to linkedin") || lowerBody.contains("join linkedin")) &&
            !lowerBody.contains("base-card") &&
            !lowerBody.contains("job-search-card")
        ) {
            return true
        }
        val hits = LOGIN_WALL_MARKERS.count { lowerBody.contains(it) }
        return hits >= 1 && !lowerBody.contains("searchresultcard") && !lowerBody.contains("offer-card")
    }

    fun isMalformedHtml(trimmed: String): Boolean {
        // Null bytes or binary payload masquerading as HTML
        if (trimmed.indexOf('\u0000') >= 0) return true
        if (trimmed.length < 35) return true
        val hasAnyTag = trimmed.contains("<") && trimmed.contains(">")
        if (!hasAnyTag) return true
        // Severely truncated HTML: opens <html or <!doctype but has no closing tags at all and is tiny
        val lower = trimmed.lowercase()
        if ((lower.startsWith("<!doctype") || lower.startsWith("<html")) &&
            !lower.contains("</html>") && !lower.contains("</body>") && !lower.contains("</article>") &&
            !lower.contains("</a>") && trimmed.length < 300
        ) {
            return true
        }
        return false
    }
}
