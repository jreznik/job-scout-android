package cz.jobscout.app.ui

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import cz.jobscout.app.domain.background.InitialPermissionsPolicy
import cz.jobscout.app.domain.background.SystemPermissions
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AssignmentTurnedIn
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.WorkOutline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cz.jobscout.app.data.model.ProfileState
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.domain.learning.PreferenceLearningEngine
import cz.jobscout.app.ui.screens.AboutDialog
import cz.jobscout.app.ui.screens.AutomaticSearchInfoSheet
import cz.jobscout.app.ui.screens.UserProfileSheet
import cz.jobscout.app.ui.screens.StartupAboutPolicy
import cz.jobscout.app.ui.screens.ProcessDetailSheet
import cz.jobscout.app.ui.screens.ProcessScreen
import kotlinx.coroutines.launch
import cz.jobscout.app.ui.screens.JobsScreen
import cz.jobscout.app.ui.screens.PortalsScreen
import cz.jobscout.app.ui.screens.SettingsScreen
import cz.jobscout.app.ui.screens.OnboardingWizardPolicy
import cz.jobscout.app.ui.screens.OnboardingWizardScreen
import cz.jobscout.app.ui.screens.SetupWizardScreen
import cz.jobscout.app.ui.screens.WizardState
import cz.jobscout.app.ui.theme.JobScoutTheme
import cz.jobscout.app.ui.theme.ScoutColors

private data class NavTab(val label: String, val icon: ImageVector)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            JobScoutRoot()
        }
    }
}

@Composable
private fun JobScoutRoot(vm: MainViewModel = viewModel()) {
    val jobs by vm.matchingJobs.collectAsStateWithLifecycle()
    val sortOption by vm.sortOption.collectAsStateWithLifecycle()
    val processItems by vm.processItems.collectAsStateWithLifecycle()
    val processItemsByJobId by vm.processItemsByJobId.collectAsStateWithLifecycle()
    var openProcessJobId by rememberSaveable { mutableStateOf<String?>(null) }
    val rootScope = rememberCoroutineScope()
    val portals by vm.portals.collectAsStateWithLifecycle()
    val sourceHealth by vm.sourceHealth.collectAsStateWithLifecycle()
    val problematicSources by vm.problematicSources.collectAsStateWithLifecycle()
    val dataUsageEntries by vm.dataUsageEntries.collectAsStateWithLifecycle()
    val pendingParserFixes by vm.pendingParserFixes.collectAsStateWithLifecycle()
    val aiUsageSummary by vm.aiUsageSummary.collectAsStateWithLifecycle()
    val activeAiResolution by vm.activeAiResolution.collectAsStateWithLifecycle()
    val localGemmaCrashNote by vm.localGemmaCrashNote.collectAsStateWithLifecycle()
    val localAiDiagnostics by vm.localAiDiagnostics.collectAsStateWithLifecycle()
    val maskedCloudApiKeys by vm.maskedCloudApiKeys.collectAsStateWithLifecycle()
    val cloudTestingProvider by vm.cloudTestingProvider.collectAsStateWithLifecycle()
    val cloudTestResults by vm.cloudTestResults.collectAsStateWithLifecycle()
    val aiCoreStatus by vm.aiCoreStatus.collectAsStateWithLifecycle()
    val installedModel by vm.installedModel.collectAsStateWithLifecycle()
    val modelDownloadProgress by vm.modelDownloadProgress.collectAsStateWithLifecycle()
    val filterConfig by vm.filterConfig.collectAsStateWithLifecycle()
    val loadedAppSettings by vm.loadedAppSettings.collectAsStateWithLifecycle()
    val appSettings = loadedAppSettings ?: cz.jobscout.app.data.model.AppSettings.defaults()
    val isChecking by vm.isChecking.collectAsStateWithLifecycle()
    val checkProgress by vm.checkProgress.collectAsStateWithLifecycle()
    val checkCompletionText by vm.checkCompletionText.collectAsStateWithLifecycle()
    val nextCheckSchedule by vm.nextCheckSchedule.collectAsStateWithLifecycle()
    val banner by vm.statusBanner.collectAsStateWithLifecycle()
    val wifiUrl by vm.wifiServerUrl.collectAsStateWithLifecycle()
    val mcpToken by vm.mcpToken.collectAsStateWithLifecycle()
    val profileState by vm.profileState.collectAsStateWithLifecycle()
    val userProfile by vm.userProfile.collectAsStateWithLifecycle()
    val learnedPreference by vm.learnedPreference.collectAsStateWithLifecycle()
    var showUserProfileSheet by remember { mutableStateOf(false) }
    var showAutomaticInfoSheet by remember { mutableStateOf(false) }

    var wizard by remember { mutableStateOf<WizardState?>(null) }
    var wizardDismissedThisSession by rememberSaveable { mutableStateOf(false) }
    var manualOnboardingOpen by rememberSaveable { mutableStateOf(false) }
    var scrollToAiTrigger by rememberSaveable { mutableIntStateOf(0) }
    var manualAboutOpen by rememberSaveable { mutableStateOf(false) }
    var startupAboutOpen by rememberSaveable { mutableStateOf(false) }
    var startupAboutHandled by rememberSaveable { mutableStateOf(false) }

    val loadedProfiles = profileState
    val firstRun = OnboardingWizardPolicy.shouldAutoShow(loadedProfiles, wizardDismissedThisSession)
    val profiles = loadedProfiles ?: ProfileState()

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    val context = LocalContext.current
    var permState by remember { mutableStateOf(SystemPermissions.read(context)) }
    val refreshSystemPermissions: () -> Unit = { permState = SystemPermissions.read(context) }
    var notifAskedThisSession by rememberSaveable { mutableStateOf(false) }
    var initialPermsHandled by rememberSaveable { mutableStateOf(false) }

    val settingsResultLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
        onResult = { refreshSystemPermissions() }
    )
    val launchBatteryExemption: () -> Unit = {
        val ok = runCatching { settingsResultLauncher.launch(SystemPermissions.requestBatteryExemptionIntent(context)) }.isSuccess
        if (!ok) runCatching { settingsResultLauncher.launch(SystemPermissions.batterySettingsIntent()) }
    }
    var chainBatteryAfterNotif by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                vm.refreshActiveAiEngine()
                vm.refreshNextCheckSchedule()
                refreshSystemPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = {
            refreshSystemPermissions()
            if (chainBatteryAfterNotif) {
                chainBatteryAfterNotif = false
                if (!SystemPermissions.read(context).batteryOptimizationExempt) launchBatteryExemption()
            }
        }
    )
    val onNotificationButton: () -> Unit = {
        val activity = context as? android.app.Activity
        when {
            permState.notificationsAllowed ->
                runCatching { settingsResultLauncher.launch(SystemPermissions.appNotificationSettingsIntent(context)) }
            SystemPermissions.needsRuntimeNotificationPermission(context) && (!notifAskedThisSession ||
                (activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS))) -> {
                notifAskedThisSession = true
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            else -> {
                Toast.makeText(context, "Povol notifikace v nastavení Androidu", Toast.LENGTH_SHORT).show()
                runCatching { settingsResultLauncher.launch(SystemPermissions.appNotificationSettingsIntent(context)) }
            }
        }
    }

    val tabs = listOf(
        NavTab("Nabídky", Icons.Outlined.WorkOutline),
        NavTab("V procesu", Icons.Outlined.AssignmentTurnedIn),
        NavTab("Zdroje", Icons.Outlined.Language),
        NavTab("Nastavení", Icons.Outlined.Settings)
    )

    JobScoutTheme(themeMode = appSettings.themeMode) {
    if ((loadedProfiles == null || loadedAppSettings == null) && wizard == null && !manualOnboardingOpen) {
        Box(modifier = Modifier.fillMaxSize().background(ScoutColors.PaperBg))
        return@JobScoutTheme
    }

    val showOnboarding = manualOnboardingOpen || firstRun
    if (showOnboarding && wizard == null) {
        OnboardingWizardScreen(
            userProfile = userProfile,
            jobs = jobs,
            processItemsByJobId = processItemsByJobId,
            isChecking = isChecking,
            checkProgress = checkProgress,
            activeAiResolution = activeAiResolution,
            onOpenUserProfile = { showUserProfileSheet = true },
            onApplySampleProfile = vm::saveUserProfile,
            onRunLiveSearch = vm::runOnboardingLiveSearch,
            onToggleFavorite = { jobId ->
                rootScope.launch { vm.toggleInterestFromFeed(jobId) }
            },
            onDismissJob = vm::dismissJob,
            onOpenSettingsAi = {
                if (firstRun) vm.skipWizard()
                wizardDismissedThisSession = true
                manualOnboardingOpen = false
                selectedTab = 3
                scrollToAiTrigger += 1
            },
            onSkipAll = {
                if (firstRun) vm.skipWizard()
                wizardDismissedThisSession = true
                manualOnboardingOpen = false
                selectedTab = 0
            },
            onFinish = {
                if (firstRun) vm.skipWizard()
                wizardDismissedThisSession = true
                manualOnboardingOpen = false
                selectedTab = 0
            }
        )
        if (showUserProfileSheet) {
            UserProfileSheet(
                existingProfile = userProfile,
                activeAiResolution = activeAiResolution,
                onSaveProfile = vm::saveUserProfile,
                onDeleteProfile = vm::deleteUserProfile,
                onCreateSearchFromProfile = { snap ->
                    val cfg = PreferenceLearningEngine.applyDefaultProfileToFilter(FilterConfig.blank(), snap)
                    val name = snap.lastOrTargetRole.ifBlank { "Podle mého profilu" }
                    vm.saveWizardResult(null, name, cfg, true)
                },
                onExtractCvWithAi = vm::extractCvProfileWithAi,
                onFetchLinkedInProfile = vm::fetchLinkedInProfile,
                onDismiss = { showUserProfileSheet = false }
            )
        }
        return@JobScoutTheme
    }

    val wizardToShow = wizard
    if (wizardToShow != null) {
        SetupWizardScreen(
            initial = wizardToShow,
            canSkip = true,
            onFinish = { editId, name, config ->
                vm.saveWizardResult(editId, name, config)
                wizard = null
                wizardDismissedThisSession = true
                selectedTab = 0
            },
            onCancel = {
                wizard = null
                wizardDismissedThisSession = true
            },
            onParseNaturalLanguageProfile = vm::parseNaturalLanguageProfile
        )
        return@JobScoutTheme
    }

    // Auto-show AboutDialog ONLY on the very first launch after persisted settings load
    LaunchedEffect(loadedAppSettings) {
        if (StartupAboutPolicy.shouldAutoShow(loadedAppSettings, startupAboutHandled)) {
            startupAboutHandled = true
            startupAboutOpen = true
            vm.markAboutShown()
        }
    }
    val showAbout = manualAboutOpen || startupAboutOpen
    val aboutPendingOrShowing = showAbout || (loadedAppSettings?.hasShownAboutOnFirstLaunch == false && !startupAboutHandled)
    LaunchedEffect(loadedAppSettings, aboutPendingOrShowing) {
        if (InitialPermissionsPolicy.shouldPrompt(loadedAppSettings, aboutPendingOrShowing, initialPermsHandled)) {
            initialPermsHandled = true
            vm.markInitialPermissionsPrompted()
            if (SystemPermissions.needsRuntimeNotificationPermission(context)) {
                chainBatteryAfterNotif = true
                notifAskedThisSession = true
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else if (!SystemPermissions.read(context).batteryOptimizationExempt) {
                launchBatteryExemption()
            }
        }
    }
    val appVersionName = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "0.8"
    }
    if (showAbout) {
        AboutDialog(
            versionName = appVersionName,
            onDismiss = {
                manualAboutOpen = false
                startupAboutOpen = false
                vm.markAboutShown()
            }
        )
    }

    Scaffold(
        containerColor = ScoutColors.PaperBg,
        bottomBar = {
            Box {
                HorizontalDivider(color = ScoutColors.CardBorder, thickness = 1.dp)
                NavigationBar(
                    containerColor = ScoutColors.CardSurface,
                    tonalElevation = 0.dp
                ) {
                    tabs.forEachIndexed { index, tab ->
                        NavigationBarItem(
                            selected = selectedTab == index,
                            onClick = { selectedTab = index },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = ScoutColors.ForestPrimary,
                                selectedTextColor = ScoutColors.ForestPrimary,
                                indicatorColor = ScoutColors.ForestLight,
                                unselectedIconColor = ScoutColors.InkMuted,
                                unselectedTextColor = ScoutColors.InkMuted
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                0 -> JobsScreen(
                    jobs = jobs,
                    isChecking = isChecking,
                    statusBanner = banner,
                    onDismissBanner = vm::dismissBanner,
                    onCheckNow = vm::checkNow,
                    onToggleFavorite = { jobId ->
                        rootScope.launch {
                            val toggled = vm.toggleInterestFromFeed(jobId)
                            if (!toggled) {
                                openProcessJobId = jobId
                            }
                        }
                    },
                    onHideJob = vm::hideJob,
                    onBlacklistCompany = vm::blacklistCompany,
                    onOpenJob = vm::markRead,
                    profileState = profiles,
                    onSwitchProfile = vm::switchProfile,
                    portals = portals,
                    onTogglePortal = vm::setPortalEnabled,
                    directCompaniesPack = vm.directCompaniesPack,
                    onSaveSearch = vm::saveWizardResult,
                    onToggleProfileBackgroundCheck = vm::setProfileBackgroundCheckEnabled,
                    onDeleteProfile = vm::deleteProfile,
                    problematicSources = problematicSources,
                    onRetrySource = vm::retrySource,
                    onDisableSource = vm::disableSource,
                    sortOption = sortOption,
                    onSelectSort = vm::setSortOption,
                    activeAiResolution = activeAiResolution,
                    onParseNaturalLanguageProfile = vm::parseNaturalLanguageProfile,
                    onExplainJobWithAi = vm::explainJobAndHrJargon,
                    localAiDiagnostics = localAiDiagnostics,
                    onResetLocalGemmaCrashGuard = vm::resetLocalGemmaCrashGuard,
                    processItemsByJobId = processItemsByJobId,
                    onOpenProcessDetail = { openProcessJobId = it },
                    onSuggestSynonymsWithAi = vm::suggestSearchSynonyms,
                    onFetchFullDescription = vm::fetchFullJobDescription,
                    getVerificationUrl = vm::getVerificationUrlForPortal,
                    onVerificationCompleted = vm::onPortalVerificationCompleted,
                    checkProgress = checkProgress,
                    checkCompletionText = checkCompletionText,
                    nextCheckSchedule = nextCheckSchedule,
                    userProfile = userProfile,
                    learnedPreference = learnedPreference,
                    appSettings = appSettings,
                    onDismissJob = vm::dismissJob,
                    onUndoDismissJob = vm::undoDismissJob,
                    onOpenAutomaticInfo = { showAutomaticInfoSheet = true },
                    onOpenUserProfile = { showUserProfileSheet = true },
                    getCachedCvAdvice = vm::getCachedCvTailoringAdvice,
                    onGenerateCvAdviceWithAi = vm::generateCvTailoringAdvice
                )
                1 -> ProcessScreen(
                    items = processItems,
                    onOpenProcessDetail = { openProcessJobId = it }
                )
                2 -> PortalsScreen(
                    portalStates = portals,
                    onTogglePortal = vm::setPortalEnabled,
                    onClearPause = vm::clearPortalPause,
                    problematicSources = problematicSources,
                    onRetrySource = vm::retrySource,
                    onDisableSource = vm::disableSource,
                    directCompaniesPack = vm.directCompaniesPack,
                    filterConfig = filterConfig,
                    onUpdateFilter = vm::updateFilterConfig,
                    getVerificationUrl = vm::getVerificationUrlForPortal,
                    onVerificationCompleted = vm::onPortalVerificationCompleted
                )
                3 -> SettingsScreen(
                    appSettings = appSettings,
                    wifiServerUrl = wifiUrl,
                    mcpToken = mcpToken,
                    onUpdateSettings = vm::updateAppSettings,
                    onToggleWifiServer = vm::setWifiServerEnabled,
                    onToggleMcpServer = vm::setMcpServerEnabled,
                    onRotateMcpToken = vm::rotateMcpToken,
                    sourceHealth = sourceHealth,
                    onRetrySource = vm::retrySource,
                    onDisableSource = vm::disableSource,
                    dataUsageEntries = dataUsageEntries,
                    onClearDataUsage = vm::clearDataUsage,
                    aiCoreStatus = aiCoreStatus,
                    installedModel = installedModel,
                    modelDownloadProgress = modelDownloadProgress,
                    onStartModelDownload = vm::startOrResumeModelDownload,
                    onPauseModelDownload = vm::pauseModelDownload,
                    onCancelModelDownload = vm::cancelModelDownload,
                    onDeleteModel = vm::deleteInstalledModel,
                    pendingParserFixes = pendingParserFixes,
                    aiUsageSummary = aiUsageSummary,
                    activeAiResolution = activeAiResolution,
                    maskedCloudApiKeys = maskedCloudApiKeys,
                    cloudTestingProvider = cloudTestingProvider,
                    cloudTestResults = cloudTestResults,
                    onSaveCloudApiKey = vm::saveCloudApiKey,
                    onDeleteCloudApiKey = vm::deleteCloudApiKey,
                    onTestCloudConnection = vm::testCloudConnection,
                    localGemmaCrashNote = localGemmaCrashNote,
                    localAiDiagnostics = localAiDiagnostics,
                    onResetLocalGemmaCrashGuard = vm::resetLocalGemmaCrashGuard,
                    onApproveParserFix = vm::approveParserFix,
                    onRejectParserFix = vm::rejectParserFix,
                    backgroundHealth = vm.getBackgroundHealthStatus(appSettings).copy(batteryUnrestricted = permState.batteryOptimizationExempt),
                    nextCheckSchedule = nextCheckSchedule,
                    notificationsAllowed = permState.notificationsAllowed,
                    onRequestBatteryExemption = launchBatteryExemption,
                    onOpenAbout = { manualAboutOpen = true },
                    onRequestNotificationPermission = onNotificationButton,
                    userProfile = userProfile,
                    learnedPreference = learnedPreference,
                    onOpenUserProfile = { showUserProfileSheet = true },
                    onOpenAutomaticInfo = { showAutomaticInfoSheet = true },
                    onUpdateLearningSettings = vm::updateLearningSettings,
                    onResetLearned = vm::resetLearnedPreferences,
                    onReplayOnboarding = { manualOnboardingOpen = true },
                    scrollToAiTrigger = scrollToAiTrigger
                )
            }
        }
    }

    if (showUserProfileSheet) {
        UserProfileSheet(
            existingProfile = userProfile,
            activeAiResolution = activeAiResolution,
            onSaveProfile = vm::saveUserProfile,
            onDeleteProfile = vm::deleteUserProfile,
            onCreateSearchFromProfile = { snap ->
                val cfg = PreferenceLearningEngine.applyDefaultProfileToFilter(FilterConfig.blank(), snap)
                val name = snap.lastOrTargetRole.ifBlank { "Podle mého profilu" }
                vm.saveWizardResult(null, name, cfg, true)
                selectedTab = 0
            },
            onExtractCvWithAi = vm::extractCvProfileWithAi,
            onFetchLinkedInProfile = vm::fetchLinkedInProfile,
            onDismiss = { showUserProfileSheet = false }
        )
    }

    if (showAutomaticInfoSheet) {
        AutomaticSearchInfoSheet(
            userProfile = userProfile,
            learned = learnedPreference,
            settings = appSettings,
            activeAiResolution = activeAiResolution,
            onUpdateLearningSettings = vm::updateLearningSettings,
            onResetLearned = vm::resetLearnedPreferences,
            onOpenUserProfile = { showUserProfileSheet = true },
            onRefreshAiTasteProfile = vm::refreshAiTasteProfile,
            onDismiss = { showAutomaticInfoSheet = false }
        )
    }

    val activeProcessItem = openProcessJobId?.let { processItemsByJobId[it] }
    if (activeProcessItem != null) {
        ProcessDetailSheet(
            item = activeProcessItem,
            onDismiss = { openProcessJobId = null },
            onUpdateStage = { stage -> vm.updateProcessStage(activeProcessItem.job.id, stage) },
            onUpdateCvSentDate = { ms -> vm.updateCvSentDate(activeProcessItem.job.id, ms) },
            onUpdateStartDate = { ms -> vm.updateStartDate(activeProcessItem.job.id, ms) },
            onSaveDetails = { name, email, phone, salary, notes ->
                vm.updateProcessDetails(activeProcessItem.job.id, name, email, phone, salary, notes)
            },
            onAddRound = { label, scheduledMs, format, note ->
                vm.addInterviewRound(activeProcessItem.job.id, label, scheduledMs, format, note)
            },
            onToggleRoundCompleted = vm::toggleInterviewRoundCompleted,
            onDeleteRound = vm::deleteInterviewRound,
            onRemoveFromProcess = { vm.removeFromProcess(activeProcessItem.job.id) },
            onOpenInApp = { url, title ->
                vm.markRead(activeProcessItem.job.id)
                context.startActivity(
                    PortalWebViewActivity.createIntent(context = context, url = url, title = title)
                )
            },
            onOpenInChrome = { url ->
                vm.markRead(activeProcessItem.job.id)
                ExternalBrowserHelper.openInChrome(context, url)
            },
            onShare = { ExternalBrowserHelper.shareJob(context, activeProcessItem.job) },
            onFetchFullDescription = vm::fetchFullJobDescription,
            activeAiResolution = activeAiResolution,
            onExplainJobWithAi = vm::explainJobAndHrJargon,
            localAiDiagnostics = localAiDiagnostics,
            onResetLocalGemmaCrashGuard = vm::resetLocalGemmaCrashGuard
        )
    }
    }
}
