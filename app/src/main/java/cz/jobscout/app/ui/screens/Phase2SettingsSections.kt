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
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import cz.jobscout.app.data.db.DataUsageEntity
import cz.jobscout.app.data.db.PendingParserFixEntity
import cz.jobscout.app.domain.ai.ActiveEngineResolution
import cz.jobscout.app.domain.ai.AiEngine
import cz.jobscout.app.domain.ai.AiProvenance
import cz.jobscout.app.domain.ai.AiUsageSummary
import cz.jobscout.app.domain.ai.cloud.AiProviderType
import cz.jobscout.app.domain.ai.cloud.CloudAiProvider
import cz.jobscout.app.domain.ai.cloud.ConnectionTestResult
import cz.jobscout.app.ui.theme.AiBadgeColors
import kotlinx.coroutines.launch
import cz.jobscout.app.data.model.AiCoreStatus
import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.GemmaModelVariant
import cz.jobscout.app.data.model.NetworkDataMode
import cz.jobscout.app.domain.ai.InstalledModelInfo
import cz.jobscout.app.domain.ai.LocalAiDiagnostics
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
                    placeholder = { Text("Popište hledanou práci...") },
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
                        contentColor = Color.White
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isParsing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Analyzuji popis...")
                    } else {
                        Text("Vytvořit náhled profilu")
                    }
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
                        Text("• Vyloučit: " + p.config.dealBreakerKeywords.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = Color(0xFFB3261E))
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
                    contentColor = Color.White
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
    activeResolution: ActiveEngineResolution = ActiveEngineResolution(AiEngine.RULES, "", false, "Režim pravidel"),
    maskedCloudApiKeys: Map<CloudAiProvider, String> = emptyMap(),
    cloudTestingProvider: CloudAiProvider? = null,
    cloudTestResults: Map<CloudAiProvider, ConnectionTestResult> = emptyMap(),
    onSaveCloudApiKey: (CloudAiProvider, String) -> Unit = { _, _ -> },
    onDeleteCloudApiKey: (CloudAiProvider) -> Unit = {},
    onTestCloudConnection: (CloudAiProvider, String?, String?) -> Unit = { _, _, _ -> },
    localGemmaCrashNote: String? = null,
    localAiDiagnostics: LocalAiDiagnostics = LocalAiDiagnostics(),
    onResetLocalGemmaCrashGuard: () -> Unit = {}
) {
    var selectedCloudTab by remember { mutableStateOf(CloudAiProvider.CLAUDE) }
    var apiKeyInputs by remember { mutableStateOf<Map<CloudAiProvider, String>>(emptyMap()) }
    var customModelInputs by remember { mutableStateOf<Map<CloudAiProvider, String>>(emptyMap()) }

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
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column {
                Text("AI asistent (Gemma 4 + cloudové AI)", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Aplikace funguje spolehlivě i zcela bez AI. Se zapnutým lokálním modelem (Gemma 4 / AICore) nebo vlastním API klíčem získáte chytřejší tvorbu filtrů, lepší hodnocení nabídek, překlad HR žargonu a opravy parserů.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ScoutColors.InkMuted
                )
            }

            // Live active engine & usage summary
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (activeResolution.ready) AiBadgeColors.Bg else ScoutColors.PaperBg,
                border = BorderStroke(1.dp, if (activeResolution.ready) AiBadgeColors.Border else ScoutColors.CardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        "Aktivní zpracování: " + AiProvenance.activeEngineLabel(activeResolution.engine, activeResolution.modelId),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (activeResolution.ready) AiBadgeColors.Ink else ScoutColors.ForestDark
                    )
                    Text(
                        activeResolution.statusNoteCz,
                        style = MaterialTheme.typography.bodySmall,
                        color = ScoutColors.InkMuted
                    )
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

            if (!localGemmaCrashNote.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = ScoutColors.WarnBg,
                    border = BorderStroke(1.dp, ScoutColors.WarnInk),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Lokální model Gemma 4 byl bezpečnostně pozastaven",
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
                        LocalAiDebugPanel(
                            diagnostics = localAiDiagnostics,
                            onResetAndRetry = onResetLocalGemmaCrashGuard
                        )
                    }
                }
            } else {
                LocalAiDebugPanel(
                    diagnostics = localAiDiagnostics,
                    onResetAndRetry = onResetLocalGemmaCrashGuard
                )
            }

            // Active AI engine selector
            Text("Aktivní AI engine", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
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

            // Per-check AI call budget
            Text("Limit AI dotazů na jednu kontrolu", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AppSettings.ALLOWED_AI_CALL_BUDGETS.forEach { budget ->
                    FilterChip(
                        selected = appSettings.aiMaxCallsPerCheck == budget,
                        onClick = { onUpdateSettings { it.copy(aiMaxCallsPerCheck = budget) } },
                        label = { Text(budget.toString() + " dotazů") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ScoutColors.ForestLight,
                            selectedLabelColor = ScoutColors.ForestDark
                        )
                    )
                }
            }

            HorizontalDivider(color = ScoutColors.CardBorder)

            // Local models section (Gemma 4 / AICore)
            Text("Lokální modely (100 % v zařízení)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("Nativní AICore (ML Kit): " + aiCoreStatus.labelCz, style = MaterialTheme.typography.bodyMedium)
            Text(
                "Nainstalovaný model: " + installedModelLabel,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "Runtime: " + if (installedModel.variant != GemmaModelVariant.NONE) "LiteRT-LM (připraven k běhu)" else installedModel.backendLabel,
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

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (downloadProgress.state == "RUNNING") {
                    OutlinedButton(onClick = onPauseDownload) { Text("Pozastavit") }
                    OutlinedButton(onClick = onCancelDownload) { Text("Zrušit") }
                } else {
                    val e2bInstalled = installedModel.variant == GemmaModelVariant.E2B
                    val e4bInstalled = installedModel.variant == GemmaModelVariant.E4B
                    if (e2bInstalled) {
                        OutlinedButton(
                            onClick = { },
                            enabled = false,
                            border = BorderStroke(1.dp, ScoutColors.ForestPrimary),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = ScoutColors.ForestLight,
                                disabledContainerColor = ScoutColors.ForestLight,
                                disabledContentColor = ScoutColors.ForestDark
                            )
                        ) {
                            Text("✓ E2B nainstalován", color = ScoutColors.ForestDark, fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        Button(
                            onClick = { onStartDownload(GemmaModelVariant.E2B) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ScoutColors.ForestPrimary,
                                contentColor = Color.White
                            )
                        ) {
                            Text("Stáhnout E2B (2,58 GB)", color = Color.White)
                        }
                    }

                    if (e4bInstalled) {
                        OutlinedButton(
                            onClick = { },
                            enabled = false,
                            border = BorderStroke(1.dp, ScoutColors.ForestPrimary),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = ScoutColors.ForestLight,
                                disabledContainerColor = ScoutColors.ForestLight,
                                disabledContentColor = ScoutColors.ForestDark
                            )
                        ) {
                            Text("✓ E4B nainstalován", color = ScoutColors.ForestDark, fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        OutlinedButton(onClick = { onStartDownload(GemmaModelVariant.E4B) }) {
                            Text("Stáhnout E4B (3,66 GB)", color = ScoutColors.ForestPrimary)
                        }
                    }
                }
                if (installedModel.variant != GemmaModelVariant.NONE || installedModel.partFileBytes > 0L) {
                    OutlinedButton(onClick = onDeleteModel) {
                        Text("Smazat model", color = Color(0xFFB3261E))
                    }
                }
            }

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

            HorizontalDivider(color = ScoutColors.CardBorder)

            // Cloud AI BYOK section (Claude, Gemini, ChatGPT, Grok)
            Text("Cloudové AI (vlastní API klíč)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Při použití cloudového AI se text inzerátu posílá na server zvoleného poskytovatele. Klíč je uložený šifrovaně v Android Keystore.",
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

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = ScoutColors.PaperBg,
                border = BorderStroke(1.dp, ScoutColors.CardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        p.displayName + " (" + p.vendorName + ")",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        if (savedMask != null) "Uložený klíč: " + savedMask else "API klíč zatím není uložen.",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (savedMask != null) ScoutColors.ForestDark else ScoutColors.InkMuted
                    )

                    OutlinedTextField(
                        value = keyDraft,
                        onValueChange = { v -> apiKeyInputs = apiKeyInputs + (p to v) },
                        label = { Text("API klíč (" + p.keyHint + ")") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("Model", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        p.presetModels.forEach { preset ->
                            FilterChip(
                                selected = currentModel == preset,
                                onClick = {
                                    customModelInputs = customModelInputs + (p to preset)
                                    onUpdateSettings { s ->
                                        when (p) {
                                            CloudAiProvider.CLAUDE -> s.copy(claudeModel = preset)
                                            CloudAiProvider.GEMINI -> s.copy(geminiModel = preset)
                                            CloudAiProvider.OPENAI -> s.copy(openaiModel = preset)
                                            CloudAiProvider.GROK -> s.copy(grokModel = preset)
                                        }
                                    }
                                },
                                label = { Text(preset, style = MaterialTheme.typography.labelSmall) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ScoutColors.ForestLight,
                                    selectedLabelColor = ScoutColors.ForestDark
                                )
                            )
                        }
                    }

                    OutlinedTextField(
                        value = customModelDraft,
                        onValueChange = { v ->
                            customModelInputs = customModelInputs + (p to v)
                            val trimmed = v.trim()
                            if (trimmed.isNotEmpty()) {
                                onUpdateSettings { s ->
                                    when (p) {
                                        CloudAiProvider.CLAUDE -> s.copy(claudeModel = trimmed)
                                        CloudAiProvider.GEMINI -> s.copy(geminiModel = trimmed)
                                        CloudAiProvider.OPENAI -> s.copy(openaiModel = trimmed)
                                        CloudAiProvider.GROK -> s.copy(grokModel = trimmed)
                                    }
                                }
                            }
                        },
                        label = { Text("Vlastní ID modelu (volitelné)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                if (keyDraft.isNotBlank()) {
                                    onSaveCloudApiKey(p, keyDraft)
                                    apiKeyInputs = apiKeyInputs - p
                                }
                            },
                            enabled = keyDraft.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ScoutColors.ForestPrimary,
                                contentColor = Color.White
                            )
                        ) {
                            Text("Uložit klíč", color = Color.White)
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
                                Text("Testuji...")
                            } else {
                                Text("Otestovat připojení")
                            }
                        }

                        if (savedMask != null) {
                            OutlinedButton(onClick = { onDeleteCloudApiKey(p) }) {
                                Text("Smazat klíč", color = Color(0xFFB3261E))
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
                                color = Color(0xFFB3261E)
                            )
                        }
                    }
                }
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
    health: BackgroundHealthStatus,
    onRequestBatteryExemption: (() -> Unit)? = null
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
                if (health.batteryUnrestricted) {
                    OutlinedButton(
                        onClick = {
                            android.widget.Toast.makeText(context, "Výjimka baterie je už aktivní.", android.widget.Toast.LENGTH_SHORT).show()
                        },
                        border = BorderStroke(1.dp, ScoutColors.ForestPrimary),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = ScoutColors.ForestLight)
                    ) {
                        Text("Výjimka baterie aktivní ✓", color = ScoutColors.ForestDark, fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    Button(
                        onClick = {
                            if (onRequestBatteryExemption != null) onRequestBatteryExemption()
                            else runCatching { context.startActivity(OemBackgroundGuide.batteryOptimizationIntent(context)) }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.ForestPrimary)
                    ) {
                        Text("Povolit výjimku baterie")
                    }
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
fun RuleChipListEditor(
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


