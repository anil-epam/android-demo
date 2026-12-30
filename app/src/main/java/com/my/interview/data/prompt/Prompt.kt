package com.my.interview.data.prompt

data class Prompt(val id: String, val name: String, val prompt: String) {
    val hasPlaceholder: Boolean get() = prompt.contains(PLACEHOLDER)

    companion object {
        const val PLACEHOLDER = "{{question}}"
    }
}

sealed interface ApiResult<out T> {
    data class Ok<T>(val value: T) : ApiResult<T>

    /** [network] is true when the server could not be reached at all. */
    data class Fail(val message: String, val network: Boolean = false) : ApiResult<Nothing>
}

data class Selection(val id: String?, val reset: Boolean)

/**
 * Decides which prompt is selected after a list was loaded.
 * Nothing selected (fresh install) -> first prompt. Selected prompt missing -> first prompt, [Selection.reset] = true.
 */
fun resolveSelection(prompts: List<Prompt>, currentId: String?): Selection = when {
    prompts.isEmpty() -> Selection(null, reset = false)
    currentId == null -> Selection(prompts.first().id, reset = false)
    prompts.any { it.id == currentId } -> Selection(currentId, reset = false)
    else -> Selection(prompts.first().id, reset = true)
}

/** Local search over name and body, case-insensitive. */
fun filterPrompts(prompts: List<Prompt>, query: String): List<Prompt> {
    val q = query.trim()
    if (q.isEmpty()) return prompts
    return prompts.filter { it.name.contains(q, ignoreCase = true) || it.prompt.contains(q, ignoreCase = true) }
}
