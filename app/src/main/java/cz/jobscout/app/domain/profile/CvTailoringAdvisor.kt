package cz.jobscout.app.domain.profile

import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.model.WorkProfileSnapshot
import cz.jobscout.app.domain.ai.AiEngine
import cz.jobscout.app.domain.filter.JobSearchSynonyms

/**
 * Deterministic, 100% offline analysis comparing a user's [WorkProfileSnapshot] against a concrete job posting.
 *
 * ANTI-DISCRIMINATION GUARANTEE:
 * Accepts ONLY [WorkProfileSnapshot], which structurally excludes displayName, ageYears, gender,
 * and contact details. Personal attributes can never enter CV tailoring analysis or AI prompts.
 */
data class CvTailoringAnalysis(
    val matchedHighlights: List<String> = emptyList(),
    val missingKeywords: List<String> = emptyList(),
    val matchedCount: Int = 0,
    val totalJobSignals: Int = 0,
    val coveragePercent: Int = 0,
    val summaryCz: String = "",
    val practicalTip: String = ""
)

data class CvAiTailoringAdvice(
    val introHighlights: List<String> = emptyList(),
    val experienceTweaks: List<String> = emptyList(),
    val gapSuggestions: List<String> = emptyList(),
    val engine: AiEngine = AiEngine.RULES,
    val modelId: String = "",
    val errorCz: String? = null
) {
    val hasContent: Boolean
        get() = introHighlights.isNotEmpty() || experienceTweaks.isNotEmpty() || gapSuggestions.isNotEmpty()
}

object CvTailoringAdvisor {

    private data class SignalRule(
        val canonicalLabel: String,
        val patterns: List<String>,
        val wholeWord: Boolean = false
    )

    private val JOB_SIGNAL_RULES: List<SignalRule> = listOf(
        // Office, admin & business tools
        SignalRule("MS Excel", listOf("excel", "kontingencni tabulk", "vlookup", "svyhledat")),
        SignalRule("MS Office", listOf("ms office", "microsoft office", "powerpoint", "ms word", "outlook")),
        SignalRule("Google Workspace", listOf("google workspace", "google sheets", "google docs")),
        SignalRule("Power BI", listOf("power bi", "powerbi")),
        SignalRule("SAP", listOf("sap"), wholeWord = true),
        SignalRule("Pohoda", listOf("pohoda"), wholeWord = true),
        SignalRule("Helios", listOf("helios"), wholeWord = true),
        SignalRule("CRM systémy", listOf("crm", "salesforce", "hubspot", "pipedrive"), wholeWord = true),
        SignalRule("ERP systémy", listOf("erp", "navision", "abra"), wholeWord = true),
        SignalRule("Účetnictví", listOf("ucetnictvi", "ucetni", "accountant", "podvojne ucetnictvi")),
        SignalRule("Fakturace", listOf("fakturac", "faktury", "fakturant")),
        SignalRule("Mzdové účetnictví", listOf("mzdov", "payroll")),
        SignalRule("Administrativa", listOf("administrativ", "back-office", "back office", "kancelarsk")),
        SignalRule("Zákaznická podpora", listOf("zakaznicka podpora", "helpdesk", "call centr", "klientsky servis", "customer support")),
        SignalRule("Komunikace s klienty", listOf("komunikace s klienty", "pece o klienty", "komunikace se zakazniky", "client communication")),
        SignalRule("Obchod a péče o klienty", listOf("obchodni dovednost", "akvizic", "account manager", "b2b", "b2c")),
        SignalRule("Projektové řízení", listOf("projektove rizeni", "project management", "projektovy manazer", "project manager")),
        SignalRule("Scrum / Agile", listOf("scrum", "agile", "agilni", "kanban")),
        SignalRule("Jira / Confluence", listOf("jira", "confluence")),
        SignalRule("Logistika", listOf("logistik", "dodavatelsk", "supply chain", "dispecer")),
        SignalRule("Skladové hospodářství", listOf("skladov", "inventur", "wms")),
        SignalRule("Marketing", listOf("marketing", "socialni site", "social media", "kampan")),
        SignalRule("SEO / analytika", listOf("seo", "google analytics", "ppc"), wholeWord = true),
        SignalRule("Copywriting", listOf("copywriting", "tvorba obsahu", "content")),
        SignalRule("Personalistika", listOf("personalistik", "nabor", "recruit")),

        // Tech & engineering
        SignalRule("SQL", listOf("sql", "postgresql", "mysql", "oracle db"), wholeWord = true),
        SignalRule("Python", listOf("python"), wholeWord = true),
        SignalRule("Java", listOf("java"), wholeWord = true),
        SignalRule("Kotlin", listOf("kotlin"), wholeWord = true),
        SignalRule("TypeScript / JS", listOf("typescript", "javascript", "node.js", "nodejs")),
        SignalRule("React", listOf("react", "reactjs"), wholeWord = true),
        SignalRule("Docker", listOf("docker", "kontejner")),
        SignalRule("Kubernetes", listOf("kubernetes", "k8s"), wholeWord = true),
        SignalRule("Linux", listOf("linux", "bash", "unix"), wholeWord = true),
        SignalRule("Git", listOf("git", "github", "gitlab"), wholeWord = true),
        SignalRule("Kyberbezpečnost", listOf("kyberbezpecnost", "cybersecurity", "infosec", "nis2", "soc analyst")),
        SignalRule("ISO 27001", listOf("iso 27001", "iso27001")),
        SignalRule("Správa sítí", listOf("sprava siti", "networking", "tcp/ip", "firewall", "cisco")),
        SignalRule("AutoCAD", listOf("autocad")),
        SignalRule("SolidWorks", listOf("solidworks")),

        // Languages
        SignalRule("Angličtina", listOf("anglic", "anglick", "english", "aj b1", "aj b2", "aj c1")),
        SignalRule("Němčina", listOf("nemcin", "nemeck", "german", "nj b1", "nj b2")),
        SignalRule("Francouzština", listOf("francouz", "french")),
        SignalRule("Španělština", listOf("spanel", "spanish")),
        SignalRule("Polština", listOf("polst", "polsk", "polish")),

        // Licenses & certifications
        SignalRule("ŘP sk. B", listOf("ridicsk", "rp sk. b", "sk. b", "skupiny b", "aktivni ridic")),
        SignalRule("ŘP sk. C", listOf("rp sk. c", "sk. c", "skupiny c")),
        SignalRule("VZV", listOf("vzv", "vysokozdvizn"), wholeWord = true),
        SignalRule("NV 194 / vyhl. 50", listOf("nv 194", "vyhlaska 50", "vyhl. 50")),
        SignalRule("Svářečský průkaz", listOf("svarecsk", "svarecak")),
        SignalRule("Potravinářský průkaz", listOf("potravinarsk")),
        SignalRule("Bezpečnostní prověrka", listOf("bezpecnostni prover", "nbu"))
    )

    private val ROLE_STOPWORDS = setOf(
        "a", "i", "v", "ve", "na", "pro", "se", "s", "do", "od", "po", "pri", "bez",
        "junior", "senior", "medior", "specialist", "specialista", "pracovnik", "pracovnice",
        "asistent", "asistentka", "manazer", "manager", "vedouci", "team", "tym", "brno", "praha"
    )

    fun analyze(profile: WorkProfileSnapshot, job: JobListingEntity): CvTailoringAnalysis {
        if (!profile.hasWorkData()) {
            return CvTailoringAnalysis(
                summaryCz = "Vyplň alespoň pár dovedností nebo nahraj CV a ukážu ti shodu s touto pozicí.",
                practicalTip = "Začni přidáním hlavní pozice a 3–5 klíčových dovedností do svého profilu."
            )
        }

        val jobRaw = buildString {
            appendLine(job.title)
            if (job.fullDescription.isNotBlank()) appendLine(job.fullDescription)
            if (job.snippet.isNotBlank()) appendLine(job.snippet)
            if (job.contractType.isNotBlank()) appendLine(job.contractType)
            if (job.hasHomeOffice) appendLine("home office")
        }
        val normJob = JobSearchSynonyms.normalize(jobRaw)

        val userItemsRaw = buildList {
            addAll(profile.skills)
            addAll(profile.languages)
            addAll(profile.licenses)
            if (profile.lastOrTargetRole.isNotBlank()) add(profile.lastOrTargetRole)
        }
        val userNormalizedItems = userItemsRaw
            .map { it.trim() to JobSearchSynonyms.normalize(it) }
            .filter { it.second.length >= 2 }

        val userClusterIds = buildSet {
            userNormalizedItems.forEach { (_, norm) ->
                JobSearchSynonyms.clusters.forEach { cluster ->
                    if (cluster.normalizedTerms.any { term -> termMatchesText(term, norm) }) {
                        add(cluster.id)
                    }
                }
            }
        }

        val matched = LinkedHashMap<String, String>() // normalized key -> display label
        val missing = LinkedHashMap<String, String>()

        // 1. Evaluate curated job requirements found in the posting
        for (rule in JOB_SIGNAL_RULES) {
            val ruleInJob = rule.patterns.any { p ->
                val normP = JobSearchSynonyms.normalize(p)
                termMatchesText(normP, normJob, forceWholeWord = rule.wholeWord)
            }
            if (!ruleInJob) continue

            val key = JobSearchSynonyms.normalize(rule.canonicalLabel)
            val userHasRule = userHasSignal(rule, userNormalizedItems, userClusterIds)
            if (userHasRule) {
                matched.putIfAbsent(key, rule.canonicalLabel)
            } else {
                missing.putIfAbsent(key, rule.canonicalLabel)
            }
        }

        // 2. Also match custom user skills/languages/licenses directly or via synonym clusters against the job text
        for ((rawLabel, normUserItem) in userNormalizedItems) {
            if (rawLabel == profile.lastOrTargetRole && normUserItem.split(" ").size > 3) continue
            val directHit = termMatchesText(normUserItem, normJob, forceWholeWord = normUserItem.length <= 3)
            val synonymHit = !directHit && JobSearchSynonyms.clusters.any { cluster ->
                val userInCluster = cluster.normalizedTerms.any { t -> termMatchesText(t, normUserItem) }
                userInCluster && cluster.normalizedTerms.any { t -> termMatchesText(t, normJob) }
            }
            if (directHit || synonymHit) {
                val alreadyRepresented = matched.keys.any { existingKey ->
                    existingKey == normUserItem ||
                        existingKey.contains(normUserItem) ||
                        normUserItem.contains(existingKey)
                }
                if (!alreadyRepresented) {
                    matched.putIfAbsent(normUserItem, rawLabel)
                }
                missing.keys.removeAll { mk -> mk == normUserItem || mk.contains(normUserItem) || normUserItem.contains(mk) }
            }
        }

        // 3. Check meaningful parts from target role (e.g. "Administrativa, back-office")
        if (profile.lastOrTargetRole.isNotBlank()) {
            val roleParts = profile.lastOrTargetRole
                .split(",", "/", "|", "–", "-")
                .map { it.trim() }
                .filter { it.length >= 4 }
            for (part in roleParts) {
                val normPart = JobSearchSynonyms.normalize(part)
                if (normPart in ROLE_STOPWORDS) continue
                val directHit = termMatchesText(normPart, normJob)
                val synonymHit = !directHit && JobSearchSynonyms.clusters.any { cluster ->
                    cluster.normalizedTerms.any { t -> termMatchesText(t, normPart) } &&
                        cluster.normalizedTerms.any { t -> termMatchesText(t, normJob) }
                }
                if (directHit || synonymHit) {
                    val already = matched.keys.any { it == normPart || it.contains(normPart) || normPart.contains(it) }
                    if (!already) matched.putIfAbsent(normPart, part)
                }
            }
        }

        val matchedList = matched.values.take(10)
        val missingList = missing.values.take(10)
        val totalSignals = matchedList.size + missingList.size
        val coverage = if (totalSignals == 0) 0 else ((matchedList.size * 100.0) / totalSignals).toInt().coerceIn(0, 100)

        val summary = when {
            totalSignals == 0 ->
                "V inzerátu nejsou uvedené konkrétní nástroje nebo požadavky k porovnání."
            matchedList.isEmpty() ->
                "Shoda v 0 z " + totalSignals + " požadavků z inzerátu — stojí za to upravit názvy zkušeností v CV."
            else ->
                "Shoda v " + matchedList.size + " z " + totalSignals + " klíčových požadavků (" + coverage + " %)"
        }

        val tip = buildPracticalTip(matchedList, missingList)

        return CvTailoringAnalysis(
            matchedHighlights = matchedList,
            missingKeywords = missingList,
            matchedCount = matchedList.size,
            totalJobSignals = totalSignals,
            coveragePercent = coverage,
            summaryCz = summary,
            practicalTip = tip
        )
    }

    /** Stable fingerprint of work-only profile fields for caching AI CV advice in memory. */
    fun profileFingerprint(profile: WorkProfileSnapshot): String =
        listOf(
            profile.lastOrTargetRole.trim().lowercase(),
            profile.educationLevel.id,
            profile.skills.sorted().joinToString("|").lowercase(),
            profile.languages.sorted().joinToString("|").lowercase(),
            profile.licenses.sorted().joinToString("|").lowercase(),
            profile.preferredRemoteMode.id,
            profile.preferredContractTypes.sorted().joinToString("|").lowercase()
        ).joinToString("#")

    private fun userHasSignal(
        rule: SignalRule,
        userNormalizedItems: List<Pair<String, String>>,
        userClusterIds: Set<String>
    ): Boolean {
        val normLabel = JobSearchSynonyms.normalize(rule.canonicalLabel)
        val directMatch = userNormalizedItems.any { (_, normUser) ->
            normUser == normLabel ||
                normUser.contains(normLabel) ||
                normLabel.contains(normUser) ||
                rule.patterns.any { p ->
                    val normP = JobSearchSynonyms.normalize(p)
                    termMatchesText(normP, normUser, forceWholeWord = rule.wholeWord)
                }
        }
        if (directMatch) return true

        val ruleClusterIds = JobSearchSynonyms.clusters
            .filter { cluster ->
                cluster.normalizedTerms.any { t ->
                    termMatchesText(t, normLabel) ||
                        rule.patterns.any { p -> termMatchesText(t, JobSearchSynonyms.normalize(p)) }
                }
            }
            .map { it.id }
            .toSet()
        return ruleClusterIds.any { it in userClusterIds }
    }

    private fun termMatchesText(term: String, normalizedText: String, forceWholeWord: Boolean = false): Boolean {
        if (term.isBlank() || normalizedText.isBlank()) return false
        if (forceWholeWord || term.length <= 3) {
            return Regex("(?<![a-z0-9])" + Regex.escape(term) + "(?![a-z0-9])").containsMatchIn(normalizedText)
        }
        return normalizedText.contains(term)
    }

    private fun buildPracticalTip(matched: List<String>, missing: List<String>): String = when {
        matched.isNotEmpty() && missing.isNotEmpty() -> {
            val topMatched = matched.take(3).joinToString(", ")
            val topMissing = missing.take(2).joinToString(", ")
            "Dej hned do horní třetiny CV konkrétní zkušenosti s: " + topMatched + ". Pokud máš praxi i s " + topMissing + ", dopiš je tam stejnými slovy jako v inzerátu."
        }
        matched.isNotEmpty() -> {
            val topMatched = matched.take(3).joinToString(", ")
            "Máš silnou shodu — hned na začátku CV a u poslední pozice jasně vypíchni: " + topMatched + "."
        }
        missing.isNotEmpty() -> {
            val topMissing = missing.take(3).joinToString(", ")
            "Projdi si požadavky (" + topMissing + ") a pokud s některými máš alespoň částečnou zkušenost, přidej je do CV konkrétním příkladem."
        }
        else -> {
            "Uprav krátké shrnutí v horní části CV tak, aby přímo odpovídalo názvu a hlavní náplni této pozice."
        }
    }
}
