package cz.jobscout.app.domain.ai.cloud

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import cz.jobscout.app.domain.network.tagDataUsageSource
import cz.jobscout.app.domain.security.SecretRedactor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException

/**
 * Lightweight, zero-SDK BYOK client for Claude (Anthropic), Gemini (Google), ChatGPT (OpenAI), and Grok (xAI).
 * Reuses the app's shared OkHttpClient and tags every request for transparent DataUsage telemetry.
 * API keys are always passed via HTTP headers (never query params) and never logged or leaked into error messages.
 */
class CloudAiClient(
    private val httpClient: OkHttpClient,
    private val claudeBaseUrl: String = "https://api.anthropic.com",
    private val geminiBaseUrl: String = "https://generativelanguage.googleapis.com",
    private val openaiBaseUrl: String = "https://api.openai.com",
    private val grokBaseUrl: String = "https://api.x.ai"
) {
    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private const val ANTHROPIC_VERSION = "2023-06-01"
        private const val MAX_RESPONSE_BYTES = 512 * 1024L
    }

    suspend fun complete(
        provider: CloudAiProvider,
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int = 512
    ): AiCompletionResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        val cleanModel = model.trim().ifEmpty { provider.defaultModel }
        if (cleanKey.isEmpty()) {
            return@withContext AiCompletionResult.Failure("Chybí API klíč pro " + provider.displayName + ".")
        }

        val start = System.currentTimeMillis()
        val request = try {
            buildRequest(provider, cleanKey, cleanModel, systemPrompt, userPrompt, maxTokens.coerceIn(16, 4096))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return@withContext AiCompletionResult.Failure("Nepodařilo se sestavit požadavek pro " + provider.displayName + ".")
        }

        try {
            httpClient.newCall(request).execute().use { resp ->
                val latencyMs = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                val bodyStr = resp.peekBody(MAX_RESPONSE_BYTES).string()
                if (!resp.isSuccessful) {
                    return@withContext AiCompletionResult.Failure(
                        reasonCz = SecretRedactor.redact(mapHttpError(provider, cleanModel, resp.code)),
                        httpCode = resp.code
                    )
                }
                val text = extractResponseText(provider, bodyStr)
                if (text.isNullOrBlank()) {
                    AiCompletionResult.Failure("Model " + provider.displayName + " vrátil prázdnou odpověď.", resp.code)
                } else {
                    AiCompletionResult.Success(
                        text = text.trim(),
                        engine = provider.aiEngine,
                        modelId = cleanModel,
                        latencyMs = latencyMs
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: SocketTimeoutException) {
            AiCompletionResult.Failure("Vypršel časový limit připojení k " + provider.displayName + ".")
        } catch (_: UnknownHostException) {
            AiCompletionResult.Failure("Nelze se připojit k serveru " + provider.displayName + " — zkontrolujte internet.")
        } catch (_: IOException) {
            AiCompletionResult.Failure("Chyba sítě při komunikaci s " + provider.displayName + ".")
        } catch (_: Throwable) {
            AiCompletionResult.Failure("Neočekávaná chyba při dotazu na " + provider.displayName + ".")
        }
    }

    suspend fun testConnection(
        provider: CloudAiProvider,
        apiKey: String,
        model: String
    ): ConnectionTestResult {
        val cleanModel = model.trim().ifEmpty { provider.defaultModel }
        return when (
            val res = complete(
                provider = provider,
                apiKey = apiKey,
                model = cleanModel,
                systemPrompt = "Odpověz velmi stručně.",
                userPrompt = "Odpověz jedním slovem: OK",
                maxTokens = 24
            )
        ) {
            is AiCompletionResult.Success -> ConnectionTestResult.Connected(
                latencyMs = res.latencyMs,
                modelId = res.modelId,
                messageCz = "Připojeno (" + res.latencyMs + " ms) · " + res.modelId
            )
            is AiCompletionResult.Failure -> ConnectionTestResult.Failed(
                messageCz = SecretRedactor.redact(res.reasonCz),
                httpCode = res.httpCode
            )
        }
    }

    internal fun buildRequest(
        provider: CloudAiProvider,
        apiKey: String,
        model: String,
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int
    ): Request {
        val sourceId = "ai:" + provider.id
        val sourceName = "AI: " + provider.displayName
        return when (provider) {
            CloudAiProvider.CLAUDE -> {
                val payload = JsonObject().apply {
                    addProperty("model", model)
                    addProperty("max_tokens", maxTokens)
                    if (systemPrompt.isNotBlank()) addProperty("system", systemPrompt)
                    add("messages", JsonArray().apply {
                        add(JsonObject().apply {
                            addProperty("role", "user")
                            addProperty("content", userPrompt)
                        })
                    })
                }
                Request.Builder()
                    .url(claudeBaseUrl.trimEnd('/') + "/v1/messages")
                    .header("x-api-key", apiKey)
                    .header("anthropic-version", ANTHROPIC_VERSION)
                    .header("content-type", "application/json")
                    .tagDataUsageSource(sourceId, sourceName)
                    .post(payload.toString().toRequestBody(JSON_MEDIA))
                    .build()
            }

            CloudAiProvider.GEMINI -> {
                val payload = JsonObject().apply {
                    if (systemPrompt.isNotBlank()) {
                        add("systemInstruction", JsonObject().apply {
                            add("parts", JsonArray().apply {
                                add(JsonObject().apply { addProperty("text", systemPrompt) })
                            })
                        })
                    }
                    add("contents", JsonArray().apply {
                        add(JsonObject().apply {
                            addProperty("role", "user")
                            add("parts", JsonArray().apply {
                                add(JsonObject().apply { addProperty("text", userPrompt) })
                            })
                        })
                    })
                    add("generationConfig", JsonObject().apply {
                        addProperty("maxOutputTokens", maxTokens)
                        addProperty("temperature", 0.2)
                    })
                }
                val encodedModel = URLEncoder.encode(model, "UTF-8")
                Request.Builder()
                    .url(geminiBaseUrl.trimEnd('/') + "/v1beta/models/" + encodedModel + ":generateContent")
                    .header("x-goog-api-key", apiKey)
                    .header("content-type", "application/json")
                    .tagDataUsageSource(sourceId, sourceName)
                    .post(payload.toString().toRequestBody(JSON_MEDIA))
                    .build()
            }

            CloudAiProvider.OPENAI, CloudAiProvider.GROK -> {
                val messages = JsonArray().apply {
                    if (systemPrompt.isNotBlank()) {
                        add(JsonObject().apply {
                            addProperty("role", "system")
                            addProperty("content", systemPrompt)
                        })
                    }
                    add(JsonObject().apply {
                        addProperty("role", "user")
                        addProperty("content", userPrompt)
                    })
                }
                val payload = JsonObject().apply {
                    addProperty("model", model)
                    addProperty("max_tokens", maxTokens)
                    addProperty("temperature", 0.2)
                    add("messages", messages)
                }
                val baseUrl = if (provider == CloudAiProvider.GROK) grokBaseUrl else openaiBaseUrl
                Request.Builder()
                    .url(baseUrl.trimEnd('/') + "/v1/chat/completions")
                    .header("Authorization", "Bearer " + apiKey)
                    .header("content-type", "application/json")
                    .tagDataUsageSource(sourceId, sourceName)
                    .post(payload.toString().toRequestBody(JSON_MEDIA))
                    .build()
            }
        }
    }

    internal fun extractResponseText(provider: CloudAiProvider, rawJson: String): String? {
        if (rawJson.isBlank()) return null
        return try {
            val root = JsonParser.parseString(rawJson).asJsonObject
            when (provider) {
                CloudAiProvider.CLAUDE -> {
                    val content = root.getAsJsonArray("content") ?: return null
                    buildString {
                        for (el in content) {
                            if (el.isJsonObject) {
                                val obj = el.asJsonObject
                                if (obj.get("type")?.asString == "text" || obj.has("text")) {
                                    obj.get("text")?.asString?.let { append(it) }
                                }
                            }
                        }
                    }.takeIf { it.isNotBlank() }
                }

                CloudAiProvider.GEMINI -> {
                    val candidates = root.getAsJsonArray("candidates") ?: return null
                    if (candidates.size() == 0) return null
                    val content = candidates[0].asJsonObject.getAsJsonObject("content") ?: return null
                    val parts = content.getAsJsonArray("parts") ?: return null
                    buildString {
                        for (el in parts) {
                            if (el.isJsonObject) {
                                el.asJsonObject.get("text")?.asString?.let { append(it) }
                            }
                        }
                    }.takeIf { it.isNotBlank() }
                }

                CloudAiProvider.OPENAI, CloudAiProvider.GROK -> {
                    val choices = root.getAsJsonArray("choices") ?: return null
                    if (choices.size() == 0) return null
                    val msg = choices[0].asJsonObject.getAsJsonObject("message") ?: return null
                    msg.get("content")?.asString?.takeIf { it.isNotBlank() }
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    internal fun mapHttpError(provider: CloudAiProvider, model: String, code: Int): String = when (code) {
        400 -> "Neplatný požadavek pro " + provider.displayName + " (HTTP 400)."
        401, 403 -> "Neplatný API klíč nebo chybí oprávnění pro " + provider.displayName + " (HTTP " + code + ")."
        404 -> "Model „" + model + "“ nebyl u " + provider.displayName + " nalezen (HTTP 404)."
        429 -> "Překročen limit požadavků nebo vyčerpaný kredit u " + provider.displayName + " (HTTP 429)."
        in 500..599 -> "Dočasná chyba serveru " + provider.displayName + " (HTTP " + code + ")."
        else -> provider.displayName + " vrátil chybu HTTP " + code + "."
    }
}
