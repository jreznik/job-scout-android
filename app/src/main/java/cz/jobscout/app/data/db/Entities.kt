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

@Entity(tableName = "source_health")
data class SourceHealthEntity(
    @PrimaryKey val sourceId: String,
    val sourceName: String,
    val sourceType: String, // "portal" or "direct_company"
    val parserVersion: Int = 1,
    val state: String = "HEALTHY", // HEALTHY, DEGRADED, PAUSED_COOLDOWN, DISABLED_BY_USER
    val consecutiveFailures: Int = 0,
    val totalSuccesses: Int = 0,
    val totalFailures: Int = 0,
    val lastSuccessAt: Long = 0L,
    val lastFailureAt: Long = 0L,
    val lastFailureReason: String = "NONE",
    val lastErrorMessage: String = "",
    val cooldownUntilAt: Long = 0L,
    val lastExtractedCount: Int = 0,
    val baselineMedianCount: Int = 0,
    val lastTierUsed: String = "NONE"
)

@Entity(tableName = "app_kv")
data class SettingsEntity(
    @PrimaryKey val key: String,
    val value: String
)
