package com.my.interview.domain

import org.json.JSONArray
import org.json.JSONObject

sealed interface ParsedAnswer {
    /** One or more answer letters A-E. Only the first two get a colour. */
    data class Letters(val letters: List<Char>) : ParsedAnswer {
        val label: String get() = letters.joinToString(",")
    }

    data class LongText(val text: String) : ParsedAnswer

    data object Empty : ParsedAnswer
}

/** Turns a model reply (or the image-read answer) into letters or text. Never guesses a letter from a sentence. */
object AnswerParser {
    private val separators = Regex("\\s*(?:,|&|\\bAND\\b)\\s*")
    private const val STRIP = "\"'.()[]"

    fun parse(raw: String?): ParsedAnswer {
        var text = stripFence(raw.orEmpty().trim())
        if (text.isEmpty()) return ParsedAnswer.Empty

        if (text.startsWith("{")) {
            val json = runCatching { JSONObject(text) }.getOrNull()
            if (json != null) {
                if (!json.has("answer")) return ParsedAnswer.LongText(text)
                text = when (val value = json.opt("answer")) {
                    is JSONArray -> (0 until value.length()).joinToString(",") { value.opt(it).toString() }
                    null, JSONObject.NULL -> ""
                    else -> value.toString()
                }.trim()
                if (text.isEmpty()) return ParsedAnswer.Empty
            }
        }

        val tokens = text.uppercase()
            .split(separators)
            .map { token -> token.trim { it in STRIP || it.isWhitespace() } }
        if (tokens.isNotEmpty() && tokens.all { it.length == 1 && it[0] in 'A'..'E' }) {
            return ParsedAnswer.Letters(tokens.map { it[0] }.distinct())
        }
        return ParsedAnswer.LongText(text)
    }

    /** What is stored in the database for this answer. */
    fun storedText(answer: ParsedAnswer): String? = when (answer) {
        is ParsedAnswer.Letters -> answer.label
        is ParsedAnswer.LongText -> answer.text
        ParsedAnswer.Empty -> null
    }

    private fun stripFence(text: String): String {
        if (!text.startsWith("```")) return text
        return text.removePrefix("```").substringAfter('\n', "").removeSuffix("```").trim()
    }
}
