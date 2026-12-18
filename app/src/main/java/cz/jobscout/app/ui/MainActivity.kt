package cz.jobscout.app.ui

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.WorkOutline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cz.jobscout.app.ui.screens.FavoritesScreen
import cz.jobscout.app.ui.screens.JobsScreen
import cz.jobscout.app.ui.screens.PortalsScreen
import cz.jobscout.app.ui.screens.SettingsScreen
import cz.jobscout.app.ui.theme.JobScoutTheme
import cz.jobscout.app.ui.theme.ScoutColors

private data class NavTab(val label: String, val icon: ImageVector)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            JobScoutTheme {
                JobScoutRoot()
            }
        }
    }
}

@Composable
private fun JobScoutRoot(vm: MainViewModel = viewModel()) {
    val jobs by vm.matchingJobs.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val portals by vm.portals.collectAsStateWithLifecycle()
    val filterConfig by vm.filterConfig.collectAsStateWithLifecycle()
    val appSettings by vm.appSettings.collectAsStateWithLifecycle()
    val isChecking by vm.isChecking.collectAsStateWithLifecycle()
    val banner by vm.statusBanner.collectAsStateWithLifecycle()
    val wifiUrl by vm.wifiServerUrl.collectAsStateWithLifecycle()

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { }
    )

    val tabs = listOf(
        NavTab("Nabídky", Icons.Outlined.WorkOutline),
        NavTab("Oblíbené", Icons.Outlined.FavoriteBorder),
        NavTab("Portály", Icons.Outlined.Language),
        NavTab("Nastavení", Icons.Outlined.Settings)
    )

    Scaffold(
        containerColor = ScoutColors.PaperBg,
        bottomBar = {
            Box {
                HorizontalDivider(color = ScoutColors.CardBorder, thickness = 1.dp)
                NavigationBar(
                    containerColor = ScoutColors.CardSurface,
                    tonalElevation = 0.dp
                ) {
                    tabs.forEachIndexed { index, tab ->
                        NavigationBarItem(
                            selected = selectedTab == index,
                            onClick = { selectedTab = index },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = ScoutColors.ForestPrimary,
                                selectedTextColor = ScoutColors.ForestPrimary,
                                indicatorColor = ScoutColors.ForestLight,
                                unselectedIconColor = ScoutColors.InkMuted,
                                unselectedTextColor = ScoutColors.InkMuted
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                0 -> JobsScreen(
                    jobs = jobs,
                    isChecking = isChecking,
                    statusBanner = banner,
                    onDismissBanner = vm::dismissBanner,
                    onCheckNow = vm::checkNow,
                    onToggleFavorite = vm::toggleFavorite,
                    onHideJob = vm::hideJob,
                    onBlacklistCompany = vm::blacklistCompany,
                    onOpenJob = vm::markRead
                )
                1 -> FavoritesScreen(
                    favorites = favorites,
                    onToggleFavorite = vm::toggleFavorite,
                    onUpdateNote = vm::updateNote
                )
                2 -> PortalsScreen(
                    portalStates = portals,
                    onTogglePortal = vm::setPortalEnabled,
                    onClearPause = vm::clearPortalPause
                )
                3 -> SettingsScreen(
                    filterConfig = filterConfig,
                    appSettings = appSettings,
                    wifiServerUrl = wifiUrl,
                    onUpdateFilter = vm::updateFilterConfig,
                    onResetFilters = vm::resetFiltersToDefaults,
                    onUpdateSettings = vm::updateAppSettings,
                    onToggleWifiServer = vm::setWifiServerEnabled,
                    onRequestNotificationPermission = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                )
            }
        }
    }
}
