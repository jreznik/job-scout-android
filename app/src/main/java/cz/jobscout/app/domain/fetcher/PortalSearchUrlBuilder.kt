package cz.jobscout.app.domain.fetcher

import cz.jobscout.app.data.model.CzechRegion
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.JobField
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.data.model.TextNorm
import cz.jobscout.app.domain.packs.PortalSourceConfig
import java.net.URLEncoder

/**
 * Builds profile-aware search URLs for each Czech job portal from the active [FilterConfig],
 * so portals are queried for the user's actual fields, custom keywords, and locality
 * (instead of hardcoded v0.1 admin/finance URLs).
 */
object PortalSearchUrlBuilder {

    private val FIELD_QUERY_TERMS: Map<JobField, String> = mapOf(
        JobField.ADMIN to "administrativa",
        JobField.FINANCE to "finance účetnictví",
        JobField.IT to "IT vývoj",
        JobField.SALES to "obchod prodej",
        JobField.MARKETING to "marketing",
        JobField.HR to "HR personalistika",
        JobField.LOGISTICS to "logistika",
        JobField.PRODUCTION to "výroba technika",
        JobField.SUPPORT to "zákaznická podpora",
        JobField.MANAGEMENT to "management",
        JobField.HEALTH to "zdravotnictví",
        JobField.EDUCATION to "vzdělávání"
    )

    private val REGION_SLUGS: Map<CzechRegion, String> = mapOf(
        CzechRegion.PRAHA to "praha",
        CzechRegion.STREDOCESKY to "stredocesky-kraj",
        CzechRegion.JIHOCESKY to "jihocesky-kraj",
        CzechRegion.PLZENSKY to "plzensky-kraj",
        CzechRegion.KARLOVARSKY to "karlovarsky-kraj",
        CzechRegion.USTECKY to "ustecky-kraj",
        CzechRegion.LIBERECKY to "liberecky-kraj",
        CzechRegion.KRALOVEHRADECKY to "kralovehradecky-kraj",
        CzechRegion.PARDUBICKY to "pardubicky-kraj",
        CzechRegion.VYSOCINA to "kraj-vysocina",
        CzechRegion.JIHOMORAVSKY to "jihomoravsky-kraj",
        CzechRegion.OLOMOUCKY to "olomoucky-kraj",
        CzechRegion.ZLINSKY to "zlinsky-kraj",
        CzechRegion.MORAVSKOSLEZSKY to "moravskoslezsky-kraj"
    )

    private const val MAX_QUERY_TERMS = 3

    fun extractQueryTerms(config: FilterConfig): List<String> {
        // Prioritize explicit user keywords: mandatory -> custom positive -> field keywords
        val customTerms = (config.mustHaveKeywords + config.customPositiveKeywords + config.fieldKeywords)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { TextNorm.fold(it) }
        val fields = if (config.fieldFilterEnabled) config.fields() else emptyList()

        // When both field(s) and custom terms exist (e.g. IT + Compliance), build focused combined queries
        if (fields.isNotEmpty() && customTerms.isNotEmpty()) {
            val primaryField = when (fields.first()) {
                JobField.IT -> "IT"
                JobField.HR -> "HR"
                else -> FIELD_QUERY_TERMS[fields.first()]?.substringBefore(' ') ?: fields.first().label
            }
            val foldedPrimary = TextNorm.fold(primaryField)
            val combined = customTerms.take(MAX_QUERY_TERMS).map { kw ->
                if (TextNorm.fold(kw).contains(foldedPrimary)) kw
                else "$primaryField $kw".trim()
            }
            return combined.distinctBy { TextNorm.fold(it) }
        }

        if (customTerms.isNotEmpty()) {
            return customTerms.take(MAX_QUERY_TERMS)
        }

        if (fields.isNotEmpty()) {
            return fields.take(MAX_QUERY_TERMS).mapNotNull { FIELD_QUERY_TERMS[it] }
        }

        return emptyList()
    }

    fun buildLinkedInGuestSearchUrl(query: String, location: String, start: Int = 0): String {
        val qEnc = URLEncoder.encode(query, "UTF-8")
        val locEnc = URLEncoder.encode(location.ifBlank { "Czechia" }, "UTF-8")
        val safeStart = start.coerceAtLeast(0)
        return "https://www.linkedin.com/jobs-guest/jobs/api/seeMoreJobPostings/search?keywords=$qEnc&location=$locEnc&start=$safeStart"
    }

    fun buildUrls(
        portal: PortalId,
        config: FilterConfig?,
        packConfig: PortalSourceConfig? = null,
        hasLinkedInLoginCookie: Boolean = false
    ): List<String> {
        val fallback = packConfig?.searchUrls?.takeIf { it.isNotEmpty() } ?: portal.searchUrls
        if (portal == PortalId.LINKEDIN) {
            val queries = config?.let { extractQueryTerms(it) }.orEmpty()
            val locationLabel = config?.let { resolveLocationLabel(it) } ?: "Czechia"
            val primaryQuery = queries.firstOrNull().orEmpty()
            val guestUrl = buildLinkedInGuestSearchUrl(primaryQuery, locationLabel, start = 0)
            val webUrl = if (config != null && (queries.isNotEmpty() || resolveLocationSlug(config) != null)) {
                buildPortalUrl(portal, primaryQuery, resolveLocationSlug(config), locationLabel)
            } else {
                fallback.firstOrNull() ?: buildPortalUrl(portal, primaryQuery, null, locationLabel)
            }
            return if (hasLinkedInLoginCookie) {
                listOf(webUrl, guestUrl).distinct()
            } else {
                listOf(guestUrl, webUrl).distinct()
            }
        }
        if (config == null) return fallback

        val queries = extractQueryTerms(config)
        val locationSlug = resolveLocationSlug(config)
        val locationLabel = resolveLocationLabel(config)

        // If user has no fields/keywords AND no location restriction, keep pack/portal defaults
        if (queries.isEmpty() && locationSlug == null) return fallback

        val effectiveQueries = queries.ifEmpty { listOf("") }
        return effectiveQueries.take(MAX_QUERY_TERMS).map { q ->
            buildPortalUrl(portal, q, locationSlug, locationLabel)
        }.distinct()
    }

    private fun resolveLocationSlug(config: FilterConfig): String? {
        if (!config.locationFilterEnabled || config.wholeCzechia) return null
        val firstCity = config.localityCities.map { it.trim() }.firstOrNull { it.isNotEmpty() }
        if (firstCity != null) {
            return TextNorm.fold(firstCity).replace(Regex("[^a-z0-9]+"), "-").trim('-')
        }
        val firstRegion = config.regions().firstOrNull()
        if (firstRegion != null) return REGION_SLUGS[firstRegion]
        return null
    }

    private fun resolveLocationLabel(config: FilterConfig): String {
        if (!config.locationFilterEnabled || config.wholeCzechia) return "Czechia"
        val firstCity = config.localityCities.map { it.trim() }.firstOrNull { it.isNotEmpty() }
        if (firstCity != null) return firstCity
        val firstRegion = config.regions().firstOrNull()
        if (firstRegion != null) {
            return when (firstRegion) {
                CzechRegion.PRAHA -> "Praha"
                CzechRegion.VYSOCINA -> "Kraj Vysočina"
                else -> firstRegion.label + " kraj"
            }
        }
        return "Czechia"
    }

    private fun praceZaRohemLocationPath(locationSlug: String?): String = when (locationSlug) {
        "brno", "brno-mesto", "jihomoravsky-kraj" -> "/jihomoravsky/brno-mesto"
        "praha" -> "/hlavni-mesto-praha/praha"
        "ostrava", "ostrava-mesto", "moravskoslezsky-kraj" -> "/moravskoslezsky/ostrava-mesto"
        "plzen", "plzen-mesto", "plzensky-kraj" -> "/plzensky/plzen-mesto"
        "olomouc", "olomoucky-kraj" -> "/olomoucky/olomouc"
        "liberec", "liberecky-kraj" -> "/liberecky/liberec"
        "ceske-budejovice", "jihocesky-kraj" -> "/jihocesky/ceske-budejovice"
        "hradec-kralove", "kralovehradecky-kraj" -> "/kralovehradecky/hradec-kralove"
        "pardubice", "pardubicky-kraj" -> "/pardubicky/pardubice"
        "zlin", "zlinsky-kraj" -> "/zlinsky/zlin"
        "usti-nad-labem", "ustecky-kraj" -> "/ustecky/usti-nad-labem"
        else -> ""
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun buildPortalUrl(
        portal: PortalId,
        query: String,
        locationSlug: String?,
        locationLabel: String
    ): String {
        val qEnc = enc(query)
        val locEnc = enc(locationLabel)
        val pathLoc = if (!locationSlug.isNullOrBlank()) "$locationSlug/" else ""

        return when (portal) {
            PortalId.JOBS_CZ ->
                if (query.isNotBlank()) "https://www.jobs.cz/prace/$pathLoc?q%5B%5D=$qEnc"
                else "https://www.jobs.cz/prace/$pathLoc"

            PortalId.PRACE_CZ ->
                if (query.isNotBlank()) "https://www.prace.cz/nabidky/$pathLoc?q=$qEnc"
                else "https://www.prace.cz/nabidky/$pathLoc"

            PortalId.JENPRACE_CZ ->
                if (query.isNotBlank()) "https://www.jenprace.cz/nabidky/$pathLoc?q=$qEnc"
                else "https://www.jenprace.cz/nabidky/$pathLoc"

            PortalId.LINKEDIN ->
                "https://www.linkedin.com/jobs/search/?keywords=$qEnc&location=$locEnc"

            PortalId.INDEED_CZ ->
                "https://cz.indeed.com/jobs?q=$qEnc&l=$locEnc"

            PortalId.JOOBLE ->
                "https://cz.jooble.org/SearchResult?rgns=$locEnc&ukw=$qEnc"

            PortalId.PROFESIA_CZ ->
                if (query.isNotBlank()) "https://www.profesia.cz/prace/$pathLoc?search_anywhere=$qEnc"
                else "https://www.profesia.cz/prace/$pathLoc"

            PortalId.VOLNAMISTA_CZ -> {
                val locSegment = if (!locationSlug.isNullOrBlank()) "/$locationSlug" else ""
                if (query.isNotBlank()) "https://www.volnamista.cz/prace$locSegment?q=$qEnc"
                else "https://www.volnamista.cz/prace$locSegment"
            }

            PortalId.PRACE_ZA_ROHEM -> {
                val pzrPath = praceZaRohemLocationPath(locationSlug)
                if (query.isNotBlank()) "https://www.pracezarohem.cz/nabidky$pzrPath?q=$qEnc"
                else "https://www.pracezarohem.cz/nabidky$pzrPath"
            }
        }
    }
}
