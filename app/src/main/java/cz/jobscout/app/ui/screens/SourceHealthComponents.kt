package cz.jobscout.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cz.jobscout.app.data.db.SourceHealthEntity
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.data.model.SourceCooldownOption
import cz.jobscout.app.data.model.SourceHealthState
import cz.jobscout.app.domain.packs.DirectCompaniesPack
import cz.jobscout.app.ui.theme.ScoutColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val COOLDOWN_TIME_FMT: DateTimeFormatter =
    DateTimeFormatter.ofPattern("d. M. HH:mm").withZone(ZoneId.systemDefault())

fun formatCooldownLabel(cooldownUntilAt: Long): String = when {
    cooldownUntilAt == Long.MAX_VALUE -> "do ručního obnovení"
    cooldownUntilAt > System.currentTimeMillis() ->
        "do ${COOLDOWN_TIME_FMT.format(Instant.ofEpochMilli(cooldownUntilAt))}"
    else -> "připraveno k pokusu"
}

/**
 * Dedicated error notice card surfaced on Nabídky / Portály when one or more sources
 * stopped working, hit 403/429/CAPTCHA, or suffered layout drift.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SourceErrorNoticeCard(
    problematicSources: List<SourceHealthEntity>,
    onRetrySource: (String) -> Unit,
    onDisableSource: (String) -> Unit,
    onSolveVerification: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (problematicSources.isEmpty()) return

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = ScoutColors.WarnBg),
        border = BorderStroke(1.dp, ScoutColors.WarnInk.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = when (problematicSources.size) {
                    1 -> "1 zdroj dočasně nefunguje"
                    2, 3, 4 -> "${problematicSources.size} zdroje dočasně nefungují"
                    else -> "${problematicSources.size} zdrojů dočasně nefunguje"
                },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = ScoutColors.WarnInk
            )
            Text(
                text = "Aby aplikace neplýtvala baterií ani daty, nefunkční zdroje jsou automaticky pozastaveny.",
                style = MaterialTheme.typography.bodySmall,
                color = ScoutColors.WarnInk
            )

            problematicSources.take(4).forEach { src ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ScoutColors.CardSurface,
                    border = BorderStroke(1.dp, ScoutColors.CardBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val state = SourceHealthState.fromName(src.state)
                        Text(
                            text = "${src.sourceName} · ${state.labelCz}",
                            style = MaterialTheme.typography.titleSmall,
                            color = ScoutColors.InkPrimary
                        )
                        val reason = src.lastErrorMessage.ifBlank { src.lastFailureReason }
                        Text(
                            text = buildString {
                                append(reason)
                                if (state == SourceHealthState.PAUSED_COOLDOWN) {
                                    append(" (pozastaveno ")
                                    append(formatCooldownLabel(src.cooldownUntilAt))
                                    append(")")
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = ScoutColors.InkMuted
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (onSolveVerification != null && PortalId.fromId(src.sourceId) != null) {
                                androidx.compose.material3.Button(
                                    onClick = { onSolveVerification(src.sourceId) },
                                    shape = RoundedCornerShape(10.dp),
                                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                        containerColor = ScoutColors.ForestPrimary
                                    )
                                ) {
                                    Text("Vyřešit ověření")
                                }
                            }
                            OutlinedButton(
                                onClick = { onRetrySource(src.sourceId) },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, ScoutColors.ForestPrimary)
                            ) {
                                Text("Zkusit znovu", color = ScoutColors.ForestPrimary)
                            }
                            TextButton(onClick = { onDisableSource(src.sourceId) }) {
                                Text("Vypnout zdroj", color = ScoutColors.WarnInk)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Settings card: configurable per-source cooldown duration (6 h / 24 h / 72 h / manual)
 * + live source health table with Zkusit znovu / Vypnout actions.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SourceHealthSettingsCard(
    cooldownOption: SourceCooldownOption,
    onSelectCooldown: (SourceCooldownOption) -> Unit,
    sourceHealth: List<SourceHealthEntity>,
    onRetrySource: (String) -> Unit,
    onDisableSource: (String) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = ScoutColors.CardSurface),
        border = BorderStroke(1.dp, ScoutColors.CardBorder)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Stav zdrojů a doba pozastavení",
                style = MaterialTheme.typography.titleMedium,
                color = ScoutColors.InkPrimary
            )
            Text(
                text = "Když některý portál nebo firemní web přestane fungovat, automaticky se na zvolenou dobu přeskočí.",
                style = MaterialTheme.typography.bodySmall,
                color = ScoutColors.InkMuted
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SourceCooldownOption.entries.forEach { option ->
                    val selected = option == cooldownOption
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectCooldown(option) },
                        label = { Text(option.labelCz) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ScoutColors.ForestLight,
                            selectedLabelColor = ScoutColors.ForestPrimary
                        )
                    )
                }
            }

            if (sourceHealth.isNotEmpty()) {
                HorizontalDivider(color = ScoutColors.CardBorder)
                sourceHealth.forEach { src ->
                    val state = SourceHealthState.fromName(src.state)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${src.sourceName} (v${src.parserVersion})",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = ScoutColors.InkPrimary
                            )
                            Text(
                                text = buildString {
                                    append(state.labelCz)
                                    append(" · OK ${src.totalSuccesses}× / chyby ${src.totalFailures}×")
                                    if (state == SourceHealthState.PAUSED_COOLDOWN) {
                                        append(" · ")
                                        append(formatCooldownLabel(src.cooldownUntilAt))
                                    }
                                    if (src.lastErrorMessage.isNotBlank() && state != SourceHealthState.HEALTHY) {
                                        append("\n")
                                        append(src.lastErrorMessage)
                                    }
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (state == SourceHealthState.HEALTHY) ScoutColors.InkMuted else ScoutColors.WarnInk
                            )
                        }
                        if (state != SourceHealthState.HEALTHY) {
                            TextButton(onClick = { onRetrySource(src.sourceId) }) {
                                Text("Zkusit znovu", color = ScoutColors.ForestPrimary)
                            }
                        } else {
                            TextButton(onClick = { onDisableSource(src.sourceId) }) {
                                Text("Vypnout", color = ScoutColors.InkMuted)
                            }
                        }
                    }
                }
            } else {
                Text(
                    text = "Zatím neproběhla žádná kontrola zdrojů.",
                    style = MaterialTheme.typography.bodySmall,
                    color = ScoutColors.InkMuted
                )
            }
        }
    }
}

/**
 * Sector-organized selector for direct company career pages (direct-companies-cz.json).
 * Persisted in the active SearchProfile's FilterConfig (enabledDirectSectors / enabledDirectCompanies).
 */
@Composable
fun DirectCompaniesSelectorCard(
    pack: DirectCompaniesPack?,
    filterConfig: FilterConfig,
    onUpdateFilter: ((FilterConfig) -> FilterConfig) -> Unit
) {
    if (pack == null) return

    var expandedSectorId by remember { mutableStateOf<String?>(null) }
    val selectedSectors = filterConfig.enabledDirectSectors.toSet()
    val selectedCompanies = filterConfig.enabledDirectCompanies.toSet()
    val activeCount = pack.resolveSelectedCompanies(selectedSectors, selectedCompanies).size

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = ScoutColors.CardSurface),
        border = BorderStroke(1.dp, ScoutColors.CardBorder)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Přímé kariérní stránky firem",
                style = MaterialTheme.typography.titleMedium,
                color = ScoutColors.InkPrimary
            )
            Text(
                text = "Vyhledávejte přímo na webech největších českých zaměstnavatelů podle oboru. Aktivní firmy v profilu: $activeCount z ${pack.companies.count { it.enabled }}.",
                style = MaterialTheme.typography.bodySmall,
                color = ScoutColors.InkMuted
            )

            pack.sectors.forEach { sector ->
                val companiesInSector = pack.companiesInSector(sector.id)
                val availableCount = companiesInSector.count { it.enabled }
                val sectorChecked = sector.id in selectedSectors
                val individualInSector = companiesInSector.count { it.enabled && it.id in selectedCompanies }
                val isExpanded = expandedSectorId == sector.id

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ScoutColors.PaperBg,
                    border = BorderStroke(1.dp, ScoutColors.CardBorder)
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    expandedSectorId = if (isExpanded) null else sector.id
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = sector.labelCs,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = ScoutColors.InkPrimary
                                )
                                Text(
                                    text = when {
                                        sectorChecked -> "Všech $availableCount ověřených firem v sektoru"
                                        individualInSector > 0 -> "Vybráno $individualInSector z $availableCount firem · klepnutím rozbalíte"
                                        else -> "$availableCount ověřených firem · klepnutím vyberete jednotlivé"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ScoutColors.InkMuted
                                )
                            }
                            Switch(
                                checked = sectorChecked,
                                onCheckedChange = { checked ->
                                    onUpdateFilter { cfg ->
                                        val next = if (checked) {
                                            (cfg.enabledDirectSectors + sector.id).distinct()
                                        } else {
                                            cfg.enabledDirectSectors - sector.id
                                        }
                                        cfg.copy(enabledDirectSectors = next)
                                    }
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = ScoutColors.CardSurface,
                                    checkedTrackColor = ScoutColors.ForestPrimary
                                )
                            )
                        }

                        if (isExpanded) {
                            Spacer(Modifier.height(6.dp))
                            HorizontalDivider(color = ScoutColors.CardBorder)
                            companiesInSector.forEach { comp ->
                                val compChecked = sectorChecked || comp.id in selectedCompanies
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = comp.enabled && compChecked,
                                        enabled = comp.enabled && !sectorChecked,
                                        onCheckedChange = { checked ->
                                            onUpdateFilter { cfg ->
                                                val next = if (checked) {
                                                    (cfg.enabledDirectCompanies + comp.id).distinct()
                                                } else {
                                                    cfg.enabledDirectCompanies - comp.id
                                                }
                                                cfg.copy(enabledDirectCompanies = next)
                                            }
                                        },
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = ScoutColors.ForestPrimary
                                        )
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = comp.name,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (comp.enabled) ScoutColors.InkPrimary else ScoutColors.InkMuted
                                        )
                                        if (!comp.enabled) {
                                            Text(
                                                text = "Dočasně nedostupné (ochrana proti botům HTTP 403)",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = ScoutColors.WarnInk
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
    }
}
