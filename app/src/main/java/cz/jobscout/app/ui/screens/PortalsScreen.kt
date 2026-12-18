package cz.jobscout.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cz.jobscout.app.data.db.PortalStateEntity
import cz.jobscout.app.data.db.SourceHealthEntity
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.domain.packs.DirectCompaniesPack
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.ui.PortalWebViewActivity
import cz.jobscout.app.ui.theme.ScoutColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PortalsScreen(
    portalStates: List<PortalStateEntity>,
    onTogglePortal: (String, Boolean) -> Unit,
    onClearPause: (String) -> Unit,
    problematicSources: List<SourceHealthEntity> = emptyList(),
    onRetrySource: (String) -> Unit = {},
    onDisableSource: (String) -> Unit = {},
    directCompaniesPack: DirectCompaniesPack? = null,
    filterConfig: FilterConfig = FilterConfig.defaults(),
    onUpdateFilter: ((FilterConfig) -> FilterConfig) -> Unit = {}
) {
    val context = LocalContext.current
    val stateMap = portalStates.associateBy { it.portalId }
    val corePortals = PortalId.entries.filter { it.isCore }
    val optionalPortals = PortalId.entries.filter { !it.isCore }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ScoutColors.PaperBg),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column {
                Text("Pracovní portály", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Do placených portálů (Jobs.cz, Prace.cz) se stačí přihlásit jednou — aplikace si uloží relaci a stahuje šetrně jako běžný prohlížeč.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        if (problematicSources.isNotEmpty()) {
            item(key = "portal-source-errors") {
                SourceErrorNoticeCard(
                    problematicSources = problematicSources,
                    onRetrySource = onRetrySource,
                    onDisableSource = onDisableSource
                )
            }
        }

        item {
            Text(
                "Doporučená hlavní sada",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 6.dp)
            )
        }

        items(corePortals, key = { it.id }) { portal ->
            PortalRowCard(
                portal = portal,
                state = stateMap[portal.id],
                onToggle = { enabled -> onTogglePortal(portal.id, enabled) },
                onLogin = {
                    context.startActivity(
                        PortalWebViewActivity.createIntent(
                            context = context,
                            url = portal.loginUrl,
                            title = "Přihlášení — ${portal.displayName}",
                            portalId = portal.id
                        )
                    )
                },
                onClearPause = { onClearPause(portal.id) }
            )
        }

        item {
            Text(
                "Další připravené portály (volitelné)",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 10.dp)
            )
        }

        items(optionalPortals, key = { it.id }) { portal ->
            PortalRowCard(
                portal = portal,
                state = stateMap[portal.id],
                onToggle = { enabled -> onTogglePortal(portal.id, enabled) },
                onLogin = {
                    context.startActivity(
                        PortalWebViewActivity.createIntent(
                            context = context,
                            url = portal.loginUrl,
                            title = portal.displayName,
                            portalId = portal.id
                        )
                    )
                },
                onClearPause = { onClearPause(portal.id) }
            )
        }
        if (directCompaniesPack != null) {
            item(key = "direct-companies") {
                DirectCompaniesSelectorCard(
                    pack = directCompaniesPack,
                    filterConfig = filterConfig,
                    onUpdateFilter = onUpdateFilter
                )
            }
        }
    }
}

@Composable
private fun PortalRowCard(
    portal: PortalId,
    state: PortalStateEntity?,
    onToggle: (Boolean) -> Unit,
    onLogin: () -> Unit,
    onClearPause: () -> Unit
) {
    val enabled = state?.enabled ?: portal.defaultEnabled
    val now = System.currentTimeMillis()
    val isPaused = (state?.pausedUntilMs ?: 0L) > now
    val lastCheckLabel = state?.lastCheckAt?.takeIf { it > 0L }?.let {
        SimpleDateFormat("d. M. HH:mm", Locale("cs", "CZ")).format(Date(it))
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = ScoutColors.CardSurface),
        border = BorderStroke(1.dp, if (isPaused) ScoutColors.WarnBorder else ScoutColors.CardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(portal.displayName, style = MaterialTheme.typography.titleLarge)
                    Text(portal.shortNoteCz, style = MaterialTheme.typography.bodyMedium)
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = onToggle,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = ScoutColors.ForestPrimary
                    )
                )
            }

            Spacer(Modifier.height(10.dp))

            if (isPaused) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = ScoutColors.WarnBg,
                    border = BorderStroke(1.dp, ScoutColors.WarnBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = state?.lastStatusMessage ?: "Dočasně pozastaveno kvůli ochraně účtu",
                            style = MaterialTheme.typography.bodyMedium,
                            color = ScoutColors.WarnInk,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onClearPause) {
                            Text("Obnovit", color = ScoutColors.WarnInk)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            } else if (state != null) {
                Text(
                    text = buildString {
                        append(state.lastStatusMessage)
                        if (lastCheckLabel != null) append(" · $lastCheckLabel")
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = ScoutColors.InkMuted
                )
                Spacer(Modifier.height(8.dp))
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onLogin,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, ScoutColors.CardBorder)
                ) {
                    Text(
                        text = if (portal.requiresLogin) {
                            if (state?.loggedInHint == true) "Otevřít / obnovit přihlášení" else "Přihlásit se"
                        } else {
                            "Otevřít portál"
                        },
                        color = ScoutColors.ForestPrimary
                    )
                }
            }
        }
    }
}
