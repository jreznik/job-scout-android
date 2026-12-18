package cz.jobscout.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cz.jobscout.app.JobScoutApp
import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.db.PortalStateEntity
import cz.jobscout.app.data.db.SourceHealthEntity
import cz.jobscout.app.domain.packs.DirectCompaniesPack
import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.NotificationMode
import cz.jobscout.app.data.model.ProfileState
import cz.jobscout.app.server.LocalWifiServer
import cz.jobscout.app.worker.NotificationHelper
import cz.jobscout.app.worker.WorkScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as JobScoutApp
    private val repo = app.repository

    val matchingJobs: StateFlow<List<JobListingEntity>> = repo.observeMatchingJobs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val favorites: StateFlow<List<JobListingEntity>> = repo.observeFavorites()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val portals: StateFlow<List<PortalStateEntity>> = repo.observePortals()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val filterConfig: StateFlow<FilterConfig> = repo.observeFilterConfig()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FilterConfig.defaults())

    /** null until loaded from Room. */
    val profileState: StateFlow<ProfileState?> = repo.observeProfileState()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val sourceHealth: StateFlow<List<SourceHealthEntity>> = repo.observeSourceHealth()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val problematicSources: StateFlow<List<SourceHealthEntity>> = repo.observeProblematicSources()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val directCompaniesPack: DirectCompaniesPack? by lazy { repo.getDirectCompaniesPack() }

    val appSettings: StateFlow<AppSettings> = repo.observeAppSettings()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings.defaults())

    private val _isChecking = MutableStateFlow(false)
    val isChecking: StateFlow<Boolean> = _isChecking.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _wifiServerUrl = MutableStateFlow<String?>(null)
    val wifiServerUrl: StateFlow<String?> = _wifiServerUrl.asStateFlow()

    private var wifiServer: LocalWifiServer? = null

    init {
        viewModelScope.launch {
            repo.ensureInitialized()
            val settings = repo.getAppSettings()
            if (settings.wifiServerEnabled) {
                startWifiServerInternal(settings.wifiServerPort)
            }
        }
    }

    fun checkNow() {
        if (_isChecking.value) return
        viewModelScope.launch {
            _isChecking.value = true
            _statusBanner.value = "Šetrně kontroluji zapnuté portály..."
            try {
                val res = repo.runCheckNow(respectWaitDelay = false)
                val blocked = res.summaries.count { it.blocked }
                val msg = buildString {
                    append("Hotovo — zkontrolováno ${res.checkedPortals} portálů, nalezeno ${res.newMatchingCount} nových shod.")
                    if (blocked > 0) {
                        append(" ($blocked portálů zpomaleno pro ochranu účtu.)")
                    }
                }
                _statusBanner.value = msg
                val settings = repo.getAppSettings()
                if (settings.notificationMode == NotificationMode.IMMEDIATE && res.newMatchingCount > 0) {
                    NotificationHelper.showImmediateMatch(app, res.newMatchingCount)
                }
            } catch (e: Exception) {
                _statusBanner.value = "Kontrolu se nepodařilo dokončit: ${e.message ?: "zkuste to prosím později"}"
            } finally {
                _isChecking.value = false
            }
        }
    }

    fun dismissBanner() {
        _statusBanner.value = null
    }

    fun toggleFavorite(id: String) = viewModelScope.launch { repo.toggleFavorite(id) }
    fun updateNote(id: String, note: String) = viewModelScope.launch { repo.updateNote(id, note) }
    fun hideJob(id: String) = viewModelScope.launch { repo.hideJob(id) }
    fun markRead(id: String) = viewModelScope.launch { repo.markRead(id) }

    fun blacklistCompany(company: String) = viewModelScope.launch {
        repo.blacklistCompany(company)
        _statusBanner.value = "Firma „$company“ byla skryta a přidána na blacklist."
    }

    fun setPortalEnabled(portalId: String, enabled: Boolean) = viewModelScope.launch {
        repo.setPortalEnabled(portalId, enabled)
    }

    fun clearPortalPause(portalId: String) = viewModelScope.launch {
        repo.clearPortalPause(portalId)
    }

    fun markPortalLoggedIn(portalId: String) = viewModelScope.launch {
        repo.markPortalLoggedIn(portalId)
    }

    fun updateFilterConfig(transform: (FilterConfig) -> FilterConfig) = viewModelScope.launch {
        val updated = transform(repo.getFilterConfig())
        repo.saveFilterConfig(updated)
    }

    /** Wizard finished: create a NEW profile (never overwrites existing ones) or save an explicit edit. */
    fun saveWizardResult(editingProfileId: String?, name: String, config: FilterConfig) = viewModelScope.launch {
        if (editingProfileId != null) {
            repo.saveProfileEdit(editingProfileId, name, config)
            _statusBanner.value = "Profil „$name“ byl upraven."
        } else {
            val p = repo.createProfile(name, config)
            _statusBanner.value = "Nový profil „${p.name}“ byl uložen a aktivován."
        }
    }

    fun skipWizard() = viewModelScope.launch { repo.skipWizard() }
    fun switchProfile(id: String) = viewModelScope.launch { repo.switchProfile(id) }
    fun renameProfile(id: String, name: String) = viewModelScope.launch { repo.renameProfile(id, name) }
    fun duplicateProfile(id: String) = viewModelScope.launch {
        repo.duplicateProfile(id)
        _statusBanner.value = "Profil byl zduplikován."
    }
    fun deleteProfile(id: String) = viewModelScope.launch { repo.deleteProfile(id) }

    fun resetFiltersToDefaults() = viewModelScope.launch {
        repo.resetFilterConfigToDefaults()
        _statusBanner.value = "Výchozí filtry byly obnoveny."
    }

    fun updateAppSettings(transform: (AppSettings) -> AppSettings) = viewModelScope.launch {
        val updated = transform(repo.getAppSettings())
        repo.saveAppSettings(updated)
        WorkScheduler.applySettings(app, updated)
    }

    fun setWifiServerEnabled(enabled: Boolean) = viewModelScope.launch {
        val current = repo.getAppSettings()
        if (enabled) {
            val ok = startWifiServerInternal(current.wifiServerPort)
            repo.saveAppSettings(current.copy(wifiServerEnabled = ok))
        } else {
            stopWifiServerInternal()
            repo.saveAppSettings(current.copy(wifiServerEnabled = false))
        }
    }

    private fun startWifiServerInternal(port: Int): Boolean {
        stopWifiServerInternal()
        return try {
            val server = LocalWifiServer(port, repo)
            server.start()
            wifiServer = server
            val ip = LocalWifiServer.getLocalWifiIpAddress() ?: "127.0.0.1"
            _wifiServerUrl.value = "http://$ip:$port"
            true
        } catch (e: Exception) {
            _statusBanner.value = "Nepodařilo se spustit Wi-Fi sdílení: ${e.message}"
            _wifiServerUrl.value = null
            false
        }
    }

    private fun stopWifiServerInternal() {
        runCatching { wifiServer?.stop() }
        wifiServer = null
        _wifiServerUrl.value = null
    }

    override fun onCleared() {
        stopWifiServerInternal()
        super.onCleared()
    }

    fun retrySource(sourceId: String) {
        viewModelScope.launch {
            repo.retrySource(sourceId)
            _statusBanner.value = "Zdroj byl obnoven — při příští kontrole se zkusí znovu."
        }
    }

    fun disableSource(sourceId: String) {
        viewModelScope.launch {
            repo.disableSource(sourceId)
            _statusBanner.value = "Zdroj byl vypnut."
        }
    }
}
