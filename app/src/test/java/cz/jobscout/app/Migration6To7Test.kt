package cz.jobscout.app

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import cz.jobscout.app.data.db.AppDatabase
import cz.jobscout.app.data.db.JobFeedbackEntity
import cz.jobscout.app.data.db.LearnedPreferenceEntity
import cz.jobscout.app.data.db.UserProfileEntity
import cz.jobscout.app.domain.learning.PreferenceLearningEngine
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class Migration6To7Test {

    @Test
    fun migration6To7PreservesExistingDataAndCreatesLearningAndProfileTables() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "test_mig_6_7_" + System.nanoTime() + ".db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        // Create a real v6 SQLite database with existing job, application, and interview round
        val rawDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        rawDb.execSQL("PRAGMA user_version = 6")
        rawDb.execSQL(
            """
            CREATE TABLE job_listings (
                id TEXT NOT NULL PRIMARY KEY,
                portalId TEXT NOT NULL,
                title TEXT NOT NULL,
                company TEXT NOT NULL,
                location TEXT NOT NULL,
                salaryText TEXT NOT NULL,
                salaryMin INTEGER,
                salaryMax INTEGER,
                url TEXT NOT NULL,
                snippet TEXT NOT NULL,
                hasHomeOffice INTEGER NOT NULL,
                matchesFilters INTEGER NOT NULL,
                filterReasons TEXT NOT NULL,
                isFavorite INTEGER NOT NULL,
                isHidden INTEGER NOT NULL,
                isRead INTEGER NOT NULL,
                userNote TEXT NOT NULL,
                fetchedAt INTEGER NOT NULL,
                publishedText TEXT NOT NULL,
                dedupGroupKey TEXT NOT NULL,
                mergedSourcesJson TEXT NOT NULL,
                isDirectEmployer INTEGER NOT NULL,
                matchScore INTEGER NOT NULL,
                scoreReasons TEXT NOT NULL,
                aiModelUsed TEXT NOT NULL,
                aiContributions TEXT NOT NULL,
                fullDescription TEXT NOT NULL,
                fullDescriptionFetchedAt INTEGER NOT NULL,
                contractType TEXT NOT NULL,
                applicationStatus TEXT NOT NULL
            )
            """.trimIndent()
        )
        rawDb.execSQL(
            """
            CREATE TABLE portal_states (
                portalId TEXT NOT NULL PRIMARY KEY,
                enabled INTEGER NOT NULL,
                lastCheckAt INTEGER NOT NULL,
                lastSuccessAt INTEGER NOT NULL,
                lastRequestAt INTEGER NOT NULL,
                requestsToday INTEGER NOT NULL,
                requestsDayKey TEXT NOT NULL,
                consecutiveBlocks INTEGER NOT NULL,
                pausedUntilMs INTEGER NOT NULL,
                lastStatusMessage TEXT NOT NULL,
                loggedInHint INTEGER NOT NULL
            )
            """.trimIndent()
        )
        rawDb.execSQL(
            """
            CREATE TABLE source_health (
                sourceId TEXT NOT NULL PRIMARY KEY,
                sourceName TEXT NOT NULL,
                sourceType TEXT NOT NULL,
                parserVersion INTEGER NOT NULL,
                state TEXT NOT NULL,
                consecutiveFailures INTEGER NOT NULL,
                totalSuccesses INTEGER NOT NULL,
                totalFailures INTEGER NOT NULL,
                lastSuccessAt INTEGER NOT NULL,
                lastFailureAt INTEGER NOT NULL,
                lastFailureReason TEXT NOT NULL,
                lastErrorMessage TEXT NOT NULL,
                cooldownUntilAt INTEGER NOT NULL,
                lastExtractedCount INTEGER NOT NULL,
                baselineMedianCount INTEGER NOT NULL,
                lastTierUsed TEXT NOT NULL,
                etag TEXT NOT NULL,
                lastModifiedHeader TEXT NOT NULL
            )
            """.trimIndent()
        )
        rawDb.execSQL(
            """
            CREATE TABLE data_usage (
                sourceId TEXT NOT NULL,
                sourceName TEXT NOT NULL,
                networkType TEXT NOT NULL,
                dayEpoch INTEGER NOT NULL,
                bytesReceived INTEGER NOT NULL,
                bytesSent INTEGER NOT NULL,
                requestCount INTEGER NOT NULL,
                notModified304Count INTEGER NOT NULL,
                PRIMARY KEY(sourceId, networkType, dayEpoch)
            )
            """.trimIndent()
        )
        rawDb.execSQL(
            """
            CREATE TABLE pending_parser_fixes (
                id TEXT NOT NULL PRIMARY KEY,
                sourceId TEXT NOT NULL,
                sourceName TEXT NOT NULL,
                proposedRulesJson TEXT NOT NULL,
                sampleListingsJson TEXT NOT NULL,
                sampleCount INTEGER NOT NULL,
                dryRunValid INTEGER NOT NULL,
                dryRunNotes TEXT NOT NULL,
                createdAt INTEGER NOT NULL,
                status TEXT NOT NULL,
                generatedBy TEXT NOT NULL
            )
            """.trimIndent()
        )
        rawDb.execSQL("CREATE TABLE app_kv (key TEXT NOT NULL PRIMARY KEY, value TEXT NOT NULL)")
        AppDatabase.MIGRATION_5_6_SQL.take(3).forEach { rawDb.execSQL(it) }

        rawDb.execSQL(
            """
            INSERT INTO job_listings VALUES (
                'job_1', 'jobs_cz', 'Finanční účetní', 'Firma A', 'Brno', '50 000 Kč', 50000, 55000,
                'https://example.com/1', 'SAP, Excel', 1, 1, '', 1, 0, 1, 'Poznámka', 1700000000000,
                '', 'grp1', '[]', 1, 82, 'Mzda', '', '', '', 0, 'HPP', 'INTERVIEW'
            )
            """.trimIndent()
        )
        rawDb.execSQL(
            """
            INSERT INTO job_applications VALUES (
                'job_1', 'INTERVIEW', 1700000000000, NULL, 1700000000000, 'Petra', 'p@a.cz', '', '55 000 Kč', 'Poznámka'
            )
            """.trimIndent()
        )
        rawDb.execSQL(
            """
            INSERT INTO interview_rounds (jobId, roundNumber, label, scheduledAtEpochMs, format, note, completed)
            VALUES ('job_1', 1, '1. kolo', 1700100000000, 'ONLINE', 'Meet', 0)
            """.trimIndent()
        )
        rawDb.close()

        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.MIGRATION_6_7)
            .allowMainThreadQueries()
            .build()

        try {
            // 1. Existing v6 data preserved
            val preservedJob = migratedDb.jobListingDao().getById("job_1")
            assertNotNull(preservedJob)
            assertEquals("Finanční účetní", preservedJob!!.title)

            val preservedApp = migratedDb.jobApplicationDao().getByJobId("job_1")
            assertNotNull(preservedApp)
            assertEquals("INTERVIEW", preservedApp!!.stage)

            val preservedRounds = migratedDb.interviewRoundDao().getForJobSync("job_1")
            assertEquals(1, preservedRounds.size)

            // 2. New v7 tables work cleanly
            migratedDb.userProfileDao().upsert(
                UserProfileEntity(id = 1, lastOrTargetRole = "Finanční účetní", educationLevel = "UNIVERSITY")
            )
            assertEquals("Finanční účetní", migratedDb.userProfileDao().getProfileSync()?.lastOrTargetRole)

            migratedDb.learnedPreferenceDao().upsert(
                LearnedPreferenceEntity(id = 1, positiveCount = 4, negativeCount = 1)
            )
            assertEquals(4, migratedDb.learnedPreferenceDao().getLearnedSync()?.positiveCount)

            migratedDb.jobFeedbackDao().upsert(
                JobFeedbackEntity(
                    canonicalKey = "grp1",
                    jobId = "job_1",
                    signal = PreferenceLearningEngine.SIGNAL_LIKE,
                    title = "Finanční účetní",
                    company = "Firma A",
                    location = "Brno",
                    snippet = "SAP"
                )
            )
            assertEquals(1, migratedDb.jobFeedbackDao().getAllSync().size)
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }
}
