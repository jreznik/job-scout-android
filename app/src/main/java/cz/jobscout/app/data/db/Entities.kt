package cz.jobscout.app.data.db

import androidx.room.Entity
import androidx.room.Index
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
    val publishedText: String = "",
    val dedupGroupKey: String = "",
    val mergedSourcesJson: String = "[]",
    val isDirectEmployer: Boolean = false,
    val matchScore: Int = 0,
    val scoreReasons: String = "",
    /** Comma-separated labels of AI models that really processed this job (empty = rules only). */
    val aiModelUsed: String = "",
    /** Pipe-separated Czech contribution tags, e.g. "Parsování|Shrnutí". */
    val aiContributions: String = "",
    /** Cached full readable job description fetched on demand in Detail. */
    val fullDescription: String = "",
    /** Timestamp of last full-description fetch (0 = never fetched). */
    val fullDescriptionFetchedAt: Long = 0L,
    /** Detected contract/employment type, e.g. "HPP", "IČO", "Zkrácený úvazek". */
    val contractType: String = "",
    /** Lightweight application status tracker: NEW, SAVED, APPLIED, INTERVIEW, REJECTED. */
    val applicationStatus: String = "NEW"
)

data class AiProvenanceRow(
    val aiModelUsed: String,
    val aiContributions: String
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
    val lastTierUsed: String = "NONE",
    val etag: String = "",
    val lastModifiedHeader: String = ""
)

@Entity(
    tableName = "data_usage",
    primaryKeys = ["sourceId", "networkType", "dayEpoch"]
)
data class DataUsageEntity(
    val sourceId: String,
    val sourceName: String,
    val networkType: String, // "WIFI" or "MOBILE"
    val dayEpoch: Long, // epoch day (UTC millis / 86_400_000L)
    val bytesReceived: Long = 0L,
    val bytesSent: Long = 0L,
    val requestCount: Int = 0,
    val notModified304Count: Int = 0
)

@Entity(tableName = "pending_parser_fixes")
data class PendingParserFixEntity(
    @PrimaryKey val id: String,
    val sourceId: String,
    val sourceName: String,
    val proposedRulesJson: String,
    val sampleListingsJson: String,
    val sampleCount: Int,
    val dryRunValid: Boolean,
    val dryRunNotes: String,
    val createdAt: Long = System.currentTimeMillis(),
    val status: String = "PENDING", // PENDING, APPROVED, REJECTED
    /** Model label that generated the proposal; empty = structural heuristic. */
    val generatedBy: String = ""
)

@Entity(tableName = "app_kv")
data class SettingsEntity(
    @PrimaryKey val key: String,
    val value: String
)

@Entity(tableName = "job_applications")
data class JobApplicationEntity(
    @PrimaryKey val jobId: String,
    val stage: String = "INTERESTED",
    val cvSentAtEpochMs: Long? = null,
    val startDateEpochMs: Long? = null,
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
    val contactName: String = "",
    val contactEmail: String = "",
    val contactPhone: String = "",
    val expectedSalary: String = "",
    val notes: String = ""
)

@Entity(
    tableName = "interview_rounds",
    indices = [Index(value = ["jobId"])]
)
data class InterviewRoundEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val jobId: String,
    val roundNumber: Int = 1,
    val label: String = "1. kolo",
    val scheduledAtEpochMs: Long? = null,
    val format: String = "ONLINE",
    val note: String = "",
    val completed: Boolean = false
)

@Entity(tableName = "user_profile")
data class UserProfileEntity(
    @PrimaryKey val id: Int = 1,
    val optedOut: Boolean = false,
    // Personal (strictly non-scoring, NEVER sent to FilterConfig, PreferenceLearningEngine, or AI prompts)
    val displayName: String = "",
    val ageYears: Int? = null,
    val gender: String = "",
    // Work profile (feeds default filters, scoring, and Automatické search)
    val lastOrTargetRole: String = "",
    val educationLevel: String = "NONE",
    val skillsJson: String = "[]",
    val languagesJson: String = "[]",
    val licensesJson: String = "[]",
    val preferredLocationsJson: String = "[]",
    val preferredRemoteMode: String = "ANY",
    val preferredContractTypesJson: String = "[]",
    val minExpectedSalary: Int? = null,
    val importSource: String = "",
    val updatedAtEpochMs: Long = 0L
)

@Entity(tableName = "learned_preference_profile")
data class LearnedPreferenceEntity(
    @PrimaryKey val id: Int = 1,
    val positiveCount: Int = 0,
    val negativeCount: Int = 0,
    val keywordWeightsJson: String = "{}",
    val fieldWeightsJson: String = "{}",
    val locationWeightsJson: String = "{}",
    val companyWeightsJson: String = "{}",
    val remotePreferenceScore: Float = 0f,
    val directEmployerScore: Float = 0f,
    val typicalMinSalary: Int? = null,
    val aiTasteSummary: String = "",
    val provenance: String = "RULES",
    val updatedAtEpochMs: Long = 0L
)

@Entity(tableName = "job_feedback_signals")
data class JobFeedbackEntity(
    @PrimaryKey val canonicalKey: String,
    val jobId: String,
    val signal: String, // "LIKE" or "DISMISS"
    val title: String,
    val company: String,
    val location: String,
    val snippet: String,
    val salaryMin: Int? = null,
    val isRemote: Boolean = false,
    val isAgency: Boolean = false,
    val createdAtEpochMs: Long = System.currentTimeMillis()
)
