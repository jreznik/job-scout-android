package cz.jobscout.app.data.model

/**
 * Editable filter configuration. All defaults are starting values only —
 * the user can toggle, edit, add custom keywords, or reset to defaults anytime.
 */
data class FilterConfig(
    val conditionalLocationEnabled: Boolean = true,
    val brnoAreaKeywords: List<String> = DEFAULT_BRNO_AREA,
    val southMoraviaKeywords: List<String> = DEFAULT_SOUTH_MORAVIA,
    val fullTimeHppOnly: Boolean = true,
    val excludeShiftWork: Boolean = true,
    val excludeDrivingLicence: Boolean = true,
    val excludeGerman: Boolean = true,
    val fieldFilterEnabled: Boolean = true,
    val fieldKeywords: List<String> = DEFAULT_FIELD_KEYWORDS,
    val salaryFilterEnabled: Boolean = true,
    val requireStatedSalary: Boolean = true,
    val minSalaryCzk: Int = 45_000,
    val excludeAgencies: Boolean = true,
    val agencyBlacklist: List<String> = DEFAULT_AGENCY_BLACKLIST,
    val customPositiveKeywords: List<String> = emptyList(),
    val customNegativeKeywords: List<String> = emptyList()
) {
    fun serialize(): String {
        val map = linkedMapOf(
            "conditionalLocationEnabled" to conditionalLocationEnabled.toString(),
            "brnoAreaKeywords" to joinList(brnoAreaKeywords),
            "southMoraviaKeywords" to joinList(southMoraviaKeywords),
            "fullTimeHppOnly" to fullTimeHppOnly.toString(),
            "excludeShiftWork" to excludeShiftWork.toString(),
            "excludeDrivingLicence" to excludeDrivingLicence.toString(),
            "excludeGerman" to excludeGerman.toString(),
            "fieldFilterEnabled" to fieldFilterEnabled.toString(),
            "fieldKeywords" to joinList(fieldKeywords),
            "salaryFilterEnabled" to salaryFilterEnabled.toString(),
            "requireStatedSalary" to requireStatedSalary.toString(),
            "minSalaryCzk" to minSalaryCzk.toString(),
            "excludeAgencies" to excludeAgencies.toString(),
            "agencyBlacklist" to joinList(agencyBlacklist),
            "customPositiveKeywords" to joinList(customPositiveKeywords),
            "customNegativeKeywords" to joinList(customNegativeKeywords)
        )
        return map.entries.joinToString("\n") { (k, v) -> "$k=$v" }
    }

    companion object {
        val DEFAULT_BRNO_AREA = listOf(
            "brno", "brno-město", "brno-venkov", "modřice", "šlapanice", "kuřim",
            "říčany u brna", "rosice", "tišnov", "rajhrad", "židlochovice", "ivančice",
            "pohořelice", "bílovice nad svitavou", "podolí", "střelice", "troubsko",
            "moravany", "popůvky", "kobylnice", "telnice", "újezd u brna", "oslavany"
        )

        val DEFAULT_SOUTH_MORAVIA = listOf(
            "jihomoravský", "jihomoravsky", "south moravia", "brno", "blansko",
            "břeclav", "hodonín", "vyškov", "znojmo", "kuřim", "tišnov", "šlapanice",
            "rosice", "ivančice", "mikulov", "boskovice", "hustopeče", "kyjov",
            "veselí nad moravou", "slavkov u brna", "bučovice", "letovice",
            "moravský krumlov", "pohořelice", "modřice", "rajhrad", "židlochovice",
            "adamov", "rájec-jestřebí", "velké pavlovice", "strážnice", "bzenec",
            "dubňany", "rousínov", "hrušovany nad jevišovkou", "miroslav"
        )

        val DEFAULT_FIELD_KEYWORDS = listOf(
            "administrativ", "back office", "asistent", "financ", "účetn", "ucetn",
            "fakturac", "ekonom", "kontroling", "controlling", "mzdov", "office manager",
            "kancelář", "kancelar", "billing", "accounting", "accountant", "payroll",
            "treasury", "audit", "pokladn", "rozpočt", "daně", "daňov", "danov",
            "faktur", "referent", "koordinátor", "koordinator"
        )

        val DEFAULT_AGENCY_BLACKLIST = listOf(
            "manpower", "randstad", "grafton", "adecco", "hays", "trenkwalder",
            "hofmann", "advantage consulting", "synergie", "devire", "michael page",
            "robert half", "axial", "workservice", "index nosluš", "lugera",
            "gi group", "kelly services", "profiq", "ac jobs", "personální agentura",
            "pro našeho klienta", "pro významného klienta", "obsazujeme pro klienta"
        )

        fun defaults(): FilterConfig = FilterConfig()

        fun deserialize(raw: String?): FilterConfig {
            if (raw.isNullOrBlank()) return defaults()
            val map = raw.lines()
                .mapNotNull { line ->
                    val idx = line.indexOf('=')
                    if (idx <= 0) null else line.substring(0, idx) to line.substring(idx + 1)
                }
                .toMap()
            val d = defaults()
            return FilterConfig(
                conditionalLocationEnabled = map["conditionalLocationEnabled"]?.toBooleanStrictOrNull() ?: d.conditionalLocationEnabled,
                brnoAreaKeywords = map["brnoAreaKeywords"]?.let(::splitList) ?: d.brnoAreaKeywords,
                southMoraviaKeywords = map["southMoraviaKeywords"]?.let(::splitList) ?: d.southMoraviaKeywords,
                fullTimeHppOnly = map["fullTimeHppOnly"]?.toBooleanStrictOrNull() ?: d.fullTimeHppOnly,
                excludeShiftWork = map["excludeShiftWork"]?.toBooleanStrictOrNull() ?: d.excludeShiftWork,
                excludeDrivingLicence = map["excludeDrivingLicence"]?.toBooleanStrictOrNull() ?: d.excludeDrivingLicence,
                excludeGerman = map["excludeGerman"]?.toBooleanStrictOrNull() ?: d.excludeGerman,
                fieldFilterEnabled = map["fieldFilterEnabled"]?.toBooleanStrictOrNull() ?: d.fieldFilterEnabled,
                fieldKeywords = map["fieldKeywords"]?.let(::splitList) ?: d.fieldKeywords,
                salaryFilterEnabled = map["salaryFilterEnabled"]?.toBooleanStrictOrNull() ?: d.salaryFilterEnabled,
                requireStatedSalary = map["requireStatedSalary"]?.toBooleanStrictOrNull() ?: d.requireStatedSalary,
                minSalaryCzk = map["minSalaryCzk"]?.toIntOrNull() ?: d.minSalaryCzk,
                excludeAgencies = map["excludeAgencies"]?.toBooleanStrictOrNull() ?: d.excludeAgencies,
                agencyBlacklist = map["agencyBlacklist"]?.let(::splitList) ?: d.agencyBlacklist,
                customPositiveKeywords = map["customPositiveKeywords"]?.let(::splitList) ?: d.customPositiveKeywords,
                customNegativeKeywords = map["customNegativeKeywords"]?.let(::splitList) ?: d.customNegativeKeywords
            )
        }

        private fun joinList(items: List<String>): String =
            items.map { it.trim().replace("|", " ").replace("\n", " ") }
                .filter { it.isNotEmpty() }
                .joinToString("|")

        private fun splitList(raw: String): List<String> =
            if (raw.isBlank()) emptyList()
            else raw.split("|").map { it.trim() }.filter { it.isNotEmpty() }
    }
}

data class AppSettings(
    val notificationMode: NotificationMode = NotificationMode.DAILY_SUMMARY,
    val dailySummaryHour: Int = 8,
    val dailySummaryMinute: Int = 0,
    val checkIntervalHours: Int = 4,
    val wifiOnly: Boolean = false,
    val wifiServerEnabled: Boolean = false,
    val wifiServerPort: Int = 8080
) {
    fun formattedSummaryTime(): String =
        String.format("%02d:%02d", dailySummaryHour.coerceIn(0, 23), dailySummaryMinute.coerceIn(0, 59))

    fun serialize(): String = listOf(
        "notificationMode=${notificationMode.name}",
        "dailySummaryHour=$dailySummaryHour",
        "dailySummaryMinute=$dailySummaryMinute",
        "checkIntervalHours=$checkIntervalHours",
        "wifiOnly=$wifiOnly",
        "wifiServerEnabled=$wifiServerEnabled",
        "wifiServerPort=$wifiServerPort"
    ).joinToString("\n")

    companion object {
        val ALLOWED_INTERVALS = listOf(2, 4, 6, 12, 24)

        fun defaults(): AppSettings = AppSettings()

        fun deserialize(raw: String?): AppSettings {
            if (raw.isNullOrBlank()) return defaults()
            val map = raw.lines()
                .mapNotNull { line ->
                    val idx = line.indexOf('=')
                    if (idx <= 0) null else line.substring(0, idx) to line.substring(idx + 1)
                }
                .toMap()
            val d = defaults()
            val mode = map["notificationMode"]?.let { name ->
                NotificationMode.entries.firstOrNull { it.name == name }
            } ?: d.notificationMode
            return AppSettings(
                notificationMode = mode,
                dailySummaryHour = (map["dailySummaryHour"]?.toIntOrNull() ?: d.dailySummaryHour).coerceIn(0, 23),
                dailySummaryMinute = (map["dailySummaryMinute"]?.toIntOrNull() ?: d.dailySummaryMinute).coerceIn(0, 59),
                checkIntervalHours = (map["checkIntervalHours"]?.toIntOrNull() ?: d.checkIntervalHours).let {
                    if (it in ALLOWED_INTERVALS) it else d.checkIntervalHours
                },
                wifiOnly = map["wifiOnly"]?.toBooleanStrictOrNull() ?: d.wifiOnly,
                wifiServerEnabled = map["wifiServerEnabled"]?.toBooleanStrictOrNull() ?: d.wifiServerEnabled,
                wifiServerPort = (map["wifiServerPort"]?.toIntOrNull() ?: d.wifiServerPort).coerceIn(1024, 65535)
            )
        }
    }
}
