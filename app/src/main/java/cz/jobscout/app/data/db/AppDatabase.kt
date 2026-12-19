package cz.jobscout.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        JobListingEntity::class,
        PortalStateEntity::class,
        SourceHealthEntity::class,
        DataUsageEntity::class,
        PendingParserFixEntity::class,
        SettingsEntity::class,
        JobApplicationEntity::class,
        InterviewRoundEntity::class,
        UserProfileEntity::class,
        LearnedPreferenceEntity::class,
        JobFeedbackEntity::class
    ],
    version = 7,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun jobListingDao(): JobListingDao
    abstract fun portalStateDao(): PortalStateDao
    abstract fun sourceHealthDao(): SourceHealthDao
    abstract fun dataUsageDao(): DataUsageDao
    abstract fun pendingParserFixDao(): PendingParserFixDao
    abstract fun settingsDao(): SettingsDao
    abstract fun jobApplicationDao(): JobApplicationDao
    abstract fun interviewRoundDao(): InterviewRoundDao
    abstract fun userProfileDao(): UserProfileDao
    abstract fun learnedPreferenceDao(): LearnedPreferenceDao
    abstract fun jobFeedbackDao(): JobFeedbackDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS source_health (
                        sourceId TEXT NOT NULL PRIMARY KEY,
                        sourceName TEXT NOT NULL,
                        sourceType TEXT NOT NULL,
                        parserVersion INTEGER NOT NULL DEFAULT 1,
                        state TEXT NOT NULL DEFAULT 'HEALTHY',
                        consecutiveFailures INTEGER NOT NULL DEFAULT 0,
                        totalSuccesses INTEGER NOT NULL DEFAULT 0,
                        totalFailures INTEGER NOT NULL DEFAULT 0,
                        lastSuccessAt INTEGER NOT NULL DEFAULT 0,
                        lastFailureAt INTEGER NOT NULL DEFAULT 0,
                        lastFailureReason TEXT NOT NULL DEFAULT 'NONE',
                        lastErrorMessage TEXT NOT NULL DEFAULT '',
                        cooldownUntilAt INTEGER NOT NULL DEFAULT 0,
                        lastExtractedCount INTEGER NOT NULL DEFAULT 0,
                        baselineMedianCount INTEGER NOT NULL DEFAULT 0,
                        lastTierUsed TEXT NOT NULL DEFAULT 'NONE'
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE job_listings ADD COLUMN dedupGroupKey TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE job_listings ADD COLUMN mergedSourcesJson TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE job_listings ADD COLUMN isDirectEmployer INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE job_listings ADD COLUMN matchScore INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE job_listings ADD COLUMN scoreReasons TEXT NOT NULL DEFAULT ''")

                db.execSQL("ALTER TABLE source_health ADD COLUMN etag TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE source_health ADD COLUMN lastModifiedHeader TEXT NOT NULL DEFAULT ''")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS data_usage (
                        sourceId TEXT NOT NULL,
                        sourceName TEXT NOT NULL,
                        networkType TEXT NOT NULL,
                        dayEpoch INTEGER NOT NULL,
                        bytesReceived INTEGER NOT NULL DEFAULT 0,
                        bytesSent INTEGER NOT NULL DEFAULT 0,
                        requestCount INTEGER NOT NULL DEFAULT 0,
                        notModified304Count INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(sourceId, networkType, dayEpoch)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS pending_parser_fixes (
                        id TEXT NOT NULL PRIMARY KEY,
                        sourceId TEXT NOT NULL,
                        sourceName TEXT NOT NULL,
                        proposedRulesJson TEXT NOT NULL,
                        sampleListingsJson TEXT NOT NULL,
                        sampleCount INTEGER NOT NULL,
                        dryRunValid INTEGER NOT NULL,
                        dryRunNotes TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        status TEXT NOT NULL DEFAULT 'PENDING'
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4_SQL: List<String> = listOf(
            "ALTER TABLE job_listings ADD COLUMN aiModelUsed TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE job_listings ADD COLUMN aiContributions TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE pending_parser_fixes ADD COLUMN generatedBy TEXT NOT NULL DEFAULT ''"
        )

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_3_4_SQL.forEach { db.execSQL(it) }
            }
        }

        val MIGRATION_4_5_SQL: List<String> = listOf(
            "ALTER TABLE job_listings ADD COLUMN fullDescription TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE job_listings ADD COLUMN fullDescriptionFetchedAt INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE job_listings ADD COLUMN contractType TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE job_listings ADD COLUMN applicationStatus TEXT NOT NULL DEFAULT 'NEW'"
        )

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_4_5_SQL.forEach { db.execSQL(it) }
            }
        }

        val MIGRATION_5_6_SQL: List<String> = listOf(
            """
            CREATE TABLE IF NOT EXISTS job_applications (
                jobId TEXT NOT NULL PRIMARY KEY,
                stage TEXT NOT NULL DEFAULT 'INTERESTED',
                cvSentAtEpochMs INTEGER,
                startDateEpochMs INTEGER,
                updatedAtEpochMs INTEGER NOT NULL DEFAULT 0,
                contactName TEXT NOT NULL DEFAULT '',
                contactEmail TEXT NOT NULL DEFAULT '',
                contactPhone TEXT NOT NULL DEFAULT '',
                expectedSalary TEXT NOT NULL DEFAULT '',
                notes TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent(),
            """
            CREATE TABLE IF NOT EXISTS interview_rounds (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                jobId TEXT NOT NULL,
                roundNumber INTEGER NOT NULL DEFAULT 1,
                label TEXT NOT NULL DEFAULT '1. kolo',
                scheduledAtEpochMs INTEGER,
                format TEXT NOT NULL DEFAULT 'ONLINE',
                note TEXT NOT NULL DEFAULT '',
                completed INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
            "CREATE INDEX IF NOT EXISTS index_interview_rounds_jobId ON interview_rounds (jobId)",
            """
            INSERT OR IGNORE INTO job_applications (
                jobId, stage, cvSentAtEpochMs, startDateEpochMs, updatedAtEpochMs,
                contactName, contactEmail, contactPhone, expectedSalary, notes
            )
            SELECT
                id,
                CASE UPPER(applicationStatus)
                    WHEN 'APPLIED' THEN 'CV_SENT'
                    WHEN 'INTERVIEW' THEN 'INTERVIEW'
                    WHEN 'REJECTED' THEN 'CLOSED_REJECTED'
                    ELSE 'INTERESTED'
                END,
                CASE UPPER(applicationStatus)
                    WHEN 'APPLIED' THEN fetchedAt
                    WHEN 'INTERVIEW' THEN fetchedAt
                    ELSE NULL
                END,
                NULL,
                fetchedAt,
                '',
                '',
                '',
                '',
                COALESCE(userNote, '')
            FROM job_listings
            WHERE isHidden = 0 AND (isFavorite = 1 OR UPPER(applicationStatus) != 'NEW')
            """.trimIndent(),
            "UPDATE job_listings SET isFavorite = 1 WHERE isHidden = 0 AND UPPER(applicationStatus) != 'NEW'"
        )

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_5_6_SQL.forEach { db.execSQL(it) }
            }
        }

        val MIGRATION_6_7_SQL: List<String> = listOf(
            """
            CREATE TABLE IF NOT EXISTS user_profile (
                id INTEGER NOT NULL PRIMARY KEY,
                optedOut INTEGER NOT NULL DEFAULT 0,
                displayName TEXT NOT NULL DEFAULT '',
                ageYears INTEGER,
                gender TEXT NOT NULL DEFAULT '',
                lastOrTargetRole TEXT NOT NULL DEFAULT '',
                educationLevel TEXT NOT NULL DEFAULT 'NONE',
                skillsJson TEXT NOT NULL DEFAULT '[]',
                languagesJson TEXT NOT NULL DEFAULT '[]',
                licensesJson TEXT NOT NULL DEFAULT '[]',
                preferredLocationsJson TEXT NOT NULL DEFAULT '[]',
                preferredRemoteMode TEXT NOT NULL DEFAULT 'ANY',
                preferredContractTypesJson TEXT NOT NULL DEFAULT '[]',
                minExpectedSalary INTEGER,
                importSource TEXT NOT NULL DEFAULT '',
                updatedAtEpochMs INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
            """
            CREATE TABLE IF NOT EXISTS learned_preference_profile (
                id INTEGER NOT NULL PRIMARY KEY,
                positiveCount INTEGER NOT NULL DEFAULT 0,
                negativeCount INTEGER NOT NULL DEFAULT 0,
                keywordWeightsJson TEXT NOT NULL DEFAULT '{}',
                fieldWeightsJson TEXT NOT NULL DEFAULT '{}',
                locationWeightsJson TEXT NOT NULL DEFAULT '{}',
                companyWeightsJson TEXT NOT NULL DEFAULT '{}',
                remotePreferenceScore REAL NOT NULL DEFAULT 0,
                directEmployerScore REAL NOT NULL DEFAULT 0,
                typicalMinSalary INTEGER,
                aiTasteSummary TEXT NOT NULL DEFAULT '',
                provenance TEXT NOT NULL DEFAULT 'RULES',
                updatedAtEpochMs INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
            """
            CREATE TABLE IF NOT EXISTS job_feedback_signals (
                canonicalKey TEXT NOT NULL PRIMARY KEY,
                jobId TEXT NOT NULL,
                signal TEXT NOT NULL,
                title TEXT NOT NULL,
                company TEXT NOT NULL,
                location TEXT NOT NULL,
                snippet TEXT NOT NULL,
                salaryMin INTEGER,
                isRemote INTEGER NOT NULL DEFAULT 0,
                isAgency INTEGER NOT NULL DEFAULT 0,
                createdAtEpochMs INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_6_7_SQL.forEach { db.execSQL(it) }
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "jobscout.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
