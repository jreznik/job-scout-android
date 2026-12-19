package cz.jobscout.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import cz.jobscout.app.data.db.LearnedPreferenceEntity
import cz.jobscout.app.data.db.UserProfileEntity
import cz.jobscout.app.data.model.WorkProfileSnapshot
import cz.jobscout.app.data.model.toWorkProfileSnapshot
import cz.jobscout.app.data.db.PendingParserFixEntity
import cz.jobscout.app.data.db.SourceHealthEntity
import cz.jobscout.app.data.model.AiCoreStatus
import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.data.model.ThemeMode
import cz.jobscout.app.data.model.GemmaModelVariant
import cz.jobscout.app.data.model.NetworkDataMode
import cz.jobscout.app.data.model.NotificationMode
import cz.jobscout.app.domain.ai.ActiveEngineResolution
import cz.jobscout.app.domain.ai.AiEngine
import cz.jobscout.app.domain.ai.AiUsageSummary
import cz.jobscout.app.domain.ai.InstalledModelInfo
import cz.jobscout.app.domain.ai.LocalAiDiagnostics
import cz.jobscout.app.domain.ai.ModelDownloadProgress
import cz.jobscout.app.domain.ai.cloud.CloudAiProvider
import cz.jobscout.app.domain.ai.cloud.ConnectionTestResult
import cz.jobscout.app.domain.background.BackgroundHealthStatus
import cz.jobscout.app.domain.background.NextCheckFormatter
import cz.jobscout.app.domain.background.NextCheckSchedule
import cz.jobscout.app.domain.background.OemBackgroundGuide
import cz.jobscout.app.domain.background.OemVendor
import cz.jobscout.app.server.McpServerHandler
import cz.jobscout.app.server.McpTokenStore
import cz.jobscout.app.ui.theme.JobScoutSwitchDefaults
import cz.jobscout.app.ui.theme.ScoutColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    appSettings: AppSettings,
    wifiServerUrl: String?,
    mcpToken: String? = null,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onToggleWifiServer: (Boolean) -> Unit,
    onToggleMcpServer: (Boolean) -> Unit = {},
    onRotateMcpToken: () -> Unit = {},
    onRequestNotificationPermission: () -> Unit,
    userProfile: UserProfileEntity? = null,
    learnedPreference: LearnedPreferenceEntity? = null,
    onOpenUserProfile: () -> Unit = {},
    onOpenAutomaticInfo: () -> Unit = {},
    onUpdateLearningSettings: (Boolean, Boolean) -> Unit = { _, _ -> },
    onResetLearned: () -> Unit = {},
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
    onDeleteModel: (GemmaModelVariant) -> Unit = {},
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
    nextCheckSchedule: NextCheckSchedule = NextCheckSchedule(scheduled = false, nextRunAtMillis = null),
    onOpenAbout: () -> Unit = {},
    onReplayOnboarding: () -> Unit = {},
    scrollToAiTrigger: Int = 0
) {
    val context = LocalContext.current
    var copiedNotice by remember { mutableStateOf(false) }
    var advancedExpanded by remember { mutableStateOf(false) }
    var oemStepsExpanded by remember { mutableStateOf(false) }
    var capInput by remember(appSettings.monthlyMobileCapMb) {
        mutableStateOf(if (appSettings.monthlyMobileCapMb > 0) appSettings.monthlyMobileCapMb.toString() else "")
    }

    val effectiveBgHealth = backgroundHealth ?: BackgroundHealthStatus(
        vendor = OemVendor.detect(),
        batteryUnrestricted = OemBackgroundGuide.isIgnoringBatteryOptimizations(context),
        workManagerScheduled = false,
        lastBackgroundRunAt = appSettings.lastBackgroundCheckAt,
        lastBackgroundRunStatus = appSettings.lastBackgroundCheckStatus
    )
    val lastRunFormatted = remember(effectiveBgHealth.lastBackgroundRunAt) {
        if (effectiveBgHealth.lastBackgroundRunAt <= 0L) "Zatím neproběhlo"
        else SimpleDateFormat("dd.MM. HH:mm", Locale.getDefault()).format(Date(effectiveBgHealth.lastBackgroundRunAt))
    }

    val listState = rememberLazyListState()
    LaunchedEffect(scrollToAiTrigger) {
        if (scrollToAiTrigger > 0) {
            listState.animateScrollToItem(6)
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .background(ScoutColors.PaperBg),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Nastavení", style = MaterialTheme.typography.headlineMedium)
        }

        // PROFIL A UČENÍ
        item {
            SettingsSectionHeader("Můj profil")
            Spacer(Modifier.height(6.dp))
            UserProfileSettingsCard(userProfile = userProfile, onOpenUserProfile = onOpenUserProfile)
        }
        item {
            SettingsSectionHeader("Učení preferencí")
            Spacer(Modifier.height(6.dp))
            LearningSettingsCard(
                appSettings = appSettings,
                learnedPreference = learnedPreference,
                onUpdateLearningSettings = onUpdateLearningSettings,
                onOpenAutomaticInfo = onOpenAutomaticInfo,
                onResetLearned = onResetLearned
            )
        }

        // 0. VZHLED
        item {
            SettingsSectionHeader("Vzhled")
            Spacer(Modifier.height(6.dp))
            SettingsGroupCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Barevný režim aplikace",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        "Přepni mezi světlým, tmavým nebo automatickým vzhledem podle nastavení telefonu.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ScoutColors.InkMuted
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = appSettings.themeMode == mode,
                                onClick = { onUpdateSettings { it.copy(themeMode = mode) } },
                                label = { Text(mode.labelCz) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ScoutColors.ForestLight,
                                    selectedLabelColor = ScoutColors.ForestDark
                                )
                            )
                        }
                    }
                }
            }
        }

        // 1. UPOZORNĚNÍ
        item {
            SettingsSectionHeader("Upozornění")
            Spacer(Modifier.height(6.dp))
            SettingsGroupCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = onRequestNotificationPermission,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, if (notificationsAllowed) ScoutColors.ForestPrimary else ScoutColors.WarnInk),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (notificationsAllowed) ScoutColors.ForestLight else Color.Transparent
                        )
                    ) {
                        Icon(
                            Icons.Outlined.NotificationsActive,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = if (notificationsAllowed) ScoutColors.ForestDark else ScoutColors.WarnInk
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (notificationsAllowed) "Notifikace povoleny ✓" else "Povolit notifikace v Androidu",
                            color = if (notificationsAllowed) ScoutColors.ForestDark else ScoutColors.WarnInk,
                            fontWeight = if (notificationsAllowed) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                    if (!notificationsAllowed) {
                        Text(
                            "Bez povolení ti nepřijdou upozornění na nové nabídky.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ScoutColors.WarnInk
                        )
                    }

                    HorizontalDivider(color = ScoutColors.CardBorder)

                    Text("Režim notifikací", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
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
                        style = MaterialTheme.typography.bodySmall,
                        color = ScoutColors.InkMuted
                    )

                    if (appSettings.notificationMode == NotificationMode.DAILY_SUMMARY) {
                        HorizontalDivider(color = ScoutColors.CardBorder)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Čas denního souhrnu", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text("Kdy přijde denní přehled", style = MaterialTheme.typography.bodySmall, color = ScoutColors.InkMuted)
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
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 12.dp)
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
                }
            }
        }

        // 2. KONTROLY A BĚH NA POZADÍ
        item {
            SettingsSectionHeader("Kontroly a běh na pozadí")
            Spacer(Modifier.height(6.dp))
            SettingsGroupCard {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Frekvence kontrol", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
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
                    }

                    HorizontalDivider(color = ScoutColors.CardBorder)

                    SettingsToggleRow(
                        title = "Kontrolovat jen na Wi-Fi",
                        subtitle = if (appSettings.wifiOnly) "Stahuje jen na Wi-Fi" else "Stahuje na Wi-Fi i mobilních datech",
                        checked = appSettings.wifiOnly,
                        onCheckedChange = { v ->
                            onUpdateSettings {
                                it.copy(
                                    wifiOnly = v,
                                    networkDataMode = if (v) NetworkDataMode.WIFI_ONLY
                                    else if (it.networkDataMode == NetworkDataMode.WIFI_ONLY) NetworkDataMode.HYBRID
                                    else it.networkDataMode
                                )
                            }
                        }
                    )

                    OutlinedTextField(
                        value = capInput,
                        onValueChange = { raw ->
                            val digits = raw.filter { it.isDigit() }
                            capInput = digits
                            val mb = digits.toIntOrNull() ?: 0
                            onUpdateSettings { it.copy(monthlyMobileCapMb = mb.coerceIn(0, 100_000)) }
                        },
                        label = { Text("Limit mobilních dat za měsíc") },
                        supportingText = { Text("Prázdné = bez limitu") },
                        suffix = { Text("MB") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )

                    HorizontalDivider(color = ScoutColors.CardBorder)

                    // Simplified background health & battery exemption
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = if (effectiveBgHealth.isHealthy) "Kontroly běží spolehlivě" else "Android kontroly omezuje",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (effectiveBgHealth.isHealthy) ScoutColors.ForestPrimary else ScoutColors.WarnInk
                        )
                        Text(
                            text = "Poslední kontrola na pozadí: $lastRunFormatted",
                            style = MaterialTheme.typography.bodySmall,
                            color = ScoutColors.InkMuted
                        )
                        Text(
                            text = remember(nextCheckSchedule) {
                                NextCheckFormatter.format(nextCheckSchedule, includeWifiHint = true)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = ScoutColors.InkMuted
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (effectiveBgHealth.batteryUnrestricted) {
                                OutlinedButton(
                                    onClick = {
                                        Toast.makeText(context, "Výjimka baterie je už aktivní.", Toast.LENGTH_SHORT).show()
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, ScoutColors.ForestPrimary),
                                    colors = ButtonDefaults.outlinedButtonColors(containerColor = ScoutColors.ForestLight)
                                ) {
                                    Text("Výjimka baterie aktivní ✓", color = ScoutColors.ForestDark, fontWeight = FontWeight.SemiBold)
                                }
                            } else {
                                Button(
                                    onClick = onRequestBatteryExemption,
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.ForestPrimary)
                                ) {
                                    Text("Povolit výjimku baterie")
                                }
                            }
                            TextButton(
                                onClick = {
                                    runCatching { context.startActivity(OemBackgroundGuide.appDetailsIntent(context)) }
                                }
                            ) {
                                Text("Nastavení aplikace", color = ScoutColors.ForestPrimary)
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { oemStepsExpanded = !oemStepsExpanded }
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Postup pro ${effectiveBgHealth.vendor.displayName}",
                                style = MaterialTheme.typography.labelLarge,
                                color = ScoutColors.ForestPrimary
                            )
                            Icon(
                                imageVector = if (oemStepsExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                contentDescription = null,
                                tint = ScoutColors.ForestPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        if (oemStepsExpanded) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                effectiveBgHealth.vendor.stepsCz.forEachIndexed { idx, step ->
                                    Text("${idx + 1}. $step", style = MaterialTheme.typography.bodySmall, color = ScoutColors.InkPrimary)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. AI ASISTENT
        item {
            SettingsSectionHeader("AI asistent")
            Spacer(Modifier.height(6.dp))
            GemmaAiAssistantCard(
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
                onResetLocalGemmaCrashGuard = onResetLocalGemmaCrashGuard
            )
        }

        // 4. POČÍTAČ
        item {
            SettingsSectionHeader("Počítač")
            Spacer(Modifier.height(6.dp))
            SettingsGroupCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingsToggleRow(
                        title = "Sdílet na Windows (Wi-Fi)",
                        subtitle = "Otevři nabídky v prohlížeči na počítači ve stejné Wi-Fi.",
                        checked = appSettings.wifiServerEnabled,
                        onCheckedChange = onToggleWifiServer
                    )

                    if (!wifiServerUrl.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = ScoutColors.ForestLight,
                            border = BorderStroke(1.dp, ScoutColors.ForestBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Outlined.Wifi, contentDescription = null, tint = ScoutColors.ForestDark)
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Adresa pro prohlížeč:", style = MaterialTheme.typography.labelMedium, color = ScoutColors.ForestDark)
                                    Text(wifiServerUrl, style = MaterialTheme.typography.titleMedium, color = ScoutColors.ForestDark)
                                }
                                IconButton(onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("JobScout Wi-Fi", wifiServerUrl))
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

                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), color = ScoutColors.CardBorder)

                    var mcpTokenVisible by remember { mutableStateOf(false) }
                    var mcpCopiedMessage by remember { mutableStateOf<String?>(null) }

                    SettingsToggleRow(
                        title = "MCP server pro AI asistenty",
                        subtitle = "Umožní připojit externího AI asistenta (např. Claude, Cursor, Grok) na stejné Wi-Fi k tvým nabídkám a anonymizovanému pracovnímu profilu.",
                        checked = appSettings.mcpServerEnabled,
                        onCheckedChange = onToggleMcpServer
                    )

                    if (appSettings.mcpServerEnabled) {
                        if (!wifiServerUrl.isNullOrBlank() && !mcpToken.isNullOrBlank()) {
                            val mcpEndpoint = wifiServerUrl.trimEnd('/') + "/mcp"
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ScoutColors.ForestLight,
                                border = BorderStroke(1.dp, ScoutColors.ForestBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("MCP endpoint:", style = MaterialTheme.typography.labelMedium, color = ScoutColors.ForestDark)
                                            Text(mcpEndpoint, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = ScoutColors.ForestDark)
                                        }
                                        IconButton(onClick = {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            cm.setPrimaryClip(ClipData.newPlainText("JobScout MCP URL", mcpEndpoint))
                                            mcpCopiedMessage = "MCP adresa zkopírována do schránky."
                                        }) {
                                            Icon(Icons.Outlined.ContentCopy, contentDescription = "Kopírovat MCP adresu", tint = ScoutColors.ForestDark)
                                        }
                                    }

                                    HorizontalDivider(color = ScoutColors.ForestBorder)

                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Outlined.Key, contentDescription = null, tint = ScoutColors.ForestDark, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Přístupový token:", style = MaterialTheme.typography.labelMedium, color = ScoutColors.ForestDark)
                                            Text(
                                                text = if (mcpTokenVisible) mcpToken else McpTokenStore.maskToken(mcpToken),
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium,
                                                color = ScoutColors.ForestDark
                                            )
                                        }
                                        IconButton(onClick = { mcpTokenVisible = !mcpTokenVisible }) {
                                            Icon(
                                                imageVector = if (mcpTokenVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                                contentDescription = if (mcpTokenVisible) "Skrýt token" else "Zobrazit token",
                                                tint = ScoutColors.ForestDark
                                            )
                                        }
                                        IconButton(onClick = {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            cm.setPrimaryClip(ClipData.newPlainText("JobScout MCP token", mcpToken))
                                            mcpCopiedMessage = "Přístupový token zkopírován do schránky."
                                        }) {
                                            Icon(Icons.Outlined.ContentCopy, contentDescription = "Kopírovat token", tint = ScoutColors.ForestDark)
                                        }
                                    }

                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = {
                                                val snippet = McpServerHandler.buildClientConfigJson(mcpEndpoint, mcpToken)
                                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                cm.setPrimaryClip(ClipData.newPlainText("JobScout MCP config", snippet))
                                                mcpCopiedMessage = "Konfigurace MCP (JSON) zkopírována do schránky."
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, ScoutColors.ForestPrimary)
                                        ) {
                                            Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp), tint = ScoutColors.ForestDark)
                                            Spacer(Modifier.width(6.dp))
                                            Text("Zkopírovat konfiguraci (JSON)", color = ScoutColors.ForestDark)
                                        }

                                        TextButton(onClick = {
                                            onRotateMcpToken()
                                            mcpCopiedMessage = null
                                        }) {
                                            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp), tint = ScoutColors.ForestDark)
                                            Spacer(Modifier.width(4.dp))
                                            Text("Obnovit token", color = ScoutColors.ForestDark)
                                        }
                                    }
                                }
                            }

                            if (!mcpCopiedMessage.isNullOrBlank()) {
                                Text(mcpCopiedMessage!!, style = MaterialTheme.typography.labelMedium, color = ScoutColors.ForestPrimary)
                            }
                        } else {
                            Text(
                                "Pro spuštění MCP endpointu zapni sdílení na Wi-Fi výše.",
                                style = MaterialTheme.typography.bodySmall,
                                color = ScoutColors.InkMuted
                            )
                        }

                        Text(
                            "Přes MCP se sdílejí jen pracovní dovednosti, preference a nabídky — nikdy jméno, věk, pohlaví ani kontakty.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ScoutColors.InkMuted
                        )
                    }
                }
            }
        }

        // 5. POKROČILÉ (výchozí sbalené)
        item {
            SettingsSectionHeader("Pokročilé")
            Spacer(Modifier.height(6.dp))
            SettingsGroupCard {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { advancedExpanded = !advancedExpanded }
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Spotřeba dat, zdroje a diagnostika", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            val badgeText = buildString {
                                append("Statistiky, stav portálů, limity a ladění AI")
                                if (pendingParserFixes.isNotEmpty()) {
                                    append(" · ${pendingParserFixes.size} k potvrzení")
                                }
                            }
                            Text(badgeText, style = MaterialTheme.typography.bodySmall, color = ScoutColors.InkMuted)
                        }
                        Icon(
                            imageVector = if (advancedExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = if (advancedExpanded) "Sbalit pokročilé" else "Rozbalit pokročilé",
                            tint = ScoutColors.InkMuted
                        )
                    }

                    if (advancedExpanded) {
                        HorizontalDivider(color = ScoutColors.CardBorder)

                        // 5a. Spotřeba dat
                        DataUsageSectionContent(
                            entries = dataUsageEntries,
                            onClearStats = onClearDataUsage
                        )

                        HorizontalDivider(color = ScoutColors.CardBorder)

                        // 5b. Stav zdrojů a doba pozastavení
                        SourceHealthSectionContent(
                            cooldownOption = appSettings.sourceCooldownOption,
                            onSelectCooldown = { opt -> onUpdateSettings { it.copy(sourceCooldownOption = opt) } },
                            sourceHealth = sourceHealth,
                            onRetrySource = onRetrySource,
                            onDisableSource = onDisableSource
                        )

                        HorizontalDivider(color = ScoutColors.CardBorder)

                        // 5c. Opravy načítání portálů
                        PendingParserFixesSectionContent(
                            fixes = pendingParserFixes,
                            onApprove = onApproveParserFix,
                            onReject = onRejectParserFix
                        )

                        HorizontalDivider(color = ScoutColors.CardBorder)

                        // 5d. Limit AI dotazů na jednu kontrolu
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Limit AI dotazů na jednu kontrolu", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                AppSettings.ALLOWED_AI_CALL_BUDGETS.forEach { budget ->
                                    FilterChip(
                                        selected = appSettings.aiMaxCallsPerCheck == budget,
                                        onClick = { onUpdateSettings { it.copy(aiMaxCallsPerCheck = budget) } },
                                        label = { Text("$budget dotazů") },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = ScoutColors.ForestLight,
                                            selectedLabelColor = ScoutColors.ForestDark
                                        )
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = ScoutColors.CardBorder)

                        // 5e. Technický stav AI & diagnostika
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Technický stav a diagnostika", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Plánované kontroly: " + if (effectiveBgHealth.workManagerScheduled) "zapnuto" else "vypnuto",
                                style = MaterialTheme.typography.bodySmall,
                                color = ScoutColors.InkMuted
                            )
                            Text(
                                "Nativní AICore (ML Kit): " + aiCoreStatus.labelCz,
                                style = MaterialTheme.typography.bodySmall,
                                color = ScoutColors.InkMuted
                            )
                            Text(
                                "Runtime: " + if (installedModel.variant != GemmaModelVariant.NONE) "LiteRT-LM (připraven k běhu)" else installedModel.backendLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = ScoutColors.InkMuted
                            )
                            LocalAiDebugPanel(
                                diagnostics = localAiDiagnostics,
                                onResetAndRetry = onResetLocalGemmaCrashGuard
                            )
                        }
                    }
                }
            }
        }

        // 6. ÚVODNÍ PRŮVODCE A O APLIKACI
        item {
            SettingsSectionHeader("Průvodce a aplikace")
            Spacer(Modifier.height(6.dp))
            SettingsGroupCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Úvodní průvodce",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ScoutColors.InkPrimary
                    )
                    Text(
                        "Znovu si projdi nastavení profilu, první hledání na živých datech i přehled AI režimů. Tvoje uložená data zůstanou zachována.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ScoutColors.InkMuted
                    )
                    OutlinedButton(
                        onClick = onReplayOnboarding,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Znovu spustit úvodního průvodce")
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            AboutSettingsEntryCard(onOpenAbout = onOpenAbout)
        }
    }
}

@Composable
private fun SettingsSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = ScoutColors.ForestDark,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
    )
}

@Composable
private fun SettingsGroupCard(
    content: @Composable () -> Unit
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = ScoutColors.CardSurface),
        border = BorderStroke(1.dp, ScoutColors.CardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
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
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = ScoutColors.InkMuted)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = JobScoutSwitchDefaults.colors()
        )
    }
}


@Composable
private fun UserProfileSettingsCard(
    userProfile: UserProfileEntity?,
    onOpenUserProfile: () -> Unit
) {
    val active = userProfile != null && !userProfile.optedOut
    val work = remember(userProfile) { userProfile?.toWorkProfileSnapshot() }
    val hasData = active && work?.hasWorkData() == true
    SettingsGroupCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (hasData) {
                Text(
                    work.lastOrTargetRole.ifBlank { "Profil je nastavený" },
                    style = MaterialTheme.typography.titleMedium
                )
                val parts = buildList {
                    if (work.preferredLocations.isNotEmpty()) add(work.preferredLocations.take(2).joinToString(", "))
                    if (work.skills.isNotEmpty()) add("dovednosti: ${work.skills.size}")
                    if (work.languages.isNotEmpty()) add("jazyky: ${work.languages.size}")
                }
                if (parts.isNotEmpty()) {
                    Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = ScoutColors.InkMuted)
                }
                val source = userProfile.importSource.uppercase(Locale.ROOT)
                val badge = when {
                    source.contains("LINKEDIN") -> "Z LinkedInu"
                    source.contains("CV") || source.contains("PDF") || source.contains("DOCX") || source.contains("TXT") -> "Z CV"
                    else -> null
                }
                if (badge != null) {
                    Surface(shape = RoundedCornerShape(50), color = ScoutColors.ForestLight) {
                        Text(
                            badge,
                            style = MaterialTheme.typography.labelMedium,
                            color = ScoutColors.ForestDark,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                        )
                    }
                }
                Text(
                    "Uloženo jen v telefonu. Jméno, věk ani pohlaví nikdy neovlivňují hodnocení.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ScoutColors.InkMuted
                )
            } else {
                Text(
                    if (userProfile?.optedOut == true) "Profil je vypnutý" else "Profil zatím není nastavený",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    "Volitelný lokální profil pro lepší doporučení a předvyplnění hledání. Jméno, věk ani pohlaví nikdy neovlivňují hodnocení.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ScoutColors.InkMuted
                )
            }
            FilledTonalButton(onClick = onOpenUserProfile) {
                Text(if (hasData) "Otevřít profil" else "Nastavit profil")
            }
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class) private fun LearningSettingsCard(
    appSettings: AppSettings,
    learnedPreference: LearnedPreferenceEntity?,
    onUpdateLearningSettings: (Boolean, Boolean) -> Unit,
    onOpenAutomaticInfo: () -> Unit,
    onResetLearned: () -> Unit
) {
    var confirmReset by remember { mutableStateOf(false) }
    val likes = learnedPreference?.positiveCount ?: 0
    val dislikes = learnedPreference?.negativeCount ?: 0
    SettingsGroupCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            LearningToggleRow(
                title = "Učit se z mých voleb ❤️ / ✕",
                subtitle = "Podle toho, co označíš, se nabídky řadí tak, aby ti víc seděly.",
                checked = appSettings.learningEnabled,
                enabled = true,
                onCheckedChange = { onUpdateLearningSettings(it, appSettings.learningAffectsManualSearchRanking) }
            )
            LearningToggleRow(
                title = "Upravovat pořadí i v ručních hledáních",
                subtitle = "Jinak se učení projeví jen v hledání Automatické.",
                checked = appSettings.learningAffectsManualSearchRanking,
                enabled = appSettings.learningEnabled,
                onCheckedChange = { onUpdateLearningSettings(appSettings.learningEnabled, it) }
            )
            HorizontalDivider(color = ScoutColors.CardBorder)
            Text(
                if (likes + dislikes == 0) "Zatím žádné volby. Začni označovat nabídky ❤️ nebo ✕."
                else "Naučeno z tvých voleb: ❤️ $likes · ✕ $dislikes",
                style = MaterialTheme.typography.bodyMedium,
                color = ScoutColors.InkMuted
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onOpenAutomaticInfo) { Text("Jak funguje automatické hledání") }
                TextButton(
                    onClick = { confirmReset = true },
                    enabled = likes + dislikes > 0 || learnedPreference != null,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("Smazat naučená data") }
            }
        }
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Smazat naučená data?") },
            text = {
                Text("Smažou se jen naučené preference z tvých voleb ❤️ / ✕. Uložené nabídky ani nic ve V procesu se nezmění.")
            },
            confirmButton = {
                TextButton(
                    onClick = { confirmReset = false; onResetLearned() },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("Smazat") }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Zrušit") } }
        )
    }
}

@Composable
private fun LearningToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val alpha = if (enabled) 1f else 0.55f
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = ScoutColors.InkMuted.copy(alpha = alpha))
        }
        Switch(checked = checked, enabled = enabled, onCheckedChange = onCheckedChange, colors = JobScoutSwitchDefaults.colors())
    }
}
