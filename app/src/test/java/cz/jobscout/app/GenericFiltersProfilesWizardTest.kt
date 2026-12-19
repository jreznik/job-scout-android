package cz.jobscout.app

import cz.jobscout.app.data.model.CzechRegion
import cz.jobscout.app.data.model.EmploymentType
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.FilterPreset
import cz.jobscout.app.data.model.HomeOfficeMode
import cz.jobscout.app.data.model.JobField
import cz.jobscout.app.data.model.PostingLanguage
import cz.jobscout.app.data.model.ProfileState
import cz.jobscout.app.data.model.SearchProfile
import cz.jobscout.app.data.model.ShiftPreference
import cz.jobscout.app.domain.filter.CzechCities
import cz.jobscout.app.domain.filter.JobFilterEngine
import cz.jobscout.app.domain.filter.RawJobCandidate
import cz.jobscout.app.ui.screens.WizardState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GenericFiltersProfilesWizardTest {

    private fun job(
        title: String = "Účetní",
        company: String = "Firma s.r.o.",
        location: String = "Brno",
        salary: String = "50 000 Kč",
        snippet: String = "Plný úvazek HPP, účetnictví a administrativa."
    ) = RawJobCandidate(title, company, location, salary, snippet)

    private fun matches(j: RawJobCandidate, c: FilterConfig) = JobFilterEngine.evaluate(j, c).matches

    /** Relaxed config: only the criterion under test matters. */
    private val open = FilterConfig.blank()

    /** Explicit Brno/JMK fixture used where location/HPP/salary criteria are tested together. */
    private val brnoAdminFixture = FilterConfig.blank().copy(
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

    private val remoteFinanceFixture = FilterConfig.blank().copy(
        wholeCzechia = true,
        homeOfficeModes = listOf(HomeOfficeMode.FULL_REMOTE.id, HomeOfficeMode.HYBRID.id),
        selectedFields = listOf(JobField.FINANCE.id),
        employmentTypes = listOf(EmploymentType.FULL_TIME_HPP.id, EmploymentType.ICO.id),
        salaryFilterEnabled = true,
        requireStatedSalary = false,
        minSalaryCzk = 45_000
    )

    @Test
    fun defaultsEqualBlankAndHaveNoHiddenBrnoOrAdminPreset() {
        val d = FilterConfig.defaults()
        assertEquals(FilterConfig.blank(), d)
        assertEquals(FilterConfig(), d)
        assertTrue(d.selectedRegions.isEmpty())
        assertTrue(d.localityCities.isEmpty())
        assertTrue(d.selectedFields.isEmpty())
        assertTrue(d.fieldKeywords.isEmpty())
        assertTrue(d.employmentTypes.isEmpty())
        assertFalse(d.salaryFilterEnabled)
        assertFalse(d.requireStatedSalary)
        assertFalse(d.excludeDrivingLicence)
        assertEquals(ShiftPreference.ANY, d.shiftPreference)

        // Explicit Brno + JMK with Home office behaviour still works when user configures it
        assertTrue(matches(job(location = "Brno"), brnoAdminFixture))
        assertFalse(matches(job(location = "Znojmo", snippet = "Plný úvazek HPP, účetní."), brnoAdminFixture))
        assertTrue(matches(job(location = "Znojmo", snippet = "Plný úvazek HPP, účetní, home office."), brnoAdminFixture))
        assertFalse(matches(job(location = "Praha", snippet = "Plný úvazek HPP, účetní, home office."), brnoAdminFixture))
    }

    @Test
    fun blankPresetStartsUnrestricted() {
        val blank = FilterPreset.BLANK.config()
        assertEquals(FilterConfig.blank(), blank)
        assertTrue(blank.selectedRegions.isEmpty())
        assertTrue(blank.localityCities.isEmpty())
        assertTrue(blank.employmentTypes.isEmpty())
        assertTrue(matches(job(location = "Ostrava", snippet = "Brigáda, účetní."), blank))
        assertTrue(matches(job(location = "Praha", snippet = "Zkrácený úvazek, DPP."), blank))
    }

    @Test
    fun genericConfigRoundTripIncludingEmptyListsAndRadius() {
        val c = FilterConfig.blank().copy(
            selectedRegions = listOf("praha", "moravskoslezsky"),
            localityCities = emptyList(),
            radiusEnabled = true, residenceName = "Ostrava", residenceLat = 49.8209, residenceLng = 18.2625,
            radiusKm = 30, widerRadiusKm = 70,
            homeOfficeModes = listOf("hybrid", "remote"),
            employmentTypes = listOf("part_time", "dpp"),
            selectedFields = listOf("it", "marketing"),
            fieldKeywords = emptyList(),
            postingLanguages = listOf("en"),
            shiftPreference = ShiftPreference.SINGLE_OR_FLEXIBLE
        )
        assertEquals(c, FilterConfig.deserialize(c.serialize()))
        assertEquals(FilterConfig.defaults(), FilterConfig.deserialize(FilterConfig.defaults().serialize()))
        assertEquals(FilterConfig.blank(), FilterConfig.deserialize(FilterConfig.blank().serialize()))
    }

    @Test
    fun legacyV01ConfigIsMigratedToGenericModel() {
        val legacyOn = listOf(
            "conditionalLocationEnabled=true",
            "brnoAreaKeywords=brno|modřice",
            "southMoraviaKeywords=jihomoravský|znojmo",
            "fullTimeHppOnly=true",
            "excludeShiftWork=true",
            "excludeGerman=true",
            "minSalaryCzk=47000"
        ).joinToString("\n")
        val c = FilterConfig.deserialize(legacyOn)
        assertTrue(c.locationFilterEnabled)
        assertEquals(listOf("jihomoravsky"), c.selectedRegions)
        assertEquals(listOf("brno", "modřice"), c.localityCities)
        assertEquals(listOf("hpp"), c.employmentTypes)
        assertEquals(ShiftPreference.NO_SHIFTS, c.shiftPreference)
        assertTrue(c.excludeGerman)
        assertEquals(47000, c.minSalaryCzk)

        val legacyOff = "conditionalLocationEnabled=false\nfullTimeHppOnly=false\nexcludeShiftWork=false\nexcludeGerman=false"
        val c2 = FilterConfig.deserialize(legacyOff)
        assertFalse(c2.locationFilterEnabled)
        assertTrue(c2.employmentTypes.isEmpty())
        assertEquals(ShiftPreference.ANY, c2.shiftPreference)
        assertTrue(c2.postingLanguages.isEmpty())
    }

    @Test
    fun genericRegionsPrahaAndMoravskoslezsky() {
        val praha = open.copy(selectedRegions = listOf(CzechRegion.PRAHA.id), localityCities = emptyList())
        assertTrue(matches(job(location = "Praha 4"), praha))
        assertFalse(matches(job(location = "Brno"), praha))

        val ms = open.copy(selectedRegions = listOf(CzechRegion.MORAVSKOSLEZSKY.id, CzechRegion.OLOMOUCKY.id))
        assertTrue(matches(job(location = "Ostrava"), ms))
        assertTrue(matches(job(location = "Olomouc"), ms))
        assertTrue(matches(job(location = "Opava"), ms))
        assertFalse(matches(job(location = "Plzeň"), ms))
        assertEquals(14, CzechRegion.entries.size)
    }

    @Test
    fun customCitiesAndDisabledOrEmptyLocality() {
        val cities = open.copy(localityCities = listOf("Liberec", "Jablonec nad Nisou"))
        assertTrue(matches(job(location = "Liberec"), cities))
        assertTrue(matches(job(location = "Jablonec nad Nisou"), cities))
        assertFalse(matches(job(location = "Brno"), cities))
        assertTrue(matches(job(location = "Plzeň"), open.copy(localityCities = listOf("plzen"))))
        assertTrue(matches(job(location = "Košice"), cities.copy(locationFilterEnabled = false)))
        assertTrue(matches(job(location = "Košice"), open))
        assertTrue(matches(job(location = "Cheb"), cities.copy(wholeCzechia = true)))
    }

    @Test
    fun widerRegionWithHomeOfficeIsGenericNotBrnoOnly() {
        val c = open.copy(
            localityCities = listOf("Praha"),
            selectedRegions = listOf(CzechRegion.STREDOCESKY.id),
            allowWiderAreaWithHomeOffice = true
        )
        assertTrue(matches(job(location = "Praha"), c))
        assertFalse(matches(job(location = "Kladno", snippet = "Účetní v kanceláři."), c))
        assertTrue(matches(job(location = "Kladno", snippet = "Účetní, možnost home office."), c))
        assertFalse(matches(job(location = "Brno", snippet = "Účetní, home office."), c))
        val always = c.copy(allowWiderAreaWithHomeOffice = false)
        assertTrue(matches(job(location = "Kladno", snippet = "Účetní v kanceláři."), always))
    }

    @Test
    fun haversineDistancesAreCorrect() {
        assertEquals(0.0, CzechCities.haversineKm(49.1951, 16.6068, 49.1951, 16.6068), 0.001)
        val brnoPraha = CzechCities.haversineKm(49.1951, 16.6068, 50.0755, 14.4378)
        assertTrue("Brno-Praha ~185 km, got $brnoPraha", brnoPraha in 180.0..190.0)
        val brnoKurim = CzechCities.haversineKm(49.1951, 16.6068, 49.2985, 16.5314)
        assertTrue("Brno-Kuřim ~13 km, got $brnoKurim", brnoKurim in 10.0..16.0)
    }

    @Test
    fun radiusFilterInsideOutsideAndSurroundingTowns() {
        val brno = CzechCities.findByName("Brno")!!
        val c = open.copy(
            radiusEnabled = true, residenceName = "Brno", residenceLat = brno.lat, residenceLng = brno.lng,
            radiusKm = 20, allowWiderAreaWithHomeOffice = false
        )
        assertTrue(matches(job(location = "Brno"), c))
        assertTrue(matches(job(location = "Kuřim"), c))
        assertTrue(matches(job(location = "Šlapanice"), c))
        assertTrue(matches(job(location = "Modřice"), c))
        val blansko = CzechCities.findByName("Blansko")!!
        val dBlansko = CzechCities.haversineKm(brno.lat, brno.lng, blansko.lat, blansko.lng)
        assertEquals(dBlansko <= 20, matches(job(location = "Blansko"), c))
        assertFalse(matches(job(location = "Praha"), c))
        assertFalse(matches(job(location = "Znojmo"), c))
        assertTrue(matches(job(location = "Brno-střed"), c))
        assertTrue(matches(job(location = "Praha"), c.copy(radiusEnabled = false)))
        assertTrue(CzechCities.search("vyš").any { it.name == "Vyškov" })
        assertTrue(CzechCities.ALL.size >= 90)
    }

    @Test
    fun radiusWithHomeOfficeWiderCircle() {
        val brno = CzechCities.findByName("Brno")!!
        val c = open.copy(
            radiusEnabled = true, residenceName = "Brno", residenceLat = brno.lat, residenceLng = brno.lng,
            radiusKm = 15, widerRadiusKm = 70, allowWiderAreaWithHomeOffice = true
        )
        assertFalse(matches(job(location = "Znojmo", snippet = "Účetní v kanceláři."), c))
        assertTrue(matches(job(location = "Znojmo", snippet = "Účetní, částečný home office."), c))
        assertFalse(matches(job(location = "Praha", snippet = "Účetní, home office."), c))
        assertTrue(matches(job(location = "Kuřim", snippet = "Účetní v kanceláři."), c))
    }

    @Test
    fun homeOfficeModesMultiSelect() {
        val remoteOnly = open.copy(homeOfficeModes = listOf(HomeOfficeMode.FULL_REMOTE.id))
        assertTrue(matches(job(location = "Praha", snippet = "Účetní, plně na dálku."), remoteOnly))
        assertFalse(matches(job(snippet = "Účetní, hybridní home office."), remoteOnly))
        assertFalse(matches(job(snippet = "Účetní v kanceláři."), remoteOnly))

        val onsiteHybrid = open.copy(homeOfficeModes = listOf(HomeOfficeMode.ONSITE.id, HomeOfficeMode.HYBRID.id))
        assertTrue(matches(job(snippet = "Účetní v kanceláři."), onsiteHybrid))
        assertTrue(matches(job(snippet = "Účetní, home office 2 dny v týdnu."), onsiteHybrid))
        assertFalse(matches(job(snippet = "Účetní, full remote."), onsiteHybrid))

        assertEquals(HomeOfficeMode.FULL_REMOTE, JobFilterEngine.detectHomeOfficeMode(job(snippet = "fully remote")))
        assertEquals(HomeOfficeMode.HYBRID, JobFilterEngine.detectHomeOfficeMode(job(snippet = "práce z domova")))
        assertEquals(HomeOfficeMode.ONSITE, JobFilterEngine.detectHomeOfficeMode(job(snippet = "v kanceláři")))
    }

    @Test
    fun fullRemoteOfferPassesLocalityWhenRemoteAccepted() {
        val c = open.copy(localityCities = listOf("Brno"))
        assertTrue(matches(job(location = "Praha", snippet = "Účetní, plně na dálku."), c))
        val noRemote = c.copy(homeOfficeModes = listOf(HomeOfficeMode.ONSITE.id))
        assertFalse(matches(job(location = "Praha", snippet = "Účetní, plně na dálku."), noRemote))
    }

    @Test
    fun employmentTypesMultiSelect() {
        val partTime = job(snippet = "Zkrácený úvazek, účetnictví.")
        val ico = job(snippet = "Spolupráce na IČO, účetnictví.")
        val dpp = job(snippet = "Práce na DPP, administrativa.")
        val dpc = job(snippet = "Dohoda o pracovní činnosti (DPČ), administrativa.")
        val brig = job(snippet = "Brigáda v administrativě.")
        val hpp = job(snippet = "Plný úvazek (HPP), administrativa.")
        val unstated = job(snippet = "Administrativa a účetnictví.")

        val d = brnoAdminFixture
        assertTrue(matches(hpp, d)); assertTrue(matches(unstated, d))
        assertFalse(matches(partTime, d)); assertFalse(matches(ico, d)); assertFalse(matches(dpp, d))
        assertFalse(matches(dpc, d)); assertFalse(matches(brig, d))

        assertTrue(matches(partTime, open.copy(employmentTypes = listOf("part_time"))))
        assertFalse(matches(hpp, open.copy(employmentTypes = listOf("part_time"))))
        assertTrue(matches(ico, open.copy(employmentTypes = listOf("ico"))))
        assertTrue(matches(dpp, open.copy(employmentTypes = listOf("dpp"))))
        assertTrue(matches(dpc, open.copy(employmentTypes = listOf("dpc"))))
        assertFalse(matches(dpp, open.copy(employmentTypes = listOf("dpc"))))
        assertTrue(matches(brig, open.copy(employmentTypes = listOf("brigade"))))

        val combo = open.copy(employmentTypes = listOf("part_time", "dpp"))
        assertTrue(matches(partTime, combo)); assertTrue(matches(dpp, combo))
        assertFalse(matches(ico, combo)); assertFalse(matches(hpp, combo))

        assertTrue(matches(job(snippet = "Plný úvazek HPP, případně DPP."), d))

        listOf(partTime, ico, dpp, dpc, brig, hpp).forEach {
            assertTrue(matches(it, open.copy(employmentTypes = emptyList())))
            assertTrue(matches(it, open.copy(employmentTypes = EmploymentType.entries.map { e -> e.id })))
        }
    }

    @Test
    fun multipleFieldsWithinOneProfile() {
        val c = open.copy(selectedFields = listOf(JobField.IT.id, JobField.MARKETING.id), fieldKeywords = emptyList())
        assertTrue(matches(job(title = "Frontend developer", snippet = "Vývoj webů."), c))
        assertTrue(matches(job(title = "Marketingový specialista", snippet = "Správa kampaní."), c))
        assertFalse(matches(job(title = "Účetní", snippet = "Účetnictví."), c))
        assertTrue(matches(job(title = "Účetní", snippet = "Účetnictví."), c.copy(fieldKeywords = listOf("účetní"))))
        assertTrue(matches(job(title = "Účetní", snippet = "Účetnictví."), c.copy(fieldFilterEnabled = false)))
    }

    @Test
    fun languagesMultiSelect() {
        val german = job(snippet = "Administrativa, účetnictví, němčina podmínkou.")
        val english = job(snippet = "Administrativa, účetnictví, angličtina podmínkou.")
        val d = brnoAdminFixture
        assertFalse(matches(german, d))
        assertTrue(matches(english, d))
        assertTrue(matches(german, d.copy(postingLanguages = listOf("cs", "en", "de"))))
        assertFalse(matches(english, open.copy(postingLanguages = listOf("cs"))))
        assertTrue(matches(german, open.copy(postingLanguages = emptyList())))
        assertTrue(matches(german, open.copy(postingLanguages = listOf("other"))))
        assertEquals(5, PostingLanguage.entries.size)
    }

    @Test
    fun shiftDrivingAndEmployerPreferences() {
        val shift = job(snippet = "Administrativa, účetnictví, dvousměnný provoz.")
        assertFalse(matches(shift, open.copy(shiftPreference = ShiftPreference.NO_SHIFTS)))
        assertFalse(matches(shift, open.copy(shiftPreference = ShiftPreference.SINGLE_OR_FLEXIBLE)))
        assertTrue(matches(shift, open.copy(shiftPreference = ShiftPreference.ANY)))
        val single = job(snippet = "Administrativa, účetnictví, jednosměnný provoz.")
        assertFalse(matches(single, open.copy(shiftPreference = ShiftPreference.NO_SHIFTS)))
        assertTrue(matches(single, open.copy(shiftPreference = ShiftPreference.SINGLE_OR_FLEXIBLE)))

        val licence = job(snippet = "Administrativa, účetnictví, řidičský průkaz sk. B.")
        assertFalse(matches(licence, open.copy(excludeDrivingLicence = true)))
        assertTrue(matches(licence, open.copy(excludeDrivingLicence = false)))

        val agency = job(company = "Grafton Recruitment", snippet = "Administrativa, účetnictví.")
        assertFalse(matches(agency, FilterConfig.defaults().copy(excludeAgencies = true)))
        assertTrue(matches(agency, FilterConfig.defaults().copy(excludeAgencies = false)))
    }

    @Test
    fun salaryIncludeUnstatedToggle() {
        val noSalary = job(salary = "", snippet = "Plný úvazek HPP, administrativa v Brně.")
        assertFalse(matches(noSalary, brnoAdminFixture))
        assertTrue(matches(noSalary, brnoAdminFixture.copy(requireStatedSalary = false)))
    }

    @Test
    fun freshInstallShowsWizardAndLegacyInstallMigrates() {
        val fresh = ProfileState.migrateFromLegacy(null)
        assertFalse(fresh.wizardCompleted)
        assertTrue(fresh.profiles.isEmpty())
        val legacy = ProfileState.migrateFromLegacy("conditionalLocationEnabled=true\nfullTimeHppOnly=true")
        assertTrue(legacy.wizardCompleted)
        assertEquals(1, legacy.profiles.size)
        assertEquals(
            FilterConfig.blank().copy(employmentTypes = listOf(EmploymentType.FULL_TIME_HPP.id)),
            legacy.activeConfig
        )
    }

    @Test
    fun wizardCreatesNewProfileWithoutOverwritingFirst() {
        var s = ProfileState.migrateFromLegacy(null)
        val w1 = WizardState.forNew().choosePreset(FilterPreset.BLANK).copy(name = "Administrativa Brno", config = brnoAdminFixture)
        val (n1, c1) = w1.result()
        s = s.addProfile(n1, c1, now = 1L, id = "a")
        assertTrue(s.wizardCompleted)
        assertEquals("Administrativa Brno", s.activeProfile!!.name)

        val w2 = WizardState.forNew().choosePreset(FilterPreset.BLANK).copy(name = "Remote Finance", config = remoteFinanceFixture)
        val (n2, c2) = w2.result()
        s = s.addProfile(n2, c2, now = 2L, id = "b")
        assertEquals(2, s.profiles.size)
        assertEquals("b", s.activeProfileId)
        assertEquals(brnoAdminFixture, s.profiles.first { it.id == "a" }.config)
        assertEquals(remoteFinanceFixture, s.profiles.first { it.id == "b" }.config)

        s = s.addProfile("Remote Finance", FilterConfig.blank(), now = 3L, id = "c")
        assertEquals("Remote Finance 2", s.activeProfile!!.name)
    }

    @Test
    fun switchingActiveProfileGivesDistinctFilteredResults() {
        var s = ProfileState().addProfile("Administrativa Brno", brnoAdminFixture, id = "a")
        s = s.addProfile("IT Ostrava", FilterConfig.blank().copy(
            selectedRegions = listOf(CzechRegion.MORAVSKOSLEZSKY.id),
            selectedFields = listOf(JobField.IT.id)
        ), id = "b")
        val jobs = listOf(
            job(title = "Účetní", location = "Brno", snippet = "Plný úvazek HPP, účetnictví."),
            job(title = "Java developer", location = "Ostrava", snippet = "Vývoj software."),
            job(title = "Java developer", location = "Brno", snippet = "Vývoj software.")
        )
        fun visible(state: ProfileState) = jobs.filter { matches(it, state.activeConfig) }.map { it.title + "@" + it.location }

        assertEquals("b", s.activeProfileId)
        assertEquals(listOf("Java developer@Ostrava"), visible(s))
        s = s.switchTo("a")
        assertEquals(listOf("Účetní@Brno"), visible(s))
        s = s.updateActiveConfig(s.activeConfig.copy(locationFilterEnabled = false))
        assertEquals(listOf(CzechRegion.MORAVSKOSLEZSKY.id), s.profiles.first { it.id == "b" }.config.selectedRegions)
    }

    @Test
    fun renameDuplicateDeleteProfiles() {
        var s = ProfileState().addProfile("První", FilterConfig.defaults(), id = "a")
        s = s.addProfile("Druhý", FilterConfig.blank(), id = "b")
        s = s.rename("a", "Administrativa")
        assertEquals("Administrativa", s.profiles.first { it.id == "a" }.name)
        s = s.rename("a", "   ")
        assertEquals("Administrativa", s.profiles.first { it.id == "a" }.name)

        s = s.duplicate("a")
        assertEquals(3, s.profiles.size)
        assertEquals("Administrativa (kopie)", s.activeProfile!!.name)
        assertEquals(FilterConfig.defaults(), s.activeConfig)

        val dupId = s.activeProfileId!!
        s = s.delete(dupId)
        assertEquals(2, s.profiles.size)
        assertEquals("a", s.activeProfileId)
        s = s.delete("a")
        assertEquals(listOf("b"), s.profiles.map { it.id })
        s = s.delete("b")
        assertEquals(1, s.profiles.size)
    }

    @Test
    fun profileStateSerializationRoundTrip() {
        var s = ProfileState().addProfile("Administrativa\tBrno", FilterConfig.defaults(), now = 10L, id = "a")
        s = s.addProfile("Remote Finance", remoteFinanceFixture, now = 11L, id = "b")
        s = s.addProfile("Od nuly", FilterConfig.blank(), now = 12L, id = "c").switchTo("a")
        val restored = ProfileState.deserialize(s.serialize())!!
        assertEquals(s, restored)
        assertEquals("a", restored.activeProfileId)
        assertNull(ProfileState.deserialize(null))
    }

    @Test
    fun wizardStepsNavigationAndCompletion() {
        var w = WizardState.forNew()
        assertEquals(8, WizardState.STEP_COUNT)
        assertFalse(w.canProceed())
        w = w.choosePreset(FilterPreset.BLANK)
        assertEquals("Nové hledání", w.name)
        assertTrue(w.canProceed())
        repeat(7) { w = w.next() }
        assertTrue(w.isLast)
        assertEquals(7, w.next().step)
        assertEquals(6, w.back().step)
        assertFalse(w.isEditing)

        w = w.update { it.copy(selectedRegions = listOf("praha"), employmentTypes = listOf("dpp", "dpc")) }
        val (name, cfg) = w.result()
        assertEquals("Nové hledání", name)
        assertEquals(listOf("praha"), cfg.selectedRegions)
        assertEquals(listOf("dpp", "dpc"), cfg.employmentTypes)
    }

    @Test
    fun editingExistingProfileKeepsItsConfigAndId() {
        val p = SearchProfile("x", "Můj profil", FilterConfig.defaults())
        val w = WizardState.forEdit(p)
        assertTrue(w.isEditing)
        assertEquals("x", w.editingProfileId)
        assertEquals(FilterConfig.defaults(), w.config)
        assertTrue(w.canProceed())
    }

    @Test
    fun profileBackgroundCheckToggleAndLegacyDeserialize() {
        var s = ProfileState().addProfile("Brno IT", FilterConfig.defaults(), now = 10L, id = "a")
        s = s.addProfile("Praha Remote", FilterConfig.blank(), now = 11L, id = "b", backgroundCheckEnabled = false)
        assertTrue(s.profiles.first { it.id == "a" }.backgroundCheckEnabled)
        assertFalse(s.profiles.first { it.id == "b" }.backgroundCheckEnabled)

        s = s.setBackgroundCheckEnabled("a", false, now = 12L)
        assertFalse(s.profiles.first { it.id == "a" }.backgroundCheckEnabled)

        val restored = ProfileState.deserialize(s.serialize())!!
        assertEquals(s, restored)
        assertFalse(restored.profiles.first { it.id == "a" }.backgroundCheckEnabled)
        assertFalse(restored.profiles.first { it.id == "b" }.backgroundCheckEnabled)

        // Legacy serialized state without bg.<id>=... lines defaults to backgroundCheckEnabled = true
        val legacyRaw = "wizardCompleted=true\nactive=a\nprofile=a\t10\t10\tBrno IT\n"
        val legacyRestored = ProfileState.deserialize(legacyRaw)!!
        assertTrue(legacyRestored.profiles.first { it.id == "a" }.backgroundCheckEnabled)
    }
}
