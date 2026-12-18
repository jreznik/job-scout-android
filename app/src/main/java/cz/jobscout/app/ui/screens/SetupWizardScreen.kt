package cz.jobscout.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.FilterPreset
import cz.jobscout.app.data.model.SearchProfile
import cz.jobscout.app.domain.ai.NaturalLanguageProfilePreview
import cz.jobscout.app.ui.theme.ScoutColors

/** Pure wizard state (unit-testable without Android). */
data class WizardState(
    val step: Int = 0,
    val name: String = "",
    val preset: FilterPreset? = null,
    val config: FilterConfig = FilterConfig.blank(),
    val editingProfileId: String? = null
) {
    val isEditing: Boolean get() = editingProfileId != null
    val isLast: Boolean get() = step == STEP_COUNT - 1

    fun next(): WizardState = copy(step = (step + 1).coerceAtMost(STEP_COUNT - 1))
    fun back(): WizardState = copy(step = (step - 1).coerceAtLeast(0))

    fun choosePreset(p: FilterPreset): WizardState = copy(
        preset = p,
        config = p.config(),
        name = if (name.isBlank() || FilterPreset.entries.any { it.suggestedName == name }) p.suggestedName else name
    )

    fun update(transform: (FilterConfig) -> FilterConfig): WizardState = copy(config = transform(config))

    /** Step 1 requires a name and (for a new profile) a chosen start. */
    fun canProceed(): Boolean = step != 0 || (name.isNotBlank() && (isEditing || preset != null))

    /** Result to persist: name + config. New profiles are always added, never overwrite. */
    fun result(): Pair<String, FilterConfig> = name.trim().ifBlank { "Nové hledání" } to config

    companion object {
        const val STEP_COUNT = 8
        val STEP_TITLES = listOf(
            "Profil a začátek",
            "Lokalita – kraje a města",
            "Bydliště a dojezd",
            "Home office a kombinace",
            "Obor / typ pozice",
            "Úvazek a jazyk inzerátu",
            "Další kritéria",
            "Shrnutí a uložení"
        )

        fun forNew(): WizardState = WizardState()

        fun forEdit(profile: SearchProfile): WizardState =
            WizardState(step = 0, name = profile.name, preset = null, config = profile.config, editingProfileId = profile.id)
    }
}

@Composable
fun SetupWizardScreen(
    initial: WizardState,
    canSkip: Boolean,
    onFinish: (editingProfileId: String?, name: String, config: FilterConfig) -> Unit,
    onCancel: () -> Unit,
    onParseNaturalLanguageProfile: (suspend (String) -> NaturalLanguageProfilePreview)? = null
) {
    var step by rememberSaveable { mutableIntStateOf(initial.step) }
    var name by rememberSaveable { mutableStateOf(initial.name) }
    var presetId by rememberSaveable { mutableStateOf(initial.preset?.id) }
    var configRaw by rememberSaveable { mutableStateOf(initial.config.serialize()) }

    val config = remember(configRaw) { FilterConfig.deserialize(configRaw) }
    val state = WizardState(step, name, presetId?.let { id -> FilterPreset.entries.firstOrNull { it.id == id } }, config, initial.editingProfileId)

    fun apply(s: WizardState) {
        step = s.step
        name = s.name
        presetId = s.preset?.id
        configRaw = s.config.serialize()
    }

    BackHandler {
        if (step > 0) step -= 1 else if (canSkip || state.isEditing) onCancel()
    }

    val onChange: ((FilterConfig) -> FilterConfig) -> Unit = { t -> configRaw = t(config).serialize() }
    var showNlDialog by remember { mutableStateOf(false) }

    if (showNlDialog) {
        NaturalLanguageProfileDialog(
            onDismiss = { showNlDialog = false },
            onSaveProfile = { suggestedName, parsedConfig ->
                name = suggestedName
                presetId = FilterPreset.entries.last().id
                configRaw = parsedConfig.serialize()
                showNlDialog = false
            },
            confirmLabel = "Použít v průvodci",
            onParsePrompt = onParseNaturalLanguageProfile
        )
    }

    Column(modifier = Modifier.fillMaxSize().background(ScoutColors.PaperBg)) {
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (state.isEditing) "Upravit profil" else "Průvodce nastavením",
                        style = MaterialTheme.typography.headlineMedium
                    )
                    Text(
                        "Krok ${step + 1} z ${WizardState.STEP_COUNT} · ${WizardState.STEP_TITLES[step]}",
                        style = MaterialTheme.typography.bodyMedium, color = ScoutColors.InkMuted
                    )
                }
                if (canSkip || state.isEditing || step > 0) {
                    TextButton(onClick = onCancel) {
                        Text(if (state.isEditing) "Zrušit" else if (canSkip) "Přeskočit" else "Zavřít", color = ScoutColors.InkMuted)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { (step + 1f) / WizardState.STEP_COUNT },
                modifier = Modifier.fillMaxWidth().height(6.dp),
                color = ScoutColors.ForestPrimary,
                trackColor = ScoutColors.CardBorder
            )
        }

        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = ScoutColors.CardSurface),
                border = BorderStroke(1.dp, ScoutColors.CardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    when (step) {
                        0 -> {
                            OutlinedTextField(
                                value = name,
                                onValueChange = { name = it.take(40) },
                                label = { Text("Název profilu hledání") },
                                placeholder = { Text("Např. Administrativa Brno") },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(12.dp))
                            if (state.isEditing) {
                                Text("Upravujete existující profil. Ostatní profily zůstanou beze změny.", style = MaterialTheme.typography.bodyMedium)
                                summaryRowsOf(config)
                            } else {
                                OutlinedButton(
                                    onClick = { showNlDialog = true },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("✦ Popiš hledání vlastními slovy (AI / pravidla)", color = ScoutColors.ForestPrimary)
                                }
                                Spacer(Modifier.height(10.dp))
                                EditorLabel("Nebo vyberte šablonu", "Šablona je jen volitelný začátek — vše lze dále libovolně upravit.")
                                FilterPreset.entries.forEach { p ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                                    ) {
                                        RadioButton(
                                            selected = state.preset == p,
                                            onClick = { apply(state.choosePreset(p)) }
                                        )
                                        Column {
                                            Text(p.label, style = MaterialTheme.typography.titleMedium)
                                            Text(
                                                when (p) {
                                                    FilterPreset.BLANK -> "Prázdné hledání bez omezení, nastavíte si vše sami."
                                                    FilterPreset.FRIEND_BRNO_ADMIN -> "Volitelná šablona: Brno a okolí, s Home office celý Jihomoravský kraj."
                                                    FilterPreset.REMOTE_FINANCE -> "Volitelná šablona: finance na dálku / hybrid, celá ČR."
                                                },
                                                style = MaterialTheme.typography.bodyMedium, color = ScoutColors.InkMuted
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "Průvodce vždy vytvoří nový profil hledání.",
                                    style = MaterialTheme.typography.bodyMedium, color = ScoutColors.InkMuted
                                )
                            }
                        }
                        1 -> LocalityEditor(config, onChange)
                        2 -> RadiusEditor(config, onChange)
                        3 -> HomeOfficeEditor(config, onChange)
                        4 -> FieldEditor(config, onChange)
                        5 -> {
                            EmploymentEditor(config, onChange)
                            Spacer(Modifier.height(10.dp))
                            LanguageEditor(config, onChange)
                        }
                        6 -> OtherCriteriaEditor(config, onChange)
                        else -> {
                            OutlinedTextField(
                                value = name,
                                onValueChange = { name = it.take(40) },
                                label = { Text("Název profilu") },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(10.dp))
                            summaryRowsOf(config)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "Vše lze kdykoli změnit v Nastavení nebo přes „Upravit profil“.",
                                style = MaterialTheme.typography.bodyMedium, color = ScoutColors.InkMuted
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        Row(
            modifier = Modifier.fillMaxWidth().background(ScoutColors.CardSurface).padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = { if (step > 0) step -= 1 else onCancel() },
                enabled = step > 0 || canSkip || state.isEditing,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            ) { Text(if (step > 0) "Zpět" else "Zrušit") }
            Button(
                onClick = {
                    if (state.isLast) {
                        val (n, c) = state.result()
                        onFinish(initial.editingProfileId, n, c)
                    } else step += 1
                },
                enabled = state.canProceed(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.ForestPrimary),
                modifier = Modifier.weight(1.4f)
            ) {
                Text(
                    when {
                        !state.isLast -> "Další"
                        state.isEditing -> "Uložit změny"
                        else -> "Uložit a zobrazit nabídky"
                    }
                )
            }
        }
    }
}

@Composable
private fun summaryRowsOf(config: FilterConfig) {
    Column {
        config.summaryRows().forEach { (k, v) -> SummaryLine(k, v) }
    }
}
