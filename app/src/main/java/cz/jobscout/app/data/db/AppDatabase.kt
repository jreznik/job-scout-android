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
        SettingsEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun jobListingDao(): JobListingDao
    abstract fun portalStateDao(): PortalStateDao
    abstract fun sourceHealthDao(): SourceHealthDao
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

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "jobscout.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
