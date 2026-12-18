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
        SettingsEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun jobListingDao(): JobListingDao
    abstract fun portalStateDao(): PortalStateDao
    abstract fun sourceHealthDao(): SourceHealthDao
    abstract fun dataUsageDao(): DataUsageDao
    abstract fun pendingParserFixDao(): PendingParserFixDao
    abstract fun settingsDao(): SettingsDao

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

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "jobscout.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
