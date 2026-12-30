package com.my.interview.data.model

import com.my.interview.data.settings.ModelSetting
import com.my.interview.domain.ModelOutcome
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class ApiModelsTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() = server.close()

    private fun ok(body: String) = MockResponse.Builder().code(200).body(body).build()
    private fun status(code: Int, body: String = "{}") = MockResponse.Builder().code(code).body(body).build()

    private fun runner(key: ModelKey, apiKey: String = "k1", urlPath: String = "/api") = ApiModelRunner(
        OkHttpClient(),
        mapOf(key to ProviderConfig(server.url(urlPath).toString().trimEnd('/'), apiKey, "model-x", "2023-06-01")),
        retryPauseMs = 0,
    )

    private fun model(key: ModelKey, timeoutSec: Int = 5) = ModelSetting(key, ModelMode.API, timeoutSec)

    // ---- request shapes ----

    @Test
    fun claudeRequestAndReply() = runBlocking {
        server.enqueue(ok("""{"content":[{"type":"text","text":"B"}],"stop_reason":"end_turn"}"""))
        val outcome = runner(ModelKey.CLAUDE).run(model(ModelKey.CLAUDE), "the question", 0) {}
        val request = server.takeRequest()
        val body = JSONObject(request.body!!.utf8())

        assertEquals(ModelOutcome.Answer("B"), outcome)
        assertEquals("POST", request.method)
        assertEquals("k1", request.headers["x-api-key"])
        assertEquals("2023-06-01", request.headers["anthropic-version"])
        assertEquals("model-x", body.getString("model"))
        assertEquals(1024, body.getInt("max_tokens"))
        assertEquals("the question", body.getJSONArray("messages").getJSONObject(0).getString("content"))
    }

    @Test
    fun gptRequestAndReply() = runBlocking {
        server.enqueue(ok("""{"choices":[{"message":{"role":"assistant","content":"{\"answer\":\"C\"}"}}]}"""))
        val outcome = runner(ModelKey.GPT).run(model(ModelKey.GPT), "q", 0) {}
        val request = server.takeRequest()
        val body = JSONObject(request.body!!.utf8())

        assertEquals(ModelOutcome.Answer("""{"answer":"C"}"""), outcome)
        assertEquals("Bearer k1", request.headers["Authorization"])
        assertEquals("model-x", body.getString("model"))
        assertEquals("user", body.getJSONArray("messages").getJSONObject(0).getString("role"))
    }

    @Test
    fun geminiRequestAndReplyUsesHeaderKeyAndSkipsThoughtParts() = runBlocking {
        server.enqueue(
            ok(
                """{"candidates":[{"content":{"parts":[{"text":"thinking...","thought":true},{"text":"A"}],"role":"model"}}]}""",
            ),
        )
        val outcome = runner(ModelKey.GEMINI, urlPath = "/v1beta/models").run(model(ModelKey.GEMINI), "q", 0) {}
        val request = server.takeRequest()

        assertEquals(ModelOutcome.Answer("A"), outcome)
        assertEquals("/v1beta/models/model-x:generateContent", request.url.encodedPath)
        assertEquals("k1", request.headers["x-goog-api-key"])
        assertNull("the key must not be in the URL", request.url.queryParameter("key"))
        val text = JSONObject(request.body!!.utf8()).getJSONArray("contents").getJSONObject(0)
            .getJSONArray("parts").getJSONObject(0).getString("text")
        assertEquals("q", text)
    }

    @Test
    fun otherUsesOpenAiStyleCall() = runBlocking {
        server.enqueue(ok("""{"choices":[{"message":{"content":"D"}}]}"""))
        val outcome = runner(ModelKey.OTHER).run(model(ModelKey.OTHER), "q", 0) {}
        assertEquals(ModelOutcome.Answer("D"), outcome)
        assertEquals("Bearer k1", server.takeRequest().headers["Authorization"])
    }

    // ---- retries and failures ----

    @Test
    fun retriesAfterServerErrorAndReportsStatus() = runBlocking {
        server.enqueue(status(500, """{"error":{"message":"overloaded"}}"""))
        server.enqueue(ok("""{"content":[{"type":"text","text":"A"}]}"""))
        val statuses = mutableListOf<String>()

        val outcome = runner(ModelKey.CLAUDE).run(model(ModelKey.CLAUDE), "q", 2) { statuses += it }

        assertEquals(ModelOutcome.Answer("A"), outcome)
        assertEquals(2, server.requestCount)
        assertEquals(listOf("Sending", "Retry 1/2"), statuses)
    }

    @Test
    fun wrongKeyIsNotRetried() = runBlocking {
        server.enqueue(status(401, """{"error":{"message":"invalid x-api-key"}}"""))
        val outcome = runner(ModelKey.CLAUDE).run(model(ModelKey.CLAUDE), "q", 5) {}

        assertEquals(1, server.requestCount)
        assertEquals(ModelOutcome.Failed("HTTP 401: invalid x-api-key"), outcome)
    }

    @Test
    fun rateLimitIsRetried() = runBlocking {
        server.enqueue(status(429, """{"error":{"message":"slow down"}}"""))
        server.enqueue(ok("""{"choices":[{"message":{"content":"B"}}]}"""))
        val outcome = runner(ModelKey.GPT).run(model(ModelKey.GPT), "q", 1) {}
        assertEquals(ModelOutcome.Answer("B"), outcome)
    }

    @Test
    fun emptyRepliesAreRetriedThenFail() = runBlocking {
        repeat(2) { server.enqueue(ok("""{"content":[{"type":"text","text":"   "}]}""")) }
        val outcome = runner(ModelKey.CLAUDE).run(model(ModelKey.CLAUDE), "q", 1) {}
        assertEquals(2, server.requestCount)
        assertEquals(ModelOutcome.Failed("Empty reply"), outcome)
    }

    @Test
    fun totalAttemptsAreOnePlusRetry() = runBlocking {
        repeat(4) { server.enqueue(status(503)) }
        val outcome = runner(ModelKey.GPT).run(model(ModelKey.GPT), "q", 3) {}
        assertEquals(4, server.requestCount)
        assertTrue(outcome is ModelOutcome.Failed)
    }

    @Test
    fun missingKeyFailsWithoutAnyRequest() = runBlocking {
        val outcome = runner(ModelKey.CLAUDE, apiKey = "").run(model(ModelKey.CLAUDE), "q", 3) {}
        assertEquals(0, server.requestCount)
        assertTrue((outcome as ModelOutcome.Failed).reason.contains("API key missing"))
    }

    @Test
    fun slowServerTimesOutPerAttempt() = runBlocking {
        server.enqueue(MockResponse.Builder().code(200).body("{}").headersDelay(3, TimeUnit.SECONDS).build())
        val outcome = runner(ModelKey.CLAUDE).run(model(ModelKey.CLAUDE, timeoutSec = 1), "q", 0) {}
        assertEquals(ModelOutcome.Failed("Timed out"), outcome)
    }

    @Test
    fun unreachableServerFailsWithNetworkError() = runBlocking {
        val runner = runner(ModelKey.CLAUDE)
        server.close()
        val outcome = runner.run(model(ModelKey.CLAUDE), "q", 0) {}
        assertTrue((outcome as ModelOutcome.Failed).reason.isNotBlank())
    }

    // ---- pure helpers ----

    @Test
    fun missingConfigMessages() {
        assertTrue(ApiProviders.missingConfig(ModelKey.GPT, null)!!.contains("URL"))
        assertTrue(ApiProviders.missingConfig(ModelKey.GPT, ProviderConfig("http://x", "", "m"))!!.contains("key"))
        assertTrue(ApiProviders.missingConfig(ModelKey.GPT, ProviderConfig("http://x", "k", ""))!!.contains("model"))
        assertNull(ApiProviders.missingConfig(ModelKey.GPT, ProviderConfig("http://x", "k", "m")))
    }

    @Test
    fun unusableRepliesGiveNull() {
        assertNull(ApiProviders.extractReply(ModelKey.GPT, "not json"))
        assertNull(ApiProviders.extractReply(ModelKey.GPT, """{"choices":[]}"""))
        assertNull(ApiProviders.extractReply(ModelKey.GEMINI, """{"promptFeedback":{"blockReason":"SAFETY"}}"""))
    }

    @Test
    fun modeRouterSendsEachModelToTheRightRunner() = runBlocking {
        val api = object : com.my.interview.domain.ModelRunner {
            override suspend fun run(model: ModelSetting, questionText: String, retry: Int, onStatus: (String) -> Unit) =
                ModelOutcome.Answer("api")
        }
        val web = object : com.my.interview.domain.ModelRunner {
            override suspend fun run(model: ModelSetting, questionText: String, retry: Int, onStatus: (String) -> Unit) =
                ModelOutcome.Answer("web")
        }
        val router = ModeRouter(api, web)
        assertEquals(ModelOutcome.Answer("api"), router.run(model(ModelKey.CLAUDE), "q", 0) {})
        assertEquals(ModelOutcome.Answer("web"), router.run(ModelSetting(ModelKey.GEMINI, ModelMode.UI), "q", 0) {})
    }
}
