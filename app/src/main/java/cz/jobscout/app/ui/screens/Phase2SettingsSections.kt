package cz.jobscout.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cz.jobscout.app.data.db.DataUsageEntity
import cz.jobscout.app.data.db.PendingParserFixEntity
import cz.jobscout.app.domain.ai.AiEngine
import cz.jobscout.app.domain.ai.AiProvenance
import cz.jobscout.app.domain.ai.AiUsageSummary
import cz.jobscout.app.ui.theme.AiBadgeColors
import cz.jobscout.app.domain.pipeline.ResilientParsingPipeline
import cz.jobscout.app.data.model.AiCoreStatus
import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.GemmaModelVariant
import cz.jobscout.app.data.model.NetworkDataMode
import cz.jobscout.app.domain.ai.InstalledModelInfo
import cz.jobscout.app.domain.ai.ModelDownloadProgress
import cz.jobscout.app.domain.ai.NaturalLanguageProfilePreview
import cz.jobscout.app.domain.ai.OnDeviceJobOrchestrator
import cz.jobscout.app.domain.ai.SelfHealingCoordinator
import cz.jobscout.app.domain.background.BackgroundHealthStatus
import cz.jobscout.app.domain.background.OemBackgroundGuide
import cz.jobscout.app.domain.network.DataUsageInterceptor
import cz.jobscout.app.ui.theme.ScoutColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileWeightedRulesCard(
    filterConfig: FilterConfig,
    onUpdateFilter: ((FilterConfig) -> FilterConfig) -> Unit,
    onCreateProfileFromNl: (name: String, config: FilterConfig) -> Unit
) {
    var mustInput by remember { mutableStateOf("") }
    var niceInput by remember { mutableStateOf("") }
    var dealInput by remember { mutableStateOf("") }
    var showNlDialog by remember { mutableStateOf(false) }

    if (showNlDialog) {
        NaturalLanguageProfileDialog(
            onDismiss = { showNlDialog = false },
            onSaveProfile = { name, cfg ->
                onCreateProfileFromNl(name, cfg)
                showNlDialog = false
            }
        )
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = ScoutColors.CardSurface),
        border = BorderStroke(1.dp, ScoutColors.CardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Pravidla hodnocení profilu", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Text(
                "Vážená pravidla pro výpočet shody 0–100 %: povinná (Musí platit), zvýhodněná (Výhoda) a vylučující (Vyloučit).",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(10.dp))

            OutlinedButton(
                onClick = { showNlDialog = true },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Popiš profil vlastními slovy (česky)", color = ScoutColors.ForestPrimary)
            }

            Spacer(Modifier.height(10.dp))
            RuleChipListEditor(
                label = "Musí platit (povinné)",
                placeholder = "např. SAP, Excel, účetnictví",
                input = mustInput,
                onInput = { mustInput = it },
                items = filterConfig.mustHaveKeywords,
                onAdd = { kw ->
                    onUpdateFilter { it.copy(mustHaveKeywords = (it.mustHaveKeywords + kw).distinct()) }
                    mustInput = ""
                },
                onRemove = { kw -> onUpdateFilter { it.copy(mustHaveKeywords = it.mustHaveKeywords - kw) } }
            )
            RuleChipListEditor(
                label = "Výhoda (zvyšuje hodnocení)",
                placeholder = "např. multisport, flexibilní, angličtina",
                input = niceInput,
                onInput = { niceInput = it },
                items = filterConfig.niceToHaveKeywords,
                onAdd = { kw ->
                    onUpdateFilter { it.copy(niceToHaveKeywords = (it.niceToHaveKeywords + kw).distinct()) }
                    niceInput = ""
                },
                onRemove = { kw -> onUpdateFilter { it.copy(niceToHaveKeywords = it.niceToHaveKeywords - kw) } }
            )
            RuleChipListEditor(
                label = "Vyloučit (Deal-breaker)",
                placeholder = "např. call centrum, směny, MLM",
                input = dealInput,
                onInput = { dealInput = it },
                items = filterConfig.dealBreakerKeywords,
                onAdd = { kw ->
                    onUpdateFilter { it.copy(dealBreakerKeywords = (it.dealBreakerKeywords + kw).distinct()) }
                    dealInput = ""
                },
                onRemove = { kw -> onUpdateFilter { it.copy(dealBreakerKeywords = it.dealBreakerKeywords - kw) } }
            )
        }
    }
}

@Composable
fun NaturalLanguageProfileDialog(
    onDismiss: () -> Unit,
    onSaveProfile: (name: String, config: FilterConfig) -> Unit
) {
    var prompt by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<NaturalLanguageProfilePreview?>(null) }
    var editableName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Popiš vlastními slovy") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Např.: „Hledám částečný úvazek v marketingu do 25 km od Plzně, home office, od 40 000 Kč, bez agentur“",
                    style = MaterialTheme.typography.bodySmall,
                    color = ScoutColors.InkMuted
                )
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    placeholder = { Text("Popište hledanou práci...") },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        val parsed = OnDeviceJobOrchestrator.parseNaturalLanguageProfile(prompt)
                        preview = parsed
                        editableName = parsed.suggestedName
                    },
                    enabled = prompt.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.ForestPrimary),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Vytvořit náhled profilu")
                }

                preview?.let { p ->
                    HorizontalDivider(color = ScoutColors.CardBorder)
                    Text("Náhled extrahovaného profilu", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = editableName,
                        onValueChange = { editableName = it },
                        label = { Text("Název profilu") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        if (p.usedOnDeviceLlm) AiProvenance.outputProvenanceLine(activeEngineForPreview()) else AiProvenance.outputProvenanceLine(AiEngine.RULES),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (p.usedOnDeviceLlm) AiBadgeColors.Ink else ScoutColors.InkMuted
                    )
                    p.extractedHighlights.forEach { hl ->
                        Text("• " + hl, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val p = preview ?: return@Button
                    onSaveProfile(editableName.trim().ifEmpty { p.suggestedName }, p.config)
                },
                enabled = preview != null,
                colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.ForestPrimary)
            ) {
                Text("Uložit profil")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Zrušit", color = ScoutColors.InkMuted)
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NetworkAndDataSavingCard(
    appSettings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit
) {
    var capInput by remember(appSettings.monthlyMobileCapMb) {
        mutableStateOf(if (appSettings.monthlyMobileCapMb > 0) appSettings.monthlyMobileCapMb.toString() else "")
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = ScoutColors.CardSurface),
        border = BorderStroke(1.dp, ScoutColors.CardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Připojení a šetření dat", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Text(
                "Určete, kdy smí aplikace stahovat portály, firemní stránky a AI model.",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(10.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                NetworkDataMode.entries.forEach { mode ->
                    val selected = appSettings.effectiveNetworkMode == mode
                    FilterChip(
                        selected = selected,
                        onClick = {
                            onUpdateSettings {
                                it.copy(
                                    networkDataMode = mode,
                                    wifiOnly = (mode == NetworkDataMode.WIFI_ONLY)
                                )
                            }
                        },
                        label = { Text(mode.labelCz) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ScoutColors.ForestLight,
                            selectedLabelColor = ScoutColors.ForestDark
                        )
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                appSettings.effectiveNetworkMode.descriptionCz,
                style = MaterialTheme.typography.bodySmall,
                color = ScoutColors.InkMuted
            )

            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = capInput,
                onValueChange = { raw ->
                    val digits = raw.filter { it.isDigit() }
                    capInput = digits
                    val mb = digits.toIntOrNull() ?: 0
                    onUpdateSettings { it.copy(monthlyMobileCapMb = mb.coerceIn(0, 100_000)) }
                },
                label = { Text("Měsíční limit mobilních dat (MB, prázdné = bez limitu)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Lokální AI jen při nabíjení", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Šetří baterii — spouští lokální Gemma 4 analýzu jen na nabíječce",
                        style = MaterialTheme.typography.bodySmall,
                        color = ScoutColors.InkMuted
                    )
                }
                Switch(
                    checked = appSettings.requireChargingForAi,
                    onCheckedChange = { checked -> onUpdateSettings { it.copy(requireChargingForAi = checked) } },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = ScoutColors.ForestPrimary
                    )
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DataUsageTelemetryCard(
    entries: List<DataUsageEntity>,
    onClearStats: () -> Unit
) {
    var selectedDays by remember { mutableIntStateOf(30) } // 7, 30, 0 (all)
    val todayEpoch = remember { DataUsageInterceptor.dayEpoch(System.currentTimeMillis()) }
    val sinceEpoch = if (selectedDays > 0) todayEpoch - selectedDays.toLong() else 0L
    val summary = remember(entries, sinceEpoch) {
        DataUsageInterceptor.summarize(entries, sinceEpoch)
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = ScoutColors.CardSurface),
        border = BorderStroke(1.dp, ScoutColors.CardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Spotřeba dat", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Text(
                "Přesný přehled přenesených dat a počtu požadavků podle zdroje a typu sítě.",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(10.dp))

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(7 to "7 dní", 30 to "30 dní", 0 to "Celkem").forEach { (days, label) ->
                    FilterChip(
                        selected = selectedDays == days,
                        onClick = { selectedDays = days },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ScoutColors.ForestLight,
                            selectedLabelColor = ScoutColors.ForestDark
                        )
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Text(
                "Wi-Fi: " + DataUsageInterceptor.formatBytes(summary.wifiBytes) +
                    "  ·  Mobilní data: " + DataUsageInterceptor.formatBytes(summary.mobileBytes),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "Požadavků: " + summary.totalRequests + "  ·  Ušetřeno přes HTTP 304: " + summary.total304Saved + "×",
                style = MaterialTheme.typography.bodySmall,
                color = ScoutColors.InkMuted
            )

            if (summary.bySource.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = ScoutColors.CardBorder)
                Spacer(Modifier.height(8.dp))
                summary.bySource.take(12).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            row.sourceName,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            DataUsageInterceptor.formatBytes(row.totalBytes) +
                                " (" + row.requestCount + " req" +
                                (if (row.notModified304Count > 0) ", " + row.notModified304Count + "× 304" else "") + ")",
                            style = MaterialTheme.typography.bodySmall,
                            color = ScoutColors.InkMuted
                        )
                    }
                }
            } else {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Zatím žádné zaznamenané požadavky v tomto období.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ScoutColors.InkMuted
                )
            }

            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = onClearStats,
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Vynulovat statistiky", color = ScoutColors.InkMuted)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GemmaAiAssistantCard(
    aiCoreStatus: AiCoreStatus,
    installedModel: InstalledModelInfo,
    downloadProgress: ModelDownloadProgress,
    appSettings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onStartDownload: (GemmaModelVariant) -> Unit,
    onPauseDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onDeleteModel: () -> Unit,
    aiUsage: AiUsageSummary = AiUsageSummary.EMPTY,
    activeEngine: AiEngine = AiEngine.RULES
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = ScoutColors.CardSurface),
        border = BorderStroke(1.dp, ScoutColors.CardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("AI asistent (Gemma 4 — 100 % v zařízení)", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Text(
                "Bez cloudu. Pokud telefon nemá nativní AICore, lze na vyžádání stáhnout lokální LiteRT-LM model (s navazováním přes HTTP Range).",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(10.dp))

            Text("Nativní AICore (ML Kit): " + aiCoreStatus.labelCz, style = MaterialTheme.typography.bodyMedium)
            Text(
                "Nainstalovaný model: " + installedModel.variant.displayName +
                    (if (installedModel.diskSizeBytes > 0L) " (" + DataUsageInterceptor.formatBytes(installedModel.diskSizeBytes) + ")" else ""),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "Runtime / režim: " + installedModel.backendLabel,
                style = MaterialTheme.typography.bodySmall,
                color = ScoutColors.InkMuted
            )

            Spacer(Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (activeEngine.isModel) AiBadgeColors.Bg else ScoutColors.PaperBg,
                border = BorderStroke(1.dp, if (activeEngine.isModel) AiBadgeColors.Border else ScoutColors.CardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        "Zpracování nabídek: " + AiProvenance.activeEngineLabel(activeEngine),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (activeEngine.isModel) AiBadgeColors.Ink else ScoutColors.ForestDark
                    )
                    if (!activeEngine.isModel && installedModel.variant != GemmaModelVariant.NONE) {
                        Text(
                            "Model je stažený, ale tato verze aplikace ho při kontrole zatím nespouští.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ScoutColors.InkMuted
                        )
                    }
                    if (aiUsage.assistedJobs > 0) {
                        Text(
                            "✦ AI pomohla u " + aiUsage.assistedJobs + " uložených nabídek (" + aiUsage.models.joinToString(", ") + ")",
                            style = MaterialTheme.typography.bodySmall,
                            color = AiBadgeColors.Ink
                        )
                        Text(
                            aiUsage.byContribution.entries.joinToString(" · ") { it.key.labelCz + ": " + it.value },
                            style = MaterialTheme.typography.bodySmall,
                            color = ScoutColors.InkMuted
                        )
                    } else {
                        Text(
                            "Zatím žádná uložená nabídka nebyla zpracována AI modelem.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ScoutColors.InkMuted
                        )
                    }
                }
            }

            if (downloadProgress.state == "RUNNING" || downloadProgress.state == "PAUSED") {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { downloadProgress.fraction },
                    modifier = Modifier.fillMaxWidth(),
                    color = ScoutColors.ForestPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    DataUsageInterceptor.formatBytes(downloadProgress.downloadedBytes) + " / " +
                        DataUsageInterceptor.formatBytes(downloadProgress.totalBytes) +
                        (if (downloadProgress.message.isNotBlank()) " · " + downloadProgress.message else ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = ScoutColors.InkMuted
                )
            }

            Spacer(Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (downloadProgress.state == "RUNNING") {
                    OutlinedButton(onClick = onPauseDownload) { Text("Pozastavit") }
                    OutlinedButton(onClick = onCancelDownload) { Text("Zrušit") }
                } else {
                    Button(
                        onClick = { onStartDownload(GemmaModelVariant.E2B) },
                        colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.ForestPrimary)
                    ) {
                        Text(if (installedModel.variant == GemmaModelVariant.E2B) "E2B nainstalován" else "Stáhnout E2B (2,58 GB)")
                    }
                    OutlinedButton(onClick = { onStartDownload(GemmaModelVariant.E4B) }) {
                        Text("Stáhnout E4B (3,66 GB)", color = ScoutColors.ForestPrimary)
                    }
                }
                if (installedModel.variant != GemmaModelVariant.NONE || installedModel.partFileBytes > 0L) {
                    OutlinedButton(onClick = onDeleteModel) {
                        Text("Smazat model", color = Color(0xFFB3261E))
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Povolit stažení modelu přes mobilní data", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Výchozí je jen Wi-Fi (velikost 2,5–3,6 GB)",
                        style = MaterialTheme.typography.bodySmall,
                        color = ScoutColors.InkMuted
                    )
                }
                Switch(
                    checked = appSettings.allowModelDownloadOnMobile,
                    onCheckedChange = { checked -> onUpdateSettings { it.copy(allowModelDownloadOnMobile = checked) } },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = ScoutColors.ForestPrimary
                    )
                )
            }
        }
    }
}

@Composable
fun PendingParserFixesCard(
    fixes: List<PendingParserFixEntity>,
    onApprove: (String) -> Unit,
    onReject: (String) -> Unit
) {
    if (fixes.isEmpty()) return
    val context = LocalContext.current
    var exportedId by remember { mutableStateOf<String?>(null) }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = ScoutColors.CardSurface),
        border = BorderStroke(1.dp, ScoutColors.ForestPrimary),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Navržené samoopravy parserů (ke schválení)", style = MaterialTheme.typography.titleLarge)
            Text(
                "Zkontrolujte vzorové vytažené nabídky před nasazením opravy.",
                style = MaterialTheme.typography.bodySmall,
                color = ScoutColors.InkMuted
            )
            fixes.forEach { fix ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = ScoutColors.PaperBg,
                    border = BorderStroke(1.dp, ScoutColors.CardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(fix.sourceName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            fix.dryRunNotes + " · vzorků: " + fix.sampleCount,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (fix.dryRunValid) ScoutColors.ForestDark else Color(0xFFB3261E)
                        )
                        Text(
                            AiProvenance.parserFixOrigin(fix.generatedBy),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (fix.generatedBy.isNotBlank()) AiBadgeColors.Ink else ScoutColors.InkMuted
                        )
                        if (fix.sampleListingsJson.isNotBlank() && fix.sampleListingsJson != "[]") {
                            Text(
                                "Ukázka: " + fix.sampleListingsJson.take(180),
                                style = MaterialTheme.typography.bodySmall,
                                color = ScoutColors.InkMuted
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onApprove(fix.id) },
                                colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.ForestPrimary),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text("Schválit opravu")
                            }
                            OutlinedButton(
                                onClick = { onReject(fix.id) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text("Zamítnout")
                            }
                            TextButton(
                                onClick = {
                                    val json = SelfHealingCoordinator.exportFixJson(fix)
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("JobScout Parser Fix", json))
                                    exportedId = fix.id
                                }
                            ) {
                                Text(if (exportedId == fix.id) "Zkopírováno!" else "Exportovat JSON")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun OemBackgroundGuideCard(
    health: BackgroundHealthStatus
) {
    val context = LocalContext.current
    val lastRunFormatted = remember(health.lastBackgroundRunAt) {
        if (health.lastBackgroundRunAt <= 0L) "Zatím neproběhlo"
        else SimpleDateFormat("dd.MM. HH:mm", Locale.getDefault()).format(Date(health.lastBackgroundRunAt))
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = ScoutColors.CardSurface),
        border = BorderStroke(1.dp, ScoutColors.CardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Běh na pozadí (" + health.vendor.displayName + ")", style = MaterialTheme.typography.titleLarge)
            Text(
                "Kontrola zdraví pozadí: " + if (health.isHealthy) "V pořádku" else "Vyžaduje pozornost",
                style = MaterialTheme.typography.titleMedium,
                color = if (health.isHealthy) ScoutColors.ForestPrimary else Color(0xFFB3261E),
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "• Výjimka optimalizace baterie: " + if (health.batteryUnrestricted) "Povoleno" else "Omezeno",
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                "• Plánovač WorkManager: " + if (health.workManagerScheduled) "Aktivní" else "Neaktivní",
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                "• Poslední kontrola na pozadí: " + lastRunFormatted +
                    (if (health.lastBackgroundRunStatus.isNotBlank()) " (" + health.lastBackgroundRunStatus + ")" else ""),
                style = MaterialTheme.typography.bodySmall,
                color = ScoutColors.InkMuted
            )

            HorizontalDivider(color = ScoutColors.CardBorder)
            Text("Postup pro vaše zařízení:", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            health.vendor.stepsCz.forEachIndexed { idx, step ->
                Text((idx + 1).toString() + ". " + step, style = MaterialTheme.typography.bodyMedium)
            }

            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        runCatching { context.startActivity(OemBackgroundGuide.batteryOptimizationIntent(context)) }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.ForestPrimary)
                ) {
                    Text(if (health.batteryUnrestricted) "Otevřít nastavení baterie" else "Povolit výjimku baterie")
                }
                OutlinedButton(
                    onClick = {
                        runCatching { context.startActivity(OemBackgroundGuide.appDetailsIntent(context)) }
                    }
                ) {
                    Text("Nastavení aplikace", color = ScoutColors.ForestPrimary)
                }
            }
        }
    }
}

@Composable
fun AboutSettingsEntryCard(
    onOpenAbout: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = ScoutColors.CardSurface),
        border = BorderStroke(1.dp, ScoutColors.CardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("O aplikaci", style = MaterialTheme.typography.titleLarge)
                Text("JobScout · GNU GPLv3", style = MaterialTheme.typography.bodySmall, color = ScoutColors.InkMuted)
            }
            OutlinedButton(onClick = onOpenAbout) {
                Icon(Icons.Outlined.Info, contentDescription = null, modifier = Modifier.size(18.dp), tint = ScoutColors.ForestPrimary)
                Spacer(Modifier.width(6.dp))
                Text("Zobrazit", color = ScoutColors.ForestPrimary)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuleChipListEditor(
    label: String,
    placeholder: String,
    input: String,
    onInput: (String) -> Unit,
    items: List<String>,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit
) {
    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = onInput,
                placeholder = { Text(placeholder) },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ScoutColors.ForestPrimary,
                    unfocusedBorderColor = ScoutColors.CardBorder
                ),
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = {
                    val clean = input.trim()
                    if (clean.isNotEmpty()) onAdd(clean)
                },
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp)
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "Přidat", tint = ScoutColors.ForestPrimary)
            }
        }
        if (items.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items.forEach { kw ->
                    InputChip(
                        selected = false,
                        onClick = { onRemove(kw) },
                        label = { Text(kw) },
                        trailingIcon = {
                            Icon(Icons.Outlined.Close, contentDescription = "Odebrat", modifier = Modifier.size(16.dp))
                        }
                    )
                }
            }
        }
    }
}


private fun activeEngineForPreview(): AiEngine = ResilientParsingPipeline.DEFAULT_LLM_FALLBACK.engine
