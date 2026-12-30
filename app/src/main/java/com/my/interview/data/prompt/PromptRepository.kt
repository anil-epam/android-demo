package com.my.interview.data.prompt

import com.my.interview.data.settings.SettingsStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class PromptRepository(
    private val api: PromptApi,
    private val store: SettingsStore,
) {
    private val mutex = Mutex()

    data class Snapshot(
        val prompts: List<Prompt>,
        val selectedId: String?,
        /** Set when the list could not be refreshed and the saved copy is shown. */
        val notice: String? = null,
        /** True when the selected prompt vanished from the server and the first one was chosen. */
        val selectionReset: Boolean = false,
    )

    sealed interface LoadResult {
        data class Loaded(val snapshot: Snapshot) : LoadResult
        data class Failed(val message: String) : LoadResult
    }

    /** Loads the list from the server. Falls back to the saved copy when that fails. */
    suspend fun refresh(): LoadResult = mutex.withLock {
        when (val result = api.list()) {
            is ApiResult.Ok -> {
                store.setPromptCacheJson(PromptJson.encodeCache(result.value))
                LoadResult.Loaded(reconcile(result.value, notice = null))
            }
            is ApiResult.Fail -> {
                val cached = PromptJson.decodeCache(store.promptCacheJson.first())
                if (cached.isEmpty()) {
                    LoadResult.Failed(result.message)
                } else {
                    val notice = if (result.network) "Offline - showing saved list"
                    else "Couldn't refresh (${result.message}) - showing saved list"
                    LoadResult.Loaded(reconcile(cached, notice))
                }
            }
        }
    }

    suspend fun select(id: String) = store.setSelectedPromptId(id)

    /** The selected prompt from the saved copy, or null when nothing has been loaded yet. */
    suspend fun currentPrompt(): Prompt? {
        val id = store.selectedPromptId.first() ?: return null
        return PromptJson.decodeCache(store.promptCacheJson.first()).firstOrNull { it.id == id }
    }

    suspend fun create(name: String, prompt: String): ApiResult<Prompt> = api.create(name.trim(), prompt)

    suspend fun update(id: String, name: String, prompt: String): ApiResult<Prompt> =
        api.update(id, name.trim(), prompt)

    private suspend fun reconcile(prompts: List<Prompt>, notice: String?): Snapshot {
        val current = store.selectedPromptId.first()
        val selection = resolveSelection(prompts, current)
        if (selection.id != null && selection.id != current) store.setSelectedPromptId(selection.id)
        return Snapshot(prompts, selection.id ?: current, notice, selection.reset)
    }
}
