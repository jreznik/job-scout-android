package cz.jobscout.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cz.jobscout.app.JobScoutApp
import cz.jobscout.app.data.db.DataUsageEntity
import cz.jobscout.app.data.db.InterviewRoundEntity
import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.db.LearnedPreferenceEntity
import cz.jobscout.app.data.db.UserProfileEntity
import cz.jobscout.app.domain.profile.CvAiTailoringAdvice
import cz.jobscout.app.domain.profile.LinkedInFetchResult
import cz.jobscout.app.data.db.PendingParserFixEntity
import cz.jobscout.app.data.db.PortalStateEntity
import cz.jobscout.app.data.db.SourceHealthEntity
import cz.jobscout.app.data.model.AiCoreStatus
import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.data.model.ApplicationStatus
import cz.jobscout.app.data.model.InterviewFormat
import cz.jobscout.app.data.model.ProcessStage
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.WorkProfileSnapshot
import cz.jobscout.app.data.model.GemmaModelVariant
import cz.jobscout.app.data.model.JobSortOption
import cz.jobscout.app.data.model.ProfileState
import cz.jobscout.app.domain.ai.ActiveEngineResolution
import cz.jobscout.app.domain.ai.AiTaskExecutors
import cz.jobscout.app.domain.ai.AiCoreAvailabilityChecker
import cz.jobscout.app.domain.ai.AiEngine
import cz.jobscout.app.domain.ai.AiProvenance
import cz.jobscout.app.domain.ai.AiUsageSummary
import cz.jobscout.app.domain.ai.HrJargonReport
import cz.jobscout.app.domain.ai.NaturalLanguageProfilePreview
import cz.jobscout.app.domain.ai.cloud.CloudAiProvider
import cz.jobscout.app.domain.ai.cloud.ConnectionTestResult
import cz.jobscout.app.domain.ai.InstalledModelInfo
import cz.jobscout.app.domain.ai.LocalAiDiagnostics
import cz.jobscout.app.domain.ai.ModelDownloadProgress
import cz.jobscout.app.domain.background.BackgroundHealthStatus
import cz.jobscout.app.domain.background.OemBackgroundGuide
import cz.jobscout.app.domain.background.OemVendor
import cz.jobscout.app.domain.network.DataUsageInterceptor
import cz.jobscout.app.domain.packs.DirectCompaniesPack
import cz.jobscout.app.domain.process.ProcessItem
import cz.jobscout.app.domain.scoring.JobScoringEngine
import cz.jobscout.app.domain.security.SecretRedactor
import cz.jobscout.app.server.LocalWifiServer
import cz.jobscout.app.worker.WorkScheduler
import cz.jobscout.app.data.model.NetworkDataMode
import cz.jobscout.app.domain.background.CheckProgress
import cz.jobscout.app.domain.background.CheckProgressFormatter
import cz.jobscout.app.domain.background.NextCheckFormatter
import cz.jobscout.app.domain.background.NextCheckSchedule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as JobScoutApp
    private val repo = app.repository

    private val _sortOption = MutableStateFlow(JobSortOption.MATCH_SCORE)
    val sortOption: StateFlow<JobSortOption> = _sortOption.asStateFlow()

    val matchingJobs: StateFlow<List<JobListingEntity>> = combine(
        repo.observeMatchingJobs(),
        _sortOption
    ) { jobs, sort ->
        JobScoringEngine.sortJobs(jobs, sort)
    }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favorites: StateFlow<List<JobListingEntity>> = repo.observeFavorites()
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val processItems: StateFlow<List<ProcessItem>> = repo.observeProcessItems()
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val processItemsByJobId: StateFlow<Map<String, ProcessItem>> = processItems
        .map { list -> list.associateBy { it.job.id } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val portals: StateFlow<List<PortalStateEntity>> = repo.observePortals()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val sourceHealth: StateFlow<List<SourceHealthEntity>> = repo.observeSourceHealth()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val problematicSources: StateFlow<List<SourceHealthEntity>> = repo.observeProblematicSources()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val dataUsageEntries: StateFlow<List<DataUsageEntity>> = repo.observeDataUsage()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pendingParserFixes: StateFlow<List<PendingParserFixEntity>> = repo.observePendingParserFixes()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val aiUsageSummary: StateFlow<AiUsageSummary> = repo.observeAiProvenance()
        .map { AiProvenance.summarize(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AiUsageSummary.EMPTY)

    private val _activeAiResolution = MutableStateFlow(
        ActiveEngineResolution(AiEngine.RULES, "", false, "Načítám stav AI...")
    )
    val activeAiResolution: StateFlow<ActiveEngineResolution> = _activeAiResolution.asStateFlow()

    private val _localGemmaCrashNote = MutableStateFlow(repo.getLocalGemmaCrashNote())
    val localGemmaCrashNote: StateFlow<String?> = _localGemmaCrashNote.asStateFlow()

    private val _localAiDiagnostics = MutableStateFlow(repo.getLocalAiDiagnostics())
    val localAiDiagnostics: StateFlow<LocalAiDiagnostics> = _localAiDiagnostics.asStateFlow()

    private val _maskedCloudApiKeys = MutableStateFlow(repo.getMaskedCloudApiKeys())
    val maskedCloudApiKeys: StateFlow<Map<CloudAiProvider, String>> = _maskedCloudApiKeys.asStateFlow()

    private val _cloudTestingProvider = MutableStateFlow<CloudAiProvider?>(null)
    val cloudTestingProvider: StateFlow<CloudAiProvider?> = _cloudTestingProvider.asStateFlow()

    private val _cloudTestResults = MutableStateFlow<Map<CloudAiProvider, ConnectionTestResult>>(emptyMap())
    val cloudTestResults: StateFlow<Map<CloudAiProvider, ConnectionTestResult>> = _cloudTestResults.asStateFlow()

    val directCompaniesPack: DirectCompaniesPack? by lazy { repo.getDirectCompaniesPack() }

    val userProfile: StateFlow<UserProfileEntity?> = repo.observeUserProfile()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val learnedPreference: StateFlow<LearnedPreferenceEntity?> = repo.observeLearnedPreference()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val profileState: StateFlow<ProfileState?> = repo.observeProfileState()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val filterConfig: StateFlow<FilterConfig> = repo.observeFilterConfig()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), FilterConfig.defaults())

    val loadedAppSettings: StateFlow<AppSettings?> = repo.observeAppSettings()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val appSettings: StateFlow<AppSettings> = repo.observeAppSettings()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings.defaults())

    val modelDownloadProgress: StateFlow<ModelDownloadProgress> =
        repo.gemmaModelManager.observeDownloadProgress()
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5000),
                ModelDownloadProgress(GemmaModelVariant.NONE, "IDLE", 0L, 0L)
            )

    private val _aiCoreStatus = MutableStateFlow(AiCoreStatus.UNAVAILABLE)
    val aiCoreStatus: StateFlow<AiCoreStatus> = _aiCoreStatus.asStateFlow()

    private val _installedModel = MutableStateFlow(repo.gemmaModelManager.inspectInstalled())
    val installedModel: StateFlow<InstalledModelInfo> = _installedModel.asStateFlow()

    private val _isChecking = MutableStateFlow(false)
    val isChecking: StateFlow<Boolean> = _isChecking.asStateFlow()

    private val _checkProgress = MutableStateFlow<CheckProgress?>(null)
    val checkProgress: StateFlow<CheckProgress?> = _checkProgress.asStateFlow()

    private val _checkCompletionText = MutableStateFlow<String?>(null)
    val checkCompletionText: StateFlow<String?> = _checkCompletionText.asStateFlow()

    private val _nextCheckSchedule = MutableStateFlow(
        NextCheckSchedule(scheduled = false, nextRunAtMillis = null)
    )
    val nextCheckSchedule: StateFlow<NextCheckSchedule> = _nextCheckSchedule.asStateFlow()

    private var completionHideJob: Job? = null

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _wifiServerUrl = MutableStateFlow<String?>(null)
    val wifiServerUrl: StateFlow<String?> = _wifiServerUrl.asStateFlow()

    private val _mcpToken = MutableStateFlow<String?>(null)
    val mcpToken: StateFlow<String?> = _mcpToken.asStateFlow()

    private var wifiServer: LocalWifiServer? = null

    init {
        viewModelScope.launch {
            repo.ensureInitialized()
            val settings = repo.getAppSettings()
            if (settings.mcpServerEnabled) {
                _mcpToken.value = repo.getOrCreateMcpToken()
            } else {
                _mcpToken.value = repo.getMcpToken()
            }
            if (settings.wifiServerEnabled) {
                startWifiServerInternal(settings.wifiServerPort)
            }
            _aiCoreStatus.value = AiCoreAvailabilityChecker.checkStatus()
            _installedModel.value = repo.gemmaModelManager.inspectInstalled()
            _maskedCloudApiKeys.value = repo.getMaskedCloudApiKeys()
            refreshActiveAiEngine()
            refreshNextCheckSchedule()
        }
    }

    fun setSortOption(option: JobSortOption) {
        _sortOption.value = option
    }

    fun dismissBanner() {
        _statusBanner.value = null
    }

    fun markInitialPermissionsPrompted() = viewModelScope.launch {
        val current = repo.getAppSettings()
        if (!current.hasPromptedInitialPermissions) {
            repo.saveAppSettings(current.copy(hasPromptedInitialPermissions = true))
        }
    }

    fun markAboutShown() = viewModelScope.launch {
        repo.markAboutShown()
    }

    fun getBackgroundHealthStatus(settings: AppSettings): BackgroundHealthStatus =
        BackgroundHealthStatus(
            vendor = OemVendor.detect(),
            batteryUnrestricted = OemBackgroundGuide.isIgnoringBatteryOptimizations(app),
            workManagerScheduled = WorkScheduler.isPeriodicCheckScheduled(app),
            lastBackgroundRunAt = settings.lastBackgroundCheckAt,
            lastBackgroundRunStatus = settings.lastBackgroundCheckStatus
        )

    fun refreshNextCheckSchedule() = viewModelScope.launch {
        val schedule = withContext(Dispatchers.IO) {
            val settings = repo.getAppSettings()
            val activeProfile = repo.getProfileState().activeProfile
            val wifiOnly = settings.effectiveNetworkMode == NetworkDataMode.WIFI_ONLY
            if (activeProfile != null && !activeProfile.backgroundCheckEnabled) {
                NextCheckSchedule(scheduled = false, nextRunAtMillis = null, isWifiOnly = wifiOnly)
            } else {
                val (scheduled, wmNextMillis) = WorkScheduler.readPeriodicCheckSchedule(app)
                val resolvedNext = NextCheckFormatter.resolveNextCheckMillis(
                    workManagerNextMillis = wmNextMillis,
                    lastCheckAtMillis = settings.lastBackgroundCheckAt,
                    intervalHours = settings.checkIntervalHours,
                    nowMillis = System.currentTimeMillis()
                )
                NextCheckSchedule(
                    scheduled = scheduled,
                    nextRunAtMillis = resolvedNext,
                    isWifiOnly = wifiOnly
                )
            }
        }
        _nextCheckSchedule.value = schedule
    }

    fun checkNow() {
        if (_isChecking.value) return
        completionHideJob?.cancel()
        _checkCompletionText.value = null
        _checkProgress.value = null
        viewModelScope.launch {
            _isChecking.value = true
            try {
                val res = repo.runCheckNow(
                    respectWaitDelay = false,
                    onProgress = { done, total ->
                        _checkProgress.value = CheckProgress(done, total)
                    }
                )
                val blocked = res.summaries.count { it.blocked }
                val summary = CheckProgressFormatter.formatCompletionSummary(
                    newMatchingCount = res.newMatchingCount,
                    pausedPortalCount = blocked
                )
                _checkCompletionText.value = summary
                completionHideJob?.cancel()
                completionHideJob = viewModelScope.launch {
                    delay(4_000L)
                    _checkCompletionText.value = null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                _statusBanner.value = "Chyba při kontrole: " + SecretRedactor.redact(t.message ?: t::class.simpleName ?: "neznámá chyba")
            } finally {
                _isChecking.value = false
                _checkProgress.value = null
                refreshActiveAiEngine()
                refreshNextCheckSchedule()
            }
        }
    }

    fun toggleFavorite(id: String) = viewModelScope.launch { repo.toggleFavorite(id) }

    suspend fun toggleInterestFromFeed(id: String): Boolean = repo.toggleInterestFromFeed(id)

    fun updateProcessStage(jobId: String, stage: ProcessStage) = viewModelScope.launch {
        repo.updateProcessStage(jobId, stage)
    }

    fun updateCvSentDate(jobId: String, epochMs: Long?) = viewModelScope.launch {
        repo.updateCvSentDate(jobId, epochMs)
    }

    fun updateStartDate(jobId: String, epochMs: Long?) = viewModelScope.launch {
        repo.updateStartDate(jobId, epochMs)
    }

    fun updateProcessDetails(
        jobId: String,
        contactName: String,
        contactEmail: String,
        contactPhone: String,
        expectedSalary: String,
        notes: String
    ) = viewModelScope.launch {
        repo.updateProcessDetails(jobId, contactName, contactEmail, contactPhone, expectedSalary, notes)
    }

    fun addInterviewRound(
        jobId: String,
        label: String,
        scheduledAtEpochMs: Long?,
        format: InterviewFormat,
        note: String
    ) = viewModelScope.launch {
        repo.addInterviewRound(jobId, label, scheduledAtEpochMs, format, note)
    }

    fun updateInterviewRound(round: InterviewRoundEntity) = viewModelScope.launch {
        repo.updateInterviewRound(round)
    }

    fun toggleInterviewRoundCompleted(roundId: Long) = viewModelScope.launch {
        repo.toggleInterviewRoundCompleted(roundId)
    }

    fun deleteInterviewRound(roundId: Long) = viewModelScope.launch {
        repo.deleteInterviewRound(roundId)
    }

    fun removeFromProcess(jobId: String) = viewModelScope.launch {
        repo.removeFromProcess(jobId)
    }

    suspend fun suggestSearchSynonyms(query: String, existingSynonyms: List<String>): AiTaskExecutors.AiSynonymResult =
        repo.suggestSearchSynonyms(query, existingSynonyms)
    fun updateNote(id: String, note: String) = viewModelScope.launch { repo.updateNote(id, note) }
    fun hideJob(id: String) = viewModelScope.launch { repo.hideJob(id) }
    fun dismissJob(id: String) = viewModelScope.launch { repo.dismissJob(id) }
    fun undoDismissJob(id: String) = viewModelScope.launch { repo.undoDismissJob(id) }
    fun saveUserProfile(entity: UserProfileEntity) = viewModelScope.launch {
        repo.saveUserProfile(entity)
        _statusBanner.value = "Profil uložen a doporučení aktualizována."
    }
    fun setProfileOptOut(optedOut: Boolean) = viewModelScope.launch {
        repo.setProfileOptOut(optedOut)
        _statusBanner.value = if (optedOut) "Osobní profil vypnut." else "Osobní profil zapnut."
    }
    fun deleteUserProfile() = viewModelScope.launch {
        repo.deleteUserProfile()
        _statusBanner.value = "Osobní profil byl smazán."
    }
    fun resetLearnedPreferences() = viewModelScope.launch {
        repo.resetLearnedPreferences()
        _statusBanner.value = "Naučené preference byly smazány (položky V procesu zůstaly)."
    }
    fun updateLearningSettings(learningEnabled: Boolean, learningAffectsManualSearchRanking: Boolean) = viewModelScope.launch {
        repo.updateLearningSettings(learningEnabled, learningAffectsManualSearchRanking)
    }
    suspend fun refreshAiTasteProfile(): AiTaskExecutors.AiTasteProfileResult = repo.refreshAiTasteProfile()
    suspend fun extractCvProfileWithAi(rawCvText: String): AiTaskExecutors.AiCvProfileResult = repo.extractCvProfileWithAi(rawCvText)
    suspend fun fetchLinkedInProfile(rawUrl: String): LinkedInFetchResult = repo.fetchLinkedInProfile(rawUrl)
    fun blacklistCompany(company: String) = viewModelScope.launch {
        repo.blacklistCompany(company)
        _statusBanner.value = "Firma „" + company + "“ přidána do blacklistu a její nabídky skryty."
    }
    fun markRead(id: String) = viewModelScope.launch { repo.markRead(id) }
    fun updateApplicationStatus(id: String, status: ApplicationStatus) = viewModelScope.launch {
        repo.updateApplicationStatus(id, status)
    }
    suspend fun fetchFullJobDescription(job: JobListingEntity, forceRefresh: Boolean = false): JobListingEntity =
        repo.fetchFullJobDescription(job, forceRefresh)

    fun setPortalEnabled(portalId: String, enabled: Boolean) = viewModelScope.launch {
        repo.setPortalEnabled(portalId, enabled)
    }
    fun clearPortalPause(portalId: String) = viewModelScope.launch {
        repo.clearPortalPause(portalId)
        _statusBanner.value = "Pozastavení portálu bylo zrušeno."
    }

    fun getVerificationUrlForPortal(portalId: String): String? =
        repo.getVerificationUrlForPortal(portalId)

    fun onPortalVerificationCompleted(portalId: String) = viewModelScope.launch {
        repo.clearPortalPause(portalId)
        _statusBanner.value = "Ověření uloženo, zkouším znovu stáhnout…"
        checkNow()
    }
    fun markPortalLoggedIn(portalId: String) = viewModelScope.launch {
        repo.markPortalLoggedIn(portalId)
    }

    fun updateFilterConfig(transform: (FilterConfig) -> FilterConfig) = viewModelScope.launch {
        val updated = transform(repo.getFilterConfig())
        repo.saveFilterConfig(updated)
    }

    fun saveWizardResult(
        editId: String?,
        name: String,
        config: FilterConfig,
        backgroundCheckEnabled: Boolean = true
    ) = viewModelScope.launch {
        if (editId == null) {
            val created = repo.createProfile(name, config, backgroundCheckEnabled)
            _statusBanner.value = "Nové hledání „" + created.name + "“ bylo vytvořeno — stahuji čerstvé nabídky…"
            checkNow()
        } else {
            val before = repo.getProfileState()
            val prevConfig = before.profiles.firstOrNull { it.id == editId }?.config
            val isEditingActive = before.activeProfile?.id == editId
            repo.saveProfileEdit(editId, name, config, backgroundCheckEnabled)
            val queryChanged = prevConfig != null && prevConfig != config
            if (isEditingActive && queryChanged) {
                _statusBanner.value = "Hledání „" + name.trim().ifEmpty { "Moje hledání" } + "“ uloženo — stahuji čerstvé nabídky…"
                checkNow()
            } else {
                _statusBanner.value = "Hledání „" + name.trim().ifEmpty { "Moje hledání" } + "“ bylo uloženo."
            }
        }
    }

    fun switchProfile(id: String) = viewModelScope.launch {
        repo.switchProfile(id)
        refreshNextCheckSchedule()
        if (id != ProfileState.AUTOMATIC_SEARCH_ID && repo.getMatchingJobsSync().isEmpty()) {
            checkNow()
        }
    }
    fun setProfileBackgroundCheckEnabled(id: String, enabled: Boolean) = viewModelScope.launch {
        repo.setProfileBackgroundCheckEnabled(id, enabled)
        refreshNextCheckSchedule()
    }
    fun renameProfile(id: String, name: String) = viewModelScope.launch { repo.renameProfile(id, name) }
    fun duplicateProfile(id: String) = viewModelScope.launch { repo.duplicateProfile(id) }
    fun deleteProfile(id: String) = viewModelScope.launch { repo.deleteProfile(id) }
    fun skipWizard() = viewModelScope.launch { repo.skipWizard() }

    fun resetFiltersToDefaults() = viewModelScope.launch {
        repo.resetFilterConfigToDefaults()
        _statusBanner.value = "Filtry byly vymazány."
    }

    fun updateAppSettings(transform: (AppSettings) -> AppSettings) = viewModelScope.launch {
        val updated = transform(repo.getAppSettings())
        repo.saveAppSettings(updated)
        WorkScheduler.applySettings(app, updated)
        refreshActiveAiEngine(updated)
        refreshNextCheckSchedule()
    }

    fun refreshActiveAiEngine(settings: AppSettings? = null) = viewModelScope.launch {
        _installedModel.value = repo.gemmaModelManager.inspectInstalled()
        _activeAiResolution.value = repo.resolveActiveAiEngine(settings)
        _localGemmaCrashNote.value = repo.getLocalGemmaCrashNote()
        _localAiDiagnostics.value = repo.getLocalAiDiagnostics()
    }

    fun resetLocalGemmaCrashGuard() = viewModelScope.launch {
        repo.resetLocalGemmaCrashGuard()
        _localGemmaCrashNote.value = repo.getLocalGemmaCrashNote()
        _localAiDiagnostics.value = repo.getLocalAiDiagnostics()
        _activeAiResolution.value = repo.resolveActiveAiEngine()
        _statusBanner.value = "Pojistka lokálního modelu byla resetována — Gemma 4 je opět povolena."
    }

    fun saveCloudApiKey(provider: CloudAiProvider, rawKey: String) = viewModelScope.launch {
        repo.saveCloudApiKey(provider, rawKey)
        _maskedCloudApiKeys.value = repo.getMaskedCloudApiKeys()
        _cloudTestResults.value = _cloudTestResults.value - provider
        refreshActiveAiEngine()
        _statusBanner.value = "API klíč pro " + provider.displayName + " byl šifrovaně uložen."
    }

    fun deleteCloudApiKey(provider: CloudAiProvider) = viewModelScope.launch {
        repo.deleteCloudApiKey(provider)
        _maskedCloudApiKeys.value = repo.getMaskedCloudApiKeys()
        _cloudTestResults.value = _cloudTestResults.value - provider
        refreshActiveAiEngine()
        _statusBanner.value = "API klíč pro " + provider.displayName + " byl smazán."
    }

    fun testCloudConnection(provider: CloudAiProvider, rawKeyOverride: String?, modelOverride: String?) = viewModelScope.launch {
        _cloudTestingProvider.value = provider
        try {
            val result = repo.testCloudConnection(provider, rawKeyOverride, modelOverride)
            _cloudTestResults.value = _cloudTestResults.value + (provider to result)
        } finally {
            if (_cloudTestingProvider.value == provider) {
                _cloudTestingProvider.value = null
            }
        }
    }

    suspend fun parseNaturalLanguageProfile(prompt: String): NaturalLanguageProfilePreview =
        repo.parseNaturalLanguageProfile(prompt)

    suspend fun explainJobAndHrJargon(job: JobListingEntity): HrJargonReport {
        val report = repo.explainJobAndHrJargon(job)
        _localGemmaCrashNote.value = repo.getLocalGemmaCrashNote()
        _localAiDiagnostics.value = repo.getLocalAiDiagnostics()
        _activeAiResolution.value = repo.resolveActiveAiEngine()
        return report
    }


    fun getCachedCvTailoringAdvice(jobId: String, workProfile: WorkProfileSnapshot): CvAiTailoringAdvice? =
        repo.getCachedCvTailoringAdvice(jobId, workProfile)

    suspend fun generateCvTailoringAdvice(
        job: JobListingEntity,
        forceRefresh: Boolean = false
    ): CvAiTailoringAdvice {
        return repo.generateCvTailoringAdvice(job, forceRefresh).also {
            refreshActiveAiEngine()
        }
    }

    /**
     * Creates (or updates) a saved search from Step 2 of the Onboarding Wizard and runs a live check.
     * Returns the created/updated profile ID and an optional status/error message.
     */
    suspend fun runOnboardingLiveSearch(
        existingProfileId: String?,
        name: String,
        config: FilterConfig
    ): Pair<String, String?> {
        val profileId = if (existingProfileId == null) {
            repo.createProfile(name, config, backgroundCheckEnabled = true).id
        } else {
            repo.saveProfileEdit(existingProfileId, name, config, backgroundCheckEnabled = true)
            repo.switchProfile(existingProfileId)
            existingProfileId
        }
        if (_isChecking.value) return profileId to null
        _isChecking.value = true
        _checkProgress.value = null
        return try {
            val res = repo.runCheckNow(
                respectWaitDelay = false,
                onProgress = { done, total -> _checkProgress.value = CheckProgress(done, total) }
            )
            val blocked = res.summaries.count { it.blocked }
            val msg = if (res.newMatchingCount == 0 && blocked > 0) {
                "Některé portály vyžadují ověření, ukazuji dostupné nabídky."
            } else null
            profileId to msg
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            profileId to ("Nepodařilo se načíst živé nabídky: " + SecretRedactor.redact(t.message ?: "zkontroluj připojení"))
        } finally {
            _isChecking.value = false
            _checkProgress.value = null
            refreshActiveAiEngine()
            refreshNextCheckSchedule()
        }
    }
    fun clearDataUsage() = viewModelScope.launch {
        repo.clearDataUsage()
        _statusBanner.value = "Statistiky spotřeby dat byly vynulovány."
    }

    fun startOrResumeModelDownload(variant: GemmaModelVariant) = viewModelScope.launch {
        val settings = repo.getAppSettings()
        val check = repo.gemmaModelManager.startOrResumeDownload(variant, settings.allowModelDownloadOnMobile)
        if (!check.sufficient) {
            val missing = DataUsageInterceptor.formatBytes(check.missingBytes)
            _statusBanner.value = "Nedostatek místa pro " + variant.displayName + " (chybí " + missing + " včetně 1 GB rezervy)."
        } else {
            repo.saveAppSettings(settings.copy(selectedGemmaVariant = variant))
            val netLabel = if (settings.allowModelDownloadOnMobile) "Wi-Fi i data" else "jen Wi-Fi"
            _statusBanner.value = "Stahování " + variant.displayName + " spuštěno (" + netLabel + ")."
        }
        _installedModel.value = repo.gemmaModelManager.inspectInstalled()
    }

    fun pauseModelDownload() {
        repo.gemmaModelManager.pauseDownload()
        _installedModel.value = repo.gemmaModelManager.inspectInstalled()
        _statusBanner.value = "Stahování modelu pozastaveno (rozpracovaný soubor zachován)."
    }

    fun cancelModelDownload() {
        repo.gemmaModelManager.cancelAndCleanPartFiles()
        _installedModel.value = repo.gemmaModelManager.inspectInstalled()
        _statusBanner.value = "Stahování modelu zrušeno."
    }

    fun deleteInstalledModel(variant: GemmaModelVariant) = viewModelScope.launch {
        repo.gemmaModelManager.deleteModel(variant)
        val remaining = repo.gemmaModelManager.inspectInstalled()
        val settings = repo.getAppSettings()
        val nextSelected = if (settings.selectedGemmaVariant == variant) {
            remaining.variant
        } else {
            settings.selectedGemmaVariant
        }
        repo.saveAppSettings(settings.copy(selectedGemmaVariant = nextSelected))
        _installedModel.value = remaining
        refreshActiveAiEngine()
        _statusBanner.value = "Model " + variant.displayName + " byl smazán."
    }

    fun approveParserFix(fixId: String) = viewModelScope.launch {
        val approved = repo.approveParserFix(fixId)
        if (approved != null) {
            repo.retrySource(approved.sourceId)
            _statusBanner.value = "Oprava selektorů pro " + approved.sourceName + " byla schválena."
        }
    }

    fun rejectParserFix(fixId: String) = viewModelScope.launch {
        repo.rejectParserFix(fixId)
        _statusBanner.value = "Navržená oprava parseru byla zamítnuta."
    }

    fun setWifiServerEnabled(enabled: Boolean) = viewModelScope.launch {
        val current = repo.getAppSettings()
        if (enabled) {
            val ok = startWifiServerInternal(current.wifiServerPort)
            repo.saveAppSettings(current.copy(wifiServerEnabled = ok))
        } else {
            stopWifiServerInternal()
            repo.saveAppSettings(current.copy(wifiServerEnabled = false))
        }
    }

    fun setMcpServerEnabled(enabled: Boolean) = viewModelScope.launch {
        val current = repo.getAppSettings()
        if (enabled) {
            _mcpToken.value = repo.getOrCreateMcpToken()
            val wifiRunning = wifiServer != null || startWifiServerInternal(current.wifiServerPort)
            repo.saveAppSettings(
                current.copy(
                    wifiServerEnabled = wifiRunning,
                    mcpServerEnabled = wifiRunning
                )
            )
        } else {
            repo.saveAppSettings(current.copy(mcpServerEnabled = false))
        }
    }

    fun rotateMcpToken() = viewModelScope.launch {
        _mcpToken.value = repo.rotateMcpToken()
        _statusBanner.value = "Přístupový token pro MCP server byl obnoven."
    }

    private fun startWifiServerInternal(port: Int): Boolean {
        stopWifiServerInternal()
        return try {
            val server = LocalWifiServer(
                port = port,
                repository = repo,
                mcpEnabledProvider = { loadedAppSettings.value?.mcpServerEnabled == true },
                mcpTokenProvider = { _mcpToken.value ?: repo.getMcpToken() }
            )
            server.start()
            wifiServer = server
            val ip = LocalWifiServer.getLocalWifiIpAddress() ?: "127.0.0.1"
            _wifiServerUrl.value = "http://" + ip + ":" + port
            true
        } catch (e: Exception) {
            _statusBanner.value = "Nepodařilo se spustit Wi-Fi sdílení: " + e.message
            _wifiServerUrl.value = null
            false
        }
    }

    private fun stopWifiServerInternal() {
        runCatching { wifiServer?.stop() }
        wifiServer = null
        _wifiServerUrl.value = null
    }

    override fun onCleared() {
        stopWifiServerInternal()
        super.onCleared()
    }

    fun retrySource(sourceId: String) {
        viewModelScope.launch {
            repo.retrySource(sourceId)
            _statusBanner.value = "Zdroj byl obnoven — při příští kontrole se zkusí znovu."
        }
    }

    fun disableSource(sourceId: String) {
        viewModelScope.launch {
            repo.disableSource(sourceId)
            _statusBanner.value = "Zdroj byl vypnut."
        }
    }
}
