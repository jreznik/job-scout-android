package cz.jobscout.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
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
import cz.jobscout.app.data.db.SourceHealthEntity
import cz.jobscout.app.data.model.AiCoreStatus
import cz.jobscout.app.data.model.GemmaModelVariant
import cz.jobscout.app.domain.ai.InstalledModelInfo
import cz.jobscout.app.domain.ai.ModelDownloadProgress
import cz.jobscout.app.domain.background.BackgroundHealthStatus
import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.domain.packs.DirectCompaniesPack
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.NotificationMode
import cz.jobscout.app.data.model.ProfileState
import cz.jobscout.app.ui.theme.ScoutColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    filterConfig: FilterConfig,
    appSettings: AppSettings,
    wifiServerUrl: String?,
    onUpdateFilter: ((FilterConfig) -> FilterConfig) -> Unit,
    onResetFilters: () -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onToggleWifiServer: (Boolean) -> Unit,
    onRequestNotificationPermission: () -> Unit,
    profileState: ProfileState = ProfileState(),
    onSwitchProfile: (String) -> Unit = {},
    onNewProfile: () -> Unit = {},
    onEditProfile: (String) -> Unit = {},
    onRenameProfile: (String, String) -> Unit = { _, _ -> },
    onDuplicateProfile: (String) -> Unit = {},
    onDeleteProfile: (String) -> Unit = {},
    sourceHealth: List<SourceHealthEntity> = emptyList(),
    onRetrySource: (String) -> Unit = {},
    onDisableSource: (String) -> Unit = {},
    directCompaniesPack: DirectCompaniesPack? = null,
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
    onApproveParserFix: (String) -> Unit = {},
    onRejectParserFix: (String) -> Unit = {},
    backgroundHealth: BackgroundHealthStatus? = null,
    onCreateProfileFromNl: (String, FilterConfig) -> Unit = { _, _ -> },
    onOpenAbout: () -> Unit = {}
) {
    val activeProfileName = profileState.activeProfile?.name
    val context = LocalContext.current
    var showResetDialog by remember { mutableStateOf(false) }
    var salaryInput by remember(filterConfig.minSalaryCzk) { mutableStateOf(filterConfig.minSalaryCzk.toString()) }
    var newPositiveKw by remember { mutableStateOf("") }
    var newNegativeKw by remember { mutableStateOf("") }
    var newFieldKw by remember { mutableStateOf("") }
    var newBlacklistKw by remember { mutableStateOf("") }
    var copiedNotice by remember { mutableStateOf(false) }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("Obnovit výchozí filtry?") },
            text = {
                Text("Filtry aktivního profilu se vrátí na výchozí šablonu (Brno / Jihomoravský kraj s Home office, HPP, bez směn, bez ŘP, administrativa/finance, mzda od 45 000 Kč, bez němčiny a bez agentur). Ostatní profily zůstanou beze změny.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onResetFilters()
                        showResetDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.ForestPrimary)
                ) {
                    Text("Obnovit výchozí")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text("Zrušit", color = ScoutColors.InkMuted)
                }
            }
        )
    }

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
                    "Všechny filtry i frekvence kontrol si můžete kdykoli upravit podle sebe.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        // 0. SAVED SEARCH PROFILES
        item {
            SettingsCard(
                title = "Uložené typy hledání",
                subtitle = "Přepínejte mezi profily hledání. Nový profil přes průvodce vždy vytvoří další profil, existující lze upravit zvlášť."
            ) {
                ProfileManager(
                    state = profileState,
                    onSwitch = onSwitchProfile,
                    onNewProfile = onNewProfile,
                    onEdit = onEditProfile,
                    onRename = onRenameProfile,
                    onDuplicate = onDuplicateProfile,
                    onDelete = onDeleteProfile
                )
            }
        }

        // 1. FILTERS CARD (fully editable defaults)
        item {
            SettingsCard(
                title = "Filtry nabídek",
                subtitle = "Níže jsou výchozí startovní filtry — nic není napevno. Kterýkoli můžete vypnout, upravit nebo doplnit o vlastní slova."
            ) {
                Text(
                    "Upravujete filtry aktivního profilu" + (activeProfileName?.let { " „$it“" } ?: "") + ". Každý profil má vlastní nezávislé nastavení.",
                    style = MaterialTheme.typography.bodyMedium, color = ScoutColors.ForestDark
                )
                Spacer(Modifier.height(6.dp))
                LocalityEditor(filterConfig, onUpdateFilter)
                HorizontalDivider(color = ScoutColors.CardBorder)
                RadiusEditor(filterConfig, onUpdateFilter)
                HorizontalDivider(color = ScoutColors.CardBorder)
                HomeOfficeEditor(filterConfig, onUpdateFilter)
                HorizontalDivider(color = ScoutColors.CardBorder)
                FieldEditor(filterConfig, onUpdateFilter)
                HorizontalDivider(color = ScoutColors.CardBorder)
                EmploymentEditor(filterConfig, onUpdateFilter)
                HorizontalDivider(color = ScoutColors.CardBorder)
                LanguageEditor(filterConfig, onUpdateFilter)
                HorizontalDivider(color = ScoutColors.CardBorder)
                OtherCriteriaEditor(filterConfig, onUpdateFilter)
                HorizontalDivider(color = ScoutColors.CardBorder)

                FilterToggleRow(
                    title = "Pouze přímý zaměstnavatel (bez agentur)",
                    subtitle = "Vyřadí známé personální agentury a vámi zablokované firmy",
                    checked = filterConfig.excludeAgencies,
                    onCheckedChange = { v -> onUpdateFilter { it.copy(excludeAgencies = v) } }
                )
                if (filterConfig.excludeAgencies) {
                    KeywordChipEditor(
                        label = "Blacklist agentur a firem",
                        placeholder = "Přidat firmu na blacklist...",
                        inputValue = newBlacklistKw,
                        onInputChange = { newBlacklistKw = it },
                        items = filterConfig.agencyBlacklist,
                        onAdd = { kw ->
                            onUpdateFilter { it.copy(agencyBlacklist = (it.agencyBlacklist + kw.lowercase()).distinct()) }
                            newBlacklistKw = ""
                        },
                        onRemove = { kw ->
                            onUpdateFilter { it.copy(agencyBlacklist = it.agencyBlacklist - kw) }
                        }
                    )
                }

                HorizontalDivider(color = ScoutColors.CardBorder)

                Spacer(Modifier.height(6.dp))
                KeywordChipEditor(
                    label = "Vlastní vyloučená slova (stopky)",
                    placeholder = "Např. recepce, call centrum, obchod...",
                    inputValue = newNegativeKw,
                    onInputChange = { newNegativeKw = it },
                    items = filterConfig.customNegativeKeywords,
                    onAdd = { kw ->
                        onUpdateFilter { it.copy(customNegativeKeywords = (it.customNegativeKeywords + kw).distinct()) }
                        newNegativeKw = ""
                    },
                    onRemove = { kw ->
                        onUpdateFilter { it.copy(customNegativeKeywords = it.customNegativeKeywords - kw) }
                    }
                )

                Spacer(Modifier.height(6.dp))
                KeywordChipEditor(
                    label = "Vlastní požadovaná slova (volitelné)",
                    placeholder = "Pokud přidáte, inzerát musí obsahovat aspoň jedno...",
                    inputValue = newPositiveKw,
                    onInputChange = { newPositiveKw = it },
                    items = filterConfig.customPositiveKeywords,
                    onAdd = { kw ->
                        onUpdateFilter { it.copy(customPositiveKeywords = (it.customPositiveKeywords + kw).distinct()) }
                        newPositiveKw = ""
                    },
                    onRemove = { kw ->
                        onUpdateFilter { it.copy(customPositiveKeywords = it.customPositiveKeywords - kw) }
                    }
                )

                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { showResetDialog = true },
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, ScoutColors.CardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp), tint = ScoutColors.InkPrimary)
                    Spacer(Modifier.width(8.dp))
                    Text("Obnovit výchozí filtry", color = ScoutColors.InkPrimary)
                }
            }
        }

        // 2. NOTIFICATIONS & CHECK FREQUENCY CARD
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

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onRequestNotificationPermission,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, ScoutColors.CardBorder)
                    ) {
                        Icon(Icons.Outlined.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp), tint = ScoutColors.ForestPrimary)
                        Spacer(Modifier.width(8.dp))
                        Text("Povolit notifikace v Androidu", color = ScoutColors.ForestPrimary)
                    }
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
                FilterToggleRow(
                    title = "Kontrolovat jen na Wi-Fi",
                    subtitle = if (appSettings.wifiOnly) "Aktuálně: pouze Wi-Fi" else "Aktuálně: Wi-Fi i mobilní data (výchozí)",
                    checked = appSettings.wifiOnly,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(wifiOnly = v) } }
                )
            }
        }

        // 3. WINDOWS WI-FI SHARING CARD
        item {
            SettingsCard(
                title = "Sdílet na Windows (Wi-Fi)",
                subtitle = "Prohlížejte si nabídky pohodlně na velké obrazovce počítače na stejné domácí Wi-Fi — bez hostingu a bez instalace."
            ) {
                FilterToggleRow(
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

        // 4. BATTERY OPTIMIZATION (MOTOROLA)
        item {
            SourceHealthSettingsCard(
                cooldownOption = appSettings.sourceCooldownOption,
                onSelectCooldown = { opt -> onUpdateSettings { it.copy(sourceCooldownOption = opt) } },
                sourceHealth = sourceHealth,
                onRetrySource = onRetrySource,
                onDisableSource = onDisableSource
            )
        }

        item {
            ProfileWeightedRulesCard(
                filterConfig = filterConfig,
                onUpdateFilter = onUpdateFilter,
                onCreateProfileFromNl = onCreateProfileFromNl
            )
        }

        item {
            PendingParserFixesCard(
                fixes = pendingParserFixes,
                onApprove = onApproveParserFix,
                onReject = onRejectParserFix
            )
        }

        item {
            NetworkAndDataSavingCard(
                appSettings = appSettings,
                onUpdateSettings = onUpdateSettings
            )
        }

        item {
            DataUsageTelemetryCard(
                entries = dataUsageEntries,
                onClearStats = onClearDataUsage
            )
        }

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
                onDeleteModel = onDeleteModel
            )
        }

        if (directCompaniesPack != null) {
            item {
                DirectCompaniesSelectorCard(
                    pack = directCompaniesPack,
                    filterConfig = filterConfig,
                    onUpdateFilter = onUpdateFilter
                )
            }
        }

        if (backgroundHealth != null) {
            item {
                OemBackgroundGuideCard(health = backgroundHealth)
            }
        }

        item {
            AboutSettingsEntryCard(onOpenAbout = onOpenAbout)
        }

        item {
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            val ignoringBattery = pm.isIgnoringBatteryOptimizations(context.packageName)

            SettingsCard(
                title = "Spolehlivý běh na pozadí (Motorola)",
                subtitle = if (ignoringBattery) {
                    "Výjimka z optimalizace baterie je aktivní — kontroly i ranní souhrn poběží spolehlivě."
                } else {
                    "Motorola bývá šetrná, ale pro jistotu doporučujeme povolit výjimku z optimalizace baterie, aby ranní souhrn v 8:00 chodil přesně."
                }
            ) {
                Button(
                    onClick = {
                        val directIntent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                        runCatching { context.startActivity(directIntent) }.onFailure {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                            }
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.ForestPrimary)
                ) {
                    Icon(Icons.Outlined.BatteryChargingFull, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (ignoringBattery) "Otevřít nastavení baterie" else "Povolit výjimku baterie")
                }
            }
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
private fun FilterToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeywordChipEditor(
    label: String,
    placeholder: String,
    inputValue: String,
    onInputChange: (String) -> Unit,
    items: List<String>,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit
) {
    Column(modifier = Modifier.padding(vertical = 6.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = inputValue,
                onValueChange = onInputChange,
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
                    val clean = inputValue.trim()
                    if (clean.isNotEmpty()) onAdd(clean)
                },
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp)
            ) {
                Icon(Icons.Outlined.Add, contentDescription = "Přidat", tint = ScoutColors.ForestPrimary)
            }
        }
        if (items.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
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
