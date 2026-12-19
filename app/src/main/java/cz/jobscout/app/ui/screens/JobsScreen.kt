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
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VisibilityOff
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
import androidx.compose.runtime.remember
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
import cz.jobscout.app.data.model.ApplicationStatus
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.JobSortOption
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.data.model.ProfileState
import cz.jobscout.app.data.model.SearchProfile
import cz.jobscout.app.domain.ai.ActiveEngineResolution
import cz.jobscout.app.domain.ai.AiEngine
import cz.jobscout.app.domain.ai.AiProvenance
import cz.jobscout.app.domain.ai.HrJargonReport
import cz.jobscout.app.domain.ai.LocalAiDiagnostics
import cz.jobscout.app.domain.ai.NaturalLanguageProfilePreview
import cz.jobscout.app.domain.dedup.JobDeduplicator
import cz.jobscout.app.domain.filter.JobSearchEngine
import cz.jobscout.app.domain.packs.DirectCompaniesPack
import cz.jobscout.app.ui.ExternalBrowserHelper
import cz.jobscout.app.ui.PortalWebViewActivity
import cz.jobscout.app.ui.theme.AiBadgeColors
import cz.jobscout.app.ui.theme.ScoutColors

@OptIn(ExperimentalLayoutApi::class)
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
    onUpdateApplicationStatus: (String, ApplicationStatus) -> Unit = { _, _ -> },
    onFetchFullDescription: (suspend (JobListingEntity, Boolean) -> JobListingEntity)? = null,
    getVerificationUrl: (String) -> String? = { id -> PortalId.fromId(id)?.let { it.searchUrls.firstOrNull() ?: it.loginUrl } },
    onVerificationCompleted: (String) -> Unit = { onRetrySource(it) }
) {
    val context = LocalContext.current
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
            }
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
                onHideJob(selected.id)
                detailJobId = null
            },
            onBlacklistCompany = { company ->
                onBlacklistCompany(company)
                detailJobId = null
            },
            onUpdateApplicationStatus = { status ->
                onUpdateApplicationStatus(selected.id, status)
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

    val filtered = remember(jobs, query, onlyHomeOffice, onlyFreshToday) {
        jobs.filter { job ->
            if (onlyHomeOffice && !job.hasHomeOffice) return@filter false
            if (onlyFreshToday && !JobSearchEngine.isFreshToday(job)) return@filter false
            JobSearchEngine.matchesQuery(job, query)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ScoutColors.PaperBg),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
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
                }
                Button(
                    onClick = onCheckNow,
                    enabled = !isChecking,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.ForestPrimary)
                ) {
                    if (isChecking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Kontroluji…")
                    } else {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Zkontrolovat")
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
                    border = BorderStroke(1.dp, Color(0xFFC7E6D8)),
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
                                text = active?.name ?: "Uložená hledání",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = ScoutColors.ForestDark,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val countLabel = if (profileState.profiles.size > 1) {
                                "${profileState.profiles.size} uložených hledání"
                            } else {
                                "Aktivní hledání"
                            }
                            val bgNote = if (active != null && !active.backgroundCheckEnabled) {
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
                        editingProfile = active
                        editorOpen = true
                    },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, ScoutColors.ForestPrimary),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
                ) {
                    Icon(
                        Icons.Outlined.Edit,
                        contentDescription = null,
                        tint = ScoutColors.ForestPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Upravit", color = ScoutColors.ForestPrimary)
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
                    border = BorderStroke(1.dp, Color(0xFFC7E6D8)),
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
                    placeholder = { Text("Hledat pozici, firmu…") },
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
                        unfocusedBorderColor = ScoutColors.CardBorder
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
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

        if (filtered.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = ScoutColors.CardSurface),
                    border = BorderStroke(1.dp, ScoutColors.CardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Zatím žádné odpovídající nabídky", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Přihlas se v záložce Portály na své účty (např. Jobs.cz a Prace.cz) a klepni nahoře na Zkontrolovat. Filtry si můžeš kdykoli upravit přes tlačítko Upravit.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = ScoutColors.InkMuted
                        )
                    }
                }
            }
        } else {
            items(filtered, key = { it.id }) { job ->
                JobCard(
                    job = job,
                    onOpen = {
                        onOpenJob(job.id)
                        detailJobId = job.id
                    },
                    onToggleFavorite = { onToggleFavorite(job.id) },
                    onHide = { onHideJob(job.id) }
                )
            }
        }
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
    onOpen: () -> Unit,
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
    val appStatus = remember(job.applicationStatus) { ApplicationStatus.fromId(job.applicationStatus) }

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
                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        imageVector = if (job.isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = if (job.isFavorite) "Odebrat z oblíbených" else "Přidat do oblíbených",
                        tint = if (job.isFavorite) ScoutColors.ForestPrimary else ScoutColors.InkMuted
                    )
                }
            }

            // At most 3 high-signal badges: Nové dnes, Home office, Mzda (or status / Přímo od firmy if room)
            val badges = buildList {
                if (isFresh) {
                    add(Triple("Nové dnes", Color(0xFFECFDF5), Pair(Color(0xFF065F46), Color(0xFFA7F3D0))))
                }
                if (job.hasHomeOffice) {
                    add(Triple("Home office", ScoutColors.ForestLight, Pair(ScoutColors.ForestDark, Color(0xFFC7E6D8))))
                }
                if (salaryLabel.isNotBlank()) {
                    add(Triple(salaryLabel, ScoutColors.SalaryBg, Pair(ScoutColors.SalaryInk, ScoutColors.SalaryBorder)))
                }
                if (size < 3 && appStatus != ApplicationStatus.NEW) {
                    val colors = applicationStatusBadgeColors(appStatus)
                    add(Triple(appStatus.labelCz, colors.first, Pair(colors.second, colors.third)))
                }
                if (size < 3 && job.isDirectEmployer) {
                    add(Triple("Přímo od firmy", ScoutColors.ForestLight, Pair(ScoutColors.ForestDark, Color(0xFFC7E6D8))))
                }
            }.take(3)

            if (badges.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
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
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onHide, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                    Icon(Icons.Outlined.VisibilityOff, contentDescription = null, modifier = Modifier.size(16.dp), tint = ScoutColors.InkMuted)
                    Spacer(Modifier.width(4.dp))
                    Text("Skrýt", color = ScoutColors.InkMuted)
                }
            }
        }
    }
}

fun applicationStatusBadgeColors(status: ApplicationStatus): Triple<Color, Color, Color> = when (status) {
    ApplicationStatus.SAVED -> Triple(ScoutColors.ForestLight, ScoutColors.ForestDark, Color(0xFFC7E6D8))
    ApplicationStatus.APPLIED -> Triple(Color(0xFFEEF2FF), Color(0xFF3730A3), Color(0xFFC7D2FE))
    ApplicationStatus.INTERVIEW -> Triple(Color(0xFFFEF3C7), Color(0xFF92400E), Color(0xFFFDE68A))
    ApplicationStatus.REJECTED -> Triple(Color(0xFFFEE2E2), Color(0xFF991B1B), Color(0xFFFECACA))
    ApplicationStatus.NEW -> Triple(ScoutColors.PaperBg, ScoutColors.InkMuted, ScoutColors.CardBorder)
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
