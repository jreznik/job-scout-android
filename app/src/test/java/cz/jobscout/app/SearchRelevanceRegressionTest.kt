package cz.jobscout.app

import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.model.CzechRegion
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.JobField
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.data.model.TextNorm
import cz.jobscout.app.domain.fetcher.ParseTier
import cz.jobscout.app.domain.fetcher.PortalSearchUrlBuilder
import cz.jobscout.app.domain.fetcher.SelectorRuleSet
import cz.jobscout.app.domain.filter.JobFilterEngine
import cz.jobscout.app.domain.filter.RawJobCandidate
import cz.jobscout.app.domain.packs.PackAssetProvider
import cz.jobscout.app.domain.packs.PortalPackRepository
import cz.jobscout.app.domain.pipeline.PipelineRequest
import cz.jobscout.app.domain.pipeline.ResilientParsingPipeline
import cz.jobscout.app.domain.scoring.JobScoringEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Regression test suite for the v0.2 real-world relevance bug ("IT, vývoj" + "Compliance"
 * returning unrelated healthcare/social-work postings) plus end-to-end verification of
 * profile-aware query building and persisted self-healing selector overrides.
 */
class SearchRelevanceRegressionTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun candidate(
        title: String,
        snippet: String = "",
        company: String = "Czech Corp s.r.o.",
        location: String = "Brno",
        salary: String = "80 000 Kč"
    ) = RawJobCandidate(
        title = title,
        company = company,
        location = location,
        salaryText = salary,
        snippet = snippet
    )

    private fun entityFrom(c: RawJobCandidate, id: String = "j1") = JobListingEntity(
        id = id,
        portalId = PortalId.JOBS_CZ.id,
        title = c.title,
        company = c.company,
        location = c.location,
        salaryText = c.salaryText,
        salaryMin = 75_000,
        salaryMax = 95_000,
        url = "https://www.jobs.cz/rpd/123/",
        snippet = c.snippet,
        hasHomeOffice = true,
        matchesFilters = true,
        filterReasons = "",
        fetchedAt = System.currentTimeMillis()
    )

    private val itComplianceFieldProfile = FilterConfig.blank().copy(
        fieldFilterEnabled = true,
        selectedFields = listOf(JobField.IT.id),
        fieldKeywords = listOf("Compliance")
    )

    private val itComplianceCustomKwProfile = FilterConfig.blank().copy(
        fieldFilterEnabled = true,
        selectedFields = listOf(JobField.IT.id),
        customPositiveKeywords = listOf("Compliance")
    )

    @Test
    fun shortTokenItNeverMatchesCzechSubstringsLikeKvalitaZajistitSocialni() {
        val words = TextNorm.words(
            "Sociální pracovnice — zajistit kvalitu aktivit v lokalitě, kapacita a priorita ředitele."
        )
        assertFalse("Short token 'it' must not match inside Czech words", TextNorm.matchesKeyword(words, "it"))
        assertTrue(TextNorm.matchesKeyword(TextNorm.words("IT Compliance Specialist"), "it"))
        assertTrue(TextNorm.matchesKeyword(TextNorm.words("Specialista IT bezpečnosti"), "it"))
    }

    @Test
    fun itPlusComplianceRejectsAllUnrelatedFalsePositives() {
        val falsePositives = listOf(
            candidate(
                title = "Sociální pracovnice",
                snippet = "Zajistit kvalitu sociálních služeb, aktivita v terénu, lokalita Brno."
            ),
            candidate(
                title = "Specialista vyúčtování zdravotní péče",
                snippet = "Zpracování vyúčtování pro zdravotní pojišťovny, kontrola dokladů a kvality."
            ),
            candidate(
                title = "Compliance specialista vyúčtování zdravotní péče",
                snippet = "Kontrola souladu vyúčtování výkonů pro zdravotní pojišťovnu."
            ),
            candidate(
                title = "Kvalitář ve výrobě",
                snippet = "Kontrola kvality dílů, měření, zajištění výrobních standardů."
            ),
            candidate(
                title = "Administrativní pracovnice zdravotní pojišťovny",
                snippet = "Vyřizování žádostí pojištěnců, správa dokumentace, aktivita na pobočce."
            ),
            candidate(
                title = "Řidič sk. B",
                snippet = "Rozvoz zboží po Jihomoravském kraji, možnost využít firemní dodávku."
            )
        )

        for (fp in falsePositives) {
            val evalField = JobFilterEngine.evaluate(fp, itComplianceFieldProfile)
            assertFalse(
                "MUST REJECT (fieldKeywords) false positive: ${fp.title}",
                evalField.matches
            )
            val evalCustom = JobFilterEngine.evaluate(fp, itComplianceCustomKwProfile)
            assertFalse(
                "MUST REJECT (customPositiveKeywords) false positive: ${fp.title}",
                evalCustom.matches
            )
        }
    }

    @Test
    fun itPlusCompliancePassesTruePositivesWithHighScores() {
        val truePositives = listOf(
            candidate(
                title = "IT Compliance Specialist (ISO 27001 / NIS2)",
                snippet = "Implementace bezpečnostních standardů ISO 27001 a NIS2 v IT prostředí."
            ),
            candidate(
                title = "Cybersecurity & Regulatory Compliance (EU CRA)",
                snippet = "EU Cyber Resilience Act, regulatory compliance for software products."
            ),
            candidate(
                title = "Senior GRC & InfoSec Specialist",
                snippet = "Governance, Risk and Compliance, information security audits."
            ),
            candidate(
                title = "IT Audit & Compliance Manager",
                snippet = "Vedení IT auditů, DORA a compliance v bankovních systémech."
            ),
            candidate(
                title = "Software Security Compliance Engineer",
                snippet = "Security compliance automation in CI/CD and cloud software pipelines."
            )
        )

        for (tp in truePositives) {
            val evalField = JobFilterEngine.evaluate(tp, itComplianceFieldProfile)
            assertTrue(
                "MUST PASS (fieldKeywords): ${tp.title}, rejected: ${evalField.rejectionReasons}",
                evalField.matches
            )
            val evalCustom = JobFilterEngine.evaluate(tp, itComplianceCustomKwProfile)
            assertTrue(
                "MUST PASS (customPositiveKeywords): ${tp.title}, rejected: ${evalCustom.rejectionReasons}",
                evalCustom.matches
            )

            val scoreRes = JobScoringEngine.score(entityFrom(tp), itComplianceFieldProfile)
            assertTrue(
                "Expected high score (>= 75) for ${tp.title}, got ${scoreRes.score}",
                scoreRes.score >= 75
            )
            assertTrue(
                "Expected concrete matched keyword 'Compliance' in scoreReasons for ${tp.title}, got ${scoreRes.reasons}",
                scoreRes.reasons.any { it.contains("Compliance", ignoreCase = true) }
            )
            assertTrue(
                "Expected concrete matched field 'IT a vývoj' in scoreReasons for ${tp.title}, got ${scoreRes.reasons}",
                scoreRes.reasons.any { it.contains("IT a vývoj", ignoreCase = true) }
            )
        }
    }

    @Test
    fun scoreReasonsIncludeConcreteDistanceSalaryAndDirectEmployer() {
        val brno = cz.jobscout.app.domain.filter.CzechCities.findByName("Brno")!!
        val cfg = FilterConfig.blank().copy(
            fieldFilterEnabled = true,
            selectedFields = listOf(JobField.IT.id),
            fieldKeywords = listOf("Compliance"),
            radiusEnabled = true,
            residenceName = "Brno",
            residenceLat = brno.lat,
            residenceLng = brno.lng,
            radiusKm = 25,
            salaryFilterEnabled = true,
            minSalaryCzk = 70_000
        )
        val job = entityFrom(
            candidate(
                title = "IT Compliance Specialist",
                location = "Kuřim",
                snippet = "ISO 27001, NIS2, home office."
            )
        ).copy(isDirectEmployer = true, hasHomeOffice = true, salaryMax = 80_000)

        val res = JobScoringEngine.score(job, cfg)
        assertTrue("Expected Compliance reason, got ${res.reasons}", res.reasons.any { it == "Shoda: Compliance" })
        assertTrue("Expected IT field reason, got ${res.reasons}", res.reasons.any { it == "Obor: IT a vývoj" })
        assertTrue("Expected distance reason with km, got ${res.reasons}", res.reasons.any { it.contains("Kuřim") && it.contains("km") })
        assertTrue("Expected 2..4 concise pills, got ${res.reasons}", res.reasons.size in 2..4)
    }

    @Test
    fun otherCzechProfilesHaveZeroFalseNegativeRegression() {
        // 1. Administrative Brno
        val adminBrno = FilterConfig.defaults()
        val adminJob = candidate(
            title = "Administrativní pracovník / back office",
            location = "Brno",
            salary = "48 000 Kč",
            snippet = "Plný úvazek HPP, kancelář v Brně, čeština a angličtina."
        )
        assertTrue(JobFilterEngine.evaluate(adminJob, adminBrno).matches)

        // 2. Finance profile
        val financeProfile = FilterConfig.blank().copy(
            fieldFilterEnabled = true,
            selectedFields = listOf(JobField.FINANCE.id),
            selectedRegions = listOf(CzechRegion.PRAHA.id)
        )
        val financeJob = candidate(
            title = "Finanční kontroler / senior účetní",
            location = "Praha 4",
            snippet = "Controlling, měsíční uzávěrky, SAP."
        )
        assertTrue(JobFilterEngine.evaluate(financeJob, financeProfile).matches)
        assertFalse(
            JobFilterEngine.evaluate(
                candidate(title = "Řidič sk. C", location = "Praha 4", snippet = "Rozvoz palet."),
                financeProfile
            ).matches
        )

        // 3. Logistics profile
        val logisticsProfile = FilterConfig.blank().copy(
            fieldFilterEnabled = true,
            selectedFields = listOf(JobField.LOGISTICS.id)
        )
        val logisticsJob = candidate(
            title = "Dispečer mezinárodní dopravy a logistiky",
            location = "Ostrava",
            snippet = "Plánování tras, spedice, řízení skladu."
        )
        assertTrue(JobFilterEngine.evaluate(logisticsJob, logisticsProfile).matches)
        assertFalse(
            JobFilterEngine.evaluate(
                candidate(title = "Sociální pracovnice", location = "Ostrava", snippet = "Terénní péče."),
                logisticsProfile
            ).matches
        )
    }

    @Test
    fun portalSearchUrlBuilderShapesQueriesFromActiveProfile() {
        val profile = FilterConfig.blank().copy(
            fieldFilterEnabled = true,
            selectedFields = listOf(JobField.IT.id),
            fieldKeywords = listOf("Compliance"),
            localityCities = listOf("Brno")
        )
        val jobsCzUrls = PortalSearchUrlBuilder.buildUrls(PortalId.JOBS_CZ, profile)
        assertTrue("Expected IT+Compliance query in Jobs.cz URL: $jobsCzUrls",
            jobsCzUrls.any { it.contains("brno") && it.contains("IT+Compliance") })
        assertFalse("Must NOT use hardcoded v0.1 administrativa query",
            jobsCzUrls.any { it.contains("administrativa") })

        val linkedInUrls = PortalSearchUrlBuilder.buildUrls(PortalId.LINKEDIN, profile)
        assertTrue("Expected IT+Compliance query in LinkedIn URL: $linkedInUrls",
            linkedInUrls.any { it.contains("IT+Compliance") && it.contains("Brno") })
    }

    @Test
    fun approvedSelfHealingFixPersistsAndChangesLiveTier2Extraction() = runBlocking {
        val bundledAsset = File("src/main/assets/portal-packs/cz-portals.json")
        val assetProvider = object : PackAssetProvider {
            override fun readAssetText(assetPath: String): String? {
                val f = File("src/main/assets/$assetPath")
                return if (f.exists()) f.readText(Charsets.UTF_8) else null
            }
        }
        assertTrue("Bundled cz-portals.json must exist", bundledAsset.exists())

        val packRepo = PortalPackRepository(assetProvider, tempFolder.newFolder("packs"))

        // Simulated redesigned page whose new custom class does not match bundled Jobs.cz selectors
        val redesignedHtml = """
            <html><body>
              <section class="v3-redesigned-job">
                <h2><a href="/offer/101">IT Compliance Specialist</a></h2>
                <span class="v3-co">Red Hat Czech</span>
                <span class="v3-loc">Brno</span>
              </section>
              <section class="v3-redesigned-job">
                <h2><a href="/offer/102">Cybersecurity GRC Engineer</a></h2>
                <span class="v3-co">Gen Digital</span>
                <span class="v3-loc">Praha</span>
              </section>
            </body></html>
        """.trimIndent()

        val pipeline = ResilientParsingPipeline()
        val beforePack = packRepo.loadPortalsPack().portals.first { it.id == PortalId.JOBS_CZ.id }
        val beforeResult = pipeline.execute(
            PipelineRequest(
                sourceId = PortalId.JOBS_CZ.id,
                portalId = PortalId.JOBS_CZ,
                baseUrl = "https://www.jobs.cz/prace/",
                rawBody = redesignedHtml,
                httpStatus = 200,
                selectorRules = beforePack.selectorRules
            )
        )
        assertTrue("Before override, bundled selectors should not match redesigned markup", beforeResult.listings.isEmpty())

        // Persist approved self-healing override
        val approvedRules = SelectorRuleSet(
            parserVersion = beforePack.parserVersion + 1,
            cardSelectors = listOf("section.v3-redesigned-job"),
            linkSelectors = listOf("h2 a[href]"),
            titleSelectors = listOf("h2 a"),
            companySelectors = listOf(".v3-co"),
            locationSelectors = listOf(".v3-loc")
        )
        packRepo.saveSelectorOverride(PortalId.JOBS_CZ.id, approvedRules)

        // Reload pack — override must be applied automatically and drive live Tier 2 extraction!
        val afterPack = packRepo.loadPortalsPack().portals.first { it.id == PortalId.JOBS_CZ.id }
        assertEquals(approvedRules.parserVersion, afterPack.parserVersion)
        val afterResult = pipeline.execute(
            PipelineRequest(
                sourceId = PortalId.JOBS_CZ.id,
                portalId = PortalId.JOBS_CZ,
                baseUrl = "https://www.jobs.cz/prace/",
                rawBody = redesignedHtml,
                httpStatus = 200,
                selectorRules = afterPack.selectorRules
            )
        )
        assertEquals(ParseTier.TIER2_CSS, afterResult.tierUsed)
        assertEquals(2, afterResult.listings.size)
        assertEquals("IT Compliance Specialist", afterResult.listings[0].title)
        assertEquals("Red Hat Czech", afterResult.listings[0].company)
    }
}
