package com.my.interview.data.sync

import com.my.interview.data.db.RecordWithAnswers
import com.my.interview.data.model.ModelKey
import com.my.interview.data.net.describe
import com.my.interview.data.net.errorSummary
import com.my.interview.data.net.send
import com.my.interview.data.prompt.ApiResult
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.time.Instant

/** The JSON that is sent to the server: all records in one request. */
object SyncPayload {
    /** [fileName] turns the stored photo location into a file name (the photo itself is not uploaded). */
    fun build(records: List<RecordWithAnswers>, fileName: (String?) -> String?): String {
        val array = JSONArray()
        records.forEach { row ->
            val r = row.record
            array.put(
                JSONObject()
                    .put("id", r.id)
                    .put("createdAt", Instant.ofEpochMilli(r.createdAt).toString())
                    .put("promptName", r.promptName)
                    .put("scenario", r.scenario ?: JSONObject.NULL)
                    .put("question", r.question)
                    .put("options", optionsOf(r.options))
                    .put("questionText", r.questionText)
                    .put("photoFile", fileName(r.photoPath) ?: JSONObject.NULL)
                    .put("imageAnswer", r.imageAnswer ?: JSONObject.NULL)
                    .put("answers", answersOf(row)),
            )
        }
        return JSONObject().put("records", array).toString()
    }

    private fun optionsOf(stored: String): JSONArray = try {
        JSONArray(stored)
    } catch (e: JSONException) {
        JSONArray()
    }

    /** Answers in the fixed model order, so the payload does not depend on database order. */
    private fun answersOf(row: RecordWithAnswers): JSONArray {
        val array = JSONArray()
        ModelKey.entries.forEach { key ->
            row.answers.firstOrNull { it.modelKey == key.name }?.let { a ->
                array.put(JSONObject().put("model", key.name).put("answer", a.answer ?: JSONObject.NULL))
            }
        }
        return array
    }
}

/** Sends the records to the sync endpoint. Any 2xx answer means every record in the request was accepted. */
class SyncApi(
    private val client: OkHttpClient,
    private val url: String,
    private val apiKey: String,
    private val timeoutSec: Int = 30,
) {
    suspend fun post(body: String): ApiResult<Unit> {
        if (url.isBlank()) return ApiResult.Fail("Sync URL missing - set SYNC_URL in secrets.properties")
        val request = Request.Builder().url(url).apply {
            if (apiKey.isNotBlank()) header("X-API-Key", apiKey)
        }.post(body.toRequestBody("application/json".toMediaType())).build()
        return try {
            val response = client.send(request, timeoutSec)
            if (response.isSuccess) ApiResult.Ok(Unit)
            else ApiResult.Fail("HTTP ${response.code}: ${errorSummary(response.body)}")
        } catch (e: IOException) {
            ApiResult.Fail(e.describe(), network = true)
        }
    }
}
