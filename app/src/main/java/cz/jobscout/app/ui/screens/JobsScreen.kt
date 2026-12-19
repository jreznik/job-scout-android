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
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.OutlinedButton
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
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.SearchProfile
import cz.jobscout.app.domain.packs.DirectCompaniesPack
import cz.jobscout.app.data.model.JobSortOption
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.domain.ai.ActiveEngineResolution
import cz.jobscout.app.domain.ai.AiEngine
import cz.jobscout.app.domain.ai.AiProvenance
import cz.jobscout.app.domain.ai.HrJargonReport
import cz.jobscout.app.domain.ai.LocalAiDiagnostics
import cz.jobscout.app.domain.ai.NaturalLanguageProfilePreview
import cz.jobscout.app.ui.theme.AiBadgeColors
import cz.jobscout.app.domain.dedup.JobDeduplicator
import cz.jobscout.app.data.model.ProfileState
import cz.jobscout.app.data.model.ApplicationStatus
import cz.jobscout.app.domain.filter.JobSearchEngine
import cz.jobscout.app.ui.ExternalBrowserHelper
import cz.jobscout.app.ui.PortalWebViewActivity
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
    // null = closed; Pair(true, profile) = editing existing; Pair(true, null) = creating new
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
                    val countText = if (query.isNotBlank() || onlyHomeOffice || onlyFreshToday) {
                        "Nalezeno ${filtered.size} z ${jobs.size} nabídek"
                    } else {
                        "${filtered.size} vyhovujících nabídek"
                    }
                    Text(
                        text = countText,
                        style = MaterialTheme.typography.bodyMedium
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
                        Text("Kontroluji...")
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
                    placeholder = { Text("Hledat v inzerátech (pozice, firma, popis, mzda)...") },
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
                            "Přihlaste se v záložce Portály na své účty (např. Jobs.cz a Prace.cz) a klepněte nahoře na Zkontrolovat. Filtry si můžete kdykoli upravit v Nastavení.",
                            style = MaterialTheme.typography.bodyMedium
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
                    onHide = { onHideJob(job.id) },
                    onBlacklist = { if (job.company.isNotBlank()) onBlacklistCompany(job.company) }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JobCard(
    job: JobListingEntity,
    onOpen: () -> Unit,
    onToggleFavorite: () -> Unit,
    onHide: () -> Unit,
    onBlacklist: () -> Unit
) {
    val mergedSources = remember(job.mergedSourcesJson, job.portalId, job.url) {
        JobDeduplicator.parseMergedSources(job.mergedSourcesJson)
    }
    val aiBadge = remember(job.aiModelUsed, job.aiContributions) { AiProvenance.jobCardBadge(job) }
    val relevanceReasons = remember(job.scoreReasons, job.hasHomeOffice, job.isDirectEmployer, job.salaryMin, job.location) {
        val parsed = job.scoreReasons.split("|").map { it.trim() }.filter { it.isNotEmpty() }.take(4)
        if (parsed.isNotEmpty()) parsed else buildList {
            if (job.location.isNotBlank()) add(job.location)
            if (job.hasHomeOffice) add("Home office")
            if (job.salaryMin != null || job.salaryText.isNotBlank()) add("Uvedena mzda")
            if (job.isDirectEmployer) add("Přímý zaměstnavatel")
            if (isEmpty()) add("Shoda s profilem")
        }.take(4)
    }
    val portalName = PortalId.fromId(job.portalId)?.displayName ?: JobDeduplicator.sourceDisplayName(job.portalId)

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
                    Text(
                        text = buildString {
                            append(job.company.ifBlank { "Zaměstnavatel neuveden" })
                            if (job.location.isNotBlank()) append(" · ${job.location}")
                        },
                        style = MaterialTheme.typography.bodyMedium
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

            Spacer(Modifier.height(10.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (job.hasHomeOffice) {
                    BenefitBadge(
                        text = "Home office",
                        bg = ScoutColors.ForestLight,
                        ink = ScoutColors.ForestDark,
                        border = Color(0xFFC7E6D8)
                    )
                }
                val salaryLabel = job.salaryText.ifBlank {
                    job.salaryMin?.let { min ->
                        if (job.salaryMax != null && job.salaryMax != min) "$min – ${job.salaryMax} Kč"
                        else "$min Kč"
                    }.orEmpty()
                }
                if (salaryLabel.isNotBlank()) {
                    BenefitBadge(
                        text = salaryLabel,
                        bg = ScoutColors.SalaryBg,
                        ink = ScoutColors.SalaryInk,
                        border = ScoutColors.SalaryBorder
                    )
                }
                if (job.matchScore > 0) {
                    BenefitBadge(
                        text = job.matchScore.toString() + " % shoda",
                        bg = ScoutColors.ForestLight,
                        ink = ScoutColors.ForestDark,
                        border = Color(0xFFC7E6D8)
                    )
                }
                val appStatus = ApplicationStatus.fromId(job.applicationStatus)
                if (appStatus != ApplicationStatus.NEW) {
                    BenefitBadge(
                        text = appStatus.labelCz,
                        bg = Color(0xFFEEF2FF),
                        ink = Color(0xFF3730A3),
                        border = Color(0xFFC7D2FE)
                    )
                }
                if (job.contractType.isNotBlank()) {
                    BenefitBadge(
                        text = job.contractType,
                        bg = ScoutColors.PaperBg,
                        ink = ScoutColors.InkPrimary,
                        border = ScoutColors.CardBorder
                    )
                }
                if (job.isDirectEmployer) {
                    BenefitBadge(
                        text = "Přímo od firmy",
                        bg = ScoutColors.ForestLight,
                        ink = ScoutColors.ForestDark,
                        border = Color(0xFFC7E6D8)
                    )
                }
                if (mergedSources.size > 1) {
                    mergedSources.take(2).forEach { src ->
                        BenefitBadge(
                            text = src.sourceName,
                            bg = ScoutColors.PaperBg,
                            ink = ScoutColors.InkMuted,
                            border = ScoutColors.CardBorder
                        )
                    }
                    if (mergedSources.size > 2) {
                        BenefitBadge(
                            text = "+" + (mergedSources.size - 2),
                            bg = ScoutColors.PaperBg,
                            ink = ScoutColors.ForestPrimary,
                            border = ScoutColors.CardBorder
                        )
                    }
                } else {
                    BenefitBadge(
                        text = portalName,
                        bg = ScoutColors.PaperBg,
                        ink = ScoutColors.InkMuted,
                        border = ScoutColors.CardBorder
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // Prominent first-glance "Proč je relevantní" highlight strip
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = ScoutColors.ForestLight,
                border = BorderStroke(1.dp, Color(0xFFC7E6D8)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Proč je relevantní",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = ScoutColors.ForestDark
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        relevanceReasons.forEach { reason ->
                            BenefitBadge(
                                text = reason,
                                bg = ScoutColors.CardSurface,
                                ink = ScoutColors.ForestDark,
                                border = Color(0xFFB3DCC9)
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
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onHide, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                    Icon(Icons.Outlined.VisibilityOff, contentDescription = null, modifier = Modifier.size(16.dp), tint = ScoutColors.InkMuted)
                    Spacer(Modifier.width(4.dp))
                    Text("Skrýt", color = ScoutColors.InkMuted)
                }
                if (job.company.isNotBlank()) {
                    TextButton(onClick = onBlacklist, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                        Icon(Icons.Outlined.Block, contentDescription = null, modifier = Modifier.size(16.dp), tint = ScoutColors.InkMuted)
                        Spacer(Modifier.width(4.dp))
                        Text("Blokovat firmu", color = ScoutColors.InkMuted)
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
