package cz.jobscout.app.domain.filter

import cz.jobscout.app.data.model.CzechRegion
import cz.jobscout.app.data.model.EmploymentType
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.HomeOfficeMode
import cz.jobscout.app.data.model.PostingLanguage
import cz.jobscout.app.data.model.ShiftPreference
import cz.jobscout.app.data.model.TextNorm

data class RawJobCandidate(
    val title: String,
    val company: String,
    val location: String,
    val salaryText: String,
    val snippet: String
)

data class FilterEvaluation(
    val matches: Boolean,
    val hasHomeOffice: Boolean,
    val salaryMin: Int?,
    val salaryMax: Int?,
    val rejectionReasons: List<String>
)

/**
 * Evaluates a job candidate against a generic, user-configured [FilterConfig]
 * (one saved search profile). No locality / employment rule is hardcoded to one person.
 */
object JobFilterEngine {

    private val HOME_OFFICE_TERMS = listOf(
        "home office", "homeoffice", "home-office", "práce z domova", "prace z domova",
        "z domova", "remote", "hybrid", "hybridní", "hybridni", "občasná práce z domova"
    )

    private val FULL_REMOTE_TERMS = listOf(
        "full remote", "fully remote", "100% remote", "100 % remote", "plně na dálku",
        "plne na dalku", "práce na dálku", "prace na dalku", "kompletně z domova",
        "zcela z domova", "pouze z domova", "remote only", "práce odkudkoliv", "odkudkoli"
    )

    private val SHIFT_WORK_TERMS = listOf(
        "směnný", "smenny", "dvousměnný", "dvousmenny", "třísměnný", "trismenny",
        "noční směny", "nocni smeny", "nepřetržitý provoz", "nepretrzity provoz",
        "12h směny", "12hodinové směny", "krátký/dlouhý týden", "kratky/dlouhy tyden",
        "krátký a dlouhý týden", "směny 12"
    )

    private val HEAVY_SHIFT_TERMS = listOf(
        "dvousměnný", "dvousmenny", "třísměnný", "trismenny", "noční směny", "nocni smeny",
        "nepřetržitý provoz", "nepretrzity provoz", "12h směny", "12hodinové směny",
        "krátký/dlouhý týden", "kratky/dlouhy tyden", "krátký a dlouhý týden", "směny 12"
    )

    private val DRIVING_LICENCE_TERMS = listOf(
        "řidičský průkaz", "ridicsky prukaz", "řidičák", "ridicak",
        "řp sk.", "rp sk.", "řp b", "rp b", "skupiny b", "skupina b",
        "aktivní řidič", "aktivni ridic", "driving licence", "driver's license"
    )

    private val GERMAN_TERMS = listOf(
        "němčina", "nemcina", "německý jazyk", "nemecky jazyk", "německého jazyka",
        "deutsch", "german"
    )
    private val GERMAN_WORDS = listOf("nj")

    private val ENGLISH_REQUIRED_TERMS = listOf(
        "angličtina podmínkou", "anglictina podminkou", "angličtina nutná", "anglictina nutna",
        "angličtina nezbytná", "english required", "fluent english", "výborná angličtina",
        "plynulá angličtina", "pokročilá angličtina", "english speaking"
    )

    private val SLOVAK_TERMS = listOf("slovenština", "slovenčina", "slovenský jazyk", "slovak language")

    // Employment type detection (folded text)
    private val HPP_TERMS = listOf(
        "plny uvazek", "hlavni pracovni pomer", "full-time", "full time", "fulltime", "pracovni smlouva"
    )
    private val HPP_WORDS = listOf("hpp")
    private val PART_TIME_TERMS = listOf(
        "zkraceny uvazek", "castecny uvazek", "polovicni uvazek", "part-time", "part time", "parttime"
    )
    private val ICO_WORDS = listOf("ico", "osvc", "zivnost", "zivnostensky")
    private val DPP_WORDS = listOf("dpp")
    private val DPP_TERMS = listOf("dohoda o provedeni prace")
    private val DPC_WORDS = listOf("dpc")
    private val DPC_TERMS = listOf("dohoda o pracovni cinnosti")
    private val BRIGADE_TERMS = listOf("brigada", "brigad", "staz", "internship", "intern ")

    fun detectHomeOffice(candidate: RawJobCandidate): Boolean {
        val fullText = fullTextOf(candidate).lowercase()
        return HOME_OFFICE_TERMS.any { fullText.contains(it) }
    }

    private fun fullTextOf(c: RawJobCandidate) =
        listOf(c.title, c.company, c.location, c.salaryText, c.snippet).joinToString(" ")

    fun detectHomeOfficeMode(candidate: RawJobCandidate): HomeOfficeMode {
        val fullText = fullTextOf(candidate).lowercase()
        if (FULL_REMOTE_TERMS.any { fullText.contains(it) }) return HomeOfficeMode.FULL_REMOTE
        if (HOME_OFFICE_TERMS.any { fullText.contains(it) }) return HomeOfficeMode.HYBRID
        return HomeOfficeMode.ONSITE
    }

    /** Employment types explicitly mentioned in the posting (empty = not stated). */
    fun detectEmploymentTypes(candidate: RawJobCandidate): Set<EmploymentType> {
        val folded = TextNorm.fold(fullTextOf(candidate))
        val words = TextNorm.words(fullTextOf(candidate))
        val found = mutableSetOf<EmploymentType>()
        if (HPP_TERMS.any { folded.contains(it) } || HPP_WORDS.any { words.contains(" $it ") }) {
            found += EmploymentType.FULL_TIME_HPP
        }
        if (PART_TIME_TERMS.any { folded.contains(it) }) found += EmploymentType.PART_TIME
        if (ICO_WORDS.any { words.contains(" $it ") } || folded.contains("zivnost")) found += EmploymentType.ICO
        if (DPP_WORDS.any { words.contains(" $it ") } || DPP_TERMS.any { folded.contains(it) }) found += EmploymentType.DPP
        if (DPC_WORDS.any { words.contains(" $it ") } || DPC_TERMS.any { folded.contains(it) }) found += EmploymentType.DPC
        if (BRIGADE_TERMS.any { folded.contains(it) }) found += EmploymentType.BRIGADE
        return found
    }

    private fun hasWord(words: String, w: String) = words.contains(" $w ")

    /** Required foreign languages detected in the posting. */
    fun detectRequiredLanguages(candidate: RawJobCandidate): Set<PostingLanguage> {
        val full = fullTextOf(candidate).lowercase()
        val words = TextNorm.words(full)
        val found = mutableSetOf<PostingLanguage>()
        if (GERMAN_TERMS.any { full.contains(it) } || GERMAN_WORDS.any { hasWord(words, it) } ||
            full.contains("nj-") || full.contains("nj/") || full.contains("(nj)")
        ) found += PostingLanguage.GERMAN
        if (ENGLISH_REQUIRED_TERMS.any { full.contains(it) }) found += PostingLanguage.ENGLISH
        if (SLOVAK_TERMS.any { full.contains(it) }) found += PostingLanguage.SLOVAK
        return found
    }

    fun evaluate(candidate: RawJobCandidate, config: FilterConfig): FilterEvaluation {
        val fullText = fullTextOf(candidate).lowercase()
        val fullWords = TextNorm.words(fullText)
        val locationLower = (candidate.location + " " + candidate.title + " " + candidate.snippet).lowercase()
        val locationWords = TextNorm.words(candidate.location.ifBlank { locationLower })
        val companyAndTextLower = (candidate.company + " " + candidate.snippet).lowercase()

        val hoMode = detectHomeOfficeMode(candidate)
        val hasHomeOffice = hoMode != HomeOfficeMode.ONSITE
        val parsedSalary = SalaryParser.parse(candidate.salaryText) ?: SalaryParser.parse(candidate.snippet)

        val reasons = mutableListOf<String>()

        // 1. Location: regions + custom cities + radius around residence + whole CZ,
        //    with optional wider area when Home office is offered.
        evaluateLocation(candidate, config, locationWords, hasHomeOffice, hoMode)?.let { reasons += it }

        // 2. Home office modes (empty = any)
        val modes = config.hoModes()
        if (modes.isNotEmpty() && modes.size < HomeOfficeMode.entries.size && hoMode !in modes) {
            reasons += "Jiný režim práce než zvolený (${hoMode.label})"
        }

        // 3. Employment types (empty = any). If the posting names types, at least one must be selected;
        //    postings that do not state the type are kept.
        val wantedTypes = config.employment()
        if (wantedTypes.isNotEmpty() && wantedTypes.size < EmploymentType.entries.size) {
            val mentioned = detectEmploymentTypes(candidate)
            if (mentioned.isNotEmpty() && mentioned.none { it in wantedTypes }) {
                reasons += "Jiný úvazek / typ spolupráce než zvolený (" +
                    mentioned.joinToString(", ") { it.label } + ")"
            }
        }

        // 4. Shift work
        when (config.shiftPreference) {
            ShiftPreference.NO_SHIFTS ->
                if (SHIFT_WORK_TERMS.any { fullText.contains(it) }) reasons += "Směnný provoz"
            ShiftPreference.SINGLE_OR_FLEXIBLE ->
                if (HEAVY_SHIFT_TERMS.any { fullText.contains(it) }) reasons += "Vícesměnný / noční provoz"
            ShiftPreference.ANY -> Unit
        }

        // 5. Driving licence
        if (config.excludeDrivingLicence && DRIVING_LICENCE_TERMS.any { fullText.contains(it) }) {
            reasons += "Vyžaduje řidičský průkaz"
        }

        // 6. Posting languages (empty or all = any)
        val langs = config.languages()
        if (langs.isNotEmpty() && langs.size < PostingLanguage.entries.size) {
            val required = detectRequiredLanguages(candidate)
            val missing = required.filter { it !in langs && PostingLanguage.OTHER !in langs }
            if (missing.isNotEmpty()) {
                reasons += "Vyžaduje jazyk mimo výběr (" + missing.joinToString(", ") { it.label } + ")"
            }
        }

        // 7. Field / position: union of selected fields' keywords + custom field keywords
        if (config.fieldFilterEnabled) {
            val kws = config.fields().flatMap { it.keywords } + config.fieldKeywords
            if (kws.isNotEmpty()) {
                val hit = kws.any { kw ->
                    val f = TextNorm.fold(kw.trim())
                    f.isNotEmpty() && (fullWords.contains(f) || TextNorm.fold(fullText).contains(f.trim()))
                }
                if (!hit) reasons += "Mimo zvolený obor / typ pozice"
            }
        }

        // 8. Salary
        if (config.salaryFilterEnabled) {
            if (parsedSalary == null) {
                if (config.requireStatedSalary) reasons += "Neuvedená mzda"
            } else if (parsedSalary.maxCzk < config.minSalaryCzk) {
                reasons += "Mzda pod ${config.minSalaryCzk} Kč"
            }
        }

        // 9. Employer type
        if (config.excludeAgencies && config.agencyBlacklist.isNotEmpty()) {
            if (matchesAny(companyAndTextLower, config.agencyBlacklist)) {
                reasons += "Personální agentura nebo blokovaná firma"
            }
        }

        // 10. Custom keywords
        if (config.customPositiveKeywords.isNotEmpty()) {
            if (!matchesAny(fullText, config.customPositiveKeywords)) {
                reasons += "Neobsahuje vlastní požadované klíčové slovo"
            }
        }
        if (config.customNegativeKeywords.isNotEmpty()) {
            if (matchesAny(fullText, config.customNegativeKeywords)) {
                reasons += "Obsahuje vlastní vyloučené klíčové slovo"
            }
        }

        return FilterEvaluation(
            matches = reasons.isEmpty(),
            hasHomeOffice = hasHomeOffice,
            salaryMin = parsedSalary?.minCzk,
            salaryMax = parsedSalary?.maxCzk,
            rejectionReasons = reasons
        )
    }

    /** Returns a rejection reason, or null if the location is acceptable. */
    fun evaluateLocation(
        candidate: RawJobCandidate,
        config: FilterConfig,
        locationWords: String = TextNorm.words(
            candidate.location.ifBlank { candidate.location + " " + candidate.title + " " + candidate.snippet }
        ),
        hasHomeOffice: Boolean = detectHomeOffice(candidate),
        hoMode: HomeOfficeMode = detectHomeOfficeMode(candidate)
    ): String? {
        if (!config.locationFilterEnabled) return null
        if (config.wholeCzechia) return null

        val cities = config.localityCities.map { it.trim() }.filter { it.isNotEmpty() }
        val regions = config.regions()
        val radiusActive = config.radiusEnabled && config.residenceLat != null && config.residenceLng != null
        if (cities.isEmpty() && regions.isEmpty() && !radiusActive) return null // empty = anywhere

        // Fully remote offers are not tied to a place when the user accepts full remote.
        if (hoMode == HomeOfficeMode.FULL_REMOTE &&
            (config.hoModes().isEmpty() || HomeOfficeMode.FULL_REMOTE in config.hoModes())
        ) return null

        val cityHit = cities.any { c ->
            val w = TextNorm.words(c).trim()
            w.isNotEmpty() && locationWords.contains(" $w ")
        }

        var distanceKm: Double? = null
        if (radiusActive) {
            val place = CzechCities.locate(candidate.location, candidate.title + " " + candidate.snippet)
            if (place != null) {
                distanceKm = CzechCities.haversineKm(
                    config.residenceLat!!, config.residenceLng!!, place.lat, place.lng
                )
            }
        }
        val inRadius = distanceKm != null && distanceKm <= config.radiusKm

        // Base area
        if (cityHit || inRadius) return null
        val baseDefined = cities.isNotEmpty() || radiusActive
        val regionHit = regions.any { it.matches(locationWords) }
        if (!baseDefined && regionHit) return null

        // Wider area (selected regions / wider radius) – always, or only with Home office
        val inWiderRadius = distanceKm != null && distanceKm <= maxOf(config.widerRadiusKm, config.radiusKm)
        // Selected wider regions count always when the "wider with Home office" rule is off,
        // otherwise only for offers that include Home office.
        if (baseDefined && regionHit && (!config.allowWiderAreaWithHomeOffice || hasHomeOffice)) return null
        // The wider radius is only an extension granted when the offer includes Home office.
        if (radiusActive && config.allowWiderAreaWithHomeOffice && hasHomeOffice && inWiderRadius) return null

        return if (baseDefined) {
            "Mimo zvolenou lokalitu" + (if (config.allowWiderAreaWithHomeOffice && (regions.isNotEmpty() || radiusActive))
                " (bez Home office jen zvolená města / okruh)" else "")
        } else {
            "Mimo zvolené kraje"
        }
    }

    private fun matchesAny(haystackLower: String, keywords: List<String>): Boolean =
        keywords.any { kw ->
            val clean = kw.trim().lowercase()
            clean.isNotEmpty() && haystackLower.contains(clean)
        }
}
