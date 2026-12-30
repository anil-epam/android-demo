package com.my.interview.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.my.interview.data.model.CaptureMode
import com.my.interview.data.model.ModelKey
import com.my.interview.data.model.ModelMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

internal object Keys {
    val modelOrder = stringPreferencesKey("modelOrder")
    fun modelMode(key: ModelKey) = stringPreferencesKey("model.${key.name}.mode")
    fun modelTimeout(key: ModelKey) = intPreferencesKey("model.${key.name}.timeoutSec")
    val apiRetry = intPreferencesKey("apiRetry")
    val webRetry = intPreferencesKey("webRetry")
    val captureMode = stringPreferencesKey("captureMode")
    val autoIntervalSec = intPreferencesKey("autoIntervalSec")
    val imageRetry = intPreferencesKey("image.retry")
    val imageTimeout = intPreferencesKey("image.timeoutSec")
    val imagePause = intPreferencesKey("image.pauseSec")
    val imageSize = intPreferencesKey("image.sizePx")
    val imageQuality = intPreferencesKey("image.jpegQuality")
    val imagePrompt = stringPreferencesKey("image.prompt")
    val preferExternalCamera = booleanPreferencesKey("camera.preferExternal")
    val floatingX = floatPreferencesKey("floatingButton.x")
    val floatingY = floatPreferencesKey("floatingButton.y")
    val selectedPromptId = stringPreferencesKey("selectedPromptId")
    val promptCacheJson = stringPreferencesKey("promptCacheJson")
}

/** Parses the saved model order. Unknown names are dropped, missing models are appended. */
internal fun parseModelOrder(raw: String?): List<ModelKey> {
    val parsed = raw.orEmpty().split(',')
        .mapNotNull { name -> ModelKey.entries.firstOrNull { it.name == name.trim() } }
        .distinct()
    return parsed + ModelKey.defaultOrder.filter { it !in parsed }
}

internal fun Preferences.toAppSettings(): AppSettings {
    val defaults = AppSettings()
    val order = parseModelOrder(this[Keys.modelOrder])
    val models = order.map { key ->
        ModelSetting(
            key = key,
            mode = this[Keys.modelMode(key)]
                ?.let { name -> ModelMode.entries.firstOrNull { it.name == name } }
                ?: ModelMode.NONE,
            timeoutSec = this[Keys.modelTimeout(key)] ?: 30,
        )
    }
    return AppSettings(
        models = models,
        apiRetry = this[Keys.apiRetry] ?: defaults.apiRetry,
        webRetry = this[Keys.webRetry] ?: defaults.webRetry,
        captureMode = this[Keys.captureMode]
            ?.let { name -> CaptureMode.entries.firstOrNull { it.name == name } }
            ?: defaults.captureMode,
        autoIntervalSec = this[Keys.autoIntervalSec] ?: defaults.autoIntervalSec,
        image = ImageSettings(
            retry = this[Keys.imageRetry] ?: defaults.image.retry,
            timeoutSec = this[Keys.imageTimeout] ?: defaults.image.timeoutSec,
            pauseSec = this[Keys.imagePause] ?: defaults.image.pauseSec,
            sizePx = this[Keys.imageSize] ?: defaults.image.sizePx,
            jpegQuality = this[Keys.imageQuality] ?: defaults.image.jpegQuality,
            prompt = this[Keys.imagePrompt] ?: defaults.image.prompt,
        ),
        preferExternalCamera = this[Keys.preferExternalCamera] ?: defaults.preferExternalCamera,
        floatingX = this[Keys.floatingX] ?: defaults.floatingX,
        floatingY = this[Keys.floatingY] ?: defaults.floatingY,
    ).sanitized()
}

/** Writes the Configurations-screen values (not the camera switch or button position). */
internal fun MutablePreferences.writeConfiguration(settings: AppSettings) {
    val s = settings.sanitized()
    this[Keys.modelOrder] = s.models.joinToString(",") { it.key.name }
    s.models.forEach {
        this[Keys.modelMode(it.key)] = it.mode.name
        this[Keys.modelTimeout(it.key)] = it.timeoutSec
    }
    this[Keys.apiRetry] = s.apiRetry
    this[Keys.webRetry] = s.webRetry
    this[Keys.captureMode] = s.captureMode.name
    this[Keys.autoIntervalSec] = s.autoIntervalSec
    this[Keys.imageRetry] = s.image.retry
    this[Keys.imageTimeout] = s.image.timeoutSec
    this[Keys.imagePause] = s.image.pauseSec
    this[Keys.imageSize] = s.image.sizePx
    this[Keys.imageQuality] = s.image.jpegQuality
    this[Keys.imagePrompt] = s.image.prompt
}

class SettingsStore(context: Context) {
    private val store = context.applicationContext.dataStore

    val settings: Flow<AppSettings> = store.data.map { it.toAppSettings() }
    val selectedPromptId: Flow<String?> = store.data.map { it[Keys.selectedPromptId] }
    val promptCacheJson: Flow<String?> = store.data.map { it[Keys.promptCacheJson] }

    /** Called only by the Save button in Configurations. */
    suspend fun saveConfiguration(settings: AppSettings) {
        store.edit { it.writeConfiguration(settings) }
    }

    suspend fun setPreferExternalCamera(value: Boolean) {
        store.edit { it[Keys.preferExternalCamera] = value }
    }

    suspend fun setFloatingPosition(x: Float, y: Float) {
        store.edit {
            it[Keys.floatingX] = x.coerceIn(0f, 1f)
            it[Keys.floatingY] = y.coerceIn(0f, 1f)
        }
    }

    suspend fun setSelectedPromptId(id: String) {
        store.edit { it[Keys.selectedPromptId] = id }
    }

    suspend fun setPromptCacheJson(json: String) {
        store.edit { it[Keys.promptCacheJson] = json }
    }
}
