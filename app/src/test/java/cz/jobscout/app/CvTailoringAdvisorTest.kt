package cz.jobscout.app

import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.db.UserProfileEntity
import cz.jobscout.app.data.model.EducationLevel
import cz.jobscout.app.data.model.ProfileJsonCodec
import cz.jobscout.app.data.model.WorkProfileSnapshot
import cz.jobscout.app.data.model.toWorkProfileSnapshot
import cz.jobscout.app.domain.ai.AiTaskExecutors
import cz.jobscout.app.domain.profile.CvTailoringAdvisor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CvTailoringAdvisorTest {

    private fun sampleJob(
        title: String = "Specialista administrativy a zákaznické podpory",
        description: String = "Hledáme kolegu pro back-office a helpdesk. Potřebuješ MS Excel, SAP, angličtinu B2 a řidičský průkaz sk. B."
    ): JobListingEntity = JobListingEntity(
        id = "job_cv_1",
        portalId = "jobs_cz",
        title = title,
        company = "Ukázková Firma s.r.o.",
        location = "Brno",
        salaryText = "45 000 Kč",
        salaryMin = 45000,
        salaryMax = 50000,
        url = "https://example.cz/job/1",
        snippet = description,
        hasHomeOffice = true,
        matchesFilters = true,
        filterReasons = "",
        fullDescription = description
    )

    @Test
    fun matchesExistingSkillsAndIdentifiesMissingRequirements() {
        val profile = WorkProfileSnapshot(
            lastOrTargetRole = "Administrativa a podpora",
            skills = listOf("MS Excel", "Administrativa"),
            languages = listOf("Čeština", "Angličtina"),
            licenses = emptyList()
        )
        val analysis = CvTailoringAdvisor.analyze(profile, sampleJob())

        assertTrue("Expected MS Excel matched", analysis.matchedHighlights.any { it.contains("Excel", ignoreCase = true) })
        assertTrue("Expected Angličtina matched", analysis.matchedHighlights.any { it.contains("Angličtina", ignoreCase = true) })
        assertTrue("Expected Administrativa matched", analysis.matchedHighlights.any { it.contains("Administrativa", ignoreCase = true) })
        assertTrue("Expected SAP missing", analysis.missingKeywords.any { it.equals("SAP", ignoreCase = true) })
        assertTrue("Expected ŘP sk. B missing", analysis.missingKeywords.any { it.contains("ŘP", ignoreCase = true) })
        assertEquals(analysis.matchedHighlights.size + analysis.missingKeywords.size, analysis.totalJobSignals)
        assertTrue(analysis.coveragePercent in 1..99)
        assertTrue(analysis.practicalTip.isNotBlank())
        assertFalse("Must never contain HR in UI text", analysis.summaryCz.contains("HR") || analysis.practicalTip.contains("HR"))
    }

    @Test
    fun matchesViaCzEnSynonyms() {
        val profile = WorkProfileSnapshot(
            lastOrTargetRole = "Účetní",
            skills = listOf("Zákaznická podpora", "Účetnictví")
        )
        val job = sampleJob(
            title = "Helpdesk & Accountant",
            description = "Denní komunikace na helpdesk a zpracování fakturace."
        )
        val analysis = CvTailoringAdvisor.analyze(profile, job)

        assertTrue("Zákaznická podpora should match helpdesk", analysis.matchedHighlights.any { it.contains("podpora", ignoreCase = true) })
        assertTrue("Účetnictví should match accountant/fakturace", analysis.matchedHighlights.any { it.contains("Účetnictví", ignoreCase = true) })
    }

    @Test
    fun emptyProfileReturnsHelpfulFallback() {
        val analysis = CvTailoringAdvisor.analyze(WorkProfileSnapshot.EMPTY, sampleJob())
        assertEquals(0, analysis.matchedCount)
        assertEquals(0, analysis.totalJobSignals)
        assertEquals(0, analysis.coveragePercent)
        assertTrue(analysis.summaryCz.isNotBlank())
        assertTrue(analysis.practicalTip.isNotBlank())
    }

    @Test
    fun antiDiscriminationPersonalAttributesNeverEnterAnalysisOrAiPrompt() {
        val entity = UserProfileEntity(
            id = 1,
            optedOut = false,
            displayName = "Tajné Jméno Testovací",
            ageYears = 47,
            gender = "zena",
            lastOrTargetRole = "Back-office specialist",
            educationLevel = EducationLevel.UNIVERSITY.id,
            skillsJson = ProfileJsonCodec.encodeList(listOf("MS Excel", "Fakturace")),
            languagesJson = ProfileJsonCodec.encodeList(listOf("Angličtina")),
            licensesJson = ProfileJsonCodec.encodeList(emptyList())
        )
        val snapshot = entity.toWorkProfileSnapshot()
        val job = sampleJob()
        val analysis = CvTailoringAdvisor.analyze(snapshot, job)
        val aiPrompt = AiTaskExecutors.buildCvTailoringPrompt(snapshot, job)

        val combined = listOf(
            analysis.summaryCz,
            analysis.practicalTip,
            analysis.matchedHighlights.joinToString(" "),
            analysis.missingKeywords.joinToString(" "),
            aiPrompt
        ).joinToString("\n")

        assertFalse("Name must NEVER leak", combined.contains("Tajné Jméno"))
        assertFalse("Age must NEVER leak", combined.contains("47"))
        assertFalse("Gender must NEVER leak", combined.contains("zena"))
        assertTrue("Work skills should enter AI prompt", aiPrompt.contains("MS Excel"))
    }
}
