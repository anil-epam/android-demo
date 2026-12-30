package com.my.interview.data.image

import com.my.interview.data.settings.DEFAULT_IMAGE_PROMPT
import com.my.interview.data.settings.ImageSettings
import com.my.interview.domain.ImageReadResult
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ImageReadTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() = server.close()

    /** Wraps [text] the way Gemini does: a part with only a thought signature, then the real text part. */
    private fun geminiReply(text: String): String = JSONObject().put(
        "candidates",
        JSONArray().put(
            JSONObject().put(
                "content",
                JSONObject().put(
                    "parts",
                    JSONArray()
                        .put(JSONObject().put("thoughtSignature", "abc"))
                        .put(JSONObject().put("text", text)),
                ).put("role", "model"),
            ),
        ),
    ).toString()

    private val questionJson = """
        {
          "question": {
            "scenario": "Your agent is handling a billing dispute.",
            "question": "How should the workflow handle this mid-process escalation?",
            "options": [
              "A. Call `escalate_to_human` passing only the customer's original message.",
              "B. Attempt the refund anyway.",
              "C. Persist the history to a database.",
              "D. Compile a structured handoff before calling `escalate_to_human`."
            ]
          },
          "answer": "D"
        }
    """.trimIndent()

    private fun reader(apiKey: String = "gk") =
        GeminiImageReader(OkHttpClient(), server.url("/v1beta/models").toString().trimEnd('/'), "gemini-test", apiKey)

    private fun ok(body: String) = MockResponse.Builder().code(200).body(body).build()
    private fun status(code: Int, body: String = "{}") = MockResponse.Builder().code(code).body(body).build()
    private val fast = ImageSettings(retry = 2, timeoutSec = 5, pauseSec = 0, sizePx = 1280)

    // ---- parsing ----

    @Test
    fun parsesTheDocumentedResponse() {
        val q = ImageReadJson.parseResponse(geminiReply(questionJson))!!
        assertEquals("Your agent is handling a billing dispute.", q.scenario)
        assertEquals("How should the workflow handle this mid-process escalation?", q.question)
        assertEquals(4, q.options.size)
        assertTrue(q.options[0].startsWith("A. Call"))
        assertEquals("D", q.answer)
    }

    @Test
    fun parsesMarkdownFencedJsonAndMissingScenario() {
        val fenced = "```json\n" + """{"question":{"question":"Q?","options":["A. x","B. y"]},"answer":"A"}""" + "\n```"
        val q = ImageReadJson.parseResponse(geminiReply(fenced))!!
        assertEquals("", q.scenario)
        assertEquals("A", q.answer)
    }

    @Test
    fun unusableQuestionsAreRejected() {
        assertNull(ImageReadJson.parseQuestionJson("not json"))
        assertNull(ImageReadJson.parseQuestionJson("""{"question":{"question":"","options":["A. x","B. y"]}}"""))
        assertNull(ImageReadJson.parseQuestionJson("""{"question":{"question":"Q","options":["A. only one"]}}"""))
        assertNull(ImageReadJson.parseQuestionJson("""{"question":{"question":"Q"}}"""))
        assertNull(ImageReadJson.parseResponse("""{"candidates":[]}"""))
        assertNull(ImageReadJson.parseResponse("""{"promptFeedback":{"blockReason":"OTHER"}}"""))
    }

    @Test
    fun requestBodyHasFixedPromptImageAndJsonMode() {
        val body = JSONObject(ImageReadJson.requestBody(DEFAULT_IMAGE_PROMPT, "QUJD"))
        val parts = body.getJSONArray("contents").getJSONObject(0).getJSONArray("parts")
        assertEquals(DEFAULT_IMAGE_PROMPT, parts.getJSONObject(0).getString("text"))
        val inline = parts.getJSONObject(1).getJSONObject("inline_data")
        assertEquals("image/jpeg", inline.getString("mime_type"))
        assertEquals("QUJD", inline.getString("data"))
        assertEquals("application/json", body.getJSONObject("generationConfig").getString("responseMimeType"))
        assertTrue(DEFAULT_IMAGE_PROMPT.startsWith("Extract all readable text from the image accurately"))
        assertTrue(DEFAULT_IMAGE_PROMPT.endsWith("Return clean, valid JSON without Markdown or explanations."))
    }

    // ---- calls ----

    @Test
    fun successOnFirstAttemptUsesHeaderKeyAndSendsBase64() = runBlocking {
        server.enqueue(ok(geminiReply(questionJson)))
        val attempts = mutableListOf<Pair<Int, Int>>()

        val result = reader().read(byteArrayOf(65, 66, 67), fast) { a, t -> attempts += a to t }
        val request = server.takeRequest()

        assertTrue(result is ImageReadResult.Success)
        assertEquals(listOf(1 to 3), attempts)
        assertEquals("/v1beta/models/gemini-test:generateContent", request.url.encodedPath)
        assertEquals("gk", request.headers["x-goog-api-key"])
        assertNull(request.url.queryParameter("key"))
        val data = JSONObject(request.body!!.utf8()).getJSONArray("contents").getJSONObject(0)
            .getJSONArray("parts").getJSONObject(1).getJSONObject("inline_data").getString("data")
        assertEquals("QUJD", data)
    }

    @Test
    fun retriesWhenNoQuestionFoundThenSucceeds() = runBlocking {
        server.enqueue(ok(geminiReply("Sorry, I can't read that.")))
        server.enqueue(status(503))
        server.enqueue(ok(geminiReply(questionJson)))
        val attempts = mutableListOf<Int>()

        val result = reader().read(byteArrayOf(1), fast) { a, _ -> attempts += a }

        assertTrue(result is ImageReadResult.Success)
        assertEquals(listOf(1, 2, 3), attempts)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun givesUpAfterOnePlusRetryAttemptsWithTheLastReason() = runBlocking {
        repeat(3) { server.enqueue(ok(geminiReply("nothing useful"))) }
        val result = reader().read(byteArrayOf(1), fast) { _, _ -> }
        assertEquals(3, server.requestCount)
        assertEquals("Couldn't find a question in the photo", (result as ImageReadResult.Failure).reason)
        assertEquals("nothing useful", result.rawText)
    }

    @Test
    fun rejectedKeyStopsAtOnceWithTheServerMessage() = runBlocking {
        server.enqueue(status(403, """{"error":{"code":403,"message":"API key not valid."}}"""))
        val result = reader().read(byteArrayOf(1), fast) { _, _ -> }
        assertEquals(1, server.requestCount)
        assertEquals("HTTP 403: API key not valid.", (result as ImageReadResult.Failure).reason)
    }

    @Test
    fun missingKeyFailsWithoutARequest() = runBlocking {
        val result = reader(apiKey = "").read(byteArrayOf(1), fast) { _, _ -> }
        assertEquals(0, server.requestCount)
        assertTrue((result as ImageReadResult.Failure).reason.contains("IMAGE_API_KEY"))
    }

    @Test
    fun noRetriesMeansOneAttempt() = runBlocking {
        server.enqueue(status(500))
        val result = reader().read(byteArrayOf(1), fast.copy(retry = 0)) { _, _ -> }
        assertEquals(1, server.requestCount)
        assertNotNull(result)
        assertTrue(result is ImageReadResult.Failure)
    }

    // ---- prompt from settings and the raw reply ----

    @Test
    fun theSavedPromptIsWhatGetsSent() = runBlocking {
        server.enqueue(ok(geminiReply(questionJson)))
        val custom = "Read the whole page. Include every line of the question. Return JSON."

        reader().read(byteArrayOf(1), fast.copy(prompt = custom)) { _, _ -> }

        val parts = JSONObject(server.takeRequest().body!!.utf8()).getJSONArray("contents")
            .getJSONObject(0).getJSONArray("parts")
        assertEquals(custom, parts.getJSONObject(0).getString("text"))
    }

    @Test
    fun theReplyTextIsKeptOnTheQuestion() = runBlocking {
        server.enqueue(ok(geminiReply(questionJson)))
        val result = reader().read(byteArrayOf(1), fast) { _, _ -> } as ImageReadResult.Success
        assertEquals(questionJson, result.question.rawText)
    }

    @Test
    fun extractTextTakesTheFirstRealTextPart() {
        assertEquals(questionJson, ImageReadJson.extractText(geminiReply(questionJson)))
        assertNull(ImageReadJson.extractText("""{"candidates":[]}"""))
    }

    @Test
    fun aReplyThatCannotBeUsedIsKeptOnTheFailureSoItCanBeShown() = runBlocking {
        val cutOff = """{"question":{"scenario":"","question":"Which one?","options":["A. only"]}}"""
        repeat(3) { server.enqueue(ok(geminiReply(cutOff))) }

        val result = reader().read(byteArrayOf(1), fast) { _, _ -> }

        val failure = result as ImageReadResult.Failure
        assertEquals("Couldn't find a question in the photo", failure.reason)
        assertEquals(cutOff, failure.rawText)
    }

    @Test
    fun anHttpErrorBodyIsKeptOnTheFailure() = runBlocking {
        server.enqueue(status(403, """{"error":{"message":"API key not valid."}}"""))
        val failure = reader().read(byteArrayOf(1), fast) { _, _ -> } as ImageReadResult.Failure
        assertTrue(failure.rawText!!.contains("API key not valid."))
    }
}
