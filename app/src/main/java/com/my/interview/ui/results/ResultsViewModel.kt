package com.my.interview.ui.results

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.my.interview.data.db.RecordWithAnswers
import com.my.interview.data.model.ModelKey
import com.my.interview.data.results.ResultsRepository
import com.my.interview.data.results.SyncOutcome
import com.my.interview.data.settings.SettingsStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ResultsUiState(
    val query: String = "",
    val records: List<RecordWithAnswers> = emptyList(),
    /** Model order saved in Configurations; chips follow it. */
    val modelOrder: List<ModelKey> = ModelKey.defaultOrder,
    /** Records that still need to be synced (New or Failed), regardless of the search. */
    val pendingCount: Int = 0,
    val syncing: Boolean = false,
    val loaded: Boolean = false,
)

sealed interface ResultsEvent {
    data class Message(val text: String) : ResultsEvent
    data object Deleted : ResultsEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
class ResultsViewModel(
    private val repository: ResultsRepository,
    settingsStore: SettingsStore,
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val syncing = MutableStateFlow(false)
    private var lastDeleted: RecordWithAnswers? = null

    val state: StateFlow<ResultsUiState> = combine(
        query,
        query.flatMapLatest { repository.observe(it) },
        settingsStore.settings.map { s -> s.models.map { it.key } }.distinctUntilChanged(),
        repository.observePendingCount(),
        syncing,
    ) { q, records, order, pending, isSyncing ->
        ResultsUiState(q, records, order, pending, isSyncing, loaded = true)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ResultsUiState())

    private val _events = Channel<ResultsEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    fun onQueryChange(text: String) {
        query.value = text
    }

    fun delete(row: RecordWithAnswers) {
        viewModelScope.launch {
            lastDeleted = row
            repository.delete(row)
            _events.send(ResultsEvent.Deleted)
        }
    }

    fun undoDelete() {
        val row = lastDeleted ?: return
        lastDeleted = null
        viewModelScope.launch { repository.restore(row) }
    }

    fun sync() {
        if (syncing.value) return
        syncing.value = true
        viewModelScope.launch {
            val message = try {
                when (val outcome = repository.syncPending()) {
                    SyncOutcome.NothingToSync -> "Nothing to sync"
                    is SyncOutcome.Synced -> "Synced ${outcome.count} record${if (outcome.count == 1) "" else "s"}"
                    is SyncOutcome.Failed -> "Sync failed: ${outcome.message}"
                }
            } finally {
                syncing.value = false
            }
            _events.send(ResultsEvent.Message(message))
        }
    }
}
