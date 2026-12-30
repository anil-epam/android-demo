package com.my.interview.data.web

import com.my.interview.data.settings.ModelSetting
import com.my.interview.domain.ModelOutcome
import com.my.interview.domain.ModelRunner
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Asks a model through its website. One attempt = wait for the page, find the input box, type the question,
 * press send, read the answer, all within the model's timeout. A failed attempt reloads the page and tries again.
 */
class WebModelRunner(
    private val sessions: WebSessions,
    private val pageLoadCapMs: Long = 60_000,
    private val inputWaitMs: Long = 5_000,
) : ModelRunner {

    private sealed interface Attempt {
        data class Ok(val raw: String) : Attempt
        data class Retry(val reason: String) : Attempt
    }

    override suspend fun run(
        model: ModelSetting,
        questionText: String,
        retry: Int,
        onStatus: (String) -> Unit,
    ): ModelOutcome {
        val session = sessions.session(model.key)
            ?: return ModelOutcome.Failed("${model.key.displayName} web page is not loaded - check the model is set to UI mode")

        val total = 1 + retry
        var lastReason = "Unknown error"
        for (attempt in 1..total) {
            if (attempt > 1) {
                onStatus("Retry ${attempt - 1}/$retry")
                session.reload()
            }
            when (val result = attemptOnce(session, questionText, model.timeoutSec, onStatus)) {
                is Attempt.Ok -> return ModelOutcome.Answer(result.raw)
                is Attempt.Retry -> lastReason = result.reason
            }
        }
        return ModelOutcome.Failed(lastReason)
    }

    private suspend fun attemptOnce(
        session: WebSession,
        text: String,
        timeoutSec: Int,
        onStatus: (String) -> Unit,
    ): Attempt {
        // Waiting for the page does not count against the model's timeout.
        onStatus("Loading page")
        when (session.awaitPage(pageLoadCapMs)) {
            PageState.ERROR -> return Attempt.Retry("Page failed to load: ${session.lastError ?: "unknown error"}")
            PageState.LOADING -> return Attempt.Retry("Page did not finish loading")
            PageState.READY -> Unit
        }

        return withTimeoutOrNull(timeoutSec * 1000L) {
            session.prepare()
            if (!waitForInput(session)) {
                return@withTimeoutOrNull Attempt.Retry("Input box not found - is the page signed in?")
            }

            onStatus("Sending")
            var sent = false
            while (!sent) {
                sent = session.sendStep(text) == SendStep.SENT
                if (!sent) delay(SEND_POLL_MS)
            }

            onStatus("Waiting")
            val watcher = WebAnswerWatcher()
            while (true) {
                val sample = session.readAnswer()
                watcher.feed(sample.text, sample.busy)?.let { return@withTimeoutOrNull Attempt.Ok(it) }
                delay(READ_POLL_MS)
            }
            @Suppress("UNREACHABLE_CODE")
            Attempt.Retry("Unreachable")
        } ?: Attempt.Retry("Timed out")
    }

    private suspend fun waitForInput(session: WebSession): Boolean {
        var waited = 0L
        while (true) {
            if (session.hasInput()) return true
            if (waited >= inputWaitMs) return false
            delay(INPUT_POLL_MS)
            waited += INPUT_POLL_MS
        }
    }

    private companion object {
        const val INPUT_POLL_MS = 200L
        const val SEND_POLL_MS = 200L
        const val READ_POLL_MS = 250L
    }
}
