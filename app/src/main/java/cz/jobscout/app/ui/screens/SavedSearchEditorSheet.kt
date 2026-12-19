package cz.jobscout.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cz.jobscout.app.data.db.PortalStateEntity
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.data.model.ProfileState
import cz.jobscout.app.data.model.SearchProfile
import cz.jobscout.app.domain.ai.NaturalLanguageProfilePreview
import cz.jobscout.app.domain.packs.DirectCompaniesPack
import cz.jobscout.app.ui.theme.JobScoutSwitchDefaults
import cz.jobscout.app.ui.theme.ScoutColors

/**
 * Material 3 ModalBottomSheet opened from the JobsScreen top bar selector pill.
 * Lists all saved searches with instant switching, background-check toggle, direct Edit, Delete, and "+ Nové hledání".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavedSearchesBottomSheet(
    state: ProfileState,
    onDismiss: () -> Unit,
    onSelectSearch: (String) -> Unit,
    onToggleBackgroundCheck: (String, Boolean) -> Unit,
    onEditSearch: (SearchProfile) -> Unit,
    onDeleteSearch: (String) -> Unit,
    onCreateNewSearch: () -> Unit,
    learningEnabled: Boolean = true,
    onInspectAutomaticSearch: () -> Unit = {}
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var deleteCandidate by remember { mutableStateOf<SearchProfile?>(null) }

    deleteCandidate?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text("Smazat uložené hledání?") },
            text = {
                Text("Hledání „${target.name}“ bude odstraněno. Ostatní uložená hledání zůstanou zachována.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteSearch(target.id)
                        deleteCandidate = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.WarnInk, contentColor = ScoutColors.OnWarnInk)
                ) {
                    Text("Smazat")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteCandidate = null }) {
                    Text("Zrušit", color = ScoutColors.InkMuted)
                }
            }
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ScoutColors.PaperBg
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Uložená hledání", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Vyber aktivní hledání — vždy vidíš nabídky jen pro něj. Ostatní hledání se nemíchají.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ScoutColors.InkMuted
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            if (state.profiles.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ScoutColors.CardSurface,
                    border = BorderStroke(1.dp, ScoutColors.CardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "Zatím nemáš žádné uložené hledání.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ScoutColors.InkMuted,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                ) {
                    items(state.profiles, key = { it.id }) { profile ->
                        val isActive = profile.id == state.activeProfile?.id
                        val summary = remember(profile.config) {
                            profile.config.summaryRows()
                                .take(2)
                                .joinToString(" · ") { it.second }
                        }

                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isActive) ScoutColors.ForestLight else ScoutColors.CardSurface
                            ),
                            border = BorderStroke(
                                width = if (isActive) 1.5.dp else 1.dp,
                                color = if (isActive) ScoutColors.ForestPrimary else ScoutColors.CardBorder
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectSearch(profile.id)
                                    onDismiss()
                                }
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        if (isActive) {
                                            Icon(
                                                Icons.Outlined.Check,
                                                contentDescription = "Aktivní",
                                                tint = ScoutColors.ForestDark,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                        }
                                        Text(
                                            text = profile.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (isActive) ScoutColors.ForestDark else ScoutColors.InkPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (isActive) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = ScoutColors.ForestPrimary
                                        ) {
                                            Text(
                                                "Aktivní",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = ScoutColors.OnForestPrimary,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }

                                if (summary.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = summary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ScoutColors.InkMuted,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Spacer(Modifier.height(8.dp))
                                HorizontalDivider(
                                    color = if (isActive) ScoutColors.ForestBorder else ScoutColors.CardBorder
                                )
                                Spacer(Modifier.height(6.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Switch(
                                            checked = profile.backgroundCheckEnabled,
                                            onCheckedChange = { enabled ->
                                                onToggleBackgroundCheck(profile.id, enabled)
                                            },
                                            colors = JobScoutSwitchDefaults.colors()
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = when {
                                                !profile.backgroundCheckEnabled -> "Na pozadí vypnuto"
                                                isActive -> "Na pozadí zapnuto"
                                                else -> "Na pozadí (po výběru)"
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (profile.backgroundCheckEnabled && isActive) ScoutColors.ForestDark else ScoutColors.InkMuted
                                        )
                                    }

                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(
                                            onClick = {
                                                onDismiss()
                                                onEditSearch(profile)
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                        ) {
                                            Icon(
                                                Icons.Outlined.Edit,
                                                contentDescription = null,
                                                tint = ScoutColors.ForestPrimary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text("Upravit", color = ScoutColors.ForestPrimary)
                                        }
                                        if (state.profiles.size > 1) {
                                            IconButton(
                                                onClick = { deleteCandidate = profile },
                                                modifier = Modifier.size(36.dp)
                                            ) {
                                                Icon(
                                                    Icons.Outlined.DeleteOutline,
                                                    contentDescription = "Smazat",
                                                    tint = ScoutColors.WarnInk,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // System saved search "Automatické" — always pinned at the very bottom, read-only
            Spacer(Modifier.height(10.dp))
            val isAutoActive = state.isAutomaticActive
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (isAutoActive) ScoutColors.ForestLight else ScoutColors.CardSurface,
                border = BorderStroke(
                    width = if (isAutoActive) 1.5.dp else 1.dp,
                    color = if (isAutoActive) ScoutColors.ForestPrimary else ScoutColors.CardBorder
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onSelectSearch(ProfileState.AUTOMATIC_SEARCH_ID)
                        onDismiss()
                    }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = if (isAutoActive) ScoutColors.ForestDark else ScoutColors.ForestPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = ProfileState.AUTOMATIC_SEARCH_NAME,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isAutoActive) ScoutColors.ForestDark else ScoutColors.InkPrimary
                            )
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = ScoutColors.ForestLight,
                                border = BorderStroke(1.dp, ScoutColors.ForestBorder)
                            ) {
                                Text(
                                    text = "Podle tvých voleb",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ScoutColors.ForestDark,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text(
                            text = if (learningEnabled) {
                                "Skládá se samo z tvého profilu a voleb ❤️ / ✕."
                            } else {
                                "Učení je vypnuté — zapni ho v Nastavení."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = ScoutColors.InkMuted
                        )
                    }
                    IconButton(
                        onClick = {
                            onDismiss()
                            onInspectAutomaticSearch()
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = "Jak funguje automatické hledání",
                            tint = ScoutColors.ForestPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Button(
                onClick = {
                    onDismiss()
                    onCreateNewSearch()
                },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.ForestPrimary),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Nové hledání")
            }
        }
    }
}

/**
 * Full-screen saved-search editor opened directly from JobsScreen (Edit active search,
 * Edit any search from the sheet, or "+ Nové hledání").
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SavedSearchEditorDialog(
    initialProfile: SearchProfile?,
    portals: List<PortalStateEntity>,
    onTogglePortal: (String, Boolean) -> Unit,
    directCompaniesPack: DirectCompaniesPack?,
    onDismiss: () -> Unit,
    onSave: (editId: String?, name: String, config: FilterConfig, backgroundCheckEnabled: Boolean) -> Unit,
    onParseNaturalLanguageProfile: (suspend (String) -> NaturalLanguageProfilePreview)? = null
) {
    val isNew = initialProfile == null
    var draftName by remember(initialProfile?.id) {
        mutableStateOf(initialProfile?.name ?: "")
    }
    var draftConfig by remember(initialProfile?.id) {
        mutableStateOf(initialProfile?.config ?: FilterConfig.blank())
    }
    var draftBgEnabled by remember(initialProfile?.id) {
        mutableStateOf(initialProfile?.backgroundCheckEnabled ?: true)
    }

    var newPositiveKw by remember { mutableStateOf("") }
    var newNegativeKw by remember { mutableStateOf("") }
    var newBlacklistKw by remember { mutableStateOf("") }
    var mustInput by remember { mutableStateOf("") }
    var niceInput by remember { mutableStateOf("") }
    var dealInput by remember { mutableStateOf("") }

    var showNlDialog by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }

    val updateDraftConfig: ((FilterConfig) -> FilterConfig) -> Unit = { transform ->
        draftConfig = transform(draftConfig)
    }

    if (showNlDialog) {
        NaturalLanguageProfileDialog(
            onDismiss = { showNlDialog = false },
            onSaveProfile = { suggestedName, parsedConfig ->
                if (draftName.isBlank()) {
                    draftName = suggestedName
                }
                draftConfig = parsedConfig
                showNlDialog = false
            },
            confirmLabel = "Použít v editoru",
            onParsePrompt = onParseNaturalLanguageProfile
        )
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("Vymazat všechny filtry?") },
            text = {
                Text("Všechny filtry tohoto hledání se vyčistí na prázdné zadání. Změny se uloží až po kliknutí na Uložit.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        draftConfig = FilterConfig.blank()
                        showResetDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.ForestPrimary)
                ) {
                    Text("Vymazat filtry")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text("Zrušit", color = ScoutColors.InkMuted)
                }
            }
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = ScoutColors.PaperBg
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top bar
                Surface(
                    color = ScoutColors.CardSurface,
                    shadowElevation = 1.dp
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                IconButton(onClick = onDismiss) {
                                    Icon(
                                        Icons.Outlined.Close,
                                        contentDescription = "Zavřít",
                                        tint = ScoutColors.InkPrimary
                                    )
                                }
                                Text(
                                    text = if (isNew) "Nové hledání" else "Upravit hledání",
                                    style = MaterialTheme.typography.titleLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Button(
                                onClick = {
                                    val finalName = draftName.trim().ifEmpty {
                                        initialProfile?.name ?: "Nové hledání"
                                    }
                                    onSave(initialProfile?.id, finalName, draftConfig, draftBgEnabled)
                                    onDismiss()
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.ForestPrimary),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                            ) {
                                Text("Uložit")
                            }
                        }
                        HorizontalDivider(color = ScoutColors.CardBorder)
                    }
                }

                // Scrollable editor body
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(ScoutColors.PaperBg),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // 1. Name, Background Check & Natural Language Helper
                    item {
                        EditorSectionCard(
                            title = "Základní údaje",
                            subtitle = "Pojmenujte si hledání a případně ho rychle předvyplňte českým popisem."
                        ) {
                            OutlinedTextField(
                                value = draftName,
                                onValueChange = { draftName = it.take(50) },
                                label = { Text("Název hledání") },
                                placeholder = { Text("Např. Administrativa Brno, IT Remote...") },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = ScoutColors.ForestPrimary,
                                    unfocusedBorderColor = ScoutColors.CardBorder
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(10.dp))
                            EditorSwitchRow(
                                title = "Kontrolovat automaticky na pozadí",
                                subtitle = if (draftBgEnabled) {
                                    "Plánované kontroly toto hledání zahrnou"
                                } else {
                                    "Kontroly na pozadí jsou pro toto hledání pozastaveny"
                                },
                                checked = draftBgEnabled,
                                onCheckedChange = { draftBgEnabled = it }
                            )
                            Spacer(Modifier.height(10.dp))
                            OutlinedButton(
                                onClick = { showNlDialog = true },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, ScoutColors.ForestPrimary),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    Icons.Outlined.AutoAwesome,
                                    contentDescription = null,
                                    tint = ScoutColors.ForestPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Vyplnit hledání vlastními slovy (česky)", color = ScoutColors.ForestPrimary)
                            }
                        }
                    }

                    // 2. Location, Radius, Home Office
                    item {
                        EditorSectionCard(
                            title = "Lokalita a home office",
                            subtitle = "Kde má práce být, do jaké vzdálenosti a jak moc chceš pracovat z domova."
                        ) {
                            LocalityEditor(draftConfig, updateDraftConfig)
                            HorizontalDivider(color = ScoutColors.CardBorder)
                            RadiusEditor(draftConfig, updateDraftConfig)
                            HorizontalDivider(color = ScoutColors.CardBorder)
                            HomeOfficeEditor(draftConfig, updateDraftConfig)
                        }
                    }

                    // 3. Fields, Employment, Languages, Salary & Other Criteria
                    item {
                        EditorSectionCard(
                            title = "Obor, úvazek, jazyky a mzda",
                            subtitle = "Upřesněte obor, typ smlouvy, požadované jazyky a minimální mzdu."
                        ) {
                            FieldEditor(draftConfig, updateDraftConfig)
                            HorizontalDivider(color = ScoutColors.CardBorder)
                            EmploymentEditor(draftConfig, updateDraftConfig)
                            HorizontalDivider(color = ScoutColors.CardBorder)
                            LanguageEditor(draftConfig, updateDraftConfig)
                            HorizontalDivider(color = ScoutColors.CardBorder)
                            OtherCriteriaEditor(draftConfig, updateDraftConfig)
                        }
                    }

                    // 4. Agencies & Custom Keywords
                    item {
                        EditorSectionCard(
                            title = "Agentury a klíčová slova",
                            subtitle = "Vyřaďte personální agentury, přidejte stopky nebo povinná slova v inzerátu."
                        ) {
                            EditorSwitchRow(
                                title = "Pouze přímý zaměstnavatel (bez agentur)",
                                subtitle = "Vyřadí známé personální agentury a vámi zablokované firmy",
                                checked = draftConfig.excludeAgencies,
                                onCheckedChange = { v -> updateDraftConfig { it.copy(excludeAgencies = v) } }
                            )
                            if (draftConfig.excludeAgencies) {
                                RuleChipListEditor(
                                    label = "Blacklist agentur a firem",
                                    placeholder = "Přidat firmu na blacklist...",
                                    input = newBlacklistKw,
                                    onInput = { newBlacklistKw = it },
                                    items = draftConfig.agencyBlacklist,
                                    onAdd = { kw ->
                                        updateDraftConfig { it.copy(agencyBlacklist = (it.agencyBlacklist + kw.lowercase()).distinct()) }
                                        newBlacklistKw = ""
                                    },
                                    onRemove = { kw ->
                                        updateDraftConfig { it.copy(agencyBlacklist = it.agencyBlacklist - kw) }
                                    },
                                    onClearAll = {
                                        updateDraftConfig { it.copy(agencyBlacklist = emptyList()) }
                                    }
                                )
                            }
                            HorizontalDivider(color = ScoutColors.CardBorder, modifier = Modifier.padding(vertical = 6.dp))
                            RuleChipListEditor(
                                label = "Vlastní vyloučená slova (stopky)",
                                placeholder = "Např. recepce, call centrum, obchod...",
                                input = newNegativeKw,
                                onInput = { newNegativeKw = it },
                                items = draftConfig.customNegativeKeywords,
                                onAdd = { kw ->
                                    updateDraftConfig { it.copy(customNegativeKeywords = (it.customNegativeKeywords + kw).distinct()) }
                                    newNegativeKw = ""
                                },
                                onRemove = { kw ->
                                    updateDraftConfig { it.copy(customNegativeKeywords = it.customNegativeKeywords - kw) }
                                },
                                onClearAll = {
                                    updateDraftConfig { it.copy(customNegativeKeywords = emptyList()) }
                                }
                            )
                            Spacer(Modifier.height(4.dp))
                            RuleChipListEditor(
                                label = "Vlastní požadovaná slova (volitelné)",
                                placeholder = "Inzerát musí obsahovat aspoň jedno...",
                                input = newPositiveKw,
                                onInput = { newPositiveKw = it },
                                items = draftConfig.customPositiveKeywords,
                                onAdd = { kw ->
                                    updateDraftConfig { it.copy(customPositiveKeywords = (it.customPositiveKeywords + kw).distinct()) }
                                    newPositiveKw = ""
                                },
                                onRemove = { kw ->
                                    updateDraftConfig { it.copy(customPositiveKeywords = it.customPositiveKeywords - kw) }
                                },
                                onClearAll = {
                                    updateDraftConfig { it.copy(customPositiveKeywords = emptyList()) }
                                }
                            )
                        }
                    }

                    // 5. Weighted Match Scoring Rules
                    item {
                        EditorSectionCard(
                            title = "Vážená pravidla shody (0–100 %)",
                            subtitle = "Povinná slova (Musí platit), zvýhodněná (Výhoda) a vylučující (Vyloučit)."
                        ) {
                            RuleChipListEditor(
                                label = "Musí platit (povinné)",
                                placeholder = "např. SAP, Excel, účetnictví",
                                input = mustInput,
                                onInput = { mustInput = it },
                                items = draftConfig.mustHaveKeywords,
                                onAdd = { kw ->
                                    updateDraftConfig { it.copy(mustHaveKeywords = (it.mustHaveKeywords + kw).distinct()) }
                                    mustInput = ""
                                },
                                onRemove = { kw ->
                                    updateDraftConfig { it.copy(mustHaveKeywords = it.mustHaveKeywords - kw) }
                                },
                                onClearAll = {
                                    updateDraftConfig { it.copy(mustHaveKeywords = emptyList()) }
                                }
                            )
                            RuleChipListEditor(
                                label = "Výhoda (zvyšuje hodnocení)",
                                placeholder = "např. multisport, flexibilní, angličtina",
                                input = niceInput,
                                onInput = { niceInput = it },
                                items = draftConfig.niceToHaveKeywords,
                                onAdd = { kw ->
                                    updateDraftConfig { it.copy(niceToHaveKeywords = (it.niceToHaveKeywords + kw).distinct()) }
                                    niceInput = ""
                                },
                                onRemove = { kw ->
                                    updateDraftConfig { it.copy(niceToHaveKeywords = it.niceToHaveKeywords - kw) }
                                },
                                onClearAll = {
                                    updateDraftConfig { it.copy(niceToHaveKeywords = emptyList()) }
                                }
                            )
                            RuleChipListEditor(
                                label = "Vyloučit (Deal-breaker)",
                                placeholder = "např. call centrum, směny, MLM",
                                input = dealInput,
                                onInput = { dealInput = it },
                                items = draftConfig.dealBreakerKeywords,
                                onAdd = { kw ->
                                    updateDraftConfig { it.copy(dealBreakerKeywords = (it.dealBreakerKeywords + kw).distinct()) }
                                    dealInput = ""
                                },
                                onRemove = { kw ->
                                    updateDraftConfig { it.copy(dealBreakerKeywords = it.dealBreakerKeywords - kw) }
                                },
                                onClearAll = {
                                    updateDraftConfig { it.copy(dealBreakerKeywords = emptyList()) }
                                }
                            )
                        }
                    }

                    // 6. Enabled Portals
                    item {
                        val portalStateById = remember(portals) { portals.associateBy { it.portalId } }
                        EditorSectionCard(
                            title = "Zapnuté pracovní portály",
                            subtitle = "Vyber, ze kterých českých portálů se mají nabídky stahovat."
                        ) {
                            PortalId.entries.forEachIndexed { idx, portal ->
                                val enabled = portalStateById[portal.id]?.enabled ?: portal.defaultEnabled
                                if (idx > 0) {
                                    HorizontalDivider(color = ScoutColors.CardBorder)
                                }
                                EditorSwitchRow(
                                    title = portal.displayName,
                                    subtitle = portal.shortNoteCz,
                                    checked = enabled,
                                    onCheckedChange = { onTogglePortal(portal.id, it) }
                                )
                            }
                        }
                    }

                    // 7. Direct Company Career Pages
                    if (directCompaniesPack != null) {
                        item {
                            DirectCompaniesSelectorCard(
                                pack = directCompaniesPack,
                                filterConfig = draftConfig,
                                onUpdateFilter = updateDraftConfig
                            )
                        }
                    }

                    // 8. Reset to Defaults
                    item {
                        OutlinedButton(
                            onClick = { showResetDialog = true },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, ScoutColors.CardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                Icons.Outlined.RestartAlt,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = ScoutColors.InkPrimary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Vymazat filtry", color = ScoutColors.InkPrimary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorSectionCard(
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
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = ScoutColors.InkMuted)
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}
