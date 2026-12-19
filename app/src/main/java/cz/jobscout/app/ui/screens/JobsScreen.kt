package cz.jobscout.app.ui.screens

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import cz.jobscout.app.domain.background.CheckProgress
import cz.jobscout.app.domain.background.CheckProgressFormatter
import cz.jobscout.app.domain.background.NextCheckFormatter
import cz.jobscout.app.domain.background.NextCheckSchedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.db.PortalStateEntity
import cz.jobscout.app.data.db.SourceHealthEntity
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.JobSortOption
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.data.db.LearnedPreferenceEntity
import cz.jobscout.app.data.db.UserProfileEntity
import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.data.model.ProfileState
import cz.jobscout.app.data.model.WorkProfileSnapshot
import cz.jobscout.app.data.model.toWorkProfileSnapshot
import cz.jobscout.app.domain.learning.PreferenceLearningEngine
import cz.jobscout.app.data.model.SearchProfile
import cz.jobscout.app.domain.ai.ActiveEngineResolution
import cz.jobscout.app.domain.ai.AiTaskExecutors
import cz.jobscout.app.domain.ai.AiEngine
import cz.jobscout.app.domain.ai.AiProvenance
import cz.jobscout.app.domain.ai.HrJargonReport
import cz.jobscout.app.domain.ai.LocalAiDiagnostics
import cz.jobscout.app.domain.ai.NaturalLanguageProfilePreview
import cz.jobscout.app.domain.dedup.JobDeduplicator
import cz.jobscout.app.domain.filter.JobSearchEngine
import cz.jobscout.app.domain.filter.JobSearchSynonyms
import cz.jobscout.app.domain.process.ProcessItem
import kotlinx.coroutines.launch
import cz.jobscout.app.domain.packs.DirectCompaniesPack
import cz.jobscout.app.ui.ExternalBrowserHelper
import cz.jobscout.app.ui.PortalWebViewActivity
import cz.jobscout.app.ui.theme.AiBadgeColors
import cz.jobscout.app.ui.theme.ScoutColors

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun JobsScreen(
    jobs: List<JobListingEntity>,
    isChecking: Boolean,
    statusBanner: String?,
    onDismissBanner: () -> Unit,
    onCheckNow: () -> Unit,
    onToggleFavorite: (String) -> Unit,
    onHideJob: (String) -> Unit,
    onBlacklistCompany: (String) -> Unit,
    onOpenJob: (String) -> Unit,
    profileState: ProfileState = ProfileState(),
    onSwitchProfile: (String) -> Unit = {},
    portals: List<PortalStateEntity> = emptyList(),
    onTogglePortal: (String, Boolean) -> Unit = { _, _ -> },
    directCompaniesPack: DirectCompaniesPack? = null,
    onSaveSearch: (editId: String?, name: String, config: FilterConfig, backgroundCheckEnabled: Boolean) -> Unit = { _, _, _, _ -> },
    onToggleProfileBackgroundCheck: (String, Boolean) -> Unit = { _, _ -> },
    onDeleteProfile: (String) -> Unit = {},
    problematicSources: List<SourceHealthEntity> = emptyList(),
    onRetrySource: (String) -> Unit = {},
    onDisableSource: (String) -> Unit = {},
    sortOption: JobSortOption = JobSortOption.MATCH_SCORE,
    onSelectSort: (JobSortOption) -> Unit = {},
    activeAiResolution: ActiveEngineResolution = ActiveEngineResolution(AiEngine.RULES, "", false, ""),
    onParseNaturalLanguageProfile: (suspend (String) -> NaturalLanguageProfilePreview)? = null,
    onExplainJobWithAi: (suspend (JobListingEntity) -> HrJargonReport)? = null,
    localAiDiagnostics: LocalAiDiagnostics = LocalAiDiagnostics(),
    onResetLocalGemmaCrashGuard: () -> Unit = {},
    processItemsByJobId: Map<String, ProcessItem> = emptyMap(),
    onOpenProcessDetail: (String) -> Unit = {},
    onSuggestSynonymsWithAi: (suspend (String, List<String>) -> AiTaskExecutors.AiSynonymResult)? = null,
    onFetchFullDescription: (suspend (JobListingEntity, Boolean) -> JobListingEntity)? = null,
    getVerificationUrl: (String) -> String? = { id -> PortalId.fromId(id)?.let { it.searchUrls.firstOrNull() ?: it.loginUrl } },
    onVerificationCompleted: (String) -> Unit = { onRetrySource(it) },
    checkProgress: CheckProgress? = null,
    checkCompletionText: String? = null,
    nextCheckSchedule: NextCheckSchedule = NextCheckSchedule(scheduled = false, nextRunAtMillis = null),
    userProfile: UserProfileEntity? = null,
    learnedPreference: LearnedPreferenceEntity? = null,
    appSettings: AppSettings = AppSettings.defaults(),
    onDismissJob: (String) -> Unit = onHideJob,
    onUndoDismissJob: (String) -> Unit = {},
    onOpenAutomaticInfo: () -> Unit = {},
    onOpenUserProfile: () -> Unit = {}
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val snackbarScope = rememberCoroutineScope()
    val workProfile = remember(userProfile) { userProfile?.toWorkProfileSnapshot() ?: WorkProfileSnapshot.EMPTY }
    val hasEnoughLearningSignals = remember(workProfile, learnedPreference) {
        PreferenceLearningEngine.hasEnoughSignals(workProfile, learnedPreference)
    }
    val isAutomaticActive = profileState.isAutomaticActive
    val isColdStartAutomatic = isAutomaticActive && (!appSettings.learningEnabled || !hasEnoughLearningSignals)
    val rankingInfluencedByLearning = appSettings.learningEnabled &&
        hasEnoughLearningSignals &&
        (isAutomaticActive || appSettings.learningAffectsManualSearchRanking)

    val triggerDismissWithUndo: (String) -> Unit = { jobId ->
        onDismissJob(jobId)
        snackbarScope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            val res = snackbarHostState.showSnackbar(
                message = "Nabídka skryta — učíme se tvé preference",
                actionLabel = "Zpět",
                duration = SnackbarDuration.Short
            )
            if (res == SnackbarResult.ActionPerformed) {
                onUndoDismissJob(jobId)
            }
        }
    }
    val verificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val pid = result.data?.getStringExtra(PortalWebViewActivity.EXTRA_PORTAL_ID)
            if (!pid.isNullOrBlank()) {
                Toast.makeText(context, "Ověření uloženo, zkouším znovu stáhnout…", Toast.LENGTH_SHORT).show()
                onVerificationCompleted(pid)
            }
        }
    }
    val launchVerification: (String) -> Unit = { portalId ->
        val portal = PortalId.fromId(portalId)
        val url = getVerificationUrl(portalId) ?: portal?.searchUrls?.firstOrNull() ?: portal?.loginUrl
        if (!url.isNullOrBlank()) {
            verificationLauncher.launch(
                PortalWebViewActivity.createIntent(
                    context = context,
                    url = url,
                    title = (portal?.displayName ?: portalId) + " · Ověření",
                    portalId = portalId,
                    verificationMode = true
                )
            )
        }
    }
    var query by remember { mutableStateOf("") }
    var includeSynonyms by remember { mutableStateOf(true) }
    var disabledOfflineSynonyms by remember { mutableStateOf<Set<String>>(emptySet()) }
    var aiSuggestedSynonyms by remember { mutableStateOf<List<String>>(emptyList()) }
    var enabledAiSynonyms by remember { mutableStateOf<Set<String>>(emptySet()) }
    var isLoadingAiSynonyms by remember { mutableStateOf(false) }
    var aiSynonymError by remember { mutableStateOf<String?>(null) }
    val searchScope = rememberCoroutineScope()

    LaunchedEffect(query) {
        disabledOfflineSynonyms = emptySet()
        aiSuggestedSynonyms = emptyList()
        enabledAiSynonyms = emptySet()
        aiSynonymError = null
    }

    val offlineSynonyms = remember(query) {
        if (query.trim().length >= 2) JobSearchSynonyms.findOfflineSynonyms(query) else emptyList()
    }
    var onlyHomeOffice by remember { mutableStateOf(false) }
    var onlyFreshToday by remember { mutableStateOf(false) }
    var detailJobId by remember { mutableStateOf<String?>(null) }
    var showSearchesSheet by remember { mutableStateOf(false) }
    var editorOpen by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<SearchProfile?>(null) }

    if (showSearchesSheet) {
        SavedSearchesBottomSheet(
            state = profileState,
            onDismiss = { showSearchesSheet = false },
            onSelectSearch = onSwitchProfile,
            onToggleBackgroundCheck = onToggleProfileBackgroundCheck,
            onEditSearch = { target ->
                editingProfile = target
                editorOpen = true
            },
            onDeleteSearch = onDeleteProfile,
            onCreateNewSearch = {
                editingProfile = null
                editorOpen = true
            },
            learningEnabled = appSettings.learningEnabled,
            onInspectAutomaticSearch = onOpenAutomaticInfo
        )
    }

    if (editorOpen) {
        SavedSearchEditorDialog(
            initialProfile = editingProfile,
            portals = portals,
            onTogglePortal = onTogglePortal,
            directCompaniesPack = directCompaniesPack,
            onDismiss = { editorOpen = false },
            onSave = onSaveSearch
        )
    }

    val detailJob = remember(jobs, detailJobId) {
        detailJobId?.let { id -> jobs.firstOrNull { it.id == id } }
    }

    detailJob?.let { selected ->
        JobDetailSheet(
            job = selected,
            onDismiss = { detailJobId = null },
            onOpenInApp = { url, title ->
                onOpenJob(selected.id)
                context.startActivity(
                    PortalWebViewActivity.createIntent(context = context, url = url, title = title)
                )
            },
            onOpenInChrome = { url ->
                onOpenJob(selected.id)
                ExternalBrowserHelper.openInChrome(context, url)
            },
            onShare = { ExternalBrowserHelper.shareJob(context, selected) },
            onToggleFavorite = { onToggleFavorite(selected.id) },
            onHide = {
                triggerDismissWithUndo(selected.id)
                detailJobId = null
            },
            onBlacklistCompany = { company ->
                onBlacklistCompany(company)
                detailJobId = null
            },
            processItem = processItemsByJobId[selected.id],
            onOpenProcessDetail = {
                detailJobId = null
                onOpenProcessDetail(selected.id)
            },
            onFetchFullDescription = onFetchFullDescription,
            activeAiResolution = activeAiResolution,
            onExplainJobWithAi = onExplainJobWithAi,
            localAiDiagnostics = localAiDiagnostics,
            onResetLocalGemmaCrashGuard = onResetLocalGemmaCrashGuard
        )
    }

    val freshTodayCount = remember(jobs) {
        jobs.count { JobSearchEngine.isFreshToday(it) }
    }

    val filtered = remember(jobs, query, onlyHomeOffice, onlyFreshToday, includeSynonyms, disabledOfflineSynonyms, enabledAiSynonyms) {
        jobs.filter { job ->
            if (onlyHomeOffice && !job.hasHomeOffice) return@filter false
            if (onlyFreshToday && !JobSearchEngine.isFreshToday(job)) return@filter false
            JobSearchEngine.matchesQuery(
                job = job,
                rawQuery = query,
                includeSynonyms = includeSynonyms,
                activeExtraTerms = enabledAiSynonyms,
                disabledOfflineSynonyms = disabledOfflineSynonyms
            )
        }
    }

    val refreshRotation by rememberInfiniteTransition(label = "refreshSpin").animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "refreshAngle"
    )
    val nextCheckLabel = remember(nextCheckSchedule) {
        NextCheckFormatter.format(nextCheckSchedule, includeWifiHint = false)
    }

    PullToRefreshBox(
        isRefreshing = isChecking,
        onRefresh = onCheckNow,
        modifier = Modifier
            .fillMaxSize()
            .background(ScoutColors.PaperBg)
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(contentType = "header") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Nabídky práce", style = MaterialTheme.typography.headlineMedium)
                            val isFiltered = query.isNotBlank() || onlyHomeOffice || onlyFreshToday
                            val countText = if (isFiltered) {
                                "Nalezeno ${filtered.size} z ${jobs.size}"
                            } else {
                                formatJobsCountHeader(filtered.size, freshTodayCount)
                            }
                            Text(
                                text = countText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = ScoutColors.InkMuted
                            )
                            if (!isChecking) {
                                Text(
                                    text = nextCheckLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ScoutColors.InkMuted
                                )
                            }
                        }
                        IconButton(
                            onClick = onCheckNow,
                            enabled = !isChecking
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Zkontrolovat nové nabídky",
                                tint = ScoutColors.ForestPrimary,
                                modifier = Modifier
                                    .size(24.dp)
                                    .graphicsLayer {
                                        rotationZ = if (isChecking) refreshRotation else 0f
                                    }
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = isChecking || !checkCompletionText.isNullOrBlank(),
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (isChecking) {
                                if (checkProgress != null && checkProgress.total > 0) {
                                    LinearProgressIndicator(
                                        progress = { checkProgress.fraction },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(3.dp)
                                            .clip(RoundedCornerShape(999.dp)),
                                        color = ScoutColors.ForestPrimary,
                                        trackColor = ScoutColors.ForestLight
                                    )
                                } else {
                                    LinearProgressIndicator(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(3.dp)
                                            .clip(RoundedCornerShape(999.dp)),
                                        color = ScoutColors.ForestPrimary,
                                        trackColor = ScoutColors.ForestLight
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 20.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (isChecking) {
                                    Text(
                                        text = CheckProgressFormatter.formatInProgress(checkProgress),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ScoutColors.InkMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                } else if (!checkCompletionText.isNullOrBlank()) {
                                    Text(
                                        text = checkCompletionText,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        color = ScoutColors.ForestDark,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

        item {
            val active = profileState.activeProfile
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ScoutColors.ForestLight,
                    border = BorderStroke(1.dp, ScoutColors.ForestBorder),
                    modifier = Modifier
                        .weight(1f)
                        .clickable { showSearchesSheet = true }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Outlined.Tune,
                            contentDescription = null,
                            tint = ScoutColors.ForestDark,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isAutomaticActive) ProfileState.AUTOMATIC_SEARCH_NAME else (active?.name ?: "Uložená hledání"),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = ScoutColors.ForestDark,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val countLabel = when {
                                isAutomaticActive -> "Podle tvého profilu a voleb"
                                profileState.profiles.size > 1 -> "${profileState.profiles.size} uložených hledání"
                                else -> "Aktivní hledání"
                            }
                            val bgNote = if (!isAutomaticActive && active != null && !active.backgroundCheckEnabled) {
                                " · na pozadí vypnuto"
                            } else {
                                ""
                            }
                            Text(
                                text = countLabel + bgNote,
                                style = MaterialTheme.typography.labelSmall,
                                color = ScoutColors.InkMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            Icons.Outlined.KeyboardArrowDown,
                            contentDescription = "Vybrat uložené hledání",
                            tint = ScoutColors.ForestDark,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                OutlinedButton(
                    onClick = {
                        if (isAutomaticActive) {
                            onOpenAutomaticInfo()
                        } else {
                            editingProfile = active
                            editorOpen = true
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, ScoutColors.ForestPrimary),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
                ) {
                    Icon(
                        if (isAutomaticActive) Icons.Outlined.Info else Icons.Outlined.Edit,
                        contentDescription = null,
                        tint = ScoutColors.ForestPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (isAutomaticActive) "Přehled" else "Upravit", color = ScoutColors.ForestPrimary)
                }
            }
        }

        if (problematicSources.isNotEmpty()) {
            item(key = "source-errors") {
                SourceErrorNoticeCard(
                    problematicSources = problematicSources,
                    onRetrySource = onRetrySource,
                    onDisableSource = onDisableSource,
                    onSolveVerification = launchVerification
                )
            }
        }

        if (!statusBanner.isNullOrBlank()) {
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ScoutColors.ForestLight,
                    border = BorderStroke(1.dp, ScoutColors.ForestBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = statusBanner,
                            style = MaterialTheme.typography.bodyMedium,
                            color = ScoutColors.ForestDark,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onDismissBanner, modifier = Modifier.size(28.dp)) {
                            Icon(
                                Icons.Outlined.Close,
                                contentDescription = "Zavřít",
                                tint = ScoutColors.ForestDark,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Hledat v nabídkách…") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Vymazat hledání")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = ScoutColors.CardSurface,
                        unfocusedContainerColor = ScoutColors.CardSurface,
                        focusedBorderColor = ScoutColors.ForestPrimary,
                        unfocusedBorderColor = ScoutColors.Outline
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                if (query.trim().length >= 2) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FilterChip(
                            selected = includeSynonyms,
                            onClick = { includeSynonyms = !includeSynonyms },
                            label = { Text("I podobné výrazy") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ScoutColors.ForestLight,
                                selectedLabelColor = ScoutColors.ForestDark
                            )
                        )
                        if (activeAiResolution.ready && onSuggestSynonymsWithAi != null) {
                            AssistChip(
                                onClick = {
                                    if (!isLoadingAiSynonyms) {
                                        isLoadingAiSynonyms = true
                                        aiSynonymError = null
                                        val currentQ = query
                                        val existing = offlineSynonyms + aiSuggestedSynonyms
                                        searchScope.launch {
                                            try {
                                                val res = onSuggestSynonymsWithAi(currentQ, existing)
                                                if (query == currentQ) {
                                                    if (res.terms.isNotEmpty()) {
                                                        val merged = (aiSuggestedSynonyms + res.terms).distinct()
                                                        aiSuggestedSynonyms = merged
                                                        enabledAiSynonyms = enabledAiSynonyms + res.terms
                                                    } else {
                                                        aiSynonymError = res.errorCz
                                                    }
                                                }
                                            } catch (_: Throwable) {
                                                if (query == currentQ) {
                                                    aiSynonymError = "Rozšíření pomocí AI se teď nepovedlo."
                                                }
                                            } finally {
                                                isLoadingAiSynonyms = false
                                            }
                                        }
                                    }
                                },
                                enabled = !isLoadingAiSynonyms,
                                label = {
                                    if (isLoadingAiSynonyms) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                            Spacer(Modifier.width(6.dp))
                                            Text("Hledám podobné výrazy…")
                                        }
                                    } else {
                                        Text("✦ Najít podobné výrazy pomocí AI")
                                    }
                                },
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = AiBadgeColors.Bg,
                                    labelColor = AiBadgeColors.Ink
                                ),
                                border = BorderStroke(1.dp, AiBadgeColors.Border)
                            )
                        }
                    }

                    if ((includeSynonyms && offlineSynonyms.isNotEmpty()) || aiSuggestedSynonyms.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (includeSynonyms) {
                                offlineSynonyms.forEach { term ->
                                    val active = term !in disabledOfflineSynonyms
                                    FilterChip(
                                        selected = active,
                                        onClick = {
                                            disabledOfflineSynonyms = if (active) {
                                                disabledOfflineSynonyms + term
                                            } else {
                                                disabledOfflineSynonyms - term
                                            }
                                        },
                                        label = { Text(term, style = MaterialTheme.typography.labelMedium) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = ScoutColors.ForestLight,
                                            selectedLabelColor = ScoutColors.ForestDark
                                        )
                                    )
                                }
                            }
                            aiSuggestedSynonyms.forEach { term ->
                                val active = term in enabledAiSynonyms
                                FilterChip(
                                    selected = active,
                                    onClick = {
                                        enabledAiSynonyms = if (active) {
                                            enabledAiSynonyms - term
                                        } else {
                                            enabledAiSynonyms + term
                                        }
                                    },
                                    label = { Text("✦ " + term, style = MaterialTheme.typography.labelMedium) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = AiBadgeColors.Bg,
                                        selectedLabelColor = AiBadgeColors.Ink
                                    )
                                )
                            }
                        }
                    }

                    aiSynonymError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = ScoutColors.InkMuted
                        )
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = onlyHomeOffice,
                        onClick = { onlyHomeOffice = !onlyHomeOffice },
                        label = { Text("Jen s Home office") },
                        leadingIcon = {
                            Icon(Icons.Outlined.Home, contentDescription = null, modifier = Modifier.size(18.dp))
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ScoutColors.ForestLight,
                            selectedLabelColor = ScoutColors.ForestDark,
                            selectedLeadingIconColor = ScoutColors.ForestDark
                        )
                    )
                    FilterChip(
                        selected = onlyFreshToday,
                        onClick = { onlyFreshToday = !onlyFreshToday },
                        label = { Text(if (freshTodayCount > 0) "Nové dnes ($freshTodayCount)" else "Nové dnes") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ScoutColors.ForestLight,
                            selectedLabelColor = ScoutColors.ForestDark
                        )
                    )
                    JobSortOption.entries.forEach { opt ->
                        FilterChip(
                            selected = sortOption == opt,
                            onClick = { onSelectSort(opt) },
                            label = { Text(opt.labelCz) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ScoutColors.ForestLight,
                                selectedLabelColor = ScoutColors.ForestDark
                            )
                        )
                    }
                }
            }
        }

        if (rankingInfluencedByLearning && filtered.isNotEmpty()) {
            item(key = "learning-transparency-strip") {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = ScoutColors.ForestLight,
                    border = BorderStroke(1.dp, ScoutColors.ForestBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenAutomaticInfo() }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            tint = ScoutColors.ForestDark,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Pořadí je upraveno podle tvých voleb a profilu",
                            style = MaterialTheme.typography.labelMedium,
                            color = ScoutColors.ForestDark,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "Detail",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = ScoutColors.ForestPrimary
                        )
                    }
                }
            }
        }

        if (isColdStartAutomatic) {
            item(contentType = "cold_start_auto") {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = ScoutColors.CardSurface),
                    border = BorderStroke(1.dp, ScoutColors.ForestBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = ScoutColors.ForestPrimary)
                            Text(
                                text = "Automatické hledání se učí od tebe",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            text = if (!appSettings.learningEnabled) {
                                "Učení preferencí je teď vypnuté. Zapni ho v přehledu Automatického hledání nebo v Nastavení."
                            } else {
                                "Zatím tě neznám — vyplň krátký profil nebo označ ❤️ alespoň 3 nabídky a Automatické hledání ti začne vybírat pozice na míru."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = ScoutColors.InkMuted
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onOpenUserProfile,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.ForestPrimary)
                            ) {
                                Icon(Icons.Outlined.PersonOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Vyplnit profil")
                            }
                            OutlinedButton(
                                onClick = {
                                    profileState.profiles.firstOrNull()?.let { onSwitchProfile(it.id) }
                                },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, ScoutColors.ForestPrimary)
                            ) {
                                Text("Přejít na nabídky", color = ScoutColors.ForestPrimary)
                            }
                        }
                    }
                }
            }
        } else if (filtered.isEmpty()) {
            item(contentType = "empty") {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = ScoutColors.CardSurface),
                    border = BorderStroke(1.dp, ScoutColors.CardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Zatím žádné odpovídající nabídky", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Přihlas se v záložce Zdroje na své účty (např. Jobs.cz a Prace.cz), potáhni obrazovku dolů nebo klepni na tlačítko níže. Filtry si můžeš kdykoli upravit přes tlačítko Upravit.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = ScoutColors.InkMuted
                        )
                        Button(
                            onClick = onCheckNow,
                            enabled = !isChecking,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ScoutColors.ForestPrimary,
                                contentColor = ScoutColors.OnForestPrimary
                            )
                        ) {
                            if (isChecking) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    color = ScoutColors.OnForestPrimary,
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Aktualizuji nabídky…")
                            } else {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Zkontrolovat nabídky")
                            }
                        }
                    }
                }
            }
        } else {
            items(filtered, key = { it.id }, contentType = { "job_card" }) { job ->
                JobCard(
                    job = job,
                    processItem = processItemsByJobId[job.id],
                    onOpen = {
                        onOpenJob(job.id)
                        detailJobId = job.id
                    },
                    onOpenProcessDetail = { onOpenProcessDetail(job.id) },
                    onToggleFavorite = { onToggleFavorite(job.id) },
                    onHide = { triggerDismissWithUndo(job.id) }
                )
            }
        }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(12.dp)
        )
    }
}

private fun formatJobsCountHeader(total: Int, freshToday: Int): String {
    val totalLabel = when {
        total == 1 -> "1 nabídka"
        total in 2..4 -> "$total nabídky"
        else -> "$total nabídek"
    }
    return if (freshToday > 0) {
        val freshLabel = when {
            freshToday == 1 -> "1 nová dnes"
            freshToday in 2..4 -> "$freshToday nové dnes"
            else -> "$freshToday nových dnes"
        }
        "$totalLabel · $freshLabel"
    } else {
        totalLabel
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JobCard(
    job: JobListingEntity,
    processItem: ProcessItem?,
    onOpen: () -> Unit,
    onOpenProcessDetail: () -> Unit,
    onToggleFavorite: () -> Unit,
    onHide: () -> Unit
) {
    val mergedSources = remember(job.mergedSourcesJson, job.portalId, job.url) {
        JobDeduplicator.parseMergedSources(job.mergedSourcesJson)
    }
    val aiBadge = remember(job.aiModelUsed, job.aiContributions) { AiProvenance.jobCardBadge(job) }
    val portalName = PortalId.fromId(job.portalId)?.displayName ?: JobDeduplicator.sourceDisplayName(job.portalId)
    val isFresh = remember(job.fetchedAt, job.publishedText) { JobSearchEngine.isFreshToday(job) }
    val salaryLabel = remember(job.salaryText, job.salaryMin, job.salaryMax) {
        job.salaryText.ifBlank {
            job.salaryMin?.let { min ->
                if (job.salaryMax != null && job.salaryMax != min) "$min – ${job.salaryMax} Kč"
                else "$min Kč"
            }.orEmpty()
        }
    }

    // Deduplicate "Přímý zaměstnavatel" -> "Přímo od firmy" and exclude tags already shown as top badges
    val relevanceReasons = remember(job.scoreReasons, job.hasHomeOffice, job.isDirectEmployer, salaryLabel, isFresh) {
        val normalized = job.scoreReasons
            .split("|")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { if (it.equals("Přímý zaměstnavatel", ignoreCase = true)) "Přímo od firmy" else it }
            .distinct()
            .filterNot { reason ->
                (job.hasHomeOffice && reason.equals("Home office", ignoreCase = true)) ||
                    (isFresh && reason.equals("Nové dnes", ignoreCase = true))
            }
            .take(3)
        normalized
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = ScoutColors.CardSurface),
        border = BorderStroke(1.dp, ScoutColors.CardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = job.title,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    val sourceLabel = if (mergedSources.size > 1) {
                        "$portalName +${mergedSources.size - 1}"
                    } else {
                        portalName
                    }
                    Text(
                        text = listOfNotNull(
                            job.company.ifBlank { "Zaměstnavatel neuveden" },
                            job.location.ifBlank { null },
                            sourceLabel
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = ScoutColors.InkMuted
                    )
                }
                val inProcess = processItem != null || job.isFavorite
                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        imageVector = if (inProcess) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = if (inProcess) "V procesu" else "Zajímá mě",
                        tint = if (inProcess) ScoutColors.ForestPrimary else ScoutColors.InkMuted
                    )
                }
            }

            val badges = buildList {
                if (isFresh) {
                    add(Triple("Nové dnes", ScoutColors.FreshBg, Pair(ScoutColors.FreshInk, ScoutColors.FreshBorder)))
                }
                if (job.hasHomeOffice) {
                    add(Triple("Home office", ScoutColors.ForestLight, Pair(ScoutColors.ForestDark, ScoutColors.ForestBorder)))
                }
                if (salaryLabel.isNotBlank()) {
                    add(Triple(salaryLabel, ScoutColors.SalaryBg, Pair(ScoutColors.SalaryInk, ScoutColors.SalaryBorder)))
                }
                if (size < 3 && job.isDirectEmployer) {
                    add(Triple("Přímo od firmy", ScoutColors.ForestLight, Pair(ScoutColors.ForestDark, ScoutColors.ForestBorder)))
                }
            }.take(3)

            if (badges.isNotEmpty() || processItem != null) {
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (processItem != null) {
                        val stColors = ScoutColors.stageColors(processItem.stage)
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = stColors.bg,
                            border = BorderStroke(1.dp, stColors.border),
                            modifier = Modifier.clickable(onClick = onOpenProcessDetail)
                        ) {
                            Box(modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)) {
                                Text(
                                    text = processItem.stageDisplayLabelCz,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = stColors.ink
                                )
                            }
                        }
                    }
                    badges.forEach { (text, bg, inkBorder) ->
                        BenefitBadge(text = text, bg = bg, ink = inkBorder.first, border = inkBorder.second)
                    }
                }
            }

            if (relevanceReasons.isNotEmpty() || aiBadge != null) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val matchPrefix = if (job.matchScore > 0) "${job.matchScore} % · " else ""
                    if (relevanceReasons.isNotEmpty()) {
                        Text(
                            text = matchPrefix + relevanceReasons.joinToString(" · "),
                            style = MaterialTheme.typography.labelMedium,
                            color = ScoutColors.InkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    } else if (job.matchScore > 0) {
                        Text(
                            text = "Shoda ${job.matchScore} %",
                            style = MaterialTheme.typography.labelMedium,
                            color = ScoutColors.InkMuted,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    aiBadge?.let { badge ->
                        BenefitBadge(
                            text = badge,
                            bg = AiBadgeColors.Bg,
                            ink = AiBadgeColors.Ink,
                            border = AiBadgeColors.Border
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onHide,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, ScoutColors.CardBorder),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = ScoutColors.InkMuted
                    )
                    Spacer(Modifier.width(5.dp))
                    Text("Nezajímá", color = ScoutColors.InkPrimary, style = MaterialTheme.typography.labelLarge)
                }
                if (processItem == null) {
                    Button(
                        onClick = onToggleFavorite,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ScoutColors.ForestLight,
                            contentColor = ScoutColors.ForestDark
                        ),
                        border = BorderStroke(1.dp, ScoutColors.ForestBorder),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Favorite,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = ScoutColors.ForestPrimary
                        )
                        Spacer(Modifier.width(5.dp))
                        Text("Zajímá mě", color = ScoutColors.ForestDark, style = MaterialTheme.typography.labelLarge)
                    }
                } else {
                    OutlinedButton(
                        onClick = onOpenProcessDetail,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, ScoutColors.ForestPrimary),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(processItem.stageDisplayLabelCz, color = ScoutColors.ForestPrimary, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
fun BenefitBadge(text: String, bg: Color, ink: Color, border: Color) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bg,
        border = BorderStroke(1.dp, border)
    ) {
        Box(modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = ink
            )
        }
    }
}
