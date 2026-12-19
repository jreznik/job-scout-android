package cz.jobscout.app.server

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import cz.jobscout.app.data.db.JobApplicationEntity
import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.db.UserProfileEntity
import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.data.model.EducationLevel
import cz.jobscout.app.data.model.FilterConfig
import cz.jobscout.app.data.model.PreferredRemoteMode
import cz.jobscout.app.data.model.ProcessStage
import cz.jobscout.app.data.model.ProfileJsonCodec
import cz.jobscout.app.data.model.ProfileState
import cz.jobscout.app.data.model.WorkProfileSnapshot
import cz.jobscout.app.data.model.toWorkProfileSnapshot
import cz.jobscout.app.domain.ai.cloud.JvmAesGcmCipher
import cz.jobscout.app.domain.ai.cloud.KeyValueStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.KeyGenerator

class McpServerHandlerTest {

    private class InMemoryKvStore : KeyValueStore {
        val map = mutableMapOf<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) {
            map[key] = value
        }
        override fun remove(key: String) {
            map.remove(key)
        }
    }

    private class FakeMcpBackend : McpBackend {
        val jobs = linkedMapOf(
            "job-1" to JobListingEntity(
                id = "job-1",
                portalId = "jobs_cz",
                title = "Senior Kotlin Engineer",
                company = "Acme Tech",
                location = "Brno",
                salaryText = "95 000 - 120 000 Kč",
                salaryMin = 95_000,
                salaryMax = 120_000,
                url = "https://www.jobs.cz/rpd/1",
                snippet = "Kotlin, SQL, Git, home office možný",
                fullDescription = "Hledáme vývojáře se znalostí Kotlin, SQL, Git a angličtiny. Plný home office.",
                hasHomeOffice = true,
                matchesFilters = true,
                filterReasons = "Shoda oboru",
                isFavorite = true,
                isHidden = false,
                userNote = "Pěkný tým",
                publishedText = "dnes",
                matchScore = 92,
                contractType = "HPP",
                applicationStatus = "SAVED"
            ),
            "job-2" to JobListingEntity(
                id = "job-2",
                portalId = "prace_cz",
                title = "Administrativní podpora",
                company = "Beta Services",
                location = "Praha",
                salaryText = "48 000 Kč",
                salaryMin = 48_000,
                salaryMax = 48_000,
                url = "https://www.prace.cz/nabidka/2",
                snippet = "MS Excel, fakturace, komunikace s klienty",
                hasHomeOffice = false,
                matchesFilters = true,
                filterReasons = "Shoda oboru",
                isFavorite = false,
                isHidden = false,
                publishedText = "včera",
                matchScore = 71,
                applicationStatus = "NEW"
            ),
            "job-3" to JobListingEntity(
                id = "job-3",
                portalId = "indeed_cz",
                title = "Skrytá pozice",
                company = "Hidden Corp",
                location = "Brno",
                salaryText = "",
                salaryMin = null,
                salaryMax = null,
                url = "https://cz.indeed.com/viewjob?jk=3",
                snippet = "Starší pozice",
                hasHomeOffice = false,
                matchesFilters = false,
                filterReasons = "",
                isFavorite = false,
                isHidden = true,
                publishedText = "před týdnem",
                matchScore = 20,
                applicationStatus = "NEW"
            )
        )

        val applications = linkedMapOf(
            "job-1" to JobApplicationEntity(
                jobId = "job-1",
                stage = ProcessStage.INTERESTED.id,
                expectedSalary = "110 000 Kč",
                notes = "Poznámka v procesu"
            )
        )

        // Entity containing PII fields that must NEVER leak through WorkProfileSnapshot or MCP
        val rawUserProfile = UserProfileEntity(
            optedOut = false,
            displayName = "Jan Tajný Novák",
            ageYears = 38,
            gender = "muz",
            lastOrTargetRole = "Kotlin vývojář",
            educationLevel = EducationLevel.UNIVERSITY.id,
            skillsJson = ProfileJsonCodec.encodeList(listOf("Kotlin", "SQL", "Git")),
            languagesJson = ProfileJsonCodec.encodeList(listOf("Čeština", "Angličtina")),
            licensesJson = ProfileJsonCodec.encodeList(listOf("ŘP sk. B")),
            preferredLocationsJson = ProfileJsonCodec.encodeList(listOf("Brno")),
            preferredRemoteMode = PreferredRemoteMode.HYBRID.id,
            preferredContractTypesJson = ProfileJsonCodec.encodeList(listOf("HPP")),
            minExpectedSalary = 90_000
        )

        var profileState: ProfileState = ProfileState().addProfile(
            name = "Brno IT",
            config = FilterConfig(
                localityCities = listOf("Brno"),
                fieldKeywords = listOf("Kotlin", "Android"),
                minSalaryCzk = 80_000
            ),
            now = 1_700_000_000_000L,
            id = "search-brno-it"
        )

        val interestLog = mutableListOf<Pair<String, String>>()
        val blacklistedCompanies = mutableListOf<String>()

        override suspend fun getMatchingJobs(): List<JobListingEntity> =
            jobs.values.filter { !it.isHidden && it.matchesFilters }

        override suspend fun getFavorites(): List<JobListingEntity> =
            jobs.values.filter { it.isFavorite && !it.isHidden }

        override suspend fun getInProgressJobs(): List<Pair<JobListingEntity, JobApplicationEntity>> =
            applications.values.mapNotNull { app ->
                jobs[app.jobId]?.takeIf { !it.isHidden }?.let { it to app }
            }

        override suspend fun getHiddenJobs(): List<JobListingEntity> =
            jobs.values.filter { it.isHidden }

        override suspend fun getJobById(id: String): JobListingEntity? = jobs[id]
        override suspend fun getApplicationsMap(): Map<String, JobApplicationEntity> = applications.toMap()
        override suspend fun getApplicationByJobId(jobId: String): JobApplicationEntity? = applications[jobId]
        override suspend fun getProfileState(): ProfileState = profileState
        override suspend fun getWorkProfileSnapshot(): WorkProfileSnapshot = rawUserProfile.toWorkProfileSnapshot()

        override suspend fun setJobInterest(id: String, interest: String) {
            interestLog += id to interest
            val current = jobs[id] ?: return
            when (interest) {
                "like" -> {
                    jobs[id] = current.copy(isFavorite = true, isHidden = false)
                    applications.putIfAbsent(id, JobApplicationEntity(jobId = id, stage = ProcessStage.INTERESTED.id))
                }
                "dislike" -> {
                    jobs[id] = current.copy(isFavorite = false, isHidden = true)
                    applications.remove(id)
                }
                "clear" -> {
                    jobs[id] = current.copy(isFavorite = false, isHidden = false)
                    applications.remove(id)
                }
            }
        }

        override suspend fun updateNote(id: String, note: String) {
            jobs[id]?.let { jobs[id] = it.copy(userNote = note) }
        }

        override suspend fun updateProcessStage(jobId: String, stage: ProcessStage) {
            applications[jobId] = (applications[jobId] ?: JobApplicationEntity(jobId = jobId)).copy(stage = stage.id)
            jobs[jobId]?.let { jobs[jobId] = it.copy(isFavorite = true) }
        }

        override suspend fun removeFromProcess(jobId: String) {
            applications.remove(jobId)
            jobs[jobId]?.let { jobs[jobId] = it.copy(isFavorite = false, applicationStatus = "NEW") }
        }

        override suspend fun blacklistCompany(company: String) {
            blacklistedCompanies += company
            jobs.replaceAll { _, j ->
                if (j.company.equals(company, ignoreCase = true)) j.copy(isHidden = true) else j
            }
        }
    }

    private fun newHandler(
        backend: FakeMcpBackend = FakeMcpBackend(),
        enabled: Boolean = true,
        token: String = "test-secret-token-value-1234567890"
    ): McpServerHandler = McpServerHandler(
        backend = backend,
        serverVersion = "0.8.0",
        isEnabled = { enabled },
        expectedTokenProvider = { token }
    )

    private fun parseJson(raw: String): JsonObject = JsonParser.parseString(raw).asJsonObject

    @Test
    fun tokenStoreEncryptsRotatesAndComparesConstantTime() {
        val keyGen = KeyGenerator.getInstance("AES").apply { init(256) }
        val kv = InMemoryKvStore()
        val store = McpTokenStore(kv, JvmAesGcmCipher(keyGen.generateKey()))

        val first = store.getOrCreateToken()
        assertTrue(first.length >= 43)
        assertTrue(first.all { it.isLetterOrDigit() || it == '-' || it == '_' })
        assertEquals(first, store.getOrCreateToken())
        // Ciphertext stored must never contain the plaintext token
        val storedRaw = kv.map.values.single()
        assertFalse(storedRaw.contains(first))

        val rotated = store.rotateToken()
        assertNotEquals(first, rotated)
        assertEquals(rotated, store.getToken())

        assertTrue(McpTokenStore.constantTimeEquals(rotated, rotated))
        assertFalse(McpTokenStore.constantTimeEquals(first, rotated))
        assertFalse(McpTokenStore.constantTimeEquals(null, rotated))
        assertFalse(McpTokenStore.constantTimeEquals("", rotated))

        val masked = McpTokenStore.maskToken(rotated)
        assertTrue(masked.contains("••••"))
        assertFalse(masked == rotated)
    }

    @Test
    fun appSettingsMcpEnabledDefaultsFalseAndRoundTrips() {
        val defaults = AppSettings.defaults()
        assertFalse(defaults.mcpServerEnabled)

        val enabled = defaults.copy(mcpServerEnabled = true)
        val restored = AppSettings.deserialize(enabled.serialize())
        assertTrue(restored.mcpServerEnabled)
    }

    @Test
    fun disabledMcpReturns404AndOptionsReturns204() = runTest {
        val disabled = newHandler(enabled = false)

        val postResp = disabled.handleRequest("POST", "Bearer test-secret-token-value-1234567890", """{"jsonrpc":"2.0","id":1,"method":"ping"}""")
        assertEquals(404, postResp.statusCode)

        val getResp = disabled.handleRequest("GET", null, null)
        assertEquals(404, getResp.statusCode)

        val optResp = disabled.handleRequest("OPTIONS", null, null)
        assertEquals(204, optResp.statusCode)
        assertEquals("POST, OPTIONS", optResp.headers["Allow"])
    }

    @Test
    fun getWhenEnabledReturns405AndAuthEnforcedOnPost() = runTest {
        val handler = newHandler(token = "valid-token-abc")

        val getResp = handler.handleRequest("GET", "Bearer valid-token-abc", null)
        assertEquals(405, getResp.statusCode)
        assertEquals("POST, OPTIONS", getResp.headers["Allow"])

        val missingAuth = handler.handleRequest("POST", null, """{"jsonrpc":"2.0","id":1,"method":"ping"}""")
        assertEquals(401, missingAuth.statusCode)
        assertEquals(McpServerHandler.ERR_UNAUTHORIZED, parseJson(missingAuth.body).getAsJsonObject("error").get("code").asInt)

        val wrongAuth = handler.handleRequest("POST", "Bearer wrong-token", """{"jsonrpc":"2.0","id":1,"method":"ping"}""")
        assertEquals(401, wrongAuth.statusCode)

        val wrongScheme = handler.handleRequest("POST", "Basic dXNlcjpwYXNz", """{"jsonrpc":"2.0","id":1,"method":"ping"}""")
        assertEquals(401, wrongScheme.statusCode)

        val okResp = handler.handleRequest("POST", "Bearer valid-token-abc", """{"jsonrpc":"2.0","id":1,"method":"ping"}""")
        assertEquals(200, okResp.statusCode)
    }

    @Test
    fun initializeNotificationsPingAndErrorCodesWork() = runTest {
        val token = "tok-init-123"
        val auth = "Bearer $token"
        val handler = newHandler(token = token)

        val initResp = handler.handleRequest("POST", auth, """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}""")
        assertEquals(200, initResp.statusCode)
        val initResult = parseJson(initResp.body).getAsJsonObject("result")
        assertEquals("2025-03-26", initResult.get("protocolVersion").asString)
        assertEquals("jobscout-android", initResult.getAsJsonObject("serverInfo").get("name").asString)
        assertEquals("0.8.0", initResult.getAsJsonObject("serverInfo").get("version").asString)
        assertNotNull(initResult.getAsJsonObject("capabilities").getAsJsonObject("tools"))
        assertNotNull(initResult.getAsJsonObject("capabilities").getAsJsonObject("resources"))

        val notifResp = handler.handleRequest("POST", auth, """{"jsonrpc":"2.0","method":"notifications/initialized"}""")
        assertEquals(202, notifResp.statusCode)
        assertEquals("", notifResp.body)

        val pingResp = handler.handleRequest("POST", auth, """{"jsonrpc":"2.0","id":2,"method":"ping"}""")
        assertEquals(200, pingResp.statusCode)
        assertEquals(0, parseJson(pingResp.body).getAsJsonObject("result").size())

        val badJson = handler.handleRequest("POST", auth, "{not-valid-json")
        assertEquals(400, badJson.statusCode)
        assertEquals(McpServerHandler.ERR_PARSE, parseJson(badJson.body).getAsJsonObject("error").get("code").asInt)

        val unknownMethod = handler.handleRequest("POST", auth, """{"jsonrpc":"2.0","id":3,"method":"does/not/exist"}""")
        assertEquals(200, unknownMethod.statusCode)
        assertEquals(McpServerHandler.ERR_METHOD_NOT_FOUND, parseJson(unknownMethod.body).getAsJsonObject("error").get("code").asInt)

        val unknownTool = handler.handleRequest("POST", auth, """{"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"nope"}}""")
        assertEquals(200, unknownTool.statusCode)
        assertEquals(McpServerHandler.ERR_INVALID_PARAMS, parseJson(unknownTool.body).getAsJsonObject("error").get("code").asInt)
    }

    @Test
    fun toolsListAndReadToolsReturnExpectedDataWithoutPii() = runTest {
        val backend = FakeMcpBackend()
        val token = "tok-tools-123"
        val auth = "Bearer $token"
        val handler = newHandler(backend = backend, token = token)

        // tools/list
        val listResp = handler.handleRequest("POST", auth, """{"jsonrpc":"2.0","id":10,"method":"tools/list"}""")
        assertEquals(200, listResp.statusCode)
        val toolNames = parseJson(listResp.body)
            .getAsJsonObject("result")
            .getAsJsonArray("tools")
            .map { it.asJsonObject.get("name").asString }
            .toSet()
        assertEquals(
            setOf(
                "list_jobs",
                "get_job_detail",
                "list_saved_searches",
                "get_work_profile",
                "set_job_interest",
                "update_job_note",
                "update_job_status",
                "blacklist_company"
            ),
            toolNames
        )

        // list_jobs (matching + homeOfficeOnly + query)
        val jobsResp = handler.handleRequest(
            "POST",
            auth,
            """{"jsonrpc":"2.0","id":11,"method":"tools/call","params":{"name":"list_jobs","arguments":{"tab":"matching","homeOfficeOnly":true,"query":"kotlin","limit":10}}}"""
        )
        val jobsToolRes = parseJson(jobsResp.body).getAsJsonObject("result")
        assertFalse(jobsToolRes.get("isError").asBoolean)
        val jobsPayload = parseJson(jobsToolRes.getAsJsonArray("content")[0].asJsonObject.get("text").asString)
        assertEquals(1, jobsPayload.get("returned").asInt)
        assertEquals("job-1", jobsPayload.getAsJsonArray("jobs")[0].asJsonObject.get("id").asString)

        // list_jobs hidden
        val hiddenResp = handler.handleRequest(
            "POST",
            auth,
            """{"jsonrpc":"2.0","id":12,"method":"tools/call","params":{"name":"list_jobs","arguments":{"tab":"hidden"}}}"""
        )
        val hiddenPayload = parseJson(parseJson(hiddenResp.body).getAsJsonObject("result").getAsJsonArray("content")[0].asJsonObject.get("text").asString)
        assertEquals(1, hiddenPayload.get("returned").asInt)
        assertEquals("job-3", hiddenPayload.getAsJsonArray("jobs")[0].asJsonObject.get("id").asString)

        // get_job_detail includes deterministic cvTailoring
        val detailResp = handler.handleRequest(
            "POST",
            auth,
            """{"jsonrpc":"2.0","id":13,"method":"tools/call","params":{"name":"get_job_detail","arguments":{"id":"job-1"}}}"""
        )
        val detailToolRes = parseJson(detailResp.body).getAsJsonObject("result")
        assertFalse(detailToolRes.get("isError").asBoolean)
        val detailPayload = parseJson(detailToolRes.getAsJsonArray("content")[0].asJsonObject.get("text").asString)
        assertEquals("Senior Kotlin Engineer", detailPayload.get("title").asString)
        assertTrue(detailPayload.has("cvTailoring"))
        assertTrue(detailPayload.getAsJsonObject("cvTailoring").get("matchedCount").asInt >= 1)

        // list_saved_searches includes system Automatické + custom search
        val searchesResp = handler.handleRequest(
            "POST",
            auth,
            """{"jsonrpc":"2.0","id":14,"method":"tools/call","params":{"name":"list_saved_searches","arguments":{}}}"""
        )
        val searchesPayload = parseJson(parseJson(searchesResp.body).getAsJsonObject("result").getAsJsonArray("content")[0].asJsonObject.get("text").asString)
        val searchIds = searchesPayload.getAsJsonArray("searches").map { it.asJsonObject.get("id").asString }
        assertTrue(searchIds.contains("__automatic__"))
        assertTrue(searchIds.contains("search-brno-it"))

        // get_work_profile MUST NEVER contain personal PII
        val profileResp = handler.handleRequest(
            "POST",
            auth,
            """{"jsonrpc":"2.0","id":15,"method":"tools/call","params":{"name":"get_work_profile","arguments":{}}}"""
        )
        val profileText = parseJson(profileResp.body).getAsJsonObject("result").getAsJsonArray("content")[0].asJsonObject.get("text").asString
        val profileObj = parseJson(profileText)
        assertEquals("Kotlin vývojář", profileObj.get("lastOrTargetRole").asString)
        assertFalse(profileText.contains("Jan Tajný Novák"))
        assertFalse(profileText.contains("displayName"))
        assertFalse(profileText.contains("ageYears"))
        assertFalse(profileText.contains("gender"))
        assertFalse(profileText.contains("email"))
        assertFalse(profileText.contains("phone"))
    }

    @Test
    fun mutationToolsUpdateStateAndValidateArgs() = runTest {
        val backend = FakeMcpBackend()
        val token = "tok-mutate-123"
        val auth = "Bearer $token"
        val handler = newHandler(backend = backend, token = token)

        // set_job_interest: like
        val likeResp = handler.handleRequest(
            "POST",
            auth,
            """{"jsonrpc":"2.0","id":20,"method":"tools/call","params":{"name":"set_job_interest","arguments":{"id":"job-2","interest":"like"}}}"""
        )
        assertFalse(parseJson(likeResp.body).getAsJsonObject("result").get("isError").asBoolean)
        assertTrue(backend.jobs["job-2"]!!.isFavorite)

        // set_job_interest: dislike
        val dislikeResp = handler.handleRequest(
            "POST",
            auth,
            """{"jsonrpc":"2.0","id":21,"method":"tools/call","params":{"name":"set_job_interest","arguments":{"id":"job-2","interest":"dislike"}}}"""
        )
        assertFalse(parseJson(dislikeResp.body).getAsJsonObject("result").get("isError").asBoolean)
        assertTrue(backend.jobs["job-2"]!!.isHidden)

        // set_job_interest: clear
        val clearResp = handler.handleRequest(
            "POST",
            auth,
            """{"jsonrpc":"2.0","id":22,"method":"tools/call","params":{"name":"set_job_interest","arguments":{"id":"job-2","interest":"clear"}}}"""
        )
        assertFalse(parseJson(clearResp.body).getAsJsonObject("result").get("isError").asBoolean)
        assertFalse(backend.jobs["job-2"]!!.isHidden)
        assertFalse(backend.jobs["job-2"]!!.isFavorite)

        // update_job_note valid + too long
        val noteResp = handler.handleRequest(
            "POST",
            auth,
            """{"jsonrpc":"2.0","id":23,"method":"tools/call","params":{"name":"update_job_note","arguments":{"id":"job-1","note":"Zavolat v pondělí"}}}"""
        )
        assertFalse(parseJson(noteResp.body).getAsJsonObject("result").get("isError").asBoolean)
        assertEquals("Zavolat v pondělí", backend.jobs["job-1"]!!.userNote)

        val tooLong = "x".repeat(2001)
        val longNoteResp = handler.handleRequest(
            "POST",
            auth,
            """{"jsonrpc":"2.0","id":24,"method":"tools/call","params":{"name":"update_job_note","arguments":{"id":"job-1","note":"$tooLong"}}}"""
        )
        assertTrue(parseJson(longNoteResp.body).getAsJsonObject("result").get("isError").asBoolean)

        // update_job_status valid + invalid
        val stageResp = handler.handleRequest(
            "POST",
            auth,
            """{"jsonrpc":"2.0","id":25,"method":"tools/call","params":{"name":"update_job_status","arguments":{"id":"job-1","stage":"INTERVIEW"}}}"""
        )
        assertFalse(parseJson(stageResp.body).getAsJsonObject("result").get("isError").asBoolean)
        assertEquals("INTERVIEW", backend.applications["job-1"]!!.stage)

        val badStageResp = handler.handleRequest(
            "POST",
            auth,
            """{"jsonrpc":"2.0","id":26,"method":"tools/call","params":{"name":"update_job_status","arguments":{"id":"job-1","stage":"INVALID_STAGE"}}}"""
        )
        assertTrue(parseJson(badStageResp.body).getAsJsonObject("result").get("isError").asBoolean)

        // blacklist_company
        val blResp = handler.handleRequest(
            "POST",
            auth,
            """{"jsonrpc":"2.0","id":27,"method":"tools/call","params":{"name":"blacklist_company","arguments":{"company":"Beta Services"}}}"""
        )
        assertFalse(parseJson(blResp.body).getAsJsonObject("result").get("isError").asBoolean)
        assertTrue(backend.blacklistedCompanies.contains("Beta Services"))
        assertTrue(backend.jobs["job-2"]!!.isHidden)
    }

    @Test
    fun resourcesListAndReadWorkAndExcludePii() = runTest {
        val backend = FakeMcpBackend()
        val token = "tok-res-123"
        val auth = "Bearer $token"
        val handler = newHandler(backend = backend, token = token)

        val listResp = handler.handleRequest("POST", auth, """{"jsonrpc":"2.0","id":30,"method":"resources/list"}""")
        assertEquals(200, listResp.statusCode)
        val uris = parseJson(listResp.body)
            .getAsJsonObject("result")
            .getAsJsonArray("resources")
            .map { it.asJsonObject.get("uri").asString }
            .toSet()
        assertEquals(
            setOf(
                McpServerHandler.URI_JOBS_MATCHING,
                McpServerHandler.URI_JOBS_FAVORITES,
                McpServerHandler.URI_SEARCHES,
                McpServerHandler.URI_WORK_PROFILE
            ),
            uris
        )

        for (uri in uris) {
            val readResp = handler.handleRequest(
                "POST",
                auth,
                """{"jsonrpc":"2.0","id":31,"method":"resources/read","params":{"uri":"$uri"}}"""
            )
            assertEquals(200, readResp.statusCode)
            val content = parseJson(readResp.body).getAsJsonObject("result").getAsJsonArray("contents")[0].asJsonObject
            assertEquals(uri, content.get("uri").asString)
            assertEquals("application/json", content.get("mimeType").asString)
            val text = content.get("text").asString
            assertFalse(text.contains("Jan Tajný Novák"))
            assertFalse(text.contains("ageYears"))
        }

        val unknownUri = handler.handleRequest(
            "POST",
            auth,
            """{"jsonrpc":"2.0","id":32,"method":"resources/read","params":{"uri":"jobscout://unknown"}}"""
        )
        assertEquals(McpServerHandler.ERR_INVALID_PARAMS, parseJson(unknownUri.body).getAsJsonObject("error").get("code").asInt)

        val cfg = McpServerHandler.buildClientConfigJson("http://192.168.1.50:8080/mcp", "my-token")
        val cfgObj = parseJson(cfg)
        val jobscout = cfgObj.getAsJsonObject("mcpServers").getAsJsonObject("jobscout")
        assertEquals("http://192.168.1.50:8080/mcp", jobscout.get("url").asString)
        assertEquals("Bearer my-token", jobscout.getAsJsonObject("headers").get("Authorization").asString)
    }
}
