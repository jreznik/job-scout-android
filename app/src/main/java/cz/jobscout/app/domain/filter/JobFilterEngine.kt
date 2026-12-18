package cz.jobscout.app.domain.filter

import cz.jobscout.app.data.model.FilterConfig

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

object JobFilterEngine {

    private val HOME_OFFICE_TERMS = listOf(
        "home office", "homeoffice", "home-office", "práce z domova", "prace z domova",
        "z domova", "remote", "hybrid", "hybridní", "hybridni", "občasná práce z domova"
    )

    private val NON_HPP_TERMS = listOf(
        "brigáda", "brigada", "zkrácený úvazek", "zkraceny uvazek", "částečný úvazek",
        "castecny uvazek", "part-time", "part time", "pouze dpp", "pouze dpč",
        "na dpp", "na dpč", "pouze ičo", "pouze na ičo", "spolupráce na ičo"
    )

    private val HPP_TERMS = listOf(
        "plný úvazek", "plny uvazek", "hpp", "hlavní pracovní poměr", "hlavni pracovni pomer",
        "full-time", "full time", "pracovní smlouva"
    )

    private val SHIFT_WORK_TERMS = listOf(
        "směnný", "smenny", "dvousměnný", "dvousmenny", "třísměnný", "trismenny",
        "noční směny", "nocni smeny", "nepřetržitý provoz", "nepretrzity provoz",
        "12h směny", "12hodinové směny", "krátký/dlouhý týden", "kratky/dlouhy tyden",
        "krátký a dlouhý týden", "směny 12"
    )

    private val DRIVING_LICENCE_TERMS = listOf(
        "řidičský průkaz", "ridicsky prukaz", "řidičák", "ridicak",
        "řp sk.", "rp sk.", "řp b", "rp b", "skupiny b", "skupina b",
        "aktivní řidič", "aktivni ridic", "driving licence", "driver's license"
    )

    private val GERMAN_TERMS = listOf(
        "němčina", "nemcina", "německý jazyk", "nemecky jazyk", "německého jazyka",
        "deutsch", "german", "nj ", " nj", "nj-", "nj/", "(nj)"
    )

    fun evaluate(candidate: RawJobCandidate, config: FilterConfig): FilterEvaluation {
        val fullText = listOf(
            candidate.title,
            candidate.company,
            candidate.location,
            candidate.salaryText,
            candidate.snippet
        ).joinToString(" ").lowercase()

        val locationLower = (candidate.location + " " + candidate.title + " " + candidate.snippet).lowercase()
        val companyAndTextLower = (candidate.company + " " + candidate.snippet).lowercase()

        val hasHomeOffice = HOME_OFFICE_TERMS.any { fullText.contains(it) }
        val parsedSalary = SalaryParser.parse(candidate.salaryText) ?: SalaryParser.parse(candidate.snippet)

        val reasons = mutableListOf<String>()

        // 1. Conditional location rule (with HO -> South Moravia; without HO -> Brno & surroundings)
        if (config.conditionalLocationEnabled) {
            val inBrno = matchesAny(locationLower, config.brnoAreaKeywords)
            val inSouthMoravia = inBrno || matchesAny(locationLower, config.southMoraviaKeywords)
            if (hasHomeOffice) {
                if (!inSouthMoravia) {
                    reasons += "Mimo Jihomoravský kraj"
                }
            } else {
                if (!inBrno) {
                    reasons += "Bez home office mimo Brno a okolí"
                }
            }
        }

        // 2. Full-time HPP only
        if (config.fullTimeHppOnly) {
            val mentionsNonHpp = NON_HPP_TERMS.any { fullText.contains(it) }
            val mentionsHpp = HPP_TERMS.any { fullText.contains(it) }
            if (mentionsNonHpp && !mentionsHpp) {
                reasons += "Není plný úvazek (HPP)"
            }
        }

        // 3. No shift work
        if (config.excludeShiftWork && SHIFT_WORK_TERMS.any { fullText.contains(it) }) {
            reasons += "Směnný provoz"
        }

        // 4. No driving licence
        if (config.excludeDrivingLicence && DRIVING_LICENCE_TERMS.any { fullText.contains(it) }) {
            reasons += "Vyžaduje řidičský průkaz"
        }

        // 5. Languages (Czech / English OK, exclude German)
        if (config.excludeGerman && GERMAN_TERMS.any { fullText.contains(it) }) {
            reasons += "Vyžaduje němčinu"
        }

        // 6. Field keywords (Administration / Finance)
        if (config.fieldFilterEnabled && config.fieldKeywords.isNotEmpty()) {
            if (!matchesAny(fullText, config.fieldKeywords)) {
                reasons += "Mimo zvolený obor (administrativa / finance)"
            }
        }

        // 7. Salary stated & >= minSalaryCzk
        if (config.salaryFilterEnabled) {
            if (parsedSalary == null) {
                if (config.requireStatedSalary) {
                    reasons += "Neuvedená mzda"
                }
            } else if (parsedSalary.maxCzk < config.minSalaryCzk) {
                reasons += "Mzda pod ${config.minSalaryCzk} Kč"
            }
        }

        // 8. Direct employer (exclude agencies / blacklisted companies)
        if (config.excludeAgencies && config.agencyBlacklist.isNotEmpty()) {
            if (matchesAny(companyAndTextLower, config.agencyBlacklist)) {
                reasons += "Personální agentura nebo blokovaná firma"
            }
        }

        // 9. Custom user-defined positive keywords (if set, at least one must match)
        if (config.customPositiveKeywords.isNotEmpty()) {
            if (!matchesAny(fullText, config.customPositiveKeywords)) {
                reasons += "Neobsahuje vlastní požadované klíčové slovo"
            }
        }

        // 10. Custom user-defined negative keywords (exclude if any matches)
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

    private fun matchesAny(haystackLower: String, keywords: List<String>): Boolean =
        keywords.any { kw ->
            val clean = kw.trim().lowercase()
            clean.isNotEmpty() && haystackLower.contains(clean)
        }
}
