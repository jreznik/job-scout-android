package cz.jobscout.app.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cz.jobscout.app.R
import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.ui.theme.ScoutColors

object AboutDialogConstants {
    const val DEDICATION_TEXT = "Pro Godrun s pomocí Pennywise a Groku vytvořil Rezza."
    const val LICENSE_TEXT = "Open-source aplikace pod licencí GNU GPLv3 (GPL-3.0-or-later)."
}

/**
 * Pure decision helper ensuring the About dialog auto-shows strictly once on first startup
 * only AFTER persisted AppSettings have loaded (preventing any flash from default state).
 */
object StartupAboutPolicy {
    fun shouldAutoShow(loadedSettings: AppSettings?, alreadyHandledThisSession: Boolean): Boolean {
        if (loadedSettings == null) return false
        if (alreadyHandledThisSession) return false
        return !loadedSettings.hasShownAboutOnFirstLaunch
    }
}

@Composable
fun AboutDialog(
    versionName: String = "0.7.1",
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "O aplikaci JobScout",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Image(
                    painter = painterResource(id = R.drawable.about_pennywise),
                    contentDescription = "Pennywise — JobScout",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(164.dp)
                        .clip(RoundedCornerShape(16.dp))
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = AboutDialogConstants.DEDICATION_TEXT,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Verze " + versionName,
                    style = MaterialTheme.typography.labelLarge,
                    color = ScoutColors.ForestPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = AboutDialogConstants.LICENSE_TEXT,
                    style = MaterialTheme.typography.bodySmall,
                    color = ScoutColors.InkMuted,
                    textAlign = TextAlign.Center
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = ScoutColors.ForestPrimary)
            ) {
                Text("Zavřít")
            }
        }
    )
}
