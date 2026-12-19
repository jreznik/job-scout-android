package cz.jobscout.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.jobscout.app.domain.ai.LocalAiDiagnostics
import cz.jobscout.app.ui.theme.ScoutColors

/**
 * Expandable Czech debug diagnostics panel for local Gemma 4 / LiteRT-LM.
 * Shared between JobDetailSheet (HR jargon section) and SettingsScreen (AI section).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LocalAiDebugPanel(
    diagnostics: LocalAiDiagnostics,
    onResetAndRetry: (() -> Unit)? = null,
    resetButtonLabel: String = "Resetovat pojistku a zkusit znovu",
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (expanded) "Skrýt ladící informace ▴" else "Podrobné ladící informace ▾",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = ScoutColors.ForestPrimary
            )
            if (diagnostics.breakerTripped) {
                Text(
                    text = "pojistka aktivní",
                    style = MaterialTheme.typography.labelSmall,
                    color = ScoutColors.WarnInk
                )
            }
        }

        if (expanded) {
            val formatted = remember(diagnostics) { diagnostics.formatForDisplay() }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = ScoutColors.PaperBg,
                border = BorderStroke(1.dp, ScoutColors.CardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                SelectionContainer {
                    Text(
                        text = formatted,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        ),
                        color = ScoutColors.InkPrimary,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("JobScout AI diagnostika", formatted))
                        Toast.makeText(context, "Ladící informace zkopírovány", Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Text("Kopírovat")
                }
                if (diagnostics.breakerTripped && onResetAndRetry != null) {
                    OutlinedButton(onClick = onResetAndRetry) {
                        Text(resetButtonLabel)
                    }
                }
            }
        }
    }
}
