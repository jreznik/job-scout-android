package cz.jobscout.app

import cz.jobscout.app.data.model.EmploymentType
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.HomeOfficeMode
import cz.jobscout.app.data.model.PreferredRemoteMode
import cz.jobscout.app.data.model.ProfileState
import cz.jobscout.app.data.model.SearchProfile
import cz.jobscout.app.data.model.WorkProfileSnapshot
import cz.jobscout.app.ui.screens.OnboardingSampleData
import cz.jobscout.app.ui.screens.OnboardingWizardPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingWizardLogicTest {

    @Test
    fun autoShowsOnlyOnCleanFirstRunAndNeverOnUpgrade() {
        // Not yet loaded -> never flash
        assertFalse(OnboardingWizardPolicy.shouldAutoShow(null, dismissedThisSession = false))

        // Clean first run -> show
        val cleanFirstRun = ProfileState(profiles = emptyList(), activeProfileId = null, wizardCompleted = false)
        assertTrue(OnboardingWizardPolicy.shouldAutoShow(cleanFirstRun, dismissedThisSession = false))

        // Dismissed/skipped in this session -> do not re-open
        assertFalse(OnboardingWizardPolicy.shouldAutoShow(cleanFirstRun, dismissedThisSession = true))

        // Completed wizard -> never auto-show
        assertFalse(OnboardingWizardPolicy.shouldAutoShow(cleanFirstRun.completeWizard(), dismissedThisSession = false))

        // Existing user upgrading from v0.7.x who has saved searches -> never auto-show even if wizardCompleted was false
        val upgradingUser = ProfileState(
            profiles = listOf(SearchProfile("p1", "Brno", FilterConfig.defaults())),
            activeProfileId = "p1",
            wizardCompleted = false
        )
        assertFalse(OnboardingWizardPolicy.shouldAutoShow(upgradingUser, dismissedThisSession = false))
    }

    @Test
    fun sampleProfileIsStrictlyAnonymizedWithNoPersonalInfo() {
        val entity = OnboardingSampleData.sampleUserProfileEntity(now = 1_000L)
        assertEquals("", entity.displayName)
        assertNull(entity.ageYears)
        assertEquals("", entity.gender)
        assertFalse(entity.optedOut)
        assertTrue(OnboardingSampleData.sampleWorkProfile().hasWorkData())
        assertTrue(OnboardingSampleData.sampleWorkProfile().preferredLocations.contains("Brno"))
    }

    @Test
    fun prefillsSearchDraftFromWorkProfileAndBuildsValidFilterConfig() {
        val profile = WorkProfileSnapshot(
            lastOrTargetRole = "Projektový koordinátor",
            skills = listOf("MS Excel", "Jira"),
            preferredLocations = listOf("Olomouc"),
            preferredRemoteMode = PreferredRemoteMode.HYBRID,
            preferredContractTypes = listOf("Zkrácený úvazek")
        )
        val draft = OnboardingSampleData.prefillSearchDraft(profile)
        assertEquals("Projektový koordinátor", draft.keywords)
        assertEquals("Olomouc", draft.city)
        assertTrue(draft.homeOfficePreferred)
        assertTrue(draft.partTimePreferred)

        val (name, config) = OnboardingSampleData.toSearchProfile(draft)
        assertTrue(name.contains("Olomouc"))
        assertTrue(config.localityCities.contains("Olomouc"))
        assertTrue(config.homeOfficeModes.contains(HomeOfficeMode.HYBRID.id))
        assertTrue(config.employmentTypes.contains(EmploymentType.PART_TIME.id))
        assertTrue(config.fieldKeywords.contains("Projektový koordinátor"))
        assertTrue(config.customPositiveKeywords.isEmpty())
    }

    @Test
    fun sampleSearchDraftConvertsToLiveBrnoAdminSearch() {
        val sample = OnboardingSampleData.sampleSearchDraft()
        val (name, config) = OnboardingSampleData.toSearchProfile(sample)
        assertTrue(name.contains("Brno"))
        assertTrue(config.localityCities.contains("Brno"))
        assertTrue(config.fieldKeywords.any { it.contains("administrativa", ignoreCase = true) })
    }
}
