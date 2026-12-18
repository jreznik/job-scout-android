package cz.jobscout.app.data

import android.content.Context
import cz.jobscout.app.data.db.AppDatabase
import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.db.PortalStateEntity
import cz.jobscout.app.data.db.SettingsEntity
import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.domain.fetcher.PortalFetchSummary
import cz.jobscout.app.domain.fetcher.PortalFetcher
import cz.jobscout.app.domain.filter.JobFilterEngine
import cz.jobscout.app.domain.filter.RawJobCandidate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class CheckRunResult(
    val checkedPortals: Int,
    val newMatchingCount: Int,
    val totalFetched: Int,
    val summaries: List<PortalFetchSummary>
)

class JobScoutRepository(context: Context) {
    private val db = AppDatabase.getInstance(context)
    private val jobDao = db.jobListingDao()
    private val portalDao = db.portalStateDao()
    private val settingsDao = db.settingsDao()
    private val fetcher = PortalFetcher(portalDao)

    companion object {
        private const val KEY_FILTER_CONFIG = "filter_config"
        private const val KEY_APP_SETTINGS = "app_settings"
    }

    suspend fun ensureInitialized() {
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
        settingsDao.observeValue(KEY_FILTER_CONFIG).map { FilterConfig.deserialize(it) }

    fun observeAppSettings(): Flow<AppSettings> =
        settingsDao.observeValue(KEY_APP_SETTINGS).map { AppSettings.deserialize(it) }

    suspend fun getFilterConfig(): FilterConfig =
        FilterConfig.deserialize(settingsDao.getValue(KEY_FILTER_CONFIG))

    suspend fun getAppSettings(): AppSettings =
        AppSettings.deserialize(settingsDao.getValue(KEY_APP_SETTINGS))

    suspend fun getMatchingJobsSync(): List<JobListingEntity> = jobDao.getMatchingJobsSync()
    suspend fun getFavoritesSync(): List<JobListingEntity> = jobDao.getFavoritesSync()
    suspend fun countUnreadMatching(): Int = jobDao.countUnreadMatching()

    suspend fun saveFilterConfig(config: FilterConfig) {
        settingsDao.put(SettingsEntity(KEY_FILTER_CONFIG, config.serialize()))
        reEvaluateStoredJobs(config)
    }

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
     * Checks all enabled portals sequentially with anti-blocking protection.
     */
    suspend fun runCheckNow(respectWaitDelay: Boolean = true): CheckRunResult {
        ensureInitialized()
        val config = getFilterConfig()
        val states = portalDao.getAllSync().associateBy { it.portalId }
        val enabledPortals = PortalId.entries.filter { states[it.id]?.enabled ?: it.defaultEnabled }

        val summaries = mutableListOf<PortalFetchSummary>()
        var totalFetched = 0
        var newMatching = 0

        for (portal in enabledPortals) {
            val (parsedList, summary) = fetcher.fetchPortal(portal, respectWaitDelay = respectWaitDelay)
            summaries += summary
            totalFetched += parsedList.size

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
                    portalId = item.portalId.id,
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
        }

        return CheckRunResult(
            checkedPortals = enabledPortals.size,
            newMatchingCount = newMatching,
            totalFetched = totalFetched,
            summaries = summaries
        )
    }
}
