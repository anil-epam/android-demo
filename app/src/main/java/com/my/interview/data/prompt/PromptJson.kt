package com.my.interview.data.prompt

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

object PromptJson {
    const val UNEXPECTED = "Unexpected response from server"

    fun parseList(body: String): ApiResult<List<Prompt>> = parseEnvelope(body) { data ->
        if (data !is JSONArray) return@parseEnvelope ApiResult.Fail(UNEXPECTED)
        ApiResult.Ok((0 until data.length()).mapNotNull { toPrompt(data.optJSONObject(it)) })
    }

    /** Response of create (POST) and update (PUT): `data` is the single prompt. */
    fun parseOne(body: String): ApiResult<Prompt> = parseEnvelope(body) { data ->
        val prompt = (data as? JSONObject)?.let(::toPrompt)
        if (prompt == null) ApiResult.Fail(UNEXPECTED) else ApiResult.Ok(prompt)
    }

    fun encodeCache(prompts: List<Prompt>): String {
        val array = JSONArray()
        prompts.forEach {
            array.put(JSONObject().put("id", it.id).put("name", it.name).put("prompt", it.prompt))
        }
        return array.toString()
    }

    fun decodeCache(json: String?): List<Prompt> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(json)
            (0 until array.length()).mapNotNull { toPrompt(array.optJSONObject(it)) }
        } catch (e: JSONException) {
            emptyList()
        }
    }

    private fun <T> parseEnvelope(body: String, extract: (Any?) -> ApiResult<T>): ApiResult<T> {
        val json = try {
            JSONObject(body)
        } catch (e: JSONException) {
            return ApiResult.Fail(UNEXPECTED)
        }
        if (!json.optBoolean("status", false)) {
            return ApiResult.Fail(json.optString("message").ifBlank { "Request failed" })
        }
        return extract(json.opt("data"))
    }

    /** `id` is a string in the list response and a number in create/update responses. */
    private fun toPrompt(obj: JSONObject?): Prompt? {
        if (obj == null) return null
        val id = obj.opt("id")?.toString()?.takeIf { it.isNotBlank() && it != "null" } ?: return null
        return Prompt(id = id, name = obj.optString("name"), prompt = obj.optString("prompt"))
    }
}
