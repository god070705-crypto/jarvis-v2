package com.jarvis.live

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Runs one voice session. Takes combinations from [Rotator]; when a Key/Model hits
 * quota (Error 1011 etc.) or fails to connect, it silently moves to the next one.
 * The user only sees an error when EVERY combination is exhausted.
 */
class JarvisSession(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences(Config.PREFS, Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val audio = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val client = OkHttpClient.Builder().readTimeout(0, TimeUnit.MILLISECONDS).pingInterval(20, TimeUnit.SECONDS).build()
    private val toolExec = Executors.newSingleThreadExecutor()

    @Volatile var active = false; private set
    @Volatile private var ready = false
    @Volatile private var gen = 0
    private var ws: WebSocket? = null
    private var rotator: Rotator? = null
    private var combo: Combo? = null
    private var reconnects = 0
    private var chat: ChatEngine? = null
    private var pendingText: String? = null

    private var rec: AudioRecord? = null
    private var track: AudioTrack? = null
    private var micThread: Thread? = null
    private var playThread: Thread? = null
    private val playQueue = LinkedBlockingQueue<ByteArray>()
    @Volatile private var turnDone = true
    private var prevMode = AudioManager.MODE_NORMAL

    private val quotaRx = Regex("quota|exceed|exhaust|429|resource|billing", RegexOption.IGNORE_CASE)

    // ------------------------------------------------------------ lifecycle
    fun toggle() { if (active) stop() else start() }

    fun start() {
        if (active) return
        val models = prefs.getString(Config.KEY_MODELS, null)?.takeIf { it.isNotBlank() } ?: Config.DEFAULT_MODELS
        val keys = prefs.getString(Config.KEY_API, "") ?: ""
        val r = Rotator(models, keys)
        if (r.isEmpty()) {
            JarvisState.set(State.ERROR, "Pehle Settings में Model और API key डालें")
            return
        }
        rotator = r; active = true; reconnects = 0; pendingText = null
        prevMode = audio.mode
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        applyOutput()
        JarvisState.set(State.CONNECTING, "Connecting...")
        val first = r.next()
        if (first == null) giveUp() else connect(first)
    }

    fun stop() {
        active = false; gen++
        try { ws?.close(1000, null) } catch (_: Exception) {}
        ws = null
        chat?.stop(); chat = null
        stopStreams()
        restoreAudio()
        JarvisState.set(State.IDLE, "Ready")
    }

    private fun giveUp() {
        stop()
        JarvisState.set(State.ERROR, "सभी Key/Model का quota खत्म है या गलत हैं। Settings में नई Key/Model जोड़ें।")
    }

    // ------------------------------------------------------------ rotation
    private fun connect(c: Combo) {
        combo = c; ready = false
        val g = ++gen
        JarvisState.set(State.CONNECTING, "Connecting...")
        chat?.stop(); chat = null
        if (c.isGemini) connectGemini(c, g)
        else {
            chat = ChatEngine(ctx, c, this, pendingText).also { it.start(g) }
            pendingText = null
        }
    }

    private fun rotate() {
        val c = combo
        if (c != null) rotator?.fail(c)
        reconnects = 0
        val n = rotator?.next()
        if (n == null) giveUp() else main.postDelayed({ if (active) connect(n) }, 300)
    }

    private fun onDisconnected(g: Int, code: Int, reason: String) {
        main.post {
            if (g != gen || !active) return@post
            gen++                       // ignore any further callbacks of this connection
            stopStreams()
            val quota = code == 1011 || quotaRx.containsMatchIn(reason)
            val c = combo
            if (ready && !quota && reconnects < 2 && c != null) { reconnects++; connect(c) } else rotate()
        }
    }

    // called by ChatEngine (non-Gemini companies)
    fun chatReady(g: Int) = main.post {
        if (g != gen || !active) return@post
        ready = true; reconnects = 0; combo?.let { rotator?.ok(it) }
        JarvisState.set(State.LISTENING, "Listening...")
    }

    fun chatFailed(g: Int, pending: String?) = main.post {
        if (g != gen || !active) return@post
        gen++
        pendingText = pending
        chat?.stop(); chat = null
        rotate()
    }

    // ------------------------------------------------------------ Gemini Live
    private fun connectGemini(c: Combo, g: Int) {
        val req = Request.Builder().url(Config.WS_URL + c.key).build()
        ws = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(w: WebSocket, r: Response) { if (g == gen) w.send(buildSetup(c.model)) }
            override fun onMessage(w: WebSocket, text: String) { handle(w, g, text) }
            override fun onMessage(w: WebSocket, bytes: ByteString) { handle(w, g, bytes.utf8()) }
            override fun onClosing(w: WebSocket, code: Int, reason: String) { w.close(1000, null); onDisconnected(g, code, reason) }
            override fun onClosed(w: WebSocket, code: Int, reason: String) { onDisconnected(g, code, reason) }
            override fun onFailure(w: WebSocket, t: Throwable, r: Response?) {
                onDisconnected(g, r?.code ?: -1, "${r?.code ?: ""} ${r?.message ?: ""} ${t.message ?: ""}")
            }
        })
    }

    private fun buildSetup(model: String): String {
        val m = if (model.startsWith("models/")) model else "models/$model"
        val tools = JSONArray().put(JSONObject().put("functionDeclarations", Tools.declarations(true)))
        if (Config.ENABLE_GOOGLE_SEARCH) tools.put(JSONObject().put("googleSearch", JSONObject()))
        val setup = JSONObject()
            .put("model", m)
            .put("generationConfig", JSONObject()
                .put("responseModalities", JSONArray().put("AUDIO"))
                .put("speechConfig", JSONObject().put("voiceConfig",
                    JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", Config.VOICE)))))
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", Prompt.build()))))
            .put("tools", tools)
        return JSONObject().put("setup", setup).toString()
    }

    private fun handle(w: WebSocket, g: Int, text: String) {
        if (g != gen) return
        val j = try { JSONObject(text) } catch (_: Exception) { return }
        if (j.has("setupComplete")) {
            main.post {
                if (g != gen || !active) return@post
                ready = true; reconnects = 0; combo?.let { rotator?.ok(it) }
                JarvisState.set(State.LISTENING, "Listening...")
                startPlayer(g); startMic(g)
            }
            return
        }
        j.optJSONObject("serverContent")?.let { sc ->
            if (sc.optBoolean("interrupted")) clearPlayback()
            sc.optJSONObject("modelTurn")?.optJSONArray("parts")?.let { parts ->
                for (i in 0 until parts.length()) {
                    val b64 = parts.getJSONObject(i).optJSONObject("inlineData")?.optString("data") ?: continue
                    if (b64.isEmpty()) continue
                    turnDone = false
                    playQueue.offer(Base64.decode(b64, Base64.DEFAULT))
                    if (JarvisState.state != State.SPEAKING) JarvisState.set(State.SPEAKING, "Speaking...")
                }
            }
            if (sc.optBoolean("turnComplete")) turnDone = true
        }
        j.optJSONObject("toolCall")?.let { toolCall(w, it) }
    }

    private fun toolCall(w: WebSocket, tc: JSONObject) {
        val calls = tc.optJSONArray("functionCalls") ?: return
        toolExec.execute {
            val resp = JSONArray()
            for (i in 0 until calls.length()) {
                val fc = calls.getJSONObject(i)
                val out = try { Tools.exec(ctx, fc.optString("name"), fc.optJSONObject("args") ?: JSONObject()) } catch (e: Exception) { "Error: ${e.message}" }
                resp.put(JSONObject().put("id", fc.optString("id")).put("name", fc.optString("name"))
                    .put("response", JSONObject().put("result", out)))
            }
            w.send(JSONObject().put("toolResponse", JSONObject().put("functionResponses", resp)).toString())
        }
    }

    // ------------------------------------------------------------ audio in/out
    @SuppressLint("MissingPermission")
    private fun startMic(g: Int) {
        val min = AudioRecord.getMinBufferSize(Config.IN_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val r = try {
            AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, Config.IN_RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 3200) * 2)
        } catch (e: Exception) { null }
        if (r == null || r.state != AudioRecord.STATE_INITIALIZED) {
            stop(); JarvisState.set(State.ERROR, "Mic not available"); return
        }
        try { if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(r.audioSessionId)?.enabled = true } catch (_: Exception) {}
        try { if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(r.audioSessionId)?.enabled = true } catch (_: Exception) {}
        rec = r
        r.startRecording()
        micThread = Thread({
            val buf = ByteArray(1280)
            while (active && g == gen) {
                val n = r.read(buf, 0, buf.size)
                if (n <= 0 || JarvisState.muted) continue
                val w = ws ?: break
                val b64 = Base64.encodeToString(buf, 0, n, Base64.NO_WRAP)
                w.send("{\"realtimeInput\":{\"audio\":{\"data\":\"$b64\",\"mimeType\":\"audio/pcm;rate=16000\"}}}")
            }
        }, "jarvis-mic").also { it.start() }
    }

    private fun startPlayer(g: Int) {
        val min = AudioTrack.getMinBufferSize(Config.OUT_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val t = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(Config.OUT_RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(maxOf(min, 4800) * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track = t
        t.play()
        playThread = Thread({
            try {
                while (active && g == gen) {
                    val d = playQueue.poll(300, TimeUnit.MILLISECONDS)
                    if (d == null) {
                        if (turnDone && JarvisState.state == State.SPEAKING) JarvisState.set(State.LISTENING, "Listening...")
                        continue
                    }
                    applyGain(d, prefs.getInt(Config.KEY_GAIN, 200) / 100f)
                    t.write(d, 0, d.size)
                }
            } catch (_: InterruptedException) {}
        }, "jarvis-play").also { it.start() }
    }

    private fun applyGain(b: ByteArray, gain: Float) {
        if (gain == 1f) return
        var i = 0
        while (i + 1 < b.size) {
            val s = ((b[i + 1].toInt() shl 8) or (b[i].toInt() and 0xFF)).toShort().toInt()
            val v = (s * gain).toInt().coerceIn(-32768, 32767)
            b[i] = (v and 0xFF).toByte(); b[i + 1] = ((v shr 8) and 0xFF).toByte()
            i += 2
        }
    }

    private fun clearPlayback() {
        playQueue.clear()
        try { track?.pause(); track?.flush(); track?.play() } catch (_: Exception) {}
    }

    private fun stopStreams() {
        micThread?.interrupt(); playThread?.interrupt()
        micThread = null; playThread = null
        try { rec?.stop() } catch (_: Exception) {}
        try { rec?.release() } catch (_: Exception) {}
        try { track?.stop() } catch (_: Exception) {}
        try { track?.release() } catch (_: Exception) {}
        rec = null; track = null
        playQueue.clear(); turnDone = true
    }

    // ------------------------------------------------------------ output routing (Earpiece / Speaker / Headset)
    private val extTypes = setOf(
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET
    )

    private fun external(): AudioDeviceInfo? =
        if (Build.VERSION.SDK_INT >= 31) audio.availableCommunicationDevices.firstOrNull { it.type in extTypes || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET }
        else audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type in extTypes }

    fun applyOutput() {
        val ext = external()
        if (JarvisState.outputChoice == 2 && ext == null) JarvisState.outputChoice = 0
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                val devs = audio.availableCommunicationDevices
                val want = when (JarvisState.outputChoice) {
                    1 -> devs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                    2 -> ext
                    else -> devs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
                }
                if (want != null) audio.setCommunicationDevice(want)
            } else {
                @Suppress("DEPRECATION")
                audio.isSpeakerphoneOn = JarvisState.outputChoice == 1
            }
        } catch (_: Exception) {}
        JarvisState.fire()
    }

    private fun restoreAudio() {
        try {
            if (Build.VERSION.SDK_INT >= 31) audio.clearCommunicationDevice()
            @Suppress("DEPRECATION")
            audio.isSpeakerphoneOn = false
            audio.mode = prevMode
        } catch (_: Exception) {}
    }
}
