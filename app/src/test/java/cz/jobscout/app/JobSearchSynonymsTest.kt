package cz.jobscout.app

import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.domain.ai.AiEngine
import cz.jobscout.app.domain.ai.AiInferenceRouter
import cz.jobscout.app.domain.ai.AiTaskExecutors
import cz.jobscout.app.domain.ai.TextInferenceBackend
import cz.jobscout.app.domain.ai.cloud.AiCompletionResult
import cz.jobscout.app.domain.ai.cloud.AiProviderType
import cz.jobscout.app.domain.ai.cloud.CloudAiClient
import cz.jobscout.app.domain.ai.cloud.JvmAesGcmCipher
import cz.jobscout.app.domain.ai.cloud.KeyValueStore
import cz.jobscout.app.domain.ai.cloud.SecureApiKeyStore
import javax.crypto.KeyGenerator
import cz.jobscout.app.domain.filter.JobSearchEngine
import cz.jobscout.app.domain.filter.JobSearchSynonyms
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JobSearchSynonymsTest {

    private fun job(
        id: String = "j1",
        title: String = "Pozice",
        company: String = "Firma s.r.o.",
        location: String = "Brno",
        snippet: String = "",
        fullDescription: String = ""
    ) = JobListingEntity(
        id = id,
        portalId = "jobs_cz",
        title = title,
        company = company,
        location = location,
        salaryText = "",
        salaryMin = null,
        salaryMax = null,
        url = "https://example.com/$id",
        snippet = snippet,
        hasHomeOffice = false,
        matchesFilters = true,
        filterReasons = "",
        fullDescription = fullDescription
    )

    @Test
    fun normalizeStripsDiacriticsAndCase() {
        assertEquals("ucetni", JobSearchSynonyms.normalize("Účetní"))
        assertEquals("prace z domova", JobSearchSynonyms.normalize("  Práce   z   Domova  "))
        assertEquals("ridic vzv", JobSearchSynonyms.normalize("ŘIDIČ VZV"))
    }

    @Test
    fun curatedClustersHaveRichCoverage() {
        assertTrue("Expected at least 40 synonym clusters", JobSearchSynonyms.clusters.size >= 40)
    }

    @Test
    fun offlineSynonymsMatchKeyCzechAndEnglishJobConcepts() {
        val homeOffice = JobSearchSynonyms.findOfflineSynonyms("práce z domova")
        assertTrue(homeOffice.any { it.equals("home office", ignoreCase = true) })
        assertTrue(homeOffice.any { it.equals("remote", ignoreCase = true) })

        val partTime = JobSearchSynonyms.findOfflineSynonyms("zkrácený úvazek")
        assertTrue(partTime.any { it.equals("part-time", ignoreCase = true) })

        val accounting = JobSearchSynonyms.findOfflineSynonyms("účetní")
        assertTrue(accounting.any { it.equals("fakturace", ignoreCase = true) })
        assertTrue(accounting.any { it.equals("accountant", ignoreCase = true) })

        val support = JobSearchSynonyms.findOfflineSynonyms("zákaznická podpora")
        assertTrue(support.any { it.equals("helpdesk", ignoreCase = true) })

        val junior = JobSearchSynonyms.findOfflineSynonyms("absolvent")
        assertTrue(junior.any { it.equals("junior", ignoreCase = true) })
    }

    @Test
    fun searchWithSynonymsExpandsRoleWhilePreservingCityConstraint() {
        val brnoInvoice = job(title = "Specialista fakturace", location = "Brno")
        val prahaInvoice = job(title = "Specialista fakturace", location = "Praha")

        assertFalse(JobSearchEngine.matchesQuery(brnoInvoice, "účetní Brno", includeSynonyms = false))
        assertTrue(JobSearchEngine.matchesQuery(brnoInvoice, "účetní Brno", includeSynonyms = true))
        assertFalse(JobSearchEngine.matchesQuery(prahaInvoice, "účetní Brno", includeSynonyms = true))
    }

    @Test
    fun multiWordSynonymPhraseMatchesAlternativePhrases() {
        val remoteJob = job(title = "Vývojář Kotlin", snippet = "100% remote, flexibilní tým", location = "Brno")
        assertFalse(JobSearchEngine.matchesQuery(remoteJob, "práce z domova", includeSynonyms = false))
        assertTrue(JobSearchEngine.matchesQuery(remoteJob, "práce z domova", includeSynonyms = true))
        assertTrue(JobSearchEngine.matchesQuery(remoteJob, "práce z domova Brno", includeSynonyms = true))
        assertFalse(JobSearchEngine.matchesQuery(remoteJob, "práce z domova Ostrava", includeSynonyms = true))
    }

    @Test
    fun disablingOfflineSynonymChipRemovesItFromMatching() {
        val invoiceJob = job(title = "Specialista fakturace", location = "Brno")
        assertTrue(
            JobSearchEngine.matchesQuery(
                job = invoiceJob,
                rawQuery = "účetní",
                includeSynonyms = true,
                disabledOfflineSynonyms = emptySet()
            )
        )
        assertFalse(
            JobSearchEngine.matchesQuery(
                job = invoiceJob,
                rawQuery = "účetní",
                includeSynonyms = true,
                disabledOfflineSynonyms = setOf("fakturace")
            )
        )
    }

    @Test
    fun aiExtraTermsBroadenMatchingCleanly() {
        val sapJob = job(title = "SAP konzultant", snippet = "Práce s účetním modulem")
        assertFalse(JobSearchEngine.matchesQuery(sapJob, "knihování", includeSynonyms = true))
        assertTrue(
            JobSearchEngine.matchesQuery(
                job = sapJob,
                rawQuery = "knihování",
                includeSynonyms = true,
                activeExtraTerms = setOf("SAP")
            )
        )
    }

    @Test
    fun aiSynonymExecutorParsesJsonArrayAndFallsBackGracefully() = runTest {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val fakeKeyStore = SecureApiKeyStore(
            object : KeyValueStore {
                private val m = mutableMapOf<String, String>()
                override fun getString(key: String) = m[key]
                override fun putString(key: String, value: String) { m[key] = value }
                override fun remove(key: String) { m.remove(key) }
            },
            JvmAesGcmCipher(key)
        )
        val fakeGemma = object : TextInferenceBackend {
            override val engine: AiEngine = AiEngine.GEMMA_E2B
            override val modelId: String = "gemma-4-test"
            override suspend fun isReady(): Boolean = true
            override suspend fun complete(systemPrompt: String, userPrompt: String, maxTokens: Int): AiCompletionResult =
                AiCompletionResult.Success(
                    text = """["knihování", "daňový specialista", "SAP", "fakturace"]""",
                    engine = AiEngine.GEMMA_E2B,
                    modelId = "gemma-4-test",
                    latencyMs = 15L
                )
        }
        val fakeAiCore = object : TextInferenceBackend {
            override val engine: AiEngine = AiEngine.AICORE
            override val modelId: String = "aicore-off"
            override suspend fun isReady(): Boolean = false
            override suspend fun complete(systemPrompt: String, userPrompt: String, maxTokens: Int): AiCompletionResult =
                AiCompletionResult.Failure("off")
        }
        val router = AiInferenceRouter(
            settingsProvider = { AppSettings.defaults().copy(aiProviderType = AiProviderType.LOCAL_GEMMA, requireChargingForAi = false) },
            localGemma = fakeGemma,
            localAiCore = fakeAiCore,
            cloudClient = CloudAiClient(OkHttpClient()),
            apiKeyStore = fakeKeyStore,
            isChargingProvider = { true }
        )

        val result = AiTaskExecutors.suggestSearchSynonyms("účetní", listOf("fakturace"), router)
        assertEquals(AiEngine.GEMMA_E2B, result.engine)
        assertTrue("knihování" in result.terms)
        assertTrue("daňový specialista" in result.terms)
        assertTrue("SAP" in result.terms)
        // Already shown offline synonym must be deduplicated
        assertFalse("fakturace" in result.terms)
    }
}
