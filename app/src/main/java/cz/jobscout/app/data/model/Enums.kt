package cz.jobscout.app.data.model

enum class NotificationMode(val labelCz: String, val descriptionCz: String) {
    DAILY_SUMMARY("Denní souhrn", "Jedna přehledná zpráva denně v nastavený čas"),
    IMMEDIATE("Okamžitě", "Upozornění hned při nalezení nové shody"),
    OFF("Vypnuto", "Bez notifikací, nabídky si zkontroluji sama")
}

enum class PortalId(
    val id: String,
    val displayName: String,
    val domain: String,
    val loginUrl: String,
    val searchUrls: List<String>,
    val requiresLogin: Boolean,
    val defaultEnabled: Boolean,
    val isCore: Boolean,
    val shortNoteCz: String
) {
    JOBS_CZ(
        id = "jobs_cz",
        displayName = "Jobs.cz",
        domain = "www.jobs.cz",
        loginUrl = "https://www.jobs.cz/prihlaseni/",
        searchUrls = listOf(
            "https://www.jobs.cz/prace/jihomoravsky-kraj/?field%5B%5D=200900001&field%5B%5D=200900008&employment%5B%5D=full",
            "https://www.jobs.cz/prace/brno/?q%5B%5D=administrativa+finance"
        ),
        requiresLogin = true,
        defaultEnabled = true,
        isCore = true,
        shortNoteCz = "Placené předplatné (Alma Career) — přihlásit 1× ve WebView"
    ),
    PRACE_CZ(
        id = "prace_cz",
        displayName = "Prace.cz",
        domain = "www.prace.cz",
        loginUrl = "https://www.prace.cz/prihlaseni/",
        searchUrls = listOf(
            "https://www.prace.cz/nabidky/jihomoravsky-kraj/?q=administrativa",
            "https://www.prace.cz/nabidky/jihomoravsky-kraj/?q=finance"
        ),
        requiresLogin = true,
        defaultEnabled = true,
        isCore = true,
        shortNoteCz = "Placené předplatné (Alma Career) — přihlásit 1× ve WebView"
    ),
    JENPRACE_CZ(
        id = "jenprace_cz",
        displayName = "JenPráce.cz",
        domain = "www.jenprace.cz",
        loginUrl = "https://www.jenprace.cz/prihlaseni",
        searchUrls = listOf(
            "https://www.jenprace.cz/jihomoravsky-kraj/administrativa",
            "https://www.jenprace.cz/jihomoravsky-kraj/ekonomika-finance"
        ),
        requiresLogin = false,
        defaultEnabled = true,
        isCore = true,
        shortNoteCz = "Silný v administrativě, funguje i bez přihlášení"
    ),
    LINKEDIN(
        id = "linkedin",
        displayName = "LinkedIn",
        domain = "www.linkedin.com",
        loginUrl = "https://www.linkedin.com/login",
        searchUrls = listOf(
            "https://www.linkedin.com/jobs/search/?keywords=finance%20administration&location=South%20Moravia%2C%20Czechia",
            "https://www.linkedin.com/jobs/search/?keywords=administrativa%20%C3%BA%C4%8Detn%C3%AD&location=Brno%2C%20Czechia"
        ),
        requiresLogin = true,
        defaultEnabled = true,
        isCore = true,
        shortNoteCz = "Přímí zaměstnavatelé, finance a anglické pozice"
    ),
    INDEED_CZ(
        id = "indeed_cz",
        displayName = "Indeed.cz",
        domain = "cz.indeed.com",
        loginUrl = "https://secure.indeed.com/auth",
        searchUrls = listOf(
            "https://cz.indeed.com/jobs?q=administrativa+OR+finance&l=Jihomoravsk%C3%BD+kraj"
        ),
        requiresLogin = false,
        defaultEnabled = true,
        isCore = true,
        shortNoteCz = "Mezinárodní firmy a role v angličtině"
    ),
    JOOBLE(
        id = "jooble",
        displayName = "Jooble",
        domain = "cz.jooble.org",
        loginUrl = "https://cz.jooble.org/",
        searchUrls = listOf(
            "https://cz.jooble.org/SearchResult?rgns=Jihomoravsk%C3%BD%20kraj&ukw=administrativa%20finance"
        ),
        requiresLogin = false,
        defaultEnabled = false,
        isCore = false,
        shortNoteCz = "Volitelný agregátor (~1 000 pracovních webů)"
    ),
    PROFESIA_CZ(
        id = "profesia_cz",
        displayName = "Profesia.cz",
        domain = "www.profesia.cz",
        loginUrl = "https://www.profesia.cz/prihlaseni/",
        searchUrls = listOf(
            "https://www.profesia.cz/prace/jihomoravsky-kraj/administrativa/",
            "https://www.profesia.cz/prace/jihomoravsky-kraj/ekonomika-finance-ucetnictvi/"
        ),
        requiresLogin = false,
        defaultEnabled = false,
        isCore = false,
        shortNoteCz = "Silnější pozice na Moravě"
    ),
    VOLNAMISTA_CZ(
        id = "volnamista_cz",
        displayName = "Volnamista.cz",
        domain = "www.volnamista.cz",
        loginUrl = "https://www.volnamista.cz/",
        searchUrls = listOf(
            "https://www.volnamista.cz/prace/brno?q=administrativa"
        ),
        requiresLogin = false,
        defaultEnabled = false,
        isCore = false,
        shortNoteCz = "Napojení na databázi Úřadu práce (veřejný sektor)"
    ),
    PRACE_ZA_ROHEM(
        id = "prace_za_rohem",
        displayName = "Práce za rohem",
        domain = "www.pracezarohem.cz",
        loginUrl = "https://www.pracezarohem.cz/",
        searchUrls = listOf(
            "https://www.pracezarohem.cz/nabidky/jihomoravsky/brno-mesto"
        ),
        requiresLogin = false,
        defaultEnabled = false,
        isCore = false,
        shortNoteCz = "Alma Career — silně se překrývá s Jobs.cz a Prace.cz"
    );

    companion object {
        fun fromId(id: String): PortalId? = entries.firstOrNull { it.id == id }
    }
}

enum class SourceHealthState(val labelCz: String) {
    HEALTHY("V pořádku"),
    DEGRADED("Zhoršený stav"),
    PAUSED_COOLDOWN("Pozastaveno"),
    DISABLED_BY_USER("Vypnuto uživatelem");

    companion object {
        fun fromName(name: String?): SourceHealthState =
            entries.firstOrNull { it.name == name } ?: HEALTHY
    }
}

enum class SourceCooldownOption(
    val id: String,
    val labelCz: String,
    val durationMs: Long
) {
    HOURS_6("6h", "6 hodin", 6L * 3_600_000L),
    HOURS_24("24h", "24 hodin", 24L * 3_600_000L),
    HOURS_72("72h", "72 hodin", 72L * 3_600_000L),
    MANUAL_ONLY("manual", "Do ručního obnovení", Long.MAX_VALUE);

    companion object {
        fun fromId(id: String?): SourceCooldownOption =
            entries.firstOrNull { it.id == id || it.name == id } ?: HOURS_24
    }
}

enum class JobSortOption(val id: String, val labelCz: String) {
    MATCH_SCORE("score", "Hodnocení"),
    NEWEST("newest", "Nejnovější"),
    SALARY_DESC("salary", "Mzda");

    companion object {
        fun fromId(id: String?): JobSortOption =
            entries.firstOrNull { it.id == id || it.name == id } ?: MATCH_SCORE
    }
}

enum class NetworkDataMode(val id: String, val labelCz: String, val descriptionCz: String) {
    WIFI_ONLY(
        "wifi_only",
        "Jen Wi-Fi",
        "Všechny portály, firemní stránky i stažení AI jen na Wi-Fi"
    ),
    HYBRID(
        "hybrid",
        "Hybridní (doporučeno)",
        "Klasické portály i na datech, firemní stránky a AI model jen na Wi-Fi"
    ),
    WIFI_AND_MOBILE(
        "wifi_and_mobile",
        "Wi-Fi + mobilní data",
        "Kontrola portálů i firemních stránek na libovolném připojení"
    );

    companion object {
        fun fromId(id: String?): NetworkDataMode =
            entries.firstOrNull { it.id == id || it.name == id } ?: HYBRID
    }
}

enum class GemmaModelVariant(
    val id: String,
    val displayName: String,
    val fileName: String,
    val sizeBytes: Long,
    val minRamGb: Int,
    val downloadUrl: String,
    val expectedSha256: String
) {
    NONE(
        id = "none",
        displayName = "Žádný (jen pravidla)",
        fileName = "",
        sizeBytes = 0L,
        minRamGb = 0,
        downloadUrl = "",
        expectedSha256 = ""
    ),
    E2B(
        id = "e2b",
        displayName = "Gemma 4 E2B (2,58 GB)",
        fileName = "gemma-4-E2B-it.litertlm",
        sizeBytes = 2_583_000_000L,
        minRamGb = 8,
        downloadUrl = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm",
        expectedSha256 = ""
    ),
    E4B(
        id = "e4b",
        displayName = "Gemma 4 E4B (3,66 GB)",
        fileName = "gemma-4-E4B-it.litertlm",
        sizeBytes = 3_660_000_000L,
        minRamGb = 12,
        downloadUrl = "https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/resolve/main/gemma-4-E4B-it.litertlm",
        expectedSha256 = ""
    );

    companion object {
        fun fromId(id: String?): GemmaModelVariant =
            entries.firstOrNull { it.id == id || it.name == id } ?: NONE
    }
}

enum class AiCoreStatus(val labelCz: String) {
    AVAILABLE("Dostupný v systému (AICore)"),
    DOWNLOADABLE("Lze stáhnout přes AICore"),
    DOWNLOADING("Stahuje se v systému"),
    UNAVAILABLE("Nedostupný — použije se LiteRT-LM");
}

enum class ApplicationStatus(
    val id: String,
    val labelCz: String
) {
    NEW("NEW", "Nová"),
    SAVED("SAVED", "Zajímá mě"),
    APPLIED("APPLIED", "Posláno CV"),
    INTERVIEW("INTERVIEW", "Pohovor"),
    REJECTED("REJECTED", "Nevyšlo");

    companion object {
        fun fromId(id: String?): ApplicationStatus =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) || it.name.equals(id, ignoreCase = true) } ?: NEW
    }
}

enum class ProcessStage(
    val id: String,
    val labelCz: String,
    val isClosed: Boolean = false,
    val isCelebratory: Boolean = false
) {
    INTERESTED("INTERESTED", "Zajímá mě"),
    CV_SENT("CV_SENT", "Posláno CV"),
    INTERVIEW("INTERVIEW", "Pohovor"),
    OFFER("OFFER", "Nabídka"),
    ACCEPTED("ACCEPTED", "Přijetí", isCelebratory = true),
    CONTRACT_SIGNED("CONTRACT_SIGNED", "Smlouva podepsána", isCelebratory = true),
    STARTED("STARTED", "Nástup", isCelebratory = true),
    CLOSED_REJECTED("CLOSED_REJECTED", "Nevyšlo", isClosed = true),
    CLOSED_WITHDRAWN("CLOSED_WITHDRAWN", "Staženo", isClosed = true);

    companion object {
        fun fromId(id: String?): ProcessStage =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) || it.name.equals(id, ignoreCase = true) }
                ?: INTERESTED

        fun fromLegacyApplicationStatus(status: String?): ProcessStage = when (status?.uppercase()) {
            "APPLIED" -> CV_SENT
            "INTERVIEW" -> INTERVIEW
            "REJECTED" -> CLOSED_REJECTED
            else -> INTERESTED
        }
    }
}

enum class InterviewFormat(
    val id: String,
    val labelCz: String
) {
    ONLINE("ONLINE", "Online"),
    IN_PERSON("IN_PERSON", "Osobně"),
    PHONE("PHONE", "Telefon");

    companion object {
        fun fromId(id: String?): InterviewFormat =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) || it.name.equals(id, ignoreCase = true) }
                ?: ONLINE
    }
}

enum class ProcessFilter(val labelCz: String) {
    ACTIVE("Aktivní"),
    INTERESTED("Zajímá mě"),
    CV_SENT("Posláno CV"),
    INTERVIEW("Pohovor"),
    OFFER("Nabídka"),
    SUCCESS("Přijetí"),
    CLOSED("Uzavřeno")
}

enum class ProcessSortOption(val labelCz: String) {
    NEXT_EVENT("Nejbližší termín"),
    UPDATED_DESC("Naposledy upraveno"),
    CV_SENT_DESC("Datum poslání CV"),
    SALARY_DESC("Mzda")
}

enum class ThemeMode(
    val id: String,
    val labelCz: String
) {
    SYSTEM("SYSTEM", "Podle systému"),
    LIGHT("LIGHT", "Světlý"),
    DARK("DARK", "Tmavý");

    companion object {
        fun fromId(id: String?): ThemeMode =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) || it.name.equals(id, ignoreCase = true) }
                ?: SYSTEM
    }
}
