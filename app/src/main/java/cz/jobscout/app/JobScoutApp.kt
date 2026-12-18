package cz.jobscout.app

import android.app.Application
import cz.jobscout.app.data.JobScoutRepository
import cz.jobscout.app.worker.NotificationHelper
import cz.jobscout.app.worker.WorkScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class JobScoutApp : Application() {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    lateinit var repository: JobScoutRepository
        private set

    override fun onCreate() {
        super.onCreate()
        repository = JobScoutRepository(this)
        NotificationHelper.ensureChannels(this)
        applicationScope.launch {
            repository.ensureInitialized()
            val settings = repository.getAppSettings()
            WorkScheduler.applySettings(this@JobScoutApp, settings)
        }
    }
}
