package cz.jobscout.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.unit.dp
import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.ui.PortalWebViewActivity
import cz.jobscout.app.ui.theme.ScoutColors

@Composable
fun FavoritesScreen(
    favorites: List<JobListingEntity>,
    onToggleFavorite: (String) -> Unit,
    onUpdateNote: (String, String) -> Unit
) {
    val context = LocalContext.current

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ScoutColors.PaperBg),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text("Oblíbené nabídky", style = MaterialTheme.typography.headlineMedium)
                Text(
                    text = "Uložené inzeráty s vašimi vlastními poznámkami",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        if (favorites.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = ScoutColors.CardSurface),
                    border = BorderStroke(1.dp, ScoutColors.CardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Zatím nic uloženého", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Klepnutím na srdíčko u libovolné nabídky si ji uložíte sem a můžete si k ní dopsat poznámku (např. kdy jste posílala životopis).",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        } else {
            items(favorites, key = { it.id }) { job ->
                var noteDraft by remember(job.id, job.userNote) { mutableStateOf(job.userNote) }
                val noteDirty = noteDraft != job.userNote

                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = ScoutColors.CardSurface),
                    border = BorderStroke(1.dp, ScoutColors.CardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        context.startActivity(
                                            PortalWebViewActivity.createIntent(context, job.url, job.title)
                                        )
                                    }
                            ) {
                                Text(job.title, style = MaterialTheme.typography.titleLarge)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = buildString {
                                        append(job.company.ifBlank { "Zaměstnavatel neuveden" })
                                        if (job.location.isNotBlank()) append(" · ${job.location}")
                                    },
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                            IconButton(onClick = { onToggleFavorite(job.id) }) {
                                Icon(
                                    Icons.Filled.Favorite,
                                    contentDescription = "Odebrat z oblíbených",
                                    tint = ScoutColors.ForestPrimary
                                )
                            }
                        }

                        if (job.hasHomeOffice || job.salaryText.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (job.hasHomeOffice) {
                                    BenefitBadge("Home office", ScoutColors.ForestLight, ScoutColors.ForestDark, Color(0xFFC7E6D8))
                                }
                                if (job.salaryText.isNotBlank()) {
                                    BenefitBadge(job.salaryText, ScoutColors.SalaryBg, ScoutColors.SalaryInk, ScoutColors.SalaryBorder)
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = noteDraft,
                            onValueChange = { noteDraft = it },
                            label = { Text("Vlastní poznámka") },
                            placeholder = { Text("Např. posláno CV v pondělí, příjemný popis...") },
                            minLines = 2,
                            maxLines = 4,
                            shape = RoundedCornerShape(10.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = ScoutColors.ForestPrimary,
                                unfocusedBorderColor = ScoutColors.CardBorder
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (noteDirty) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(onClick = { onUpdateNote(job.id, noteDraft.trim()) }) {
                                    Text("Uložit poznámku", color = ScoutColors.ForestPrimary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
