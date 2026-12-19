package cz.jobscout.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cz.jobscout.app.data.db.DataUsageEntity
import cz.jobscout.app.data.db.PendingParserFixEntity
import cz.jobscout.app.data.db.SourceHealthEntity
import cz.jobscout.app.data.model.AiCoreStatus
import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.data.model.GemmaModelVariant
import cz.jobscout.app.data.model.NotificationMode
import cz.jobscout.app.domain.ai.ActiveEngineResolution
import cz.jobscout.app.domain.ai.AiEngine
import cz.jobscout.app.domain.ai.AiUsageSummary
import cz.jobscout.app.domain.ai.cloud.CloudAiProvider
import cz.jobscout.app.domain.ai.cloud.ConnectionTestResult
import cz.jobscout.app.domain.ai.InstalledModelInfo
import cz.jobscout.app.domain.ai.LocalAiDiagnostics
import cz.jobscout.app.domain.ai.ModelDownloadProgress
import cz.jobscout.app.domain.background.BackgroundHealthStatus
import cz.jobscout.app.domain.background.OemBackgroundGuide
import cz.jobscout.app.domain.background.OemVendor
import cz.jobscout.app.ui.theme.ScoutColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    appSettings: AppSettings,
    wifiServerUrl: String?,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onToggleWifiServer: (Boolean) -> Unit,
    onRequestNotificationPermission: () -> Unit,
    notificationsAllowed: Boolean = false,
    onRequestBatteryExemption: () -> Unit = {},
    sourceHealth: List<SourceHealthEntity> = emptyList(),
    onRetrySource: (String) -> Unit = {},
    onDisableSource: (String) -> Unit = {},
    dataUsageEntries: List<DataUsageEntity> = emptyList(),
    onClearDataUsage: () -> Unit = {},
    aiCoreStatus: AiCoreStatus = AiCoreStatus.UNAVAILABLE,
    installedModel: InstalledModelInfo = InstalledModelInfo(GemmaModelVariant.NONE, null, 0L, 0L, "Pouze pravidla"),
    modelDownloadProgress: ModelDownloadProgress = ModelDownloadProgress(GemmaModelVariant.NONE, "IDLE", 0L, 0L),
    onStartModelDownload: (GemmaModelVariant) -> Unit = {},
    onPauseModelDownload: () -> Unit = {},
    onCancelModelDownload: () -> Unit = {},
    onDeleteModel: () -> Unit = {},
    pendingParserFixes: List<PendingParserFixEntity> = emptyList(),
    aiUsageSummary: AiUsageSummary = AiUsageSummary.EMPTY,
    activeAiResolution: ActiveEngineResolution = ActiveEngineResolution(AiEngine.RULES, "", false, "Režim pravidel"),
    maskedCloudApiKeys: Map<CloudAiProvider, String> = emptyMap(),
    cloudTestingProvider: CloudAiProvider? = null,
    cloudTestResults: Map<CloudAiProvider, ConnectionTestResult> = emptyMap(),
    onSaveCloudApiKey: (CloudAiProvider, String) -> Unit = { _, _ -> },
    onDeleteCloudApiKey: (CloudAiProvider) -> Unit = {},
    onTestCloudConnection: (CloudAiProvider, String?, String?) -> Unit = { _, _, _ -> },
    localGemmaCrashNote: String? = null,
    localAiDiagnostics: LocalAiDiagnostics = LocalAiDiagnostics(),
    onResetLocalGemmaCrashGuard: () -> Unit = {},
    onApproveParserFix: (String) -> Unit = {},
    onRejectParserFix: (String) -> Unit = {},
    backgroundHealth: BackgroundHealthStatus? = null,
    onOpenAbout: () -> Unit = {}
) {
    val context = LocalContext.current
    var copiedNotice by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ScoutColors.PaperBg),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column {
                Text("Nastavení", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "Kontroly na pozadí, data, notifikace, AI asistent a zdraví zdrojů.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        // 1. NOTIFICATIONS & BACKGROUND CHECK SCHEDULE
        item {
            SettingsCard(
                title = "Upozornění a frekvence kontrol",
                subtitle = "Výchozí: denní souhrn v 8:00, kontrola každé 4 hodiny na Wi-Fi i mobilních datech."
            ) {
                Text("Režim notifikací", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    NotificationMode.entries.forEach { mode ->
                        FilterChip(
                            selected = appSettings.notificationMode == mode,
                            onClick = { onUpdateSettings { it.copy(notificationMode = mode) } },
                            label = { Text(mode.labelCz) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ScoutColors.ForestLight,
                                selectedLabelColor = ScoutColors.ForestDark
                            )
                        )
                    }
                }
                Text(
                    text = appSettings.notificationMode.descriptionCz,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 4.dp)
                )

                if (appSettings.notificationMode == NotificationMode.DAILY_SUMMARY) {
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Čas denního souhrnu", style = MaterialTheme.typography.titleMedium)
                            Text("Kdy přijde ranní/denní přehled", style = MaterialTheme.typography.bodyMedium)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(
                                onClick = {
                                    onUpdateSettings { s ->
                                        val h = (s.dailySummaryHour + 23) % 24
                                        s.copy(dailySummaryHour = h)
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(8.dp)
                            ) { Text("−") }
                            Text(
                                text = appSettings.formattedSummaryTime(),
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.padding(horizontal = 14.dp)
                            )
                            OutlinedButton(
                                onClick = {
                                    onUpdateSettings { s ->
                                        val h = (s.dailySummaryHour + 1) % 24
                                        s.copy(dailySummaryHour = h)
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(8.dp)
                            ) { Text("+") }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onRequestNotificationPermission,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, if (notificationsAllowed) ScoutColors.ForestPrimary else Color(0xFFB3261E)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (notificationsAllowed) ScoutColors.ForestLight else Color.Transparent
                    )
                ) {
                    Icon(
                        Icons.Outlined.NotificationsActive,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = if (notificationsAllowed) ScoutColors.ForestDark else Color(0xFFB3261E)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (notificationsAllowed) "Notifikace povoleny ✓" else "Povolit notifikace v Androidu",
                        color = if (notificationsAllowed) ScoutColors.ForestDark else Color(0xFFB3261E),
                        fontWeight = if (notificationsAllowed) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
                if (notificationsAllowed) {
                    Text("Klepnutím upravíš kanály notifikací v Androidu.", style = MaterialTheme.typography.bodySmall, color = ScoutColors.InkMuted)
                } else {
                    Text("Bez povolení ti nepřijdou upozornění na nové nabídky.", style = MaterialTheme.typography.bodySmall, color = Color(0xFFB3261E))
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = ScoutColors.CardBorder)
                Spacer(Modifier.height(12.dp))

                Text("Jak často kontrolovat portály", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppSettings.ALLOWED_INTERVALS.forEach { hours ->
                        val label = if (hours == 24) "1× denně" else "Každé $hours h"
                        FilterChip(
                            selected = appSettings.checkIntervalHours == hours,
                            onClick = { onUpdateSettings { it.copy(checkIntervalHours = hours) } },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ScoutColors.ForestLight,
                                selectedLabelColor = ScoutColors.ForestDark
                            )
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                SettingsToggleRow(
                    title = "Kontrolovat jen na Wi-Fi",
                    subtitle = if (appSettings.wifiOnly) "Aktuálně: pouze Wi-Fi" else "Aktuálně: Wi-Fi i mobilní data (výchozí)",
                    checked = appSettings.wifiOnly,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(wifiOnly = v) } }
                )
            }
        }

        // 2. OEM BACKGROUND RELIABILITY GUIDE
        item {
            val effectiveBgHealth = backgroundHealth ?: BackgroundHealthStatus(
                vendor = OemVendor.detect(),
                batteryUnrestricted = OemBackgroundGuide.isIgnoringBatteryOptimizations(context),
                workManagerScheduled = false,
                lastBackgroundRunAt = appSettings.lastBackgroundCheckAt,
                lastBackgroundRunStatus = appSettings.lastBackgroundCheckStatus
            )
            OemBackgroundGuideCard(health = effectiveBgHealth, onRequestBatteryExemption = onRequestBatteryExemption)
        }

        // 3. NETWORK MODE & MONTHLY MOBILE DATA CAP
        item {
            NetworkAndDataSavingCard(
                appSettings = appSettings,
                onUpdateSettings = onUpdateSettings
            )
        }

        // 4. DATA USAGE TELEMETRY
        item {
            DataUsageTelemetryCard(
                entries = dataUsageEntries,
                onClearStats = onClearDataUsage
            )
        }

        // 5. AI ASSISTANT (GEMMA) & HONEST PROVENANCE SUMMARY
        item {
            GemmaAiAssistantCard(
                aiCoreStatus = aiCoreStatus,
                installedModel = installedModel,
                downloadProgress = modelDownloadProgress,
                appSettings = appSettings,
                onUpdateSettings = onUpdateSettings,
                onStartDownload = onStartModelDownload,
                onPauseDownload = onPauseModelDownload,
                onCancelDownload = onCancelModelDownload,
                onDeleteModel = onDeleteModel,
                aiUsage = aiUsageSummary,
                activeResolution = activeAiResolution,
                maskedCloudApiKeys = maskedCloudApiKeys,
                cloudTestingProvider = cloudTestingProvider,
                cloudTestResults = cloudTestResults,
                onSaveCloudApiKey = onSaveCloudApiKey,
                onDeleteCloudApiKey = onDeleteCloudApiKey,
                onTestCloudConnection = onTestCloudConnection,
                localGemmaCrashNote = localGemmaCrashNote,
                localAiDiagnostics = localAiDiagnostics,
                onResetLocalGemmaCrashGuard = onResetLocalGemmaCrashGuard
            )
        }

        // 6. SELF-HEALING PARSER REVIEW
        item {
            PendingParserFixesCard(
                fixes = pendingParserFixes,
                onApprove = onApproveParserFix,
                onReject = onRejectParserFix
            )
        }

        // 7. SOURCE HEALTH & COOLDOWNS
        item {
            SourceHealthSettingsCard(
                cooldownOption = appSettings.sourceCooldownOption,
                onSelectCooldown = { opt -> onUpdateSettings { it.copy(sourceCooldownOption = opt) } },
                sourceHealth = sourceHealth,
                onRetrySource = onRetrySource,
                onDisableSource = onDisableSource
            )
        }

        // 8. WINDOWS WI-FI SHARING
        item {
            SettingsCard(
                title = "Sdílet na Windows (Wi-Fi)",
                subtitle = "Prohlížejte si nabídky pohodlně na velké obrazovce počítače na stejné domácí Wi-Fi — bez hostingu a bez instalace."
            ) {
                SettingsToggleRow(
                    title = "Zapnout lokální web na Wi-Fi",
                    subtitle = "Po zapnutí otevřete adresu níže v Chrome nebo Edge na Windows",
                    checked = appSettings.wifiServerEnabled,
                    onCheckedChange = onToggleWifiServer
                )

                if (!wifiServerUrl.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = ScoutColors.ForestLight,
                        border = BorderStroke(1.dp, Color(0xFFC7E6D8)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.Wifi, contentDescription = null, tint = ScoutColors.ForestDark)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Adresa pro Windows:", style = MaterialTheme.typography.labelMedium, color = ScoutColors.ForestDark)
                                Text(wifiServerUrl, style = MaterialTheme.typography.titleMedium, color = ScoutColors.ForestDark)
                            }
                            IconButton(onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("Hledač práce Wi-Fi", wifiServerUrl))
                                copiedNotice = true
                            }) {
                                Icon(Icons.Outlined.ContentCopy, contentDescription = "Kopírovat", tint = ScoutColors.ForestDark)
                            }
                        }
                    }
                    if (copiedNotice) {
                        Text("Adresa zkopírována do schránky.", style = MaterialTheme.typography.labelMedium, color = ScoutColors.ForestPrimary)
                    }
                }
            }
        }

        // 9. ABOUT
        item {
            AboutSettingsEntryCard(onOpenAbout = onOpenAbout)
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    subtitle: String,
    content: @Composable () -> Unit
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = ScoutColors.CardSurface),
        border = BorderStroke(1.dp, ScoutColors.CardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Text(subtitle, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = ScoutColors.ForestPrimary
            )
        )
    }
}
