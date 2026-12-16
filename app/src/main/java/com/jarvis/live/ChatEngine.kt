package com.jarvis.live

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Voice loop for companies that have no Gemini-Live-style streaming API
 * (OpenAI, Groq, OpenRouter, xAI, DeepSeek, Mistral, Together, Anthropic, custom...):
 * phone speech-to-text -> OpenAI-compatible /chat/completions (with tools) -> phone text-to-speech.
 */
class ChatEngine(private val ctx: Context, private val c: Combo, private val s: JarvisSession, private val firstText: String?) {
    private class Rotate : Exception()

    private val main = Handler(Looper.getMainLooper())
    private val http = OkHttpClient.Builder().callTimeout(60, TimeUnit.SECONDS).build()
    private val exec = Executors.newSingleThreadExecutor()
    private val history = ArrayList<JSONObject>()
    private var sr: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    @Volatile private var stopped = false
    private var g = 0

    fun start(gen: Int) {
        g = gen
        main.post {
            if (stopped) return@post
            if (c.baseUrl.isBlank() || !SpeechRecognizer.isRecognitionAvailable(ctx)) { s.chatFailed(g, null); return@post }
            tts = TextToSpeech(ctx) { status ->
                main.post {
                    if (stopped) return@post
                    if (status != TextToSpeech.SUCCESS) { s.chatFailed(g, null); return@post }
                    val t = tts ?: return@post
                    val r = t.setLanguage(Locale("hi", "IN"))
                    if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) t.setLanguage(Locale.getDefault())
                    t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(id: String?) {}
                        override fun onDone(id: String?) { listen() }
                        @Deprecated("Deprecated in Java")
                        override fun onError(id: String?) { listen() }
                    })
                    s.chatReady(g)
                    if (firstText != null) ask(firstText) else listen()
                }
            }
        }
    }

    fun stop() {
        stopped = true
        main.post {
            try { sr?.destroy() } catch (_: Exception) {}
            try { tts?.stop(); tts?.shutdown() } catch (_: Exception) {}
            sr = null; tts = null
        }
        exec.shutdownNow()
    }

    private fun listen(delay: Long = 0) {
        main.postDelayed({
            if (stopped) return@postDelayed
            if (JarvisState.muted) { listen(700L); return@postDelayed }
            JarvisState.set(State.LISTENING, "Listening...")
            try { sr?.destroy() } catch (_: Exception) {}
            val r = SpeechRecognizer.createSpeechRecognizer(ctx)
            sr = r
            r.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(p: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(v: Float) {}
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(p: Bundle?) {}
                override fun onEvent(t: Int, p: Bundle?) {}
                override fun onError(e: Int) { listen(if (e == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 800L else 300L) }
                override fun onResults(res: Bundle?) {
                    val t = res?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (t.isNullOrBlank()) listen(200L) else ask(t)
                }
            })
            r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN"))
        }, delay)
    }

    private fun ask(text: String) {
        JarvisState.set(State.SPEAKING, "Thinking...")
        exec.execute {
            try {
                val reply = chat(text)
                main.post { speak(reply) }
            } catch (e: Rotate) {
                main.post { if (!stopped) s.chatFailed(g, text) }
            } catch (e: IOException) {
                main.post { if (!stopped) { JarvisState.set(State.LISTENING, "Network problem..."); listen(1500L) } }
            } catch (e: Exception) {
                main.post { if (!stopped) listen(500L) }
            }
        }
    }

    private fun speak(t: String) {
        if (stopped) return
        val clean = t.replace("*", "").replace("#", "").trim()
        if (clean.isEmpty()) { listen(); return }
        JarvisState.set(State.SPEAKING, "Speaking...")
        tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "u")
    }

    private fun chat(text: String): String {
        while (history.size > 30) history.removeAt(0)
        while (history.isNotEmpty() && history[0].optString("role") != "user") history.removeAt(0)
        history.add(JSONObject().put("role", "user").put("content", text))

        val decl = Tools.declarations(false)
        val toolsArr = JSONArray()
        for (i in 0 until decl.length()) toolsArr.put(JSONObject().put("type", "function").put("function", decl.getJSONObject(i)))

        for (round in 0 until 5) {
            val msgs = JSONArray().put(JSONObject().put("role", "system").put("content", Prompt.build()))
            history.forEach { msgs.put(it) }
            val body = JSONObject().put("model", c.model).put("messages", msgs).put("tools", toolsArr)
            val req = Request.Builder()
                .url(c.baseUrl.trimEnd('/') + "/chat/completions")
                .header("Authorization", "Bearer " + c.key)
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
            var raw = ""
            http.newCall(req).execute().use { resp ->
                raw = resp.body?.string() ?: ""
                if (!resp.isSuccessful) throw Rotate()    // 401/402/403/429/quota/model unsupported -> next Key/Model
            }
            val msg = JSONObject(raw).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
            history.add(msg)
            val calls = msg.optJSONArray("tool_calls")
            if (calls == null || calls.length() == 0) return msg.optString("content", "")
            for (i in 0 until calls.length()) {
                val tc = calls.getJSONObject(i)
                val fn = tc.getJSONObject("function")
                val args = try { JSONObject(fn.optString("arguments", "{}").ifBlank { "{}" }) } catch (_: Exception) { JSONObject() }
                val out = try { Tools.exec(ctx, fn.optString("name"), args) } catch (e: Exception) { "Error: ${e.message}" }
                history.add(JSONObject().put("role", "tool").put("tool_call_id", tc.optString("id")).put("content", out))
            }
        }
        return ""
    }
}
