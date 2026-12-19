package cz.jobscout.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cz.jobscout.app.ui.theme.ScoutColors
import cz.jobscout.app.domain.process.ProcessItem

/**
 * Shared 50/50 Tinder-style "Nezajímá / Zajímá mě" bar (v0.7.2).
 * Undecided: both buttons are light tinted + bordered (inviting, never looking pre-selected).
 * Selected: "Zajímá mě" becomes a solid accent fill with a filled heart.
 */
@Composable
fun InterestActionBar(
    selected: Boolean,
    selectedLabel: String,
    onDislike: () -> Unit,
    onLike: () -> Unit,
    modifier: Modifier = Modifier,
    buttonHeight: Dp = 44.dp,
    cornerRadius: Dp = 12.dp
) {
    val shape = RoundedCornerShape(cornerRadius)
    val padding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedButton(
            onClick = onDislike,
            shape = shape,
            border = BorderStroke(1.25.dp, ScoutColors.CardBorder),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = ScoutColors.InkMuted.copy(alpha = 0.07f).compositeOver(ScoutColors.CardSurface),
                contentColor = ScoutColors.InkPrimary
            ),
            contentPadding = padding,
            modifier = Modifier.weight(1f).heightIn(min = buttonHeight)
        ) {
            Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp), tint = ScoutColors.InkPrimary)
            Spacer(Modifier.width(6.dp))
            Text("Nezajímá", color = ScoutColors.InkPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium, maxLines = 1)
        }
        if (selected) {
            Button(
                onClick = onLike,
                shape = shape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ScoutColors.ForestPrimary,
                    contentColor = ScoutColors.OnForestPrimary
                ),
                border = BorderStroke(1.5.dp, ScoutColors.ForestPrimary),
                contentPadding = padding,
                modifier = Modifier.weight(1f).heightIn(min = buttonHeight)
            ) {
                Icon(Icons.Filled.Favorite, contentDescription = null, modifier = Modifier.size(18.dp), tint = ScoutColors.OnForestPrimary)
                Spacer(Modifier.width(6.dp))
                Text(selectedLabel, color = ScoutColors.OnForestPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else {
            OutlinedButton(
                onClick = onLike,
                shape = shape,
                border = BorderStroke(1.5.dp, ScoutColors.ForestPrimary),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = ScoutColors.ForestPrimary.copy(alpha = 0.11f).compositeOver(ScoutColors.CardSurface),
                    contentColor = ScoutColors.ForestPrimary
                ),
                contentPadding = padding,
                modifier = Modifier.weight(1f).heightIn(min = buttonHeight)
            ) {
                Icon(Icons.Outlined.FavoriteBorder, contentDescription = null, modifier = Modifier.size(18.dp), tint = ScoutColors.ForestPrimary)
                Spacer(Modifier.width(6.dp))
                Text("Zajímá mě", color = ScoutColors.ForestPrimary, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

fun interestSelectedLabel(processItem: ProcessItem?): String {
    val stage = processItem?.stageDisplayLabelCz
    return if (stage.isNullOrBlank() || stage == "Zajímá mě") "Zajímá mě ✓" else stage
}
