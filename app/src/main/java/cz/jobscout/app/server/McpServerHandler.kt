package cz.jobscout.app.server

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonSyntaxException
import cz.jobscout.app.data.JobScoutRepository
import cz.jobscout.app.data.db.JobApplicationEntity
import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.model.PortalId
import cz.jobscout.app.data.model.ProcessStage
import cz.jobscout.app.data.model.ProfileState
import cz.jobscout.app.data.model.WorkProfileSnapshot
import cz.jobscout.app.domain.profile.CvTailoringAdvisor
import cz.jobscout.app.domain.security.SafeUrlValidator

data class McpHttpResponse(
    val statusCode: Int,
    val contentType: String,
    val body: String,
    val headers: Map<String, String> = emptyMap()
)

interface McpBackend {
    suspend fun getMatchingJobs(): List<JobListingEntity>
    suspend fun getFavorites(): List<JobListingEntity>
    suspend fun getInProgressJobs(): List<Pair<JobListingEntity, JobApplicationEntity>>
    suspend fun getHiddenJobs(): List<JobListingEntity>
    suspend fun getJobById(id: String): JobListingEntity?
    suspend fun getApplicationsMap(): Map<String, JobApplicationEntity>
    suspend fun getApplicationByJobId(jobId: String): JobApplicationEntity?
    suspend fun getProfileState(): ProfileState
    suspend fun getWorkProfileSnapshot(): WorkProfileSnapshot
    suspend fun setJobInterest(id: String, interest: String)
    suspend fun updateNote(id: String, note: String)
    suspend fun updateProcessStage(jobId: String, stage: ProcessStage)
    suspend fun removeFromProcess(jobId: String)
    suspend fun blacklistCompany(company: String)
}

class RepositoryMcpBackend(
    private val repository: JobScoutRepository
) : McpBackend {
    override suspend fun getMatchingJobs(): List<JobListingEntity> = repository.getMatchingJobsSync()
    override suspend fun getFavorites(): List<JobListingEntity> = repository.getFavoritesSync()
    override suspend fun getInProgressJobs(): List<Pair<JobListingEntity, JobApplicationEntity>> =
        repository.getInProgressJobsSync()

    override suspend fun getHiddenJobs(): List<JobListingEntity> = repository.getHiddenJobsSync()
    override suspend fun getJobById(id: String): JobListingEntity? = repository.getJobByIdSync(id)
    override suspend fun getApplicationsMap(): Map<String, JobApplicationEntity> =
        repository.getApplicationsMapSync()

    override suspend fun getApplicationByJobId(jobId: String): JobApplicationEntity? =
        repository.getApplicationByJobIdSync(jobId)

    override suspend fun getProfileState(): ProfileState = repository.getProfileState()
    override suspend fun getWorkProfileSnapshot(): WorkProfileSnapshot = repository.getWorkProfileSnapshotSync()

    override suspend fun setJobInterest(id: String, interest: String) {
        when (interest) {
            "like" -> {
                val existing = repository.getJobByIdSync(id)
                if (existing?.isHidden == true) {
                    repository.undoDismissJob(id)
                }
                repository.setFavorite(id, true)
            }
            "dislike" -> {
                val existing = repository.getJobByIdSync(id)
                if (existing?.isFavorite == true) {
                    repository.setFavorite(id, false)
                }
                repository.dismissJob(id)
            }
            "clear" -> {
                val existing = repository.getJobByIdSync(id)
                if (existing?.isHidden == true) {
                    repository.undoDismissJob(id)
                }
                repository.removeFromProcess(id)
            }
        }
    }

    override suspend fun updateNote(id: String, note: String) = repository.updateNote(id, note)
    override suspend fun updateProcessStage(jobId: String, stage: ProcessStage) =
        repository.updateProcessStage(jobId, stage)

    override suspend fun removeFromProcess(jobId: String) = repository.removeFromProcess(jobId)
    override suspend fun blacklistCompany(company: String) = repository.blacklistCompany(company)
}

/**
 * Spec-compliant MCP Streamable HTTP (JSON-RPC 2.0) handler mounted at `/mcp` inside [LocalWifiServer].
 *
 * Security & privacy guarantees:
 * - Opt-in via [isEnabled]; returns HTTP 404 when disabled.
 * - Requires `Authorization: Bearer <token>` checked in constant time via [McpTokenStore.constantTimeEquals].
 * - Exposes ONLY anonymized [WorkProfileSnapshot] — never personal PII (displayName, age, gender, contacts).
 * - Never invokes paid cloud AI APIs silently; CV tailoring uses deterministic [CvTailoringAdvisor.analyze].
 */
class McpServerHandler(
    private val backend: McpBackend,
    private val serverVersion: String,
    private val isEnabled: () -> Boolean,
    private val expectedTokenProvider: () -> String?
) {
    private val gson = Gson()

    suspend fun handleRequest(
        httpMethod: String,
        authorizationHeader: String?,
        body: String?
    ): McpHttpResponse {
        val method = httpMethod.uppercase()
        if (method == "OPTIONS") {
            return McpHttpResponse(
                statusCode = 204,
                contentType = "text/plain; charset=utf-8",
                body = "",
                headers = CORS_HEADERS + ("Allow" to "POST, OPTIONS")
            )
        }

        if (!isEnabled()) {
            return jsonResponse(
                statusCode = 404,
                payload = JsonObject().apply {
                    addProperty("error", "MCP server is disabled")
                }
            )
        }

        if (method != "POST") {
            return jsonResponse(
                statusCode = 405,
                payload = JsonObject().apply {
                    addProperty("error", "Method not allowed. Use POST /mcp with JSON-RPC 2.0.")
                },
                extraHeaders = mapOf("Allow" to "POST, OPTIONS")
            )
        }

        val providedToken = extractBearerToken(authorizationHeader)
        val expectedToken = expectedTokenProvider()
        if (!McpTokenStore.constantTimeEquals(providedToken, expectedToken)) {
            return jsonResponse(
                statusCode = 401,
                payload = jsonRpcError(
                    id = null,
                    code = ERR_UNAUTHORIZED,
                    message = "Unauthorized: missing or invalid Bearer token"
                ),
                extraHeaders = mapOf("WWW-Authenticate" to "Bearer realm=\"JobScout MCP\"")
            )
        }

        val rawBody = body?.trim().orEmpty()
        if (rawBody.isEmpty()) {
            return jsonResponse(
                statusCode = 400,
                payload = jsonRpcError(null, ERR_PARSE, "Parse error: empty request body")
            )
        }

        val root = try {
            JsonParser.parseString(rawBody)
        } catch (_: JsonSyntaxException) {
            return jsonResponse(
                statusCode = 400,
                payload = jsonRpcError(null, ERR_PARSE, "Parse error: invalid JSON")
            )
        }

        if (!root.isJsonObject) {
            return jsonResponse(
                statusCode = 400,
                payload = jsonRpcError(null, ERR_INVALID_REQUEST, "Invalid Request: expected JSON object")
            )
        }

        val req = root.asJsonObject
        val rpcMethod = req.getStringOrNull("method")
        if (rpcMethod.isNullOrBlank()) {
            return jsonResponse(
                statusCode = 400,
                payload = jsonRpcError(req.get("id"), ERR_INVALID_REQUEST, "Invalid Request: missing method")
            )
        }

        val id = req.get("id")?.takeIf { !it.isJsonNull }
        val params = req.get("params")?.takeIf { it.isJsonObject }?.asJsonObject ?: JsonObject()

        if (rpcMethod == "notifications/initialized" || (rpcMethod.startsWith("notifications/") && id == null)) {
            return McpHttpResponse(
                statusCode = 202,
                contentType = "application/json; charset=utf-8",
                body = "",
                headers = CORS_HEADERS
            )
        }

        return when (rpcMethod) {
            "initialize" -> jsonResponse(200, jsonRpcResult(id, buildInitializeResult()))
            "ping" -> jsonResponse(200, jsonRpcResult(id, JsonObject()))
            "tools/list" -> jsonResponse(200, jsonRpcResult(id, buildToolsListResult()))
            "tools/call" -> handleToolsCall(id, params)
            "resources/list" -> jsonResponse(200, jsonRpcResult(id, buildResourcesListResult()))
            "resources/read" -> handleResourcesRead(id, params)
            else -> jsonResponse(
                statusCode = 200,
                payload = jsonRpcError(id, ERR_METHOD_NOT_FOUND, "Method not found: $rpcMethod")
            )
        }
    }

    private fun buildInitializeResult(): JsonObject = JsonObject().apply {
        addProperty("protocolVersion", PROTOCOL_VERSION)
        add("serverInfo", JsonObject().apply {
            addProperty("name", SERVER_NAME)
            addProperty("version", serverVersion)
        })
        add("capabilities", JsonObject().apply {
            add("tools", JsonObject().apply { addProperty("listChanged", false) })
            add("resources", JsonObject().apply {
                addProperty("subscribe", false)
                addProperty("listChanged", false)
            })
        })
    }

    private fun buildToolsListResult(): JsonObject = JsonObject().apply {
        add("tools", JsonArray().apply {
            add(toolSchema(
                name = "list_jobs",
                description = "List job listings from JobScout by tab (matching, favorites, in_progress, hidden) with optional text search, home-office filter, and limit.",
                properties = mapOf(
                    "tab" to schemaProp("string", "Which list to return.", enumValues = listOf("matching", "favorites", "in_progress", "hidden"), defaultVal = "matching"),
                    "query" to schemaProp("string", "Optional case-insensitive search in title, company, location, or snippet."),
                    "homeOfficeOnly" to schemaProp("boolean", "When true, return only listings offering home office."),
                    "limit" to schemaProp("integer", "Maximum number of jobs to return (1-100, default 30).")
                ),
                required = emptyList()
            ))
            add(toolSchema(
                name = "get_job_detail",
                description = "Get full detail for a specific job listing including description, application stage, user note, and deterministic offline CV match summary if a work profile exists.",
                properties = mapOf(
                    "id" to schemaProp("string", "Job listing ID.")
                ),
                required = listOf("id")
            ))
            add(toolSchema(
                name = "list_saved_searches",
                description = "List all saved searches in JobScout, including the system Automatické search and which search is currently active.",
                properties = emptyMap(),
                required = emptyList()
            ))
            add(toolSchema(
                name = "get_work_profile",
                description = "Get the user's anonymized work profile snapshot (skills, target role, education, languages, licenses, preferred locations/work mode, minimum expected salary). Never includes personal identity or contact details.",
                properties = emptyMap(),
                required = emptyList()
            ))
            add(toolSchema(
                name = "set_job_interest",
                description = "Set user interest on a job listing: 'like' marks favorite/interested and teaches preferences, 'dislike' dismisses/hides it and teaches preferences, 'clear' removes interest and unhides.",
                properties = mapOf(
                    "id" to schemaProp("string", "Job listing ID."),
                    "interest" to schemaProp("string", "Interest action to apply.", enumValues = listOf("like", "dislike", "clear"))
                ),
                required = listOf("id", "interest")
            ))
            add(toolSchema(
                name = "update_job_note",
                description = "Update the user's personal note on a job listing (max 2000 characters).",
                properties = mapOf(
                    "id" to schemaProp("string", "Job listing ID."),
                    "note" to schemaProp("string", "Note text (empty string clears the note, max 2000 chars).")
                ),
                required = listOf("id", "note")
            ))
            add(toolSchema(
                name = "update_job_status",
                description = "Update the application process stage of a job listing.",
                properties = mapOf(
                    "id" to schemaProp("string", "Job listing ID."),
                    "stage" to schemaProp(
                        "string",
                        "Target application stage.",
                        enumValues = ProcessStage.entries.map { it.id } + "NEW"
                    )
                ),
                required = listOf("id", "stage")
            ))
            add(toolSchema(
                name = "blacklist_company",
                description = "Add a company name to the blacklist and hide its job listings (max 160 characters).",
                properties = mapOf(
                    "company" to schemaProp("string", "Company name to blacklist.")
                ),
                required = listOf("company")
            ))
        })
    }

    private suspend fun handleToolsCall(id: JsonElement?, params: JsonObject): McpHttpResponse {
        val toolName = params.getStringOrNull("name")
        if (toolName.isNullOrBlank()) {
            return jsonResponse(
                statusCode = 200,
                payload = jsonRpcError(id, ERR_INVALID_PARAMS, "Invalid params: missing tool name")
            )
        }
        val args = params.get("arguments")?.takeIf { it.isJsonObject }?.asJsonObject ?: JsonObject()

        return when (toolName) {
            "list_jobs" -> jsonResponse(200, jsonRpcResult(id, callListJobs(args)))
            "get_job_detail" -> jsonResponse(200, jsonRpcResult(id, callGetJobDetail(args)))
            "list_saved_searches" -> jsonResponse(200, jsonRpcResult(id, callListSavedSearches()))
            "get_work_profile" -> jsonResponse(200, jsonRpcResult(id, callGetWorkProfile()))
            "set_job_interest" -> jsonResponse(200, jsonRpcResult(id, callSetJobInterest(args)))
            "update_job_note" -> jsonResponse(200, jsonRpcResult(id, callUpdateJobNote(args)))
            "update_job_status" -> jsonResponse(200, jsonRpcResult(id, callUpdateJobStatus(args)))
            "blacklist_company" -> jsonResponse(200, jsonRpcResult(id, callBlacklistCompany(args)))
            else -> jsonResponse(
                statusCode = 200,
                payload = jsonRpcError(id, ERR_INVALID_PARAMS, "Unknown tool: $toolName")
            )
        }
    }

    private suspend fun callListJobs(args: JsonObject): JsonObject {
        val tab = args.getStringOrNull("tab")?.trim()?.lowercase() ?: "matching"
        if (tab !in VALID_TABS) {
            return toolError("Invalid tab '$tab'. Expected one of: matching, favorites, in_progress, hidden.")
        }
        val query = args.getStringOrNull("query")?.trim().orEmpty()
        val homeOfficeOnly = args.getBooleanOrNull("homeOfficeOnly") ?: false
        val limit = (args.getIntOrNull("limit") ?: DEFAULT_LIMIT).coerceIn(1, MAX_LIMIT)

        val payload = buildJobsPayload(tab = tab, query = query, homeOfficeOnly = homeOfficeOnly, limit = limit)
        return toolSuccess(payload)
    }

    private suspend fun buildJobsPayload(
        tab: String,
        query: String = "",
        homeOfficeOnly: Boolean = false,
        limit: Int = DEFAULT_LIMIT
    ): JsonObject {
        val appMap: Map<String, JobApplicationEntity>
        val sourceJobs: List<JobListingEntity>
        when (tab) {
            "favorites" -> {
                sourceJobs = backend.getFavorites()
                appMap = backend.getApplicationsMap()
            }
            "in_progress" -> {
                val pairs = backend.getInProgressJobs()
                sourceJobs = pairs.map { it.first }
                appMap = pairs.associate { it.first.id to it.second }
            }
            "hidden" -> {
                sourceJobs = backend.getHiddenJobs()
                appMap = backend.getApplicationsMap()
            }
            else -> {
                sourceJobs = backend.getMatchingJobs()
                appMap = backend.getApplicationsMap()
            }
        }

        val qLower = query.lowercase()
        val filtered = sourceJobs.filter { job ->
            val matchesHo = !homeOfficeOnly || job.hasHomeOffice
            val matchesQuery = qLower.isEmpty() ||
                job.title.lowercase().contains(qLower) ||
                job.company.lowercase().contains(qLower) ||
                job.location.lowercase().contains(qLower) ||
                job.snippet.lowercase().contains(qLower)
            matchesHo && matchesQuery
        }

        val limited = filtered.take(limit)
        return JsonObject().apply {
            addProperty("tab", tab)
            addProperty("totalMatched", filtered.size)
            addProperty("returned", limited.size)
            add("jobs", JsonArray().apply {
                for (j in limited) {
                    add(jobSummaryToJson(j, appMap[j.id]))
                }
            })
        }
    }

    private suspend fun callGetJobDetail(args: JsonObject): JsonObject {
        val id = args.getStringOrNull("id")?.trim().orEmpty()
        if (id.isEmpty()) return toolError("Missing required argument 'id'.")
        val job = backend.getJobById(id) ?: return toolError("Job not found: $id")
        val app = backend.getApplicationByJobId(job.id)
        val profile = backend.getWorkProfileSnapshot()

        val detail = jobSummaryToJson(job, app).apply {
            addProperty("snippet", job.snippet)
            addProperty("fullDescription", job.fullDescription)
            addProperty("contractType", job.contractType)
            addProperty("scoreReasons", job.scoreReasons)
            addProperty("filterReasons", job.filterReasons)
            addProperty("isDirectEmployer", job.isDirectEmployer)
            if (app != null) {
                add("application", JsonObject().apply {
                    addProperty("stage", app.stage)
                    addProperty("stageLabelCz", ProcessStage.fromId(app.stage).labelCz)
                    app.cvSentAtEpochMs?.let { addProperty("cvSentAtEpochMs", it) }
                    app.startDateEpochMs?.let { addProperty("startDateEpochMs", it) }
                    addProperty("expectedSalary", app.expectedSalary)
                    addProperty("notes", app.notes)
                    addProperty("updatedAtEpochMs", app.updatedAtEpochMs)
                })
            }
            if (profile.hasWorkData()) {
                val analysis = CvTailoringAdvisor.analyze(profile, job)
                add("cvTailoring", JsonObject().apply {
                    addProperty("coveragePercent", analysis.coveragePercent)
                    addProperty("matchedCount", analysis.matchedCount)
                    addProperty("totalJobSignals", analysis.totalJobSignals)
                    add("matchedHighlights", stringListToJson(analysis.matchedHighlights))
                    add("missingKeywords", stringListToJson(analysis.missingKeywords))
                    addProperty("summaryCz", analysis.summaryCz)
                    addProperty("practicalTip", analysis.practicalTip)
                })
            }
        }
        return toolSuccess(detail)
    }

    private suspend fun callListSavedSearches(): JsonObject = toolSuccess(buildSavedSearchesPayload())

    private suspend fun buildSavedSearchesPayload(): JsonObject {
        val state = backend.getProfileState()
        val arr = JsonArray().apply {
            add(JsonObject().apply {
                addProperty("id", ProfileState.AUTOMATIC_SEARCH_ID)
                addProperty("name", ProfileState.AUTOMATIC_SEARCH_NAME)
                addProperty("isSystem", true)
                addProperty("isActive", state.isAutomaticActive)
                addProperty("backgroundCheckEnabled", true)
                addProperty("description", "Systémové hledání podle pracovního profilu a voleb Zajímá mě / Nezajímá.")
            })
            for (p in state.profiles) {
                add(JsonObject().apply {
                    addProperty("id", p.id)
                    addProperty("name", p.name)
                    addProperty("isSystem", false)
                    addProperty("isActive", !state.isAutomaticActive && state.activeProfile?.id == p.id)
                    addProperty("backgroundCheckEnabled", p.backgroundCheckEnabled)
                    addProperty("createdAt", p.createdAt)
                    addProperty("updatedAt", p.updatedAt)
                    add("locations", stringListToJson(p.config.localityCities))
                    add("regions", stringListToJson(p.config.selectedRegions))
                    addProperty("wholeCzechia", p.config.wholeCzechia)
                    add("fields", stringListToJson(p.config.selectedFields))
                    add("keywords", stringListToJson(p.config.fieldKeywords))
                    add("homeOfficeModes", stringListToJson(p.config.homeOfficeModes))
                    add("employmentTypes", stringListToJson(p.config.employmentTypes))
                    addProperty("salaryFilterEnabled", p.config.salaryFilterEnabled)
                    addProperty("minSalaryCzk", p.config.minSalaryCzk)
                    addProperty("excludeAgencies", p.config.excludeAgencies)
                })
            }
        }
        return JsonObject().apply {
            addProperty("activeSearchId", if (state.isAutomaticActive) ProfileState.AUTOMATIC_SEARCH_ID else (state.activeProfile?.id ?: ""))
            addProperty("isAutomaticActive", state.isAutomaticActive)
            add("searches", arr)
        }
    }

    private suspend fun callGetWorkProfile(): JsonObject = toolSuccess(buildWorkProfilePayload())

    private suspend fun buildWorkProfilePayload(): JsonObject {
        val snapshot: WorkProfileSnapshot = backend.getWorkProfileSnapshot()
        return JsonObject().apply {
            addProperty("hasWorkData", snapshot.hasWorkData())
            addProperty("lastOrTargetRole", snapshot.lastOrTargetRole)
            addProperty("educationLevel", snapshot.educationLevel.id)
            addProperty("educationLevelLabel", snapshot.educationLevel.labelCz)
            add("skills", stringListToJson(snapshot.skills))
            add("languages", stringListToJson(snapshot.languages))
            add("licenses", stringListToJson(snapshot.licenses))
            add("preferredLocations", stringListToJson(snapshot.preferredLocations))
            addProperty("preferredRemoteMode", snapshot.preferredRemoteMode.id)
            addProperty("preferredRemoteModeLabel", snapshot.preferredRemoteMode.labelCz)
            add("preferredContractTypes", stringListToJson(snapshot.preferredContractTypes))
            if (snapshot.minExpectedSalary != null) {
                addProperty("minExpectedSalary", snapshot.minExpectedSalary)
            } else {
                add("minExpectedSalary", JsonNull.INSTANCE)
            }
        }
    }

    private suspend fun callSetJobInterest(args: JsonObject): JsonObject {
        val id = args.getStringOrNull("id")?.trim().orEmpty()
        val interest = args.getStringOrNull("interest")?.trim()?.lowercase().orEmpty()
        if (id.isEmpty()) return toolError("Missing required argument 'id'.")
        if (interest !in VALID_INTERESTS) {
            return toolError("Invalid interest '$interest'. Expected one of: like, dislike, clear.")
        }
        backend.getJobById(id) ?: return toolError("Job not found: $id")
        backend.setJobInterest(id, interest)
        return toolSuccess(JsonObject().apply {
            addProperty("ok", true)
            addProperty("id", id)
            addProperty("interest", interest)
        })
    }

    private suspend fun callUpdateJobNote(args: JsonObject): JsonObject {
        val id = args.getStringOrNull("id")?.trim().orEmpty()
        val note = args.getStringOrNull("note")
        if (id.isEmpty()) return toolError("Missing required argument 'id'.")
        if (note == null) return toolError("Missing required argument 'note'.")
        if (note.length > MAX_NOTE_LENGTH) {
            return toolError("Note exceeds maximum length of $MAX_NOTE_LENGTH characters.")
        }
        backend.getJobById(id) ?: return toolError("Job not found: $id")
        backend.updateNote(id, note)
        return toolSuccess(JsonObject().apply {
            addProperty("ok", true)
            addProperty("id", id)
            addProperty("noteLength", note.length)
        })
    }

    private suspend fun callUpdateJobStatus(args: JsonObject): JsonObject {
        val id = args.getStringOrNull("id")?.trim().orEmpty()
        val rawStage = args.getStringOrNull("stage")?.trim().orEmpty()
        if (id.isEmpty()) return toolError("Missing required argument 'id'.")
        if (rawStage.isEmpty()) return toolError("Missing required argument 'stage'.")
        backend.getJobById(id) ?: return toolError("Job not found: $id")

        if (rawStage.equals("NEW", ignoreCase = true)) {
            backend.removeFromProcess(id)
            return toolSuccess(JsonObject().apply {
                addProperty("ok", true)
                addProperty("id", id)
                addProperty("stage", "NEW")
                addProperty("stageLabelCz", "Nová")
            })
        }

        val resolved = resolveProcessStage(rawStage)
            ?: return toolError(
                "Invalid stage '$rawStage'. Expected one of: " +
                    (ProcessStage.entries.map { it.id } + "NEW").joinToString(", ")
            )

        backend.updateProcessStage(id, resolved)
        return toolSuccess(JsonObject().apply {
            addProperty("ok", true)
            addProperty("id", id)
            addProperty("stage", resolved.id)
            addProperty("stageLabelCz", resolved.labelCz)
        })
    }

    private suspend fun callBlacklistCompany(args: JsonObject): JsonObject {
        val company = args.getStringOrNull("company")?.trim().orEmpty()
        if (company.isEmpty()) return toolError("Missing required argument 'company'.")
        if (company.length > MAX_COMPANY_LENGTH) {
            return toolError("Company name exceeds maximum length of $MAX_COMPANY_LENGTH characters.")
        }
        backend.blacklistCompany(company)
        return toolSuccess(JsonObject().apply {
            addProperty("ok", true)
            addProperty("company", company)
        })
    }

    private fun buildResourcesListResult(): JsonObject = JsonObject().apply {
        add("resources", JsonArray().apply {
            add(resourceEntry(
                uri = URI_JOBS_MATCHING,
                name = "Matching jobs",
                description = "Current matching job listings in JobScout."
            ))
            add(resourceEntry(
                uri = URI_JOBS_FAVORITES,
                name = "Favorite jobs",
                description = "Job listings marked as favorites / interesting."
            ))
            add(resourceEntry(
                uri = URI_SEARCHES,
                name = "Saved searches",
                description = "All saved searches including the system Automatické search."
            ))
            add(resourceEntry(
                uri = URI_WORK_PROFILE,
                name = "Anonymized work profile snapshot",
                description = "Work skills, target role, languages, and preferences without any personal identity or contact fields."
            ))
        })
    }

    private suspend fun handleResourcesRead(id: JsonElement?, params: JsonObject): McpHttpResponse {
        val uri = params.getStringOrNull("uri")?.trim().orEmpty()
        if (uri.isEmpty()) {
            return jsonResponse(
                statusCode = 200,
                payload = jsonRpcError(id, ERR_INVALID_PARAMS, "Invalid params: missing resource uri")
            )
        }

        val payload: JsonObject = when (uri) {
            URI_JOBS_MATCHING -> buildJobsPayload(tab = "matching", limit = MAX_LIMIT)
            URI_JOBS_FAVORITES -> buildJobsPayload(tab = "favorites", limit = MAX_LIMIT)
            URI_SEARCHES -> buildSavedSearchesPayload()
            URI_WORK_PROFILE -> buildWorkProfilePayload()
            else -> return jsonResponse(
                statusCode = 200,
                payload = jsonRpcError(id, ERR_INVALID_PARAMS, "Unknown resource URI: $uri")
            )
        }

        val result = JsonObject().apply {
            add("contents", JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("uri", uri)
                    addProperty("mimeType", "application/json")
                    addProperty("text", gson.toJson(payload))
                })
            })
        }
        return jsonResponse(200, jsonRpcResult(id, result))
    }

    private fun jobSummaryToJson(job: JobListingEntity, app: JobApplicationEntity?): JsonObject {
        val portalName = PortalId.fromId(job.portalId)?.displayName ?: job.portalId
        val safeUrl = SafeUrlValidator.sanitizeWebUrl(job.url, allowHttp = true) ?: ""
        return JsonObject().apply {
            addProperty("id", job.id)
            addProperty("title", job.title)
            addProperty("company", job.company)
            addProperty("location", job.location)
            addProperty("salary", job.salaryText)
            if (job.salaryMin != null) addProperty("salaryMin", job.salaryMin) else add("salaryMin", JsonNull.INSTANCE)
            if (job.salaryMax != null) addProperty("salaryMax", job.salaryMax) else add("salaryMax", JsonNull.INSTANCE)
            addProperty("portal", portalName)
            addProperty("portalId", job.portalId)
            addProperty("url", safeUrl)
            addProperty("homeOffice", job.hasHomeOffice)
            addProperty("favorite", job.isFavorite)
            addProperty("hidden", job.isHidden)
            if (app != null) {
                addProperty("stage", app.stage)
            } else {
                add("stage", JsonNull.INSTANCE)
            }
            addProperty("status", job.applicationStatus)
            addProperty("matchScore", job.matchScore)
            addProperty("userNote", job.userNote)
            addProperty("publishedAt", job.publishedText)
            addProperty("fetchedAt", job.fetchedAt)
        }
    }

    private fun resolveProcessStage(raw: String): ProcessStage? {
        ProcessStage.entries.firstOrNull { it.id.equals(raw, ignoreCase = true) || it.name.equals(raw, ignoreCase = true) }
            ?.let { return it }
        return when (raw.uppercase()) {
            "SAVED" -> ProcessStage.INTERESTED
            "APPLIED" -> ProcessStage.CV_SENT
            "REJECTED" -> ProcessStage.CLOSED_REJECTED
            else -> null
        }
    }

    private fun toolSuccess(payload: JsonObject): JsonObject = JsonObject().apply {
        add("content", JsonArray().apply {
            add(JsonObject().apply {
                addProperty("type", "text")
                addProperty("text", gson.toJson(payload))
            })
        })
        addProperty("isError", false)
    }

    private fun toolError(message: String): JsonObject = JsonObject().apply {
        add("content", JsonArray().apply {
            add(JsonObject().apply {
                addProperty("type", "text")
                addProperty("text", message)
            })
        })
        addProperty("isError", true)
    }

    private fun resourceEntry(uri: String, name: String, description: String): JsonObject = JsonObject().apply {
        addProperty("uri", uri)
        addProperty("name", name)
        addProperty("description", description)
        addProperty("mimeType", "application/json")
    }

    private fun toolSchema(
        name: String,
        description: String,
        properties: Map<String, JsonObject>,
        required: List<String>
    ): JsonObject = JsonObject().apply {
        addProperty("name", name)
        addProperty("description", description)
        add("inputSchema", JsonObject().apply {
            addProperty("type", "object")
            add("properties", JsonObject().apply {
                properties.forEach { (k, v) -> add(k, v) }
            })
            add("required", stringListToJson(required))
            addProperty("additionalProperties", false)
        })
    }

    private fun schemaProp(
        type: String,
        description: String,
        enumValues: List<String>? = null,
        defaultVal: String? = null
    ): JsonObject = JsonObject().apply {
        addProperty("type", type)
        addProperty("description", description)
        if (enumValues != null) {
            add("enum", stringListToJson(enumValues))
        }
        if (defaultVal != null) {
            addProperty("default", defaultVal)
        }
    }

    private fun stringListToJson(items: List<String>): JsonArray = JsonArray().apply {
        items.forEach { add(it) }
    }

    private fun jsonRpcResult(id: JsonElement?, result: JsonObject): JsonObject = JsonObject().apply {
        addProperty("jsonrpc", "2.0")
        add("id", id ?: JsonNull.INSTANCE)
        add("result", result)
    }

    private fun jsonRpcError(id: JsonElement?, code: Int, message: String): JsonObject = JsonObject().apply {
        addProperty("jsonrpc", "2.0")
        add("id", id ?: JsonNull.INSTANCE)
        add("error", JsonObject().apply {
            addProperty("code", code)
            addProperty("message", message)
        })
    }

    private fun jsonResponse(
        statusCode: Int,
        payload: JsonObject,
        extraHeaders: Map<String, String> = emptyMap()
    ): McpHttpResponse = McpHttpResponse(
        statusCode = statusCode,
        contentType = "application/json; charset=utf-8",
        body = gson.toJson(payload),
        headers = CORS_HEADERS + extraHeaders
    )

    private fun extractBearerToken(authorizationHeader: String?): String? {
        val raw = authorizationHeader?.trim() ?: return null
        if (raw.length <= 7 || !raw.regionMatches(0, "Bearer ", 0, 7, ignoreCase = true)) {
            return null
        }
        return raw.substring(7).trim().takeIf { it.isNotEmpty() }
    }

    private fun JsonObject.getStringOrNull(key: String): String? {
        val el = get(key) ?: return null
        if (el.isJsonNull || !el.isJsonPrimitive) return null
        val prim = el.asJsonPrimitive
        return if (prim.isString) prim.asString else null
    }

    private fun JsonObject.getBooleanOrNull(key: String): Boolean? {
        val el = get(key) ?: return null
        if (el.isJsonNull || !el.isJsonPrimitive) return null
        val prim = el.asJsonPrimitive
        return if (prim.isBoolean) prim.asBoolean else null
    }

    private fun JsonObject.getIntOrNull(key: String): Int? {
        val el = get(key) ?: return null
        if (el.isJsonNull || !el.isJsonPrimitive) return null
        val prim = el.asJsonPrimitive
        return if (prim.isNumber) runCatching { prim.asInt }.getOrNull() else null
    }

    companion object {
        const val PROTOCOL_VERSION = "2025-03-26"
        const val SERVER_NAME = "jobscout-android"

        const val URI_JOBS_MATCHING = "jobscout://jobs/matching"
        const val URI_JOBS_FAVORITES = "jobscout://jobs/favorites"
        const val URI_SEARCHES = "jobscout://searches"
        const val URI_WORK_PROFILE = "jobscout://profile/work-snapshot"

        const val ERR_PARSE = -32700
        const val ERR_INVALID_REQUEST = -32600
        const val ERR_METHOD_NOT_FOUND = -32601
        const val ERR_INVALID_PARAMS = -32602
        const val ERR_UNAUTHORIZED = -32001

        private const val DEFAULT_LIMIT = 30
        private const val MAX_LIMIT = 100
        private const val MAX_NOTE_LENGTH = 2000
        private const val MAX_COMPANY_LENGTH = 160

        private val VALID_TABS = setOf("matching", "favorites", "in_progress", "hidden")
        private val VALID_INTERESTS = setOf("like", "dislike", "clear")

        private val CORS_HEADERS = mapOf(
            "Access-Control-Allow-Origin" to "*",
            "Access-Control-Allow-Methods" to "POST, OPTIONS",
            "Access-Control-Allow-Headers" to "Content-Type, Authorization, Mcp-Session-Id"
        )

        fun buildClientConfigJson(endpointUrl: String, bearerToken: String): String {
            val root = JsonObject().apply {
                add("mcpServers", JsonObject().apply {
                    add("jobscout", JsonObject().apply {
                        addProperty("url", endpointUrl)
                        add("headers", JsonObject().apply {
                            addProperty("Authorization", "Bearer $bearerToken")
                        })
                    })
                })
            }
            return com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(root)
        }
    }
}
