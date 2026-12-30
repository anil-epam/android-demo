package com.my.interview.data.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Runs the call without blocking a thread. Cancelling the coroutine cancels the HTTP call. */
suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) {
            cont.resume(response) { _, value, _ -> value.close() }
        }

        override fun onFailure(call: Call, e: IOException) {
            if (!cont.isCancelled) cont.resumeWithException(e)
        }
    })
}

data class HttpResult(val code: Int, val body: String) {
    val isSuccess: Boolean get() = code in 200..299

    /** 4xx other than 408/429 will not get better by trying again (wrong key, bad request). */
    val isPermanentFailure: Boolean get() = code in 400..499 && code != 408 && code != 429
}

/** One request with its own total time limit. Throws IOException on network failure or timeout. */
suspend fun OkHttpClient.send(request: Request, timeoutSec: Int): HttpResult {
    val call = newBuilder().callTimeout(timeoutSec.toLong(), TimeUnit.SECONDS).build().newCall(request)
    return call.await().use { response ->
        val text = withContext(Dispatchers.IO) { response.body.string() }
        HttpResult(response.code, text)
    }
}

fun IOException.describe(): String =
    if (this is InterruptedIOException || message?.contains("timeout", ignoreCase = true) == true) "Timed out"
    else "Network error: ${message ?: javaClass.simpleName}"

/** Best effort: the `error.message` Google/OpenAI/Anthropic put in error bodies, else the start of the body. */
fun errorSummary(body: String): String {
    val message = runCatching {
        val error = JSONObject(body).opt("error")
        when (error) {
            is JSONObject -> error.optString("message")
            is String -> error
            else -> ""
        }
    }.getOrDefault("")
    return message.ifBlank { body.trim().take(200) }.ifBlank { "no details" }
}
