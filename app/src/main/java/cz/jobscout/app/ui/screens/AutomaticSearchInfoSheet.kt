package cz.jobscout.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cz.jobscout.app.data.db.LearnedPreferenceEntity
import cz.jobscout.app.data.db.UserProfileEntity
import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.data.model.WorkProfileSnapshot
import cz.jobscout.app.data.model.toWorkProfileSnapshot
import cz.jobscout.app.domain.ai.ActiveEngineResolution
import cz.jobscout.app.domain.ai.AiTaskExecutors
import cz.jobscout.app.domain.learning.PreferenceLearningEngine
import cz.jobscout.app.ui.theme.JobScoutSwitchDefaults
import cz.jobscout.app.ui.theme.AiBadgeColors
import cz.jobscout.app.ui.theme.ScoutColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AutomaticSearchInfoSheet(
    userProfile: UserProfileEntity?,
    learned: LearnedPreferenceEntity?,
    settings: AppSettings,
    activeAiResolution: ActiveEngineResolution,
    onUpdateLearningSettings: (learningEnabled: Boolean, learningAffectsManual: Boolean) -> Unit,
    onResetLearned: () -> Unit,
    onOpenUserProfile: () -> Unit,
    onRefreshAiTasteProfile: suspend () -> AiTaskExecutors.AiTasteProfileResult,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val workProfile = userProfile?.toWorkProfileSnapshot() ?: WorkProfileSnapshot.EMPTY
    val summary = remember(workProfile, learned) {
        PreferenceLearningEngine.summarizeAutomaticSearch(workProfile, learned)
    }

    var confirmReset by remember { mutableStateOf(false) }
    var isRefreshingAi by remember { mutableStateOf(false) }
    var aiStatusNote by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ScoutColors.CardSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = ScoutColors.ForestPrimary,
                    modifier = Modifier.size(24.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Automatické hledání",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = ScoutColors.InkPrimary
                    )
                    Text(
                        text = summary.provenanceLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = ScoutColors.ForestDark
                    )
                }
            }

            Text(
                text = "Automatické hledání skládá filtr samo podle tvého pracovního profilu a toho, co označuješ ❤️ Zajímá mě nebo ✕ Nezajímá. Všechno se počítá lokálně v telefonu — nic se bez tvého svolení nikam neposílá.",
                style = MaterialTheme.typography.bodyMedium,
                color = ScoutColors.InkMuted
            )

            // Stats strip
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = ScoutColors.PaperBg,
                border = BorderStroke(1.dp, ScoutColors.CardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("Pozitivní signály (❤️)", style = MaterialTheme.typography.labelSmall, color = ScoutColors.InkMuted)
                        Text(summary.positiveCount.toString(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = ScoutColors.ForestDark)
                    }
                    Column {
                        Text("Odmítnuté (✕)", style = MaterialTheme.typography.labelSmall, color = ScoutColors.InkMuted)
                        Text(summary.negativeCount.toString(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = ScoutColors.InkPrimary)
                    }
                    Column {
                        Text("Pracovní profil", style = MaterialTheme.typography.labelSmall, color = ScoutColors.InkMuted)
                        Text(
                            if (workProfile.hasWorkData()) "Aktivní" else "Nevyplněný",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (workProfile.hasWorkData()) ScoutColors.ForestDark else ScoutColors.InkMuted
                        )
                    }
                }
            }

            if (summary.hasEnoughSignals) {
                Text(
                    text = "Odvozená kritéria (jen pro čtení)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = ScoutColors.InkPrimary
                )

                if (summary.topFields.isNotEmpty()) {
                    CriteriaChipGroup("Obory", summary.topFields.map { it.label })
                }
                if (summary.topKeywords.isNotEmpty()) {
                    CriteriaChipGroup("Klíčová slova", summary.topKeywords)
                }
                if (summary.topLocations.isNotEmpty()) {
                    CriteriaChipGroup("Lokality", summary.topLocations)
                }
                if (summary.profileSkills.isNotEmpty()) {
                    CriteriaChipGroup("Dovednosti z profilu", summary.profileSkills)
                }
                if (summary.profileLicenses.isNotEmpty()) {
                    CriteriaChipGroup("Oprávnění", summary.profileLicenses)
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = ScoutColors.PaperBg,
                    border = BorderStroke(1.dp, ScoutColors.CardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Práce z domova: " + summary.remotePreferenceLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = ScoutColors.InkPrimary
                        )
                        Text(
                            text = "Orientační min. mzda: " + (summary.typicalMinSalary?.let { "%,d Kč".format(it).replace(',', ' ') } ?: "Bez omezení"),
                            style = MaterialTheme.typography.bodySmall,
                            color = ScoutColors.InkPrimary
                        )
                    }
                }

                if (summary.aiTasteSummary.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = AiBadgeColors.Bg,
                        border = BorderStroke(1.dp, AiBadgeColors.Border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "✦ Shrnutí preferencí od AI",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = AiBadgeColors.Ink
                            )
                            Text(
                                text = summary.aiTasteSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = ScoutColors.InkPrimary
                            )
                        }
                    }
                }

                if (activeAiResolution.ready) {
                    OutlinedButton(
                        onClick = {
                            if (isRefreshingAi) return@OutlinedButton
                            isRefreshingAi = true
                            aiStatusNote = ""
                            scope.launch {
                                val res = onRefreshAiTasteProfile()
                                isRefreshingAi = false
                                aiStatusNote = if (res.summaryCz.isNotBlank()) {
                                    "Shrnutí preferencí aktualizováno pomocí AI."
                                } else {
                                    res.errorCz.ifBlank { "AI shrnutí se nepodařilo vytvořit." }
                                }
                            }
                        },
                        border = BorderStroke(1.dp, AiBadgeColors.Border),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isRefreshingAi) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = AiBadgeColors.Ink)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text("✦ Obnovit vkusový profil pomocí AI", color = AiBadgeColors.Ink)
                    }
                    if (aiStatusNote.isNotBlank()) {
                        Text(aiStatusNote, style = MaterialTheme.typography.bodySmall, color = ScoutColors.InkMuted)
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ScoutColors.ForestLight,
                    border = BorderStroke(1.dp, ScoutColors.ForestBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Zatím tě neznám — vyplň krátký profil nebo označ ❤️ alespoň 3 nabídky a Automatické hledání ti začne vybírat pozice na míru.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = ScoutColors.ForestDark
                        )
                        Button(
                            onClick = {
                                onDismiss()
                                onOpenUserProfile()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.ForestPrimary),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Outlined.PersonOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Vyplnit profil")
                        }
                    }
                }
            }

            HorizontalDivider(color = ScoutColors.CardBorder)

            // Quick settings switches
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Zapnout učení a Automatické hledání",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = ScoutColors.InkPrimary
                    )
                    Text(
                        text = "Vyhodnocuje tvé ❤️ a ✕ volby lokálně v telefonu.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ScoutColors.InkMuted
                    )
                }
                Switch(
                    checked = settings.learningEnabled,
                    onCheckedChange = { enabled ->
                        onUpdateLearningSettings(enabled, settings.learningAffectsManualSearchRanking)
                    },
                    colors = JobScoutSwitchDefaults.colors()
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Upravovat pořadí i v ručních hledáních",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = ScoutColors.InkPrimary
                    )
                    Text(
                        text = "Posouvá lépe padnoucí nabídky výš bez změny tvrdých pravidel.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ScoutColors.InkMuted
                    )
                }
                Switch(
                    checked = settings.learningAffectsManualSearchRanking,
                    enabled = settings.learningEnabled,
                    onCheckedChange = { manual ->
                        onUpdateLearningSettings(settings.learningEnabled, manual)
                    },
                    colors = JobScoutSwitchDefaults.colors()
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onOpenUserProfile()
                    },
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, ScoutColors.ForestPrimary),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Upravit profil", color = ScoutColors.ForestPrimary)
                }
                OutlinedButton(
                    onClick = { confirmReset = true },
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, ScoutColors.WarnBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp), tint = ScoutColors.WarnInk)
                    Spacer(Modifier.width(4.dp))
                    Text("Smazat učení", color = ScoutColors.WarnInk)
                }
            }

            Spacer(Modifier.height(14.dp))
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Smazat naučená data?") },
            text = {
                Text("Vymaže se historie ❤️/✕ pro učení i odvozené váhy. Všechny nabídky v záložce V procesu zůstanou nedotčené.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmReset = false
                        onResetLearned()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.WarnInk)
                ) {
                    Text("Smazat")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) {
                    Text("Zrušit")
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CriteriaChipGroup(title: String, items: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = ScoutColors.InkMuted
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items.forEach { item ->
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = ScoutColors.ForestLight,
                    border = BorderStroke(1.dp, ScoutColors.ForestBorder)
                ) {
                    Text(
                        text = item,
                        style = MaterialTheme.typography.labelMedium,
                        color = ScoutColors.ForestDark,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}
