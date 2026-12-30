package com.my.interview.data.prompt

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException

class PromptApi(
    private val client: OkHttpClient,
    private val url: String,
    private val apiKey: String,
) {
    suspend fun list(): ApiResult<List<Prompt>> =
        execute(request().get().build(), PromptJson::parseList)

    suspend fun create(name: String, prompt: String): ApiResult<Prompt> {
        val body = JSONObject().put("name", name).put("prompt", prompt)
        return execute(request().post(body.toBody()).build(), PromptJson::parseOne)
    }

    suspend fun update(id: String, name: String, prompt: String): ApiResult<Prompt> {
        val body = JSONObject().put("id", id.toLongOrNull() ?: id).put("name", name).put("prompt", prompt)
        return execute(request().put(body.toBody()).build(), PromptJson::parseOne)
    }

    private fun request() = Request.Builder().url(url).header("X-API-Key", apiKey)

    private fun JSONObject.toBody() = toString().toRequestBody("application/json".toMediaType())

    private suspend fun <T> execute(request: Request, parse: (String) -> ApiResult<T>): ApiResult<T> =
        withContext(Dispatchers.IO) {
            try {
                client.newCall(request).execute().use { response ->
                    val parsed = parse(response.body.string())
                    if (!response.isSuccessful && parsed is ApiResult.Fail && parsed.message == PromptJson.UNEXPECTED) {
                        ApiResult.Fail("Server error (HTTP ${response.code})")
                    } else {
                        parsed
                    }
                }
            } catch (e: IOException) {
                ApiResult.Fail("Can't reach the server. Check your internet connection.", network = true)
            }
        }
}
