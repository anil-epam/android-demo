package com.my.interview.data.model

import com.my.interview.AppConfig
import com.my.interview.data.net.describe
import com.my.interview.data.net.errorSummary
import com.my.interview.data.net.send
import com.my.interview.data.settings.ModelSetting
import com.my.interview.domain.ModelOutcome
import com.my.interview.domain.ModelRunner
import kotlinx.coroutines.delay
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

/** Endpoint settings of one provider. For Gemini [url] is the base ending in `/models`. */
data class ProviderConfig(
    val url: String,
    val apiKey: String,
    val model: String,
    val apiVersion: String = "",
)

object ProviderConfigs {
    fun fromAppConfig(): Map<ModelKey, ProviderConfig> = mapOf(
        ModelKey.GEMINI to ProviderConfig(AppConfig.IMAGE_API_BASE, AppConfig.GEMINI_API_KEY, AppConfig.GEMINI_MODEL),
        ModelKey.GPT to ProviderConfig(AppConfig.GPT_API_URL, AppConfig.GPT_API_KEY, AppConfig.GPT_MODEL),
        ModelKey.CLAUDE to ProviderConfig(
            AppConfig.CLAUDE_API_URL, AppConfig.CLAUDE_API_KEY, AppConfig.CLAUDE_MODEL, AppConfig.CLAUDE_API_VERSION,
        ),
        ModelKey.OTHER to ProviderConfig(AppConfig.OTHER_API_URL, AppConfig.OTHER_API_KEY, AppConfig.OTHER_MODEL),
    )
}

data class ApiCall(val url: String, val headers: Map<String, String>, val body: String)

/** Request shapes and reply extraction for each provider. Pure, so it can be tested without a network. */
object ApiProviders {
    private const val MAX_TOKENS = 1024

    /** Null when the call can be made, otherwise what is missing. */
    fun missingConfig(key: ModelKey, config: ProviderConfig?): String? = when {
        config == null || config.url.isBlank() -> "${key.displayName} API URL missing - set it in secrets.properties"
        config.apiKey.isBlank() -> "${key.displayName} API key missing - add it to secrets.properties"
        config.model.isBlank() -> "${key.displayName} model name missing - set it in secrets.properties"
        else -> null
    }

    fun build(key: ModelKey, config: ProviderConfig, text: String): ApiCall = when (key) {
        ModelKey.GEMINI -> ApiCall(
            url = "${config.url}/${config.model}:generateContent",
            headers = mapOf("x-goog-api-key" to config.apiKey),
            body = JSONObject().put(
                "contents",
                JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", text)))),
            ).toString(),
        )
        ModelKey.CLAUDE -> ApiCall(
            url = config.url,
            headers = buildMap {
                put("x-api-key", config.apiKey)
                put("anthropic-version", config.apiVersion.ifBlank { "2023-06-01" })
            },
            body = JSONObject()
                .put("model", config.model)
                .put("max_tokens", MAX_TOKENS)
                .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", text)))
                .toString(),
        )
        ModelKey.GPT, ModelKey.OTHER -> ApiCall(
            url = config.url,
            headers = mapOf("Authorization" to "Bearer ${config.apiKey}"),
            body = JSONObject()
                .put("model", config.model)
                .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", text)))
                .toString(),
        )
    }

    /** The reply text of a successful response, or null when there is none. */
    fun extractReply(key: ModelKey, body: String): String? = try {
        val root = JSONObject(body)
        when (key) {
            ModelKey.GEMINI -> {
                val parts = root.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
                (0 until parts.length()).map { parts.getJSONObject(it) }
                    .filter { !it.optBoolean("thought", false) }
                    .joinToString("") { it.optString("text") }
            }
            ModelKey.CLAUDE -> {
                val blocks = root.getJSONArray("content")
                (0 until blocks.length()).map { blocks.getJSONObject(it) }
                    .filter { it.optString("type") == "text" }
                    .joinToString("") { it.optString("text") }
            }
            ModelKey.GPT, ModelKey.OTHER ->
                root.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content")
        }.trim().ifEmpty { null }
    } catch (e: JSONException) {
        null
    }
}

/** Calls the model's HTTP API with the model's timeout per attempt and the API retry count. */
class ApiModelRunner(
    private val client: OkHttpClient,
    private val configs: Map<ModelKey, ProviderConfig>,
    private val retryPauseMs: Long = 1000,
) : ModelRunner {

    private sealed interface Attempt {
        data class Ok(val reply: String) : Attempt
        data class Retry(val reason: String) : Attempt
        data class Stop(val reason: String) : Attempt
    }

    override suspend fun run(
        model: ModelSetting,
        questionText: String,
        retry: Int,
        onStatus: (String) -> Unit,
    ): ModelOutcome {
        val config = configs[model.key]
        ApiProviders.missingConfig(model.key, config)?.let { return ModelOutcome.Failed(it) }
        val call = ApiProviders.build(model.key, config!!, questionText)

        val total = 1 + retry
        var lastReason = "Unknown error"
        for (attempt in 1..total) {
            onStatus(if (attempt == 1) "Sending" else "Retry ${attempt - 1}/$retry")
            when (val result = once(model, call)) {
                is Attempt.Ok -> return ModelOutcome.Answer(result.reply)
                is Attempt.Stop -> return ModelOutcome.Failed(result.reason)
                is Attempt.Retry -> lastReason = result.reason
            }
            if (attempt < total) delay(retryPauseMs)
        }
        return ModelOutcome.Failed(lastReason)
    }

    private suspend fun once(model: ModelSetting, call: ApiCall): Attempt {
        val request = Request.Builder().url(call.url).apply {
            call.headers.forEach { (name, value) -> header(name, value) }
        }.post(call.body.toRequestBody("application/json".toMediaType())).build()
        return try {
            val response = client.send(request, model.timeoutSec)
            when {
                response.isSuccess ->
                    ApiProviders.extractReply(model.key, response.body)?.let { Attempt.Ok(it) }
                        ?: Attempt.Retry("Empty reply")
                response.isPermanentFailure -> Attempt.Stop("HTTP ${response.code}: ${errorSummary(response.body)}")
                else -> Attempt.Retry("HTTP ${response.code}: ${errorSummary(response.body)}")
            }
        } catch (e: IOException) {
            Attempt.Retry(e.describe())
        }
    }
}

/** Sends each model to the runner of its mode. */
class ModeRouter(private val api: ModelRunner, private val web: ModelRunner) : ModelRunner {
    override suspend fun run(model: ModelSetting, questionText: String, retry: Int, onStatus: (String) -> Unit) =
        if (model.mode == ModelMode.UI) web.run(model, questionText, retry, onStatus)
        else api.run(model, questionText, retry, onStatus)
}
