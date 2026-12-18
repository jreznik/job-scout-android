package cz.jobscout.app.domain.packs

import android.content.Context
import cz.jobscout.app.domain.fetcher.SelectorRuleSet
import java.io.File
import java.security.MessageDigest

interface PackAssetProvider {
    fun readAssetText(assetPath: String): String?
}

class AndroidPackAssetProvider(private val context: Context) : PackAssetProvider {
    override fun readAssetText(assetPath: String): String? = runCatching {
        context.assets.open(assetPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
    }.getOrNull()
}

/**
 * Manages versioned JSON portal packs (cz-portals.json, direct-companies-cz.json) with:
 * - Schema & canonical SHA-256 verification before activation
 * - App-private storage overrides (no APK rebuild needed for parser/pack updates)
 * - Last-known-good backup and automatic rollback on validation failure or runtime regression
 */
class PortalPackRepository(
    private val assetProvider: PackAssetProvider,
    private val storageDir: File? = null
) {
    companion object {
        const val PACK_CZ_PORTALS = "cz-portals"
        const val PACK_DIRECT_COMPANIES_CZ = "direct-companies-cz"
        const val SUPPORTED_SCHEMA_VERSION = 1

        private fun assetPathFor(packId: String) = "portal-packs/$packId.json"

        fun computeCanonicalSha256(root: JsonValue.Obj): String {
            val canonical = root.toCanonicalJson(excludeTopLevelKey = "sha256")
            val digest = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        fun verifyChecksum(rawJson: String, expectedSha256: String? = null): Pair<Boolean, String> {
            val root = SimpleJson.parseObjectOrNull(rawJson) ?: return false to ""
            val computed = computeCanonicalSha256(root)
            val embedded = root.string("sha256")?.lowercase()?.trim()
            val target = expectedSha256?.lowercase()?.trim() ?: embedded
            if (target.isNullOrBlank()) return false to computed
            return (computed.equals(target, ignoreCase = true)) to computed
        }
    }

    @Volatile
    var lastRollbackReason: String? = null
        private set

    private fun activeFile(packId: String): File? = storageDir?.let { File(it, "$packId.active.json") }
    private fun lkgFile(packId: String): File? = storageDir?.let { File(it, "$packId.lkg.json") }

    private fun overridesFile(): File? = storageDir?.let { File(it, "selector-overrides.json") }

    /**
     * Persists an approved self-healing [SelectorRuleSet] override for [sourceId]
     * (portal id like "jobs_cz" or direct company id like "company:skoda") into app-private storage.
     * Immediately takes effect on the next [loadPortalsPack] / [loadDirectCompaniesPack] call.
     */
    fun saveSelectorOverride(sourceId: String, rules: SelectorRuleSet) {
        val file = overridesFile() ?: return
        file.parentFile?.mkdirs()
        val current = loadSelectorOverrides().toMutableMap()
        current[sourceId] = rules
        val json = buildString {
            append("{")
            current.entries.forEachIndexed { idx, (key, r) ->
                if (idx > 0) append(",")
                append(quoteJson(key)).append(":").append(serializeRulesToJson(r))
            }
            append("}")
        }
        file.writeText(json, Charsets.UTF_8)
    }

    fun getSelectorOverride(sourceId: String): SelectorRuleSet? = loadSelectorOverrides()[sourceId]

    fun loadSelectorOverrides(): Map<String, SelectorRuleSet> {
        val file = overridesFile() ?: return emptyMap()
        if (!file.exists()) return emptyMap()
        val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return emptyMap()
        val obj = SimpleJson.parseObjectOrNull(raw) ?: return emptyMap()
        val result = mutableMapOf<String, SelectorRuleSet>()
        for ((key, value) in obj.entries) {
            val rulesObj = value as? JsonValue.Obj ?: continue
            val version = rulesObj.int("parserVersion") ?: 1
            result[key] = parseSelectorRules(rulesObj, version)
        }
        return result
    }

    fun parseSelectorRulesJson(rawJson: String): SelectorRuleSet? {
        val obj = SimpleJson.parseObjectOrNull(rawJson) ?: return null
        val version = obj.int("parserVersion") ?: 1
        return parseSelectorRules(obj, version)
    }

    private fun serializeRulesToJson(rules: SelectorRuleSet): String = buildString {
        append("{")
        append("\"parserVersion\":").append(rules.parserVersion).append(",")
        append("\"cardSelectors\":").append(jsonArr(rules.cardSelectors)).append(",")
        append("\"linkSelectors\":").append(jsonArr(rules.linkSelectors)).append(",")
        append("\"titleSelectors\":").append(jsonArr(rules.titleSelectors)).append(",")
        append("\"companySelectors\":").append(jsonArr(rules.companySelectors)).append(",")
        append("\"locationSelectors\":").append(jsonArr(rules.locationSelectors)).append(",")
        append("\"salarySelectors\":").append(jsonArr(rules.salarySelectors)).append(",")
        append("\"publishedSelectors\":").append(jsonArr(rules.publishedSelectors)).append(",")
        append("\"snippetSelectors\":").append(jsonArr(rules.snippetSelectors)).append(",")
        append("\"agencyBadgeSelectors\":").append(jsonArr(rules.agencyBadgeSelectors)).append(",")
        append("\"directBadgeSelectors\":").append(jsonArr(rules.directBadgeSelectors)).append(",")
        append("\"jobUrlHints\":").append(jsonArr(rules.jobUrlHints))
        append("}")
    }

    private fun jsonArr(items: List<String>): String =
        items.joinToString(prefix = "[", postfix = "]") { quoteJson(it) }

    private fun quoteJson(s: String): String =
        "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""

    private fun applyOverridesToPortals(pack: PortalsPack): PortalsPack {
        val overrides = loadSelectorOverrides()
        if (overrides.isEmpty()) return pack
        return pack.copy(
            portals = pack.portals.map { p ->
                val ov = overrides[p.id] ?: return@map p
                p.copy(parserVersion = ov.parserVersion, selectorRules = ov)
            }
        )
    }

    private fun applyOverridesToCompanies(pack: DirectCompaniesPack): DirectCompaniesPack {
        val overrides = loadSelectorOverrides()
        if (overrides.isEmpty()) return pack
        return pack.copy(
            companies = pack.companies.map { c ->
                val ov = overrides["company:" + c.id] ?: overrides[c.id] ?: return@map c
                c.copy(parserVersion = ov.parserVersion, selectorRules = ov)
            }
        )
    }


    fun loadPortalsPack(packId: String = PACK_CZ_PORTALS): PortalsPack {
        val raw = loadRawPackWithFallback(packId)
        val parsed = runCatching { parsePortalsPack(raw) }.getOrNull()
        if (parsed != null) return applyOverridesToPortals(parsed)

        // Automatic rollback if active override was corrupted
        rollbackPack(packId, "Corrupted active portals pack")
        val bundledRaw = assetProvider.readAssetText(assetPathFor(packId))
            ?: throw IllegalStateException("Bundled asset missing for $packId")
        return applyOverridesToPortals(parsePortalsPack(bundledRaw))
    }

    fun loadDirectCompaniesPack(packId: String = PACK_DIRECT_COMPANIES_CZ): DirectCompaniesPack {
        val raw = loadRawPackWithFallback(packId)
        val parsed = runCatching { parseDirectCompaniesPack(raw) }.getOrNull()
        if (parsed != null) return applyOverridesToCompanies(parsed)

        rollbackPack(packId, "Corrupted active direct-companies pack")
        val bundledRaw = assetProvider.readAssetText(assetPathFor(packId))
            ?: throw IllegalStateException("Bundled asset missing for $packId")
        return applyOverridesToCompanies(parseDirectCompaniesPack(bundledRaw))
    }

    /**
     * Validates schemaVersion, required fields, and SHA-256 checksum before activating a pack update.
     * Backs up the previous valid pack to .lkg.json so rollback is always possible.
     */
    fun importPack(
        packId: String,
        rawJson: String,
        expectedSha256: String? = null
    ): PackImportResult {
        val root = SimpleJson.parseObjectOrNull(rawJson)
            ?: return PackImportResult.Rejected("Neplatný JSON formát balíčku.")

        val meta = runCatching { parseMetadata(root) }.getOrElse {
            return PackImportResult.Rejected("Chybí povinná metadata balíčku: ${it.message}")
        }
        if (meta.packId != packId) {
            return PackImportResult.Rejected("ID balíčku nesouhlasí (očekáváno $packId, nalezeno ${meta.packId}).")
        }
        if (meta.schemaVersion != SUPPORTED_SCHEMA_VERSION) {
            return PackImportResult.Rejected("Nepodporovaná verze schématu: ${meta.schemaVersion} (podporováno: $SUPPORTED_SCHEMA_VERSION).")
        }

        val (checksumOk, computedSha) = verifyChecksum(rawJson, expectedSha256)
        if (!checksumOk) {
            return PackImportResult.Rejected("Kontrolní součet SHA-256 nesouhlasí (vypočteno $computedSha).")
        }

        // Validate domain payload before activating
        val payloadValid = when (meta.kind) {
            "portals" -> runCatching { parsePortalsPack(rawJson).portals.isNotEmpty() }.getOrDefault(false)
            "direct_companies" -> runCatching {
                val p = parseDirectCompaniesPack(rawJson)
                p.sectors.isNotEmpty() && p.companies.isNotEmpty()
            }.getOrDefault(false)
            else -> false
        }
        if (!payloadValid) {
            return PackImportResult.Rejected("Balíček neobsahuje platné definice zdrojů.")
        }

        val dir = storageDir ?: return PackImportResult.Activated(packId, meta.packVersion, computedSha)
        dir.mkdirs()
        val active = activeFile(packId)!!
        val lkg = lkgFile(packId)!!
        if (active.exists()) {
            active.copyTo(lkg, overwrite = true)
        } else {
            assetProvider.readAssetText(assetPathFor(packId))?.let { lkg.writeText(it, Charsets.UTF_8) }
        }
        active.writeText(rawJson, Charsets.UTF_8)
        return PackImportResult.Activated(packId, meta.packVersion, computedSha)
    }

    /**
     * Rolls back an active pack to the last-known-good version (or bundled asset if no LKG exists).
     * Returns the restored packVersion, or null if already on bundled baseline.
     */
    fun rollbackPack(packId: String, reason: String = "regression"): Int? {
        lastRollbackReason = "$packId: $reason"
        val active = activeFile(packId) ?: return null
        val lkg = lkgFile(packId)
        if (lkg != null && lkg.exists()) {
            val lkgText = lkg.readText(Charsets.UTF_8)
            val (ok, _) = verifyChecksum(lkgText)
            if (ok) {
                active.writeText(lkgText, Charsets.UTF_8)
                lkg.delete()
                return SimpleJson.parseObjectOrNull(lkgText)?.int("packVersion")
            }
        }
        if (active.exists()) active.delete()
        val bundled = assetProvider.readAssetText(assetPathFor(packId)) ?: return null
        return SimpleJson.parseObjectOrNull(bundled)?.int("packVersion")
    }

    fun recordPackRegression(packId: String, failureRate: Double, threshold: Double = 0.5): Int? {
        if (failureRate < threshold) return null
        return rollbackPack(packId, "Failure rate $failureRate >= $threshold")
    }

    private fun loadRawPackWithFallback(packId: String): String {
        val active = activeFile(packId)
        if (active != null && active.exists()) {
            val content = runCatching { active.readText(Charsets.UTF_8) }.getOrNull()
            if (content != null) {
                val (ok, _) = verifyChecksum(content)
                if (ok) return content
                // Corrupted on disk -> auto-rollback
                rollbackPack(packId, "Checksum mismatch on active pack")
                if (active.exists()) {
                    val rolled = runCatching { active.readText(Charsets.UTF_8) }.getOrNull()
                    if (rolled != null && verifyChecksum(rolled).first) return rolled
                }
            }
        }
        return assetProvider.readAssetText(assetPathFor(packId))
            ?: throw IllegalStateException("Bundled portal pack not found: ${assetPathFor(packId)}")
    }

    fun parseMetadata(root: JsonValue.Obj): PortalPackMetadata {
        val packId = root.string("packId")?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("Missing packId")
        val kind = root.string("kind")?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("Missing kind")
        val country = root.string("country") ?: "CZ"
        val schemaVersion = root.int("schemaVersion")
            ?: throw IllegalArgumentException("Missing schemaVersion")
        val packVersion = root.int("packVersion")
            ?: throw IllegalArgumentException("Missing packVersion")
        val updatedAt = root.string("updatedAt") ?: ""
        val sha256 = root.string("sha256") ?: ""
        return PortalPackMetadata(packId, kind, country, schemaVersion, packVersion, updatedAt, sha256)
    }

    fun parsePortalsPack(rawJson: String): PortalsPack {
        val root = SimpleJson.parse(rawJson) as? JsonValue.Obj
            ?: throw IllegalArgumentException("Root must be JSON object")
        val meta = parseMetadata(root)
        val portalsArr = root.arr("portals")
            ?: throw IllegalArgumentException("Missing portals array")
        val portals = portalsArr.items.mapNotNull { item ->
            val o = item as? JsonValue.Obj ?: return@mapNotNull null
            val id = o.string("id") ?: return@mapNotNull null
            val rulesObj = o.obj("selectorRules")
            val parserVersion = o.int("parserVersion") ?: 1
            val rules = parseSelectorRules(rulesObj, parserVersion)
            PortalSourceConfig(
                id = id,
                displayName = o.string("displayName") ?: id,
                domain = o.string("domain") ?: "",
                parserVersion = parserVersion,
                enabled = o.bool("enabled") ?: true,
                requiresLogin = o.bool("requiresLogin") ?: false,
                searchUrls = o.stringList("searchUrls"),
                selectorRules = rules
            )
        }
        return PortalsPack(meta, portals)
    }

    fun parseDirectCompaniesPack(rawJson: String): DirectCompaniesPack {
        val root = SimpleJson.parse(rawJson) as? JsonValue.Obj
            ?: throw IllegalArgumentException("Root must be JSON object")
        val meta = parseMetadata(root)
        val sectors = root.arr("sectors")?.items?.mapNotNull { item ->
            val o = item as? JsonValue.Obj ?: return@mapNotNull null
            val id = o.string("id") ?: return@mapNotNull null
            CompanySector(
                id = id,
                labelCs = o.string("labelCs") ?: id,
                icon = o.string("icon") ?: "building"
            )
        } ?: emptyList()

        val companies = root.arr("companies")?.items?.mapNotNull { item ->
            val o = item as? JsonValue.Obj ?: return@mapNotNull null
            val id = o.string("id") ?: return@mapNotNull null
            val careersUrl = o.string("careersUrl") ?: return@mapNotNull null
            val parserVersion = o.int("parserVersion") ?: 1
            val rateLimit = o.obj("rateLimitPolicy")?.int("maxRequestsPerDay") ?: 12
            val rulesObj = o.obj("selectorRules")
            DirectCompanySource(
                id = id,
                name = o.string("name") ?: id,
                sectorId = o.string("sectorId") ?: "other",
                careersUrl = careersUrl,
                listUrl = o.string("listUrl") ?: careersUrl,
                adapterType = o.string("adapterType") ?: "html_list",
                adapterConfig = o.stringMap("adapterConfig"),
                employerAliases = o.stringList("employerAliases"),
                defaultRegions = o.stringList("defaultRegions").ifEmpty { listOf("CZ-ALL") },
                directEmployer = o.bool("directEmployer") ?: true,
                parserVersion = parserVersion,
                enabled = o.bool("enabled") ?: true,
                verification = o.string("verification") ?: "http_200",
                maxRequestsPerDay = rateLimit,
                selectorRules = rulesObj?.let { parseSelectorRules(it, parserVersion) }
            )
        } ?: emptyList()

        return DirectCompaniesPack(meta, sectors, companies)
    }

    private fun parseSelectorRules(obj: JsonValue.Obj?, parserVersion: Int): SelectorRuleSet {
        if (obj == null) return SelectorRuleSet(parserVersion = parserVersion)
        return SelectorRuleSet(
            parserVersion = parserVersion,
            cardSelectors = obj.stringList("cardSelectors"),
            linkSelectors = obj.stringList("linkSelectors"),
            titleSelectors = obj.stringList("titleSelectors"),
            companySelectors = obj.stringList("companySelectors"),
            locationSelectors = obj.stringList("locationSelectors"),
            salarySelectors = obj.stringList("salarySelectors"),
            publishedSelectors = obj.stringList("publishedSelectors"),
            snippetSelectors = obj.stringList("snippetSelectors"),
            agencyBadgeSelectors = obj.stringList("agencyBadgeSelectors"),
            directBadgeSelectors = obj.stringList("directBadgeSelectors"),
            jobUrlHints = obj.stringList("jobUrlHints")
        )
    }
}
