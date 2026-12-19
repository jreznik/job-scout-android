package cz.jobscout.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AssignmentTurnedIn
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cz.jobscout.app.data.model.ProcessFilter
import cz.jobscout.app.data.model.ProcessSortOption
import cz.jobscout.app.domain.process.ProcessItem
import cz.jobscout.app.domain.process.ProcessTrackerEngine
import cz.jobscout.app.ui.theme.ScoutColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProcessScreen(
    items: List<ProcessItem>,
    onOpenProcessDetail: (String) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var selectedFilterName by rememberSaveable { mutableStateOf(ProcessFilter.ACTIVE.name) }
    var selectedSortName by rememberSaveable { mutableStateOf(ProcessSortOption.NEXT_EVENT.name) }
    var sortMenuExpanded by remember { mutableStateOf(false) }

    val selectedFilter = remember(selectedFilterName) {
        ProcessFilter.entries.firstOrNull { it.name == selectedFilterName } ?: ProcessFilter.ACTIVE
    }
    val selectedSort = remember(selectedSortName) {
        ProcessSortOption.entries.firstOrNull { it.name == selectedSortName } ?: ProcessSortOption.NEXT_EVENT
    }

    val counts = remember(items) { ProcessTrackerEngine.countByFilter(items) }
    val filteredSorted = remember(items, selectedFilter, query, selectedSort) {
        val filtered = ProcessTrackerEngine.filterItems(items, selectedFilter, query)
        ProcessTrackerEngine.sortItems(filtered, selectedSort)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ScoutColors.PaperBg),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "V procesu",
                        style = MaterialTheme.typography.headlineMedium,
                        color = ScoutColors.InkPrimary
                    )
                    val activeCount = counts[ProcessFilter.ACTIVE] ?: 0
                    val subtitle = when {
                        items.isEmpty() -> "Přehled nabídek, u kterých už něco řešíš"
                        activeCount == 1 -> "1 aktivní nabídka v běhu"
                        activeCount in 2..4 -> "$activeCount aktivní nabídky v běhu"
                        else -> "$activeCount aktivních nabídek v běhu"
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = ScoutColors.InkMuted
                    )
                }

                Box {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = ScoutColors.CardSurface,
                        border = BorderStroke(1.dp, ScoutColors.CardBorder),
                        modifier = Modifier.clickable { sortMenuExpanded = true }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Outlined.SwapVert,
                                contentDescription = "Řazení",
                                tint = ScoutColors.ForestPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = selectedSort.labelCz,
                                style = MaterialTheme.typography.labelMedium,
                                color = ScoutColors.InkPrimary,
                                maxLines = 1
                            )
                            Icon(
                                Icons.Outlined.KeyboardArrowDown,
                                contentDescription = null,
                                tint = ScoutColors.InkMuted,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    DropdownMenu(
                        expanded = sortMenuExpanded,
                        onDismissRequest = { sortMenuExpanded = false }
                    ) {
                        ProcessSortOption.entries.forEach { opt ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = opt.labelCz,
                                        fontWeight = if (opt == selectedSort) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (opt == selectedSort) ScoutColors.ForestPrimary else ScoutColors.InkPrimary
                                    )
                                },
                                onClick = {
                                    selectedSortName = opt.name
                                    sortMenuExpanded = false
                                }
                            )
                        }
                    }
                }
            }
        }

        if (items.isNotEmpty()) {
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Hledat firmu, pozici nebo kontakt…") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Vymazat hledání")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = ScoutColors.CardSurface,
                        unfocusedContainerColor = ScoutColors.CardSurface,
                        focusedBorderColor = ScoutColors.ForestPrimary,
                        unfocusedBorderColor = ScoutColors.Outline
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ProcessFilter.entries, key = { it.name }) { filter ->
                        val count = counts[filter] ?: 0
                        FilterChip(
                            selected = selectedFilter == filter,
                            onClick = { selectedFilterName = filter.name },
                            label = { Text(filter.labelCz + " (" + count + ")") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ScoutColors.ForestLight,
                                selectedLabelColor = ScoutColors.ForestDark
                            )
                        )
                    }
                }
            }
        }

        if (items.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = ScoutColors.CardSurface),
                    border = BorderStroke(1.dp, ScoutColors.CardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Outlined.AssignmentTurnedIn,
                            contentDescription = null,
                            tint = ScoutColors.ForestPrimary,
                            modifier = Modifier.size(30.dp)
                        )
                        Text(
                            text = "Zatím tu nic nemáš",
                            style = MaterialTheme.typography.titleMedium,
                            color = ScoutColors.InkPrimary
                        )
                        Text(
                            text = "Klepni na ❤️ u libovolné nabídky a sleduj tady celý průběh — od poslání CV přes kola pohovorů až po nástup.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = ScoutColors.InkMuted
                        )
                    }
                }
            }
        } else if (filteredSorted.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = ScoutColors.CardSurface),
                    border = BorderStroke(1.dp, ScoutColors.CardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "V tomhle výběru nic není",
                            style = MaterialTheme.typography.titleMedium,
                            color = ScoutColors.InkPrimary
                        )
                        Text(
                            text = "Zkus přepnout filtr fáze nebo upravit vyhledávaný výraz.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = ScoutColors.InkMuted
                        )
                    }
                }
            }
        } else {
            items(filteredSorted, key = { it.job.id }) { item ->
                ProcessCard(
                    item = item,
                    onClick = { onOpenProcessDetail(item.job.id) }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProcessCard(
    item: ProcessItem,
    onClick: () -> Unit
) {
    val stageColors = ScoutColors.stageColors(item.stage)
    val subtitle = remember(item) { ProcessTrackerEngine.formatCardSubtitleCz(item) }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = ScoutColors.CardSurface),
        border = BorderStroke(1.dp, ScoutColors.CardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.job.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = ScoutColors.InkPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = item.job.company.ifBlank { "Zaměstnavatel neuveden" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = ScoutColors.InkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(10.dp))
                BenefitBadge(
                    text = item.stageDisplayLabelCz,
                    bg = stageColors.bg,
                    ink = stageColors.ink,
                    border = stageColors.border
                )
            }

            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (item.nextUpcomingRound != null && !item.stage.isClosed) FontWeight.SemiBold else FontWeight.Normal,
                color = if (item.nextUpcomingRound != null && !item.stage.isClosed) ScoutColors.ForestPrimary else ScoutColors.InkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (item.application.notes.isNotBlank()) {
                Text(
                    text = item.application.notes.trim(),
                    style = MaterialTheme.typography.bodySmall,
                    color = ScoutColors.InkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
