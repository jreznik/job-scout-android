package cz.jobscout.app.domain.fetcher

import cz.jobscout.app.data.model.PortalId

enum class ParseTier(val labelCz: String) {
    TIER1_STRUCTURED("Strukturovaná data (API / JSON-LD / sitemap)"),
    TIER2_CSS("CSS selektory"),
    TIER3_LLM("AI parser (Gemma / Cloud)"),
    NONE("Nevyhodnoceno")
}

enum class ParseFailureReason(
    val labelCz: String,
    val descriptionCz: String,
    val isHardBlock: Boolean = false
) {
    NONE("V pořádku", "Zdroj funguje bez potíží", false),
    NETWORK("Chyba sítě", "Nepodařilo se připojit k serveru nebo vypršel časový limit.", false),
    HTTP_403_BLOCKED("Blokováno serverem (HTTP 403)", "Web odmítl požadavek — pravděpodobně ochrana proti botům.", true),
    HTTP_429_RATE_LIMIT("Omezení rychlosti (HTTP 429)", "Web dočasně omezil počet požadavků. Zdroj byl šetrně pozastaven.", true),
    HTTP_503_UNAVAILABLE("Server dočasně nedostupný (HTTP 503)", "Stránka je přetížená nebo probíhá údržba.", false),
    HTTP_ERROR("Chyba serveru", "Server vrátil neočekávaný chybový kód.", false),
    CAPTCHA_CHALLENGE("CAPTCHA / ověření prohlížeče", "Web vyžaduje ruční ověření (Cloudflare / CAPTCHA).", true),
    LOGIN_WALL("Přihlašovací zeď", "Stránka vyžaduje přihlášení ve vestavěném prohlížeči.", true),
    LAYOUT_DRIFT("Změna struktury stránky", "Stránka se načetla, ale změnila se její struktura a nepodařilo se vytěžit nabídky.", true),
    MALFORMED_HTML("Poškozená nebo neúplná data", "Server vrátil neúplné nebo nečitelné HTML.", false),
    EMPTY_RESULTS("Žádné nabídky", "Hledání proběhlo v pořádku, ale aktuálně nebyly nalezeny žádné odpovídající nabídky.", false),
    TIER3_MODEL_NOT_INSTALLED("Chybí lokální AI model", "Záložní AI parser (Gemma 4) zatím není stažený.", false);

    val isFailure: Boolean
        get() = this != NONE && this != EMPTY_RESULTS && this != TIER3_MODEL_NOT_INSTALLED
}

data class SelectorRuleSet(
    val parserVersion: Int = 1,
    val cardSelectors: List<String> = emptyList(),
    val linkSelectors: List<String> = emptyList(),
    val titleSelectors: List<String> = emptyList(),
    val companySelectors: List<String> = emptyList(),
    val locationSelectors: List<String> = emptyList(),
    val salarySelectors: List<String> = emptyList(),
    val publishedSelectors: List<String> = emptyList(),
    val snippetSelectors: List<String> = emptyList(),
    val agencyBadgeSelectors: List<String> = emptyList(),
    val directBadgeSelectors: List<String> = emptyList(),
    val jobUrlHints: List<String> = emptyList()
)

data class ParseResult(
    val sourceId: String,
    val listings: List<ParsedJobListing>,
    val tierUsed: ParseTier,
    val failureReason: ParseFailureReason = ParseFailureReason.NONE,
    val httpStatus: Int? = null,
    val diagnostics: String = "",
    val durationMs: Long = 0L
) {
    val isSuccess: Boolean
        get() = !failureReason.isFailure
}
