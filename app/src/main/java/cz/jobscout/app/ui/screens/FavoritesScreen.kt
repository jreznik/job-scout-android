package cz.jobscout.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.unit.dp
import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.model.ApplicationStatus
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.domain.ai.ActiveEngineResolution
import cz.jobscout.app.domain.ai.AiEngine
import cz.jobscout.app.domain.ai.HrJargonReport
import cz.jobscout.app.domain.ai.LocalAiDiagnostics
import cz.jobscout.app.domain.filter.JobSearchEngine
import cz.jobscout.app.ui.ExternalBrowserHelper
import cz.jobscout.app.ui.PortalWebViewActivity
import cz.jobscout.app.ui.theme.ScoutColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FavoritesScreen(
    favorites: List<JobListingEntity>,
    onToggleFavorite: (String) -> Unit,
    onUpdateNote: (String, String) -> Unit,
    onHideJob: (String) -> Unit = {},
    onBlacklistCompany: (String) -> Unit = {},
    onUpdateApplicationStatus: (String, ApplicationStatus) -> Unit = { _, _ -> },
    onFetchFullDescription: (suspend (JobListingEntity, Boolean) -> JobListingEntity)? = null,
    activeAiResolution: ActiveEngineResolution = ActiveEngineResolution(AiEngine.RULES, "", false, ""),
    onExplainJobWithAi: (suspend (JobListingEntity) -> HrJargonReport)? = null,
    localAiDiagnostics: LocalAiDiagnostics = LocalAiDiagnostics(),
    onResetLocalGemmaCrashGuard: () -> Unit = {}
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var detailJobId by remember { mutableStateOf<String?>(null) }

    val detailJob = remember(favorites, detailJobId) {
        detailJobId?.let { id -> favorites.firstOrNull { it.id == id } }
    }

    detailJob?.let { selected ->
        JobDetailSheet(
            job = selected,
            onDismiss = { detailJobId = null },
            onOpenInApp = { url, title ->
                context.startActivity(
                    PortalWebViewActivity.createIntent(context = context, url = url, title = title)
                )
            },
            onOpenInChrome = { url -> ExternalBrowserHelper.openInChrome(context, url) },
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

    val filtered = remember(favorites, query) {
        favorites.filter { JobSearchEngine.matchesQuery(it, query) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ScoutColors.PaperBg),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Oblíbené", style = MaterialTheme.typography.headlineMedium)
                Text(
                    text = if (query.isNotBlank()) {
                        "Nalezeno ${filtered.size} z ${favorites.size}"
                    } else {
                        formatSavedCount(favorites.size)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = ScoutColors.InkMuted
                )
                if (favorites.size > 1) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Hledat v oblíbených…") },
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
                        Text(
                            if (favorites.isEmpty()) "Zatím tu nemáš žádné oblíbené" else "Žádná oblíbená neodpovídá hledání",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            "Klepni na srdíčko u nabídky — uloží se sem i s poznámkou a stavem přihlášky.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = ScoutColors.InkMuted
                        )
                    }
                }
            }
        } else {
            items(filtered, key = { it.id }, contentType = { "favorite_card" }) { job ->
                val portalName = PortalId.fromId(job.portalId)?.displayName ?: job.portalId
                val appStatus = ApplicationStatus.fromId(job.applicationStatus)
                var noteDraft by remember(job.id, job.userNote) { mutableStateOf(job.userNote) }
                val noteDirty = noteDraft.trim() != job.userNote.trim()

                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = ScoutColors.CardSurface),
                    border = BorderStroke(1.dp, ScoutColors.CardBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { detailJobId = job.id }
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.Top) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(job.title, style = MaterialTheme.typography.titleLarge)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = listOfNotNull(
                                        job.company.ifBlank { null },
                                        job.location.ifBlank { null },
                                        portalName
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ScoutColors.InkMuted
                                )
                            }
                            IconButton(onClick = { onToggleFavorite(job.id) }) {
                                Icon(
                                    Icons.Filled.Favorite,
                                    contentDescription = "Odebrat z oblíbených",
                                    tint = Color(0xFFB45309)
                                )
                            }
                        }

                        if (job.hasHomeOffice || job.salaryText.isNotBlank() || appStatus != ApplicationStatus.NEW) {
                            Spacer(Modifier.height(8.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (appStatus != ApplicationStatus.NEW) {
                                    val colors = applicationStatusBadgeColors(appStatus)
                                    BenefitBadge(appStatus.labelCz, colors.first, colors.second, colors.third)
                                }
                                if (job.hasHomeOffice) {
                                    BenefitBadge("Home office", ScoutColors.ForestLight, ScoutColors.ForestDark, Color(0xFFC7E6D8))
                                }
                                if (job.salaryText.isNotBlank()) {
                                    BenefitBadge(job.salaryText, ScoutColors.SalaryBg, ScoutColors.SalaryInk, ScoutColors.SalaryBorder)
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = noteDraft,
                            onValueChange = { noteDraft = it },
                            label = { Text("Vlastní poznámka") },
                            placeholder = { Text("Např. posláno CV v pondělí, příjemný popis…") },
                            minLines = 2,
                            maxLines = 4,
                            shape = RoundedCornerShape(10.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = ScoutColors.ForestPrimary,
                                unfocusedBorderColor = ScoutColors.CardBorder
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (noteDirty) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(onClick = { onUpdateNote(job.id, noteDraft.trim()) }) {
                                    Text("Uložit poznámku", color = ScoutColors.ForestPrimary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatSavedCount(count: Int): String = when {
    count == 1 -> "1 uložená"
    count in 2..4 -> "$count uložené"
    else -> "$count uložených"
}
