package com.my.interview.data.web

import com.my.interview.AppConfig
import com.my.interview.data.model.ModelKey

/**
 * Where a model's website lives and how to find its parts on the page.
 * Each selector field is a CSS selector list (comma separated, first match wins).
 */
data class WebSpec(
    val url: String,
    val input: String,
    val send: String,
    /** Matches the answer blocks; the last match is read. */
    val answer: String,
    /** Present while the model is still writing (the "stop" button). */
    val busy: String,
)

/** The only place that knows page details. When a site changes its layout, fix the selectors here. */
object WebSpecs {
    fun forModel(key: ModelKey): WebSpec? = when (key) {
        ModelKey.GEMINI -> WebSpec(
            url = AppConfig.GEMINI_WEB_URL,
            input = "rich-textarea .ql-editor, div.ql-editor[contenteditable=true], [contenteditable=true]",
            send = "button.send-button, button[aria-label*=Send]",
            answer = "message-content",
            busy = "button[aria-label*=Stop], button.stop",
        )
        ModelKey.GPT -> WebSpec(
            url = AppConfig.GPT_WEB_URL,
            input = "#prompt-textarea, textarea",
            send = "button[data-testid=send-button], button[aria-label*=Send]",
            answer = "[data-message-role=\"assistant\"] [aria-label=\"ChatGPT said:\"]+*, [data-message-author-role=\"assistant\"], *[data-dil-response]",
            busy = "button[data-testid=stop-button], button[aria-label*=Stop]",
        )
        // Best guess for claude.ai - the first test on the phone may need one round of selector fixes.
        ModelKey.CLAUDE -> WebSpec(
            url = AppConfig.CLAUDE_WEB_URL,
            input = "div[contenteditable=true].ProseMirror, div[contenteditable=true], textarea",
            send = "button[aria-label=\"Send message\"], button[aria-label*=Send]",
            answer = ".font-claude-response, .font-claude-message, [data-testid=assistant-message]",
            busy = "button[aria-label=\"Stop response\"], button[aria-label*=Stop]",
        )
        ModelKey.OTHER -> null
    }
}
