package cz.jobscout.app.ui.screens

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import cz.jobscout.app.data.model.SearchProfile
import cz.jobscout.app.domain.packs.DirectCompaniesPack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import cz.jobscout.app.data.model.JobSortOption
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.domain.ai.ActiveEngineResolution
import cz.jobscout.app.domain.ai.AiEngine
import cz.jobscout.app.domain.ai.AiProvenance
import cz.jobscout.app.domain.ai.HrJargonReport
import cz.jobscout.app.domain.ai.NaturalLanguageProfilePreview
import cz.jobscout.app.domain.ai.OnDeviceJobOrchestrator
import kotlinx.coroutines.launch
import cz.jobscout.app.ui.theme.AiBadgeColors
import cz.jobscout.app.domain.dedup.JobDeduplicator
import cz.jobscout.app.data.model.ProfileState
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
    onExplainJobWithAi: (suspend (JobListingEntity) -> HrJargonReport)? = null
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var onlyHomeOffice by remember { mutableStateOf(false) }
    var detailJob by remember { mutableStateOf<JobListingEntity?>(null) }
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

    detailJob?.let { selected ->
        JobDetailDialog(
            job = selected,
            onDismiss = { detailJob = null },
            onOpenUrl = { url, title ->
                onOpenJob(selected.id)
                context.startActivity(
                    PortalWebViewActivity.createIntent(context = context, url = url, title = title)
                )
            },
            onToggleFavorite = { onToggleFavorite(selected.id) },
            onHide = {
                onHideJob(selected.id)
                detailJob = null
            },
            activeAiResolution = activeAiResolution,
            onExplainJobWithAi = onExplainJobWithAi
        )
    }

    val filtered = remember(jobs, query, onlyHomeOffice) {
        val q = query.trim().lowercase()
        jobs.filter { job ->
            if (onlyHomeOffice && !job.hasHomeOffice) return@filter false
            if (q.isEmpty()) return@filter true
            (job.title + " " + job.company + " " + job.location + " " + job.salaryText)
                .lowercase()
                .contains(q)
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
                    Text(
                        text = "${filtered.size} vyhovujících nabídek",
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
                    onDisableSource = onDisableSource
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
                    placeholder = { Text("Hledat pozici, firmu nebo město...") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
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
                        context.startActivity(
                            PortalWebViewActivity.createIntent(
                                context = context,
                                url = job.url,
                                title = job.title
                            )
                        )
                    },
                    onOpenDetail = { detailJob = job },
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
    onOpenDetail: () -> Unit,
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
                TextButton(onClick = onOpenDetail, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                    Text(if (mergedSources.size > 1) "Detail (" + mergedSources.size + " zdroje)" else "Detail", color = ScoutColors.ForestPrimary)
                }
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

@Composable
private fun JobDetailDialog(
    job: JobListingEntity,
    onDismiss: () -> Unit,
    onOpenUrl: (url: String, title: String) -> Unit,
    onToggleFavorite: () -> Unit,
    onHide: () -> Unit,
    activeAiResolution: ActiveEngineResolution = ActiveEngineResolution(AiEngine.RULES, "", false, ""),
    onExplainJobWithAi: (suspend (JobListingEntity) -> HrJargonReport)? = null
) {
    val sources = remember(job.mergedSourcesJson, job.portalId, job.url) {
        val parsed = JobDeduplicator.parseMergedSources(job.mergedSourcesJson)
        if (parsed.isNotEmpty()) parsed
        else listOf(
            cz.jobscout.app.domain.dedup.MergedSource(
                sourceId = job.portalId,
                sourceName = JobDeduplicator.sourceDisplayName(job.portalId),
                url = job.url,
                postedAt = job.fetchedAt,
                salaryText = job.salaryText,
                directEmployer = job.isDirectEmployer
            )
        )
    }
    val scope = rememberCoroutineScope()
    var jargon by remember(job.id, job.snippet, job.salaryText) {
        mutableStateOf(OnDeviceJobOrchestrator.evaluateHrJargon(job))
    }
    var isExplainingWithAi by remember(job.id) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(job.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    job.company.ifBlank { "Zaměstnavatel neuveden" } +
                        (if (job.location.isNotBlank()) " · " + job.location else ""),
                    style = MaterialTheme.typography.bodyMedium
                )
                AiProvenance.jobCardBadge(job)?.let { badge ->
                    Text(
                        badge.removePrefix("✦ ").let { "✦ AI model pomohl s touto nabídkou: $it" },
                        style = MaterialTheme.typography.labelMedium,
                        color = AiBadgeColors.Ink
                    )
                }
                if (job.matchScore > 0) {
                    Text(
                        "Hodnocení shody: " + job.matchScore + " %",
                        style = MaterialTheme.typography.titleMedium,
                        color = ScoutColors.ForestPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (job.scoreReasons.isNotBlank()) {
                    Text(
                        job.scoreReasons.split("|").filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = ScoutColors.InkMuted
                    )
                }
                if (job.snippet.isNotBlank()) {
                    Text(job.snippet.take(260), style = MaterialTheme.typography.bodySmall)
                }

                HorizontalDivider(color = ScoutColors.CardBorder)
                Text("Nalezené zdroje (" + sources.size + ")", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                sources.forEach { src ->
                    TextButton(
                        onClick = { onOpenUrl(src.url, job.title) },
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        Text(
                            src.sourceName +
                                (if (src.directEmployer) " (přímo od firmy)" else "") +
                                (if (src.salaryText.isNotBlank()) " · " + src.salaryText else ""),
                            color = ScoutColors.ForestPrimary
                        )
                    }
                }

                val showChargingPausedNote = !activeAiResolution.ready &&
                    activeAiResolution.statusNoteCz.contains("nabíjení", ignoreCase = true)
                if (jargon.summaryCz.isNotBlank() || jargon.translations.isNotEmpty() || jargon.unclearCriteriaNotes.isNotEmpty() || jargon.statusNoteCz.isNotBlank() || (activeAiResolution.ready && onExplainJobWithAi != null) || showChargingPausedNote) {
                    HorizontalDivider(color = ScoutColors.CardBorder)
                    Text("Shrnutí a překladač HR žargonu", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    Text(
                        AiProvenance.outputProvenanceLine(jargon.engine, jargon.modelId),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (jargon.engine.isModel) AiBadgeColors.Ink else ScoutColors.InkMuted
                    )
                    if (jargon.summaryCz.isNotBlank()) {
                        Text(jargon.summaryCz, style = MaterialTheme.typography.bodySmall)
                    }
                    jargon.translations.forEach { tr ->
                        Text("• " + tr.phrase + ": " + tr.plainCzechMeaning, style = MaterialTheme.typography.bodySmall)
                    }
                    jargon.unclearCriteriaNotes.forEach { note ->
                        Text("• " + note, style = MaterialTheme.typography.bodySmall, color = ScoutColors.InkMuted)
                    }
                    if (activeAiResolution.ready && onExplainJobWithAi != null && !jargon.engine.isModel) {
                        OutlinedButton(
                            onClick = {
                                if (isExplainingWithAi) return@OutlinedButton
                                isExplainingWithAi = true
                                scope.launch {
                                    try {
                                        jargon = onExplainJobWithAi(job)
                                    } catch (t: Throwable) {
                                        jargon = jargon.copy(
                                            statusNoteCz = "AI vysvětlení selhalo: " + (t.message?.take(120) ?: "neznámá chyba")
                                        )
                                    } finally {
                                        isExplainingWithAi = false
                                    }
                                }
                            },
                            enabled = !isExplainingWithAi
                        ) {
                            if (isExplainingWithAi) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(6.dp))
                                Text("Zpracovávám pomocí " + activeAiResolution.engine.shortLabel + "...")
                            } else {
                                Text("✦ Vysvětlit pomocí " + activeAiResolution.engine.shortLabel, color = AiBadgeColors.Ink)
                            }
                        }
                    } else if (showChargingPausedNote && !jargon.engine.isModel && jargon.statusNoteCz.isBlank()) {
                        Text(
                            activeAiResolution.statusNoteCz,
                            style = MaterialTheme.typography.bodySmall,
                            color = ScoutColors.InkMuted
                        )
                    }
                    if (jargon.statusNoteCz.isNotBlank()) {
                        Text(
                            jargon.statusNoteCz,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF9A3412)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onOpenUrl(job.url, job.title) },
                colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.ForestPrimary)
            ) {
                Text("Otevřít inzerát")
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onToggleFavorite) {
                    Text(if (job.isFavorite) "Odebrat z oblíbených" else "Oblíbené")
                }
                TextButton(onClick = onHide) {
                    Text("Skrýt", color = ScoutColors.InkMuted)
                }
                TextButton(onClick = onDismiss) {
                    Text("Zavřít", color = ScoutColors.InkMuted)
                }
            }
        }
    )
}
