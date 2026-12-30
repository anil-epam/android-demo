package com.my.interview.ui.prompts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.my.interview.data.prompt.ApiResult
import com.my.interview.data.prompt.Prompt
import com.my.interview.data.prompt.PromptRepository
import com.my.interview.data.prompt.filterPrompts
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PromptForm(
    /** null = creating a new prompt. */
    val editing: Prompt?,
    val saving: Boolean = false,
    val error: String? = null,
)

data class PromptsUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val notice: String? = null,
    val prompts: List<Prompt> = emptyList(),
    val selectedId: String? = null,
    /** Row the user tapped. It only becomes the selected prompt when the tick is pressed. */
    val pendingId: String? = null,
    val query: String = "",
    val form: PromptForm? = null,
) {
    val visible: List<Prompt> get() = filterPrompts(prompts, query)
    val canConfirm: Boolean get() = pendingId != null && pendingId != selectedId
}

class PromptsViewModel(private val repository: PromptRepository) : ViewModel() {

    private val _state = MutableStateFlow(PromptsUiState())
    val state: StateFlow<PromptsUiState> = _state.asStateFlow()

    private val _toasts = Channel<String>(Channel.BUFFERED)
    val toasts = _toasts.receiveAsFlow()

    init {
        load()
    }

    fun load() {
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch { applyLoad() }
    }

    private suspend fun applyLoad() {
        when (val result = repository.refresh()) {
            is PromptRepository.LoadResult.Loaded -> {
                val snap = result.snapshot
                if (snap.selectionReset) _toasts.send("Selected prompt no longer exists - using the first prompt")
                _state.update { old ->
                    val keepPending = old.pendingId?.takeIf { id -> snap.prompts.any { it.id == id } }
                    old.copy(
                        loading = false,
                        error = null,
                        notice = snap.notice,
                        prompts = snap.prompts,
                        selectedId = snap.selectedId,
                        pendingId = keepPending ?: snap.selectedId,
                    )
                }
            }
            is PromptRepository.LoadResult.Failed ->
                _state.update { it.copy(loading = false, error = result.message) }
        }
    }

    fun onQueryChange(query: String) = _state.update { it.copy(query = query) }

    fun onRowTap(id: String) = _state.update { it.copy(pendingId = id) }

    fun confirmSelection() {
        val id = _state.value.pendingId ?: return
        viewModelScope.launch {
            repository.select(id)
            _state.update { it.copy(selectedId = id) }
            _toasts.send("Prompt selected")
        }
    }

    fun openCreate() = _state.update { it.copy(form = PromptForm(editing = null)) }

    fun openEdit(prompt: Prompt) = _state.update { it.copy(form = PromptForm(editing = prompt)) }

    fun closeForm() = _state.update { it.copy(form = null) }

    fun submitForm(name: String, text: String) {
        val form = _state.value.form ?: return
        if (form.saving) return
        _state.update { it.copy(form = form.copy(saving = true, error = null)) }
        viewModelScope.launch {
            val editing = form.editing
            val result = if (editing == null) repository.create(name, text)
            else repository.update(editing.id, name, text)
            when (result) {
                is ApiResult.Ok -> {
                    _state.update { it.copy(form = null) }
                    _toasts.send("Prompt saved")
                    applyLoad()
                }
                is ApiResult.Fail ->
                    _state.update { it.copy(form = form.copy(saving = false, error = result.message)) }
            }
        }
    }
}
