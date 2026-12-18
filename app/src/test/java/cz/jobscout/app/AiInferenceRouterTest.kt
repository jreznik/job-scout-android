package cz.jobscout.app

import com.google.gson.Gson
import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.db.PendingParserFixDao
import cz.jobscout.app.data.db.PendingParserFixEntity
import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.data.model.SourceCooldownOption
import cz.jobscout.app.domain.ai.AiEngine
import cz.jobscout.app.domain.ai.AiInferenceRouter
import cz.jobscout.app.domain.ai.AiProvenance
import cz.jobscout.app.domain.ai.AiTaskExecutors
import cz.jobscout.app.domain.ai.CheckBudget
import cz.jobscout.app.domain.ai.RoutedLlmExtractionFallback
import cz.jobscout.app.domain.ai.SelfHealingCoordinator
import cz.jobscout.app.domain.ai.TextInferenceBackend
import cz.jobscout.app.domain.ai.cloud.AiCompletionResult
import cz.jobscout.app.domain.ai.cloud.AiProviderType
import cz.jobscout.app.domain.ai.cloud.CloudAiClient
import cz.jobscout.app.domain.ai.cloud.CloudAiProvider
import cz.jobscout.app.domain.ai.cloud.JvmAesGcmCipher
import cz.jobscout.app.domain.ai.cloud.KeyValueStore
import cz.jobscout.app.domain.ai.cloud.SecureApiKeyStore
import cz.jobscout.app.domain.fetcher.ParseFailureReason
import cz.jobscout.app.domain.health.SourceHealthManager
import cz.jobscout.app.domain.pipeline.LlmFallbackResult
import cz.jobscout.app.domain.pipeline.PipelineRequest
import cz.jobscout.app.domain.pipeline.ResilientParsingPipeline
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.KeyGenerator

class AiInferenceRouterTest {

    private class FakeBackend(
        override val engine: AiEngine,
        override val modelId: String,
        var ready: Boolean,
        var reply: () -> AiCompletionResult = { AiCompletionResult.Success("ok", engine, modelId, 12L) }
    ) : TextInferenceBackend {
        override suspend fun isReady(): Boolean = ready
        override suspend fun complete(systemPrompt: String, userPrompt: String, maxTokens: Int): AiCompletionResult = reply()
    }

    private class FakeKeyStore : KeyValueStore {
        private val map = mutableMapOf<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
    }

    private fun newKeyStore(): SecureApiKeyStore {
        val kg = KeyGenerator.getInstance("AES").apply { init(256) }
        return SecureApiKeyStore(FakeKeyStore(), JvmAesGcmCipher(kg.generateKey()))
    }

    private fun fakeCloudClient(replyText: String): CloudAiClient {
        val quoted = Gson().toJson(replyText)
        val interceptor = Interceptor { chain ->
            val req = chain.request()
            val bodyJson = when {
                req.url.host.contains("anthropic") ->
                    "{\"content\":[{\"type\":\"text\",\"text\":" + quoted + "}]}"
                req.url.host.contains("googleapis") ->
                    "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":" + quoted + "}]}}]}"
                else ->
                    "{\"choices\":[{\"message\":{\"content\":" + quoted + "}}]}"
            }
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(bodyJson.toResponseBody("application/json".toMediaType()))
                .build()
        }
        return CloudAiClient(OkHttpClient.Builder().addInterceptor(interceptor).build())
    }

    private fun sampleJob() = JobListingEntity(
        id = "job_1",
        portalId = "jobs_cz",
        title = "Finanční analytik",
        company = "BrnoTech s.r.o.",
        location = "Brno",
        salaryText = "55 000 Kč",
        salaryMin = 55000,
        salaryMax = 55000,
        url = "https://www.jobs.cz/rpd/1",
        snippet = "Dynamický mladý kolektiv, home office dle dohody, SAP a Excel nutností.",
        hasHomeOffice = true,
        matchesFilters = true,
        filterReasons = "",
        matchScore = 62,
        scoreReasons = "Mzda odpovídá"
    )

    @Test
    fun autoPriorityPrefersGemmaThenAiCoreThenCloudThenRules() = runBlocking {
        val keys = newKeyStore().apply { saveKey(CloudAiProvider.CLAUDE, "sk-ant-1234567890") }
        val gemma = FakeBackend(AiEngine.GEMMA_E2B, "Gemma 4 E2B", ready = true)
        val aicore = FakeBackend(AiEngine.AICORE, "Gemini Nano", ready = true)
        val router = AiInferenceRouter(
            settingsProvider = { AppSettings(aiProviderType = AiProviderType.AUTO) },
            localGemma = gemma,
            localAiCore = aicore,
            cloudClient = fakeCloudClient("cloud"),
            apiKeyStore = keys
        )

        assertEquals(AiEngine.GEMMA_E2B, router.resolveActiveEngine().engine)

        gemma.ready = false
        assertEquals(AiEngine.AICORE, router.resolveActiveEngine().engine)

        aicore.ready = false
        assertEquals(AiEngine.CLAUDE, router.resolveActiveEngine().engine)

        keys.deleteKey(CloudAiProvider.CLAUDE)
        val fallback = router.resolveActiveEngine()
        assertEquals(AiEngine.RULES, fallback.engine)
        assertFalse(fallback.ready)
    }

    @Test
    fun disabledModeNeverCallsAnyModelAndBudgetEnforcesCap() = runBlocking {
        val keys = newKeyStore().apply { saveKey(CloudAiProvider.GROK, "xai-1234567890") }
        val gemma = FakeBackend(AiEngine.GEMMA_E2B, "Gemma 4 E2B", ready = true)
        val aicore = FakeBackend(AiEngine.AICORE, "Gemini Nano", ready = false)

        val disabledRouter = AiInferenceRouter(
            settingsProvider = { AppSettings(aiProviderType = AiProviderType.DISABLED) },
            localGemma = gemma,
            localAiCore = aicore,
            cloudClient = fakeCloudClient("ok"),
            apiKeyStore = keys
        )
        assertFalse(disabledRouter.resolveActiveEngine().ready)
        assertTrue(disabledRouter.complete("s", "u") is AiCompletionResult.Failure)

        val activeRouter = AiInferenceRouter(
            settingsProvider = { AppSettings(aiProviderType = AiProviderType.CLOUD_GROK) },
            localGemma = gemma,
            localAiCore = aicore,
            cloudClient = fakeCloudClient("ok"),
            apiKeyStore = keys
        )
        val budget = CheckBudget(2)
        assertTrue(activeRouter.complete("s", "u", budget = budget) is AiCompletionResult.Success)
        assertTrue(activeRouter.complete("s", "u", budget = budget) is AiCompletionResult.Success)
        val third = activeRouter.complete("s", "u", budget = budget)
        assertTrue(third is AiCompletionResult.Failure)
        assertEquals(2, budget.used())
        assertEquals(0, budget.remaining())
    }

    @Test
    fun allFiveAiHooksTagExactProvenanceAndFallBackCleanlyToRules() = runBlocking {
        val keys = newKeyStore()
        val aicore = FakeBackend(AiEngine.AICORE, "Gemini Nano", ready = false)

        // Hook 1: Tier-3 extraction
        val gemmaExtract = FakeBackend(AiEngine.GEMMA_E2B, "Gemma 4 E2B", ready = true) {
            AiCompletionResult.Success(
                """{"jobs":[{"title":"Účetní junior","company":"Alfa","location":"Brno","salaryText":"45 000 Kč","url":"/job/1","snippet":"HPP"}]}""",
                AiEngine.GEMMA_E2B, "Gemma 4 E2B", 40L
            )
        }
        val router1 = AiInferenceRouter({ AppSettings() }, gemmaExtract, aicore, fakeCloudClient(""), keys)
        val tier3 = RoutedLlmExtractionFallback(router1)
        val extracted = tier3.extractListings("jobs_cz", "https://www.jobs.cz/", "<div>Účetní junior</div>")
        assertTrue(extracted is LlmFallbackResult.Extracted)
        val extOk = extracted as LlmFallbackResult.Extracted
        assertEquals(AiEngine.GEMMA_E2B, extOk.engine)
        assertEquals("Gemma 4 E2B", extOk.listings.first().aiModelUsed)

        // Hook 2: Semantic scoring enrichment
        val gemmaScore = FakeBackend(AiEngine.GEMMA_E4B, "Gemma 4 E4B", ready = true) {
            AiCompletionResult.Success(
                """{"scoreDelta":10,"reasonCz":"Silná shoda s požadavky na finance v Brně včetně home office."}""",
                AiEngine.GEMMA_E4B, "Gemma 4 E4B", 30L
            )
        }
        val router2 = AiInferenceRouter({ AppSettings() }, gemmaScore, aicore, fakeCloudClient(""), keys)
        val enriched = AiTaskExecutors.enrichJobRelevance(sampleJob(), FilterConfig.defaults(), router2, CheckBudget(5))
        assertNotNull(enriched)
        assertEquals(72, enriched!!.updatedJob.matchScore)
        assertEquals("Gemma 4 E4B", enriched.updatedJob.aiModelUsed)
        assertEquals("Hodnocení", enriched.updatedJob.aiContributions)

        // Hook 3: HR jargon & plain-Czech summary (via Cloud Grok)
        keys.saveKey(CloudAiProvider.GROK, "xai-test-key-4321")
        val grokJson = """{"summaryCz":"Solidní finanční pozice v Brně se mzdou 55 tis. Kč.","translations":[{"phrase":"Dynamický kolektiv","meaning":"Vyšší tempo práce."}],"unclearCriteria":["Ověřte přesný počet dnů home office."]}"""
        val router3 = AiInferenceRouter(
            { AppSettings(aiProviderType = AiProviderType.CLOUD_GROK) },
            FakeBackend(AiEngine.GEMMA_E2B, "", ready = false),
            aicore,
            fakeCloudClient(grokJson),
            keys
        )
        val jargon = AiTaskExecutors.explainJobAndHrJargon(sampleJob(), router3)
        assertEquals(AiEngine.GROK, jargon.engine)
        assertTrue(jargon.summaryCz.contains("Brně"))
        assertEquals(1, jargon.translations.size)
        assertTrue(AiProvenance.outputProvenanceLine(jargon.engine, jargon.modelId).contains("Grok"))

        // Hook 4: Natural-language profile parser with Must-Have / Nice-to-Have / Deal-Breakers
        val nlJson = """{"suggestedName":"Marketing Plzeň","fields":["marketing"],"cities":["Plzeň"],"radiusKm":25,"minSalaryCzk":42000,"homeOfficeMode":"hybrid","excludeAgencies":true,"mustHave":["SEO"],"niceToHave":["angličtina"],"dealBreakers":["směny"],"highlights":["Marketing v Plzni od 42 000 Kč"]}"""
        val router4 = AiInferenceRouter(
            { AppSettings(aiProviderType = AiProviderType.CLOUD_GROK) },
            FakeBackend(AiEngine.GEMMA_E2B, "", ready = false),
            aicore,
            fakeCloudClient(nlJson),
            keys
        )
        val preview = AiTaskExecutors.parseNaturalLanguageProfile("Marketing Plzeň od 42000, musím SEO, nechci směny", router4)
        assertEquals(AiEngine.GROK, preview.engine)
        assertEquals("Marketing Plzeň", preview.suggestedName)
        assertTrue(preview.config.mustHaveKeywords.contains("SEO"))
        assertTrue(preview.config.dealBreakerKeywords.contains("směny"))

        // Hook 5: Self-healing coordinator tags AI model when AI proposes valid selectors
        val storedFixes = mutableListOf<PendingParserFixEntity>()
        val fakeDao = object : PendingParserFixDao {
            override fun observePending(): Flow<List<PendingParserFixEntity>> = MutableStateFlow(storedFixes)
            override suspend fun getAllSync(): List<PendingParserFixEntity> = storedFixes
            override suspend fun getById(id: String): PendingParserFixEntity? = storedFixes.firstOrNull { it.id == id }
            override suspend fun upsert(entity: PendingParserFixEntity) { storedFixes += entity }
            override suspend fun setStatus(id: String, status: String) {}
        }
        val selectorJson = """{"cardSelector":"div.job-item","titleSelector":"h2","companySelector":".co","locationSelector":".loc","salarySelector":".sal","linkSelector":"a"}"""
        val router5 = AiInferenceRouter(
            { AppSettings(aiProviderType = AiProviderType.CLOUD_GROK) },
            FakeBackend(AiEngine.GEMMA_E2B, "", ready = false),
            aicore,
            fakeCloudClient(selectorJson),
            keys
        )
        val html = """<html><body>
            <div class="job-item"><a href="/j/1"><h2>Účetní senior</h2></a><span class="co">Firma A</span><span class="loc">Brno</span></div>
            <div class="job-item"><a href="/j/2"><h2>Finanční kontrolor</h2></a><span class="co">Firma B</span><span class="loc">Brno</span></div>
        </body></html>"""
        val fix = SelfHealingCoordinator(fakeDao, router5).analyzeAndQueueProposal("jobs_cz", "Jobs.cz", "https://www.jobs.cz/", html)
        assertNotNull(fix)
        assertEquals("Grok", fix!!.generatedBy)
        assertTrue(AiProvenance.parserFixOrigin(fix.generatedBy).contains("Grok"))
    }

    @Test
    fun missingAiNeverBlamesMissingModelOrPausesSourceForMissingAi() = runBlocking {
        val html = "<html><body><div>" + "Volné pozice mzda Kč plný úvazek home office ".repeat(12) + "</div></body></html>"
        val res = ResilientParsingPipeline().execute(
            PipelineRequest("company:notino", PortalId.JOBS_CZ, "https://career.notino.cz/free-positions", html)
        )
        assertFalse("Must never emit TIER3_MODEL_NOT_INSTALLED", res.failureReason == ParseFailureReason.TIER3_MODEL_NOT_INSTALLED)
        assertFalse("Must never say 'Chybí lokální AI model'", res.failureReason.labelCz.contains("Chybí lokální AI model"))
        assertFalse("TIER3_MODEL_NOT_INSTALLED must never be treated as a failure", ParseFailureReason.TIER3_MODEL_NOT_INSTALLED.isFailure)

        val health = SourceHealthManager.recordFailure(
            existing = null,
            sourceId = "company:notino",
            sourceName = "Notino",
            sourceType = "direct_company",
            parserVersion = 1,
            reason = ParseFailureReason.TIER3_MODEL_NOT_INSTALLED,
            errorMessage = "",
            cooldownOption = SourceCooldownOption.HOURS_24,
            nowMs = 1_000_000L
        )
        assertEquals("DEGRADED", health.state)
    }

    @Test
    fun appSettingsSerializesAndDeserializesV04AiFields() {
        val original = AppSettings(
            aiProviderType = AiProviderType.CLOUD_GROK,
            claudeModel = "claude-opus-4-6",
            geminiModel = "gemini-2.5-pro",
            openaiModel = "gpt-4.1-mini",
            grokModel = "grok-4",
            aiMaxCallsPerCheck = 25
        )
        val restored = AppSettings.deserialize(original.serialize())
        assertEquals(AiProviderType.CLOUD_GROK, restored.aiProviderType)
        assertEquals("claude-opus-4-6", restored.claudeModel)
        assertEquals("gemini-2.5-pro", restored.geminiModel)
        assertEquals("gpt-4.1-mini", restored.openaiModel)
        assertEquals("grok-4", restored.grokModel)
        assertEquals(25, restored.aiMaxCallsPerCheck)
    }
}
