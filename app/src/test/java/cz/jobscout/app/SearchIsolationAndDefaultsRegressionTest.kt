package cz.jobscout.app

import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.FilterPreset
import cz.jobscout.app.data.model.JobField
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.data.model.ProfileState
import cz.jobscout.app.data.model.ShiftPreference
import cz.jobscout.app.domain.ai.OnDeviceJobOrchestrator
import cz.jobscout.app.domain.fetcher.PortalSearchUrlBuilder
import cz.jobscout.app.domain.filter.JobFilterEngine
import cz.jobscout.app.domain.filter.RawJobCandidate
import cz.jobscout.app.domain.learning.PreferenceLearningEngine
import cz.jobscout.app.ui.screens.OnboardingSampleData
import cz.jobscout.app.ui.screens.OnboardingSearchDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Comprehensive regression suite guarding against hidden default presets, cross-search
 * contamination ("obojí zároveň"), stale Brno/Admin fallback URLs, and unenforceable
 * mandatory / deal-breaker keywords.
 */
class SearchIsolationAndDefaultsRegressionTest {

    private val forbiddenDefaultTerms = listOf("brno", "jihomorav", "administrativ", "finance")

    @Test
    fun filterConfigConstructorDefaultsAndBlankAreAllIdenticalAndCompletelyNeutral() {
        val ctor = FilterConfig()
        val defaults = FilterConfig.defaults()
        val blank = FilterConfig.blank()
        val presetBlank = FilterPreset.BLANK.config()

        assertEquals(blank, ctor)
        assertEquals(blank, defaults)
        assertEquals(blank, presetBlank)

        assertTrue(defaults.selectedRegions.isEmpty())
        assertTrue(defaults.localityCities.isEmpty())
        assertFalse(defaults.wholeCzechia)
        assertFalse(defaults.allowWiderAreaWithHomeOffice)
        assertTrue(defaults.homeOfficeModes.isEmpty())
        assertTrue(defaults.employmentTypes.isEmpty())
        assertEquals(ShiftPreference.ANY, defaults.shiftPreference)
        assertFalse(defaults.excludeDrivingLicence)
        assertTrue(defaults.postingLanguages.isEmpty())
        assertTrue(defaults.selectedFields.isEmpty())
        assertTrue(defaults.fieldKeywords.isEmpty())
        assertFalse(defaults.salaryFilterEnabled)
        assertFalse(defaults.requireStatedSalary)
        assertFalse(defaults.excludeAgencies)
        assertTrue(defaults.customPositiveKeywords.isEmpty())
        assertTrue(defaults.customNegativeKeywords.isEmpty())
        assertTrue(defaults.mustHaveKeywords.isEmpty())
        assertTrue(defaults.niceToHaveKeywords.isEmpty())
        assertTrue(defaults.dealBreakerKeywords.isEmpty())

        // Onboarding default draft (when NOT tapping the tutorial example) is also blank (no Brno)
        assertEquals("", OnboardingSearchDraft().city)
        assertEquals("", OnboardingSampleData.prefillSearchDraft(null).city)
    }

    @Test
    fun allNinePortalsInEnumsAndPackJsonHaveZeroHardcodedBrnoOrAdminFallbackUrls() {
        assertEquals(9, PortalId.entries.size)
        for (portal in PortalId.entries) {
            assertTrue("Portal ${portal.id} must have at least one fallback URL", portal.searchUrls.isNotEmpty())
            for (url in portal.searchUrls) {
                val lower = url.lowercase()
                for (bad in forbiddenDefaultTerms) {
                    assertFalse(
                        "PortalId.${portal.name} fallback URL leaked '$bad': $url",
                        lower.contains(bad)
                    )
                }
            }
        }

        val packFile = listOf(
            File("src/main/assets/portal-packs/cz-portals.json"),
            File("app/src/main/assets/portal-packs/cz-portals.json")
        ).first { it.exists() }
        val packText = packFile.readText()
        val searchUrlBlocks = Regex(""""searchUrls"\s*:\s*\[([^\]]*)\]""").findAll(packText).toList()
        assertEquals("Expected 9 portal searchUrls blocks in cz-portals.json", 9, searchUrlBlocks.size)
        for (match in searchUrlBlocks) {
            val blockLower = match.groupValues[1].lowercase()
            for (bad in forbiddenDefaultTerms) {
                assertFalse(
                    "cz-portals.json searchUrls leaked '$bad': ${match.value}",
                    blockLower.contains(bad)
                )
            }
        }
    }

    @Test
    fun portalSearchUrlBuilderNeverLeaksBrnoOrAdminAcrossUnrelatedSearches() {
        val blank = FilterConfig.blank()
        val searchA = FilterConfig.blank().copy(
            localityCities = listOf("Brno"),
            selectedFields = listOf(JobField.FINANCE.id),
            fieldKeywords = listOf("účetní")
        )
        val searchB = FilterConfig.blank().copy(
            localityCities = listOf("Ostrava"),
            fieldKeywords = listOf("kuchař")
        )
        val searchC = FilterConfig.blank().copy(
            localityCities = listOf("Praha"),
            selectedFields = listOf(JobField.IT.id),
            mustHaveKeywords = listOf("Python"),
            fieldKeywords = listOf("backend", "Django")
        )

        // Blank config produces neutral Czechia-wide URLs for all 9 portals
        for (portal in PortalId.entries) {
            val urls = PortalSearchUrlBuilder.buildUrls(portal, blank)
            assertTrue(urls.isNotEmpty())
            for (u in urls) {
                val lower = u.lowercase()
                for (bad in forbiddenDefaultTerms) {
                    assertFalse("Blank URL for ${portal.id} leaked '$bad': $u", lower.contains(bad))
                }
            }
        }

        // Search A includes Brno & účetní
        val termsA = PortalSearchUrlBuilder.extractQueryTerms(searchA)
        assertTrue(termsA.any { it.contains("účetní", ignoreCase = true) })

        // Search B ("kuchař Ostrava") contains ZERO Brno/Admin/Finance and includes kuchař + ostrava
        val termsB = PortalSearchUrlBuilder.extractQueryTerms(searchB)
        assertEquals(listOf("kuchař"), termsB)
        for (portal in PortalId.entries) {
            val urls = PortalSearchUrlBuilder.buildUrls(portal, searchB)
            assertTrue(urls.isNotEmpty())
            val joined = urls.joinToString(" ").lowercase()
            for (bad in forbiddenDefaultTerms) {
                assertFalse("Search B URL for ${portal.id} leaked '$bad': $urls", joined.contains(bad))
            }
            assertTrue("Search B URL for ${portal.id} missing kuchař: $urls", joined.contains("kucha"))
            assertTrue("Search B URL for ${portal.id} missing ostrava: $urls", joined.contains("ostrava"))
        }

        // Search C ("Python Praha") prioritizes mustHaveKeywords ("Python") FIRST and supports up to 3 terms
        val termsC = PortalSearchUrlBuilder.extractQueryTerms(searchC)
        assertEquals(3, termsC.size)
        assertTrue("First term must include Python: $termsC", termsC.first().contains("Python"))
        for (portal in PortalId.entries) {
            val urls = PortalSearchUrlBuilder.buildUrls(portal, searchC)
            val joined = urls.joinToString(" ").lowercase()
            for (bad in forbiddenDefaultTerms) {
                assertFalse("Search C URL for ${portal.id} leaked '$bad': $urls", joined.contains(bad))
            }
            assertTrue("Search C URL for ${portal.id} missing python: $urls", joined.contains("python"))
            assertTrue("Search C URL for ${portal.id} missing praha: $urls", joined.contains("praha"))
        }
    }

    @Test
    fun switchingBetweenUnrelatedSearchesStrictlyIsolatesResultsWithZeroCrossContamination() {
        val searchA = FilterConfig.blank().copy(
            localityCities = listOf("Brno"),
            selectedFields = listOf(JobField.FINANCE.id),
            fieldKeywords = listOf("účetní")
        )
        val searchB = FilterConfig.blank().copy(
            localityCities = listOf("Ostrava"),
            fieldKeywords = listOf("kuchař")
        )
        val searchC = FilterConfig.blank().copy(
            localityCities = listOf("Praha"),
            selectedFields = listOf(JobField.IT.id),
            mustHaveKeywords = listOf("Python"),
            dealBreakerKeywords = listOf("směny")
        )

        val jobAccountantBrno = RawJobCandidate(
            title = "Samostatná účetní",
            company = "Morava Finance s.r.o.",
            location = "Brno",
            salaryText = "50 000 Kč",
            snippet = "Účetnictví, fakturace, DPH, plný úvazek."
        )
        val jobCookOstrava = RawJobCandidate(
            title = "Kuchař / Kuchařka do restaurace",
            company = "Bistro Ostrava",
            location = "Ostrava",
            salaryText = "42 000 Kč",
            snippet = "Příprava poledního menu v moderní kuchyni v Ostravě."
        )
        val jobPythonPrague = RawJobCandidate(
            title = "Python Backend Developer",
            company = "Prague Cloud s.r.o.",
            location = "Praha",
            salaryText = "95 000 Kč",
            snippet = "Vývoj backend služeb v Pythonu a FastAPI v Praze."
        )
        val jobJavaPrague = RawJobCandidate(
            title = "Java Backend Developer",
            company = "Prague Cloud s.r.o.",
            location = "Praha",
            salaryText = "95 000 Kč",
            snippet = "Vývoj backend služeb v Javě a Spring Boot v Praze."
        )
        val jobPythonShiftsPrague = RawJobCandidate(
            title = "Python Support Engineer",
            company = "Prague Ops s.r.o.",
            location = "Praha",
            salaryText = "80 000 Kč",
            snippet = "Python skriptování, nepřetržitý provoz a noční směny."
        )
        val jobAdminBrno = RawJobCandidate(
            title = "Administrativní pracovník",
            company = "Brno Office s.r.o.",
            location = "Brno",
            salaryText = "45 000 Kč",
            snippet = "Kancelářská administrativa a podpora týmu."
        )

        val pool = listOf(jobAccountantBrno, jobCookOstrava, jobPythonPrague, jobJavaPrague, jobPythonShiftsPrague, jobAdminBrno)

        var state = ProfileState()
            .addProfile("Účetní Brno", searchA, id = "a")
            .addProfile("Kuchař Ostrava", searchB, id = "b")
            .addProfile("Python Praha", searchC, id = "c")

        // Active = Search A -> ONLY accountant in Brno (NOT cook, NOT Python, NOT unrelated admin)
        state = state.switchTo("a")
        val matchesA = pool.filter { JobFilterEngine.evaluate(it, state.activeConfig).matches }
        assertEquals(listOf(jobAccountantBrno), matchesA)

        // Active = Search B -> ONLY cook in Ostrava (ZERO bleed from Search A or C)
        state = state.switchTo("b")
        val matchesB = pool.filter { JobFilterEngine.evaluate(it, state.activeConfig).matches }
        assertEquals(listOf(jobCookOstrava), matchesB)

        // Active = Search C -> ONLY Python in Prague without shifts:
        // - Java in Prague is HARD-REJECTED by mustHaveKeywords = ["Python"]
        // - Python with směny is HARD-REJECTED by dealBreakerKeywords = ["směny"]
        state = state.switchTo("c")
        val matchesC = pool.filter { JobFilterEngine.evaluate(it, state.activeConfig).matches }
        assertEquals(listOf(jobPythonPrague), matchesC)

        val javaEval = JobFilterEngine.evaluate(jobJavaPrague, searchC)
        assertFalse(javaEval.matches)
        assertTrue(javaEval.rejectionReasons.any { it.contains("povinné", ignoreCase = true) })

        val shiftsEval = JobFilterEngine.evaluate(jobPythonShiftsPrague, searchC)
        assertFalse(shiftsEval.matches)
        assertTrue(shiftsEval.rejectionReasons.any { it.contains("vyloučené", ignoreCase = true) })
    }

    @Test
    fun selectedFieldWithSpecificFieldKeywordsDoesNotWidenToGenericFieldJobs() {
        val kotlinOnly = FilterConfig.blank().copy(
            selectedFields = listOf(JobField.IT.id),
            fieldKeywords = listOf("Kotlin")
        )
        val kotlinJob = RawJobCandidate(
            title = "Android Kotlin Developer",
            company = "Mobile s.r.o.",
            location = "Praha",
            salaryText = "",
            snippet = "Vývoj Android aplikací v Kotlinu."
        )
        val phpJob = RawJobCandidate(
            title = "Senior PHP Developer",
            company = "Web s.r.o.",
            location = "Praha",
            salaryText = "",
            snippet = "Vývoj webových aplikací v PHP a Symfony."
        )
        assertTrue(JobFilterEngine.evaluate(kotlinJob, kotlinOnly).matches)
        assertFalse(
            "IT + fieldKeywords=[Kotlin] must NOT widen to unrelated PHP IT jobs",
            JobFilterEngine.evaluate(phpJob, kotlinOnly).matches
        )
    }

    @Test
    fun naturalLanguageParserHandlesArbitraryCzechQueriesOutsideFixedFields() {
        val cook = OnDeviceJobOrchestrator.parseNaturalLanguageProfile("hledám práci jako kuchař v Ostravě")
        assertTrue("Expected kuchař in fieldKeywords: ${cook.config.fieldKeywords}", cook.config.fieldKeywords.any { it.equals("kuchař", ignoreCase = true) })
        assertTrue("Expected ostrava in localityCities: ${cook.config.localityCities}", cook.config.localityCities.any { it.equals("ostrava", ignoreCase = true) })
        assertFalse(cook.config.localityCities.any { it.contains("brno", ignoreCase = true) })
        assertTrue(cook.config.selectedFields.isEmpty())

        val driver = OnDeviceJobOrchestrator.parseNaturalLanguageProfile("řidič kamionu Plzeň")
        assertTrue("Expected řidič in fieldKeywords: ${driver.config.fieldKeywords}", driver.config.fieldKeywords.any { it.equals("řidič", ignoreCase = true) })
        assertTrue("Expected plzeň in localityCities: ${driver.config.localityCities}", driver.config.localityCities.any { it.contains("plze", ignoreCase = true) })
        assertFalse(driver.config.localityCities.any { it.contains("brno", ignoreCase = true) })

        val barista = OnDeviceJobOrchestrator.parseNaturalLanguageProfile("barista Praha")
        assertTrue("Expected barista in fieldKeywords: ${barista.config.fieldKeywords}", barista.config.fieldKeywords.any { it.equals("barista", ignoreCase = true) })
        assertTrue("Expected praha in localityCities: ${barista.config.localityCities}", barista.config.localityCities.any { it.equals("praha", ignoreCase = true) })
        assertFalse(barista.config.localityCities.any { it.contains("brno", ignoreCase = true) })
    }

    @Test
    fun manualSearchRankingIsIsolatedFromGlobalPreferenceLearningByDefault() {
        val settings = AppSettings.defaults()
        assertFalse(
            "Manual searches must not be polluted by global preference learning by default",
            settings.learningAffectsManualSearchRanking
        )
        assertTrue(
            "Automatic search learning remains enabled by default",
            settings.learningEnabled
        )
        // Verify PreferenceLearningEngine respects this default for manual searches
        val bonus = PreferenceLearningEngine.scoreLearnedBonus(
            job = cz.jobscout.app.data.db.JobListingEntity(
                id = "j1",
                portalId = "jobs_cz",
                title = "Kuchař Ostrava",
                company = "Bistro",
                location = "Ostrava",
                salaryText = "",
                salaryMin = null,
                salaryMax = null,
                hasHomeOffice = false,
                url = "https://www.jobs.cz/rpd/1/",
                snippet = "Kuchař v Ostravě",
                publishedText = "",
                matchesFilters = true,
                filterReasons = ""
            ),
            workProfile = OnboardingSampleData.sampleWorkProfile(),
            learned = null,
            settings = settings,
            isAutomaticSearch = false
        )
        assertEquals(0, bonus.deltaPoints)
    }
}
