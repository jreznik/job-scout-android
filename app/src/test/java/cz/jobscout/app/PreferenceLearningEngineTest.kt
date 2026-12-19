package cz.jobscout.app

import cz.jobscout.app.data.db.JobApplicationEntity
import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.db.UserProfileEntity
import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.data.model.EducationLevel
import cz.jobscout.app.data.model.PreferredRemoteMode
import cz.jobscout.app.data.model.ProcessStage
import cz.jobscout.app.data.model.ProfileJsonCodec
import cz.jobscout.app.data.model.WorkProfileSnapshot
import cz.jobscout.app.data.model.toWorkProfileSnapshot
import cz.jobscout.app.domain.ai.AiTaskExecutors
import cz.jobscout.app.domain.learning.PreferenceLearningEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PreferenceLearningEngineTest {

    private fun job(
        id: String,
        title: String,
        company: String = "Firma A",
        location: String = "Brno",
        snippet: String = "",
        salaryMin: Int? = 50_000,
        hasHomeOffice: Boolean = true
    ) = JobListingEntity(
        id = id,
        portalId = "jobs_cz",
        title = title,
        company = company,
        location = location,
        salaryText = salaryMin?.let { it.toString() + " Kč" } ?: "",
        salaryMin = salaryMin,
        salaryMax = salaryMin,
        url = "https://example.com/" + id,
        snippet = snippet,
        hasHomeOffice = hasHomeOffice,
        matchesFilters = true,
        filterReasons = ""
    )

    @Test
    fun coldStartRequiresThreeLikesOrNonEmptyWorkProfile() {
        val j1 = job("1", "Finanční účetní")
        val j2 = job("2", "Mzdová účetní")
        val j3 = job("3", "Účetní specialista")

        val twoLikes = PreferenceLearningEngine.recompute(
            signals = listOf(
                PreferenceLearningEngine.feedbackFromJob(j1, PreferenceLearningEngine.SIGNAL_LIKE),
                PreferenceLearningEngine.feedbackFromJob(j2, PreferenceLearningEngine.SIGNAL_LIKE)
            ),
            applications = emptyList(),
            workProfile = WorkProfileSnapshot.EMPTY
        )
        assertFalse(PreferenceLearningEngine.hasEnoughSignals(WorkProfileSnapshot.EMPTY, twoLikes))

        val threeLikes = PreferenceLearningEngine.recompute(
            signals = listOf(
                PreferenceLearningEngine.feedbackFromJob(j1, PreferenceLearningEngine.SIGNAL_LIKE),
                PreferenceLearningEngine.feedbackFromJob(j2, PreferenceLearningEngine.SIGNAL_LIKE),
                PreferenceLearningEngine.feedbackFromJob(j3, PreferenceLearningEngine.SIGNAL_LIKE)
            ),
            applications = emptyList(),
            workProfile = WorkProfileSnapshot.EMPTY
        )
        assertTrue(PreferenceLearningEngine.hasEnoughSignals(WorkProfileSnapshot.EMPTY, threeLikes))

        // Non-empty work profile satisfies cold start immediately even with 0 likes
        val profile = WorkProfileSnapshot(lastOrTargetRole = "Finanční účetní")
        assertTrue(PreferenceLearningEngine.hasEnoughSignals(profile, null))
    }

    @Test
    fun positiveAndNegativeSignalsInfluenceScoreAndVirtualFilter() {
        val liked1 = job("l1", "Finanční účetní SAP", location = "Brno", snippet = "Fakturace, MS Excel, home office")
        val liked2 = job("l2", "Hlavní účetní", location = "Brno", snippet = "Účetnictví, uzávěrky, SAP")
        val liked3 = job("l3", "Účetní analytik", location = "Brno", snippet = "Reporting, MS Excel, účetnictví")
        val dismissed = job("d1", "Skladník VZV noční směna", company = "Agentura XYZ", location = "Ostrava", snippet = "Práce ve skladu na směny", hasHomeOffice = false)

        val learned = PreferenceLearningEngine.recompute(
            signals = listOf(
                PreferenceLearningEngine.feedbackFromJob(liked1, PreferenceLearningEngine.SIGNAL_LIKE),
                PreferenceLearningEngine.feedbackFromJob(liked2, PreferenceLearningEngine.SIGNAL_LIKE),
                PreferenceLearningEngine.feedbackFromJob(liked3, PreferenceLearningEngine.SIGNAL_LIKE),
                PreferenceLearningEngine.feedbackFromJob(dismissed, PreferenceLearningEngine.SIGNAL_DISMISS)
            ),
            applications = listOf(
                liked1 to JobApplicationEntity(liked1.id, stage = ProcessStage.INTERVIEW.id)
            ),
            workProfile = WorkProfileSnapshot(
                skills = listOf("SAP", "MS Excel"),
                licenses = listOf("ŘP sk. B"),
                preferredLocations = listOf("Brno")
            )
        )

        assertEquals(3, learned.positiveCount)
        assertEquals(1, learned.negativeCount)

        val settings = AppSettings.defaults()
        val matchingCandidate = job("c1", "Účetní se znalostí SAP", location = "Brno", snippet = "MS Excel, fakturace, ŘP sk. B výhodou")
        val mismatchedCandidate = job("c2", "Skladník VZV noční směna", company = "Agentura XYZ", location = "Ostrava", snippet = "Sklad, směny", hasHomeOffice = false)

        val posBonus = PreferenceLearningEngine.scoreLearnedBonus(matchingCandidate, WorkProfileSnapshot(skills = listOf("SAP", "MS Excel"), licenses = listOf("ŘP sk. B")), learned, settings, isAutomaticSearch = true)
        val negBonus = PreferenceLearningEngine.scoreLearnedBonus(mismatchedCandidate, WorkProfileSnapshot(skills = listOf("SAP", "MS Excel"), licenses = listOf("ŘP sk. B")), learned, settings, isAutomaticSearch = true)

        assertTrue("Expected positive bonus, got " + posBonus.deltaPoints, posBonus.deltaPoints > 0)
        assertTrue("Expected negative bonus, got " + negBonus.deltaPoints, negBonus.deltaPoints < 0)
        assertTrue(posBonus.deltaPoints in -15..20)
        assertTrue(negBonus.deltaPoints in -15..20)
        assertTrue(posBonus.reasons.isNotEmpty())

        // Virtual FilterConfig for Automatické search
        val autoCfg = PreferenceLearningEngine.buildAutomaticFilterConfig(
            WorkProfileSnapshot(preferredLocations = listOf("Brno"), preferredRemoteMode = PreferredRemoteMode.HYBRID, minExpectedSalary = 48_000),
            learned
        )
        assertTrue(autoCfg.localityCities.any { it.equals("Brno", ignoreCase = true) })
        assertEquals(48_000, autoCfg.minSalaryCzk)
    }

    @Test
    fun disabledLearningFlagsGuaranteeZeroEffect() {
        val profile = WorkProfileSnapshot(lastOrTargetRole = "Účetní", skills = listOf("SAP"))
        val learned = PreferenceLearningEngine.recompute(emptyList(), emptyList(), profile)
        val candidate = job("c1", "Účetní SAP", snippet = "SAP")

        val offAll = AppSettings.defaults().copy(learningEnabled = false)
        assertEquals(
            0,
            PreferenceLearningEngine.scoreLearnedBonus(candidate, profile, learned, offAll, isAutomaticSearch = true).deltaPoints
        )

        val offManual = AppSettings.defaults().copy(learningEnabled = true, learningAffectsManualSearchRanking = false)
        assertEquals(
            0,
            PreferenceLearningEngine.scoreLearnedBonus(candidate, profile, learned, offManual, isAutomaticSearch = false).deltaPoints
        )
        assertTrue(
            PreferenceLearningEngine.scoreLearnedBonus(candidate, profile, learned, offManual, isAutomaticSearch = true).deltaPoints > 0
        )
    }

    @Test
    fun antiDiscriminationGuaranteePersonalFieldsNeverAffectScoringOrAiPrompt() {
        val baseWork = UserProfileEntity(
            id = 1,
            optedOut = false,
            displayName = "Jana Nováková",
            ageYears = 27,
            gender = "zena",
            lastOrTargetRole = "Finanční účetní",
            educationLevel = EducationLevel.UNIVERSITY.id,
            skillsJson = ProfileJsonCodec.encodeList(listOf("SAP", "MS Excel")),
            languagesJson = ProfileJsonCodec.encodeList(listOf("Čeština", "Angličtina")),
            licensesJson = ProfileJsonCodec.encodeList(listOf("ŘP sk. B")),
            preferredLocationsJson = ProfileJsonCodec.encodeList(listOf("Brno"))
        )
        val differentPersonal = baseWork.copy(
            displayName = "Karel Dvořák",
            ageYears = 59,
            gender = "muz"
        )

        val snapA = baseWork.toWorkProfileSnapshot()
        val snapB = differentPersonal.toWorkProfileSnapshot()

        // 1. Sanitized work snapshots are strictly identical
        assertEquals(snapA, snapB)

        // 2. Learned preferences and scoring are strictly identical
        val candidate = job("c1", "Finanční účetní SAP", location = "Brno", snippet = "MS Excel, ŘP sk. B")
        val learnedA = PreferenceLearningEngine.recompute(emptyList(), emptyList(), snapA)
        val learnedB = PreferenceLearningEngine.recompute(emptyList(), emptyList(), snapB)
        assertEquals(learnedA.keywordWeightsJson, learnedB.keywordWeightsJson)

        val scoreA = PreferenceLearningEngine.scoreLearnedBonus(candidate, snapA, learnedA, AppSettings.defaults(), isAutomaticSearch = true)
        val scoreB = PreferenceLearningEngine.scoreLearnedBonus(candidate, snapB, learnedB, AppSettings.defaults(), isAutomaticSearch = true)
        assertEquals(scoreA, scoreB)

        // 3. AI taste profile prompt NEVER contains name, age, or gender
        val prompt = AiTaskExecutors.buildTasteProfilePrompt(snapA, listOf("Finanční účetní"), emptyList())
        assertFalse(prompt.contains("Jana"))
        assertFalse(prompt.contains("Nováková"))
        assertFalse(prompt.contains("27"))
        assertFalse(prompt.contains("zena", ignoreCase = true))
        assertFalse(prompt.contains("žena", ignoreCase = true))
        assertTrue(prompt.contains("Finanční účetní"))
        assertTrue(prompt.contains("SAP"))

        // 4. Opted-out profile yields completely empty WorkProfileSnapshot
        assertEquals(WorkProfileSnapshot.EMPTY, baseWork.copy(optedOut = true).toWorkProfileSnapshot())
    }
}
