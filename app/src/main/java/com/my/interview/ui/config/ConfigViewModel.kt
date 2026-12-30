package com.my.interview.ui.config

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.my.interview.data.model.CaptureMode
import com.my.interview.data.model.ModelKey
import com.my.interview.data.model.ModelMode
import com.my.interview.data.settings.AppSettings
import com.my.interview.data.settings.DEFAULT_IMAGE_PROMPT
import com.my.interview.data.settings.SettingsStore
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ConfigUiState(
    val loaded: Boolean = false,
    val saved: ConfigDraft? = null,
    val draft: ConfigDraft? = null,
    val saving: Boolean = false,
) {
    val dirty: Boolean get() = draft != saved
    val errors: Map<String, String> get() = draft?.errors().orEmpty()
    val canSave: Boolean get() = loaded && dirty && errors.isEmpty() && !saving
}

class ConfigViewModel(private val store: SettingsStore) : ViewModel() {

    private val _state = MutableStateFlow(ConfigUiState())
    val state: StateFlow<ConfigUiState> = _state.asStateFlow()

    private val _toasts = Channel<String>(Channel.BUFFERED)
    val toasts = _toasts.receiveAsFlow()

    private var savedSettings = AppSettings()

    init {
        viewModelScope.launch {
            savedSettings = store.settings.first()
            val draft = ConfigDraft.from(savedSettings)
            _state.value = ConfigUiState(loaded = true, saved = draft, draft = draft)
        }
    }

    private fun edit(change: (ConfigDraft) -> ConfigDraft) =
        _state.update { s -> s.draft?.let { s.copy(draft = change(it)) } ?: s }

    /** Ticking a box selects that mode; unticking it turns the model off. API and UI never both. */
    fun setMode(key: ModelKey, mode: ModelMode) = edit { it.withMode(key, mode) }

    fun setTimeout(key: ModelKey, text: String) = edit { it.withTimeout(key, text) }

    fun moveModel(from: Int, to: Int) = edit { it.moved(from, to) }

    fun setApiRetry(text: String) = edit { it.copy(apiRetryText = text) }
    fun setWebRetry(text: String) = edit { it.copy(webRetryText = text) }
    fun setCaptureMode(mode: CaptureMode) = edit { it.copy(captureMode = mode) }
    fun setInterval(text: String) = edit { it.copy(intervalText = text) }
    fun setImageRetry(text: String) = edit { it.copy(imageRetryText = text) }
    fun setImageTimeout(text: String) = edit { it.copy(imageTimeoutText = text) }
    fun setImagePause(text: String) = edit { it.copy(imagePauseText = text) }
    fun setImageSize(px: Int) = edit { it.copy(imageSizePx = px) }
    fun setImageQuality(text: String) = edit { it.copy(imageQualityText = text) }
    fun setImagePrompt(text: String) = edit { it.copy(imagePrompt = text) }
    fun resetImagePrompt() = edit { it.copy(imagePrompt = DEFAULT_IMAGE_PROMPT) }

    fun save() {
        val s = _state.value
        val draft = s.draft ?: return
        if (!s.canSave) return
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            val settings = draft.toSettings(savedSettings)
            store.saveConfiguration(settings)
            savedSettings = settings
            val normalized = ConfigDraft.from(settings)
            _state.value = ConfigUiState(loaded = true, saved = normalized, draft = normalized)
            _toasts.send("Configuration saved")
        }
    }
}
