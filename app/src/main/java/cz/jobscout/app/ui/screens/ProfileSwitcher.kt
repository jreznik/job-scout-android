package cz.jobscout.app.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cz.jobscout.app.data.model.ProfileState
import cz.jobscout.app.ui.theme.ScoutColors

/** Horizontal chips to switch the active saved search profile, plus "+ Nové hledání". */
@Composable
fun ProfileSwitcher(
    state: ProfileState,
    onSwitch: (String) -> Unit,
    onNewProfile: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeId = state.activeProfile?.id
    Row(
        modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        state.profiles.forEach { p ->
            FilterChip(
                selected = p.id == activeId,
                onClick = { if (p.id != activeId) onSwitch(p.id) },
                label = { Text(p.name) },
                shape = RoundedCornerShape(20.dp),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = ScoutColors.ForestPrimary,
                    selectedLabelColor = androidx.compose.ui.graphics.Color.White,
                    containerColor = ScoutColors.CardSurface
                )
            )
        }
        FilterChip(
            selected = false,
            onClick = onNewProfile,
            label = { Text("+ Nové hledání", color = ScoutColors.ForestPrimary) },
            shape = RoundedCornerShape(20.dp)
        )
    }
}

/** Management of saved profiles in Settings: switch, edit, rename, duplicate, delete, add. */
@Composable
fun ProfileManager(
    state: ProfileState,
    onSwitch: (String) -> Unit,
    onNewProfile: () -> Unit,
    onEdit: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onDuplicate: (String) -> Unit,
    onDelete: (String) -> Unit
) {
    var renameId by remember { mutableStateOf<String?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteId by remember { mutableStateOf<String?>(null) }
    val activeId = state.activeProfile?.id

    Column {
        state.profiles.forEach { p ->
            val active = p.id == activeId
            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Text(
                    p.name + if (active) "  ·  aktivní" else "",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (active) ScoutColors.ForestDark else ScoutColors.InkPrimary
                )
                Text(
                    p.config.summaryRows().first().second,
                    style = MaterialTheme.typography.bodyMedium, color = ScoutColors.InkMuted
                )
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (!active) TextButton(onClick = { onSwitch(p.id) }) { Text("Aktivovat", color = ScoutColors.ForestPrimary) }
                    TextButton(onClick = { onEdit(p.id) }) { Text("Upravit profil", color = ScoutColors.ForestPrimary) }
                    TextButton(onClick = { renameId = p.id; renameText = p.name }) { Text("Přejmenovat", color = ScoutColors.ForestPrimary) }
                    TextButton(onClick = { onDuplicate(p.id) }) { Text("Duplikovat", color = ScoutColors.ForestPrimary) }
                    if (state.profiles.size > 1) {
                        TextButton(onClick = { deleteId = p.id }) { Text("Smazat", color = ScoutColors.WarnInk) }
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Button(
            onClick = onNewProfile,
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.ForestPrimary),
            modifier = Modifier.fillMaxWidth()
        ) { Text("+ Nový profil přes průvodce") }
    }

    renameId?.let { id ->
        AlertDialog(
            onDismissRequest = { renameId = null },
            title = { Text("Přejmenovat profil") },
            text = {
                OutlinedTextField(value = renameText, onValueChange = { renameText = it.take(40) }, singleLine = true)
            },
            confirmButton = {
                Button(onClick = { onRename(id, renameText); renameId = null },
                    colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.ForestPrimary)) { Text("Uložit") }
            },
            dismissButton = { TextButton(onClick = { renameId = null }) { Text("Zrušit") } }
        )
    }
    deleteId?.let { id ->
        val name = state.profiles.firstOrNull { it.id == id }?.name ?: ""
        AlertDialog(
            onDismissRequest = { deleteId = null },
            title = { Text("Smazat profil?") },
            text = { Text("Profil „$name“ bude odstraněn. Ostatní profily zůstanou.") },
            confirmButton = {
                Button(onClick = { onDelete(id); deleteId = null },
                    colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.WarnInk)) { Text("Smazat") }
            },
            dismissButton = { TextButton(onClick = { deleteId = null }) { Text("Zrušit") } }
        )
    }
}
