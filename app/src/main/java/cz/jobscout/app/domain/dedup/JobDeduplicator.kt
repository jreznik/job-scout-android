package cz.jobscout.app.domain.dedup

import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.domain.fetcher.PortalHtmlParser
import cz.jobscout.app.domain.packs.JsonValue
import cz.jobscout.app.domain.packs.SimpleJson
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.text.Normalizer

data class MergedSource(
    val sourceId: String,
    val sourceName: String,
    val url: String,
    val postedAt: Long,
    val salaryText: String,
    val directEmployer: Boolean
)

/**
 * Multi-stage on-device cross-portal deduplication engine:
 * 1. URL canonicalization (strip tracking params, trailing slash, lowercase host) + aggregator redirect unwrapping.
 * 2. Normalized Czech identity key (company, title, city) — strip diacritics, legal forms, gender/noise suffixes.
 * 3. Fuzzy token Jaccard similarity within same normalized company & city/region inside a 30-day window.
 * 4. Metadata merge preferring direct employer copy over agency/aggregator copies + unified user state.
 */
object JobDeduplicator {
    private const val WINDOW_30_DAYS_MS = 30L * 86_400_000L
    private const val FUZZY_JACCARD_THRESHOLD = 0.65

    private val TRACKING_PARAM_PREFIXES = listOf("utm_", "mc_", "pk_", "hsa_")
    private val TRACKING_PARAMS = setOf(
        "fbclid", "gclid", "dclid", "msclkid", "yclid", "ref", "referrer",
        "source", "src", "campaign", "medium", "tracking", "trk", "si", "s"
    )
    private val REDIRECT_PARAMS = listOf("url", "u", "redirect", "target", "dest", "destination", "goto")

    private val LEGAL_SUFFIXES = Regex(
        """\b(spol\.?\s*s\s*r\.?\s*o\.?|s\.?\s*r\.?\s*o\.?|a\.?\s*s\.?|k\.?\s*s\.?|v\.?\s*o\.?\s*s\.?|s\.?\s*e\.?|o\.?\s*p\.?\s*s\.?|z\.?\s*s\.?|gmbh|ltd\.?|inc\.?|llc|ag|corp\.?)\b""",
        RegexOption.IGNORE_CASE
    )

    private val TITLE_GENDER_NOISE = Regex(
        """(\(\s*[mzžf]\s*/\s*[mzžf]\s*\)|\b[mzžf]\s*/\s*[mzžf]\b|/ka\b|-ka\b|/ky\b|\(i\s+absolvent[^)]*\))""",
        RegexOption.IGNORE_CASE
    )

    private val NON_ALNUM = Regex("""[^a-z0-9]+""")

    fun stripDiacritics(input: String): String {
        val normalized = Normalizer.normalize(input, Normalizer.Form.NFD)
        return normalized.replace(Regex("""\p{InCombiningDiacriticalMarks}+"""), "")
    }

    /** Stage 1: Unwrap aggregator redirects and canonicalize URL. */
    fun canonicalizeUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return ""
        val unwrapped = unwrapRedirect(trimmed)
        return runCatching {
            val uri = URI(unwrapped)
            val host = (uri.host ?: "").lowercase().removePrefix("www.")
            val path = (uri.rawPath ?: "").trimEnd('/').ifEmpty { "" }
            val query = uri.rawQuery
                ?.split("&")
                ?.filter { it.isNotBlank() }
                ?.mapNotNull { part ->
                    val idx = part.indexOf('=')
                    val key = (if (idx >= 0) part.substring(0, idx) else part).lowercase()
                    if (key in TRACKING_PARAMS || TRACKING_PARAM_PREFIXES.any { key.startsWith(it) }) {
                        null
                    } else {
                        part
                    }
                }
                ?.sorted()
                ?.joinToString("&")
                .orEmpty()
            val scheme = (uri.scheme ?: "https").lowercase()
            buildString {
                append(scheme).append("://").append(host).append(path)
                if (query.isNotEmpty()) append("?").append(query)
            }
        }.getOrElse { trimmed.lowercase().trimEnd('/') }
    }

    private fun unwrapRedirect(url: String): String {
        var current = url
        repeat(2) {
            val uri = runCatching { URI(current) }.getOrNull() ?: return current
            val query = uri.rawQuery ?: return current
            val params = query.split("&").mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) null
                else part.substring(0, idx).lowercase() to part.substring(idx + 1)
            }.toMap()
            val target = REDIRECT_PARAMS.firstNotNullOfOrNull { key ->
                params[key]?.let { encoded ->
                    runCatching { URLDecoder.decode(encoded, StandardCharsets.UTF_8.name()) }.getOrNull()
                }?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            }
            if (target != null && target != current) {
                current = target
            } else {
                return current
            }
        }
        return current
    }

    fun normalizeCompany(company: String): String {
        val plain = stripDiacritics(company).lowercase()
        val withoutLegal = LEGAL_SUFFIXES.replace(plain, " ")
        return NON_ALNUM.replace(withoutLegal, " ").trim()
    }

    fun normalizeCity(location: String): String {
        val plain = stripDiacritics(location).lowercase()
        val primary = plain.split(",", "(", "/", "–", "-", "|")
            .firstOrNull { it.trim().isNotEmpty() }
            ?.trim()
            .orEmpty()
        return NON_ALNUM.replace(primary, " ").trim()
    }

    fun normalizeTitle(title: String, location: String = ""): String {
        var plain = stripDiacritics(title).lowercase()
        plain = TITLE_GENDER_NOISE.replace(plain, " ")
        val city = normalizeCity(location)
        if (city.length >= 3) {
            plain = plain.replace(Regex("""[\s,\-–|/]+""" + Regex.escape(city) + """\s*$"""), " ")
        }
        return NON_ALNUM.replace(plain, " ").trim()
    }

    /** Stage 2: Stable normalized identity key (company|title|city). */
    fun normalizedIdentityKey(company: String, title: String, location: String): String {
        val c = normalizeCompany(company)
        val t = normalizeTitle(title, location)
        val l = normalizeCity(location)
        return "$c|$t|$l"
    }

    /** Stage 3: Token Jaccard similarity on normalized titles. */
    fun tokenJaccardSimilarity(titleA: String, titleB: String, location: String = ""): Double {
        val tokensA = normalizeTitle(titleA, location).split(" ").filter { it.length >= 2 }.toSet()
        val tokensB = normalizeTitle(titleB, location).split(" ").filter { it.length >= 2 }.toSet()
        if (tokensA.isEmpty() || tokensB.isEmpty()) return 0.0
        val intersection = tokensA.intersect(tokensB).size.toDouble()
        val union = tokensA.union(tokensB).size.toDouble()
        return if (union == 0.0) 0.0 else intersection / union
    }

    fun isDirectSource(sourceId: String, explicitDirect: Boolean = false): Boolean =
        explicitDirect || sourceId.startsWith("company:")

    fun sourceDisplayName(sourceId: String): String {
        PortalId.fromId(sourceId)?.let { return it.displayName }
        if (sourceId.startsWith("company:")) {
            return sourceId.removePrefix("company:")
                .replace('_', ' ')
                .replace('-', ' ')
                .split(' ')
                .filter { it.isNotBlank() }
                .joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
        }
        return sourceId
    }

    /**
     * Backfills missing company, location, and salaryText from labeled snippet text
     * (e.g. "Lokalita:Vyškov-Město Název firmy:ELEKON, s.r.o. Plat:45 000 – 55 000 Kč/měsíc").
     */
    fun backfillFromSnippet(item: JobListingEntity): JobListingEntity {
        if (item.snippet.isBlank()) return item
        val newCompany = if (item.company.isBlank()) PortalHtmlParser.extractLabeledCompanyFallback(item.snippet) else item.company
        val newLocation = if (item.location.isBlank()) PortalHtmlParser.extractLabeledLocationFallback(item.snippet) else item.location
        val newSalary = if (item.salaryText.isBlank()) PortalHtmlParser.extractSalaryFallback(item.snippet) else item.salaryText
        if (newCompany == item.company && newLocation == item.location && newSalary == item.salaryText) {
            return item
        }
        return item.copy(
            company = newCompany,
            location = newLocation,
            salaryText = newSalary
        )
    }

    fun deduplicate(rawItems: List<JobListingEntity>): List<JobListingEntity> {
        if (rawItems.isEmpty()) return emptyList()

        val items = rawItems.map { backfillFromSnippet(it) }
        val n = items.size
        val parent = IntArray(n) { it }
        fun find(x: Int): Int {
            var r = x
            while (parent[r] != r) r = parent[r]
            var cur = x
            while (parent[cur] != r) {
                val next = parent[cur]
                parent[cur] = r
                cur = next
            }
            return r
        }
        fun union(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra != rb) parent[rb] = ra
        }

        // Stage 0: Already-assigned non-blank dedupGroupKey match
        val groupKeyIndex = mutableMapOf<String, Int>()
        items.forEachIndexed { i, item ->
            val gk = item.dedupGroupKey.trim()
            if (gk.isNotEmpty()) {
                val prev = groupKeyIndex[gk]
                if (prev != null) union(prev, i) else groupKeyIndex[gk] = i
            }
        }

        // Stage 1: Canonical URL match
        val urlIndex = mutableMapOf<String, Int>()
        items.forEachIndexed { i, item ->
            val canon = canonicalizeUrl(item.url)
            if (canon.isNotEmpty()) {
                val prev = urlIndex[canon]
                if (prev != null) union(prev, i) else urlIndex[canon] = i
            }
        }

        // Stage 2: Exact normalized identity key (company, title, city)
        val identityIndex = mutableMapOf<String, Int>()
        items.forEachIndexed { i, item ->
            val c = normalizeCompany(item.company)
            val t = normalizeTitle(item.title, item.location)
            if (c.isNotEmpty() && t.isNotEmpty()) {
                val key = "$c|$t|" + normalizeCity(item.location)
                val prev = identityIndex[key]
                if (prev != null) union(prev, i) else identityIndex[key] = i
            }
        }

        // Stage 2b: Cross-portal exact title + city match when company was omitted on at least one portal
        val titleCityIndex = mutableMapOf<String, MutableList<Int>>()
        items.forEachIndexed { i, item ->
            val t = normalizeTitle(item.title, item.location)
            val city = normalizeCity(item.location)
            if (t.length >= 10 && city.length >= 3) {
                titleCityIndex.getOrPut("$t|$city") { mutableListOf() }.add(i)
            }
        }
        for ((_, indices) in titleCityIndex) {
            if (indices.size < 2) continue
            for (aIdx in indices.indices) {
                val i = indices[aIdx]
                for (bIdx in (aIdx + 1) until indices.size) {
                    val j = indices[bIdx]
                    if (find(i) == find(j)) continue
                    val itemA = items[i]
                    val itemB = items[j]
                    if (itemA.portalId == itemB.portalId) continue
                    val compA = normalizeCompany(itemA.company)
                    val compB = normalizeCompany(itemB.company)
                    // Only merge when at least one side lacks company (when both have different non-empty companies, keep separate)
                    if (compA.isNotEmpty() && compB.isNotEmpty() && compA != compB) continue
                    if (kotlin.math.abs(itemA.fetchedAt - itemB.fetchedAt) <= WINDOW_30_DAYS_MS) {
                        union(i, j)
                    }
                }
            }
        }

        // Stage 3: Fuzzy Jaccard similarity within same normalized company & city/region inside 30-day window
        val byCompany = items.indices.groupBy { normalizeCompany(items[it].company) }
        for ((comp, indices) in byCompany) {
            if (comp.isEmpty() || indices.size < 2) continue
            for (aIdx in indices.indices) {
                val i = indices[aIdx]
                for (bIdx in (aIdx + 1) until indices.size) {
                    val j = indices[bIdx]
                    if (find(i) == find(j)) continue
                    val itemA = items[i]
                    val itemB = items[j]
                    val timeDiff = kotlin.math.abs(itemA.fetchedAt - itemB.fetchedAt)
                    if (timeDiff > WINDOW_30_DAYS_MS) continue
                    val cityA = normalizeCity(itemA.location)
                    val cityB = normalizeCity(itemB.location)
                    val sameCityOrEmpty = cityA == cityB || cityA.isEmpty() || cityB.isEmpty() ||
                        cityA.contains(cityB) || cityB.contains(cityA)
                    if (!sameCityOrEmpty) continue
                    val sim = tokenJaccardSimilarity(itemA.title, itemB.title, itemA.location)
                    if (sim >= FUZZY_JACCARD_THRESHOLD) {
                        union(i, j)
                    }
                }
            }
        }

        // Stage 4: Merge each group into one primary entity
        val groups = items.indices.groupBy { find(it) }.values
        return groups.map { groupIndices ->
            val groupItems = groupIndices.map { items[it] }
            mergeGroup(groupItems)
        }
    }

    fun mergeGroup(groupItems: List<JobListingEntity>): JobListingEntity {
        require(groupItems.isNotEmpty())
        val primary = groupItems.sortedWith(
            compareByDescending<JobListingEntity> { isDirectSource(it.portalId, it.isDirectEmployer) }
                .thenByDescending { it.salaryText.isNotBlank() }
                .thenByDescending { it.snippet.length }
                .thenBy { it.fetchedAt }
        ).first()

        val allSources = linkedMapOf<String, MergedSource>()
        for (item in groupItems) {
            val existingSources = parseMergedSources(item.mergedSourcesJson)
            if (existingSources.isNotEmpty()) {
                for (s in existingSources) {
                    val key = s.sourceId + "|" + canonicalizeUrl(s.url)
                    allSources.putIfAbsent(key, s)
                }
            }
            val ownDirect = isDirectSource(item.portalId, item.isDirectEmployer)
            val ownSource = MergedSource(
                sourceId = item.portalId,
                sourceName = sourceDisplayName(item.portalId),
                url = item.url,
                postedAt = item.fetchedAt,
                salaryText = item.salaryText,
                directEmployer = ownDirect
            )
            val ownKey = ownSource.sourceId + "|" + canonicalizeUrl(ownSource.url)
            allSources.putIfAbsent(ownKey, ownSource)
        }

        val sortedSources = allSources.values.sortedWith(
            compareByDescending<MergedSource> { it.directEmployer }
                .thenBy { it.sourceName }
        )

        val inheritedSalaryText = primary.salaryText.ifBlank {
            groupItems.firstOrNull { it.salaryText.isNotBlank() }?.salaryText.orEmpty()
        }
        val inheritedSalaryMin = primary.salaryMin ?: groupItems.firstNotNullOfOrNull { it.salaryMin }
        val inheritedSalaryMax = primary.salaryMax ?: groupItems.firstNotNullOfOrNull { it.salaryMax }
        val inheritedSnippet = if (primary.snippet.length >= 20) primary.snippet else {
            groupItems.maxByOrNull { it.snippet.length }?.snippet ?: primary.snippet
        }
        val mergedNote = groupItems.map { it.userNote.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(" | ")
        val groupKey = computeGroupKey(primary)
        val bestFullDescItem = groupItems.maxByOrNull { it.fullDescription.length }
        val inheritedFullDesc = bestFullDescItem?.fullDescription.orEmpty()
        val inheritedFullDescAt = bestFullDescItem?.fullDescriptionFetchedAt ?: 0L
        val inheritedContractType = primary.contractType.ifBlank {
            groupItems.firstOrNull { it.contractType.isNotBlank() }?.contractType.orEmpty()
        }
        val statusPriority = mapOf("INTERVIEW" to 4, "APPLIED" to 3, "SAVED" to 2, "REJECTED" to 1, "NEW" to 0)
        val inheritedAppStatus = groupItems.maxByOrNull { statusPriority[it.applicationStatus] ?: 0 }?.applicationStatus ?: "NEW"

        return primary.copy(
            salaryText = inheritedSalaryText,
            salaryMin = inheritedSalaryMin,
            salaryMax = inheritedSalaryMax,
            snippet = inheritedSnippet,
            hasHomeOffice = groupItems.any { it.hasHomeOffice },
            matchesFilters = groupItems.any { it.matchesFilters },
            isFavorite = groupItems.any { it.isFavorite },
            isHidden = groupItems.any { it.isHidden },
            isRead = groupItems.all { it.isRead },
            userNote = mergedNote,
            isDirectEmployer = sortedSources.any { it.directEmployer },
            dedupGroupKey = groupKey,
            mergedSourcesJson = serializeMergedSources(sortedSources),
            fullDescription = inheritedFullDesc,
            fullDescriptionFetchedAt = inheritedFullDescAt,
            contractType = inheritedContractType,
            applicationStatus = inheritedAppStatus
        )
    }

    fun computeGroupKey(item: JobListingEntity): String {
        val c = normalizeCompany(item.company)
        val t = normalizeTitle(item.title, item.location)
        val raw = if (c.isNotEmpty() && t.isNotEmpty()) {
            "$c|$t|" + normalizeCity(item.location)
        } else {
            canonicalizeUrl(item.url).ifBlank { item.id }
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(StandardCharsets.UTF_8))
        return "grp_" + digest.take(8).joinToString("") { "%02x".format(it) }
    }

    /**
     * Collapses any duplicate cluster members in Favorites (including legacy DB rows that shared
     * a dedupGroupKey before canonicalization) into one canonical card with all merged sources,
     * preserving newest-first order.
     */
    fun deduplicateFavorites(items: List<JobListingEntity>): List<JobListingEntity> {
        if (items.isEmpty()) return emptyList()
        if (items.size == 1) return listOf(backfillFromSnippet(items.first()))
        return deduplicate(items).sortedByDescending { it.fetchedAt }
    }

    fun serializeMergedSources(sources: List<MergedSource>): String {
        if (sources.isEmpty()) return "[]"
        return sources.joinToString(prefix = "[", postfix = "]") { s ->
            buildString {
                append("{")
                append("\"sourceId\":\"").append(esc(s.sourceId)).append("\",")
                append("\"sourceName\":\"").append(esc(s.sourceName)).append("\",")
                append("\"url\":\"").append(esc(s.url)).append("\",")
                append("\"postedAt\":").append(s.postedAt).append(",")
                append("\"salaryText\":\"").append(esc(s.salaryText)).append("\",")
                append("\"directEmployer\":").append(s.directEmployer)
                append("}")
            }
        }
    }

    fun parseMergedSources(json: String?): List<MergedSource> {
        if (json.isNullOrBlank() || json.trim() == "[]") return emptyList()
        val parsed = runCatching { SimpleJson.parse(json) }.getOrNull() as? JsonValue.Arr ?: return emptyList()
        return parsed.items.mapNotNull { entry ->
            val obj = entry as? JsonValue.Obj ?: return@mapNotNull null
            val sourceId = obj.string("sourceId").orEmpty()
            val url = obj.string("url").orEmpty()
            if (sourceId.isBlank() || url.isBlank()) return@mapNotNull null
            MergedSource(
                sourceId = sourceId,
                sourceName = obj.string("sourceName")?.ifBlank { sourceDisplayName(sourceId) }
                    ?: sourceDisplayName(sourceId),
                url = url,
                postedAt = obj.long("postedAt") ?: 0L,
                salaryText = obj.string("salaryText").orEmpty(),
                directEmployer = obj.bool("directEmployer") ?: isDirectSource(sourceId)
            )
        }
    }

    private fun esc(s: String): String = s
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", " ")
        .replace("\r", " ")
}
