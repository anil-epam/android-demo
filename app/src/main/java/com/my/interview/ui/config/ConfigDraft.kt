package com.my.interview.ui.config

import com.my.interview.data.model.CaptureMode
import com.my.interview.data.model.ModelKey
import com.my.interview.data.model.ModelMode
import com.my.interview.data.settings.AppSettings
import com.my.interview.data.settings.ImageSettings
import com.my.interview.data.settings.Limits
import com.my.interview.data.settings.ModelSetting

/** Field ids used for validation messages. */
object Field {
    fun timeout(key: ModelKey) = "timeout.${key.name}"
    const val API_RETRY = "apiRetry"
    const val WEB_RETRY = "webRetry"
    const val INTERVAL = "interval"
    const val IMAGE_RETRY = "image.retry"
    const val IMAGE_TIMEOUT = "image.timeout"
    const val IMAGE_PAUSE = "image.pause"
    const val IMAGE_QUALITY = "image.quality"
    const val IMAGE_PROMPT = "image.prompt"
}

data class ModelDraft(val key: ModelKey, val mode: ModelMode, val timeoutText: String)

/**
 * What the Configurations screen is editing. Numbers are kept as text so the user can type freely;
 * nothing reaches storage until Save.
 */
data class ConfigDraft(
    val models: List<ModelDraft>,
    val apiRetryText: String,
    val webRetryText: String,
    val captureMode: CaptureMode,
    val intervalText: String,
    val imageRetryText: String,
    val imageTimeoutText: String,
    val imagePauseText: String,
    val imageSizePx: Int,
    val imageQualityText: String,
    val imagePrompt: String,
) {
    /** Field id -> message, for every invalid field. */
    fun errors(): Map<String, String> = buildMap {
        models.forEach { m -> check(m.timeoutText, Limits.TIMEOUT_SEC)?.let { put(Field.timeout(m.key), it) } }
        check(apiRetryText, Limits.RETRY)?.let { put(Field.API_RETRY, it) }
        check(webRetryText, Limits.RETRY)?.let { put(Field.WEB_RETRY, it) }
        if (captureMode == CaptureMode.AUTO) {
            check(intervalText, Limits.AUTO_INTERVAL_SEC)?.let { put(Field.INTERVAL, it) }
        }
        check(imageRetryText, Limits.RETRY)?.let { put(Field.IMAGE_RETRY, it) }
        check(imageTimeoutText, Limits.TIMEOUT_SEC)?.let { put(Field.IMAGE_TIMEOUT, it) }
        check(imagePauseText, Limits.IMAGE_PAUSE_SEC)?.let { put(Field.IMAGE_PAUSE, it) }
        check(imageQualityText, Limits.JPEG_QUALITY)?.let { put(Field.IMAGE_QUALITY, it) }
        if (imagePrompt.isBlank()) put(Field.IMAGE_PROMPT, "The prompt can't be empty")
    }

    val isValid: Boolean get() = errors().isEmpty()

    fun withMode(key: ModelKey, mode: ModelMode) =
        copy(models = models.map { if (it.key == key) it.copy(mode = mode) else it })

    fun withTimeout(key: ModelKey, text: String) =
        copy(models = models.map { if (it.key == key) it.copy(timeoutText = text) else it })

    fun moved(from: Int, to: Int): ConfigDraft {
        if (from !in models.indices || to !in models.indices) return this
        return copy(models = models.toMutableList().apply { add(to, removeAt(from)) })
    }

    /** Applies the draft on top of [base]. A field that is empty or out of range keeps its saved value. */
    fun toSettings(base: AppSettings): AppSettings = base.copy(
        models = models.map { m ->
            ModelSetting(m.key, m.mode, parsed(m.timeoutText, Limits.TIMEOUT_SEC, base.modelSetting(m.key).timeoutSec))
        },
        apiRetry = parsed(apiRetryText, Limits.RETRY, base.apiRetry),
        webRetry = parsed(webRetryText, Limits.RETRY, base.webRetry),
        captureMode = captureMode,
        autoIntervalSec = parsed(intervalText, Limits.AUTO_INTERVAL_SEC, base.autoIntervalSec),
        image = ImageSettings(
            retry = parsed(imageRetryText, Limits.RETRY, base.image.retry),
            timeoutSec = parsed(imageTimeoutText, Limits.TIMEOUT_SEC, base.image.timeoutSec),
            pauseSec = parsed(imagePauseText, Limits.IMAGE_PAUSE_SEC, base.image.pauseSec),
            sizePx = imageSizePx,
            jpegQuality = parsed(imageQualityText, Limits.JPEG_QUALITY, base.image.jpegQuality),
            prompt = imagePrompt.ifBlank { base.image.prompt },
        ),
    ).sanitized()

    companion object {
        fun from(s: AppSettings) = ConfigDraft(
            models = s.models.map { ModelDraft(it.key, it.mode, it.timeoutSec.toString()) },
            apiRetryText = s.apiRetry.toString(),
            webRetryText = s.webRetry.toString(),
            captureMode = s.captureMode,
            intervalText = s.autoIntervalSec.toString(),
            imageRetryText = s.image.retry.toString(),
            imageTimeoutText = s.image.timeoutSec.toString(),
            imagePauseText = s.image.pauseSec.toString(),
            imageSizePx = s.image.sizePx,
            imageQualityText = s.image.jpegQuality.toString(),
            imagePrompt = s.image.prompt,
        )

        private fun parsed(text: String, range: IntRange, fallback: Int): Int =
            text.toIntOrNull()?.takeIf { it in range } ?: fallback

        private fun check(text: String, range: IntRange): String? {
            if (text.isBlank()) return "Required"
            val value = text.toIntOrNull() ?: return "Numbers only"
            return if (value in range) null else "${range.first}-${range.last}"
        }
    }
}
