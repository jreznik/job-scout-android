package cz.jobscout.app

import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.domain.fetcher.ParseFailureReason
import cz.jobscout.app.domain.fetcher.ParseTier
import cz.jobscout.app.domain.fetcher.ParsedJobListing
import cz.jobscout.app.domain.fetcher.SelectorRuleSet
import cz.jobscout.app.domain.pipeline.HtmlSkeletonBuilder
import cz.jobscout.app.domain.pipeline.LlmExtractionFallback
import cz.jobscout.app.domain.pipeline.LlmFallbackResult
import cz.jobscout.app.domain.pipeline.PipelineRequest
import cz.jobscout.app.domain.pipeline.ResilientParsingPipeline
import cz.jobscout.app.domain.pipeline.StructuredFeedExtractors
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResilientParsingPipelineTest {

    @Test
    fun tier1ExtractsSchemaOrgJsonLdJobPosting() = runTest {
        val html = """
            <html><head>
            <script type="application/ld+json">
            {
              "@context": "https://schema.org/",
              "@type": "JobPosting",
              "title": "Finanční analytik",
              "url": "https://kariera.albert.cz/volna-pozice/123/financni-analytik",
              "datePosted": "2026-12-18",
              "hiringOrganization": { "@type": "Organization", "name": "Albert Česká republika" },
              "jobLocation": { "@type": "Place", "address": { "addressLocality": "Brno", "addressRegion": "Jihomoravský kraj" } },
              "jobLocationType": "TELECOMMUTE",
              "baseSalary": { "@type": "MonetaryAmount", "currency": "CZK", "value": { "minValue": 52000, "maxValue": 64000 } },
              "description": "<p>Hledáme kolegu do financí s možností práce z domova.</p>"
            }
            </script>
            </head><body><h1>Finanční analytik</h1></body></html>
        """.trimIndent()

        val pipeline = ResilientParsingPipeline()
        val res = pipeline.execute(
            PipelineRequest(
                sourceId = "company:albert",
                portalId = PortalId.JOBS_CZ,
                baseUrl = "https://kariera.albert.cz/volna-pozice/123/financni-analytik",
                rawBody = html,
                directEmployer = true
            )
        )

        assertEquals(ParseTier.TIER1_STRUCTURED, res.tierUsed)
        assertEquals(ParseFailureReason.NONE, res.failureReason)
        assertEquals(1, res.listings.size)
        val job = res.listings.first()
        assertEquals("Finanční analytik", job.title)
        assertEquals("Albert Česká republika", job.company)
        assertTrue(job.location.contains("Brno"))
        assertTrue(job.salaryText.contains("52000"))
        assertTrue(job.snippet.contains("Home office"))
        assertEquals(true, job.isDirectEmployerHint)
    }

    @Test
    fun tier1ParsesJobSitemapXmlWithUrlFilter() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
              <url><loc>https://kariera.lidl.cz/jobs/vedouci-prodejny-brno-101</loc><lastmod>2026-12-17</lastmod></url>
              <url><loc>https://kariera.lidl.cz/o-nas/benefity</loc><lastmod>2026-12-01</lastmod></url>
              <url><loc>https://kariera.lidl.cz/jobs/asistent-logistik-102</loc><lastmod>2026-12-18</lastmod></url>
            </urlset>
        """.trimIndent()

        val entries = StructuredFeedExtractors.parseJobSitemapXml(xml, urlContainsFilter = "/jobs/")
        assertEquals(2, entries.size)
        assertEquals("https://kariera.lidl.cz/jobs/vedouci-prodejny-brno-101", entries[0].url)
        assertEquals("2026-12-17", entries[0].lastMod)
    }

    @Test
    fun tier1ParsesSmartRecruitersAshbyPhenomAndJsonFragment() = runTest {
        val pipeline = ResilientParsingPipeline()

        // SmartRecruiters (Bosch ČR)
        val srJson = """
            {"content":[{"id":"7439991","name":"Controls Engineer","releasedDate":"2026-12-15","company":{"identifier":"BoschGroup"},"location":{"city":"Brno","region":"South Moravia","remote":true},"department":{"label":"Engineering"},"typeOfEmployment":{"label":"Full-time"}}]}
        """.trimIndent()
        val srRes = pipeline.execute(
            PipelineRequest("company:bosch-cz", PortalId.JOBS_CZ, "https://api.smartrecruiters.com/", srJson, adapterType = "smartrecruiters", defaultCompany = "Bosch ČR")
        )
        assertEquals(ParseTier.TIER1_STRUCTURED, srRes.tierUsed)
        assertEquals(1, srRes.listings.size)
        assertEquals("Controls Engineer", srRes.listings[0].title)
        assertTrue(srRes.listings[0].url.contains("BoschGroup/7439991"))

        // Ashby (Gen Digital)
        val ashbyJson = """
            {"jobs":[
              {"title":"Security Analyst","location":"Brno, Czech Republic","isRemote":true,"jobUrl":"https://jobs.ashbyhq.com/gen-digital/111","publishedAt":"2026-12-16","department":"Security"},
              {"title":"US Sales Rep","location":"Austin, TX, USA","isRemote":false,"jobUrl":"https://jobs.ashbyhq.com/gen-digital/222"}
            ]}
        """.trimIndent()
        val ashbyRes = pipeline.execute(
            PipelineRequest("company:gen-digital", PortalId.JOBS_CZ, "https://api.ashbyhq.com/", ashbyJson, adapterType = "ashby", defaultCompany = "Gen Digital")
        )
        assertEquals(ParseTier.TIER1_STRUCTURED, ashbyRes.tierUsed)
        assertEquals(1, ashbyRes.listings.size)
        assertEquals("Security Analyst", ashbyRes.listings[0].title)

        // Phenom embedded JSON (Thermo Fisher)
        val phenomHtml = """
            <html><body><script>
            var phApp = {"ddo":{"eagerLoadRefineSearch":{"data":{"jobs":[{"jobSeqNo":"TF-9988","title":"Lab Specialist","city":"Brno","country":"Czechia","postedDate":"2026-12-18","category":"R&D"}]}}}};
            </script></body></html>
        """.trimIndent()
        val phenomRes = pipeline.execute(
            PipelineRequest("company:thermofisher-brno", PortalId.JOBS_CZ, "https://jobs.thermofisher.com/global/en/search-results", phenomHtml, adapterType = "phenom", defaultCompany = "Thermo Fisher")
        )
        assertEquals(ParseTier.TIER1_STRUCTURED, phenomRes.tierUsed)
        assertEquals(1, phenomRes.listings.size)
        assertEquals("Lab Specialist", phenomRes.listings[0].title)

        // Kofola JSON HTML-fragment
        val kofolaJson = """{"next":false,"count":1,"html":"<article><h2><a href='/kariera/obchodni-zastupce'>Obchodní zástupce</a></h2><span class='location'>Brno</span></article>"}"""
        val kofolaRes = pipeline.execute(
            PipelineRequest(
                sourceId = "company:kofola",
                portalId = PortalId.JOBS_CZ,
                baseUrl = "https://www.kofola.cz/kariera",
                rawBody = kofolaJson,
                adapterType = "json_fragment",
                selectorRules = SelectorRuleSet(cardSelectors = listOf("article"), linkSelectors = listOf("a[href]"), titleSelectors = listOf("h2")),
                defaultCompany = "Kofola"
            )
        )
        assertEquals(ParseTier.TIER1_STRUCTURED, kofolaRes.tierUsed)
        assertEquals(1, kofolaRes.listings.size)
        assertEquals("Obchodní zástupce", kofolaRes.listings[0].title)
    }

    @Test
    fun fallsBackFromTier1ToTier2CssAndThenTier3Skeleton() = runTest {
        val driftedHtml = """
            <html><head><style>.x{color:red}</style><script>alert(1)</script></head>
            <body>
            <nav><a href="/home">Menu</a></nav>
            <main>
              <div class="new-weird-grid">
                <div>Finanční specialista — mzda 55 000 Kč, plný úvazek, Home office, Brno. Hledáme zkušeného kolegu pro náš tým financí a reportingu s nástupem ihned.</div>
                <div>Účetní — mzda 50 000 Kč, plný úvazek, Brno, přímý zaměstnavatel. Zpracování faktur a měsíčních závěrek v moderní kanceláři.</div>
              </div>
            </main>
            <footer>Copyright 2026</footer>
            </body></html>
        """.trimIndent()

        // 1. Skeleton strips script/style/nav/footer and respects budget
        val skeleton = HtmlSkeletonBuilder.build(driftedHtml, maxChars = 600)
        assertFalse(skeleton.contains("alert(1)"))
        assertFalse(skeleton.contains("color:red"))
        assertFalse(skeleton.contains("Copyright 2026"))
        assertFalse(skeleton.contains("Menu"))
        assertTrue(skeleton.contains("Finanční specialista"))
        assertTrue(skeleton.length <= 600)

        // 2. Without installed model -> reports LAYOUT_DRIFT (never blames missing AI)
        val noModelPipeline = ResilientParsingPipeline()
        val resNoModel = noModelPipeline.execute(
            PipelineRequest("prace_cz", PortalId.PRACE_CZ, "https://www.prace.cz/nabidky/", driftedHtml)
        )
        assertEquals(ParseTier.TIER2_CSS, resNoModel.tierUsed)
        assertEquals(ParseFailureReason.LAYOUT_DRIFT, resNoModel.failureReason)

        // 3. With a ready LLM fallback -> TIER3_LLM succeeds
        val fakeLlm = object : LlmExtractionFallback {
            override val engine = cz.jobscout.app.domain.ai.AiEngine.GEMMA_E2B
            override fun isModelReady(): Boolean = true
            override suspend fun extractListings(sourceId: String, baseUrl: String, htmlSkeleton: String): LlmFallbackResult =
                LlmFallbackResult.Extracted(
                    listOf(
                        ParsedJobListing(
                            id = "llm-1",
                            portalId = PortalId.PRACE_CZ,
                            title = "Finanční specialista",
                            company = "Unknown",
                            location = "Brno",
                            salaryText = "55 000 Kč",
                            url = "https://www.prace.cz/nabidky/1",
                            snippet = "Home office",
                            publishedText = ""
                        )
                    ),
                    cz.jobscout.app.domain.ai.AiEngine.GEMMA_E2B
                )
        }
        val llmPipeline = ResilientParsingPipeline(llmFallback = fakeLlm)
        val resWithLlm = llmPipeline.execute(
            PipelineRequest("prace_cz", PortalId.PRACE_CZ, "https://www.prace.cz/nabidky/", driftedHtml)
        )
        assertEquals(ParseTier.TIER3_LLM, resWithLlm.tierUsed)
        assertEquals(ParseFailureReason.NONE, resWithLlm.failureReason)
        assertEquals(1, resWithLlm.listings.size)
        assertEquals(ParseTier.TIER3_LLM, resWithLlm.listings[0].extractedByTier)
        assertEquals("Gemma 4 E2B", resWithLlm.listings[0].aiModelUsed)
        assertEquals("", resNoModel.listings.firstOrNull()?.aiModelUsed ?: "")
    }
}
