package cz.jobscout.app.data

import android.content.Context
import cz.jobscout.app.data.db.AppDatabase
import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.db.PortalStateEntity
import cz.jobscout.app.data.db.SourceHealthEntity
import cz.jobscout.app.data.db.SettingsEntity
import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.data.model.ProfileState
import cz.jobscout.app.data.model.SearchProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import cz.jobscout.app.domain.fetcher.DirectCompanyFetchSummary
import cz.jobscout.app.domain.fetcher.DirectCompanyFetcher
import cz.jobscout.app.domain.fetcher.ParsedJobListing
import cz.jobscout.app.domain.fetcher.PortalFetchSummary
import cz.jobscout.app.domain.fetcher.PortalFetcher
import cz.jobscout.app.domain.health.SourceHealthManager
import cz.jobscout.app.domain.packs.AndroidPackAssetProvider
import cz.jobscout.app.domain.packs.DirectCompaniesPack
import cz.jobscout.app.domain.packs.PortalPackRepository
import cz.jobscout.app.domain.packs.PortalsPack
import java.io.File
import cz.jobscout.app.domain.filter.JobFilterEngine
import cz.jobscout.app.domain.filter.RawJobCandidate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class CheckRunResult(
    val checkedPortals: Int,
    val newMatchingCount: Int,
    val totalFetched: Int,
    val summaries: List<PortalFetchSummary>,
    val checkedDirectCompanies: Int = 0,
    val directSummaries: List<DirectCompanyFetchSummary> = emptyList()
)

class JobScoutRepository(context: Context) {
    private val db = AppDatabase.getInstance(context)
    private val jobDao = db.jobListingDao()
    private val portalDao = db.portalStateDao()
    private val sourceHealthDao = db.sourceHealthDao()
    private val settingsDao = db.settingsDao()
    val packRepository = PortalPackRepository(
        assetProvider = AndroidPackAssetProvider(context.applicationContext),
        storageDir = File(context.applicationContext.filesDir, "portal-packs")
    )
    private val fetcher = PortalFetcher(portalDao, sourceHealthDao)
    private val directCompanyFetcher = DirectCompanyFetcher(sourceHealthDao)

    companion object {
        private const val KEY_FILTER_CONFIG = "filter_config"
        private const val KEY_APP_SETTINGS = "app_settings"
        private const val KEY_SEARCH_PROFILES = "search_profiles"
    }

    private val profileMutex = Mutex()
    private val profileStateFlow = MutableStateFlow<ProfileState?>(null)

    private suspend fun loadProfiles(): ProfileState {
        profileStateFlow.value?.let { return it }
        return profileMutex.withLock {
            profileStateFlow.value ?: run {
                val stored = ProfileState.deserialize(settingsDao.getValue(KEY_SEARCH_PROFILES))
                val state = stored ?: ProfileState.migrateFromLegacy(settingsDao.getValue(KEY_FILTER_CONFIG))
                if (stored == null) settingsDao.put(SettingsEntity(KEY_SEARCH_PROFILES, state.serialize()))
                profileStateFlow.value = state
                state
            }
        }
    }

    private suspend fun persistProfiles(state: ProfileState, reEvaluate: Boolean = true) {
        settingsDao.put(SettingsEntity(KEY_SEARCH_PROFILES, state.serialize()))
        // mirror of the active profile for backward compatibility with v0.1 readers
        settingsDao.put(SettingsEntity(KEY_FILTER_CONFIG, state.activeConfig.serialize()))
        profileStateFlow.value = state
        if (reEvaluate) reEvaluateStoredJobs(state.activeConfig)
    }

    /** Emits null until the persisted profiles have been loaded. */
    fun observeProfileState(): Flow<ProfileState?> = profileStateFlow

    suspend fun getProfileState(): ProfileState = loadProfiles()

    private suspend fun mutateProfiles(reEvaluate: Boolean = true, transform: (ProfileState) -> ProfileState): ProfileState {
        loadProfiles()
        return profileMutex.withLock {
            val current = profileStateFlow.value ?: ProfileState()
            val next = transform(current)
            persistProfiles(next, reEvaluate)
            next
        }
    }

    /** Wizard "Uložit": ALWAYS creates a new profile and activates it. */
    suspend fun createProfile(name: String, config: FilterConfig): SearchProfile {
        val state = mutateProfiles { it.addProfile(name, config) }
        return state.activeProfile!!
    }

    suspend fun saveProfileEdit(id: String, name: String, config: FilterConfig) {
        mutateProfiles { it.updateConfig(id, config).rename(id, name) }
    }

    suspend fun switchProfile(id: String) {
        mutateProfiles { it.switchTo(id) }
    }

    suspend fun renameProfile(id: String, name: String) {
        mutateProfiles(reEvaluate = false) { it.rename(id, name) }
    }

    suspend fun duplicateProfile(id: String) {
        mutateProfiles { it.duplicate(id) }
    }

    suspend fun deleteProfile(id: String) {
        mutateProfiles { it.delete(id) }
    }

    /** First-run wizard skipped: keep defaults as one profile so the app is usable. */
    suspend fun skipWizard() {
        mutateProfiles {
            if (it.profiles.isEmpty()) it.addProfile("Moje hledání", FilterConfig.defaults()) else it.completeWizard()
        }
    }

    suspend fun ensureInitialized() {
        loadProfiles()
        val defaults = PortalId.entries.map { portal ->
            PortalStateEntity(
                portalId = portal.id,
                enabled = portal.defaultEnabled
            )
        }
        portalDao.insertIfMissing(defaults)
    }

    fun observeMatchingJobs(): Flow<List<JobListingEntity>> = jobDao.observeMatchingJobs()
    fun observeFavorites(): Flow<List<JobListingEntity>> = jobDao.observeFavorites()
    fun observePortals(): Flow<List<PortalStateEntity>> = portalDao.observeAll()

    fun observeFilterConfig(): Flow<FilterConfig> =
        profileStateFlow.map { (it ?: ProfileState()).activeConfig }

    fun observeAppSettings(): Flow<AppSettings> =
        settingsDao.observeValue(KEY_APP_SETTINGS).map { AppSettings.deserialize(it) }

    suspend fun getFilterConfig(): FilterConfig = loadProfiles().activeConfig

    suspend fun getAppSettings(): AppSettings =
        AppSettings.deserialize(settingsDao.getValue(KEY_APP_SETTINGS))

    suspend fun getMatchingJobsSync(): List<JobListingEntity> = jobDao.getMatchingJobsSync()
    suspend fun getFavoritesSync(): List<JobListingEntity> = jobDao.getFavoritesSync()
    suspend fun countUnreadMatching(): Int = jobDao.countUnreadMatching()

    /** Saves into the ACTIVE profile only (other profiles stay untouched). */
    suspend fun saveFilterConfig(config: FilterConfig) {
        mutateProfiles { it.updateActiveConfig(config) }
    }

    /** Restores the optional friend preset in the active profile. */
    suspend fun resetFilterConfigToDefaults(): FilterConfig {
        val defaults = FilterConfig.defaults()
        saveFilterConfig(defaults)
        return defaults
    }

    suspend fun saveAppSettings(settings: AppSettings) {
        settingsDao.put(SettingsEntity(KEY_APP_SETTINGS, settings.serialize()))
    }

    suspend fun setPortalEnabled(portalId: String, enabled: Boolean) {
        portalDao.setEnabled(portalId, enabled)
    }

    suspend fun clearPortalPause(portalId: String) {
        portalDao.clearPause(portalId)
        sourceHealthDao.clearCooldown(portalId)
    }

    fun observeSourceHealth(): Flow<List<SourceHealthEntity>> = sourceHealthDao.observeAll()

    fun observeProblematicSources(): Flow<List<SourceHealthEntity>> = sourceHealthDao.observeProblematic()

    fun getDirectCompaniesPack(): DirectCompaniesPack? =
        runCatching { packRepository.loadDirectCompaniesPack() }.getOrNull()

    fun getPortalsPack(): PortalsPack? =
        runCatching { packRepository.loadPortalsPack() }.getOrNull()

    suspend fun retrySource(sourceId: String) {
        val existing = sourceHealthDao.getById(sourceId)
        if (existing != null) {
            sourceHealthDao.upsert(SourceHealthManager.retryNow(existing, System.currentTimeMillis()))
        } else {
            sourceHealthDao.clearCooldown(sourceId)
        }
        if (PortalId.fromId(sourceId) != null) {
            portalDao.clearPause(sourceId)
        }
    }

    suspend fun disableSource(sourceId: String) {
        val existing = sourceHealthDao.getById(sourceId)
        if (existing != null) {
            sourceHealthDao.upsert(SourceHealthManager.disableByUser(existing))
        }
        if (PortalId.fromId(sourceId) != null) {
            portalDao.setEnabled(sourceId, false)
        } else if (sourceId.startsWith("company:")) {
            val companyId = sourceId.removePrefix("company:")
            val cfg = getFilterConfig()
            if (companyId in cfg.enabledDirectCompanies) {
                saveFilterConfig(cfg.copy(enabledDirectCompanies = cfg.enabledDirectCompanies - companyId))
            }
        }
    }


    suspend fun markPortalLoggedIn(portalId: String) {
        portalDao.setLoggedInHint(portalId, true)
    }

    suspend fun toggleFavorite(id: String) {
        val item = jobDao.getById(id) ?: return
        jobDao.setFavorite(id, !item.isFavorite)
    }

    suspend fun setFavorite(id: String, fav: Boolean) {
        jobDao.setFavorite(id, fav)
    }

    suspend fun updateNote(id: String, note: String) {
        jobDao.updateNote(id, note)
    }

    suspend fun hideJob(id: String) {
        jobDao.hideJob(id)
    }

    suspend fun blacklistCompany(company: String) {
        val clean = company.trim()
        if (clean.isEmpty()) return
        jobDao.hideByCompany(clean)
        val current = getFilterConfig()
        if (current.agencyBlacklist.none { it.equals(clean, ignoreCase = true) }) {
            saveFilterConfig(current.copy(agencyBlacklist = current.agencyBlacklist + clean.lowercase()))
        }
    }

    suspend fun markRead(id: String) {
        jobDao.markRead(id)
    }

    suspend fun markAllMatchingRead() {
        jobDao.markAllMatchingRead()
    }

    private suspend fun reEvaluateStoredJobs(config: FilterConfig) {
        val all = jobDao.getAllSync()
        if (all.isEmpty()) return
        val updated = all.map { job ->
            val eval = JobFilterEngine.evaluate(
                RawJobCandidate(
                    title = job.title,
                    company = job.company,
                    location = job.location,
                    salaryText = job.salaryText,
                    snippet = job.snippet
                ),
                config
            )
            job.copy(
                hasHomeOffice = eval.hasHomeOffice,
                salaryMin = eval.salaryMin,
                salaryMax = eval.salaryMax,
                matchesFilters = eval.matches,
                filterReasons = eval.rejectionReasons.joinToString("; ")
            )
        }
        jobDao.upsertAll(updated)
    }

    /**
     * Checks all enabled portals AND enabled direct company career pages sequentially,
     * honoring anti-blocking protection, versioned portal packs, and configurable per-source cooldowns.
     */
    suspend fun runCheckNow(respectWaitDelay: Boolean = true): CheckRunResult {
        ensureInitialized()
        val config = getFilterConfig()
        val settings = getAppSettings()
        val cooldownOption = settings.sourceCooldownOption
        val states = portalDao.getAllSync().associateBy { it.portalId }
        val enabledPortals = PortalId.entries.filter { states[it.id]?.enabled ?: it.defaultEnabled }
        val portalPackById = getPortalsPack()?.portals?.associateBy { it.id }.orEmpty()

        val summaries = mutableListOf<PortalFetchSummary>()
        var totalFetched = 0
        var newMatching = 0

        for (portal in enabledPortals) {
            val (parsedList, summary) = fetcher.fetchPortal(
                portal = portal,
                respectWaitDelay = respectWaitDelay,
                cooldownOption = cooldownOption,
                packConfig = portalPackById[portal.id]
            )
            summaries += summary
            totalFetched += parsedList.size
            newMatching += persistParsedListings(parsedList, config)
        }

        // Direct company career pages selected in the active SearchProfile
        val directSummaries = mutableListOf<DirectCompanyFetchSummary>()
        val directPack = getDirectCompaniesPack()
        val selectedCompanies = directPack?.resolveSelectedCompanies(
            selectedSectorIds = config.enabledDirectSectors.toSet(),
            selectedCompanyIds = config.enabledDirectCompanies.toSet()
        ).orEmpty()

        for (company in selectedCompanies) {
            val (parsedList, summary) = directCompanyFetcher.fetchCompany(
                company = company,
                cooldownOption = cooldownOption
            )
            directSummaries += summary
            totalFetched += parsedList.size
            newMatching += persistParsedListings(parsedList, config)
        }

        return CheckRunResult(
            checkedPortals = enabledPortals.size,
            newMatchingCount = newMatching,
            totalFetched = totalFetched,
            summaries = summaries,
            checkedDirectCompanies = selectedCompanies.size,
            directSummaries = directSummaries
        )
    }

    private suspend fun persistParsedListings(
        parsedList: List<ParsedJobListing>,
        config: FilterConfig
    ): Int {
        var newMatching = 0
        val toSave = mutableListOf<JobListingEntity>()
        for (item in parsedList) {
            val existing = jobDao.getById(item.id)
            val eval = JobFilterEngine.evaluate(
                RawJobCandidate(
                    title = item.title,
                    company = item.company,
                    location = item.location,
                    salaryText = item.salaryText,
                    snippet = item.snippet
                ),
                config
            )
            if (existing == null && eval.matches) {
                newMatching++
            }
            toSave += JobListingEntity(
                id = item.id,
                portalId = item.sourceId.ifBlank { item.portalId.id },
                title = item.title,
                company = item.company,
                location = item.location,
                salaryText = item.salaryText,
                salaryMin = eval.salaryMin,
                salaryMax = eval.salaryMax,
                url = item.url,
                snippet = item.snippet,
                hasHomeOffice = eval.hasHomeOffice,
                matchesFilters = eval.matches,
                filterReasons = eval.rejectionReasons.joinToString("; "),
                isFavorite = existing?.isFavorite ?: false,
                isHidden = existing?.isHidden ?: false,
                isRead = existing?.isRead ?: false,
                userNote = existing?.userNote ?: "",
                fetchedAt = existing?.fetchedAt ?: System.currentTimeMillis(),
                publishedText = item.publishedText
            )
        }
        if (toSave.isNotEmpty()) {
            jobDao.upsertAll(toSave)
        }
        return newMatching
    }
}
