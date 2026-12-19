package cz.jobscout.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import cz.jobscout.app.data.db.DataUsageEntity
import cz.jobscout.app.data.db.PendingParserFixEntity
import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.GemmaModelVariant
import cz.jobscout.app.domain.ai.ActiveEngineResolution
import cz.jobscout.app.domain.ai.AiEngine
import cz.jobscout.app.domain.ai.AiProvenance
import cz.jobscout.app.domain.ai.AiUsageSummary
import cz.jobscout.app.domain.ai.InstalledModelInfo
import cz.jobscout.app.domain.ai.ModelDownloadProgress
import cz.jobscout.app.domain.ai.NaturalLanguageProfilePreview
import cz.jobscout.app.domain.ai.OnDeviceJobOrchestrator
import cz.jobscout.app.domain.ai.SelfHealingCoordinator
import cz.jobscout.app.domain.ai.cloud.AiProviderType
import cz.jobscout.app.domain.ai.cloud.CloudAiProvider
import cz.jobscout.app.domain.ai.cloud.ConnectionTestResult
import cz.jobscout.app.domain.network.DataUsageInterceptor
import cz.jobscout.app.ui.theme.AiBadgeColors
import cz.jobscout.app.ui.theme.JobScoutSwitchDefaults
import cz.jobscout.app.ui.theme.ScoutColors
import kotlinx.coroutines.launch

@Composable
fun NaturalLanguageProfileDialog(
    onDismiss: () -> Unit,
    onSaveProfile: (name: String, config: FilterConfig) -> Unit,
    confirmLabel: String = "Uložit profil",
    onParsePrompt: (suspend (String) -> NaturalLanguageProfilePreview)? = null
) {
    val scope = rememberCoroutineScope()
    var prompt by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<NaturalLanguageProfilePreview?>(null) }
    var editableName by remember { mutableStateOf("") }
    var isParsing by remember { mutableStateOf(false) }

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
                    placeholder = { Text("Popiš hledanou práci…") },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        if (isParsing) return@Button
                        if (onParsePrompt != null) {
                            isParsing = true
                            scope.launch {
                                try {
                                    val parsed = onParsePrompt(prompt)
                                    preview = parsed
                                    editableName = parsed.suggestedName
                                } finally {
                                    isParsing = false
                                }
                            }
                        } else {
                            val parsed = OnDeviceJobOrchestrator.parseNaturalLanguageProfile(prompt)
                            preview = parsed
                            editableName = parsed.suggestedName
                        }
                    },
                    enabled = prompt.isNotBlank() && !isParsing,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ScoutColors.ForestPrimary,
                        contentColor = ScoutColors.OnForestPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isParsing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = ScoutColors.OnForestPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Nastavuji filtry pomocí AI…")
                    } else {
                        Text(if (onParsePrompt != null) "✦ Nastavit filtry pomocí AI" else "Vytvořit náhled profilu")
                    }
                }

                preview?.let { p ->
                    HorizontalDivider(color = ScoutColors.CardBorder)
                    Text("Náhled profilu", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = editableName,
                        onValueChange = { editableName = it },
                        label = { Text("Název profilu") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        AiProvenance.outputProvenanceLine(p.engine, p.modelId),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (p.engine.isModel) AiBadgeColors.Ink else ScoutColors.InkMuted
                    )
                    p.extractedHighlights.forEach { hl ->
                        Text("• " + hl, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (p.config.mustHaveKeywords.isNotEmpty()) {
                        Text("• Musí platit: " + p.config.mustHaveKeywords.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = ScoutColors.ForestDark)
                    }
                    if (p.config.niceToHaveKeywords.isNotEmpty()) {
                        Text("• Výhoda: " + p.config.niceToHaveKeywords.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = ScoutColors.InkMuted)
                    }
                    if (p.config.dealBreakerKeywords.isNotEmpty()) {
                        Text("• Vyloučit: " + p.config.dealBreakerKeywords.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = ScoutColors.WarnInk)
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
                enabled = preview != null && !isParsing,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ScoutColors.ForestPrimary,
                    contentColor = ScoutColors.OnForestPrimary
                )
            ) {
                Text(confirmLabel)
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
fun DataUsageSectionContent(
    entries: List<DataUsageEntity>,
    onClearStats: () -> Unit
) {
    var selectedDays by remember { mutableIntStateOf(30) } // 7, 30, 0 (all)
    val todayEpoch = remember { DataUsageInterceptor.dayEpoch(System.currentTimeMillis()) }
    val sinceEpoch = if (selectedDays > 0) todayEpoch - selectedDays.toLong() else 0L
    val summary = remember(entries, sinceEpoch) {
        DataUsageInterceptor.summarize(entries, sinceEpoch)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Spotřeba dat", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)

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

        Text(
            "Wi-Fi: " + DataUsageInterceptor.formatBytes(summary.wifiBytes) +
                "  ·  Mobilní data: " + DataUsageInterceptor.formatBytes(summary.mobileBytes),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            "Požadavků: " + summary.totalRequests + "  ·  Beze změny (nestahováno znovu): " + summary.total304Saved + "×",
            style = MaterialTheme.typography.bodySmall,
            color = ScoutColors.InkMuted
        )

        if (summary.bySource.isNotEmpty()) {
            summary.bySource.take(12).forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        row.sourceName,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        DataUsageInterceptor.formatBytes(row.totalBytes) +
                            " (" + row.requestCount + "×" +
                            (if (row.notModified304Count > 0) ", " + row.notModified304Count + "× beze změny" else "") + ")",
                        style = MaterialTheme.typography.bodySmall,
                        color = ScoutColors.InkMuted
                    )
                }
            }
        } else {
            Text(
                "Zatím žádné zaznamenané požadavky v tomto období.",
                style = MaterialTheme.typography.bodySmall,
                color = ScoutColors.InkMuted
            )
        }

        TextButton(
            onClick = onClearStats,
            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp)
        ) {
            Text("Vynulovat statistiky", color = ScoutColors.InkMuted)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GemmaAiAssistantCard(
    installedModel: InstalledModelInfo,
    downloadProgress: ModelDownloadProgress,
    appSettings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onStartDownload: (GemmaModelVariant) -> Unit,
    onPauseDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onDeleteModel: (GemmaModelVariant) -> Unit,
    aiUsage: AiUsageSummary = AiUsageSummary.EMPTY,
    activeResolution: ActiveEngineResolution = ActiveEngineResolution(AiEngine.RULES, "", false, "Režim pravidel"),
    maskedCloudApiKeys: Map<CloudAiProvider, String> = emptyMap(),
    cloudTestingProvider: CloudAiProvider? = null,
    cloudTestResults: Map<CloudAiProvider, ConnectionTestResult> = emptyMap(),
    onSaveCloudApiKey: (CloudAiProvider, String) -> Unit = { _, _ -> },
    onDeleteCloudApiKey: (CloudAiProvider) -> Unit = {},
    onTestCloudConnection: (CloudAiProvider, String?, String?) -> Unit = { _, _, _ -> },
    localGemmaCrashNote: String? = null,
    onResetLocalGemmaCrashGuard: () -> Unit = {}
) {
    var selectedCloudTab by remember { mutableStateOf(CloudAiProvider.CLAUDE) }
    var apiKeyInputs by remember { mutableStateOf<Map<CloudAiProvider, String>>(emptyMap()) }
    var customModelInputs by remember { mutableStateOf<Map<CloudAiProvider, String>>(emptyMap()) }
    var cloudExpanded by remember { mutableStateOf(false) }

    val installedModelCleanName = when (installedModel.variant) {
        GemmaModelVariant.E2B -> "Gemma 4 E2B"
        GemmaModelVariant.E4B -> "Gemma 4 E4B"
        GemmaModelVariant.NONE -> "Žádný"
    }
    val installedModelLabel = if (installedModel.variant != GemmaModelVariant.NONE && installedModel.diskSizeBytes > 0L) {
        installedModelCleanName + " (" + DataUsageInterceptor.formatBytes(installedModel.diskSizeBytes) + ")"
    } else {
        installedModelCleanName
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = ScoutColors.CardSurface),
        border = BorderStroke(1.dp, ScoutColors.CardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "Volitelné. Bez AI aplikace funguje dál, AI jen pomáhá shrnout inzeráty a nastavit filtry.",
                style = MaterialTheme.typography.bodySmall,
                color = ScoutColors.InkMuted
            )

            // Live active engine & usage summary
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "Aktivní: " + AiProvenance.activeEngineLabel(activeResolution.engine, activeResolution.modelId),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (activeResolution.ready) AiBadgeColors.Ink else ScoutColors.ForestDark
                )
                if (activeResolution.statusNoteCz.isNotBlank()) {
                    Text(
                        activeResolution.statusNoteCz,
                        style = MaterialTheme.typography.bodySmall,
                        color = ScoutColors.InkMuted
                    )
                }
                if (aiUsage.assistedJobs > 0) {
                    Text(
                        "✦ AI pomohla u " + aiUsage.assistedJobs + " uložených nabídek",
                        style = MaterialTheme.typography.bodySmall,
                        color = AiBadgeColors.Ink
                    )
                }
            }

            if (!localGemmaCrashNote.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = ScoutColors.WarnBg,
                    border = BorderStroke(1.dp, ScoutColors.WarnBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Lokální model byl bezpečnostně pozastaven",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = ScoutColors.WarnInk
                        )
                        Text(
                            localGemmaCrashNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = ScoutColors.InkPrimary
                        )
                        OutlinedButton(onClick = onResetLocalGemmaCrashGuard) {
                            Text("Resetovat pojistku a zkusit znovu")
                        }
                    }
                }
            }

            HorizontalDivider(color = ScoutColors.CardBorder)

            // Active AI engine selector
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Zvolený AI engine", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AiProviderType.entries.forEach { providerType ->
                        val selected = appSettings.aiProviderType == providerType
                        FilterChip(
                            selected = selected,
                            onClick = { onUpdateSettings { it.copy(aiProviderType = providerType) } },
                            label = { Text(providerType.labelCz, style = MaterialTheme.typography.labelMedium) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ScoutColors.ForestLight,
                                selectedLabelColor = ScoutColors.ForestDark
                            )
                        )
                    }
                }
            }

            HorizontalDivider(color = ScoutColors.CardBorder)

            // Local model section
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Lokální model v telefonu", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    if (installedModel.variant != GemmaModelVariant.NONE) "Nainstalováno: $installedModelLabel"
                    else "Žádný lokální model není stažený.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ScoutColors.InkMuted
                )

                if (downloadProgress.state == "RUNNING" || downloadProgress.state == "PAUSED") {
                    LinearProgressIndicator(
                        progress = { downloadProgress.fraction },
                        modifier = Modifier.fillMaxWidth(),
                        color = ScoutColors.ForestPrimary
                    )
                    Text(
                        DataUsageInterceptor.formatBytes(downloadProgress.downloadedBytes) + " / " +
                            DataUsageInterceptor.formatBytes(downloadProgress.totalBytes) +
                            (if (downloadProgress.message.isNotBlank()) " · " + downloadProgress.message else ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = ScoutColors.InkMuted
                    )
                }

                val modelOptions = listOf(
                    Triple(GemmaModelVariant.E2B, "Rychlejší (2,6 GB)", "Gemma 4 E2B"),
                    Triple(GemmaModelVariant.E4B, "Přesnější (3,7 GB)", "Gemma 4 E4B")
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    modelOptions.forEachIndexed { idx, (variant, titleLabel, subtitleLabel) ->
                        val isVariantInstalled = installedModel.isInstalled(variant)
                        val isVariantDownloading = downloadProgress.state == "RUNNING" && downloadProgress.variant == variant
                        val isAnyDownloading = downloadProgress.state == "RUNNING"
                        val hasPartial = installedModel.hasPartialDownload(variant) ||
                            (downloadProgress.state == "PAUSED" && downloadProgress.variant == variant)

                        if (idx > 0) {
                            HorizontalDivider(color = ScoutColors.CardBorder)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = titleLabel,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isVariantInstalled) ScoutColors.ForestDark else ScoutColors.InkPrimary
                                )
                                Text(
                                    text = if (isVariantInstalled) "$subtitleLabel · Staženo ✓" else subtitleLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isVariantInstalled) ScoutColors.ForestDark else ScoutColors.InkMuted
                                )
                            }

                            when {
                                isVariantDownloading -> {
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        OutlinedButton(
                                            onClick = onPauseDownload,
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                        ) {
                                            Text("Pozastavit")
                                        }
                                        TextButton(
                                            onClick = onCancelDownload,
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                                        ) {
                                            Text("Zrušit", color = ScoutColors.InkMuted)
                                        }
                                    }
                                }
                                isVariantInstalled -> {
                                    TextButton(
                                        onClick = { onDeleteModel(variant) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Text("Smazat", color = ScoutColors.WarnInk, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                                variant == GemmaModelVariant.E2B -> {
                                    Button(
                                        onClick = { onStartDownload(variant) },
                                        enabled = !isAnyDownloading,
                                        shape = RoundedCornerShape(10.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = ScoutColors.ForestPrimary,
                                            contentColor = ScoutColors.OnForestPrimary
                                        ),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                                    ) {
                                        Text(if (hasPartial) "Pokračovat" else "Stáhnout")
                                    }
                                }
                                else -> {
                                    OutlinedButton(
                                        onClick = { onStartDownload(variant) },
                                        enabled = !isAnyDownloading,
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, ScoutColors.ForestPrimary),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                                    ) {
                                        Text(if (hasPartial) "Pokračovat" else "Stáhnout", color = ScoutColors.ForestPrimary)
                                    }
                                }
                            }
                        }
                    }
                }

                // Local AI only while charging (moved here from old Network card)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("Lokální AI jen při nabíjení", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Šetří baterii — spouští lokální analýzu jen na nabíječce",
                            style = MaterialTheme.typography.bodySmall,
                            color = ScoutColors.InkMuted
                        )
                    }
                    Switch(
                        checked = appSettings.requireChargingForAi,
                        onCheckedChange = { checked -> onUpdateSettings { it.copy(requireChargingForAi = checked) } },
                        colors = JobScoutSwitchDefaults.colors()
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("Stáhnout model i přes mobilní data", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Výchozí je jen Wi-Fi (2,6–3,7 GB)",
                            style = MaterialTheme.typography.bodySmall,
                            color = ScoutColors.InkMuted
                        )
                    }
                    Switch(
                        checked = appSettings.allowModelDownloadOnMobile,
                        onCheckedChange = { checked -> onUpdateSettings { it.copy(allowModelDownloadOnMobile = checked) } },
                        colors = JobScoutSwitchDefaults.colors()
                    )
                }
            }

            HorizontalDivider(color = ScoutColors.CardBorder)

            // Collapsible Cloud AI BYOK section
            val configuredNames = CloudAiProvider.entries
                .filter { maskedCloudApiKeys.containsKey(it) }
                .map { it.displayName }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { cloudExpanded = !cloudExpanded }
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Vlastní API klíč", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (configuredNames.isNotEmpty()) "Nastaveno: " + configuredNames.joinToString(", ")
                        else "Claude, Gemini, OpenAI, Grok (volitelné)",
                        style = MaterialTheme.typography.bodySmall,
                        color = ScoutColors.InkMuted
                    )
                }
                Icon(
                    imageVector = if (cloudExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = if (cloudExpanded) "Sbalit API klíč" else "Rozbalit API klíč",
                    tint = ScoutColors.InkMuted
                )
            }

            if (cloudExpanded) {
                Text(
                    "Text inzerátu se při použití cloudového AI posílá zvolenému poskytovateli. Klíč je šifrovaný v Android Keystore.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ScoutColors.InkMuted
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CloudAiProvider.entries.forEach { provider ->
                        val configured = maskedCloudApiKeys.containsKey(provider)
                        val label = if (configured) "✓ " + provider.displayName else provider.displayName
                        FilterChip(
                            selected = selectedCloudTab == provider,
                            onClick = { selectedCloudTab = provider },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ScoutColors.ForestLight,
                                selectedLabelColor = ScoutColors.ForestDark
                            )
                        )
                    }
                }

                val p = selectedCloudTab
                val savedMask = maskedCloudApiKeys[p]
                val currentModel = when (p) {
                    CloudAiProvider.CLAUDE -> appSettings.claudeModel
                    CloudAiProvider.GEMINI -> appSettings.geminiModel
                    CloudAiProvider.OPENAI -> appSettings.openaiModel
                    CloudAiProvider.GROK -> appSettings.grokModel
                }
                val keyDraft = apiKeyInputs[p].orEmpty()
                val customModelDraft = customModelInputs[p] ?: currentModel
                val isTesting = cloudTestingProvider == p
                val testResult = cloudTestResults[p]

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (savedMask != null) "Uložený klíč: $savedMask" else "API klíč pro ${p.displayName} zatím není uložený.",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (savedMask != null) ScoutColors.ForestDark else ScoutColors.InkMuted
                    )

                    OutlinedTextField(
                        value = keyDraft,
                        onValueChange = { v -> apiKeyInputs = apiKeyInputs + (p to v) },
                        label = { Text("API klíč (${p.displayName})") },
                        placeholder = { Text(p.keyHint) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = customModelDraft,
                        onValueChange = { v ->
                            customModelInputs = customModelInputs + (p to v)
                            onUpdateSettings { s ->
                                when (p) {
                                    CloudAiProvider.CLAUDE -> s.copy(claudeModel = v.trim())
                                    CloudAiProvider.GEMINI -> s.copy(geminiModel = v.trim())
                                    CloudAiProvider.OPENAI -> s.copy(openaiModel = v.trim())
                                    CloudAiProvider.GROK -> s.copy(grokModel = v.trim())
                                }
                            }
                        },
                        label = { Text("Model") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = {
                                if (keyDraft.isNotBlank()) {
                                    onSaveCloudApiKey(p, keyDraft.trim())
                                    apiKeyInputs = apiKeyInputs - p
                                }
                            },
                            enabled = keyDraft.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.ForestPrimary)
                        ) {
                            Text("Uložit klíč", color = ScoutColors.OnForestPrimary)
                        }

                        OutlinedButton(
                            onClick = {
                                onTestCloudConnection(p, keyDraft.takeIf { it.isNotBlank() }, customModelDraft.trim())
                            },
                            enabled = !isTesting && (keyDraft.isNotBlank() || savedMask != null)
                        ) {
                            if (isTesting) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(6.dp))
                                Text("Testuji…")
                            } else {
                                Text("Otestovat připojení")
                            }
                        }

                        if (savedMask != null) {
                            TextButton(onClick = { onDeleteCloudApiKey(p) }) {
                                Text("Smazat klíč", color = ScoutColors.WarnInk)
                            }
                        }
                    }

                    testResult?.let { tr ->
                        when (tr) {
                            is ConnectionTestResult.Connected -> Text(
                                "✓ " + tr.messageCz,
                                style = MaterialTheme.typography.bodySmall,
                                color = ScoutColors.ForestDark,
                                fontWeight = FontWeight.SemiBold
                            )
                            is ConnectionTestResult.Failed -> Text(
                                "✗ " + tr.messageCz,
                                style = MaterialTheme.typography.bodySmall,
                                color = ScoutColors.WarnInk
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PendingParserFixesSectionContent(
    fixes: List<PendingParserFixEntity>,
    onApprove: (String) -> Unit,
    onReject: (String) -> Unit
) {
    val context = LocalContext.current
    var exportedId by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Opravy načítání portálů", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        if (fixes.isEmpty()) {
            Text(
                "Žádné čekající návrhy oprav.",
                style = MaterialTheme.typography.bodySmall,
                color = ScoutColors.InkMuted
            )
            return
        }
        Text(
            "Zkontroluj vzorové vytažené nabídky před nasazením opravy.",
            style = MaterialTheme.typography.bodySmall,
            color = ScoutColors.InkMuted
        )
        fixes.forEach { fix ->
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(fix.sourceName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    fix.dryRunNotes + " · vzorků: " + fix.sampleCount,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (fix.dryRunValid) ScoutColors.ForestDark else ScoutColors.WarnInk
                )
                Text(
                    AiProvenance.parserFixOrigin(fix.generatedBy),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (fix.generatedBy.isNotBlank()) AiBadgeColors.Ink else ScoutColors.InkMuted
                )
                if (fix.sampleListingsJson.isNotBlank() && fix.sampleListingsJson != "[]") {
                    Text(
                        "Ukázka: " + fix.sampleListingsJson.take(180),
                        style = MaterialTheme.typography.bodySmall,
                        color = ScoutColors.InkMuted
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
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
                        Text(if (exportedId == fix.id) "Zkopírováno!" else "Exportovat JSON", color = ScoutColors.InkMuted)
                    }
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
                Text("JobScout", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("GNU GPLv3 · O aplikaci", style = MaterialTheme.typography.bodySmall, color = ScoutColors.InkMuted)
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
fun RuleChipListEditor(
    label: String,
    placeholder: String,
    input: String,
    onInput: (String) -> Unit,
    items: List<String>,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClearAll: (() -> Unit)? = null
) {
    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            if (items.size >= 2 && onClearAll != null) {
                TextButton(
                    onClick = onClearAll,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text("Vymazat vše", style = MaterialTheme.typography.labelMedium, color = ScoutColors.InkMuted)
                }
            }
        }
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
