package com.my.interview.data.prompt

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PromptApiTest {
    private lateinit var server: MockWebServer
    private lateinit var api: PromptApi

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        api = PromptApi(OkHttpClient(), server.url("/prompt.php").toString(), "test-key")
    }

    @After
    fun tearDown() = server.close()

    private fun reply(body: String, code: Int = 200) =
        MockResponse.Builder().code(code).body(body).build()

    @Test
    fun listSendsGetWithApiKey() = runBlocking {
        server.enqueue(reply("""{"status":true,"data":[{"id":"1","name":"Default","prompt":"{{question}}"}]}"""))
        val result = api.list()
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("test-key", request.headers["X-API-Key"])
        assertEquals(listOf("Default"), (result as ApiResult.Ok).value.map { it.name })
    }

    @Test
    fun createSendsPostWithNameAndPrompt() = runBlocking {
        server.enqueue(reply("""{"status":true,"data":{"id":4,"name":"N","prompt":"P {{question}}"}}"""))
        val result = api.create("N", "P {{question}}")
        val request = server.takeRequest()
        val sent = JSONObject(request.body!!.utf8())
        assertEquals("POST", request.method)
        assertEquals("application/json", request.headers["Content-Type"]?.substringBefore(";"))
        assertEquals("N", sent.getString("name"))
        assertEquals("P {{question}}", sent.getString("prompt"))
        assertEquals("4", (result as ApiResult.Ok).value.id)
    }

    @Test
    fun updateSendsPutWithNumericId() = runBlocking {
        server.enqueue(reply("""{"status":true,"data":{"id":3,"name":"N","prompt":"P"}}"""))
        api.update("3", "N", "P")
        val request = server.takeRequest()
        val sent = JSONObject(request.body!!.utf8())
        assertEquals("PUT", request.method)
        assertEquals(3, sent.getInt("id"))
    }

    @Test
    fun duplicateNameMessageReachesCaller() = runBlocking {
        server.enqueue(reply("""{"status":false,"message":"Another prompt with this name already exists."}"""))
        val result = api.update("3", "N", "P")
        assertEquals(ApiResult.Fail("Another prompt with this name already exists."), result)
    }

    @Test
    fun nonJsonServerErrorIsReadable() = runBlocking {
        server.enqueue(reply("<html>boom</html>", code = 500))
        assertEquals(ApiResult.Fail("Server error (HTTP 500)"), api.list())
    }

    @Test
    fun unreachableServerIsReportedAsNetworkFailure() = runBlocking {
        server.close()
        val result = api.list()
        assertTrue(result is ApiResult.Fail && result.network)
    }
}
