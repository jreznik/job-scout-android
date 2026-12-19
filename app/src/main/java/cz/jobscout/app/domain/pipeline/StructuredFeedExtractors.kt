package cz.jobscout.app.domain.pipeline

import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.domain.fetcher.ParseTier
import cz.jobscout.app.domain.fetcher.ParsedJobListing
import cz.jobscout.app.domain.fetcher.PortalHtmlParser
import cz.jobscout.app.domain.fetcher.SelectorRuleSet
import cz.jobscout.app.domain.packs.JsonValue
import cz.jobscout.app.domain.packs.SimpleJson
import org.jsoup.Jsoup
import org.jsoup.parser.Parser

data class SitemapEntry(
    val url: String,
    val lastMod: String = ""
)

/**
 * Tier 1 structured feed extractors:
 * - schema.org/JobPosting JSON-LD
 * - XML job sitemaps (Lidl, Kaufland, Albert, AGEL, etc.)
 * - SmartRecruiters Posting API (Bosch ČR)
 * - Ashby Posting API (Gen Digital)
 * - Phenom embedded JSON (DHL, Thermo Fisher, Allianz)
 * - JSON HTML-fragment endpoint (Kofola)
 */
object StructuredFeedExtractors {

    fun extractJsonLdJobPostings(
        sourceId: String,
        portal: PortalId,
        html: String,
        baseUrl: String,
        defaultCompany: String = "",
        directEmployer: Boolean? = null
    ): List<ParsedJobListing> {
        if (html.isBlank()) return emptyList()
        val doc = Jsoup.parse(html, baseUrl)
        val scripts = doc.select("script[type='application/ld+json']")
        if (scripts.isEmpty()) return emptyList()

        val results = mutableListOf<ParsedJobListing>()
        val seenIds = mutableSetOf<String>()

        for (script in scripts) {
            val raw = script.data().trim().ifBlank { script.html().trim() }
            if (raw.isBlank()) continue
            val parsed = runCatching { SimpleJson.parse(raw) }.getOrNull() ?: continue
            val candidates = collectJobPostingObjects(parsed)
            for (obj in candidates) {
                val listing = jobPostingObjToListing(
                    sourceId = sourceId,
                    portal = portal,
                    obj = obj,
                    baseUrl = baseUrl,
                    defaultCompany = defaultCompany,
                    directEmployer = directEmployer
                ) ?: continue
                if (seenIds.add(listing.id)) {
                    results += listing
                }
            }
        }
        return results
    }

    private fun collectJobPostingObjects(node: JsonValue): List<JsonValue.Obj> {
        val out = mutableListOf<JsonValue.Obj>()
        when (node) {
            is JsonValue.Arr -> node.items.forEach { out += collectJobPostingObjects(it) }
            is JsonValue.Obj -> {
                val typeVal = node.entries["@type"]
                val isJobPosting = when (typeVal) {
                    is JsonValue.Str -> typeVal.value.equals("JobPosting", ignoreCase = true)
                    is JsonValue.Arr -> typeVal.items.any {
                        (it as? JsonValue.Str)?.value.equals("JobPosting", ignoreCase = true)
                    }
                    else -> false
                }
                if (isJobPosting) {
                    out += node
                }
                val graph = node.arr("@graph")
                if (graph != null) {
                    graph.items.forEach { out += collectJobPostingObjects(it) }
                }
            }
            else -> Unit
        }
        return out
    }

    private fun jobPostingObjToListing(
        sourceId: String,
        portal: PortalId,
        obj: JsonValue.Obj,
        baseUrl: String,
        defaultCompany: String,
        directEmployer: Boolean?
    ): ParsedJobListing? {
        val title = obj.string("title")?.trim().orEmpty()
        if (title.length < 3) return null

        val url = PortalHtmlParser.normalizeUrl(
            obj.string("url")?.takeIf { it.startsWith("http") } ?: baseUrl
        )

        val orgObj = obj.obj("hiringOrganization")
        val company = orgObj?.string("name")?.trim()?.takeIf { it.isNotBlank() }
            ?: obj.string("hiringOrganization")?.trim()?.takeIf { it.isNotBlank() }
            ?: defaultCompany

        val location = extractJsonLdLocation(obj)
        val salaryText = extractJsonLdSalary(obj)
        val publishedText = obj.string("datePosted")?.trim().orEmpty()
        val rawDesc = obj.string("description").orEmpty()
        val cleanDesc = Jsoup.parse(rawDesc).text().replace(Regex("\\s+"), " ").trim()
        val isTelecommute = obj.string("jobLocationType")?.equals("TELECOMMUTE", ignoreCase = true) == true
        val snippet = buildString {
            if (isTelecommute) append("Home office / Remote · ")
            if (cleanDesc.isNotBlank()) append(cleanDesc)
            else append("$title $company $location $salaryText")
        }.trim().take(500)

        val id = PortalHtmlParser.stableId(sourceId, url, title, company)
        return ParsedJobListing(
            id = id,
            portalId = portal,
            title = title,
            company = company,
            location = location,
            salaryText = salaryText,
            url = url,
            snippet = snippet,
            publishedText = publishedText,
            sourceId = sourceId,
            isDirectEmployerHint = directEmployer,
            extractedByTier = ParseTier.TIER1_STRUCTURED
        )
    }

    private fun extractJsonLdLocation(obj: JsonValue.Obj): String {
        val locNode = obj.entries["jobLocation"]
        val locObj = when (locNode) {
            is JsonValue.Obj -> locNode
            is JsonValue.Arr -> locNode.items.firstOrNull { it is JsonValue.Obj } as? JsonValue.Obj
            else -> null
        }
        val address = locObj?.obj("address")
        val locality = address?.string("addressLocality")?.trim().orEmpty()
        val region = address?.string("addressRegion")?.trim().orEmpty()
        return listOf(locality, region).filter { it.isNotBlank() }.distinct().joinToString(", ")
    }

    private fun extractJsonLdSalary(obj: JsonValue.Obj): String {
        val baseSalary = obj.obj("baseSalary") ?: return ""
        val currency = baseSalary.string("currency") ?: "CZK"
        val valueObj = baseSalary.obj("value")
        val minVal = valueObj?.int("minValue") ?: valueObj?.int("value")
        val maxVal = valueObj?.int("maxValue")
        val unit = when (currency.uppercase()) {
            "CZK" -> "Kč"
            "EUR" -> "EUR"
            else -> currency
        }
        return when {
            minVal != null && maxVal != null && maxVal > minVal -> "$minVal - $maxVal $unit"
            minVal != null -> "$minVal $unit"
            maxVal != null -> "do $maxVal $unit"
            else -> ""
        }
    }

    /**
     * Parses XML job sitemaps (<url><loc>...</loc><lastmod>...</lastmod></url>).
     */
    fun parseJobSitemapXml(xml: String, urlContainsFilter: String? = null): List<SitemapEntry> {
        if (xml.isBlank()) return emptyList()
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())
        val urls = doc.select("url")
        val out = mutableListOf<SitemapEntry>()
        val seen = mutableSetOf<String>()
        for (u in urls) {
            val loc = u.selectFirst("loc")?.text()?.trim().orEmpty()
            if (loc.isBlank() || !loc.startsWith("http")) continue
            if (!urlContainsFilter.isNullOrBlank() && !loc.contains(urlContainsFilter, ignoreCase = true)) {
                continue
            }
            if (seen.add(loc)) {
                val lastMod = u.selectFirst("lastmod")?.text()?.trim().orEmpty()
                out += SitemapEntry(url = loc, lastMod = lastMod)
            }
        }
        return out
    }

    /**
     * SmartRecruiters public Posting API (e.g. Bosch ČR):
     * GET https://api.smartrecruiters.com/v1/companies/{company}/postings?country=cz
     */
    fun parseSmartRecruitersJson(
        sourceId: String,
        json: String,
        companyName: String,
        portal: PortalId = PortalId.JOBS_CZ
    ): List<ParsedJobListing> {
        val root = SimpleJson.parseObjectOrNull(json) ?: return emptyList()
        val content = root.arr("content") ?: return emptyList()
        val out = mutableListOf<ParsedJobListing>()
        for (item in content.items) {
            val obj = item as? JsonValue.Obj ?: continue
            val title = obj.string("name")?.trim().orEmpty()
            if (title.length < 3) continue
            val idRaw = obj.string("id").orEmpty()
            val companyIdentifier = obj.obj("company")?.string("identifier") ?: ""
            val url = obj.string("ref")?.takeIf { it.startsWith("http") && !it.contains("api.smartrecruiters.com") }
                ?: if (companyIdentifier.isNotBlank() && idRaw.isNotBlank()) {
                    "https://jobs.smartrecruiters.com/$companyIdentifier/$idRaw"
                } else {
                    "https://jobs.smartrecruiters.com/$idRaw"
                }
            val locObj = obj.obj("location")
            val city = locObj?.string("city").orEmpty()
            val region = locObj?.string("region").orEmpty()
            val remote = locObj?.bool("remote") == true
            val location = listOf(city, region).filter { it.isNotBlank() }.joinToString(", ")
            val published = obj.string("releasedDate").orEmpty()
            val dept = obj.obj("department")?.string("label").orEmpty()
            val empType = obj.obj("typeOfEmployment")?.string("label").orEmpty()
            val snippet = listOfNotNull(
                dept.takeIf { it.isNotBlank() },
                empType.takeIf { it.isNotBlank() },
                if (remote) "Home office / Remote" else null
            ).joinToString(" · ")
            out += ParsedJobListing(
                id = PortalHtmlParser.stableId(sourceId, url, title, companyName),
                portalId = portal,
                title = title,
                company = companyName,
                location = location,
                salaryText = "",
                url = PortalHtmlParser.normalizeUrl(url),
                snippet = snippet,
                publishedText = published,
                sourceId = sourceId,
                isDirectEmployerHint = true,
                extractedByTier = ParseTier.TIER1_STRUCTURED
            )
        }
        return out
    }

    /**
     * Ashby public Posting API (e.g. Gen Digital):
     * GET https://api.ashbyhq.com/posting-api/job-board/{board}
     */
    fun parseAshbyJson(
        sourceId: String,
        json: String,
        companyName: String,
        countryFilter: String? = "Czech",
        portal: PortalId = PortalId.JOBS_CZ
    ): List<ParsedJobListing> {
        val root = SimpleJson.parseObjectOrNull(json) ?: return emptyList()
        val jobs = root.arr("jobs") ?: return emptyList()
        val out = mutableListOf<ParsedJobListing>()
        for (item in jobs.items) {
            val obj = item as? JsonValue.Obj ?: continue
            val title = obj.string("title")?.trim().orEmpty()
            if (title.length < 3) continue
            val location = obj.string("location")?.trim().orEmpty()
            val isRemote = obj.bool("isRemote") == true
            if (!countryFilter.isNullOrBlank()) {
                val postal = obj.obj("address")?.obj("postalAddress")
                val addrCountry = postal?.string("addressCountry").orEmpty()
                val addrLocality = postal?.string("addressLocality").orEmpty()
                val combined = (location + " " + addrCountry + " " + addrLocality).lowercase()
                val filterLower = countryFilter.lowercase()
                val matchesCz = combined.contains(filterLower) ||
                    combined.contains("czech") || combined.contains("czechia") ||
                    combined.contains("česk") || combined.contains("prague") ||
                    combined.contains("praha") || combined.contains("brno") ||
                    combined.contains("ostrava") || combined.contains("plzeň") ||
                    combined.contains("plzen") || combined.contains("olomouc") ||
                    combined.contains("liberec") || combined.contains("hradec") ||
                    combined.contains("pardubice") || combined.contains("zlín") ||
                    combined.contains("zlin") || combined.contains("opatovice") ||
                    Regex("\\bcz\\b").containsMatchIn(combined)
                if (!matchesCz) continue
            }
            val url = obj.string("jobUrl") ?: obj.string("applyUrl") ?: continue
            val published = obj.string("publishedAt").orEmpty()
            val dept = obj.string("department").orEmpty()
            val empType = obj.string("employmentType").orEmpty()
            val snippet = listOfNotNull(
                dept.takeIf { it.isNotBlank() },
                empType.takeIf { it.isNotBlank() },
                if (isRemote) "Home office / Remote" else null
            ).joinToString(" · ")
            out += ParsedJobListing(
                id = PortalHtmlParser.stableId(sourceId, url, title, companyName),
                portalId = portal,
                title = title,
                company = companyName,
                location = location,
                salaryText = "",
                url = PortalHtmlParser.normalizeUrl(url),
                snippet = snippet,
                publishedText = published,
                sourceId = sourceId,
                isDirectEmployerHint = true,
                extractedByTier = ParseTier.TIER1_STRUCTURED
            )
        }
        return out
    }

    /**
     * Workday CXS JSON API (Red Hat, Zentiva):
     * POST https://{tenant}.wd{n}.myworkdayjobs.com/wday/cxs/{tenant}/{site}/jobs
     */
    fun parseWorkdayJson(
        sourceId: String,
        json: String,
        baseUrl: String,
        companyName: String,
        countryFilter: String? = "Czech",
        portal: PortalId = PortalId.JOBS_CZ
    ): List<ParsedJobListing> {
        val root = SimpleJson.parseObjectOrNull(json) ?: return emptyList()
        val postings = root.arr("jobPostings") ?: return emptyList()
        val origin = runCatching {
            val u = java.net.URI(baseUrl)
            u.scheme + "://" + u.host
        }.getOrDefault(baseUrl.substringBefore("/wday/"))
        val out = mutableListOf<ParsedJobListing>()
        for (item in postings.items) {
            val obj = item as? JsonValue.Obj ?: continue
            val title = obj.string("title")?.trim().orEmpty()
            if (title.length < 3) continue
            val location = obj.string("locationsText")?.trim().orEmpty()
            val externalPath = obj.string("externalPath")?.trim().orEmpty()
            if (!countryFilter.isNullOrBlank()) {
                val combined = (location + " " + externalPath).lowercase()
                val filterLower = countryFilter.lowercase()
                val matchesCz = combined.contains(filterLower) ||
                    combined.contains("czech") || combined.contains("czechia") ||
                    combined.contains("česk") || combined.contains("prague") ||
                    combined.contains("praha") || combined.contains("brno") ||
                    combined.contains("ostrava") || Regex("\\bcz\\b").containsMatchIn(combined)
                if (!matchesCz) continue
            }
            val url = when {
                externalPath.startsWith("http://") || externalPath.startsWith("https://") -> externalPath
                externalPath.isNotBlank() -> origin.trimEnd('/') + "/" + externalPath.trimStart('/')
                else -> baseUrl
            }
            val postedOn = obj.string("postedOn").orEmpty()
            val bullets = obj.arr("bulletFields")?.items
                ?.mapNotNull { (it as? JsonValue.Str)?.value?.trim()?.takeIf { s -> s.isNotBlank() } }
                .orEmpty()
            out += ParsedJobListing(
                id = PortalHtmlParser.stableId(sourceId, url, title, companyName),
                portalId = portal,
                title = title,
                company = companyName,
                location = location,
                salaryText = "",
                url = PortalHtmlParser.normalizeUrl(url),
                snippet = bullets.joinToString(" · ").take(300),
                publishedText = postedOn,
                sourceId = sourceId,
                isDirectEmployerHint = true,
                extractedByTier = ParseTier.TIER1_STRUCTURED
            )
        }
        return out
    }

    /**
     * Returns true when a structured JSON ATS API returned a valid JSON envelope
     * whose postings list is legitimately empty (or has 0 matches for the country filter),
     * so the pipeline classifies it as EMPTY_RESULTS instead of false LAYOUT_DRIFT.
     */
    /**
     * Alma Career / Teamio Capybara Career Pages GraphQL Widget JSON (*.jobs.cz):
     * POST https://api.capybara.lmc.cz/api/graphql/widget
     */
    fun parseTeamioCapybaraJson(
        sourceId: String,
        json: String,
        hostOrigin: String,
        companyName: String,
        portal: PortalId = PortalId.JOBS_CZ
    ): List<ParsedJobListing> {
        val root = SimpleJson.parseObjectOrNull(json) ?: return emptyList()
        val jobAdList = root.obj("data")?.obj("widget")?.obj("jobAdList") ?: return emptyList()
        val groupedRoot = jobAdList.obj("groupedJobAds") ?: return emptyList()

        val collectedAds = mutableListOf<JsonValue.Obj>()
        fun collectFromGroup(group: JsonValue.Obj) {
            group.arr("jobAds")?.items?.forEach { item ->
                (item as? JsonValue.Obj)?.let { collectedAds += it }
            }
            group.arr("groups")?.items?.forEach { sub ->
                (sub as? JsonValue.Obj)?.let { collectFromGroup(it) }
            }
        }
        collectFromGroup(groupedRoot)

        val origin = hostOrigin.trimEnd('/')
        val seenIds = linkedSetOf<String>()
        val out = mutableListOf<ParsedJobListing>()
        for (ad in collectedAds) {
            val adId = ad.string("id")?.trim().orEmpty()
            val title = ad.string("title")?.trim().orEmpty()
            if (title.length < 2) continue
            if (adId.isNotBlank() && !seenIds.add(adId)) continue

            val url = if (adId.isNotBlank()) "$origin/pd/$adId" else origin
            val locationsArr = ad.arr("locations")?.items.orEmpty()
            val locationParts = locationsArr.mapNotNull { loc ->
                val locObj = loc as? JsonValue.Obj ?: return@mapNotNull null
                val city = locObj.string("city")?.trim().orEmpty()
                val region = locObj.string("region")?.trim().orEmpty()
                listOf(city, region).filter { it.isNotBlank() }.distinct().joinToString(", ").takeIf { it.isNotBlank() }
            }.distinct()
            val location = locationParts.take(3).joinToString(" / ")

            val salaryObj = ad.obj("salary")
            val salaryText = if (salaryObj != null) {
                val min = (salaryObj.entries["min"] as? JsonValue.Num)?.value?.toLong()
                val max = (salaryObj.entries["max"] as? JsonValue.Num)?.value?.toLong()
                val currency = salaryObj.string("currency")?.takeIf { it.isNotBlank() } ?: "Kč"
                val curLabel = if (currency.equals("CZK", ignoreCase = true)) "Kč" else currency
                when {
                    min != null && max != null && min > 0 && max > 0 -> "$min – $max $curLabel"
                    min != null && min > 0 -> "od $min $curLabel"
                    max != null && max > 0 -> "do $max $curLabel"
                    else -> ""
                }
            } else ""

            val validFrom = ad.string("validFrom")?.trim().orEmpty().take(10)
            val teaser = ad.string("teaser")?.let { Jsoup.parse(it).text().replace(Regex("\\s+"), " ").trim() }.orEmpty()
            val snippet = teaser.ifBlank { listOf(companyName, location, salaryText).filter { it.isNotBlank() }.joinToString(" · ") }.take(400)

            out += ParsedJobListing(
                id = PortalHtmlParser.stableId(sourceId, url, title, companyName),
                portalId = portal,
                title = title,
                company = companyName,
                location = location,
                salaryText = salaryText,
                url = PortalHtmlParser.normalizeUrl(url),
                snippet = snippet,
                publishedText = validFrom,
                sourceId = sourceId,
                isDirectEmployerHint = true,
                extractedByTier = ParseTier.TIER1_STRUCTURED
            )
        }
        return out
    }

    /**
     * Oracle Cloud HCM Recruiting REST API (e.g. Honeywell ČR):
     * GET https://{host}/hcmRestApi/resources/latest/recruitingCEJobRequisitions?...
     */
    fun parseOracleOrcJson(
        sourceId: String,
        json: String,
        careersBaseUrl: String,
        companyName: String,
        countryFilter: String? = "Czech",
        portal: PortalId = PortalId.JOBS_CZ
    ): List<ParsedJobListing> {
        val root = SimpleJson.parseObjectOrNull(json) ?: return emptyList()
        val firstItem = root.arr("items")?.items?.firstOrNull() as? JsonValue.Obj ?: return emptyList()
        val reqs = firstItem.arr("requisitionList") ?: return emptyList()

        val cleanBase = careersBaseUrl.trimEnd('/')
        val out = mutableListOf<ParsedJobListing>()
        for (item in reqs.items) {
            val obj = item as? JsonValue.Obj ?: continue
            val reqId = obj.string("Id")?.trim().orEmpty()
            val title = obj.string("Title")?.trim().orEmpty()
            if (title.length < 3) continue

            val primaryLoc = obj.string("PrimaryLocation")?.trim().orEmpty()
            val countryCode = obj.string("PrimaryLocationCountry")?.trim().orEmpty()
            if (!countryFilter.isNullOrBlank()) {
                val combined = (primaryLoc + " " + countryCode).lowercase()
                val tokens = countryFilter.lowercase().split("|").map { it.trim() }.filter { it.isNotBlank() }
                val matches = tokens.any { combined.contains(it) } ||
                    combined.contains("czech") || combined.contains("česk") ||
                    combined.contains("prague") || combined.contains("praha") ||
                    combined.contains("brno") || combined.contains("ostrava") ||
                    countryCode.equals("CZ", ignoreCase = true)
                if (!matches) continue
            }

            val url = if (reqId.isNotBlank()) {
                val jobBase = cleanBase.removeSuffix("/jobs")
                "$jobBase/job/$reqId"
            } else cleanBase
            val postedDate = obj.string("PostedDate")?.trim().orEmpty()
            val desc = obj.string("ShortDescriptionStr")?.let { Jsoup.parse(it).text().replace(Regex("\\s+"), " ").trim() }.orEmpty()

            out += ParsedJobListing(
                id = PortalHtmlParser.stableId(sourceId, url, title, companyName),
                portalId = portal,
                title = title,
                company = companyName,
                location = primaryLoc,
                salaryText = "",
                url = PortalHtmlParser.normalizeUrl(url),
                snippet = desc.ifBlank { listOf(companyName, primaryLoc).filter { it.isNotBlank() }.joinToString(" · ") }.take(400),
                publishedText = postedDate,
                sourceId = sourceId,
                isDirectEmployerHint = true,
                extractedByTier = ParseTier.TIER1_STRUCTURED
            )
        }
        return out
    }

    fun isValidEmptyJsonFeed(adapterType: String, rawBody: String): Boolean {
        val root = SimpleJson.parseObjectOrNull(rawBody) ?: return false
        return when (adapterType) {
            "ashby" -> root.arr("jobs") != null
            "smartrecruiters" -> root.arr("content") != null
            "workday" -> root.arr("jobPostings") != null
            "teamio_career_pages" -> root.obj("data")?.obj("widget")?.obj("jobAdList") != null
            "oracle_orc" -> root.arr("items") != null
            else -> false
        }
    }

    /**
     * Phenom career sites (DHL, Thermo Fisher, Allianz) embed job lists in HTML scripts
     * inside eagerLoadRefineSearch.data.jobs or similar JSON blocks with jobSeqNo & title.
     */
    fun parsePhenomEmbeddedJson(
        sourceId: String,
        html: String,
        baseUrl: String,
        companyName: String,
        portal: PortalId = PortalId.JOBS_CZ
    ): List<ParsedJobListing> {
        if (html.isBlank()) return emptyList()
        val markerIdx = html.indexOf("eagerLoadRefineSearch")
        if (markerIdx < 0) return emptyList()
        val jobsKeyIdx = html.indexOf("\"jobs\"", markerIdx)
        if (jobsKeyIdx < 0) return emptyList()
        val arrayStart = html.indexOf('[', jobsKeyIdx)
        if (arrayStart < 0) return emptyList()
        val arrayJson = extractBalancedBracketSlice(html, arrayStart, '[', ']') ?: return emptyList()
        val arr = runCatching { SimpleJson.parse(arrayJson) as? JsonValue.Arr }.getOrNull() ?: return emptyList()

        val baseOrigin = baseUrl.substringBefore("/global").substringBefore("/eu").trimEnd('/')
        val out = mutableListOf<ParsedJobListing>()
        for (item in arr.items) {
            val obj = item as? JsonValue.Obj ?: continue
            val title = obj.string("title")?.trim().orEmpty()
            if (title.length < 3) continue
            val seqNo = obj.string("jobSeqNo") ?: obj.string("reqId") ?: ""
            val applyUrl = obj.string("applyUrl")
                ?: obj.string("url")
                ?: if (seqNo.isNotBlank()) "$baseOrigin/global/en/job/$seqNo" else baseUrl
            val city = obj.string("city").orEmpty()
            val country = obj.string("country").orEmpty()
            val location = listOf(city, country).filter { it.isNotBlank() }.joinToString(", ")
            val published = obj.string("postedDate").orEmpty()
            val category = obj.string("category").orEmpty()
            val snippet = listOfNotNull(
                category.takeIf { it.isNotBlank() },
                obj.string("type")?.takeIf { it.isNotBlank() }
            ).joinToString(" · ")

            out += ParsedJobListing(
                id = PortalHtmlParser.stableId(sourceId, applyUrl, title, companyName),
                portalId = portal,
                title = title,
                company = companyName,
                location = location,
                salaryText = "",
                url = PortalHtmlParser.normalizeUrl(applyUrl),
                snippet = snippet,
                publishedText = published,
                sourceId = sourceId,
                isDirectEmployerHint = true,
                extractedByTier = ParseTier.TIER1_STRUCTURED
            )
        }
        return out
    }

    /**
     * JSON endpoint returning an HTML fragment (e.g. Kofola /kariera/filter?page=1 -> { "html": "...", "count": 21 }).
     */
    fun parseJsonHtmlFragment(
        sourceId: String,
        json: String,
        baseUrl: String,
        rules: SelectorRuleSet,
        companyName: String,
        portal: PortalId = PortalId.JOBS_CZ
    ): List<ParsedJobListing> {
        val root = SimpleJson.parseObjectOrNull(json) ?: return emptyList()
        val htmlFragment = root.string("html")?.takeIf { it.isNotBlank() } ?: return emptyList()
        return PortalHtmlParser.parseWithRules(
            sourceId = sourceId,
            portal = portal,
            html = htmlFragment,
            baseUrl = baseUrl,
            rules = rules,
            defaultCompany = companyName,
            defaultDirectEmployer = true
        ).map { it.copy(extractedByTier = ParseTier.TIER1_STRUCTURED) }
    }

    private fun extractBalancedBracketSlice(text: String, startIndex: Int, open: Char, close: Char): String? {
        var depth = 0
        var inString = false
        var escaped = false
        for (i in startIndex until text.length) {
            val ch = text[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
            } else {
                when (ch) {
                    '"' -> inString = true
                    open -> depth++
                    close -> {
                        depth--
                        if (depth == 0) {
                            return text.substring(startIndex, i + 1)
                        }
                    }
                }
            }
        }
        return null
    }
}
