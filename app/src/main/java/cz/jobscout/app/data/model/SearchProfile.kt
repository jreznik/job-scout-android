package cz.jobscout.app.data.model

/**
 * A saved search profile ("Uložené hledání"): its own id, name, background check toggle,
 * and a complete, independent filter configuration.
 */
data class SearchProfile(
    val id: String,
    val name: String,
    val config: FilterConfig,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val backgroundCheckEnabled: Boolean = true
)

/**
 * All saved profiles + which one is active + whether the first-run wizard was completed.
 * Immutable; all operations return a new state so they are trivially unit-testable.
 */
data class ProfileState(
    val profiles: List<SearchProfile> = emptyList(),
    val activeProfileId: String? = null,
    val wizardCompleted: Boolean = false
) {
    val isAutomaticActive: Boolean
        get() = activeProfileId == AUTOMATIC_SEARCH_ID

    val activeProfile: SearchProfile?
        get() = if (isAutomaticActive) null else (profiles.firstOrNull { it.id == activeProfileId } ?: profiles.firstOrNull())

    val activeConfig: FilterConfig
        get() = activeProfile?.config ?: FilterConfig.defaults()

    /** Adds a NEW profile (never overwrites existing ones) and makes it active. */
    fun addProfile(
        name: String,
        config: FilterConfig,
        now: Long = System.currentTimeMillis(),
        id: String = newId(now),
        backgroundCheckEnabled: Boolean = true
    ): ProfileState {
        val cleanName = uniqueName(name.ifBlank { "Nové hledání" })
        val p = SearchProfile(
            id = id,
            name = cleanName,
            config = config,
            createdAt = now,
            updatedAt = now,
            backgroundCheckEnabled = backgroundCheckEnabled
        )
        return copy(profiles = profiles + p, activeProfileId = p.id, wizardCompleted = true)
    }

    fun updateConfig(id: String, config: FilterConfig, now: Long = System.currentTimeMillis()): ProfileState =
        copy(profiles = profiles.map { if (it.id == id) it.copy(config = config, updatedAt = now) else it })

    fun updateActiveConfig(config: FilterConfig, now: Long = System.currentTimeMillis()): ProfileState {
        val active = activeProfile ?: return addProfile("Moje hledání", config, now)
        return updateConfig(active.id, config, now)
    }

    fun rename(id: String, newName: String, now: Long = System.currentTimeMillis()): ProfileState {
        val clean = newName.trim()
        if (clean.isEmpty()) return this
        return copy(profiles = profiles.map { if (it.id == id) it.copy(name = clean, updatedAt = now) else it })
    }

    fun setBackgroundCheckEnabled(id: String, enabled: Boolean, now: Long = System.currentTimeMillis()): ProfileState =
        copy(profiles = profiles.map { if (it.id == id) it.copy(backgroundCheckEnabled = enabled, updatedAt = now) else it })

    fun duplicate(id: String, now: Long = System.currentTimeMillis()): ProfileState {
        val src = profiles.firstOrNull { it.id == id } ?: return this
        return addProfile(src.name + " (kopie)", src.config, now, backgroundCheckEnabled = src.backgroundCheckEnabled)
    }

    /** Deletes a profile; the last remaining profile is never deleted. */
    fun delete(id: String): ProfileState {
        if (profiles.size <= 1 || profiles.none { it.id == id }) return this
        val remaining = profiles.filter { it.id != id }
        val newActive = if (activeProfile?.id == id) remaining.first().id else activeProfileId
        return copy(profiles = remaining, activeProfileId = newActive)
    }

    fun switchTo(id: String): ProfileState =
        if (id == AUTOMATIC_SEARCH_ID || profiles.any { it.id == id }) copy(activeProfileId = id) else this

    fun completeWizard(): ProfileState = copy(wizardCompleted = true)

    private fun uniqueName(base: String): String {
        val b = base.trim()
        if (profiles.none { it.name.equals(b, ignoreCase = true) }) return b
        var i = 2
        while (profiles.any { it.name.equals("$b $i", ignoreCase = true) }) i++
        return "$b $i"
    }

    fun serialize(): String {
        val sb = StringBuilder()
        sb.append("wizardCompleted=").append(wizardCompleted).append('\n')
        sb.append("active=").append(if (isAutomaticActive) AUTOMATIC_SEARCH_ID else (activeProfile?.id ?: "")).append('\n')
        profiles.forEach { p ->
            sb.append("profile=").append(p.id).append('\t').append(p.createdAt).append('\t')
                .append(p.updatedAt).append('\t').append(escape(p.name)).append('\n')
            sb.append("bg.").append(p.id).append('=').append(p.backgroundCheckEnabled).append('\n')
            p.config.serialize().lines().forEach { line ->
                sb.append("cfg.").append(p.id).append('.').append(line).append('\n')
            }
        }
        return sb.toString()
    }

    companion object {
        const val AUTOMATIC_SEARCH_ID = "__automatic__"
        const val AUTOMATIC_SEARCH_NAME = "Automatické"
        fun newId(now: Long = System.currentTimeMillis()): String =
            "p" + now.toString(36) + (1000..9999).random().toString(36)

        private fun escape(s: String) = s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n")

        private fun unescape(s: String): String {
            val sb = StringBuilder()
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c == '\\' && i + 1 < s.length) {
                    when (s[i + 1]) {
                        't' -> sb.append('\t')
                        'n' -> sb.append('\n')
                        else -> sb.append(s[i + 1])
                    }
                    i += 2
                } else {
                    sb.append(c); i++
                }
            }
            return sb.toString()
        }

        fun deserialize(raw: String?): ProfileState? {
            if (raw.isNullOrBlank()) return null
            var completed = false
            var active: String? = null
            val metas = mutableListOf<Pair<String, Triple<Long, Long, String>>>()
            val bgFlags = mutableMapOf<String, Boolean>()
            val cfgs = mutableMapOf<String, MutableMap<String, String>>()
            raw.lines().forEach { line ->
                when {
                    line.startsWith("wizardCompleted=") -> completed = line.substringAfter('=').toBooleanStrictOrNull() ?: false
                    line.startsWith("active=") -> active = line.substringAfter('=').ifBlank { null }
                    line.startsWith("profile=") -> {
                        val parts = line.substringAfter('=').split('\t')
                        if (parts.isNotEmpty() && parts[0].isNotBlank()) {
                            metas += parts[0] to Triple(
                                parts.getOrNull(1)?.toLongOrNull() ?: 0L,
                                parts.getOrNull(2)?.toLongOrNull() ?: 0L,
                                unescape(parts.getOrNull(3) ?: "Hledání")
                            )
                        }
                    }
                    line.startsWith("bg.") -> {
                        val rest = line.removePrefix("bg.")
                        val eq = rest.indexOf('=')
                        if (eq > 0) {
                            val id = rest.substring(0, eq)
                            val flag = rest.substring(eq + 1).toBooleanStrictOrNull() ?: true
                            bgFlags[id] = flag
                        }
                    }
                    line.startsWith("cfg.") -> {
                        val rest = line.removePrefix("cfg.")
                        val dot = rest.indexOf('.')
                        if (dot > 0) {
                            val id = rest.substring(0, dot)
                            val kv = rest.substring(dot + 1)
                            val eq = kv.indexOf('=')
                            if (eq > 0) cfgs.getOrPut(id) { mutableMapOf() }[kv.substring(0, eq)] = kv.substring(eq + 1)
                        }
                    }
                }
            }
            val profiles = metas.map { (id, m) ->
                SearchProfile(
                    id = id,
                    name = m.third,
                    config = FilterConfig.fromMap(cfgs[id] ?: emptyMap()),
                    createdAt = m.first,
                    updatedAt = m.second,
                    backgroundCheckEnabled = bgFlags[id] ?: true
                )
            }
            return ProfileState(profiles, active, completed)
        }

        /**
         * Migration from v0.1 (single "filter_config"): an existing saved config becomes the first
         * profile and the wizard is considered done; a fresh install starts with no profile and
         * shows the wizard.
         */
        fun migrateFromLegacy(legacyFilterConfig: String?, now: Long = System.currentTimeMillis()): ProfileState {
            return if (legacyFilterConfig.isNullOrBlank()) {
                ProfileState(emptyList(), null, wizardCompleted = false)
            } else {
                val p = SearchProfile("p_default", "Moje hledání", FilterConfig.deserialize(legacyFilterConfig), now, now)
                ProfileState(listOf(p), p.id, wizardCompleted = true)
            }
        }
    }
}
