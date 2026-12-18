package cz.jobscout.app

import cz.jobscout.app.data.db.PendingParserFixDao
import cz.jobscout.app.data.db.PendingParserFixEntity
import cz.jobscout.app.data.model.EmploymentType
import cz.jobscout.app.data.model.GemmaModelVariant
import cz.jobscout.app.data.model.JobField
import cz.jobscout.app.domain.ai.OnDeviceJobOrchestrator
import cz.jobscout.app.domain.ai.ResumableDownloadHelper
import cz.jobscout.app.domain.ai.SelfHealingCoordinator
import cz.jobscout.app.domain.ai.StorageSpaceChecker
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

class GemmaDeliveryAndSelfHealingTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun storageSpaceCheckEnforcesOneGbSafetyBuffer() {
        val modelBytes = GemmaModelVariant.E2B.sizeBytes
        val ok = StorageSpaceChecker.checkForSize(modelBytes + StorageSpaceChecker.SAFETY_BUFFER_BYTES, modelBytes)
        val tooSmall = StorageSpaceChecker.checkForSize(modelBytes + 500_000_000L, modelBytes)
        assertTrue(ok.sufficient)
        assertFalse(tooSmall.sufficient)
        assertTrue(tooSmall.missingBytes > 0L)
        assertEquals(GemmaModelVariant.E4B, StorageSpaceChecker.recommendedVariantForRam(12L * 1_073_741_824L))
        assertEquals(GemmaModelVariant.E2B, StorageSpaceChecker.recommendedVariantForRam(8L * 1_073_741_824L))
        assertEquals(GemmaModelVariant.NONE, StorageSpaceChecker.recommendedVariantForRam(4L * 1_073_741_824L))
    }

    @Test
    fun resumableDownloadSupportsRange206AndVerifiesSha256() {
        val payload = "Gemma4-LiteRT-LM-Test-Weights-0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ".toByteArray()
        val server = object : NanoHTTPD("127.0.0.1", 0) {
            override fun serve(session: IHTTPSession): Response {
                val range = session.headers["range"]
                if (range != null && range.startsWith("bytes=")) {
                    val start = range.removePrefix("bytes=").substringBefore("-").toIntOrNull() ?: 0
                    val slice = payload.copyOfRange(start, payload.size)
                    return newFixedLengthResponse(
                        Response.Status.PARTIAL_CONTENT,
                        "application/octet-stream",
                        ByteArrayInputStream(slice),
                        slice.size.toLong()
                    )
                }
                return newFixedLengthResponse(
                    Response.Status.OK,
                    "application/octet-stream",
                    ByteArrayInputStream(payload),
                    payload.size.toLong()
                )
            }
        }
        server.start()
        try {
            val modelsDir = tempFolder.newFolder("models")
            val refFile = File(tempFolder.root, "ref.bin").apply { writeBytes(payload) }
            val expectedSha = ResumableDownloadHelper.computeSha256(refFile)

            // Pre-populate .part with first 16 bytes to test Range resume!
            val partFile = ResumableDownloadHelper.partFileFor(modelsDir, "test.litertlm")
            partFile.writeBytes(payload.copyOfRange(0, 16))

            val url = "http://127.0.0.1:" + server.listeningPort + "/model"
            val client = OkHttpClient()
            val outcome = ResumableDownloadHelper.downloadWithResume(
                client = client,
                url = url,
                modelsDir = modelsDir,
                fileName = "test.litertlm",
                expectedSha256 = expectedSha,
                expectedMinBytes = payload.size.toLong()
            )
            assertTrue("Expected success: " + outcome.errorMessage, outcome.success)
            assertEquals(expectedSha, outcome.sha256)
            assertEquals(payload.size.toLong(), outcome.finalFile?.length())
            assertFalse(partFile.exists())

            // Bad SHA-256 must fail and clean up .part
            val bad = ResumableDownloadHelper.downloadWithResume(
                client = client,
                url = url,
                modelsDir = modelsDir,
                fileName = "bad.litertlm",
                expectedSha256 = "0000000000000000000000000000000000000000000000000000000000000000"
            )
            assertFalse(bad.success)
            assertFalse(ResumableDownloadHelper.partFileFor(modelsDir, "bad.litertlm").exists())
        } finally {
            server.stop()
        }
    }

    @Test
    fun selfHealingProposesValidatesAndSupportsHumanReviewGate() = runBlocking {
        val store = linkedMapOf<String, PendingParserFixEntity>()
        val fakeDao = object : PendingParserFixDao {
            override fun observePending(): Flow<List<PendingParserFixEntity>> =
                MutableStateFlow(store.values.filter { it.status == "PENDING" })
            override suspend fun getAllSync() = store.values.toList()
            override suspend fun getById(id: String) = store[id]
            override suspend fun upsert(entity: PendingParserFixEntity) { store[entity.id] = entity }
            override suspend fun setStatus(id: String, status: String) {
                store[id]?.let { store[id] = it.copy(status = status) }
            }
        }
        val coordinator = SelfHealingCoordinator(fakeDao)
        val driftedHtml = """
            <html><body>
              <article class="new-job-card">
                <h2><a href="https://example.cz/job/1">Finanční kontrolor</a></h2>
                <div class="company">Kofola a.s.</div>
                <div class="location">Brno</div>
                <div class="salary">55 000 Kč</div>
              </article>
              <article class="new-job-card">
                <h2><a href="https://example.cz/job/2">Mzdová účetní</a></h2>
                <div class="company">Kofola a.s.</div>
                <div class="location">Brno</div>
                <div class="salary">48 000 Kč</div>
              </article>
            </body></html>
        """.trimIndent()

        val proposal = coordinator.analyzeAndQueueProposal(
            sourceId = "company:kofola",
            sourceName = "Kofola",
            baseUrl = "https://example.cz/kariera",
            html = driftedHtml
        )
        assertNotNull(proposal)
        assertTrue(proposal!!.dryRunValid)
        assertEquals(2, proposal.sampleCount)
        assertEquals("PENDING", proposal.status)
        assertTrue(SelfHealingCoordinator.exportFixJson(proposal).contains("company:kofola"))

        val approved = coordinator.approveFix(proposal.id)
        assertEquals("APPROVED", approved?.status)
    }

    @Test
    fun parsesCzechNaturalLanguagePromptIntoSearchProfile() {
        val preview = OnDeviceJobOrchestrator.parseNaturalLanguageProfile(
            "Hledám částečný úvazek v marketingu do 25 km od Plzně, alespoň 2 dny home office, od 40 000 Kč, bez agentur"
        )
        assertTrue(preview.config.radiusEnabled)
        assertEquals(25, preview.config.radiusKm)
        assertEquals("Plzeň", preview.config.residenceName)
        assertTrue(EmploymentType.PART_TIME.id in preview.config.employmentTypes)
        assertTrue(JobField.MARKETING.id in preview.config.selectedFields)
        assertEquals(40_000, preview.config.minSalaryCzk)
        assertTrue(preview.config.excludeAgencies)
        assertTrue(preview.extractedHighlights.size >= 4)
    }
}
