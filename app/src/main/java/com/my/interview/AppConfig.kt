package com.my.interview

/** Keys, URLs and model names. Values come from secrets.properties at build time. */
object AppConfig {
    const val PROMPT_API_URL = BuildConfig.PROMPT_API_URL
    const val PROMPT_API_KEY = BuildConfig.PROMPT_API_KEY

    const val IMAGE_API_BASE = BuildConfig.IMAGE_API_BASE
    const val IMAGE_MODEL = BuildConfig.IMAGE_MODEL
    const val IMAGE_API_KEY = BuildConfig.IMAGE_API_KEY

    /** Gemini text calls reuse the image key unless a separate key is set. */
    val GEMINI_API_KEY: String get() = BuildConfig.GEMINI_API_KEY.ifBlank { BuildConfig.IMAGE_API_KEY }
    const val GEMINI_MODEL = BuildConfig.GEMINI_MODEL
    const val GEMINI_WEB_URL = BuildConfig.GEMINI_WEB_URL

    const val GPT_API_URL = BuildConfig.GPT_API_URL
    const val GPT_API_KEY = BuildConfig.GPT_API_KEY
    const val GPT_MODEL = BuildConfig.GPT_MODEL
    const val GPT_WEB_URL = BuildConfig.GPT_WEB_URL

    const val CLAUDE_API_URL = BuildConfig.CLAUDE_API_URL
    const val CLAUDE_API_KEY = BuildConfig.CLAUDE_API_KEY
    const val CLAUDE_API_VERSION = BuildConfig.CLAUDE_API_VERSION
    const val CLAUDE_MODEL = BuildConfig.CLAUDE_MODEL
    const val CLAUDE_WEB_URL = BuildConfig.CLAUDE_WEB_URL

    const val OTHER_API_URL = BuildConfig.OTHER_API_URL
    const val OTHER_API_KEY = BuildConfig.OTHER_API_KEY
    const val OTHER_MODEL = BuildConfig.OTHER_MODEL

    const val SYNC_URL = BuildConfig.SYNC_URL
    const val SYNC_API_KEY = BuildConfig.SYNC_API_KEY
}
