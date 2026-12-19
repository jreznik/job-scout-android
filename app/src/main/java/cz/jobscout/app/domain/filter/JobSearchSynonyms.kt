package cz.jobscout.app.domain.filter

import java.text.Normalizer

/**
 * Curated offline Czech–English synonym clusters for instant job search expansion.
 * Works 100% offline with zero AI dependency; diacritics- and case-insensitive.
 */
object JobSearchSynonyms {

    private val DIACRITICS = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val WHITESPACE = Regex("\\s+")

    data class SynonymCluster(
        val id: String,
        val terms: List<String>
    ) {
        val normalizedTerms: List<String> = terms.map { normalize(it) }
    }

    data class QueryExpansion(
        val originalQuery: String,
        val normalizedQuery: String,
        /** Each group represents a required token/phrase; any term within a group satisfies it. */
        val requiredGroups: List<Set<String>>,
        /** Display labels of offline synonyms matched for the query. */
        val matchedOfflineSynonyms: List<String>,
        /** Extra user/AI-selected alternative terms (OR-ed with the base query so they broaden results). */
        val extraAlternativeTerms: Set<String>
    )

    fun normalize(text: String): String =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
            .replace(DIACRITICS, "")
            .replace('ł', 'l')
            .trim()
            .replace(WHITESPACE, " ")

    /** 45 curated Czech–English clusters covering roles, work modes, contract types, and benefits. */
    val clusters: List<SynonymCluster> = listOf(
        SynonymCluster(
            "home_office",
            listOf("práce z domova", "home office", "remote", "hybrid", "na dálku", "práce z domu", "telework")
        ),
        SynonymCluster(
            "part_time",
            listOf("zkrácený úvazek", "part-time", "part time", "poloviční úvazek", "částečný úvazek", "zkrácený")
        ),
        SynonymCluster(
            "full_time",
            listOf("plný úvazek", "HPP", "hlavní pracovní poměr", "full-time", "full time")
        ),
        SynonymCluster(
            "brigada",
            listOf("brigáda", "DPP", "DPČ", "přivýdělek", "studentská práce", "krátkodobá práce", "sezónní práce")
        ),
        SynonymCluster(
            "accounting",
            listOf("účetní", "fakturace", "fakturantka", "fakturant", "mzdová účetní", "accountant", "finance", "účetnictví")
        ),
        SynonymCluster(
            "support",
            listOf("zákaznická podpora", "helpdesk", "call centrum", "call center", "klientský servis", "podpora zákazníků", "customer support", "customer care")
        ),
        SynonymCluster(
            "junior",
            listOf("absolvent", "junior", "bez praxe", "entry level", "trainee", "začátečník", "stážista", "internship")
        ),
        SynonymCluster(
            "warehouse",
            listOf("skladník", "manipulant", "operátor skladu", "logistika", "expedice", "řidič VZV", "vysokozdvižný vozík", "sklad", "balič")
        ),
        SynonymCluster(
            "retail",
            listOf("pokladní", "prodavač", "prodavačka", "obsluha pokladny", "prodejce", "asistent prodeje", "retail", "prodejna")
        ),
        SynonymCluster(
            "driver",
            listOf("řidič", "kurýr", "rozvoz", "doprava", "šofér", "řidič dodávky", "kamion", "doručovatel")
        ),
        SynonymCluster(
            "sales",
            listOf("obchodník", "obchodní zástupce", "account manager", "sales", "akvizice", "obchodní referent", "prodejní specialista", "B2B")
        ),
        SynonymCluster(
            "admin",
            listOf("recepční", "asistentka", "asistent", "administrativa", "back office", "kancelář", "referent", "administrativní pracovník", "office manager")
        ),
        SynonymCluster(
            "developer",
            listOf("programátor", "vývojář", "developer", "software engineer", "kodér", "backend", "frontend", "fullstack")
        ),
        SynonymCluster(
            "analyst",
            listOf("analytik", "data analyst", "BI", "reporting", "datový analytik", "business analyst", "analytika")
        ),
        SynonymCluster(
            "tester",
            listOf("tester", "QA", "kvalita", "testování", "quality assurance", "test engineer")
        ),
        SynonymCluster(
            "pm",
            listOf("projektový manažer", "project manager", "PM", "koordinátor projektů", "projektový koordinátor", "scrum master")
        ),
        SynonymCluster(
            "team_lead",
            listOf("vedoucí týmu", "team leader", "teamlead", "manažer", "lídr", "vedoucí směny", "mistr", "supervisor")
        ),
        SynonymCluster(
            "technician",
            listOf("technik", "servisní technik", "údržbář", "elektrikář", "mechanik", "elektromontér", "technická podpora")
        ),
        SynonymCluster(
            "nurse",
            listOf("zdravotní sestra", "všeobecná sestra", "ošetřovatel", "zdravotník", "praktická sestra", "sanitář", "pečovatel")
        ),
        SynonymCluster(
            "teacher",
            listOf("učitel", "lektor", "pedagog", "školitel", "trenér", "vychovatel", "instruktor")
        ),
        SynonymCluster(
            "marketing",
            listOf("marketing", "digitální marketing", "sociální sítě", "copywriter", "PR", "obsahový marketing", "PPC", "SEO", "brand manager")
        ),
        SynonymCluster(
            "security",
            listOf("bezpečnost", "kyberbezpečnost", "security", "compliance", "audit", "informační bezpečnost", "cybersecurity")
        ),
        SynonymCluster(
            "procurement",
            listOf("nákupčí", "procurement", "zásobování", "buyer", "nákup", "supply chain")
        ),
        SynonymCluster(
            "construction",
            listOf("stavbyvedoucí", "projektant", "konstruktér", "architekt", "stavebnictví", "rozpočtář", "přípravář staveb", "CAD")
        ),
        SynonymCluster(
            "manufacturing",
            listOf("výroba", "operátor výroby", "dělník", "montáž", "seřizovač", "obsluha strojů", "CNC", "výrobní pracovník")
        ),
        SynonymCluster(
            "gastro",
            listOf("kuchař", "číšník", "servírka", "barman", "gastronomie", "hotel", "kuchařka", "barista")
        ),
        SynonymCluster(
            "cleaning",
            listOf("uklízečka", "úklid", "pokojská", "úklidový pracovník", "facility", "správce budov")
        ),
        SynonymCluster(
            "guard",
            listOf("ostraha", "bezpečnostní pracovník", "strážný", "vrátný", "security guard")
        ),
        SynonymCluster(
            "recruiting",
            listOf("personalista", "náborář", "recruiter", "nábor", "výběr zaměstnanců", "talent acquisition", "mzdový specialista")
        ),
        SynonymCluster(
            "design",
            listOf("grafik", "designer", "UX", "UI", "webdesigner", "grafický design", "product designer")
        ),
        SynonymCluster(
            "legal",
            listOf("právník", "advokát", "koncipient", "legal", "smluvní agenda", "právo")
        ),
        SynonymCluster(
            "pharmacy",
            listOf("lékárník", "farmaceut", "farmaceutický asistent", "lékárna")
        ),
        SynonymCluster(
            "sysadmin",
            listOf("správce sítě", "systémový administrátor", "sysadmin", "DevOps", "IT podpora", "IT specialista", "infrastruktura", "cloud")
        ),
        SynonymCluster(
            "metalwork",
            listOf("svářeč", "zámečník", "nástrojař", "obráběč", "soustružník", "frézař", "kovovýroba")
        ),
        SynonymCluster(
            "auto",
            listOf("automechanik", "autoelektrikář", "autoservis", "pneuservis", "autolakýrník", "karosář")
        ),
        SynonymCluster(
            "company_car",
            listOf("služební auto", "firemní vůz", "auto i k soukromým účelům", "služební vozidlo", "car allowance")
        ),
        SynonymCluster(
            "meal_vouchers",
            listOf("stravenky", "stravenkový paušál", "příspěvek na stravování", "firemní jídelna", "obědy zdarma")
        ),
        SynonymCluster(
            "multisport",
            listOf("multisport", "sportovní karta", "multisport karta", "příspěvek na sport")
        ),
        SynonymCluster(
            "vacation",
            listOf("5 týdnů dovolené", "týden dovolené navíc", "25 dní dovolené", "dovolená navíc", "sick days", "zdravotní volno")
        ),
        SynonymCluster(
            "flexible_hours",
            listOf("flexibilní pracovní doba", "pružná pracovní doba", "volná pracovní doba", "flexibilní začátek")
        ),
        SynonymCluster(
            "single_shift",
            listOf("bez nočních", "jednosměnný provoz", "ranní směny", "pouze ranní", "jednosměnná")
        ),
        SynonymCluster(
            "freelance",
            listOf("IČO", "OSVČ", "živnost", "živnostenský list", "kontrakt", "freelancer")
        ),
        SynonymCluster(
            "english",
            listOf("angličtina", "english", "AJ", "anglický jazyk")
        ),
        SynonymCluster(
            "german",
            listOf("němčina", "deutsch", "NJ", "německý jazyk")
        ),
        SynonymCluster(
            "bonuses",
            listOf("mzda", "plat", "bonusy", "prémie", "13. plat", "náborový příspěvek", "odměny")
        )
    )

    private data class PhraseEntry(
        val normalizedPhrase: String,
        val wordCount: Int,
        val cluster: SynonymCluster
    )

    private val sortedPhrases: List<PhraseEntry> by lazy {
        clusters.flatMap { cluster ->
            cluster.normalizedTerms.map { norm ->
                PhraseEntry(
                    normalizedPhrase = norm,
                    wordCount = norm.split(' ').count { it.isNotEmpty() },
                    cluster = cluster
                )
            }
        }.sortedByDescending { it.normalizedPhrase.length }
    }

    /**
     * Finds offline display-friendly synonyms matching [rawQuery] (checking multi-word phrases
     * first and then individual tokens). Excludes terms already equal to the query/tokens.
     */
    fun findOfflineSynonyms(rawQuery: String, maxResults: Int = 12): List<String> {
        val normQuery = normalize(rawQuery)
        if (normQuery.length < 2) return emptyList()

        val tokens = normQuery.split(' ').filter { it.isNotEmpty() }
        val excludedNorms = buildSet {
            add(normQuery)
            addAll(tokens)
        }

        val matchedClusters = LinkedHashSet<SynonymCluster>()
        // 1. Exact or substring match for multi-word phrases in the query
        for (entry in sortedPhrases) {
            if (entry.wordCount >= 2 && containsWholePhrase(normQuery, entry.normalizedPhrase)) {
                matchedClusters += entry.cluster
            }
        }
        // 2. Exact match on full query or individual tokens (or prefix for >= 4 chars)
        for (cluster in clusters) {
            val hit = cluster.normalizedTerms.any { term ->
                term == normQuery ||
                    tokens.any { tok ->
                        tok == term || (tok.length >= 4 && term.length >= 4 && (term.startsWith(tok) || tok.startsWith(term)))
                    }
            }
            if (hit) matchedClusters += cluster
        }

        val seenNorms = LinkedHashSet<String>()
        val result = mutableListOf<String>()
        for (cluster in matchedClusters) {
            for (display in cluster.terms) {
                val norm = normalize(display)
                if (norm in excludedNorms || !seenNorms.add(norm)) continue
                result += display
                if (result.size >= maxResults) return result
            }
        }
        return result
    }

    /**
     * Expands [rawQuery] into required token/phrase groups.
     * - When [includeSynonyms] is false, behaves as strict multi-word AND matching on normalized tokens.
     * - When [includeSynonyms] is true, greedily matches known multi-word phrases (e.g. "práce z domova")
     *   and individual tokens against curated clusters, respecting [disabledOfflineSynonyms].
     * - [activeExtraTerms] (e.g. AI-suggested chips toggled ON) are added as OR alternatives so enabling
     *   them always broadens results cleanly.
     */
    fun expandQuery(
        rawQuery: String,
        includeSynonyms: Boolean,
        activeExtraTerms: Set<String> = emptySet(),
        disabledOfflineSynonyms: Set<String> = emptySet()
    ): QueryExpansion {
        val normQuery = normalize(rawQuery)
        if (normQuery.isEmpty()) {
            return QueryExpansion(
                originalQuery = rawQuery,
                normalizedQuery = "",
                requiredGroups = emptyList(),
                matchedOfflineSynonyms = emptyList(),
                extraAlternativeTerms = emptySet()
            )
        }

        val offlineDisplay = findOfflineSynonyms(rawQuery)
        val disabledNorms = disabledOfflineSynonyms.map { normalize(it) }.toSet()
        val extraNorms = activeExtraTerms
            .map { normalize(it) }
            .filter { it.isNotEmpty() }
            .toSet()

        if (!includeSynonyms) {
            val groups = normQuery.split(' ')
                .filter { it.isNotEmpty() }
                .map { setOf(it) }
            return QueryExpansion(
                originalQuery = rawQuery,
                normalizedQuery = normQuery,
                requiredGroups = groups,
                matchedOfflineSynonyms = offlineDisplay,
                extraAlternativeTerms = extraNorms
            )
        }

        val tokens = normQuery.split(' ').filter { it.isNotEmpty() }
        val groups = mutableListOf<Set<String>>()
        var i = 0
        while (i < tokens.size) {
            var matchedLen = 0
            var matchedCluster: SynonymCluster? = null
            // Try longest multi-word phrase starting at token i (up to 4 words)
            val maxSpan = minOf(4, tokens.size - i)
            for (span in maxSpan downTo 2) {
                val candidate = tokens.subList(i, i + span).joinToString(" ")
                val cluster = clusters.firstOrNull { c -> c.normalizedTerms.any { it == candidate } }
                if (cluster != null) {
                    matchedLen = span
                    matchedCluster = cluster
                    break
                }
            }
            if (matchedCluster != null && matchedLen >= 2) {
                val phrase = tokens.subList(i, i + matchedLen).joinToString(" ")
                val expanded = LinkedHashSet<String>()
                expanded += phrase
                for (normTerm in matchedCluster.normalizedTerms) {
                    if (normTerm !in disabledNorms) expanded += normTerm
                }
                groups += expanded
                i += matchedLen
            } else {
                val tok = tokens[i]
                val matchingClusters = clusters.filter { c ->
                    c.normalizedTerms.any { term ->
                        term == tok || (tok.length >= 4 && term.length >= 4 && (term.startsWith(tok) || tok.startsWith(term)))
                    }
                }
                val expanded = LinkedHashSet<String>()
                expanded += tok
                for (cluster in matchingClusters) {
                    for (normTerm in cluster.normalizedTerms) {
                        if (normTerm !in disabledNorms) expanded += normTerm
                    }
                }
                groups += expanded
                i += 1
            }
        }

        return QueryExpansion(
            originalQuery = rawQuery,
            normalizedQuery = normQuery,
            requiredGroups = groups,
            matchedOfflineSynonyms = offlineDisplay,
            extraAlternativeTerms = extraNorms
        )
    }

    /** Matches [normalizedHaystack] against a precomputed [QueryExpansion]. */
    fun matchesExpansion(normalizedHaystack: String, expansion: QueryExpansion): Boolean {
        if (expansion.requiredGroups.isEmpty()) return true
        val matchesBase = expansion.requiredGroups.all { group ->
            group.any { term -> containsTerm(normalizedHaystack, term) }
        }
        if (matchesBase) return true
        if (expansion.extraAlternativeTerms.isNotEmpty()) {
            return expansion.extraAlternativeTerms.any { term -> containsTerm(normalizedHaystack, term) }
        }
        return false
    }

    private fun containsWholePhrase(text: String, phrase: String): Boolean {
        if (text == phrase) return true
        val padded = " $text "
        return padded.contains(" $phrase ")
    }

    private fun containsTerm(normalizedHaystack: String, normalizedTerm: String): Boolean {
        if (normalizedTerm.isEmpty()) return true
        // Very short acronyms (<= 2 chars like "bi", "qa", "pm", "pr", "aj", "nj") use word boundary
        // so "qa" doesn't match inside unrelated words, while longer Czech stems allow substring match.
        return if (normalizedTerm.length <= 2 && !normalizedTerm.contains(' ')) {
            Regex("\\b" + Regex.escape(normalizedTerm) + "\\b").containsMatchIn(normalizedHaystack)
        } else {
            normalizedHaystack.contains(normalizedTerm)
        }
    }
}
