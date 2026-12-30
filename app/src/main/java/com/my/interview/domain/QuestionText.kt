package com.my.interview.domain

import com.my.interview.data.prompt.Prompt

/** The question the image-read API found in the photo, plus its own answer. */
data class ExtractedQuestion(
    val scenario: String,
    val question: String,
    val options: List<String>,
    val answer: String,
    /** The model's reply text as received (content.parts[0].text). Shown when the answer bar is tapped. */
    val rawText: String = "",
) {
    /** Text that replaces `{{question}}`: Scenario line (only when present), Question, then the options. */
    fun block(): String = buildString {
        if (scenario.isNotBlank()) append("Scenario: ").append(scenario.trim()).append('\n')
        append("Question: ").append(question.trim()).append('\n')
        append("Options:")
        options.forEach { append('\n').append(it.trim()) }
    }
}

object QuestionText {
    /** Replaces every `{{question}}`; a prompt without it gets the block appended after a blank line. */
    fun fill(promptText: String, block: String): String =
        if (promptText.contains(Prompt.PLACEHOLDER)) promptText.replace(Prompt.PLACEHOLDER, block)
        else promptText.trimEnd() + "\n\n" + block
}

/** Same-question rule: scenario, question and options must each be at least [THRESHOLD] similar. */
object Similarity {
    const val THRESHOLD = 0.80

    fun normalize(text: String): String =
        text.lowercase().trim().replace(Regex("\\s+"), " ").trim('"', '\'', '“', '”')

    /** 1.0 = identical, 0.0 = nothing in common. Two empty texts are identical. */
    fun ratio(a: String, b: String): Double {
        val x = normalize(a)
        val y = normalize(b)
        if (x == y) return 1.0
        val longest = maxOf(x.length, y.length)
        return 1.0 - editDistance(x, y).toDouble() / longest
    }

    fun isSameQuestion(
        scenarioA: String?, questionA: String, optionsA: List<String>,
        scenarioB: String?, questionB: String, optionsB: List<String>,
    ): Boolean =
        ratio(scenarioA.orEmpty(), scenarioB.orEmpty()) >= THRESHOLD &&
            ratio(questionA, questionB) >= THRESHOLD &&
            ratio(optionsA.joinToString("\n"), optionsB.joinToString("\n")) >= THRESHOLD

    private fun editDistance(a: String, b: String): Int {
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + cost)
            }
            val swap = previous; previous = current; current = swap
        }
        return previous[b.length]
    }
}

/** A rectangle inside a photo, in pixels. */
data class CropBox(val left: Int, val top: Int, val width: Int, val height: Int)

object PhotoNaming {
    /** The centre part of a photo that is visible when it is zoomed in by [zoom] (1 = the whole photo). */
    fun centerCrop(width: Int, height: Int, zoom: Float): CropBox {
        if (zoom <= 1.01f) return CropBox(0, 0, width, height)
        val w = maxOf(1, Math.round(width / zoom))
        val h = maxOf(1, Math.round(height / zoom))
        return CropBox((width - w) / 2, (height - h) / 2, w, h)
    }

    private val unsafe = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")

    /** Folder name for a prompt: unsafe characters become `_`, at most 60 characters, never empty. */
    fun folderName(promptName: String): String =
        promptName.replace(unsafe, "_").trim().trim('.').take(60).trim().ifEmpty { "prompt" }

    /** Longest side after resizing; photos smaller than [maxSide] are never enlarged. */
    fun scaledSize(width: Int, height: Int, maxSide: Int): Pair<Int, Int> {
        val longest = maxOf(width, height)
        if (longest <= maxSide || longest == 0) return width to height
        val scale = maxSide.toDouble() / longest
        return maxOf(1, Math.round(width * scale).toInt()) to maxOf(1, Math.round(height * scale).toInt())
    }
}
