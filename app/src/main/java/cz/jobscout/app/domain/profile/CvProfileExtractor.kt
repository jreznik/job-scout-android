package cz.jobscout.app.domain.profile

import com.google.gson.JsonParser
import cz.jobscout.app.data.model.EducationLevel
import cz.jobscout.app.data.model.EmploymentType
import cz.jobscout.app.data.model.PreferredRemoteMode
import cz.jobscout.app.domain.filter.CzechCities
import cz.jobscout.app.domain.filter.JobSearchSynonyms
import org.jsoup.Jsoup

data class ExtractedCvProfile(
    val lastOrTargetRole: String = "",
    val educationLevel: EducationLevel = EducationLevel.NONE,
    val skills: List<String> = emptyList(),
    val languages: List<String> = emptyList(),
    val licenses: List<String> = emptyList(),
    val preferredLocations: List<String> = emptyList(),
    val preferredRemoteMode: PreferredRemoteMode = PreferredRemoteMode.ANY,
    val preferredContractTypes: List<String> = emptyList()
) {
    fun hasAnyData(): Boolean =
        lastOrTargetRole.isNotBlank() ||
            educationLevel != EducationLevel.NONE ||
            skills.isNotEmpty() ||
            languages.isNotEmpty() ||
            licenses.isNotEmpty() ||
            preferredLocations.isNotEmpty() ||
            preferredContractTypes.isNotEmpty()
}

sealed class LinkedInParseResult {
    data class Extracted(val profile: ExtractedCvProfile, val rawText: String) : LinkedInParseResult()
    data class AuthWallDetected(val reasonCz: String) : LinkedInParseResult()
}

/**
 * Deterministic, 100% offline rule-based extractor for CV text and public LinkedIn profile HTML/text.
 * Also provides PII redaction before sending CV text to optional AI extraction.
 */
object CvProfileExtractor {

    private val SKILL_DICTIONARY: List<Pair<String, String>> = listOf(
        "excel" to "MS Excel",
        "power bi" to "Power BI",
        "powerbi" to "Power BI",
        "sap" to "SAP",
        "pohoda" to "Pohoda",
        "helios" to "Helios",
        "ucetnictvi" to "Účetnictví",
        "fakturac" to "Fakturace",
        "mzdov" to "Mzdové účetnictví",
        "sql" to "SQL",
        "python" to "Python",
        "java" to "Java",
        "kotlin" to "Kotlin",
        "typescript" to "TypeScript",
        "javascript" to "JavaScript",
        "react" to "React",
        "docker" to "Docker",
        "kubernetes" to "Kubernetes",
        "linux" to "Linux",
        "git" to "Git",
        "autocad" to "AutoCAD",
        "solidworks" to "SolidWorks",
        "projektove rizeni" to "Projektové řízení",
        "project management" to "Projektové řízení",
        "scrum" to "Scrum / Agile",
        "jira" to "Jira",
        "zakaznicka podpora" to "Zákaznická podpora",
        "helpdesk" to "Zákaznická podpora",
        "marketing" to "Marketing",
        "seo" to "SEO",
        "copywriting" to "Copywriting",
        "logistika" to "Logistika",
        "skladov" to "Skladové hospodářství",
        "obchod" to "Obchod a péče o klienty",
        "kyberbezpecnost" to "Kyberbezpečnost",
        "cybersecurity" to "Kyberbezpečnost",
        "iso 27001" to "ISO 27001",
        "administrativ" to "Administrativa",
        "personalistik" to "Personalistika",
        "komunikace s klienty" to "Komunikace s klienty"
    )

    private val LANGUAGE_PATTERNS: List<Pair<Regex, String>> = listOf(
        Regex("""\b(cestin\w*|cesky|czech)\b""") to "Čeština",
        Regex("""\b(anglic\w*|anglick\w*|english|\baj\b)""") to "Angličtina",
        Regex("""\b(nemcin\w*|nemeck\w*|german|\bnj\b)""") to "Němčina",
        Regex("""\b(sloven\w*|slovak)\b""") to "Slovenština",
        Regex("""\b(polst\w*|polsk\w*|polish)\b""") to "Polština",
        Regex("""\b(francouz\w*|french)\b""") to "Francouzština",
        Regex("""\b(spanel\w*|spanish)\b""") to "Španělština"
    )

    private val LICENSE_PATTERNS: List<Pair<Regex, String>> = listOf(
        Regex("""(ridicsk\w*[^\n,]{0,20}\bb\b|\brp\b[^\n,]{0,12}\bb\b|sk\.?\s*b\b|skupin[ay]?\s*b\b)""") to "ŘP sk. B",
        Regex("""(ridicsk\w*[^\n,]{0,20}\bc\b|\brp\b[^\n,]{0,12}\bc\b|sk\.?\s*c\b|skupin[ay]?\s*c\b)""") to "ŘP sk. C",
        Regex("""(ridicsk\w*[^\n,]{0,20}\be\b|\brp\b[^\n,]{0,12}\be\b|sk\.?\s*e\b|skupin[ay]?\s*e\b)""") to "ŘP sk. E",
        Regex("""(\bvzv\b|vysokozdvizn\w*)""") to "VZV",
        Regex("""(nv\s*194|vyhlask\w*\s*50|vyhl\.?\s*50)""") to "NV 194 / vyhl. 50",
        Regex("""(svarec\w*\s*prukaz|svarecak)""") to "Svářečský průkaz",
        Regex("""(potravinarsk\w*\s*prukaz)""") to "Potravinářský průkaz",
        Regex("""(bezpecnostni\s*prover\w*|nbu)""") to "Bezpečnostní prověrka"
    )

    private val ROLE_LINE_HINTS = listOf(
        "pozice:", "aktualni pozice:", "posledni pozice:", "cilova pozice:",
        "role:", "current role:", "headline:", "profese:"
    )

    private val ROLE_KEYWORDS = listOf(
        "ucetni", "analytik", "analyst", "vyvojar", "developer", "engineer", "inzenyr",
        "asistent", "administrativ", "technik", "manager", "manazer", "vedouci",
        "specialista", "specialist", "konzultant", "consultant", "koordinat",
        "dispecer", "ridic", "skladnik", "obchodni", "projektovy", "tester", "architect",
        "architekt", "kontrolor", "operator", "elektrikar", "mechanik", "ucitel", "lektor"
    )

    fun extractFromText(rawText: String): ExtractedCvProfile {
        if (rawText.isBlank()) return ExtractedCvProfile()
        val norm = JobSearchSynonyms.normalize(rawText)

        val education = when {
            Regex("""\b(ing\.?|mgr\.?|bc\.?|ph\.?d\.?|mudr\.?|judr\.?|vysokoskolsk|univerzit|university|master|bachelor|vut|muni|cvut|cuni|vse)\b""").containsMatchIn(norm) ->
                EducationLevel.UNIVERSITY
            Regex("""\b(dis\.?|vyssi\s+odborn|vos)\b""").containsMatchIn(norm) ->
                EducationLevel.HIGHER_VOCATIONAL
            Regex("""\b(maturit|stredni\s+skol|gymnaz|obchodni\s+akadem|stredoskolsk|sps|ss)\b""").containsMatchIn(norm) ->
                EducationLevel.HIGH_SCHOOL
            Regex("""\b(vyucen|vyucni\s+list|sou\b|uciliste)\b""").containsMatchIn(norm) ->
                EducationLevel.VOCATIONAL
            Regex("""\b(zakladni\s+vzdelani|zakladni\s+skola)\b""").containsMatchIn(norm) ->
                EducationLevel.PRIMARY
            else -> EducationLevel.NONE
        }

        val skills = SKILL_DICTIONARY
            .filter { (needle, _) ->
                if (needle.length <= 3) Regex("\\b" + Regex.escape(needle) + "\\b").containsMatchIn(norm)
                else norm.contains(needle)
            }
            .map { it.second }
            .distinct()

        val languages = LANGUAGE_PATTERNS
            .filter { (regex, _) -> regex.containsMatchIn(norm) }
            .map { it.second }
            .distinct()

        val licenses = LICENSE_PATTERNS
            .filter { (regex, _) -> regex.containsMatchIn(norm) }
            .map { it.second }
            .distinct()

        val locations = CzechCities.ALL
            .filter { city ->
                val cityNorm = JobSearchSynonyms.normalize(city.name)
                cityNorm.length >= 4 && Regex("\\b" + Regex.escape(cityNorm) + "\\b").containsMatchIn(norm)
            }
            .map { it.name }
            .distinct()
            .take(3)

        val remoteMode = when {
            norm.contains("plne na dalku") || norm.contains("full remote") || norm.contains("100% remote") -> PreferredRemoteMode.REMOTE
            norm.contains("hybrid") || norm.contains("home office") || norm.contains("prace z domova") -> PreferredRemoteMode.HYBRID
            else -> PreferredRemoteMode.ANY
        }

        val contracts = mutableListOf<String>()
        if (Regex("""\b(hpp|hlavni pracovni pomer|plny uvazek)\b""").containsMatchIn(norm)) contracts += EmploymentType.FULL_TIME_HPP.id
        if (Regex("""\b(zkraceny|part[- ]?time|polovicni)\b""").containsMatchIn(norm)) contracts += EmploymentType.PART_TIME.id
        if (Regex("""\b(ico|osvc|freelance)\b""").containsMatchIn(norm)) contracts += EmploymentType.ICO.id

        val role = extractRoleLine(rawText)

        return ExtractedCvProfile(
            lastOrTargetRole = role,
            educationLevel = education,
            skills = skills,
            languages = languages,
            licenses = licenses,
            preferredLocations = locations,
            preferredRemoteMode = remoteMode,
            preferredContractTypes = contracts.distinct()
        )
    }

    private fun extractRoleLine(rawText: String): String {
        val lines = rawText.lines().map { it.trim() }.filter { it.length in 3..90 }
        for (line in lines.take(40)) {
            val lower = JobSearchSynonyms.normalize(line)
            val matchedPrefix = ROLE_LINE_HINTS.firstOrNull { lower.startsWith(it) }
            if (matchedPrefix != null) {
                val value = line.substringAfter(':').trim()
                if (value.length in 3..80) return value
            }
        }
        for (line in lines.take(25)) {
            val lower = JobSearchSynonyms.normalize(line)
            if (line.contains('@') || line.contains("http")) continue
            if (ROLE_KEYWORDS.any { lower.contains(it) }) {
                return line.replace(Regex("""^[•\-–—*]\s*"""), "").take(70).trim()
            }
        }
        return ""
    }

    /**
     * Parses public LinkedIn HTML (meta tags + JSON-LD Person schema) or detects LinkedIn's authwall.
     */
    fun extractFromLinkedInHtml(html: String): LinkedInParseResult {
        val lower = html.lowercase()
        val isAuthWall = lower.contains("/authwall") ||
            lower.contains("authwall") ||
            (lower.contains("sign in") && lower.contains("linkedin") && !lower.contains("application/ld+json") && !lower.contains("og:description"))

        val doc = Jsoup.parse(html)
        val ogTitle = doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim().orEmpty()
        val ogDesc = doc.selectFirst("meta[property=og:description]")?.attr("content")?.trim().orEmpty()
        val pageTitle = doc.title().trim()

        val parts = mutableListOf<String>()
        val titleSource = ogTitle.ifBlank { pageTitle }
            .replace(Regex("""\s*\|\s*LinkedIn.*$""", RegexOption.IGNORE_CASE), "")
            .trim()
        val headline = titleSource.substringAfter(" - ", "").trim()
        if (headline.isNotBlank() && !headline.equals("LinkedIn", ignoreCase = true)) {
            parts += "Pozice: " + headline
        }
        if (ogDesc.isNotBlank()) {
            parts += ogDesc
        }

        for (script in doc.select("script[type=application/ld+json]")) {
            runCatching {
                val root = JsonParser.parseString(script.data())
                collectPersonFields(root, parts)
            }
        }

        val combined = parts.distinct().joinToString("\n")
        if (combined.length < 25 || (isAuthWall && headline.isBlank() && ogDesc.isBlank())) {
            return LinkedInParseResult.AuthWallDetected(
                "LinkedIn vyžaduje přihlášení k zobrazení profilu. Otevři stránku ve vestavěném prohlížeči a klepni na „Načíst profil z této stránky“ (nebo nahraj PDF z LinkedIn přes Nahrát CV)."
            )
        }

        val extracted = extractFromText(combined).let { base ->
            if (base.lastOrTargetRole.isBlank() && headline.isNotBlank()) {
                base.copy(lastOrTargetRole = headline.substringBefore(" | ").take(70).trim())
            } else base
        }
        return LinkedInParseResult.Extracted(extracted, combined)
    }

    private fun collectPersonFields(el: com.google.gson.JsonElement, out: MutableList<String>) {
        if (el.isJsonObject) {
            val obj = el.asJsonObject
            val typeStr = obj.get("@type")?.toString().orEmpty()
            if (typeStr.contains("Person", ignoreCase = true)) {
                obj.get("jobTitle")?.let { jt ->
                    if (jt.isJsonPrimitive) out += "Pozice: " + jt.asString
                    else if (jt.isJsonArray) jt.asJsonArray.forEach { item ->
                        if (item.isJsonPrimitive) out += "Pozice: " + item.asString
                    }
                }
                obj.get("description")?.takeIf { it.isJsonPrimitive }?.asString?.let { out += it }
                obj.get("address")?.takeIf { it.isJsonObject }?.asJsonObject?.get("addressLocality")?.takeIf { it.isJsonPrimitive }?.asString?.let { out += it }
                obj.get("alumniOf")?.let { alumni ->
                    if (alumni.isJsonArray) {
                        alumni.asJsonArray.forEach { a ->
                            a.takeIf { it.isJsonObject }?.asJsonObject?.get("name")?.takeIf { it.isJsonPrimitive }?.asString?.let { out += it }
                        }
                    }
                }
            }
            obj.get("@graph")?.let { collectPersonFields(it, out) }
        } else if (el.isJsonArray) {
            el.asJsonArray.forEach { collectPersonFields(it, out) }
        }
    }

    /**
     * Redacts personal identifiers (emails, phone numbers, Czech birth numbers / rodná čísla,
     * birth dates, age, gender, street addresses) BEFORE sending CV text to any AI model.
     */
    fun redactPiiForAi(rawCvText: String): String {
        var text = rawCvText
        text = text.replace(Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}"""), "[EMAIL]")
        text = text.replace(Regex("""(?:\+?\d{1,3}[\s-]?)?(?:\(?\d{3}\)?[\s-]?){2}\d{3,4}"""), "[TELEFON]")
        text = text.replace(Regex("""\b\d{6}\s*/\s*\d{3,4}\b"""), "[RČ]")
        text = text.replace(
            Regex("""(?im)^.*(?:datum\s+narozen[ií]|narozen[a]?|rodn[eé]\s+[čc][ií]slo|v[eě]k|pohlav[ií]|gender|date\s+of\s+birth|age)\s*:.*$"""),
            ""
        )
        text = text.replace(
            Regex("""(?im)^.*(?:adresa|bydli[šs]t[eě]|ulice)\s*:.*$"""),
            ""
        )
        return text.replace(Regex("""\n{3,}"""), "\n\n").trim()
    }
}
