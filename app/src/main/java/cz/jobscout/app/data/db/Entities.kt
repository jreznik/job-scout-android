package cz.jobscout.app.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "job_listings")
data class JobListingEntity(
    @PrimaryKey val id: String,
    val portalId: String,
    val title: String,
    val company: String,
    val location: String,
    val salaryText: String,
    val salaryMin: Int?,
    val salaryMax: Int?,
    val url: String,
    val snippet: String,
    val hasHomeOffice: Boolean,
    val matchesFilters: Boolean,
    val filterReasons: String,
    val isFavorite: Boolean = false,
    val isHidden: Boolean = false,
    val isRead: Boolean = false,
    val userNote: String = "",
    val fetchedAt: Long = System.currentTimeMillis(),
    val publishedText: String = ""
)

@Entity(tableName = "portal_states")
data class PortalStateEntity(
    @PrimaryKey val portalId: String,
    val enabled: Boolean,
    val lastCheckAt: Long = 0L,
    val lastSuccessAt: Long = 0L,
    val lastRequestAt: Long = 0L,
    val requestsToday: Int = 0,
    val requestsDayKey: String = "",
    val consecutiveBlocks: Int = 0,
    val pausedUntilMs: Long = 0L,
    val lastStatusMessage: String = "Zatím nekontrolováno",
    val loggedInHint: Boolean = false
)

@Entity(tableName = "app_kv")
data class SettingsEntity(
    @PrimaryKey val key: String,
    val value: String
)
