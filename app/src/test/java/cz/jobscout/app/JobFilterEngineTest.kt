package cz.jobscout.app

import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.data.model.CzechRegion
import cz.jobscout.app.data.model.EmploymentType
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.JobField
import cz.jobscout.app.data.model.NotificationMode
import cz.jobscout.app.data.model.PostingLanguage
import cz.jobscout.app.data.model.ShiftPreference
import cz.jobscout.app.domain.filter.JobFilterEngine
import cz.jobscout.app.domain.filter.RawJobCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JobFilterEngineTest {
    private val defaults = FilterConfig.blank().copy(
        selectedRegions = listOf(CzechRegion.JIHOMORAVSKY.id),
        localityCities = listOf("brno", "modřice"),
        allowWiderAreaWithHomeOffice = true,
        employmentTypes = listOf(EmploymentType.FULL_TIME_HPP.id),
        shiftPreference = ShiftPreference.NO_SHIFTS,
        excludeDrivingLicence = true,
        postingLanguages = listOf(PostingLanguage.CZECH.id, PostingLanguage.ENGLISH.id),
        selectedFields = listOf(JobField.ADMIN.id, JobField.FINANCE.id),
        salaryFilterEnabled = true,
        requireStatedSalary = true,
        minSalaryCzk = 45_000,
        excludeAgencies = true
    )

    @Test
    fun brnoWithoutHomeOfficePasses() {
        val job = RawJobCandidate(
            title = "Samostatná účetní",
            company = "Moravská strojírna s.r.o.",
            location = "Brno",
            salaryText = "48 000 - 55 000 Kč",
            snippet = "Plný úvazek (HPP), práce v kanceláři v Brně, angličtina výhodou."
        )
        val eval = JobFilterEngine.evaluate(job, defaults)
        assertTrue(eval.matches)
        assertFalse(eval.hasHomeOffice)
        assertEquals(48_000, eval.salaryMin)
        assertEquals(55_000, eval.salaryMax)
    }

    @Test
    fun znojmoWithoutHomeOfficeIsRejected() {
        val job = RawJobCandidate(
            title = "Finanční účetní",
            company = "Vinařství Znojmo s.r.o.",
            location = "Znojmo",
            salaryText = "50 000 Kč",
            snippet = "Plný úvazek HPP, kancelář Znojmo."
        )
        val eval = JobFilterEngine.evaluate(job, defaults)
        assertFalse(eval.matches)
        assertFalse(eval.hasHomeOffice)
        assertTrue(eval.rejectionReasons.any { it.contains("lokalit") })
    }

    @Test
    fun znojmoWithHomeOfficePassesAndSetsBadge() {
        val job = RawJobCandidate(
            title = "Finanční účetní",
            company = "Vinařství Znojmo s.r.o.",
            location = "Znojmo",
            salaryText = "50 000 Kč",
            snippet = "Plný úvazek HPP, možnost home office 3 dny v týdnu."
        )
        val eval = JobFilterEngine.evaluate(job, defaults)
        assertTrue(eval.matches)
        assertTrue(eval.hasHomeOffice)
    }

    @Test
    fun pragueWithHomeOfficeIsRejected() {
        val job = RawJobCandidate(
            title = "Financial Controller",
            company = "Acme Czech s.r.o.",
            location = "Praha",
            salaryText = "65 000 Kč",
            snippet = "Full-time, hybrid / home office, English required."
        )
        val eval = JobFilterEngine.evaluate(job, defaults)
        assertFalse(eval.matches)
        assertTrue(eval.hasHomeOffice)
    }

    @Test
    fun excludesShiftWorkDrivingLicenceGermanAgencyAndLowSalary() {
        val base = RawJobCandidate(
            title = "Administrativní pracovník",
            company = "BrnoTech s.r.o.",
            location = "Brno",
            salaryText = "46 000 Kč",
            snippet = "Plný úvazek HPP, back office, čeština a angličtina."
        )
        assertTrue(JobFilterEngine.evaluate(base, defaults).matches)

        assertFalse(JobFilterEngine.evaluate(base.copy(snippet = base.snippet + " Dvousměnný provoz."), defaults).matches)
        assertFalse(JobFilterEngine.evaluate(base.copy(snippet = base.snippet + " ŘP sk. B nutný."), defaults).matches)
        assertFalse(JobFilterEngine.evaluate(base.copy(snippet = base.snippet + " Aktivní němčina podmínkou."), defaults).matches)
        assertFalse(JobFilterEngine.evaluate(base.copy(company = "Grafton Recruitment"), defaults).matches)
        assertFalse(JobFilterEngine.evaluate(base.copy(salaryText = "38 000 Kč"), defaults).matches)
        assertFalse(JobFilterEngine.evaluate(base.copy(salaryText = ""), defaults).matches)
    }

    @Test
    fun supportsCustomKeywordsAndTogglingFiltersOff() {
        val job = RawJobCandidate(
            title = "Recepční a administrativa",
            company = "Brno Office s.r.o.",
            location = "Brno",
            salaryText = "",
            snippet = "Plný úvazek."
        )
        // Default rejects because salary is unstated
        assertFalse(JobFilterEngine.evaluate(job, defaults).matches)

        // Turning off requireStatedSalary lets it pass
        val relaxed = defaults.copy(requireStatedSalary = false)
        assertTrue(JobFilterEngine.evaluate(job, relaxed).matches)

        // Adding custom negative keyword "recepční" excludes it
        val withCustomNeg = relaxed.copy(customNegativeKeywords = listOf("recepční"))
        assertFalse(JobFilterEngine.evaluate(job, withCustomNeg).matches)
    }

    @Test
    fun configAndSettingsRoundTripAndDefaults() {
        val cfg = FilterConfig.defaults().copy(
            minSalaryCzk = 52_000,
            customPositiveKeywords = listOf("controlling", "fakturace"),
            customNegativeKeywords = listOf("recepce")
        )
        assertEquals(cfg, FilterConfig.deserialize(cfg.serialize()))

        val settings = AppSettings.defaults()
        assertEquals(NotificationMode.DAILY_SUMMARY, settings.notificationMode)
        assertEquals("08:00", settings.formattedSummaryTime())
        assertFalse(settings.wifiOnly)
        assertEquals(4, settings.checkIntervalHours)
        assertEquals(settings, AppSettings.deserialize(settings.serialize()))
    }
}
