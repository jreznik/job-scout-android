package cz.jobscout.app

import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.domain.ai.AiEngine
import cz.jobscout.app.domain.ai.AiInferenceRouter
import cz.jobscout.app.domain.ai.AiTaskExecutors
import cz.jobscout.app.domain.ai.TextInferenceBackend
import cz.jobscout.app.domain.ai.cloud.AiCompletionResult
import cz.jobscout.app.domain.ai.cloud.AiProviderType
import cz.jobscout.app.domain.ai.cloud.CloudAiClient
import cz.jobscout.app.domain.ai.cloud.JvmAesGcmCipher
import cz.jobscout.app.domain.ai.cloud.KeyValueStore
import okhttp3.OkHttpClient
import javax.crypto.KeyGenerator
import cz.jobscout.app.domain.ai.cloud.SecureApiKeyStore
import cz.jobscout.app.domain.fetcher.ParseFailureReason
import cz.jobscout.app.domain.fetcher.ParseTier
import cz.jobscout.app.domain.fetcher.PortalHtmlParser
import cz.jobscout.app.domain.fetcher.ResponseClassifier
import cz.jobscout.app.domain.fetcher.SelectorRuleSet
import cz.jobscout.app.domain.pipeline.PipelineRequest
import cz.jobscout.app.domain.pipeline.ResilientParsingPipeline
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GemmaExplainAndCompanyFixesTest {

    private class FakeBackend(
        override val engine: AiEngine,
        override val modelId: String,
        private val ready: Boolean,
        private val result: AiCompletionResult
    ) : TextInferenceBackend {
        override suspend fun isReady(): Boolean = ready
        override suspend fun complete(
            systemPrompt: String,
            userPrompt: String,
            maxTokens: Int
        ): AiCompletionResult = result
    }

    private fun sampleJob(): JobListingEntity = JobListingEntity(
        id = "jobs_cz_123",
        portalId = PortalId.JOBS_CZ.id,
        title = "Referent/referentka zakázek",
        company = "ELEKON, s.r.o.",
        location = "Vyškov-Město",
        salaryText = "45 000 – 55 000 Kč/měsíc",
        salaryMin = 45_000,
        salaryMax = 55_000,
        hasHomeOffice = true,
        url = "https://www.jobs.cz/rpd/123456/",
        snippet = "Hledáme posilu do dynamického kolektivu s flexibilní pracovní dobou.",
        publishedText = "Dnešní nabídka",
        fetchedAt = 1_700_000_000_000L,
        matchesFilters = true,
        filterReasons = ""
    )

    private fun routerWith(
        settings: AppSettings,
        gemma: TextInferenceBackend,
        isCharging: Boolean
    ): AiInferenceRouter = AiInferenceRouter(
        settingsProvider = { settings },
        localGemma = gemma,
        localAiCore = FakeBackend(AiEngine.AICORE, "", false, AiCompletionResult.Failure("off")),
        cloudClient = CloudAiClient(OkHttpClient()),
        apiKeyStore = SecureApiKeyStore(
            store = object : KeyValueStore {
                private val m = mutableMapOf<String, String>()
                override fun getString(key: String): String? = m[key]
                override fun putString(key: String, value: String) { m[key] = value }
                override fun remove(key: String) { m.remove(key) }
            },
            cipher = JvmAesGcmCipher(KeyGenerator.getInstance("AES").apply { init(256) }.generateKey())
        ),
        isChargingProvider = { isCharging }
    )

    @Test
    fun explainJob_propagatesChargingOnlyMessageInLocalAndAutoModes() = runBlocking {
        val gemma = FakeBackend(
            engine = AiEngine.GEMMA_E2B,
            modelId = "Gemma 4 E2B",
            ready = true,
            result = AiCompletionResult.Success("{}", AiEngine.GEMMA_E2B, "Gemma 4 E2B", 10L)
        )
        for (providerType in listOf(AiProviderType.LOCAL_GEMMA, AiProviderType.AUTO)) {
            val router = routerWith(
                settings = AppSettings(aiProviderType = providerType, requireChargingForAi = true),
                gemma = gemma,
                isCharging = false
            )
            val report = AiTaskExecutors.explainJobAndHrJargon(sampleJob(), router)
            assertEquals(AiEngine.RULES, report.engine)
            assertTrue(
                "Expected charging-only Czech note for $providerType, got: ${report.statusNoteCz}",
                report.statusNoteCz.contains("nabíjení", ignoreCase = true)
            )
        }
    }

    @Test
    fun explainJob_propagatesFailureReasonWhenBackendFails() = runBlocking {
        val gemma = FakeBackend(
            engine = AiEngine.GEMMA_E2B,
            modelId = "Gemma 4 E2B",
            ready = true,
            result = AiCompletionResult.Failure("Nedostatek paměti RAM pro běh modelu Gemma 4 E2B.")
        )
        val router = routerWith(
            settings = AppSettings(aiProviderType = AiProviderType.LOCAL_GEMMA, requireChargingForAi = false),
            gemma = gemma,
            isCharging = false
        )
        val report = AiTaskExecutors.explainJobAndHrJargon(sampleJob(), router)
        assertEquals(AiEngine.RULES, report.engine)
        assertTrue(report.statusNoteCz.contains("Nedostatek paměti RAM"))
    }

    @Test
    fun explainJob_parsesFencedJsonAndHandlesPlainCzechTextResiliently() = runBlocking {
        val fence = "\u0060\u0060\u0060"
        val fencedJson = "Tady je analýza:\n" + fence + "json\n" +
            """{"summaryCz":"Solidní pozice ve Vyškově s férovým rozpětím 45–55 tis. Kč.","translations":[{"phrase":"dynamický kolektiv","meaning":"rychlejší tempo změn"}],"unclearCriteria":["Rozsah home office"]}""" +
            "\n" + fence
        val gemmaFenced = FakeBackend(
            engine = AiEngine.GEMMA_E2B,
            modelId = "Gemma 4 E2B",
            ready = true,
            result = AiCompletionResult.Success(fencedJson, AiEngine.GEMMA_E2B, "Gemma 4 E2B", 42L)
        )
        val routerFenced = routerWith(
            settings = AppSettings(aiProviderType = AiProviderType.LOCAL_GEMMA, requireChargingForAi = false),
            gemma = gemmaFenced,
            isCharging = true
        )
        val r1 = AiTaskExecutors.explainJobAndHrJargon(sampleJob(), routerFenced)
        assertEquals(AiEngine.GEMMA_E2B, r1.engine)
        assertTrue(r1.summaryCz.contains("Vyškově"))
        assertEquals(1, r1.translations.size)
        assertEquals("", r1.statusNoteCz)

        val plainCzech = "Pozice nabízí transparentní mzdu 45–55 tisíc Kč a možnost práce z domova. Doporučuji se na pohovoru zeptat na přesný počet dnů home office týdně."
        val gemmaPlain = FakeBackend(
            engine = AiEngine.GEMMA_E2B,
            modelId = "Gemma 4 E2B",
            ready = true,
            result = AiCompletionResult.Success(plainCzech, AiEngine.GEMMA_E2B, "Gemma 4 E2B", 55L)
        )
        val routerPlain = routerWith(
            settings = AppSettings(aiProviderType = AiProviderType.LOCAL_GEMMA, requireChargingForAi = false),
            gemma = gemmaPlain,
            isCharging = true
        )
        val r2 = AiTaskExecutors.explainJobAndHrJargon(sampleJob(), routerPlain)
        assertEquals(AiEngine.GEMMA_E2B, r2.engine)
        assertEquals(plainCzech, r2.summaryCz)
        assertEquals("", r2.statusNoteCz)
    }

    private fun gemmaRouterReturning(text: String): AiInferenceRouter = routerWith(
        settings = AppSettings(aiProviderType = AiProviderType.LOCAL_GEMMA, requireChargingForAi = false),
        gemma = FakeBackend(AiEngine.GEMMA_E2B, "Gemma 4 E2B", true, AiCompletionResult.Success(text, AiEngine.GEMMA_E2B, "Gemma 4 E2B", 30L)),
        isCharging = true
    )

    @Test
    fun explainJob_recoversTruncatedGemmaJsonWithoutLeakingRawJson() = runBlocking {
        val truncated = "{\n\"summaryCz\": \"Hledáme Senior .NET Developera, který bude zodpovědný za modernizaci a automatizaci Notina finančních systémů. Nabízí se rozvoj a flexibilní pracovní podmínky.\",\n" +
            "\"translations\": [\n{\n\"phrase\": \"Senior .NET Developera\",\n\"meaning\": \"Senior vývojář s pokročilými znalostmi jazyka .NET\"\n},\n" +
            "{\n\"phrase\": \"refaktoring legacy logiky\",\n\"meaning\": \"přepis starého \\\"zděděného\\\" kódu\"\n},\n" +
            "{\n\"phrase\": \"Tech Stack: .NET 10, MS SQL, Kafka\",\n\"meaning\": \"Technologický stack zahrnující .NET, DevOps nástroje (CI/"
        val r = AiTaskExecutors.explainJobAndHrJargon(sampleJob(), gemmaRouterReturning(truncated))
        assertEquals(AiEngine.GEMMA_E2B, r.engine)
        assertTrue(r.summaryCz.startsWith("Hledáme Senior .NET Developera"))
        assertFalse(r.summaryCz.contains("{"))
        assertFalse(r.summaryCz.contains("summaryCz"))
        assertFalse(r.summaryCz.contains("translations"))
        assertEquals(2, r.translations.size)
        assertEquals("Senior .NET Developera", r.translations[0].phrase)
        assertEquals("přepis starého \"zděděného\" kódu", r.translations[1].plainCzechMeaning)
        assertEquals("", r.statusNoteCz)
    }

    @Test
    fun explainJob_parsesCompleteJsonWithUnclearCriteria() = runBlocking {
        val json = """{"summaryCz":"Stabilní role.","translations":[{"phrase":"mladý kolektiv","meaning":"spíše mladší tým"}],"unclearCriteria":["Kolik dní home office?","Jaký je bonus?"]}"""
        val r = AiTaskExecutors.explainJobAndHrJargon(sampleJob(), gemmaRouterReturning(json))
        assertEquals("Stabilní role.", r.summaryCz)
        assertEquals(1, r.translations.size)
        assertEquals(listOf("Kolik dní home office?", "Jaký je bonus?"), r.unclearCriteriaNotes)
    }

    @Test
    fun explainJob_unrecoverableBrokenJsonFallsBackToRulesWithoutRawJson() = runBlocking {
        val broken = "{\n\"summaryCz\": \"Tohle je useknut"
        val r = AiTaskExecutors.explainJobAndHrJargon(sampleJob(), gemmaRouterReturning(broken))
        assertEquals(AiEngine.RULES, r.engine)
        assertFalse(r.summaryCz.contains("{"))
        assertFalse(r.summaryCz.contains("summaryCz"))
        assertTrue(r.statusNoteCz.contains("neúplnou"))
    }

    @Test
    fun jobsCzParser_extractsCompanyLocationAndSalaryFromLabeledSnippetWithNarrowSpaces() {
        val nbsp = "\u202F"
        val html = "<html><body>" +
            "<article class=\"SearchResultCard\">" +
            "<h2 class=\"SearchResultCard__title\"><a class=\"SearchResultCard__titleLink\" href=\"https://www.jobs.cz/rpd/2001234567/\">Referent/referentka zakázek</a></h2>" +
            "<div class=\"SearchResultCard__body\">Dnešní nabídka Lokalita:Vyškov-Město Název firmy:ELEKON, s.r.o. Typ úvazku:Plný úvazek Plat:45" + nbsp + "000 – 55" + nbsp + "000 Kč/měsíc Možnost práce z domova</div>" +
            "</article></body></html>"

        val listings = PortalHtmlParser.parse(PortalId.JOBS_CZ, html, "https://www.jobs.cz/prace/")
        assertEquals(1, listings.size)
        val item = listings.first()
        assertEquals("Referent/referentka zakázek", item.title)
        assertEquals("ELEKON, s.r.o.", item.company)
        assertEquals("Vyškov-Město", item.location)
        assertEquals("45 000 – 55 000 Kč/měsíc", item.salaryText)
    }

    @Test
    fun directCompanyAdapters_parseSeznamO2NotinoRohlikTmobileVodafoneAndWorkday() = runBlocking {
        val pipeline = ResilientParsingPipeline()

        val seznamHtml = """<html><body><a class="box mb-2" href="https://o-seznam.cz/kariera/501084-ml-researcher/"><h2>Machine Learning Researcher</h2><p><span class="text-complement">Brno</span> • Plný úvazek</p></a></body></html>"""
        val seznamRes = pipeline.execute(
            PipelineRequest(
                sourceId = "company:seznam",
                portalId = PortalId.JOBS_CZ,
                baseUrl = "https://o-seznam.cz/kariera/volne-pozice/",
                rawBody = seznamHtml,
                adapterType = "html_list",
                selectorRules = SelectorRuleSet(
                    parserVersion = 2,
                    cardSelectors = listOf("a.box[href*='/kariera/']"),
                    titleSelectors = listOf("h2"),
                    locationSelectors = listOf("span.text-complement"),
                    jobUrlHints = listOf("/kariera/")
                ),
                defaultCompany = "Seznam.cz",
                directEmployer = true
            )
        )
        assertEquals(ParseFailureReason.NONE, seznamRes.failureReason)
        assertEquals(1, seznamRes.listings.size)
        assertEquals("Machine Learning Researcher", seznamRes.listings[0].title)
        assertEquals("Brno", seznamRes.listings[0].location)

        val o2Html = """<html><body><ul class="space-y-4"><li class="group" wire:key="posting-1225"><a href="https://kariera.o2.cz/technicky-specialista-sap-rmca-praha"><div><h4>Technický specialista SAP - RMCA (m/ž)</h4></div><div><span class="text-sm rounded-full px-3">Praha</span></div></a></li></ul></body></html>"""
        val o2Res = pipeline.execute(
            PipelineRequest(
                sourceId = "company:o2-cz",
                portalId = PortalId.JOBS_CZ,
                baseUrl = "https://kariera.o2.cz/volne-pozice",
                rawBody = o2Html,
                adapterType = "html_list",
                selectorRules = SelectorRuleSet(
                    parserVersion = 2,
                    cardSelectors = listOf("ul.space-y-4 li.group"),
                    linkSelectors = listOf("a[href]"),
                    titleSelectors = listOf("h4"),
                    locationSelectors = listOf("span.rounded-full"),
                    jobUrlHints = listOf("kariera.o2.cz/")
                ),
                defaultCompany = "O2 Czech Republic",
                directEmployer = true
            )
        )
        assertEquals(ParseFailureReason.NONE, o2Res.failureReason)
        assertEquals(1, o2Res.listings.size)
        assertEquals("Technický specialista SAP - RMCA (m/ž)", o2Res.listings[0].title)
        assertEquals("Praha", o2Res.listings[0].location)

        val notinoHtml = """<html><body><div class="uk-card uk-card-default uk-card--job"><a class="uk-link" href="https://career.notino.cz/job/500967-senior-backend-developer"><h3 class="uk-title">Senior Backend Developer</h3></a><div class="uk-card__info">Brno, CZ On-site</div></div></body></html>"""
        val notinoRes = pipeline.execute(
            PipelineRequest(
                sourceId = "company:notino",
                portalId = PortalId.JOBS_CZ,
                baseUrl = "https://career.notino.cz/free-positions",
                rawBody = notinoHtml,
                adapterType = "html_list",
                selectorRules = SelectorRuleSet(
                    parserVersion = 2,
                    cardSelectors = listOf("div.uk-card--job"),
                    linkSelectors = listOf("a.uk-link[href*='/job/']", "a[href*='/job/']"),
                    titleSelectors = listOf("h3.uk-title", "h3"),
                    locationSelectors = listOf("div.uk-card__info"),
                    jobUrlHints = listOf("/job/")
                ),
                defaultCompany = "Notino",
                directEmployer = true
            )
        )
        assertEquals(ParseFailureReason.NONE, notinoRes.failureReason)
        assertEquals(1, notinoRes.listings.size)
        assertEquals("Senior Backend Developer", notinoRes.listings[0].title)
        assertTrue(notinoRes.listings[0].location.contains("Brno"))

        val rohlikJson = """{"jobs":[{"title":"Area Manager - Lift","location":"Ostrava FC","address":{"postalAddress":{"addressCountry":"Czech Republic","addressLocality":"Ostrava"}},"jobUrl":"https://jobs.ashbyhq.com/rohlik/84fa37e8","department":"Operations","employmentType":"FullTime","isRemote":false},{"title":"Berlin Warehouse Lead","location":"Berlin, Germany","address":{"postalAddress":{"addressCountry":"Germany","addressLocality":"Berlin"}},"jobUrl":"https://jobs.ashbyhq.com/rohlik/berlin-1","department":"Operations","employmentType":"FullTime","isRemote":false}]}"""
        val rohlikRes = pipeline.execute(
            PipelineRequest(
                sourceId = "company:rohlik",
                portalId = PortalId.JOBS_CZ,
                baseUrl = "https://api.ashbyhq.com/posting-api/job-board/rohlik",
                rawBody = rohlikJson,
                adapterType = "ashby",
                defaultCompany = "Rohlik Group",
                directEmployer = true,
                countryFilter = "Czech"
            )
        )
        assertEquals(ParseFailureReason.NONE, rohlikRes.failureReason)
        assertEquals(ParseTier.TIER1_STRUCTURED, rohlikRes.tierUsed)
        assertEquals(1, rohlikRes.listings.size)
        assertEquals("Area Manager - Lift", rohlikRes.listings[0].title)

        val workdayEmptyCz = """{"total":1,"jobPostings":[{"title":"Enterprise Account Executive","locationsText":"Remote US TX","externalPath":"/job/Remote-US-TX/Enterprise-Account-Executive_R-1","postedOn":"Posted Today"}]}"""
        val wdRes = pipeline.execute(
            PipelineRequest(
                sourceId = "company:redhat-cz",
                portalId = PortalId.JOBS_CZ,
                baseUrl = "https://redhat.wd5.myworkdayjobs.com/wday/cxs/redhat/jobs/jobs",
                rawBody = workdayEmptyCz,
                adapterType = "workday",
                defaultCompany = "Red Hat",
                directEmployer = true,
                countryFilter = "Czech"
            )
        )
        assertEquals(ParseFailureReason.EMPTY_RESULTS, wdRes.failureReason)
        assertFalse(wdRes.failureReason.isFailure)

        val emptyHtml = "<html><body><h1>Volné pozice</h1><p>Aktuálně nemáme žádné volné pozice pro zvolený filtr. Mzda a úvazek budou upřesněny.</p></body></html>"
        assertEquals(ParseFailureReason.EMPTY_RESULTS, ResponseClassifier.classifyZeroListings(emptyHtml))
    }
}
