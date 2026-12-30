package com.my.interview.data.model

/** The four models. New models can only be added here, in code. */
enum class ModelKey(val displayName: String, val supportsUi: Boolean) {
    CLAUDE("Claude", supportsUi = true),
    GPT("GPT", supportsUi = true),
    GEMINI("Gemini", supportsUi = true),
    OTHER("Other", supportsUi = false);

    companion object {
        val defaultOrder: List<ModelKey> = entries.toList()
    }
}

/** NONE = model not used. API and UI are mutually exclusive. */
enum class ModelMode { NONE, API, UI }

enum class CaptureMode { MANUAL, AUTO }
