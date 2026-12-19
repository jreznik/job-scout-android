package cz.jobscout.app.data

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import cz.jobscout.app.data.db.AppDatabase
import cz.jobscout.app.data.db.DataUsageEntity
import cz.jobscout.app.data.db.InterviewRoundEntity
import cz.jobscout.app.data.db.JobApplicationEntity
import cz.jobscout.app.data.db.JobFeedbackEntity
import cz.jobscout.app.data.db.LearnedPreferenceEntity
import cz.jobscout.app.data.db.UserProfileEntity
import cz.jobscout.app.data.model.WorkProfileSnapshot
import cz.jobscout.app.data.model.toWorkProfileSnapshot
import cz.jobscout.app.domain.learning.PreferenceLearningEngine
import cz.jobscout.app.domain.profile.LinkedInFetchResult
import cz.jobscout.app.domain.profile.CvAiTailoringAdvice
import cz.jobscout.app.domain.profile.CvTailoringAdvisor
import cz.jobscout.app.domain.profile.LinkedInProfileFetcher
import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.db.PendingParserFixEntity
import cz.jobscout.app.data.db.PortalStateEntity
import cz.jobscout.app.data.db.SettingsEntity
import cz.jobscout.app.data.db.SourceHealthEntity
import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.data.model.ApplicationStatus
import cz.jobscout.app.data.model.InterviewFormat
import cz.jobscout.app.data.model.ProcessStage
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.data.model.ProfileState
import cz.jobscout.app.data.model.SearchProfile
import cz.jobscout.app.domain.ai.ActiveEngineResolution
import cz.jobscout.app.domain.ai.AiInferenceRouter
import cz.jobscout.app.domain.ai.AiTaskExecutors
import cz.jobscout.app.domain.ai.CheckBudget
import cz.jobscout.app.domain.ai.GemmaModelManager
import cz.jobscout.app.domain.ai.HrJargonReport
import cz.jobscout.app.domain.ai.AndroidDeviceDiagnosticsProvider
import cz.jobscout.app.domain.ai.LiteRtLmInferenceEngine
import cz.jobscout.app.domain.ai.LocalAiDiagnostics
import cz.jobscout.app.domain.ai.MlKitAiCoreInferenceEngine
import cz.jobscout.app.domain.ai.NativeCrashCircuitBreaker
import cz.jobscout.app.domain.ai.SharedPrefsNativeCrashStore
import cz.jobscout.app.domain.ai.NaturalLanguageProfilePreview
import cz.jobscout.app.domain.ai.RoutedLlmExtractionFallback
import cz.jobscout.app.domain.ai.SelfHealingCoordinator
import cz.jobscout.app.domain.ai.cloud.CloudAiClient
import cz.jobscout.app.domain.ai.cloud.CloudAiProvider
import cz.jobscout.app.domain.ai.cloud.ConnectionTestResult
import cz.jobscout.app.domain.ai.cloud.SecureApiKeyStore
import cz.jobscout.app.server.McpTokenStore
import cz.jobscout.app.domain.pipeline.ResilientParsingPipeline
import cz.jobscout.app.domain.dedup.JobDeduplicator
import cz.jobscout.app.domain.fetcher.BlockedUrlStore
import cz.jobscout.app.domain.fetcher.DirectCompanyFetchSummary
import cz.jobscout.app.domain.fetcher.SharedPrefsBlockedUrlStore
import cz.jobscout.app.domain.fetcher.DirectCompanyFetcher
import cz.jobscout.app.domain.fetcher.JobDetailFetcher
import cz.jobscout.app.domain.fetcher.ParsedJobListing
import cz.jobscout.app.domain.fetcher.PortalFetchSummary
import cz.jobscout.app.domain.fetcher.PortalFetcher
import cz.jobscout.app.domain.fetcher.PortalHtmlParser
import cz.jobscout.app.domain.filter.JobFilterEngine
import cz.jobscout.app.domain.filter.JobSearchEngine
import cz.jobscout.app.domain.filter.RawJobCandidate
import cz.jobscout.app.domain.health.SourceHealthManager
import cz.jobscout.app.domain.network.AndroidNetworkStateProvider
import cz.jobscout.app.domain.network.DataUsageInterceptor
import cz.jobscout.app.domain.network.FetchSourceKind
import cz.jobscout.app.domain.network.NetworkFetchDecision
import cz.jobscout.app.domain.network.NetworkPolicyManager
import cz.jobscout.app.domain.network.RoomDataUsageRecorder
import cz.jobscout.app.domain.packs.AndroidPackAssetProvider
import cz.jobscout.app.domain.packs.DirectCompaniesPack
import cz.jobscout.app.domain.packs.PortalPackRepository
import cz.jobscout.app.domain.packs.PortalsPack
import cz.jobscout.app.domain.process.ProcessItem
import cz.jobscout.app.domain.process.ProcessTrackerEngine
import cz.jobscout.app.domain.scoring.JobScoringEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.OkHttpClient
import cz.jobscout.app.domain.ai.AiContribution
import cz.jobscout.app.domain.ai.AiProvenance
import java.io.File
import java.util.concurrent.TimeUnit

data class CheckRunResult(
    val checkedPortals: Int,
    val newMatchingCount: Int,
    val totalFetched: Int,
    val summaries: List<PortalFetchSummary>,
    val checkedDirectCompanies: Int = 0,
    val directSummaries: List<DirectCompanyFetchSummary> = emptyList(),
    val aiAssistedJobs: Int = 0,
    val aiModelsUsed: Set<String> = emptySet(),
    val aiContributions: Set<AiContribution> = emptySet()
)

class JobScoutRepository(context: Context) {
    private val appContext = context.applicationContext
    private val db = AppDatabase.getInstance(appContext)
    private val jobDao = db.jobListingDao()
    private val portalDao = db.portalStateDao()
    private val sourceHealthDao = db.sourceHealthDao()
    private val dataUsageDao = db.dataUsageDao()
    private val pendingFixDao = db.pendingParserFixDao()
    private val settingsDao = db.settingsDao()
    private val applicationDao = db.jobApplicationDao()
    private val interviewRoundDao = db.interviewRoundDao()
    private val userProfileDao = db.userProfileDao()
    private val learnedPreferenceDao = db.learnedPreferenceDao()
    private val jobFeedbackDao = db.jobFeedbackDao()

    val packRepository = PortalPackRepository(
        assetProvider = AndroidPackAssetProvider(appContext),
        storageDir = File(appContext.filesDir, "portal-packs")
    )
    val gemmaModelManager = GemmaModelManager(appContext)
    private val networkStateProvider = AndroidNetworkStateProvider(appContext)
    val secureApiKeyStore: SecureApiKeyStore = SecureApiKeyStore.createAndroid(appContext)
    val mcpTokenStore: McpTokenStore = McpTokenStore.createAndroid(appContext)
    val blockedUrlStore: BlockedUrlStore = SharedPrefsBlockedUrlStore.create(appContext)

    private val sharedHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .addInterceptor(
            DataUsageInterceptor(
                recorder = RoomDataUsageRecorder(dataUsageDao),
                networkStateProvider = networkStateProvider
            )
        )
        .build()

    val cloudAiClient = CloudAiClient(sharedHttpClient)
    private val jobDetailFetcher = JobDetailFetcher(sharedHttpClient)
    private val linkedInProfileFetcher = LinkedInProfileFetcher(sharedHttpClient)
    private val localGemmaEngine = LiteRtLmInferenceEngine(
        gemmaModelManager = gemmaModelManager,
        cacheDir = File(appContext.cacheDir, "litertlm-cache"),
        crashBreaker = NativeCrashCircuitBreaker(
            store = SharedPrefsNativeCrashStore.create(appContext),
            appUpdateTimeMs = runCatching {
                appContext.packageManager.getPackageInfo(appContext.packageName, 0).lastUpdateTime
            }.getOrDefault(0L)
        ),
        deviceDiagnosticsProvider = AndroidDeviceDiagnosticsProvider(appContext)
    )
    private val localAiCoreEngine = MlKitAiCoreInferenceEngine()

    val aiInferenceRouter = AiInferenceRouter(
        settingsProvider = { getAppSettings() },
        localGemma = localGemmaEngine,
        localAiCore = localAiCoreEngine,
        cloudClient = cloudAiClient,
        apiKeyStore = secureApiKeyStore,
        isChargingProvider = { isDeviceCharging() }
    )

    @Volatile
    private var activeCheckBudget: CheckBudget? = null

    private val routedLlmFallback = RoutedLlmExtractionFallback(
        router = aiInferenceRouter,
        budgetProvider = { activeCheckBudget }
    )

    private val parsingPipeline = ResilientParsingPipeline(llmFallback = routedLlmFallback)

    val selfHealingCoordinator = SelfHealingCoordinator(
        fixDao = pendingFixDao,
        aiRouter = aiInferenceRouter
    )

    private val fetcher = PortalFetcher(
        portalStateDao = portalDao,
        sourceHealthDao = sourceHealthDao,
        pipeline = parsingPipeline,
        client = sharedHttpClient,
        onLayoutDrift = { sourceId, sourceName, baseUrl, html ->
            selfHealingCoordinator.analyzeAndQueueProposal(sourceId, sourceName, baseUrl, html)
        },
        blockedUrlStore = blockedUrlStore
    )

    private val directCompanyFetcher = DirectCompanyFetcher(
        sourceHealthDao = sourceHealthDao,
        pipeline = parsingPipeline,
        client = sharedHttpClient,
        onLayoutDrift = { sourceId, sourceName, baseUrl, html ->
            selfHealingCoordinator.analyzeAndQueueProposal(sourceId, sourceName, baseUrl, html)
        }
    )

    private fun isDeviceCharging(): Boolean = runCatching {
        val intent = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
    }.getOrDefault(true)

    companion object {
        fun filterOutNonJobPromo(jobs: List<JobListingEntity>): List<JobListingEntity> =
            jobs.filterNot { PortalHtmlParser.isNonJobPromoOrBoilerplate(it.title, it.url, it.snippet) }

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
        val effective = resolveEffectiveFilterConfig(state)
        settingsDao.put(SettingsEntity(KEY_FILTER_CONFIG, effective.serialize()))
        profileStateFlow.value = state
        if (reEvaluate) reEvaluateStoredJobs(effective, isAutomaticSearch = state.isAutomaticActive)
    }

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

    suspend fun createProfile(
        name: String,
        config: FilterConfig,
        backgroundCheckEnabled: Boolean = true
    ): SearchProfile {
        val state = mutateProfiles { it.addProfile(name, config, backgroundCheckEnabled = backgroundCheckEnabled) }
        return state.activeProfile!!
    }

    suspend fun saveProfileEdit(
        id: String,
        name: String,
        config: FilterConfig,
        backgroundCheckEnabled: Boolean = true
    ) {
        mutateProfiles {
            it.updateConfig(id, config)
                .rename(id, name)
                .setBackgroundCheckEnabled(id, backgroundCheckEnabled)
        }
    }

    suspend fun setProfileBackgroundCheckEnabled(id: String, enabled: Boolean) {
        mutateProfiles(reEvaluate = false) { it.setBackgroundCheckEnabled(id, enabled) }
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
        purgeNonJobPromoRows()
    }

    /** Deletes any stale non-job promo/job-alert banners previously persisted in Room. */
    suspend fun purgeNonJobPromoRows(): Int {
        val staleIds = jobDao.getAllSync()
            .filter { PortalHtmlParser.isNonJobPromoOrBoilerplate(it.title, it.url, it.snippet) }
            .map { it.id }
        if (staleIds.isNotEmpty()) {
            staleIds.chunked(500).forEach { jobDao.deleteByIds(it) }
        }
        return staleIds.size
    }

    fun observeMatchingJobs(): Flow<List<JobListingEntity>> =
        jobDao.observeMatchingJobs().map { filterOutNonJobPromo(it) }

    fun observeFavorites(): Flow<List<JobListingEntity>> =
        jobDao.observeFavorites().map { rows ->
            JobDeduplicator.deduplicateFavorites(filterOutNonJobPromo(rows))
        }

    fun observeProcessItems(): Flow<List<ProcessItem>> = combine(
        jobDao.observeProcessJobs(),
        applicationDao.observeAll(),
        interviewRoundDao.observeAll()
    ) { jobs, apps, rounds ->
        val jobsById = filterOutNonJobPromo(jobs).associateBy { it.id }
        val roundsByJobId = rounds.groupBy { it.jobId }
        apps.mapNotNull { app ->
            val job = jobsById[app.jobId] ?: return@mapNotNull null
            ProcessItem(
                job = job,
                application = app,
                rounds = roundsByJobId[app.jobId].orEmpty()
            )
        }
    }
    fun observePortals(): Flow<List<PortalStateEntity>> = portalDao.observeAll()
    fun observeDataUsage(): Flow<List<DataUsageEntity>> = dataUsageDao.observeAll()
    fun observeAiProvenance() = jobDao.observeAiProvenance()

    fun observePendingParserFixes(): Flow<List<PendingParserFixEntity>> = pendingFixDao.observePending()

    fun observeFilterConfig(): Flow<FilterConfig> =
        profileStateFlow.map { (it ?: ProfileState()).activeConfig }

    fun observeAppSettings(): Flow<AppSettings> =
        settingsDao.observeValue(KEY_APP_SETTINGS).map { AppSettings.deserialize(it) }

    suspend fun getFilterConfig(): FilterConfig = resolveEffectiveFilterConfig(loadProfiles())

    private suspend fun resolveEffectiveFilterConfig(state: ProfileState): FilterConfig {
        if (!state.isAutomaticActive) return state.activeConfig
        val workProfile = userProfileDao.getProfileSync()?.toWorkProfileSnapshot() ?: WorkProfileSnapshot.EMPTY
        val learned = learnedPreferenceDao.getLearnedSync()
        return PreferenceLearningEngine.buildAutomaticFilterConfig(workProfile, learned)
    }

    suspend fun getAppSettings(): AppSettings =
        AppSettings.deserialize(settingsDao.getValue(KEY_APP_SETTINGS))

    fun observeUserProfile(): Flow<UserProfileEntity?> = userProfileDao.observeProfile()

    suspend fun getUserProfileSync(): UserProfileEntity? = userProfileDao.getProfileSync()

    fun observeLearnedPreference(): Flow<LearnedPreferenceEntity?> = learnedPreferenceDao.observeLearned()

    suspend fun getLearnedPreferenceSync(): LearnedPreferenceEntity? = learnedPreferenceDao.getLearnedSync()

    suspend fun saveUserProfile(entity: UserProfileEntity) {
        userProfileDao.upsert(entity.copy(id = 1, updatedAtEpochMs = System.currentTimeMillis()))
        recomputeLearnedPreferences(reEvaluate = true)
    }

    suspend fun setProfileOptOut(optedOut: Boolean) {
        val current = userProfileDao.getProfileSync() ?: UserProfileEntity(id = 1)
        userProfileDao.upsert(current.copy(id = 1, optedOut = optedOut, updatedAtEpochMs = System.currentTimeMillis()))
        recomputeLearnedPreferences(reEvaluate = true)
    }

    suspend fun deleteUserProfile() {
        userProfileDao.deleteAll()
        recomputeLearnedPreferences(reEvaluate = true)
    }

    suspend fun recomputeLearnedPreferences(reEvaluate: Boolean = true): LearnedPreferenceEntity {
        val signals = jobFeedbackDao.getAllSync()
        val apps = applicationDao.getAllSync()
        val jobsById = jobDao.getAllSync().associateBy { it.id }
        val appPairs = apps.mapNotNull { app -> jobsById[app.jobId]?.let { it to app } }
        val workProfile = userProfileDao.getProfileSync()?.toWorkProfileSnapshot() ?: WorkProfileSnapshot.EMPTY
        val existing = learnedPreferenceDao.getLearnedSync()
        val recomputed = PreferenceLearningEngine.recompute(
            signals = signals,
            applications = appPairs,
            workProfile = workProfile,
            existingAiSummary = existing?.aiTasteSummary.orEmpty(),
            existingProvenance = existing?.provenance ?: PreferenceLearningEngine.PROVENANCE_RULES
        )
        learnedPreferenceDao.upsert(recomputed)
        if (reEvaluate) {
            val state = loadProfiles()
            reEvaluateStoredJobs(resolveEffectiveFilterConfig(state), isAutomaticSearch = state.isAutomaticActive)
        }
        return recomputed
    }

    suspend fun dismissJob(id: String) {
        val item = jobDao.getById(id)
        if (item != null) {
            jobFeedbackDao.upsert(
                PreferenceLearningEngine.feedbackFromJob(item, PreferenceLearningEngine.SIGNAL_DISMISS)
            )
            if (item.dedupGroupKey.isNotBlank()) {
                jobDao.hideByGroup(item.dedupGroupKey)
            } else {
                jobDao.hideJob(id)
            }
            recomputeLearnedPreferences(reEvaluate = true)
        } else {
            jobDao.hideJob(id)
        }
    }

    suspend fun undoDismissJob(id: String) {
        val item = jobDao.getById(id)
        if (item != null) {
            jobFeedbackDao.deleteByCanonicalKey(PreferenceLearningEngine.canonicalKeyFor(item))
            if (item.dedupGroupKey.isNotBlank()) {
                jobDao.unhideByGroup(item.dedupGroupKey)
            } else {
                jobDao.unhideJob(id)
            }
            recomputeLearnedPreferences(reEvaluate = true)
        } else {
            jobDao.unhideJob(id)
        }
    }

    suspend fun resetLearnedPreferences() {
        jobFeedbackDao.deleteAll()
        learnedPreferenceDao.deleteAll()
        val state = loadProfiles()
        reEvaluateStoredJobs(resolveEffectiveFilterConfig(state), isAutomaticSearch = state.isAutomaticActive)
    }

    suspend fun updateLearningSettings(learningEnabled: Boolean, learningAffectsManualSearchRanking: Boolean) {
        val current = getAppSettings()
        val next = current.copy(
            learningEnabled = learningEnabled,
            learningAffectsManualSearchRanking = learningAffectsManualSearchRanking
        )
        saveAppSettings(next)
        val state = loadProfiles()
        reEvaluateStoredJobs(resolveEffectiveFilterConfig(state), isAutomaticSearch = state.isAutomaticActive)
    }

    suspend fun refreshAiTasteProfile(): AiTaskExecutors.AiTasteProfileResult {
        val workProfile = userProfileDao.getProfileSync()?.toWorkProfileSnapshot() ?: WorkProfileSnapshot.EMPTY
        val signals = jobFeedbackDao.getAllSync()
        val likedTitles = signals.filter { it.signal == PreferenceLearningEngine.SIGNAL_LIKE }.map { it.title }
        val dismissedTitles = signals.filter { it.signal == PreferenceLearningEngine.SIGNAL_DISMISS }.map { it.title }
        val result = AiTaskExecutors.generateTasteProfileSummary(
            router = aiInferenceRouter,
            workProfile = workProfile,
            likedTitles = likedTitles,
            dismissedTitles = dismissedTitles
        )
        if (result.summaryCz.isNotBlank()) {
            val current = learnedPreferenceDao.getLearnedSync() ?: recomputeLearnedPreferences(reEvaluate = false)
            learnedPreferenceDao.upsert(
                current.copy(
                    aiTasteSummary = result.summaryCz,
                    provenance = PreferenceLearningEngine.PROVENANCE_AI_PLUS_RULES,
                    updatedAtEpochMs = System.currentTimeMillis()
                )
            )
        }
        return result
    }

    suspend fun extractCvProfileWithAi(rawCvText: String): AiTaskExecutors.AiCvProfileResult =
        AiTaskExecutors.extractProfileFromCvWithAi(aiInferenceRouter, rawCvText)

    suspend fun fetchLinkedInProfile(rawUrl: String): LinkedInFetchResult =
        linkedInProfileFetcher.fetchPublicProfile(rawUrl)


    suspend fun getMatchingJobsSync(): List<JobListingEntity> = filterOutNonJobPromo(jobDao.getMatchingJobsSync())
    suspend fun getFavoritesSync(): List<JobListingEntity> = filterOutNonJobPromo(jobDao.getFavoritesSync())
    suspend fun getJobByIdSync(id: String): JobListingEntity? = jobDao.getById(id)
    suspend fun getHiddenJobsSync(): List<JobListingEntity> =
        filterOutNonJobPromo(jobDao.getAllSync().filter { it.isHidden }).sortedByDescending { it.fetchedAt }
    suspend fun getApplicationsMapSync(): Map<String, JobApplicationEntity> =
        applicationDao.getAllSync().associateBy { it.jobId }
    suspend fun getApplicationByJobIdSync(jobId: String): JobApplicationEntity? =
        applicationDao.getByJobId(jobId)
    suspend fun getInProgressJobsSync(): List<Pair<JobListingEntity, JobApplicationEntity>> {
        val apps = applicationDao.getAllSync()
        if (apps.isEmpty()) return emptyList()
        val jobsById = filterOutNonJobPromo(jobDao.getAllSync().filter { !it.isHidden }).associateBy { it.id }
        return apps.mapNotNull { app -> jobsById[app.jobId]?.let { job -> job to app } }
    }
    suspend fun getWorkProfileSnapshotSync(): WorkProfileSnapshot =
        userProfileDao.getProfileSync()?.toWorkProfileSnapshot() ?: WorkProfileSnapshot.EMPTY

    fun getMcpToken(): String? = mcpTokenStore.getToken()
    fun getOrCreateMcpToken(): String = mcpTokenStore.getOrCreateToken()
    fun rotateMcpToken(): String = mcpTokenStore.rotateToken()
    fun getAppVersionName(): String = runCatching {
        appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName
    }.getOrNull().orEmpty().ifBlank { "0.8.0" }
    suspend fun countUnreadMatching(): Int = jobDao.countUnreadMatching()

    suspend fun saveFilterConfig(config: FilterConfig) {
        mutateProfiles { it.updateActiveConfig(config) }
    }

    suspend fun resetFilterConfigToDefaults(): FilterConfig {
        val defaults = FilterConfig.defaults()
        saveFilterConfig(defaults)
        return defaults
    }

    suspend fun saveAppSettings(settings: AppSettings) {
        settingsDao.put(SettingsEntity(KEY_APP_SETTINGS, settings.serialize()))
    }

    suspend fun markAboutShown() {
        val current = getAppSettings()
        if (!current.hasShownAboutOnFirstLaunch) {
            saveAppSettings(current.copy(hasShownAboutOnFirstLaunch = true))
        }
    }

    suspend fun clearDataUsage() {
        dataUsageDao.clearAll()
    }

    suspend fun approveParserFix(fixId: String): PendingParserFixEntity? {
        val approved = selfHealingCoordinator.approveFix(fixId) ?: return null
        val parsedRules = packRepository.parseSelectorRulesJson(approved.proposedRulesJson)
        if (parsedRules != null) {
            packRepository.saveSelectorOverride(approved.sourceId, parsedRules)
        }
        return approved
    }

    suspend fun rejectParserFix(fixId: String) {
        selfHealingCoordinator.rejectFix(fixId)
    }

    suspend fun setPortalEnabled(portalId: String, enabled: Boolean) {
        portalDao.setEnabled(portalId, enabled)
    }

    suspend fun clearPortalPause(portalId: String) {
        portalDao.clearPause(portalId)
        sourceHealthDao.clearCooldown(portalId)
        blockedUrlStore.clearBlockedUrl(portalId)
    }

    fun getVerificationUrlForPortal(portalId: String): String? {
        val portal = PortalId.fromId(portalId) ?: return null
        return BlockedUrlStore.resolveVerificationUrl(portal, blockedUrlStore.getBlockedUrl(portalId))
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

    /**
     * Unified group actions: favoriting collapses any duplicate cluster rows into one canonical
     * row (with merged sources) so Oblíbené never shows two cards for a single job, while
     * unfavoriting clears the entire dedup group cleanly.
     */
    suspend fun toggleFavorite(id: String) {
        val item = jobDao.getById(id) ?: return
        setFavoriteInternal(item, !item.isFavorite)
    }

    /**
     * One-tap ❤️ action from *Nabídky* / *Detail inzerátu*.
     * - If the job is not yet in *V procesu*, adds it in stage [ProcessStage.INTERESTED] and returns true.
     * - If it is in *V procesu* with no rounds/notes/further progress, removes it cleanly and returns true.
     * - If it already has interview rounds, notes, contact info, or progressed beyond INTERESTED,
     *   returns false WITHOUT deleting anything so the UI can open its process detail safely.
     */
    suspend fun toggleInterestFromFeed(id: String): Boolean {
        val item = jobDao.getById(id) ?: return true
        val existingApp = applicationDao.getByJobId(item.id)
        if (existingApp == null && !item.isFavorite) {
            setFavoriteInternal(item, true)
            return true
        }
        val rounds = interviewRoundDao.getForJobSync(item.id)
        if (ProcessTrackerEngine.canUnheartSilently(existingApp, rounds)) {
            removeFromProcess(item.id)
            return true
        }
        return false
    }

    suspend fun setFavorite(id: String, fav: Boolean) {
        val item = jobDao.getById(id)
        if (item == null) {
            jobDao.setFavorite(id, fav)
            return
        }
        setFavoriteInternal(item, fav)
    }

    private suspend fun setFavoriteInternal(item: JobListingEntity, fav: Boolean) {
        val now = System.currentTimeMillis()
        val groupKey = item.dedupGroupKey.trim()
        val groupRows = if (groupKey.isNotEmpty()) jobDao.getByDedupGroup(groupKey) else listOf(item)
        db.withTransaction {
            if (fav) {
                val target = if (groupRows.size > 1) {
                    val merged = JobDeduplicator.mergeGroup(groupRows).copy(isFavorite = true)
                    val obsoleteIds = groupRows.map { it.id }.filter { it != merged.id }
                    if (obsoleteIds.isNotEmpty()) {
                        val existingApps = applicationDao.getByJobIds(groupRows.map { it.id })
                        val bestApp = existingApps.firstOrNull { it.jobId == merged.id } ?: existingApps.firstOrNull()
                        interviewRoundDao.reassignJobIds(obsoleteIds, merged.id)
                        applicationDao.deleteByJobIds(obsoleteIds)
                        if (bestApp != null && bestApp.jobId != merged.id) {
                            applicationDao.upsert(bestApp.copy(jobId = merged.id, updatedAtEpochMs = now))
                        }
                        jobDao.deleteByIds(obsoleteIds)
                    }
                    jobDao.upsert(merged)
                    merged
                } else {
                    jobDao.setFavorite(item.id, true)
                    item.copy(isFavorite = true)
                }
                if (applicationDao.getByJobId(target.id) == null) {
                    applicationDao.upsert(
                        JobApplicationEntity(
                            jobId = target.id,
                            stage = ProcessStage.INTERESTED.id,
                            updatedAtEpochMs = now,
                            notes = target.userNote
                        )
                    )
                }
                jobFeedbackDao.upsert(
                    PreferenceLearningEngine.feedbackFromJob(target, PreferenceLearningEngine.SIGNAL_LIKE, now)
                )
            } else {
                val ids = groupRows.map { it.id }.ifEmpty { listOf(item.id) }
                if (groupKey.isNotEmpty()) {
                    jobDao.setFavoriteByGroup(groupKey, false)
                    jobDao.updateApplicationStatusByGroup(groupKey, ApplicationStatus.NEW.id)
                } else {
                    jobDao.setFavorite(item.id, false)
                    jobDao.updateApplicationStatus(item.id, ApplicationStatus.NEW.id)
                }
                interviewRoundDao.deleteForJobs(ids)
                applicationDao.deleteByJobIds(ids)
                jobFeedbackDao.deleteByCanonicalKey(PreferenceLearningEngine.canonicalKeyFor(item))
            }
        }
        recomputeLearnedPreferences(reEvaluate = false)
    }

    suspend fun removeFromProcess(jobId: String) {
        val item = jobDao.getById(jobId)
        if (item != null) {
            setFavoriteInternal(item, false)
        } else {
            db.withTransaction {
                interviewRoundDao.deleteForJob(jobId)
                applicationDao.deleteByJobId(jobId)
                jobDao.setFavorite(jobId, false)
                jobDao.updateApplicationStatus(jobId, ApplicationStatus.NEW.id)
            }
        }
    }

    suspend fun updateProcessStage(jobId: String, stage: ProcessStage) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val current = applicationDao.getByJobId(jobId) ?: JobApplicationEntity(
                jobId = jobId,
                stage = ProcessStage.INTERESTED.id,
                updatedAtEpochMs = now
            )
            val updated = ProcessTrackerEngine.transitionStage(current, stage, now)
            applicationDao.upsert(updated)
            jobDao.setFavorite(jobId, true)
            val legacy = when (stage) {
                ProcessStage.INTERESTED -> ApplicationStatus.SAVED
                ProcessStage.CV_SENT -> ApplicationStatus.APPLIED
                ProcessStage.INTERVIEW, ProcessStage.OFFER, ProcessStage.ACCEPTED, ProcessStage.CONTRACT_SIGNED, ProcessStage.STARTED -> ApplicationStatus.INTERVIEW
                ProcessStage.CLOSED_REJECTED, ProcessStage.CLOSED_WITHDRAWN -> ApplicationStatus.REJECTED
            }
            jobDao.updateApplicationStatus(jobId, legacy.id)
        }
    }

    suspend fun updateCvSentDate(jobId: String, epochMs: Long?) {
        val now = System.currentTimeMillis()
        val current = applicationDao.getByJobId(jobId) ?: return
        applicationDao.upsert(current.copy(cvSentAtEpochMs = epochMs, updatedAtEpochMs = now))
    }

    suspend fun updateStartDate(jobId: String, epochMs: Long?) {
        val now = System.currentTimeMillis()
        val current = applicationDao.getByJobId(jobId) ?: return
        applicationDao.upsert(current.copy(startDateEpochMs = epochMs, updatedAtEpochMs = now))
    }

    suspend fun updateProcessDetails(
        jobId: String,
        contactName: String,
        contactEmail: String,
        contactPhone: String,
        expectedSalary: String,
        notes: String
    ) {
        val now = System.currentTimeMillis()
        val current = applicationDao.getByJobId(jobId) ?: JobApplicationEntity(jobId = jobId, updatedAtEpochMs = now)
        applicationDao.upsert(
            current.copy(
                contactName = contactName.trim(),
                contactEmail = contactEmail.trim(),
                contactPhone = contactPhone.trim(),
                expectedSalary = expectedSalary.trim(),
                notes = notes,
                updatedAtEpochMs = now
            )
        )
        jobDao.updateNote(jobId, notes)
    }

    suspend fun addInterviewRound(
        jobId: String,
        label: String,
        scheduledAtEpochMs: Long?,
        format: InterviewFormat,
        note: String
    ): Long {
        val now = System.currentTimeMillis()
        var insertedId = 0L
        db.withTransaction {
            val existingRounds = interviewRoundDao.getForJobSync(jobId)
            val nextNumber = (existingRounds.maxOfOrNull { it.roundNumber } ?: 0) + 1
            val effectiveLabel = label.trim().ifBlank { "$nextNumber. kolo" }
            insertedId = interviewRoundDao.insert(
                InterviewRoundEntity(
                    jobId = jobId,
                    roundNumber = nextNumber,
                    label = effectiveLabel,
                    scheduledAtEpochMs = scheduledAtEpochMs,
                    format = format.id,
                    note = note.trim(),
                    completed = false
                )
            )
            val current = applicationDao.getByJobId(jobId)
            if (current != null) {
                val stage = ProcessStage.fromId(current.stage)
                val nextStage = if (stage == ProcessStage.INTERESTED || stage == ProcessStage.CV_SENT) {
                    ProcessStage.INTERVIEW
                } else stage
                applicationDao.upsert(current.copy(stage = nextStage.id, updatedAtEpochMs = now))
            }
        }
        return insertedId
    }

    suspend fun updateInterviewRound(round: InterviewRoundEntity) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            interviewRoundDao.update(round)
            applicationDao.getByJobId(round.jobId)?.let {
                applicationDao.upsert(it.copy(updatedAtEpochMs = now))
            }
        }
    }

    suspend fun toggleInterviewRoundCompleted(roundId: Long) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val existing = interviewRoundDao.getById(roundId) ?: return@withTransaction
            interviewRoundDao.update(existing.copy(completed = !existing.completed))
            applicationDao.getByJobId(existing.jobId)?.let {
                applicationDao.upsert(it.copy(updatedAtEpochMs = now))
            }
        }
    }

    suspend fun deleteInterviewRound(roundId: Long) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val existing = interviewRoundDao.getById(roundId) ?: return@withTransaction
            interviewRoundDao.deleteById(roundId)
            applicationDao.getByJobId(existing.jobId)?.let {
                applicationDao.upsert(it.copy(updatedAtEpochMs = now))
            }
        }
    }

    suspend fun updateNote(id: String, note: String) {
        val item = jobDao.getById(id)
        if (item != null && item.dedupGroupKey.isNotBlank()) {
            jobDao.updateNoteByGroup(item.dedupGroupKey, note)
        } else {
            jobDao.updateNote(id, note)
        }
    }

    suspend fun hideJob(id: String) {
        val item = jobDao.getById(id)
        if (item != null && item.dedupGroupKey.isNotBlank()) {
            jobDao.hideByGroup(item.dedupGroupKey)
        } else {
            jobDao.hideJob(id)
        }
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
        val item = jobDao.getById(id)
        if (item != null && item.dedupGroupKey.isNotBlank()) {
            jobDao.markReadByGroup(item.dedupGroupKey)
        } else {
            jobDao.markRead(id)
        }
    }

    suspend fun markAllMatchingRead() {
        jobDao.markAllMatchingRead()
    }

    private suspend fun reEvaluateStoredJobs(config: FilterConfig, isAutomaticSearch: Boolean = false) {
        val all = jobDao.getAllSync()
        if (all.isEmpty()) return
        val deduped = JobDeduplicator.deduplicate(all)
        val keptIds = deduped.map { it.id }.toSet()
        val obsoleteIds = all.map { it.id }.filter { it !in keptIds }
        if (obsoleteIds.isNotEmpty()) {
            jobDao.deleteByIds(obsoleteIds)
        }
        val now = System.currentTimeMillis()
        val settings = getAppSettings()
        val workProfile = userProfileDao.getProfileSync()?.toWorkProfileSnapshot() ?: WorkProfileSnapshot.EMPTY
        val learned = learnedPreferenceDao.getLearnedSync()
        val coldStartAutomatic = isAutomaticSearch && !PreferenceLearningEngine.hasEnoughSignals(workProfile, learned)
        val updated = deduped.map { job ->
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
            val enriched = job.copy(
                hasHomeOffice = eval.hasHomeOffice,
                salaryMin = eval.salaryMin,
                salaryMax = eval.salaryMax,
                matchesFilters = eval.matches,
                filterReasons = eval.rejectionReasons.joinToString("; ")
            )
            val scoreRes = JobScoringEngine.score(enriched, config, now)
            val learnedBonus = PreferenceLearningEngine.scoreLearnedBonus(
                job = enriched,
                workProfile = workProfile,
                learned = learned,
                settings = settings,
                isAutomaticSearch = isAutomaticSearch
            )
            val combinedScore = (scoreRes.score + learnedBonus.deltaPoints).coerceIn(0, 100)
            val combinedReasons = (learnedBonus.reasons + scoreRes.reasons).distinct().take(4)
            enriched.copy(
                matchesFilters = !coldStartAutomatic && enriched.matchesFilters && !scoreRes.dealBreakerTriggered,
                matchScore = combinedScore,
                scoreReasons = combinedReasons.joinToString("|")
            )
        }
        jobDao.upsertAll(updated)
    }

    private fun extractDomainKey(url: String?, fallback: String): String {
        if (url.isNullOrBlank()) return fallback
        return runCatching {
            URI(url).host?.lowercase()?.removePrefix("www.")?.takeIf { it.isNotBlank() } ?: fallback
        }.getOrDefault(fallback)
    }

    suspend fun runCheckNow(
        respectWaitDelay: Boolean = true,
        onProgress: ((done: Int, total: Int) -> Unit)? = null
    ): CheckRunResult = withContext(Dispatchers.Default) {
        ensureInitialized()
        val profileState = loadProfiles()
        val settings = getAppSettings()
        val workProfile = userProfileDao.getProfileSync()?.toWorkProfileSnapshot() ?: WorkProfileSnapshot.EMPTY
        val learned = learnedPreferenceDao.getLearnedSync()
        if (profileState.isAutomaticActive && (!settings.learningEnabled || !PreferenceLearningEngine.hasEnoughSignals(workProfile, learned))) {
            return@withContext CheckRunResult(
                checkedPortals = 0,
                newMatchingCount = 0,
                totalFetched = 0,
                summaries = emptyList()
            )
        }
        val config = resolveEffectiveFilterConfig(profileState)
        val cooldownOption = settings.sourceCooldownOption
        val states = portalDao.getAllSync().associateBy { it.portalId }
        val enabledPortals = PortalId.entries.filter { states[it.id]?.enabled ?: it.defaultEnabled }
        val portalPackById = getPortalsPack()?.portals?.associateBy { it.id }.orEmpty()

        val directPack = getDirectCompaniesPack()
        val selectedCompanies = directPack?.resolveSelectedCompanies(
            selectedSectorIds = config.enabledDirectSectors.toSet(),
            selectedCompanyIds = config.enabledDirectCompanies.toSet()
        ).orEmpty()

        val totalSources = enabledPortals.size + selectedCompanies.size
        onProgress?.invoke(0, totalSources)

        val isOnWifi = networkStateProvider.isOnWifi()
        val since30d = DataUsageInterceptor.dayEpoch(System.currentTimeMillis()) - 30L
        val checkBudget = CheckBudget(settings.aiMaxCallsPerCheck)
        activeCheckBudget = checkBudget
        routedLlmFallback.refreshResolvedEngine()

        val concurrency = Semaphore(3)
        val domainLocks = ConcurrentHashMap<String, Mutex>()
        val completedSources = AtomicInteger(0)

        val (portalResults, directResults) = coroutineScope {
            val portalDeferreds = enabledPortals.map { portal ->
                async {
                    try {
                        val packCfg = portalPackById[portal.id]
                        val domainKey = extractDomainKey(
                            packCfg?.searchUrls?.firstOrNull() ?: portal.searchUrls.firstOrNull(),
                            "portal:" + portal.id
                        )
                        concurrency.withPermit {
                            val domainMutex = domainLocks.computeIfAbsent(domainKey) { Mutex() }
                            domainMutex.withLock {
                                val mobileUsed = dataUsageDao.getMobileBytesSince(since30d)
                                when (val netDecision = NetworkPolicyManager.canFetch(FetchSourceKind.CLASSIC_PORTAL, isOnWifi, settings, mobileUsed)) {
                                    is NetworkFetchDecision.Skip -> {
                                        emptyList<ParsedJobListing>() to PortalFetchSummary(portal, 0, skippedReason = netDecision.reasonCz)
                                    }
                                    NetworkFetchDecision.Allow -> {
                                        fetcher.fetchPortal(
                                            portal = portal,
                                            respectWaitDelay = respectWaitDelay,
                                            cooldownOption = cooldownOption,
                                            packConfig = packCfg,
                                            filterConfig = config
                                        )
                                    }
                                }
                            }
                        }
                    } finally {
                        onProgress?.invoke(completedSources.incrementAndGet(), totalSources)
                    }
                }
            }

            val directDeferreds = selectedCompanies.map { company ->
                async {
                    try {
                        val domainKey = extractDomainKey(company.careersUrl, "company:" + company.id)
                        concurrency.withPermit {
                            val domainMutex = domainLocks.computeIfAbsent(domainKey) { Mutex() }
                            domainMutex.withLock {
                                val mobileUsed = dataUsageDao.getMobileBytesSince(since30d)
                                when (val netDecision = NetworkPolicyManager.canFetch(FetchSourceKind.DIRECT_COMPANY, isOnWifi, settings, mobileUsed)) {
                                    is NetworkFetchDecision.Skip -> {
                                        emptyList<ParsedJobListing>() to DirectCompanyFetchSummary(company.id, company.name, 0, skippedReason = netDecision.reasonCz)
                                    }
                                    NetworkFetchDecision.Allow -> {
                                        directCompanyFetcher.fetchCompany(
                                            company = company,
                                            cooldownOption = cooldownOption
                                        )
                                    }
                                }
                            }
                        }
                    } finally {
                        onProgress?.invoke(completedSources.incrementAndGet(), totalSources)
                    }
                }
            }

            portalDeferreds.awaitAll() to directDeferreds.awaitAll()
        }

        val summaries = portalResults.map { it.second }
        val directSummaries = directResults.map { it.second }
        val allParsedListings = ArrayList<ParsedJobListing>(portalResults.sumOf { it.first.size } + directResults.sumOf { it.first.size })
        portalResults.forEach { allParsedListings += it.first }
        directResults.forEach { allParsedListings += it.first }

        val totalFetched = allParsedListings.size
        val aiListings = allParsedListings.filter { it.aiModelUsed.isNotBlank() }
        val fetchedIds = allParsedListings.mapTo(linkedSetOf()) { it.id }

        // Single consolidated dedup + scoring + transactional DB upsert (eliminates 15-30x Main/Room churn)
        val newMatching = persistParsedListings(allParsedListings, config)

        val modelsUsed = aiListings.map { it.aiModelUsed }.toMutableSet()
        val contributions = mutableSetOf<AiContribution>()
        if (aiListings.isNotEmpty()) contributions += AiContribution.PARSING
        val assistedJobIds = aiListings.map { it.id }.toMutableSet()

        // Hook 2: Semantic relevance calibration & Czech "Proč je relevantní" enrichment within check budget
        val activeRes = aiInferenceRouter.resolveActiveEngine(settings)
        if (activeRes.ready && checkBudget.remaining() > 0 && fetchedIds.isNotEmpty()) {
            val candidates = jobDao.getAllSync()
                .filter { it.id in fetchedIds && it.matchesFilters && !it.isHidden }
                .filter { AiContribution.SCORING !in AiProvenance.parseContributions(it.aiContributions) }
                .sortedWith(compareByDescending<JobListingEntity> { it.matchScore in 35..85 }.thenByDescending { it.matchScore })
                .take(checkBudget.remaining())

            val enrichedUpdates = mutableListOf<JobListingEntity>()
            for (candidate in candidates) {
                if (checkBudget.remaining() <= 0) break
                val enriched = runCatching {
                    AiTaskExecutors.enrichJobRelevance(candidate, config, aiInferenceRouter, checkBudget)
                }.getOrNull()
                if (enriched != null) {
                    enrichedUpdates += enriched.updatedJob
                    modelsUsed += enriched.engine.shortLabel
                    contributions += AiContribution.SCORING
                    assistedJobIds += enriched.updatedJob.id
                }
            }
            if (enrichedUpdates.isNotEmpty()) {
                jobDao.upsertAll(enrichedUpdates)
            }
        }
        activeCheckBudget = null

        CheckRunResult(
            checkedPortals = enabledPortals.size,
            newMatchingCount = newMatching,
            totalFetched = totalFetched,
            summaries = summaries,
            checkedDirectCompanies = selectedCompanies.size,
            directSummaries = directSummaries,
            aiAssistedJobs = assistedJobIds.size,
            aiModelsUsed = modelsUsed,
            aiContributions = contributions
        )
    }
    private suspend fun persistParsedListings(
        parsedList: List<ParsedJobListing>,
        config: FilterConfig
    ): Int {
        val cleanParsed = parsedList.filterNot {
            PortalHtmlParser.isNonJobPromoOrBoilerplate(it.title, it.url, it.snippet)
        }
        if (cleanParsed.isEmpty()) return 0
        val existingAll = jobDao.getAllSync()
        val existingById = existingAll.associateBy { it.id }
        val existingGroupKeys = existingAll.mapNotNull { it.dedupGroupKey.takeIf(String::isNotBlank) }.toSet()
        val now = System.currentTimeMillis()

        val incomingEntities = cleanParsed.map { item ->
            val existing = existingById[item.id]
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
            val sourceId = item.sourceId.ifBlank { item.portalId.id }
            val entity = JobListingEntity(
                id = item.id,
                portalId = sourceId,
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
                fetchedAt = existing?.fetchedAt ?: now,
                fullDescription = existing?.fullDescription ?: "",
                fullDescriptionFetchedAt = existing?.fullDescriptionFetchedAt ?: 0L,
                contractType = existing?.contractType?.ifBlank { JobSearchEngine.detectContractType(item.title + " " + item.snippet) } ?: JobSearchEngine.detectContractType(item.title + " " + item.snippet),
                applicationStatus = existing?.applicationStatus ?: ApplicationStatus.NEW.id,
                publishedText = item.publishedText,
                isDirectEmployer = (item.isDirectEmployerHint == true) || sourceId.startsWith("company:"),
                aiModelUsed = existing?.aiModelUsed ?: "",
                aiContributions = existing?.aiContributions ?: ""
            ).let { AiProvenance.recordByLabel(it, item.aiModelUsed, AiContribution.PARSING) }
            val scoreRes = JobScoringEngine.score(entity, config, now)
            entity.copy(
                matchesFilters = entity.matchesFilters && !scoreRes.dealBreakerTriggered,
                matchScore = scoreRes.score,
                scoreReasons = scoreRes.reasons.joinToString("|")
            )
        }

        val combined = existingAll + incomingEntities
        val incomingById = incomingEntities.associateBy { it.id }
        val curSettings = getAppSettings()
        val curWorkProfile = userProfileDao.getProfileSync()?.toWorkProfileSnapshot() ?: WorkProfileSnapshot.EMPTY
        val curLearned = learnedPreferenceDao.getLearnedSync()
        val curIsAuto = loadProfiles().isAutomaticActive
        val merged = JobDeduplicator.deduplicate(combined).map { deduped ->
            val item = AiProvenance.carryOver(deduped, incomingById[deduped.id])
            val scoreRes = JobScoringEngine.score(item, config, now)
            val learnedBonus = PreferenceLearningEngine.scoreLearnedBonus(
                job = item,
                workProfile = curWorkProfile,
                learned = curLearned,
                settings = curSettings,
                isAutomaticSearch = curIsAuto
            )
            val combinedScore = (scoreRes.score + learnedBonus.deltaPoints).coerceIn(0, 100)
            val combinedReasons = (learnedBonus.reasons + scoreRes.reasons).distinct().take(4)
            item.copy(
                matchesFilters = item.matchesFilters && !scoreRes.dealBreakerTriggered,
                matchScore = combinedScore,
                scoreReasons = combinedReasons.joinToString("|")
            )
        }

        val keptIds = merged.map { it.id }.toSet()
        val obsoleteIds = existingAll.map { it.id }.filter { it !in keptIds }
        db.withTransaction {
            if (obsoleteIds.isNotEmpty()) {
                jobDao.deleteByIds(obsoleteIds)
            }
            jobDao.upsertAll(merged)
        }

        return merged.count { it.matchesFilters && !it.isHidden && it.dedupGroupKey !in existingGroupKeys && existingById[it.id] == null }
    }

    suspend fun resolveActiveAiEngine(settings: AppSettings? = null): ActiveEngineResolution =
        aiInferenceRouter.resolveActiveEngine(settings)

    fun getLocalGemmaCrashNote(): String? = localGemmaEngine.disabledReasonCz()

    fun getLocalAiDiagnostics(): LocalAiDiagnostics = localGemmaEngine.getDiagnostics()

    fun resetLocalGemmaCrashGuard() {
        localGemmaEngine.resetCrashBreaker()
    }

    fun saveCloudApiKey(provider: CloudAiProvider, rawKey: String) {
        secureApiKeyStore.saveKey(provider, rawKey)
    }

    fun deleteCloudApiKey(provider: CloudAiProvider) {
        secureApiKeyStore.deleteKey(provider)
    }

    fun getMaskedCloudApiKeys(): Map<CloudAiProvider, String> =
        secureApiKeyStore.snapshotMaskedKeys()

    suspend fun testCloudConnection(
        provider: CloudAiProvider,
        rawKeyOverride: String?,
        modelOverride: String?
    ): ConnectionTestResult {
        val settings = getAppSettings()
        val key = rawKeyOverride?.trim()?.takeIf { it.isNotBlank() }
            ?: secureApiKeyStore.getKey(provider)
            ?: return ConnectionTestResult.Failed("Nejprve zadej nebo ulož API klíč pro " + provider.displayName + ".")
        val model = modelOverride?.trim()?.takeIf { it.isNotBlank() }
            ?: aiInferenceRouter.modelFor(provider, settings)
        return cloudAiClient.testConnection(provider, key, model)
    }

    suspend fun parseNaturalLanguageProfile(prompt: String): NaturalLanguageProfilePreview =
        AiTaskExecutors.parseNaturalLanguageProfile(prompt, aiInferenceRouter)

    suspend fun suggestSearchSynonyms(query: String, existingSynonyms: List<String>): AiTaskExecutors.AiSynonymResult =
        AiTaskExecutors.suggestSearchSynonyms(query, existingSynonyms, aiInferenceRouter)

    suspend fun updateApplicationStatus(id: String, status: ApplicationStatus) {
        val item = jobDao.getById(id)
        if (item != null && item.dedupGroupKey.isNotBlank()) {
            jobDao.updateApplicationStatusByGroup(item.dedupGroupKey, status.id)
        } else {
            jobDao.updateApplicationStatus(id, status.id)
        }
    }

    /**
     * Fetches and caches the full readable job description from the listing URL on demand.
     * Returns the updated entity (or the original entity if already cached or unavailable).
     */
    suspend fun fetchFullJobDescription(job: JobListingEntity, forceRefresh: Boolean = false): JobListingEntity {
        val stored = jobDao.getById(job.id) ?: job
        val now = System.currentTimeMillis()
        val freshEnough = stored.fullDescription.isNotBlank() && (now - stored.fullDescriptionFetchedAt) < 7L * 86_400_000L
        if (!forceRefresh && freshEnough) return stored

        val fetched = jobDetailFetcher.fetchDetail(stored.portalId, stored.url) ?: return stored
        val effectiveContract = fetched.contractType.ifBlank { stored.contractType }
        jobDao.updateFullDescription(stored.id, fetched.fullDescription, now, effectiveContract)
        return stored.copy(
            fullDescription = fetched.fullDescription,
            fullDescriptionFetchedAt = now,
            contractType = effectiveContract
        )
    }

    private val cvTailoringCache = ConcurrentHashMap<String, CvAiTailoringAdvice>()

    fun getCachedCvTailoringAdvice(jobId: String, workProfile: WorkProfileSnapshot): CvAiTailoringAdvice? {
        if (!workProfile.hasWorkData()) return null
        val key = jobId + ":" + CvTailoringAdvisor.profileFingerprint(workProfile)
        return cvTailoringCache[key]
    }

    suspend fun generateCvTailoringAdvice(
        job: JobListingEntity,
        forceRefresh: Boolean = false
    ): CvAiTailoringAdvice {
        val workProfile = userProfileDao.getProfileSync()?.toWorkProfileSnapshot() ?: WorkProfileSnapshot.EMPTY
        if (!workProfile.hasWorkData()) {
            return CvAiTailoringAdvice(
                errorCz = "Nejprve vyplň alespoň pár dovedností nebo nahraj CV v sekci Můj profil."
            )
        }
        val cacheKey = job.id + ":" + CvTailoringAdvisor.profileFingerprint(workProfile)
        if (!forceRefresh) {
            cvTailoringCache[cacheKey]?.let { return it }
        }
        val latest = jobDao.getById(job.id) ?: job
        val advice = AiTaskExecutors.generateCvTailoringAdvice(workProfile, latest, aiInferenceRouter)
        if (advice.hasContent && advice.engine.isModel) {
            cvTailoringCache[cacheKey] = advice
            val updated = AiProvenance.record(latest, advice.engine, AiContribution.SUMMARY)
            jobDao.upsertAll(listOf(updated))
        }
        return advice
    }

    suspend fun explainJobAndHrJargon(job: JobListingEntity): HrJargonReport {
        val latest = jobDao.getById(job.id) ?: job
        val report = AiTaskExecutors.explainJobAndHrJargon(latest, aiInferenceRouter)
        if (report.engine.isModel) {
            val updated = AiProvenance.record(latest, report.engine, AiContribution.SUMMARY)
            jobDao.upsertAll(listOf(updated))
        }
        return report
    }
}
