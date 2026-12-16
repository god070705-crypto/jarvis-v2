package com.jarvis.live

object Config {
    const val PREFS = "jarvis_prefs"
    const val KEY_API = "api_key"          // API Key Box (multi-line)
    const val KEY_MODELS = "models"        // Model Box (multi-line)
    const val KEY_GAIN = "gain_percent"
    const val KEY_FLOAT = "float_enabled"
    const val KEY_FX = "float_x"
    const val KEY_FY = "float_y"
    const val KEY_OVERLAY_ASKED = "overlay_asked"

    const val DEFAULT_MODELS = "gemini-3.1-flash-live-preview"
    const val IN_RATE = 16000
    const val OUT_RATE = 24000
    const val VOICE = "Orus"
    const val ENABLE_GOOGLE_SEARCH = true
    const val WS_URL =
        "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key="
}
