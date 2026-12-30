package com.my.interview.data.web

import com.my.interview.data.model.ModelKey
import com.my.interview.domain.AnswerParser
import com.my.interview.domain.ParsedAnswer

enum class PageState { LOADING, READY, ERROR }

enum class SendStep { NO_INPUT, TYPED, NO_SEND, SENT }

data class WebSample(val text: String, val busy: Boolean)

/** One model's web page, as the runner sees it. The Android implementation is [WebBot]. */
interface WebSession {
    val lastError: String?

    /** Loads the model's start page again (a fresh chat). */
    fun reload()

    /** Waits until the page is no longer loading. Returns [PageState.LOADING] if [timeoutMs] passes first. */
    suspend fun awaitPage(timeoutMs: Long): PageState

    /** Clears the in-page typing state so a new attempt starts clean. */
    suspend fun prepare()

    suspend fun hasInput(): Boolean

    /** One try at typing the text and pressing send. */
    suspend fun sendStep(text: String): SendStep

    suspend fun readAnswer(): WebSample
}

interface WebSessions {
    fun session(key: ModelKey): WebSession?
}

/** Lets the Exam screen reload every web page the moment a photo is taken. */
interface WebPages {
    fun reloadAll()
}

/**
 * Decides when a web reply is finished enough to use. Feed it one sample per poll (about every 250 ms).
 *
 *  - A complete `{"answer": ...}` is accepted at once.
 *  - Plain letters (A, "A, C") wait until the text stops changing and the model is not busy.
 *  - Other text waits for the model to finish. Fallback timers cover pages whose "busy" marker is wrong.
 */
class WebAnswerWatcher {
    private var last = ""
    private var stable = 0

    fun feed(text: String, busy: Boolean): String? {
        val current = text.trim()
        if (current.isEmpty()) {
            last = ""
            stable = 0
            return null
        }
        findJsonAnswer(current)?.let { return it }

        stable = if (current == last) stable + 1 else 0
        last = current
        return when (AnswerParser.parse(current)) {
            is ParsedAnswer.Letters -> if ((stable >= 2 && !busy) || stable >= 6) current else null
            is ParsedAnswer.LongText -> if ((stable >= 3 && !busy) || stable >= 12) current else null
            ParsedAnswer.Empty -> null
        }
    }

    companion object {
        private val jsonAnswer = Regex("""\{[^{}]*"answer"\s*:\s*(?:"[^"]*"|\[[^\]]*]|null)[^{}]*\}""")

        /** The first `{"answer": ...}` object in [text] that actually holds an answer (an echoed empty template does not). */
        fun findJsonAnswer(text: String): String? =
            jsonAnswer.findAll(text).map { it.value }.firstOrNull { AnswerParser.parse(it) != ParsedAnswer.Empty }
    }
}
