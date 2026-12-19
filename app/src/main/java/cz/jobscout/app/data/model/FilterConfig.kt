package cz.jobscout.app.data.model

import cz.jobscout.app.domain.ai.cloud.AiProviderType
import cz.jobscout.app.domain.ai.cloud.CloudAiProvider

/**
 * Editable filter configuration of ONE saved search profile.
 * Everything is generic and freely selectable (regions, cities, radius, home-office modes,
 * fields, employment types, languages, ...). Defaults equal the optional friend preset
 * "Brno / JMK – administrativa a finance, HPP"; [blank] is the "start from scratch" config.
 */
data class FilterConfig(
    // --- Lokalita ---
    val locationFilterEnabled: Boolean = true,
    /** Selected Czech regions (CzechRegion.id). */
    val selectedRegions: List<String> = listOf(CzechRegion.JIHOMORAVSKY.id),
    /** Free-text cities / areas, always accepted (base locality). */
    val localityCities: List<String> = DEFAULT_BRNO_AREA,
    /** "Celá ČR / plně na dálku" – accept any location. */
    val wholeCzechia: Boolean = false,
    /** With Home office, also accept jobs in the wider selected regions / wider radius. */
    val allowWiderAreaWithHomeOffice: Boolean = true,

    // --- Bydliště a dojezd (radius) ---
    val radiusEnabled: Boolean = false,
    val residenceName: String = "",
    val residenceLat: Double? = null,
    val residenceLng: Double? = null,
    val radiusKm: Int = 25,
    /** Wider radius accepted when the offer includes Home office (if the wider rule is on). */
    val widerRadiusKm: Int = 60,

    // --- Home office modes (empty = any) ---
    val homeOfficeModes: List<String> = emptyList(),

    // --- Úvazek (empty = any) ---
    val employmentTypes: List<String> = listOf(EmploymentType.FULL_TIME_HPP.id),

    // --- Směny / ŘP ---
    val shiftPreference: ShiftPreference = ShiftPreference.NO_SHIFTS,
    val excludeDrivingLicence: Boolean = true,

    // --- Jazyk inzerátu (empty = any) ---
    val postingLanguages: List<String> = listOf(PostingLanguage.CZECH.id, PostingLanguage.ENGLISH.id),

    // --- Obor ---
    val fieldFilterEnabled: Boolean = true,
    /** Selected job fields (JobField.id); multiple fields within one profile. */
    val selectedFields: List<String> = listOf(JobField.ADMIN.id, JobField.FINANCE.id),
    /** Extra custom field keywords / positions. */
    val fieldKeywords: List<String> = DEFAULT_FIELD_KEYWORDS,

    // --- Mzda ---
    val salaryFilterEnabled: Boolean = true,
    val requireStatedSalary: Boolean = true,
    val minSalaryCzk: Int = 45_000,

    // --- Zaměstnavatel ---
    val excludeAgencies: Boolean = true,
    val agencyBlacklist: List<String> = DEFAULT_AGENCY_BLACKLIST,

    val customPositiveKeywords: List<String> = emptyList(),
    val customNegativeKeywords: List<String> = emptyList(),

    // --- Pravidla profilu: Musí platit / Výhoda / Vyloučit ---
    val mustHaveKeywords: List<String> = emptyList(),
    val niceToHaveKeywords: List<String> = emptyList(),
    val dealBreakerKeywords: List<String> = emptyList(),

    // --- Přímé kariérní stránky firem (direct-companies-cz.json) ---
    val enabledDirectSectors: List<String> = emptyList(),
    val enabledDirectCompanies: List<String> = emptyList()
) {
    val excludeShiftWork: Boolean get() = shiftPreference != ShiftPreference.ANY
    val excludeGerman: Boolean
        get() = postingLanguages.isNotEmpty() && PostingLanguage.GERMAN.id !in postingLanguages

    fun regions(): List<CzechRegion> = selectedRegions.mapNotNull(CzechRegion::byId)
    fun employment(): List<EmploymentType> = employmentTypes.mapNotNull(EmploymentType::byId)
    fun hoModes(): List<HomeOfficeMode> = homeOfficeModes.mapNotNull(HomeOfficeMode::byId)
    fun fields(): List<JobField> = selectedFields.mapNotNull(JobField::byId)
    fun languages(): List<PostingLanguage> = postingLanguages.mapNotNull(PostingLanguage::byId)

    fun serialize(): String {
        val map = linkedMapOf(
            "v" to "2",
            "locationFilterEnabled" to locationFilterEnabled.toString(),
            "selectedRegions" to joinList(selectedRegions),
            "localityCities" to joinList(localityCities),
            "wholeCzechia" to wholeCzechia.toString(),
            "allowWiderAreaWithHomeOffice" to allowWiderAreaWithHomeOffice.toString(),
            "radiusEnabled" to radiusEnabled.toString(),
            "residenceName" to residenceName.replace("\n", " "),
            "residenceLat" to (residenceLat?.toString() ?: ""),
            "residenceLng" to (residenceLng?.toString() ?: ""),
            "radiusKm" to radiusKm.toString(),
            "widerRadiusKm" to widerRadiusKm.toString(),
            "homeOfficeModes" to joinList(homeOfficeModes),
            "employmentTypes" to joinList(employmentTypes),
            "shiftPreference" to shiftPreference.id,
            "excludeDrivingLicence" to excludeDrivingLicence.toString(),
            "postingLanguages" to joinList(postingLanguages),
            "fieldFilterEnabled" to fieldFilterEnabled.toString(),
            "selectedFields" to joinList(selectedFields),
            "fieldKeywords" to joinList(fieldKeywords),
            "salaryFilterEnabled" to salaryFilterEnabled.toString(),
            "requireStatedSalary" to requireStatedSalary.toString(),
            "minSalaryCzk" to minSalaryCzk.toString(),
            "excludeAgencies" to excludeAgencies.toString(),
            "agencyBlacklist" to joinList(agencyBlacklist),
            "customPositiveKeywords" to joinList(customPositiveKeywords),
            "customNegativeKeywords" to joinList(customNegativeKeywords),
            "mustHaveKeywords" to joinList(mustHaveKeywords),
            "niceToHaveKeywords" to joinList(niceToHaveKeywords),
            "dealBreakerKeywords" to joinList(dealBreakerKeywords),
            "enabledDirectSectors" to joinList(enabledDirectSectors),
            "enabledDirectCompanies" to joinList(enabledDirectCompanies),
            // legacy mirrors (v0.1 keys) so older readers / debugging stay meaningful
            "conditionalLocationEnabled" to locationFilterEnabled.toString(),
            "fullTimeHppOnly" to (employmentTypes == listOf(EmploymentType.FULL_TIME_HPP.id)).toString()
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

        /** Friend preset = starting defaults of v0.1 (kept for backward compatibility). */
        fun defaults(): FilterConfig = FilterConfig()

        fun friendPreset(): FilterConfig = FilterConfig()

        /** "Začít od nuly": nothing restricted, user picks everything freely. */
        fun blank(): FilterConfig = FilterConfig(
            locationFilterEnabled = true,
            selectedRegions = emptyList(),
            localityCities = emptyList(),
            wholeCzechia = false,
            allowWiderAreaWithHomeOffice = false,
            employmentTypes = emptyList(),
            shiftPreference = ShiftPreference.ANY,
            excludeDrivingLicence = false,
            postingLanguages = emptyList(),
            fieldFilterEnabled = true,
            selectedFields = emptyList(),
            fieldKeywords = emptyList(),
            salaryFilterEnabled = false,
            requireStatedSalary = false,
            excludeAgencies = false
        )

        fun parseMap(raw: String?): Map<String, String> {
            if (raw.isNullOrBlank()) return emptyMap()
            return raw.lines()
                .mapNotNull { line ->
                    val idx = line.indexOf('=')
                    if (idx <= 0) null else line.substring(0, idx) to line.substring(idx + 1)
                }
                .toMap()
        }

        fun deserialize(raw: String?): FilterConfig {
            if (raw.isNullOrBlank()) return defaults()
            return fromMap(parseMap(raw))
        }

        /** Backward compatible: understands both v0.1 configs and the new generic format. */
        fun fromMap(map: Map<String, String>): FilterConfig {
            val d = defaults()
            fun b(key: String, def: Boolean) = map[key]?.toBooleanStrictOrNull() ?: def
            fun l(key: String): List<String>? = map[key]?.let(::splitList)
            val isV2 = map.containsKey("selectedRegions") || map.containsKey("employmentTypes") ||
                map.containsKey("locationFilterEnabled")

            val locationEnabled: Boolean
            val regions: List<String>
            val cities: List<String>
            if (isV2) {
                locationEnabled = b("locationFilterEnabled", d.locationFilterEnabled)
                regions = l("selectedRegions") ?: d.selectedRegions
                cities = l("localityCities") ?: d.localityCities
            } else {
                // v0.1: conditional Brno / South Moravia rule
                locationEnabled = b("conditionalLocationEnabled", d.locationFilterEnabled)
                regions = if (map.containsKey("southMoraviaKeywords")) listOf(CzechRegion.JIHOMORAVSKY.id) else d.selectedRegions
                cities = l("brnoAreaKeywords") ?: d.localityCities
            }

            val employment: List<String> = if (map.containsKey("employmentTypes")) {
                l("employmentTypes") ?: emptyList()
            } else {
                val hppOnly = map["fullTimeHppOnly"]?.toBooleanStrictOrNull()
                when (hppOnly) {
                    false -> emptyList()
                    else -> d.employmentTypes
                }
            }

            val shift = map["shiftPreference"]?.let(ShiftPreference::byId)
                ?: map["excludeShiftWork"]?.toBooleanStrictOrNull()?.let {
                    if (it) ShiftPreference.NO_SHIFTS else ShiftPreference.ANY
                } ?: d.shiftPreference

            val langs: List<String> = if (map.containsKey("postingLanguages")) {
                l("postingLanguages") ?: emptyList()
            } else {
                when (map["excludeGerman"]?.toBooleanStrictOrNull()) {
                    false -> emptyList()
                    else -> d.postingLanguages
                }
            }

            val selFields: List<String> = if (map.containsKey("selectedFields")) {
                l("selectedFields") ?: emptyList()
            } else d.selectedFields

            return FilterConfig(
                locationFilterEnabled = locationEnabled,
                selectedRegions = regions.filter { CzechRegion.byId(it) != null },
                localityCities = cities,
                wholeCzechia = b("wholeCzechia", d.wholeCzechia),
                allowWiderAreaWithHomeOffice = b("allowWiderAreaWithHomeOffice", d.allowWiderAreaWithHomeOffice),
                radiusEnabled = b("radiusEnabled", d.radiusEnabled),
                residenceName = map["residenceName"] ?: d.residenceName,
                residenceLat = map["residenceLat"]?.toDoubleOrNull(),
                residenceLng = map["residenceLng"]?.toDoubleOrNull(),
                radiusKm = (map["radiusKm"]?.toIntOrNull() ?: d.radiusKm).coerceIn(1, 300),
                widerRadiusKm = (map["widerRadiusKm"]?.toIntOrNull() ?: d.widerRadiusKm).coerceIn(1, 400),
                homeOfficeModes = (l("homeOfficeModes") ?: d.homeOfficeModes).filter { HomeOfficeMode.byId(it) != null },
                employmentTypes = employment.filter { EmploymentType.byId(it) != null },
                shiftPreference = shift,
                excludeDrivingLicence = b("excludeDrivingLicence", d.excludeDrivingLicence),
                postingLanguages = langs.filter { PostingLanguage.byId(it) != null },
                fieldFilterEnabled = b("fieldFilterEnabled", d.fieldFilterEnabled),
                selectedFields = selFields.filter { JobField.byId(it) != null },
                fieldKeywords = l("fieldKeywords") ?: d.fieldKeywords,
                salaryFilterEnabled = b("salaryFilterEnabled", d.salaryFilterEnabled),
                requireStatedSalary = b("requireStatedSalary", d.requireStatedSalary),
                minSalaryCzk = map["minSalaryCzk"]?.toIntOrNull() ?: d.minSalaryCzk,
                excludeAgencies = b("excludeAgencies", d.excludeAgencies),
                agencyBlacklist = l("agencyBlacklist") ?: d.agencyBlacklist,
                customPositiveKeywords = l("customPositiveKeywords") ?: d.customPositiveKeywords,
                customNegativeKeywords = l("customNegativeKeywords") ?: d.customNegativeKeywords,
                mustHaveKeywords = l("mustHaveKeywords") ?: d.mustHaveKeywords,
                niceToHaveKeywords = l("niceToHaveKeywords") ?: d.niceToHaveKeywords,
                dealBreakerKeywords = l("dealBreakerKeywords") ?: d.dealBreakerKeywords,
                enabledDirectSectors = l("enabledDirectSectors") ?: d.enabledDirectSectors,
                enabledDirectCompanies = l("enabledDirectCompanies") ?: d.enabledDirectCompanies
            )
        }

        /** Keeps the explicitly-set marker so an intentionally empty list survives a round trip. */
        fun joinList(items: List<String>): String =
            (if (items.isEmpty()) listOf(EMPTY_MARKER) else items)
                .map { it.trim().replace("|", " ").replace("\n", " ") }
                .filter { it.isNotEmpty() }
                .joinToString("|")

        const val EMPTY_MARKER = "~"

        fun splitList(raw: String): List<String> =
            if (raw.isBlank() || raw.trim() == EMPTY_MARKER) emptyList()
            else raw.split("|").map { it.trim() }.filter { it.isNotEmpty() }
    }
}

/** Optional starting templates offered in step 1 of the wizard. */
enum class FilterPreset(val id: String, val label: String, val suggestedName: String) {
    BLANK("blank", "Začít od nuly", "Nové hledání"),
    FRIEND_BRNO_ADMIN("friend_brno_admin", "Brno / JMK – administrativa a finance, HPP", "Administrativa Brno"),
    REMOTE_FINANCE("remote_finance", "Finance – plně na dálku (celá ČR)", "Remote Finance");

    fun config(): FilterConfig = when (this) {
        BLANK -> FilterConfig.blank()
        FRIEND_BRNO_ADMIN -> FilterConfig.friendPreset()
        REMOTE_FINANCE -> FilterConfig.blank().copy(
            wholeCzechia = true,
            homeOfficeModes = listOf(HomeOfficeMode.FULL_REMOTE.id, HomeOfficeMode.HYBRID.id),
            selectedFields = listOf(JobField.FINANCE.id),
            employmentTypes = listOf(EmploymentType.FULL_TIME_HPP.id, EmploymentType.ICO.id),
            salaryFilterEnabled = true,
            requireStatedSalary = false,
            minSalaryCzk = 45_000
        )
    }
}
data class AppSettings(
    val notificationMode: NotificationMode = NotificationMode.DAILY_SUMMARY,
    val dailySummaryHour: Int = 8,
    val dailySummaryMinute: Int = 0,
    val checkIntervalHours: Int = 4,
    val wifiOnly: Boolean = false,
    val networkDataMode: NetworkDataMode = NetworkDataMode.HYBRID,
    val monthlyMobileCapMb: Int = 0, // 0 = bez limitu
    val requireChargingForAi: Boolean = false,
    val allowModelDownloadOnMobile: Boolean = false,
    val selectedGemmaVariant: GemmaModelVariant = GemmaModelVariant.NONE,
    val aiProviderType: AiProviderType = AiProviderType.AUTO,
    val claudeModel: String = CloudAiProvider.CLAUDE.defaultModel,
    val geminiModel: String = CloudAiProvider.GEMINI.defaultModel,
    val openaiModel: String = CloudAiProvider.OPENAI.defaultModel,
    val grokModel: String = CloudAiProvider.GROK.defaultModel,
    val aiMaxCallsPerCheck: Int = 10,
    val wifiServerEnabled: Boolean = false,
    val wifiServerPort: Int = 8080,
    val mcpServerEnabled: Boolean = false,
    val sourceCooldownOption: SourceCooldownOption = SourceCooldownOption.HOURS_24,
    val hasShownAboutOnFirstLaunch: Boolean = false,
    val hasPromptedInitialPermissions: Boolean = false,
    val lastBackgroundCheckAt: Long = 0L,
    val lastBackgroundCheckStatus: String = "",
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val learningEnabled: Boolean = true,
    val learningAffectsManualSearchRanking: Boolean = true
) {
    /** Effective mode honoring legacy wifiOnly flag when explicitly set. */
    val effectiveNetworkMode: NetworkDataMode
        get() = if (wifiOnly) NetworkDataMode.WIFI_ONLY else networkDataMode

    fun formattedSummaryTime(): String =
        String.format("%02d:%02d", dailySummaryHour.coerceIn(0, 23), dailySummaryMinute.coerceIn(0, 59))

    fun serialize(): String = listOf(
        "notificationMode=${notificationMode.name}",
        "dailySummaryHour=$dailySummaryHour",
        "dailySummaryMinute=$dailySummaryMinute",
        "checkIntervalHours=$checkIntervalHours",
        "wifiOnly=$wifiOnly",
        "networkDataMode=${networkDataMode.id}",
        "monthlyMobileCapMb=$monthlyMobileCapMb",
        "requireChargingForAi=$requireChargingForAi",
        "allowModelDownloadOnMobile=$allowModelDownloadOnMobile",
        "selectedGemmaVariant=${selectedGemmaVariant.id}",
        "aiProviderType=${aiProviderType.id}",
        "claudeModel=${claudeModel.replace("\n", " ").trim()}",
        "geminiModel=${geminiModel.replace("\n", " ").trim()}",
        "openaiModel=${openaiModel.replace("\n", " ").trim()}",
        "grokModel=${grokModel.replace("\n", " ").trim()}",
        "aiMaxCallsPerCheck=$aiMaxCallsPerCheck",
        "wifiServerEnabled=$wifiServerEnabled",
        "wifiServerPort=$wifiServerPort",
        "mcpServerEnabled=$mcpServerEnabled",
        "sourceCooldownOption=${sourceCooldownOption.id}",
        "hasShownAboutOnFirstLaunch=$hasShownAboutOnFirstLaunch",
        "hasPromptedInitialPermissions=$hasPromptedInitialPermissions",
        "lastBackgroundCheckAt=$lastBackgroundCheckAt",
        "lastBackgroundCheckStatus=${lastBackgroundCheckStatus.replace("\n", " ")}",
        "themeMode=${themeMode.id}",
        "learningEnabled=$learningEnabled",
        "learningAffectsManualSearchRanking=$learningAffectsManualSearchRanking"
    ).joinToString("\n")

    companion object {
        val ALLOWED_INTERVALS = listOf(2, 4, 6, 12, 24)
        val ALLOWED_AI_CALL_BUDGETS = listOf(5, 10, 25)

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
            val legacyWifiOnly = map["wifiOnly"]?.toBooleanStrictOrNull() ?: d.wifiOnly
            val netMode = map["networkDataMode"]?.let(NetworkDataMode::fromId)
                ?: if (legacyWifiOnly) NetworkDataMode.WIFI_ONLY else d.networkDataMode
            return AppSettings(
                notificationMode = mode,
                dailySummaryHour = (map["dailySummaryHour"]?.toIntOrNull() ?: d.dailySummaryHour).coerceIn(0, 23),
                dailySummaryMinute = (map["dailySummaryMinute"]?.toIntOrNull() ?: d.dailySummaryMinute).coerceIn(0, 59),
                checkIntervalHours = (map["checkIntervalHours"]?.toIntOrNull() ?: d.checkIntervalHours).let {
                    if (it in ALLOWED_INTERVALS) it else d.checkIntervalHours
                },
                wifiOnly = netMode == NetworkDataMode.WIFI_ONLY,
                networkDataMode = netMode,
                monthlyMobileCapMb = (map["monthlyMobileCapMb"]?.toIntOrNull() ?: d.monthlyMobileCapMb).coerceIn(0, 100_000),
                requireChargingForAi = map["requireChargingForAi"]?.toBooleanStrictOrNull() ?: d.requireChargingForAi,
                allowModelDownloadOnMobile = map["allowModelDownloadOnMobile"]?.toBooleanStrictOrNull() ?: d.allowModelDownloadOnMobile,
                selectedGemmaVariant = GemmaModelVariant.fromId(map["selectedGemmaVariant"]),
                aiProviderType = AiProviderType.fromId(map["aiProviderType"]),
                claudeModel = map["claudeModel"]?.trim()?.takeIf { it.isNotBlank() } ?: d.claudeModel,
                geminiModel = map["geminiModel"]?.trim()?.takeIf { it.isNotBlank() } ?: d.geminiModel,
                openaiModel = map["openaiModel"]?.trim()?.takeIf { it.isNotBlank() } ?: d.openaiModel,
                grokModel = map["grokModel"]?.trim()?.takeIf { it.isNotBlank() } ?: d.grokModel,
                aiMaxCallsPerCheck = (map["aiMaxCallsPerCheck"]?.toIntOrNull() ?: d.aiMaxCallsPerCheck).let {
                    if (it in ALLOWED_AI_CALL_BUDGETS) it else d.aiMaxCallsPerCheck
                },
                wifiServerEnabled = map["wifiServerEnabled"]?.toBooleanStrictOrNull() ?: d.wifiServerEnabled,
                wifiServerPort = (map["wifiServerPort"]?.toIntOrNull() ?: d.wifiServerPort).coerceIn(1024, 65535),
                mcpServerEnabled = map["mcpServerEnabled"]?.toBooleanStrictOrNull() ?: d.mcpServerEnabled,
                sourceCooldownOption = SourceCooldownOption.fromId(map["sourceCooldownOption"]),
                hasShownAboutOnFirstLaunch = map["hasShownAboutOnFirstLaunch"]?.toBooleanStrictOrNull() ?: d.hasShownAboutOnFirstLaunch,
                hasPromptedInitialPermissions = map["hasPromptedInitialPermissions"]?.toBooleanStrictOrNull() ?: d.hasPromptedInitialPermissions,
                lastBackgroundCheckAt = map["lastBackgroundCheckAt"]?.toLongOrNull() ?: d.lastBackgroundCheckAt,
                lastBackgroundCheckStatus = map["lastBackgroundCheckStatus"] ?: d.lastBackgroundCheckStatus,
                themeMode = ThemeMode.fromId(map["themeMode"]),
                learningEnabled = map["learningEnabled"]?.toBooleanStrictOrNull() ?: d.learningEnabled,
                learningAffectsManualSearchRanking = map["learningAffectsManualSearchRanking"]?.toBooleanStrictOrNull() ?: d.learningAffectsManualSearchRanking
            )
        }
    }
}
