package cz.jobscout.app.data.model

import java.text.Normalizer

/** Text normalisation shared by filters: lowercase + strip diacritics. */
object TextNorm {
    private val DIACRITICS = Regex("\\p{M}+")

    fun fold(text: String): String =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
            .replace(DIACRITICS, "")
            .replace('ł', 'l')

    /** Folded text padded with spaces, non-alphanumerics turned into spaces (for whole-word checks). */
    fun words(text: String): String =
        " " + fold(text).map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("")
            .split(' ').filter { it.isNotEmpty() }.joinToString(" ") + " "

    /**
     * Word-boundary & Czech-stem-aware keyword match against already-computed [foldedWords]
     * (from [words]).
     * - Short tokens (<= 3 chars, e.g. "it", "hr", "qa", "grc", "cra") MUST match as whole words
     *   so "it" never matches inside "kvalita", "aktivita", "zajistit", "ředitel", etc.
     * - Multi-word phrases match on word boundaries (with prefix allowed on the final word if >= 4 chars).
     * - Longer stems (>= 4 chars, e.g. "vyvoj", "compliance", "administrativ") match at word start
     *   to cover Czech declensions without matching arbitrary infixes.
     */
    fun matchesKeyword(foldedWords: String, keyword: String): Boolean {
        val norm = words(keyword).trim()
        if (norm.isEmpty()) return false
        if (norm.contains(' ')) {
            val lastWord = norm.substringAfterLast(' ')
            return if (lastWord.length <= 3) {
                foldedWords.contains(" $norm ")
            } else {
                foldedWords.contains(" $norm")
            }
        }
        return if (norm.length <= 3) {
            foldedWords.contains(" $norm ")
        } else {
            foldedWords.contains(" $norm")
        }
    }
}

/** All 14 Czech regions (kraje) with keywords that identify them in job locations. */
enum class CzechRegion(val id: String, val label: String, val keywords: List<String>) {
    PRAHA("praha", "Praha", listOf(
        "praha", "prague", "praze", "prahy"
    )),
    STREDOCESKY("stredocesky", "Středočeský", listOf(
        "stredocesk", "central bohemia", "kladno", "mlada boleslav", "kolin", "kutna hora",
        "melnik", "beroun", "benesov", "pribram", "rakovnik", "nymburk", "podebrady",
        "brandys nad labem", "ricany", "caslav", "slany", "kralupy", "neratovice", "vlasim"
    )),
    JIHOCESKY("jihocesky", "Jihočeský", listOf(
        "jihocesk", "south bohemia", "ceske budejovice", "budejovice", "tabor", "pisek",
        "strakonice", "jindrichuv hradec", "cesky krumlov", "prachatice", "trebon"
    )),
    PLZENSKY("plzensky", "Plzeňský", listOf(
        "plzen", "pilsen", "rokycany", "domazlice", "klatovy", "tachov", "stribro"
    )),
    KARLOVARSKY("karlovarsky", "Karlovarský", listOf(
        "karlovarsk", "karlovy vary", "karlovych varech", "cheb", "sokolov"
    )),
    USTECKY("ustecky", "Ústecký", listOf(
        "usteck", "usti nad labem", "most", "teplice", "decin", "chomutov", "litomerice",
        "louny", "zatec", "litvinov", "kadan"
    )),
    LIBERECKY("liberecky", "Liberecký", listOf(
        "libereck", "liberec", "jablonec nad nisou", "ceska lipa", "turnov", "semily"
    )),
    KRALOVEHRADECKY("kralovehradecky", "Královéhradecký", listOf(
        "kralovehradeck", "hradec kralove", "trutnov", "nachod", "jicin", "rychnov nad kneznou",
        "dvur kralove"
    )),
    PARDUBICKY("pardubicky", "Pardubický", listOf(
        "pardubick", "pardubice", "pardubicich", "chrudim", "svitavy", "usti nad orlici"
    )),
    VYSOCINA("vysocina", "Vysočina", listOf(
        "vysocin", "jihlava", "jihlave", "trebic", "zdar nad sazavou", "havlickuv brod",
        "pelhrimov", "velke mezirici"
    )),
    JIHOMORAVSKY("jihomoravsky", "Jihomoravský", listOf(
        "jihomoravsk", "south moravia", "brno", "brne", "brna", "blansko", "breclav",
        "hodonin", "vyskov", "znojmo", "kurim", "tisnov", "slapanice", "rosice",
        "ivancice", "mikulov", "boskovice", "hustopece", "kyjov", "veseli nad moravou",
        "slavkov u brna", "bucovice", "letovice", "moravsky krumlov", "pohorelice",
        "modrice", "rajhrad", "zidlochovice", "adamov", "straznice", "rousinov"
    )),
    OLOMOUCKY("olomoucky", "Olomoucký", listOf(
        "olomouc", "prerov", "prostejov", "sumperk", "jesenik", "hranice na morave",
        "sternberk", "zabreh"
    )),
    ZLINSKY("zlinsky", "Zlínský", listOf(
        "zlinsk", "zlin", "zline", "zlina", "kromeriz", "uherske hradiste", "vsetin",
        "uhersky brod", "valasske mezirici", "roznov", "otrokovice"
    )),
    MORAVSKOSLEZSKY("moravskoslezsky", "Moravskoslezský", listOf(
        "moravskoslezsk", "ostrava", "ostrave", "ostravy", "opava", "opave", "frydek",
        "karvina", "havirov", "trinec", "novy jicin", "bruntal", "koprivnice", "cesky tesin",
        "bohumin", "orlova", "krnov"
    ));

    /** True if the (already folded, padded) location words mention this region or one of its towns. */
    fun matches(foldedLocationWords: String): Boolean =
        keywords.any { kw -> TextNorm.matchesKeyword(foldedLocationWords, kw) }

    companion object {
        fun byId(id: String): CzechRegion? = entries.firstOrNull { it.id == id.trim().lowercase() }
    }
}

/** Employment types / forms of cooperation (multi-select). */
enum class EmploymentType(val id: String, val label: String) {
    FULL_TIME_HPP("hpp", "Plný úvazek (HPP)"),
    PART_TIME("part_time", "Zkrácený úvazek"),
    ICO("ico", "IČO / živnost"),
    DPP("dpp", "DPP"),
    DPC("dpc", "DPČ"),
    BRIGADE("brigade", "Brigáda / stáž");

    companion object {
        fun byId(id: String): EmploymentType? = entries.firstOrNull { it.id == id.trim().lowercase() }
    }
}

/** Work mode with respect to Home office (multi-select). */
enum class HomeOfficeMode(val id: String, val label: String) {
    ONSITE("onsite", "V kanceláři / na místě"),
    HYBRID("hybrid", "Hybrid / částečný Home office"),
    FULL_REMOTE("remote", "Plně na dálku / Full remote");

    companion object {
        fun byId(id: String): HomeOfficeMode? = entries.firstOrNull { it.id == id.trim().lowercase() }
    }
}

/** Common job fields with keyword stems (matched via [TextNorm.matchesKeyword] on word boundaries). */
enum class JobField(val id: String, val label: String, val keywords: List<String>) {
    ADMIN("admin", "Administrativa", listOf(
        "administrativ", "back office", "asistent", "office manager", "kancelar", "referent",
        "recepc", "koordinator"
    )),
    FINANCE("finance", "Finance a účetnictví", listOf(
        "financ", "ucetn", "faktur", "ekonom", "kontroling", "controlling", "mzdov",
        "billing", "accounting", "accountant", "payroll", "treasury", "audit", "pokladn",
        "rozpoct", "dane", "danov"
    )),
    IT("it", "IT a vývoj", listOf(
        "it", "ict", "vyvoj", "developer", "programator", "software", "tester", "qa",
        "devops", "devsecops", "secops", "frontend", "backend", "fullstack", "full stack",
        "spravce sit", "sysadmin", "systemov", "network", "cloud", "linux", "kubernetes",
        "docker", "cybersec", "kyberbezpec", "infosec", "security", "bezpecnost informac",
        "informacni bezpecnost", "grc", "iso 27001", "nis2", "dora", "cra", "it audit",
        "it compliance", "data analyst", "datov", "data engineer", "scrum", "python",
        "java", "kotlin", "javascript", "typescript", "dotnet", "sql", "sap", "siem",
        "soc", "iam", "pentest", "architekt"
    )),
    SALES("sales", "Obchod a prodej", listOf(
        "obchod", "prodej", "sales", "account manager", "obchodni zastupce"
    )),
    MARKETING("marketing", "Marketing", listOf("marketing", "socialni site", "copywriter", "seo")),
    HR("hr", "HR a personalistika", listOf(
        "hr", "personalist", "nabor", "recruit", "lidskych zdroju", "human resources"
    )),
    LOGISTICS("logistics", "Logistika a doprava", listOf(
        "logist", "doprav", "sklad", "dispecer", "spedic"
    )),
    PRODUCTION("production", "Výroba a technika", listOf(
        "vyrob", "technik", "stroj", "konstrukt", "technolog", "udrzb", "elektro"
    )),
    SUPPORT("support", "Zákaznická podpora", listOf(
        "zakaznick", "customer", "podpora", "call centr", "helpdesk", "support"
    )),
    MANAGEMENT("management", "Management", listOf("manazer", "manager", "reditel", "vedouci")),
    HEALTH("health", "Zdravotnictví", listOf(
        "zdravot", "sestr", "lekar", "pecovatel", "farmac"
    )),
    EDUCATION("education", "Vzdělávání", listOf(
        "ucitel", "lektor", "vyuk", "pedagog", "skolstvi", "vzdelav"
    ));

    companion object {
        fun byId(id: String): JobField? = entries.firstOrNull { it.id == id.trim().lowercase() }
    }
}

/** Posting languages (multi-select). Empty selection = any language. */
enum class PostingLanguage(val id: String, val label: String) {
    CZECH("cs", "Čeština"),
    ENGLISH("en", "Angličtina"),
    SLOVAK("sk", "Slovenština"),
    GERMAN("de", "Němčina"),
    OTHER("other", "Ostatní");

    companion object {
        fun byId(id: String): PostingLanguage? = entries.firstOrNull { it.id == id.trim().lowercase() }
    }
}

/** Shift-work preference (3-way). */
enum class ShiftPreference(val id: String, val label: String) {
    NO_SHIFTS("none", "Jen bez směn"),
    SINGLE_OR_FLEXIBLE("single", "Jednosměnný / pružná"),
    ANY("any", "Nevadí směnný provoz");

    companion object {
        fun byId(id: String): ShiftPreference? = entries.firstOrNull { it.id == id.trim().lowercase() }
    }
}
