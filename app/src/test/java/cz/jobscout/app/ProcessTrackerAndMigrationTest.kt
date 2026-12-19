package cz.jobscout.app

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import cz.jobscout.app.data.db.AppDatabase
import cz.jobscout.app.data.db.InterviewRoundEntity
import cz.jobscout.app.data.db.JobApplicationEntity
import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.model.InterviewFormat
import cz.jobscout.app.data.model.ProcessFilter
import cz.jobscout.app.data.model.ProcessSortOption
import cz.jobscout.app.data.model.ProcessStage
import cz.jobscout.app.domain.process.ProcessItem
import cz.jobscout.app.domain.process.ProcessTrackerEngine
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class ProcessTrackerAndMigrationTest {

    private fun job(
        id: String,
        title: String = "Vývojář",
        company: String = "Firma A",
        salaryMin: Int? = null,
        salaryMax: Int? = null,
        salaryText: String = ""
    ) = JobListingEntity(
        id = id,
        portalId = "jobs_cz",
        title = title,
        company = company,
        location = "Brno",
        salaryText = salaryText,
        salaryMin = salaryMin,
        salaryMax = salaryMax,
        url = "https://example.com/$id",
        snippet = "",
        hasHomeOffice = true,
        matchesFilters = true,
        filterReasons = ""
    )

    @Test
    fun filteringSeparatesActiveCelebratoryAndClosedStages() {
        val items = listOf(
            ProcessItem(job("1"), JobApplicationEntity("1", stage = ProcessStage.INTERESTED.id)),
            ProcessItem(job("2"), JobApplicationEntity("2", stage = ProcessStage.CV_SENT.id)),
            ProcessItem(job("3"), JobApplicationEntity("3", stage = ProcessStage.INTERVIEW.id)),
            ProcessItem(job("4"), JobApplicationEntity("4", stage = ProcessStage.OFFER.id)),
            ProcessItem(job("5"), JobApplicationEntity("5", stage = ProcessStage.ACCEPTED.id)),
            ProcessItem(job("6"), JobApplicationEntity("6", stage = ProcessStage.CONTRACT_SIGNED.id)),
            ProcessItem(job("7"), JobApplicationEntity("7", stage = ProcessStage.STARTED.id)),
            ProcessItem(job("8"), JobApplicationEntity("8", stage = ProcessStage.CLOSED_REJECTED.id)),
            ProcessItem(job("9"), JobApplicationEntity("9", stage = ProcessStage.CLOSED_WITHDRAWN.id))
        )

        val counts = ProcessTrackerEngine.countByFilter(items)
        assertEquals(7, counts[ProcessFilter.ACTIVE])
        assertEquals(1, counts[ProcessFilter.INTERESTED])
        assertEquals(1, counts[ProcessFilter.CV_SENT])
        assertEquals(1, counts[ProcessFilter.INTERVIEW])
        assertEquals(1, counts[ProcessFilter.OFFER])
        assertEquals(3, counts[ProcessFilter.SUCCESS])
        assertEquals(2, counts[ProcessFilter.CLOSED])

        val activeIds = ProcessTrackerEngine.filterItems(items, ProcessFilter.ACTIVE).map { it.job.id }
        assertFalse("8" in activeIds)
        assertFalse("9" in activeIds)
        assertTrue(listOf("5", "6", "7").all { it in activeIds })
    }

    @Test
    fun celebratoryStagesReturnWarmSubtleCzechMessages() {
        assertTrue(ProcessTrackerEngine.isCelebratoryStage(ProcessStage.ACCEPTED))
        assertTrue(ProcessTrackerEngine.isCelebratoryStage(ProcessStage.CONTRACT_SIGNED))
        assertTrue(ProcessTrackerEngine.isCelebratoryStage(ProcessStage.STARTED))
        assertFalse(ProcessTrackerEngine.isCelebratoryStage(ProcessStage.INTERVIEW))
        assertFalse(ProcessTrackerEngine.isCelebratoryStage(ProcessStage.CLOSED_REJECTED))

        val acc = ProcessTrackerEngine.celebrationMessageFor(ProcessStage.ACCEPTED, "Analytik", "Red Hat")
        val signed = ProcessTrackerEngine.celebrationMessageFor(ProcessStage.CONTRACT_SIGNED, "Analytik", "Red Hat")
        val started = ProcessTrackerEngine.celebrationMessageFor(ProcessStage.STARTED, "Analytik", "Red Hat")
        assertNotNull(acc)
        assertNotNull(signed)
        assertNotNull(started)
        assertTrue(acc!!.bodyCz.contains("Analytik") && acc.bodyCz.contains("Red Hat"))
        assertTrue(signed!!.bodyCz.contains("Red Hat"))
        assertTrue(started!!.bodyCz.contains("Analytik"))
        assertNull(ProcessTrackerEngine.celebrationMessageFor(ProcessStage.CV_SENT, "Analytik", "Red Hat"))
    }

    @Test
    fun sortingHandlesNextEventUpdatedCvSentAndSalary() {
        val now = 1_800_000_000_000L
        val soonInterview = ProcessItem(
            job = job("soon", salaryMax = 55_000),
            application = JobApplicationEntity("soon", stage = ProcessStage.INTERVIEW.id, updatedAtEpochMs = now - 5000, cvSentAtEpochMs = now - 20_000),
            rounds = listOf(InterviewRoundEntity(id = 1, jobId = "soon", roundNumber = 2, label = "2. kolo", scheduledAtEpochMs = now + 3_600_000L))
        )
        val laterInterview = ProcessItem(
            job = job("later", salaryMax = 90_000),
            application = JobApplicationEntity("later", stage = ProcessStage.INTERVIEW.id, updatedAtEpochMs = now - 1000, cvSentAtEpochMs = now - 10_000),
            rounds = listOf(InterviewRoundEntity(id = 2, jobId = "later", roundNumber = 1, label = "1. kolo", scheduledAtEpochMs = now + 86_400_000L))
        )
        val cvSentHighOffer = ProcessItem(
            job = job("high", salaryMax = 45_000),
            application = JobApplicationEntity("high", stage = ProcessStage.CV_SENT.id, updatedAtEpochMs = now - 500, cvSentAtEpochMs = now - 1_000, expectedSalary = "110 000 Kč")
        )

        val all = listOf(cvSentHighOffer, laterInterview, soonInterview)

        assertEquals(listOf("soon", "later", "high"), ProcessTrackerEngine.sortItems(all, ProcessSortOption.NEXT_EVENT, now).map { it.job.id })
        assertEquals(listOf("high", "later", "soon"), ProcessTrackerEngine.sortItems(all, ProcessSortOption.UPDATED_DESC, now).map { it.job.id })
        assertEquals(listOf("high", "later", "soon"), ProcessTrackerEngine.sortItems(all, ProcessSortOption.CV_SENT_DESC, now).map { it.job.id })
        assertEquals(listOf("high", "later", "soon"), ProcessTrackerEngine.sortItems(all, ProcessSortOption.SALARY_DESC, now).map { it.job.id })
        assertEquals("2. kolo pohovoru", soonInterview.stageDisplayLabelCz)
    }

    @Test
    fun stageTransitionAutoSetsCvSentDateOnceAndCanUnheartGuardProtectsProgress() {
        val t1 = 1_790_000_000_000L
        val t2 = 1_790_100_000_000L
        val initial = JobApplicationEntity("j1", stage = ProcessStage.INTERESTED.id, updatedAtEpochMs = t1 - 1000)
        assertTrue(ProcessTrackerEngine.canUnheartSilently(initial, emptyList()))

        val sent = ProcessTrackerEngine.transitionStage(initial, ProcessStage.CV_SENT, t1)
        assertEquals(t1, sent.cvSentAtEpochMs)
        assertEquals(ProcessStage.CV_SENT.id, sent.stage)
        assertFalse(ProcessTrackerEngine.canUnheartSilently(sent, emptyList()))

        // Moving to INTERVIEW and back to CV_SENT preserves the original cvSentAtEpochMs
        val interview = ProcessTrackerEngine.transitionStage(sent, ProcessStage.INTERVIEW, t2)
        assertEquals(t1, interview.cvSentAtEpochMs)
        val backToCv = ProcessTrackerEngine.transitionStage(interview, ProcessStage.CV_SENT, t2 + 1000)
        assertEquals(t1, backToCv.cvSentAtEpochMs)

        // Notes or rounds on an INTERESTED job also block silent un-hearting
        assertFalse(ProcessTrackerEngine.canUnheartSilently(initial.copy(notes = "Důležitá poznámka"), emptyList()))
        assertFalse(ProcessTrackerEngine.canUnheartSilently(initial, listOf(InterviewRoundEntity(jobId = "j1"))))
    }

    @Test
    fun migration5To6PreservesAllFavoritesStatusesAndNotesInRealSqliteAndSupportsRoundCrud() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_test_v5_v6.db"
        context.deleteDatabase(dbName)

        // 1. Create a realistic v5 SQLite database with favorites, legacy statuses, and notes
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqlite.version = 5
        sqlite.execSQL(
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
        sqlite.execSQL("CREATE TABLE portal_states (portalId TEXT NOT NULL PRIMARY KEY, enabled INTEGER NOT NULL, loggedInHint INTEGER NOT NULL, lastCheckAt INTEGER NOT NULL, lastSuccessAt INTEGER NOT NULL, lastRequestAt INTEGER NOT NULL, consecutiveBlocks INTEGER NOT NULL, pausedUntilMs INTEGER NOT NULL, requestsToday INTEGER NOT NULL, requestsDayKey TEXT NOT NULL, lastStatusMessage TEXT NOT NULL)")
        sqlite.execSQL("CREATE TABLE source_health (sourceId TEXT NOT NULL PRIMARY KEY, sourceName TEXT NOT NULL, sourceType TEXT NOT NULL, parserVersion INTEGER NOT NULL, state TEXT NOT NULL, consecutiveFailures INTEGER NOT NULL, totalSuccesses INTEGER NOT NULL, totalFailures INTEGER NOT NULL, lastSuccessAt INTEGER NOT NULL, lastFailureAt INTEGER NOT NULL, lastFailureReason TEXT NOT NULL, lastErrorMessage TEXT NOT NULL, cooldownUntilAt INTEGER NOT NULL, lastExtractedCount INTEGER NOT NULL, baselineMedianCount INTEGER NOT NULL, lastTierUsed TEXT NOT NULL, etag TEXT NOT NULL, lastModifiedHeader TEXT NOT NULL)")
        sqlite.execSQL("CREATE TABLE data_usage (sourceId TEXT NOT NULL, sourceName TEXT NOT NULL, networkType TEXT NOT NULL, dayEpoch INTEGER NOT NULL, bytesReceived INTEGER NOT NULL, bytesSent INTEGER NOT NULL, requestCount INTEGER NOT NULL, notModified304Count INTEGER NOT NULL, PRIMARY KEY(sourceId, networkType, dayEpoch))")
        sqlite.execSQL("CREATE TABLE pending_parser_fixes (id TEXT NOT NULL PRIMARY KEY, sourceId TEXT NOT NULL, sourceName TEXT NOT NULL, proposedRulesJson TEXT NOT NULL, sampleListingsJson TEXT NOT NULL, sampleCount INTEGER NOT NULL, dryRunValid INTEGER NOT NULL, dryRunNotes TEXT NOT NULL, createdAt INTEGER NOT NULL, status TEXT NOT NULL, generatedBy TEXT NOT NULL)")
        sqlite.execSQL("CREATE TABLE app_kv (key TEXT NOT NULL PRIMARY KEY, value TEXT NOT NULL)")

        val insertSql = """
            INSERT INTO job_listings VALUES (
                ?, 'jobs_cz', ?, 'Firma', 'Brno', '60 000 Kč', 60000, 60000, 'https://example.com', '', 1, 1, '',
                ?, 0, 0, ?, 1790000000000, '', '', '[]', 0, 80, '', '', '', '', 0, '', ?
            )
        """.trimIndent()
        sqlite.execSQL(insertSql, arrayOf<Any>("fav_only", "Analytik", 1, "Zavolat v pondělí", "NEW"))
        sqlite.execSQL(insertSql, arrayOf<Any>("applied_job", "Vývojář", 0, "Posláno CV přes web", "APPLIED"))
        sqlite.execSQL(insertSql, arrayOf<Any>("interview_job", "Tester", 1, "1. kolo s týmem", "INTERVIEW"))
        sqlite.execSQL(insertSql, arrayOf<Any>("rejected_job", "Správce", 0, "", "REJECTED"))
        sqlite.execSQL(insertSql, arrayOf<Any>("plain_new", "Skladník", 0, "", "NEW"))
        sqlite.close()

        // 2. Open via Room with MIGRATION_5_6 (validates Room schema match + runs migration!)
        val roomDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.MIGRATION_5_6, AppDatabase.MIGRATION_6_7)
            .allowMainThreadQueries()
            .build()

        try {
            val apps = roomDb.jobApplicationDao().getAllSync().associateBy { it.jobId }
            assertEquals(4, apps.size)
            assertEquals(ProcessStage.INTERESTED.id, apps["fav_only"]?.stage)
            assertEquals("Zavolat v pondělí", apps["fav_only"]?.notes)
            assertEquals(ProcessStage.CV_SENT.id, apps["applied_job"]?.stage)
            assertNotNull(apps["applied_job"]?.cvSentAtEpochMs)
            assertEquals(ProcessStage.INTERVIEW.id, apps["interview_job"]?.stage)
            assertEquals(ProcessStage.CLOSED_REJECTED.id, apps["rejected_job"]?.stage)
            assertNull(apps["plain_new"])

            // 3. Multi-round interview CRUD verification
            val r1Id = roomDb.interviewRoundDao().insert(
                InterviewRoundEntity(jobId = "interview_job", roundNumber = 1, label = "Telefonát", format = InterviewFormat.PHONE.id)
            )
            val r2Id = roomDb.interviewRoundDao().insert(
                InterviewRoundEntity(jobId = "interview_job", roundNumber = 2, label = "Technický pohovor", format = InterviewFormat.ONLINE.id, scheduledAtEpochMs = 1795000000000L)
            )
            assertEquals(2, roomDb.interviewRoundDao().getForJobSync("interview_job").size)

            val r1 = roomDb.interviewRoundDao().getById(r1Id)!!
            roomDb.interviewRoundDao().update(r1.copy(completed = true))
            assertTrue(roomDb.interviewRoundDao().getById(r1Id)!!.completed)

            roomDb.interviewRoundDao().deleteById(r2Id)
            assertEquals(1, roomDb.interviewRoundDao().getForJobSync("interview_job").size)
        } finally {
            roomDb.close()
            context.deleteDatabase(dbName)
        }
    }
}
