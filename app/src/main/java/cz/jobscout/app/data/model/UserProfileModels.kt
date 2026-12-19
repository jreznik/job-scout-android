package cz.jobscout.app.data.model

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import cz.jobscout.app.data.db.UserProfileEntity

enum class EducationLevel(val id: String, val labelCz: String) {
    NONE("NONE", "Neuvedeno"),
    PRIMARY("PRIMARY", "Základní"),
    VOCATIONAL("VOCATIONAL", "Vyučení / SOU"),
    HIGH_SCHOOL("HIGH_SCHOOL", "Střední s maturitou"),
    HIGHER_VOCATIONAL("HIGHER_VOCATIONAL", "VOŠ"),
    UNIVERSITY("UNIVERSITY", "Vysokoškolské");

    companion object {
        fun fromId(raw: String?): EducationLevel =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: NONE
    }
}

enum class PreferredRemoteMode(val id: String, val labelCz: String) {
    ANY("ANY", "Libovolně"),
    ONSITE("ONSITE", "Na pracovišti"),
    HYBRID("HYBRID", "Hybrid / částečný HO"),
    REMOTE("REMOTE", "Plně z domova");

    companion object {
        fun fromId(raw: String?): PreferredRemoteMode =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: ANY
    }
}

/**
 * Strictly sanitized work-only projection of [UserProfileEntity].
 *
 * ANTI-DISCRIMINATION GUARANTEE:
 * This class intentionally omits displayName, ageYears, and gender.
 * Filtering, scoring, PreferenceLearningEngine, and ALL AI prompts accept ONLY [WorkProfileSnapshot],
 * making it structurally impossible for personal attributes to influence job matching or leave the device.
 */
data class WorkProfileSnapshot(
    val lastOrTargetRole: String = "",
    val educationLevel: EducationLevel = EducationLevel.NONE,
    val skills: List<String> = emptyList(),
    val languages: List<String> = emptyList(),
    val licenses: List<String> = emptyList(),
    val preferredLocations: List<String> = emptyList(),
    val preferredRemoteMode: PreferredRemoteMode = PreferredRemoteMode.ANY,
    val preferredContractTypes: List<String> = emptyList(),
    val minExpectedSalary: Int? = null
) {
    fun hasWorkData(): Boolean =
        lastOrTargetRole.isNotBlank() ||
            skills.isNotEmpty() ||
            licenses.isNotEmpty() ||
            preferredLocations.isNotEmpty() ||
            minExpectedSalary != null ||
            educationLevel != EducationLevel.NONE

    fun hasDrivingLicense(): Boolean =
        licenses.any { it.contains("ŘP", ignoreCase = true) || it.contains("řidič", ignoreCase = true) || it.contains("sk. B", ignoreCase = true) }

    companion object {
        val EMPTY = WorkProfileSnapshot()
    }
}

object UserProfilePresets {
    val COMMON_LANGUAGES = listOf(
        "Čeština", "Angličtina", "Němčina", "Slovenština", "Polština", "Francouzština", "Španělština"
    )

    val COMMON_LICENSES = listOf(
        "ŘP sk. B",
        "ŘP sk. C",
        "ŘP sk. E",
        "VZV",
        "NV 194 / vyhl. 50",
        "Svářečský průkaz",
        "Potravinářský průkaz",
        "Bezpečnostní prověrka"
    )

    val COMMON_SKILLS = listOf(
        "MS Excel", "SAP", "Účetnictví", "Fakturace", "SQL", "Python", "Java", "Kotlin",
        "Projektové řízení", "Zákaznická podpora", "Obchod a péče o klienty",
        "Logistika", "AutoCAD", "Marketing", "Správa sítí", "Kyberbezpečnost"
    )

    val GENDER_OPTIONS = listOf(
        "" to "Neuvádět",
        "zena" to "Žena",
        "muz" to "Muž",
        "jine" to "Jiné"
    )
}

object ProfileJsonCodec {
    private val gson = Gson()
    private val listType = object : TypeToken<List<String>>() {}.type
    private val mapType = object : TypeToken<Map<String, Float>>() {}.type

    fun encodeList(items: List<String>): String =
        gson.toJson(items.map { it.trim() }.filter { it.isNotEmpty() }.distinct())

    fun decodeList(json: String?): List<String> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val parsed: List<String>? = gson.fromJson(json, listType)
            parsed?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct().orEmpty()
        }.getOrDefault(emptyList())
    }

    fun encodeFloatMap(map: Map<String, Float>): String = gson.toJson(map)

    fun decodeFloatMap(json: String?): Map<String, Float> {
        if (json.isNullOrBlank()) return emptyMap()
        return runCatching {
            val parsed: Map<String, Float>? = gson.fromJson(json, mapType)
            parsed.orEmpty()
        }.getOrDefault(emptyMap())
    }
}

fun UserProfileEntity.toWorkProfileSnapshot(): WorkProfileSnapshot {
    if (optedOut) return WorkProfileSnapshot.EMPTY
    return WorkProfileSnapshot(
        lastOrTargetRole = lastOrTargetRole.trim(),
        educationLevel = EducationLevel.fromId(educationLevel),
        skills = ProfileJsonCodec.decodeList(skillsJson),
        languages = ProfileJsonCodec.decodeList(languagesJson),
        licenses = ProfileJsonCodec.decodeList(licensesJson),
        preferredLocations = ProfileJsonCodec.decodeList(preferredLocationsJson),
        preferredRemoteMode = PreferredRemoteMode.fromId(preferredRemoteMode),
        preferredContractTypes = ProfileJsonCodec.decodeList(preferredContractTypesJson),
        minExpectedSalary = minExpectedSalary?.takeIf { it > 0 }
    )
}
