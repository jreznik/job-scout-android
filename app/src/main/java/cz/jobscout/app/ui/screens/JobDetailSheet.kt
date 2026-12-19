package cz.jobscout.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.domain.process.ProcessItem
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.domain.ai.ActiveEngineResolution
import cz.jobscout.app.domain.ai.AiEngine
import cz.jobscout.app.domain.ai.AiProvenance
import cz.jobscout.app.domain.ai.HrJargonReport
import cz.jobscout.app.domain.ai.LocalAiDiagnostics
import cz.jobscout.app.domain.ai.OnDeviceJobOrchestrator
import cz.jobscout.app.domain.dedup.JobDeduplicator
import cz.jobscout.app.domain.dedup.MergedSource
import cz.jobscout.app.domain.fetcher.JobDescriptionFormatter
import cz.jobscout.app.domain.filter.JobSearchEngine
import cz.jobscout.app.domain.filter.SalaryParser
import cz.jobscout.app.ui.theme.AiBadgeColors
import cz.jobscout.app.ui.theme.ScoutColors
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun JobDetailSheet(
    job: JobListingEntity,
    onDismiss: () -> Unit,
    onOpenInApp: (url: String, title: String) -> Unit,
    onOpenInChrome: (url: String) -> Unit,
    onShare: () -> Unit,
    onToggleFavorite: () -> Unit,
    onHide: () -> Unit,
    onBlacklistCompany: (String) -> Unit,
    processItem: ProcessItem? = null,
    onOpenProcessDetail: (() -> Unit)? = null,
    onFetchFullDescription: (suspend (JobListingEntity, Boolean) -> JobListingEntity)? = null,
    activeAiResolution: ActiveEngineResolution = ActiveEngineResolution(AiEngine.RULES, "", false, ""),
    onExplainJobWithAi: (suspend (JobListingEntity) -> HrJargonReport)? = null,
    localAiDiagnostics: LocalAiDiagnostics = LocalAiDiagnostics(),
    onResetLocalGemmaCrashGuard: () -> Unit = {}
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    var currentJob by remember(job.id, job.fullDescription, job.applicationStatus, job.isFavorite, job.contractType) {
        mutableStateOf(job)
    }
    var isLoadingFullDesc by remember(job.id) { mutableStateOf(false) }
    var fullDescTried by remember(job.id) { mutableStateOf(job.fullDescription.isNotBlank()) }
    var expandFullDesc by remember(job.id) { mutableStateOf(false) }
    var expandMatchSources by remember(job.id) { mutableStateOf(false) }

    var jargon by remember(job.id, currentJob.fullDescription, currentJob.snippet, currentJob.salaryText) {
        mutableStateOf(OnDeviceJobOrchestrator.evaluateHrJargon(currentJob))
    }
    var isExplainingWithAi by remember(job.id) { mutableStateOf(false) }

    LaunchedEffect(job.id) {
        if (onFetchFullDescription != null && currentJob.fullDescription.isBlank()) {
            isLoadingFullDesc = true
            try {
                currentJob = onFetchFullDescription(currentJob, false)
            } catch (_: Throwable) {
                // Keep snippet fallback cleanly
            } finally {
                isLoadingFullDesc = false
                fullDescTried = true
            }
        }
    }

    val sources = remember(currentJob.mergedSourcesJson, currentJob.portalId, currentJob.url) {
        val parsed = JobDeduplicator.parseMergedSources(currentJob.mergedSourcesJson)
        if (parsed.isNotEmpty()) parsed
        else listOf(
            MergedSource(
                sourceId = currentJob.portalId,
                sourceName = JobDeduplicator.sourceDisplayName(currentJob.portalId),
                url = currentJob.url,
                postedAt = currentJob.fetchedAt,
                salaryText = currentJob.salaryText,
                directEmployer = currentJob.isDirectEmployer
            )
        )
    }

    val formattedSalary = remember(currentJob.salaryMin, currentJob.salaryMax, currentJob.salaryText) {
        SalaryParser.formatDisplay(currentJob.salaryMin, currentJob.salaryMax, currentJob.salaryText)
    }
    val detectedContract = remember(currentJob.contractType, currentJob.fullDescription, currentJob.snippet) {
        currentJob.contractType.ifBlank {
            JobSearchEngine.detectContractType(currentJob.fullDescription.ifBlank { currentJob.snippet })
        }
    }
    val isFresh = remember(currentJob.fetchedAt, currentJob.publishedText) {
        JobSearchEngine.isFreshToday(currentJob)
    }
    val scoreReasons = remember(currentJob.scoreReasons) {
        currentJob.scoreReasons
            .split("|")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { if (it.equals("Přímý zaměstnavatel", ignoreCase = true)) "Přímo od firmy" else it }
            .distinct()
    }
    val fetchedLabel = remember(currentJob.fetchedAt, currentJob.publishedText) {
        formatCzechTimestamp(currentJob.fetchedAt, currentJob.publishedText)
    }
    val portalDisplayName = PortalId.fromId(currentJob.portalId)?.displayName
        ?: JobDeduplicator.sourceDisplayName(currentJob.portalId)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ScoutColors.CardSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
        ) {
            // 1. Header: Title + company/location + metadata + Share & Favorite
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = currentJob.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = ScoutColors.InkPrimary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = currentJob.company.ifBlank { "Zaměstnavatel neuveden" } +
                            (if (currentJob.location.isNotBlank()) " · " + currentJob.location else ""),
                        style = MaterialTheme.typography.bodyMedium,
                        color = ScoutColors.InkMuted
                    )
                    Text(
                        text = listOfNotNull(
                            portalDisplayName,
                            fetchedLabel,
                            if (currentJob.isDirectEmployer) "Přímo od firmy" else null
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium,
                        color = ScoutColors.InkMuted
                    )
                }
                IconButton(onClick = onShare) {
                    Icon(
                        imageVector = Icons.Outlined.Share,
                        contentDescription = "Sdílet inzerát",
                        tint = ScoutColors.InkMuted
                    )
                }
                IconButton(onClick = onToggleFavorite) {
                    val inProcess = processItem != null || currentJob.isFavorite
                    Icon(
                        imageVector = if (inProcess) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = if (inProcess) "V procesu" else "Zajímá mě",
                        tint = if (inProcess) ScoutColors.ForestPrimary else ScoutColors.InkMuted
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = ScoutColors.CardBorder)

            // Scrollable body
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(top = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 2. Salary & key tags
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (formattedSalary.isNotBlank()) {
                        BenefitBadge(
                            text = formattedSalary,
                            bg = ScoutColors.SalaryBg,
                            ink = ScoutColors.SalaryInk,
                            border = ScoutColors.SalaryBorder
                        )
                    }
                    if (currentJob.hasHomeOffice) {
                        BenefitBadge(
                            text = "Home office",
                            bg = ScoutColors.ForestLight,
                            ink = ScoutColors.ForestDark,
                            border = ScoutColors.ForestBorder
                        )
                    }
                    if (isFresh) {
                        BenefitBadge(
                            text = "Nové dnes",
                            bg = ScoutColors.FreshBg,
                            ink = ScoutColors.FreshInk,
                            border = ScoutColors.FreshBorder
                        )
                    }
                    if (detectedContract.isNotBlank()) {
                        BenefitBadge(
                            text = detectedContract,
                            bg = ScoutColors.PaperBg,
                            ink = ScoutColors.InkPrimary,
                            border = ScoutColors.CardBorder
                        )
                    }
                    if (currentJob.matchScore > 0) {
                        BenefitBadge(
                            text = "Shoda " + currentJob.matchScore + " %",
                            bg = ScoutColors.ForestLight,
                            ink = ScoutColors.ForestDark,
                            border = ScoutColors.ForestBorder
                        )
                    }
                }

                // 3. Process link (replaces overlapping status selector)
                if (processItem != null && onOpenProcessDetail != null) {
                    val stageColors = ScoutColors.stageColors(processItem.stage)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = stageColors.bg,
                        border = BorderStroke(1.dp, stageColors.border),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenProcessDetail() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "V procesu: " + processItem.stageDisplayLabelCz,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = stageColors.ink
                            )
                            Text(
                                text = "Otevřít správu →",
                                style = MaterialTheme.typography.labelMedium,
                                color = stageColors.ink
                            )
                        }
                    }
                }

                // 4. Shrnutí od AI (transparent AI button + model name in subtle secondary text)
                val showChargingPausedNote = !activeAiResolution.ready &&
                    activeAiResolution.statusNoteCz.contains("nabíjení", ignoreCase = true)
                val showLocalCrashNote = localAiDiagnostics.breakerTripped && jargon.statusNoteCz.isBlank()
                val showDebugPanel = jargon.statusNoteCz.isNotBlank() ||
                    localAiDiagnostics.breakerTripped ||
                    localAiDiagnostics.lastError.isNotBlank() ||
                    activeAiResolution.statusNoteCz.contains("pozastaven", ignoreCase = true)
                if (jargon.summaryCz.isNotBlank() || jargon.translations.isNotEmpty() || jargon.unclearCriteriaNotes.isNotEmpty() || jargon.statusNoteCz.isNotBlank() || (activeAiResolution.ready && onExplainJobWithAi != null) || showChargingPausedNote || showLocalCrashNote) {
                    HorizontalDivider(color = ScoutColors.CardBorder)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Shrnutí od AI",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = ScoutColors.InkPrimary
                        )
                        if (jargon.engine.isModel || jargon.summaryCz.isNotBlank() || jargon.translations.isNotEmpty()) {
                            Text(
                                text = AiProvenance.outputProvenanceLine(jargon.engine, jargon.modelId),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (jargon.engine.isModel) AiBadgeColors.Ink else ScoutColors.InkMuted
                            )
                        }
                        if (jargon.summaryCz.isNotBlank()) {
                            Text(jargon.summaryCz, style = MaterialTheme.typography.bodyMedium, color = ScoutColors.InkPrimary)
                        }
                        if (jargon.translations.isNotEmpty()) {
                            Spacer(Modifier.height(2.dp))
                            Text("Co tím myslí", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = ScoutColors.InkMuted)
                            jargon.translations.forEach { tr ->
                                Column(modifier = Modifier.padding(start = 4.dp, bottom = 2.dp)) {
                                    Text("„" + tr.phrase + "“", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = ScoutColors.InkPrimary)
                                    Text("→ " + tr.plainCzechMeaning, style = MaterialTheme.typography.bodySmall, color = ScoutColors.InkPrimary)
                                }
                            }
                        }
                        if (jargon.unclearCriteriaNotes.isNotEmpty()) {
                            Spacer(Modifier.height(2.dp))
                            Text("Na co se zeptat", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = ScoutColors.InkMuted)
                            jargon.unclearCriteriaNotes.forEach { note ->
                                Text("• " + note, style = MaterialTheme.typography.bodySmall, color = ScoutColors.InkPrimary, modifier = Modifier.padding(start = 4.dp))
                            }
                        }
                        if (activeAiResolution.ready && onExplainJobWithAi != null && !jargon.engine.isModel) {
                            OutlinedButton(
                                onClick = {
                                    if (isExplainingWithAi) return@OutlinedButton
                                    isExplainingWithAi = true
                                    scope.launch {
                                        try {
                                            jargon = onExplainJobWithAi(currentJob)
                                        } catch (t: Throwable) {
                                            jargon = jargon.copy(
                                                statusNoteCz = "AI shrnutí selhalo: " + (t.message?.take(120) ?: "neznámá chyba")
                                            )
                                        } finally {
                                            isExplainingWithAi = false
                                        }
                                    }
                                },
                                enabled = !isExplainingWithAi,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, AiBadgeColors.Border)
                            ) {
                                if (isExplainingWithAi) {
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Shrnuji pomocí AI… (může trvat ~30 s)")
                                } else {
                                    Text("✦ Shrnout pomocí AI", color = AiBadgeColors.Ink, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            Text(
                                text = "Model: " + activeAiResolution.engine.shortLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = ScoutColors.InkMuted
                            )
                        } else if (showChargingPausedNote && !jargon.engine.isModel && jargon.statusNoteCz.isBlank()) {
                            Text(
                                activeAiResolution.statusNoteCz,
                                style = MaterialTheme.typography.bodySmall,
                                color = ScoutColors.InkMuted
                            )
                        }
                        val effectiveErrorNote = jargon.statusNoteCz.ifBlank {
                            if (showLocalCrashNote) localAiDiagnostics.trippedReasonCz else ""
                        }
                        if (effectiveErrorNote.isNotBlank()) {
                            Text(
                                effectiveErrorNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = ScoutColors.WarnInk
                            )
                        }
                        if (showDebugPanel) {
                            LocalAiDebugPanel(
                                diagnostics = localAiDiagnostics,
                                onResetAndRetry = {
                                    onResetLocalGemmaCrashGuard()
                                    if (onExplainJobWithAi != null && !isExplainingWithAi) {
                                        isExplainingWithAi = true
                                        scope.launch {
                                            try {
                                                jargon = onExplainJobWithAi(currentJob)
                                            } catch (t: Throwable) {
                                                jargon = jargon.copy(
                                                    statusNoteCz = "AI shrnutí selhalo: " + (t.message?.take(120) ?: "neznámá chyba")
                                                )
                                            } finally {
                                                isExplainingWithAi = false
                                            }
                                        }
                                    }
                                }
                            )
                        }
                    }
                }

                // 5. Full job description
                HorizontalDivider(color = ScoutColors.CardBorder)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (currentJob.fullDescription.isNotBlank()) "Popis pozice" else "Náhled inzerátu",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = ScoutColors.InkPrimary
                        )
                        if (isLoadingFullDesc) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(6.dp))
                                Text("Načítám…", style = MaterialTheme.typography.labelSmall, color = ScoutColors.InkMuted)
                            }
                        } else if (onFetchFullDescription != null) {
                            TextButton(
                                onClick = {
                                    isLoadingFullDesc = true
                                    scope.launch {
                                        try {
                                            currentJob = onFetchFullDescription(currentJob, true)
                                        } finally {
                                            isLoadingFullDesc = false
                                            fullDescTried = true
                                        }
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(15.dp), tint = ScoutColors.ForestPrimary)
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    if (currentJob.fullDescription.isNotBlank()) "Obnovit text" else "Načíst celý popis",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ScoutColors.ForestPrimary
                                )
                            }
                        }
                    }

                    val bodyText = remember(currentJob.fullDescription, currentJob.snippet) {
                        JobDescriptionFormatter.format(currentJob.fullDescription.ifBlank { currentJob.snippet })
                    }
                    if (bodyText.isNotBlank()) {
                        val isLong = bodyText.length > 650
                        val shownText = if (expandFullDesc || !isLong) bodyText else JobDescriptionFormatter.truncateAtWordBoundary(bodyText, 650)
                        Text(
                            text = shownText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = ScoutColors.InkPrimary
                        )
                        if (isLong) {
                            TextButton(
                                onClick = { expandFullDesc = !expandFullDesc },
                                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    if (expandFullDesc) "Zobrazit méně" else "Zobrazit celý text (" + bodyText.length + " znaků)",
                                    color = ScoutColors.ForestPrimary
                                )
                            }
                        }
                    } else if (fullDescTried && !isLoadingFullDesc) {
                        Text(
                            text = "Plný text se nepodařilo načíst přímo (portál pravděpodobně vyžaduje prohlížeč). Otevři inzerát níže v aplikaci nebo v Chrome.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ScoutColors.InkMuted
                        )
                    }
                }

                // 6. Collapsible match & sources breakdown
                HorizontalDivider(color = ScoutColors.CardBorder)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { expandMatchSources = !expandMatchSources }
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Shoda a zdroje (${sources.size})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = ScoutColors.InkPrimary
                        )
                        Icon(
                            imageVector = if (expandMatchSources) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = if (expandMatchSources) "Sbalit" else "Rozbalit",
                            tint = ScoutColors.InkMuted
                        )
                    }

                    if (expandMatchSources) {
                        if (scoreReasons.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                scoreReasons.forEach { reason ->
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = ScoutColors.PaperBg,
                                        border = BorderStroke(1.dp, ScoutColors.CardBorder)
                                    ) {
                                        Text(
                                            text = reason,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = ScoutColors.InkMuted,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                        sources.forEach { src ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(
                                    onClick = { onOpenInApp(src.url, currentJob.title) },
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = src.sourceName +
                                            (if (src.directEmployer) " (přímo od firmy)" else "") +
                                            (if (src.salaryText.isNotBlank()) " · " + src.salaryText else ""),
                                        color = ScoutColors.ForestPrimary
                                    )
                                }
                                IconButton(
                                    onClick = { onOpenInChrome(src.url) },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                        contentDescription = "Otevřít zdroj v Chrome",
                                        modifier = Modifier.size(18.dp),
                                        tint = ScoutColors.InkMuted
                                    )
                                }
                            }
                        }
                    }
                }

                // 7. Secondary actions (Hide / Blacklist company)
                HorizontalDivider(color = ScoutColors.CardBorder)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onHide,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, ScoutColors.CardBorder),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("✕ Nezajímá", color = ScoutColors.InkMuted)
                    }
                    if (processItem == null) {
                        OutlinedButton(
                            onClick = onToggleFavorite,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, ScoutColors.ForestPrimary),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text("♥ Zajímá mě", color = ScoutColors.ForestPrimary)
                        }
                    }
                    if (currentJob.company.isNotBlank()) {
                        TextButton(onClick = { onBlacklistCompany(currentJob.company) }) {
                            Icon(Icons.Outlined.Block, contentDescription = null, modifier = Modifier.size(16.dp), tint = ScoutColors.InkMuted)
                            Spacer(Modifier.width(4.dp))
                            Text("Blokovat firmu", color = ScoutColors.InkMuted)
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))
            }

            // 8. Sticky bottom primary CTA
            HorizontalDivider(color = ScoutColors.CardBorder)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { onOpenInApp(currentJob.url, currentJob.title) },
                    colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.ForestPrimary),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1.25f)
                ) {
                    Icon(Icons.Outlined.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Otevřít na $portalDisplayName", maxLines = 1)
                }
                OutlinedButton(
                    onClick = { onOpenInChrome(currentJob.url) },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, ScoutColors.ForestPrimary),
                    modifier = Modifier.weight(0.9f)
                ) {
                    Icon(
                        Icons.AutoMirrored.Outlined.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = ScoutColors.ForestPrimary
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("V Chrome", color = ScoutColors.ForestPrimary, maxLines = 1)
                }
            }
        }
    }
}

private fun formatCzechTimestamp(fetchedAt: Long, publishedText: String): String {
    if (publishedText.isNotBlank()) return publishedText.trim()
    if (fetchedAt <= 0L) return "Staženo nedávno"
    val diffHours = ((System.currentTimeMillis() - fetchedAt).coerceAtLeast(0L)) / 3_600_000L
    return when {
        diffHours < 1L -> "Staženo před chvílí"
        diffHours < 24L -> "Staženo před $diffHours h"
        else -> "Staženo " + SimpleDateFormat("d. M. yyyy", Locale("cs", "CZ")).format(Date(fetchedAt))
    }
}
