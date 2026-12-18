package cz.jobscout.app

import cz.jobscout.app.domain.ai.AiEngine
import cz.jobscout.app.domain.ai.cloud.AiCompletionResult
import cz.jobscout.app.domain.ai.cloud.CloudAiClient
import cz.jobscout.app.domain.ai.cloud.CloudAiProvider
import cz.jobscout.app.domain.ai.cloud.ConnectionTestResult
import cz.jobscout.app.domain.network.DataUsageSourceTag
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudAiClientTest {

    private data class CapturedCall(
        val url: String,
        val headers: Map<String, String>,
        val body: String,
        val tag: DataUsageSourceTag?
    )

    private fun mockClient(
        code: Int,
        responseJson: String,
        onCapture: (CapturedCall) -> Unit = {}
    ): CloudAiClient {
        val interceptor = Interceptor { chain ->
            val req: Request = chain.request()
            val buf = Buffer()
            req.body?.writeTo(buf)
            onCapture(
                CapturedCall(
                    url = req.url.toString(),
                    headers = req.headers.names().associateWith { req.header(it).orEmpty() },
                    body = buf.readUtf8(),
                    tag = req.tag(DataUsageSourceTag::class.java)
                )
            )
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message(if (code in 200..299) "OK" else "Error")
                .body(responseJson.toResponseBody("application/json".toMediaType()))
                .build()
        }
        return CloudAiClient(OkHttpClient.Builder().addInterceptor(interceptor).build())
    }

    @Test
    fun claudeRequestHeadersBodyAndResponseParsing() = runBlocking {
        var captured: CapturedCall? = null
        val client = mockClient(
            200,
            """{"id":"msg_1","content":[{"type":"text","text":"Ahoj z Claude"}]}"""
        ) { captured = it }

        val res = client.complete(
            provider = CloudAiProvider.CLAUDE,
            apiKey = "sk-ant-test-secret-9999",
            model = "claude-sonnet-4-6",
            systemPrompt = "Buď stručný",
            userPrompt = "Pozdrav"
        )
        assertTrue(res is AiCompletionResult.Success)
        val ok = res as AiCompletionResult.Success
        assertEquals("Ahoj z Claude", ok.text)
        assertEquals(AiEngine.CLAUDE, ok.engine)
        assertEquals("claude-sonnet-4-6", ok.modelId)

        val c = captured!!
        assertEquals("https://api.anthropic.com/v1/messages", c.url)
        assertEquals("sk-ant-test-secret-9999", c.headers["x-api-key"])
        assertEquals("2023-06-01", c.headers["anthropic-version"])
        assertTrue(c.body.contains("claude-sonnet-4-6"))
        assertNotNull(c.tag)
        assertEquals("ai:claude", c.tag?.sourceId)
    }

    @Test
    fun geminiRequestHeadersBodyAndResponseParsing() = runBlocking {
        var captured: CapturedCall? = null
        val client = mockClient(
            200,
            """{"candidates":[{"content":{"parts":[{"text":"Ahoj z Gemini"}]}}]}"""
        ) { captured = it }

        val res = client.complete(
            provider = CloudAiProvider.GEMINI,
            apiKey = "AIzaTestKey1234",
            model = "gemini-2.5-flash",
            systemPrompt = "Sys",
            userPrompt = "Usr"
        )
        assertTrue(res is AiCompletionResult.Success)
        val ok = res as AiCompletionResult.Success
        assertEquals("Ahoj z Gemini", ok.text)
        assertEquals(AiEngine.GEMINI, ok.engine)

        val c = captured!!
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent", c.url)
        assertEquals("AIzaTestKey1234", c.headers["x-goog-api-key"])
        assertEquals("ai:gemini", c.tag?.sourceId)
    }

    @Test
    fun openaiRequestHeadersBodyAndResponseParsing() = runBlocking {
        var captured: CapturedCall? = null
        val client = mockClient(
            200,
            """{"choices":[{"message":{"role":"assistant","content":"Ahoj z ChatGPT"}}]}"""
        ) { captured = it }

        val res = client.complete(
            provider = CloudAiProvider.OPENAI,
            apiKey = "sk-openai-secret-5555",
            model = "gpt-4o-mini",
            systemPrompt = "Sys",
            userPrompt = "Usr"
        )
        assertTrue(res is AiCompletionResult.Success)
        val ok = res as AiCompletionResult.Success
        assertEquals("Ahoj z ChatGPT", ok.text)
        assertEquals(AiEngine.OPENAI, ok.engine)

        val c = captured!!
        assertEquals("https://api.openai.com/v1/chat/completions", c.url)
        assertEquals("Bearer sk-openai-secret-5555", c.headers["Authorization"])
        assertEquals("ai:openai", c.tag?.sourceId)
    }

    @Test
    fun grokXaiRequestHeadersBodyAndResponseParsing() = runBlocking {
        var captured: CapturedCall? = null
        val client = mockClient(
            200,
            """{"choices":[{"message":{"role":"assistant","content":"Ahoj z Groku"}}]}"""
        ) { captured = it }

        val res = client.complete(
            provider = CloudAiProvider.GROK,
            apiKey = "xai-secret-key-4321",
            model = "grok-4-1-fast-non-reasoning",
            systemPrompt = "Sys",
            userPrompt = "Usr"
        )
        assertTrue(res is AiCompletionResult.Success)
        val ok = res as AiCompletionResult.Success
        assertEquals("Ahoj z Groku", ok.text)
        assertEquals(AiEngine.GROK, ok.engine)
        assertEquals("grok-4-1-fast-non-reasoning", ok.modelId)

        val c = captured!!
        assertEquals("https://api.x.ai/v1/chat/completions", c.url)
        assertEquals("Bearer xai-secret-key-4321", c.headers["Authorization"])
        assertEquals("ai:grok", c.tag?.sourceId)
    }

    @Test
    fun httpErrorsReturnCleanCzechMessagesAndNeverLeakApiKey() = runBlocking {
        val secretKey = "sk-ant-super-secret-do-not-leak-8888"
        for ((code, expectedFragment) in listOf(
            401 to "Neplatný API klíč",
            403 to "Neplatný API klíč",
            404 to "nebyl u",
            429 to "Překročen limit",
            500 to "Dočasná chyba serveru"
        )) {
            val client = mockClient(code, """{"error":"boom"}""")
            val res = client.testConnection(CloudAiProvider.CLAUDE, secretKey, "claude-sonnet-4-6")
            assertTrue("Expected Failed for HTTP $code", res is ConnectionTestResult.Failed)
            val fail = res as ConnectionTestResult.Failed
            assertEquals(code, fail.httpCode)
            assertTrue("Expected fragment in " + fail.messageCz, fail.messageCz.contains(expectedFragment))
            assertFalse("API key must never appear in error message", fail.messageCz.contains(secretKey))
        }
    }

    @Test
    fun testConnectionSuccessReportsLatencyAndModel() = runBlocking {
        val client = mockClient(200, """{"choices":[{"message":{"content":"OK"}}]}""")
        val res = client.testConnection(CloudAiProvider.GROK, "xai-1234567890", "grok-4-1-fast-non-reasoning")
        assertTrue(res is ConnectionTestResult.Connected)
        val ok = res as ConnectionTestResult.Connected
        assertEquals("grok-4-1-fast-non-reasoning", ok.modelId)
        assertTrue(ok.messageCz.contains("Připojeno"))
    }
}
