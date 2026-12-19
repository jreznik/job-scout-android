package cz.jobscout.app.domain.ai

import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.model.CzechRegion
import cz.jobscout.app.data.model.EmploymentType
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.HomeOfficeMode
import cz.jobscout.app.data.model.JobField
import cz.jobscout.app.data.model.PostingLanguage
import cz.jobscout.app.data.model.ShiftPreference
import cz.jobscout.app.domain.dedup.JobDeduplicator
import cz.jobscout.app.domain.filter.CzechCities

data class NaturalLanguageProfilePreview(
    val suggestedName: String,
    val config: FilterConfig,
    val extractedHighlights: List<String>,
    val usedOnDeviceLlm: Boolean = false,
    val engine: AiEngine = AiEngine.RULES,
    val modelId: String = ""
)

data class HrJargonTranslation(
    val phrase: String,
    val plainCzechMeaning: String
)

data class HrJargonReport(
    val translations: List<HrJargonTranslation>,
    val unclearCriteriaNotes: List<String>,
    /** Backend that produced this report; the dictionary path is deterministic. */
    val engine: AiEngine = AiEngine.RULES,
    val modelId: String = "",
    val summaryCz: String = "",
    /** Non-blank when an explicit AI explain call was blocked or failed, so UI never fails silently. */
    val statusNoteCz: String = ""
)

/**
 * Bounded, deterministic-first on-device orchestrator (zero open-ended web crawling).
 */
object OnDeviceJobOrchestrator {

    private val JARGON_DICTIONARY: List<Pair<Regex, Pair<String, String>>> = listOf(
        Regex("""dynamick[ýéá]\s+(mlad[ýéá]\s+)?kolektiv""", RegexOption.IGNORE_CASE) to
            ("Dynamický / mladý kolektiv" to "Často znamená vyšší fluktuaci nebo svižnější tempo práce — vyplatí se zeptat na složení týmu."),
        Regex("""odpov[ií]daj[ií]c[ií]\s+finan[čc]n[ií]\s+ohodnocen[ií]|motivuj[ií]c[ií]\s+mzda""", RegexOption.IGNORE_CASE) to
            ("Odpovídající / motivující mzda" to "Firma neuvádí konkrétní částku — ptejte se na přesné mzdové rozpětí hned v prvním kole."),
        Regex("""home\s*office\s+dle\s+dohody|pr[aá]ce\s+z\s+domova\s+dle\s+dohody""", RegexOption.IGNORE_CASE) to
            ("Home office dle dohody" to "Obvykle 1–2 dny týdně po zkušební době, nikoli plný remote — ověřte podmínky."),
        Regex("""flexibiln[ií]\s+pracovn[ií]\s+doba""", RegexOption.IGNORE_CASE) to
            ("Flexibilní pracovní doba" to "Posuvný začátek/konec dne, často s pevným jádrem (např. 9–15 h)."),
        Regex("""pr[aá]ce\s+na\s+(i[čc]o|[žz]l|[žz]ivnost)""", RegexOption.IGNORE_CASE) to
            ("Spolupráce na IČO / ŽL" to "Nejde o HPP — bez placené dovolené a nemocenské; ověřte si čistou sazbu."),
        Regex("""odolnost\s+v[ůu][čc]i\s+stresu|pr[aá]ce\s+pod\s+tlakem""", RegexOption.IGNORE_CASE) to
            ("Odolnost vůči stresu" to "Signalizuje nárazové termíny nebo vysoký objem operativy."),
        Regex("""multisport|stravenkov[ýéá]\s+pau[šs][aá]l|5\s*t[ýy]dn[ůu]\s+dovolen""", RegexOption.IGNORE_CASE) to
            ("Standardní benefity" to "Běžný český balíček (MultiSport / stravenky / 5 týdnů dovolené).")
    )

    fun parseNaturalLanguageProfile(prompt: String): NaturalLanguageProfilePreview {
        val raw = prompt.trim()
        val lower = raw.lowercase()
        val folded = JobDeduplicator.stripDiacritics(lower)
        val highlights = mutableListOf<String>()

        var cfg = FilterConfig.blank()

        val wantsFullRemote = folded.contains("plne na dalku") || folded.contains("full remote") ||
            folded.contains("100% remote") || folded.contains("jen z domu") || folded.contains("cela cr")
        if (wantsFullRemote) {
            cfg = cfg.copy(
                wholeCzechia = true,
                locationFilterEnabled = true,
                homeOfficeModes = listOf(HomeOfficeMode.FULL_REMOTE.id)
            )
            highlights += "Celá ČR / plně na dálku"
        }

        val radiusMatch = Regex("""(?:do\s+|kolem\s+|v\s+okruhu\s+)?(\d{1,3})\s*km(?:\s+(?:od|kolem)\s+([a-záčďéěíňóřšťúůýž\-]+))?""", RegexOption.IGNORE_CASE)
            .find(lower)
        if (radiusMatch != null) {
            val km = radiusMatch.groupValues[1].toIntOrNull()?.coerceIn(5, 250) ?: 25
            val cityHint = normalizeCzechCityCase(radiusMatch.groupValues.getOrNull(2).orEmpty())
            val place = CzechCities.locate(cityHint, normalizeCzechCityCase(raw))
            if (place != null) {
                cfg = cfg.copy(
                    locationFilterEnabled = true,
                    wholeCzechia = false,
                    radiusEnabled = true,
                    residenceName = place.name,
                    residenceLat = place.lat,
                    residenceLng = place.lng,
                    radiusKm = km,
                    localityCities = listOf(place.name.lowercase())
                )
                highlights += "Do $km km od " + place.name
            } else {
                cfg = cfg.copy(radiusEnabled = true, radiusKm = km)
                highlights += "Okruh $km km"
            }
        } else if (!wantsFullRemote) {
            val place = CzechCities.locate(normalizeCzechCityCase(raw), "")
            if (place != null) {
                cfg = cfg.copy(
                    locationFilterEnabled = true,
                    localityCities = listOf(place.name.lowercase())
                )
                highlights += "Město: " + place.name
            }
            val matchedRegions = CzechRegion.entries.filter { reg ->
                val normName = JobDeduplicator.stripDiacritics(reg.label).lowercase()
                folded.contains(normName.replace(" kraj", ""))
            }
            if (matchedRegions.isNotEmpty()) {
                cfg = cfg.copy(
                    locationFilterEnabled = true,
                    selectedRegions = matchedRegions.map { it.id }
                )
                highlights += "Kraj: " + matchedRegions.joinToString(", ") { it.label }
            }
        }

        if (!wantsFullRemote && (folded.contains("home office") || folded.contains("z domova") || folded.contains("hybrid"))) {
            cfg = cfg.copy(
                homeOfficeModes = listOf(HomeOfficeMode.HYBRID.id, HomeOfficeMode.FULL_REMOTE.id),
                allowWiderAreaWithHomeOffice = true
            )
            highlights += "Home office / hybridní"
        }

        val empTypes = mutableListOf<String>()
        if (folded.contains("castecn") || folded.contains("zkracen") || folded.contains("part-time") || folded.contains("polovicni")) {
            empTypes += EmploymentType.PART_TIME.id
        }
        if (folded.contains("hpp") || folded.contains("plny uvazek") || folded.contains("hlavni pracovni")) {
            empTypes += EmploymentType.FULL_TIME_HPP.id
        }
        if (folded.contains("ico") || folded.contains("zivnost")) {
            empTypes += EmploymentType.ICO.id
        }
        if (folded.contains("brigad") || folded.contains("dpp")) {
            empTypes += EmploymentType.DPP.id
            empTypes += EmploymentType.BRIGADE.id
        }
        if (empTypes.isNotEmpty()) {
            cfg = cfg.copy(employmentTypes = empTypes.distinct())
            highlights += "Úvazek: " + empTypes.distinct().mapNotNull { EmploymentType.byId(it)?.label }.joinToString(", ")
        }

        val salaryMatch = Regex("""(?:od|min\.?|alespo[ňn]|nad)?\s*(\d{2,3})\s*(?:[\s.,]?000|tis\.?|k\b)\s*(?:k[čc]|czk)?""", RegexOption.IGNORE_CASE)
            .find(lower)
        if (salaryMatch != null) {
            val thousands = salaryMatch.groupValues[1].toIntOrNull()
            if (thousands != null && thousands in 15..300) {
                val czk = thousands * 1000
                cfg = cfg.copy(
                    salaryFilterEnabled = true,
                    requireStatedSalary = true,
                    minSalaryCzk = czk
                )
                highlights += "Mzda od $czk Kč"
            }
        }

        val detectedFields = mutableListOf<String>()
        val fieldHints = listOf(
            JobField.ADMIN.id to listOf("administrativ", "asistent", "kancelar", "office"),
            JobField.FINANCE.id to listOf("financ", "ucetn", "faktur", "ekonom", "controlling", "audit"),
            JobField.IT.id to listOf("vyvojar", "programator", "software", "it ", "android", "kotlin", "java", "python", "devops", "kyber"),
            JobField.MARKETING.id to listOf("marketing", "socialni sit", "copywrit", "seo", "ppc", "brand"),
            JobField.HR.id to listOf("hr ", "personalist", "nabor", "recruit"),
            JobField.SALES.id to listOf("obchod", "prodej", "sales", "account manager"),
            JobField.HEALTH.id to listOf("zdravotn", "sestra", "lekar", "farmac"),
            JobField.LOGISTICS.id to listOf("logistik", "sklad", "doprava", "expedic")
        )
        for ((fieldId, terms) in fieldHints) {
            if (terms.any { folded.contains(it) }) {
                detectedFields += fieldId
            }
        }
        if (detectedFields.isNotEmpty()) {
            cfg = cfg.copy(
                fieldFilterEnabled = true,
                selectedFields = detectedFields.distinct()
            )
            highlights += "Obor: " + detectedFields.distinct().mapNotNull { JobField.byId(it)?.label }.joinToString(", ")
        }

        // Extract explicit role / job-title / skill keywords for roles outside the 8 fixed fields
        // (e.g. kuchař, barista, elektrikář, řidič) or specific tech terms (e.g. Python, Kotlin).
        val extractedRoleKeywords = extractFreeformRoleKeywords(
            rawPrompt = raw,
            detectedFields = detectedFields,
            matchedCities = cfg.localityCities + listOfNotNull(cfg.residenceName.takeIf { it.isNotBlank() }),
            matchedRegionIds = cfg.selectedRegions
        )
        if (extractedRoleKeywords.isNotEmpty()) {
            cfg = cfg.copy(
                fieldFilterEnabled = true,
                fieldKeywords = (cfg.fieldKeywords + extractedRoleKeywords).distinct()
            )
            highlights += "Pozice / slova: " + extractedRoleKeywords.joinToString(", ")
        }

        if (folded.contains("bez agentur") || folded.contains("ne agentur") || folded.contains("primo od firm")) {
            cfg = cfg.copy(excludeAgencies = true)
            highlights += "Bez agentur"
        }
        if (folded.contains("bez smen") || folded.contains("jen ranni")) {
            cfg = cfg.copy(shiftPreference = ShiftPreference.NO_SHIFTS)
            highlights += "Bez směn"
        }
        if (folded.contains("bez rp") || folded.contains("bez ridic")) {
            cfg = cfg.copy(excludeDrivingLicence = true)
            highlights += "Bez nutnosti ŘP"
        }
        if (folded.contains("bez nemcin")) {
            cfg = cfg.copy(postingLanguages = listOf(PostingLanguage.CZECH.id, PostingLanguage.ENGLISH.id))
            highlights += "Bez němčiny"
        }

        val suggestedName = buildString {
            val roleLabel = extractedRoleKeywords.firstOrNull()?.replaceFirstChar { it.uppercase() }
            val fieldLabel = detectedFields.firstOrNull()?.let { JobField.byId(it)?.label }
            val mainLabel = when {
                !roleLabel.isNullOrBlank() && detectedFields.isEmpty() -> roleLabel
                !fieldLabel.isNullOrBlank() -> fieldLabel
                !roleLabel.isNullOrBlank() -> roleLabel
                else -> null
            }
            val placeLabel = cfg.residenceName.ifBlank {
                cfg.localityCities.firstOrNull()?.replaceFirstChar { it.uppercase() }.orEmpty()
            }
            if (!mainLabel.isNullOrBlank()) append(mainLabel)
            if (placeLabel.isNotBlank()) {
                if (isNotEmpty()) append(" – ")
                append(placeLabel)
            }
            if (isEmpty()) append("Vlastní profil")
        }.take(36)

        return NaturalLanguageProfilePreview(
            suggestedName = suggestedName,
            config = cfg,
            extractedHighlights = if (highlights.isEmpty()) listOf("Obecný profil bez omezení") else highlights,
            usedOnDeviceLlm = false
        )
    }

    private val NL_STOP_WORDS = setOf(
        "hledam", "hledat", "hleda", "chci", "chtel", "chtela", "bych", "rad", "rada", "mam", "zajem",
        "praci", "prace", "pracovni", "pozici", "pozice", "nabidku", "nabidky", "misto", "obor", "oboru",
        "jako", "pro", "bez", "jen", "pouze", "idealne", "spis", "spise", "klidne", "mozna", "taky", "take",
        "nebo", "ale", "proto", "kolem", "okruhu", "okoli", "kraj", "kraji", "mesto", "meste", "cela", "cr",
        "dalku", "remote", "full", "home", "office", "hybrid", "hybridni", "domova", "domu", "plne",
        "hpp", "uvazek", "uvazku", "plny", "castecny", "castecnem", "zkraceny", "zkracenem", "polovicni",
        "part", "time", "hlavni", "pomer", "ico", "zivnost", "brigada", "brigadu", "dpp", "dpc",
        "mzda", "mzdu", "plat", "kc", "czk", "tis", "tisic", "alespon", "aspon", "nad", "min", "minimalne",
        "smen", "smeny", "smenny", "ranni", "agentur", "agentury", "primo", "firem", "firmy",
        "rp", "ridicak", "ridicsky", "prukaz", "nemciny", "nemcina", "nemcinu", "anglictina", "anglictiny",
        "km", "do", "od", "ve", "na", "ze", "se", "ke", "po", "za", "pri", "pred", "pod", "mezi", "u", "v", "s", "z", "o", "k", "a", "i",
        "nechci", "musim", "musi", "platit", "vyhoda", "vyloucit", "nejlepe", "hlavne", "kdekoli", "kdekoliv"
    )

    private val SPECIFIC_TECH_OR_ROLE_KEEP = setOf(
        "python", "kotlin", "java", "devops", "android", "ios", "react", "angular", "typescript", "javascript",
        "sql", "sap", "seo", "ppc", "audit", "controlling", "compliance", "grc", "cybersecurity", "kyberbezpecnost",
        "scrum", "qa", "tester", "linux", "cloud", "aws", "azure", "docker", "kubernetes"
    )

    private fun extractFreeformRoleKeywords(
        rawPrompt: String,
        detectedFields: List<String>,
        matchedCities: List<String>,
        matchedRegionIds: List<String>
    ): List<String> {
        val normalizedCityPrompt = normalizeCzechCityCase(rawPrompt)
        val cityFoldedSet = buildSet {
            matchedCities.forEach { c ->
                JobDeduplicator.stripDiacritics(c.lowercase()).split(Regex("[^a-z0-9]+"))
                    .filter { it.length >= 2 }
                    .forEach { add(it) }
            }
            matchedRegionIds.mapNotNull { CzechRegion.byId(it) }.forEach { reg ->
                JobDeduplicator.stripDiacritics(reg.label.lowercase()).split(Regex("[^a-z0-9]+"))
                    .filter { it.length >= 2 }
                    .forEach { add(it) }
            }
        }
        val rawTokens = Regex("""[a-zA-ZáčďéěíňóřšťúůýžÁČĎÉĚÍŇÓŘŠŤÚŮÝŽ0-9+#]+""")
            .findAll(rawPrompt)
            .map { it.value }
            .toList()
        val normTokens = Regex("""[a-zA-ZáčďéěíňóřšťúůýžÁČĎÉĚÍŇÓŘŠŤÚŮÝŽ0-9+#]+""")
            .findAll(normalizedCityPrompt)
            .map { JobDeduplicator.stripDiacritics(it.value.lowercase()) }
            .toSet()

        val result = mutableListOf<String>()
        for (token in rawTokens) {
            val folded = JobDeduplicator.stripDiacritics(token.lowercase())
            if (folded.length < 2) continue
            if (folded.all { it.isDigit() } || Regex("""^d+(?:k|km|tis)$""").matches(folded)) continue
            if (folded in NL_STOP_WORDS) continue
            if (folded in cityFoldedSet) continue
            // Skip declined forms of matched cities (e.g. "ostravě" when city is "ostrava", "praze" -> "praha")
            if (cityFoldedSet.any { city ->
                    (city.length >= 4 && folded.startsWith(city.take(city.length - 1))) ||
                        (city == "praha" && (folded == "praze" || folded == "prahy" || folded == "prahu")) ||
                        (city == "plzen" && folded.startsWith("plzn")) ||
                        (city == "brno" && (folded == "brne" || folded == "brna" || folded == "brnu"))
                }
            ) continue
            if (detectedFields.isNotEmpty() && folded !in SPECIFIC_TECH_OR_ROLE_KEEP) continue
            // Avoid keeping single-word city names even if CzechCities normalized them
            if (folded !in normTokens && cityFoldedSet.isNotEmpty()) continue
            val cleaned = token.trim()
            if (cleaned.isNotEmpty() && result.none { JobDeduplicator.stripDiacritics(it.lowercase()) == folded }) {
                result += cleaned
            }
        }
        return result.take(4)
    }

    private fun normalizeCzechCityCase(text: String): String {
        val replacements = listOf(
            Regex("""\bplzn[ěeíi]\b""", RegexOption.IGNORE_CASE) to "Plzeň",
            Regex("""\bbrn[aěe]\b""", RegexOption.IGNORE_CASE) to "Brno",
            Regex("""\bprah[yěe]\b|\bpraze\b""", RegexOption.IGNORE_CASE) to "Praha",
            Regex("""\bostrav[yěe]\b""", RegexOption.IGNORE_CASE) to "Ostrava",
            Regex("""\bolomouc[ei]\b""", RegexOption.IGNORE_CASE) to "Olomouc",
            Regex("""\bliberc[ei]\b""", RegexOption.IGNORE_CASE) to "Liberec",
            Regex("""\bzl[ií]n[auěe]\b""", RegexOption.IGNORE_CASE) to "Zlín",
            Regex("""\bpardubic(?:[ií]ch)?\b""", RegexOption.IGNORE_CASE) to "Pardubice",
            Regex("""\bhradce\s+kr[aá]lov[eé]\b""", RegexOption.IGNORE_CASE) to "Hradec Králové",
            Regex("""\b[čc]esk[ýy]ch\s+bud[ěe]jovic\b""", RegexOption.IGNORE_CASE) to "České Budějovice"
        )
        var out = text
        for ((rx, city) in replacements) {
            out = rx.replace(out, city)
        }
        return out
    }

    fun evaluateHrJargon(job: JobListingEntity): HrJargonReport {
        val text = listOf(job.title, job.snippet, job.salaryText).joinToString(" ")
        val translations = JARGON_DICTIONARY.mapNotNull { (regex, pair) ->
            if (regex.containsMatchIn(text)) {
                HrJargonTranslation(phrase = pair.first, plainCzechMeaning = pair.second)
            } else null
        }
        val notes = mutableListOf<String>()
        if (job.salaryText.isBlank()) {
            notes += "Mzda není v inzerátu uvedena — doporučeno ověřit předem."
        }
        if (!job.hasHomeOffice && text.lowercase().contains("flexibil")) {
            notes += "Inzerát zmiňuje flexibilitu, ale neuvádí jasně počet dnů Home office."
        }
        return HrJargonReport(translations = translations, unclearCriteriaNotes = notes)
    }
}
