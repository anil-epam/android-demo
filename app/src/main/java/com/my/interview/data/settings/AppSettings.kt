package com.my.interview.data.settings

import com.my.interview.data.model.CaptureMode
import com.my.interview.data.model.ModelKey
import com.my.interview.data.model.ModelMode

object Limits {
    val TIMEOUT_SEC = 5..120
    val RETRY = 0..10
    val AUTO_INTERVAL_SEC = 10..300
    val IMAGE_PAUSE_SEC = 0..10
    val PHOTO_SIZES_PX = listOf(800, 1024, 1280, 1600, 2048, 2560, 3072)
    val JPEG_QUALITY = 50..100
}

data class ModelSetting(
    val key: ModelKey,
    val mode: ModelMode = ModelMode.NONE,
    val timeoutSec: Int = 30,
) {
    fun sanitized(): ModelSetting = copy(
        mode = if (mode == ModelMode.UI && !key.supportsUi) ModelMode.NONE else mode,
        timeoutSec = timeoutSec.coerceIn(Limits.TIMEOUT_SEC),
    )
}

data class ImageSettings(
    val retry: Int = 5,
    val timeoutSec: Int = 30,
    val pauseSec: Int = 1,
    val sizePx: Int = 1280,
    /** JPEG quality in percent, used for the photo that is sent and saved. */
    val jpegQuality: Int = 85,
    /** The instruction sent to the image-read model together with the photo. */
    val prompt: String = DEFAULT_IMAGE_PROMPT,
) {
    fun sanitized(): ImageSettings = copy(
        retry = retry.coerceIn(Limits.RETRY),
        timeoutSec = timeoutSec.coerceIn(Limits.TIMEOUT_SEC),
        pauseSec = pauseSec.coerceIn(Limits.IMAGE_PAUSE_SEC),
        sizePx = Limits.PHOTO_SIZES_PX.minBy { kotlin.math.abs(it - sizePx) },
        jpegQuality = jpegQuality.coerceIn(Limits.JPEG_QUALITY),
        prompt = prompt.trim().ifEmpty { DEFAULT_IMAGE_PROMPT },
    )
}

/** Everything the user saves from the Configurations screen, plus small remembered UI state. */
data class AppSettings(
    /** All four models, in the user's order. */
    val models: List<ModelSetting> = ModelKey.defaultOrder.map { ModelSetting(it) },
    val apiRetry: Int = 2,
    val webRetry: Int = 2,
    val captureMode: CaptureMode = CaptureMode.MANUAL,
    val autoIntervalSec: Int = 25,
    val image: ImageSettings = ImageSettings(),
    val preferExternalCamera: Boolean = true,
    /** Floating capture button position as fractions (0..1) of the Exam screen. */
    val floatingX: Float = 0.85f,
    val floatingY: Float = 0.85f,
) {
    /** Selected models in the saved order. */
    val selectedModels: List<ModelSetting> get() = models.filter { it.mode != ModelMode.NONE }
    val webModels: List<ModelSetting> get() = models.filter { it.mode == ModelMode.UI }

    fun modelSetting(key: ModelKey): ModelSetting = models.first { it.key == key }

    /** Clamps every value into its allowed range and makes sure each model appears exactly once. */
    fun sanitized(): AppSettings {
        val seen = LinkedHashMap<ModelKey, ModelSetting>()
        models.forEach { seen.putIfAbsent(it.key, it.sanitized()) }
        ModelKey.defaultOrder.forEach { seen.putIfAbsent(it, ModelSetting(it)) }
        return copy(
            models = seen.values.toList(),
            apiRetry = apiRetry.coerceIn(Limits.RETRY),
            webRetry = webRetry.coerceIn(Limits.RETRY),
            autoIntervalSec = autoIntervalSec.coerceIn(Limits.AUTO_INTERVAL_SEC),
            image = image.sanitized(),
            floatingX = floatingX.coerceIn(0f, 1f),
            floatingY = floatingY.coerceIn(0f, 1f),
        )
    }
}
