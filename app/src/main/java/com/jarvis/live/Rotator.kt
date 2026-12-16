package com.jarvis.live

import java.util.concurrent.ConcurrentHashMap

/** One (company, key, model) combination. */
data class Combo(val provider: String, val key: String, val model: String, val baseUrl: String) {
    val isGemini get() = provider == "gemini"
    val id get() = "$provider/$model/${key.hashCode()}"
    val label get() = "$provider/$model"
}

/**
 * Model Box + API Key Box -> list of combinations.
 *
 * Key line formats (one per line, '#' at start = disabled, not deleted):
 *   AIza... / AQ....          -> Gemini (auto)
 *   sk-...                    -> OpenAI;  sk-ant-... -> Anthropic;  sk-or-... -> OpenRouter
 *   gsk_...                   -> Groq;    xai-...    -> xAI
 *   name|KEY                  -> name = openai/groq/openrouter/xai/deepseek/mistral/together/anthropic
 *   https://host/v1|KEY       -> any OpenAI-compatible company
 *
 * Model line formats:
 *   gemini-... / gemma-... / models/...   -> used with Gemini keys
 *   anything-else                         -> used with every non-Gemini key
 *   provider:model                        -> pinned to that company only
 */
class Rotator(modelsText: String, keysText: String) {
    private data class K(val provider: String, val key: String, val base: String)
    private data class M(val pinned: String?, val name: String)

    private val combos: List<Combo>
    private var cursor = -1

    init {
        val keys = keysText.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.map(::parseKey)
        val models = modelsText.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.map(::parseModel)
        val out = ArrayList<Combo>()
        for (m in models) for (k in keys) {
            val ok = when {
                m.pinned != null -> m.pinned == k.provider
                geminiLike(m.name) -> k.provider == "gemini"
                else -> k.provider != "gemini"
            }
            if (ok) out.add(Combo(k.provider, k.key, m.name, k.base))
        }
        combos = out
    }

    fun isEmpty() = combos.isEmpty()
    val size get() = combos.size

    /** Next combination that is not cooling down; null when all are exhausted. */
    fun next(): Combo? {
        if (combos.isEmpty()) return null
        val now = System.currentTimeMillis()
        for (step in 1..combos.size) {
            val i = (cursor + step).mod(combos.size)
            val c = combos[i]
            if ((cooldown[c.id] ?: 0L) <= now) { cursor = i; return c }
        }
        return null
    }

    fun fail(c: Combo) { cooldown[c.id] = System.currentTimeMillis() + COOLDOWN_MS }
    fun ok(c: Combo) { cooldown.remove(c.id) }

    companion object {
        private const val COOLDOWN_MS = 5 * 60 * 1000L
        private val cooldown = ConcurrentHashMap<String, Long>()
        private val known = setOf("gemini", "openai", "groq", "openrouter", "xai", "deepseek", "mistral", "together", "anthropic", "custom")
        private val bases = mapOf(
            "openai" to "https://api.openai.com/v1",
            "groq" to "https://api.groq.com/openai/v1",
            "openrouter" to "https://openrouter.ai/api/v1",
            "xai" to "https://api.x.ai/v1",
            "deepseek" to "https://api.deepseek.com/v1",
            "mistral" to "https://api.mistral.ai/v1",
            "together" to "https://api.together.xyz/v1",
            "anthropic" to "https://api.anthropic.com/v1"
        )

        fun geminiLike(m: String) = m.startsWith("gemini", true) || m.startsWith("gemma", true) || m.startsWith("models/", true)

        private fun detect(key: String) = when {
            key.startsWith("AIza") || key.startsWith("AQ.") -> "gemini"
            key.startsWith("sk-ant-") -> "anthropic"
            key.startsWith("sk-or-") -> "openrouter"
            key.startsWith("gsk_") -> "groq"
            key.startsWith("xai-") -> "xai"
            else -> "openai"
        }

        private fun parseKey(line: String): K {
            val i = line.indexOf('|')
            if (i > 0) {
                val left = line.substring(0, i).trim(); val key = line.substring(i + 1).trim()
                if (left.startsWith("http", true)) return K("custom", key, left)
                val p = left.lowercase()
                return K(p, key, bases[p] ?: "")
            }
            val p = detect(line)
            return K(p, line, bases[p] ?: "")
        }

        private fun parseModel(line: String): M {
            val i = line.indexOf(':')
            if (i > 0) {
                val p = line.substring(0, i).lowercase()
                if (p in known) return M(p, line.substring(i + 1).trim())
            }
            return M(null, line)
        }
    }
}
