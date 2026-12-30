package com.my.interview.data.image

import com.my.interview.data.net.describe
import com.my.interview.data.net.errorSummary
import com.my.interview.data.net.send
import com.my.interview.data.settings.ImageSettings
import com.my.interview.domain.ExtractedQuestion
import com.my.interview.domain.ImageReadResult
import com.my.interview.domain.ImageReader
import kotlinx.coroutines.delay
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

object ImageReadJson {
    fun requestBody(prompt: String, jpegBase64: String): String = JSONObject()
        .put(
            "contents",
            JSONArray().put(
                JSONObject().put(
                    "parts",
                    JSONArray()
                        .put(JSONObject().put("text", prompt))
                        .put(
                            JSONObject().put(
                                "inline_data",
                                JSONObject().put("mime_type", "image/jpeg").put("data", jpegBase64),
                            ),
                        ),
                ),
            ),
        )
        .put("generationConfig", JSONObject().put("responseMimeType", "application/json"))
        .toString()

    /** The reply text: `candidates[0].content.parts[0].text` (the first part that is real text, not a thought). */
    fun extractText(body: String): String? = try {
        val parts = JSONObject(body).getJSONArray("candidates").getJSONObject(0)
            .getJSONObject("content").getJSONArray("parts")
        (0 until parts.length())
            .map { parts.getJSONObject(it) }
            .firstOrNull { !it.optBoolean("thought", false) && it.optString("text").isNotBlank() }
            ?.getString("text")
    } catch (e: JSONException) {
        null
    }

    /** Question found in a full API response, with the reply text attached. Null if unusable. */
    fun parseResponse(body: String): ExtractedQuestion? =
        extractText(body)?.let { text -> parseQuestionJson(text)?.copy(rawText = text) }

    fun parseQuestionJson(raw: String): ExtractedQuestion? {
        val text = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        return try {
            val root = JSONObject(text)
            val q = root.getJSONObject("question")
            val optionsJson = q.optJSONArray("options") ?: return null
            val options = (0 until optionsJson.length()).map { optionsJson.opt(it).toString().trim() }.filter { it.isNotEmpty() }
            val question = q.optString("question").trim()
            if (question.isEmpty() || options.size < 2) return null
            ExtractedQuestion(
                scenario = q.optString("scenario").trim(),
                question = question,
                options = options,
                answer = root.optString("answer").trim(),
            )
        } catch (e: JSONException) {
            null
        }
    }
}

class GeminiImageReader(
    private val client: OkHttpClient,
    private val baseUrl: String,
    private val model: String,
    private val apiKey: String,
) : ImageReader {

    private sealed interface Attempt {
        data class Ok(val question: ExtractedQuestion) : Attempt
        data class Retry(val reason: String, val raw: String? = null) : Attempt
        data class Stop(val reason: String, val raw: String? = null) : Attempt
    }

    override suspend fun read(
        jpeg: ByteArray,
        settings: ImageSettings,
        onAttempt: (attempt: Int, total: Int) -> Unit,
    ): ImageReadResult {
        if (apiKey.isBlank()) return ImageReadResult.Failure("Image API key missing - add IMAGE_API_KEY to secrets.properties")
        val body = ImageReadJson.requestBody(settings.prompt, java.util.Base64.getEncoder().encodeToString(jpeg))
        val total = 1 + settings.retry
        var lastReason = "Unknown error"
        var lastRaw: String? = null
        for (attempt in 1..total) {
            onAttempt(attempt, total)
            when (val result = once(body, settings.timeoutSec)) {
                is Attempt.Ok -> return ImageReadResult.Success(result.question)
                is Attempt.Stop -> return ImageReadResult.Failure(result.reason, result.raw)
                is Attempt.Retry -> { lastReason = result.reason; lastRaw = result.raw }
            }
            if (attempt < total) delay(settings.pauseSec * 1000L)
        }
        return ImageReadResult.Failure(lastReason, lastRaw)
    }

    private suspend fun once(body: String, timeoutSec: Int): Attempt {
        val request = Request.Builder()
            .url("$baseUrl/$model:generateContent")
            .header("x-goog-api-key", apiKey)
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        return try {
            val response = client.send(request, timeoutSec)
            when {
                response.isSuccess ->
                    ImageReadJson.parseResponse(response.body)?.let { Attempt.Ok(it) }
                        ?: Attempt.Retry(
                            "Couldn't find a question in the photo",
                            raw = ImageReadJson.extractText(response.body) ?: response.body.take(4000),
                        )
                response.isPermanentFailure ->
                    Attempt.Stop("HTTP ${response.code}: ${errorSummary(response.body)}", response.body.take(4000))
                else -> Attempt.Retry("HTTP ${response.code}: ${errorSummary(response.body)}", response.body.take(4000))
            }
        } catch (e: IOException) {
            Attempt.Retry(e.describe())
        }
    }
}
