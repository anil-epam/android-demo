package com.my.interview.data.prompt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptLogicTest {

    private val android = Prompt("3", "Android Developer", "You are an expert. Question: {{question}} answer in json")
    private val default = Prompt("1", "Default", "{{question}}")
    private val list = listOf(android, default)

    @Test
    fun freshInstallSelectsFirstPromptWithoutReset() {
        assertEquals(Selection("3", reset = false), resolveSelection(list, null))
    }

    @Test
    fun existingSelectionIsKept() {
        assertEquals(Selection("1", reset = false), resolveSelection(list, "1"))
    }

    @Test
    fun missingSelectionFallsBackToFirstAndFlagsReset() {
        assertEquals(Selection("3", reset = true), resolveSelection(list, "99"))
    }

    @Test
    fun emptyListSelectsNothing() {
        assertEquals(Selection(null, reset = false), resolveSelection(emptyList(), "3"))
    }

    @Test
    fun searchMatchesNameAndBodyIgnoringCase() {
        assertEquals(list, filterPrompts(list, "   "))
        assertEquals(listOf(android), filterPrompts(list, "android"))
        assertEquals(listOf(android), filterPrompts(list, "EXPERT"))
        assertEquals(list, filterPrompts(list, "question"))
        assertTrue(filterPrompts(list, "zzz").isEmpty())
    }

    @Test
    fun placeholderDetection() {
        assertTrue(android.hasPlaceholder)
        assertFalse(Prompt("5", "No slot", "just text").hasPlaceholder)
    }

    // ---- JSON ----

    private val listBody = """
        {"status":true,"message":"Prompts fetched successfully.","data":[
          {"id":"3","name":"Android Developer","prompt":"now you are an expert.\nhere is my question {{question}} Give me answer in json format example : {\"answer\":\"\"}"},
          {"id":"1","name":"Default","prompt":"{{question}}"}]}
    """.trimIndent()

    @Test
    fun parsesPromptList() {
        val result = PromptJson.parseList(listBody) as ApiResult.Ok
        assertEquals(listOf("3", "1"), result.value.map { it.id })
        assertEquals("Android Developer", result.value[0].name)
        assertTrue(result.value[0].prompt.contains("{\"answer\":\"\"}"))
        assertTrue(result.value[0].prompt.contains("\n"))
    }

    @Test
    fun parsesCreateResponseWithNumericId() {
        val body = """{"status":true,"message":"Prompt created successfully.","data":{"id":4,"name":"A","prompt":"p"}}"""
        assertEquals(Prompt("4", "A", "p"), (PromptJson.parseOne(body) as ApiResult.Ok).value)
    }

    @Test
    fun serverErrorMessageIsPassedThrough() {
        val body = """{"status":false,"message":"A prompt with this name already exists."}"""
        assertEquals(ApiResult.Fail("A prompt with this name already exists."), PromptJson.parseOne(body))
        assertEquals(ApiResult.Fail("A prompt with this name already exists."), PromptJson.parseList(body))
    }

    @Test
    fun garbageBecomesUnexpectedResponse() {
        assertEquals(ApiResult.Fail(PromptJson.UNEXPECTED), PromptJson.parseList("<html>oops</html>"))
        assertEquals(ApiResult.Fail(PromptJson.UNEXPECTED), PromptJson.parseList("""{"status":true,"data":{}}"""))
    }

    @Test
    fun cacheRoundTripKeepsEverything() {
        val json = PromptJson.encodeCache(list)
        assertEquals(list, PromptJson.decodeCache(json))
    }

    @Test
    fun brokenCacheGivesEmptyList() {
        assertTrue(PromptJson.decodeCache(null).isEmpty())
        assertTrue(PromptJson.decodeCache("not json").isEmpty())
        assertNull(PromptJson.decodeCache("[{\"name\":\"no id\"}]").firstOrNull())
    }
}
