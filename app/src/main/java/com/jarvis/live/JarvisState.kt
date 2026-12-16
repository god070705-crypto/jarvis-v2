package com.jarvis.live

import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArrayList

enum class State { IDLE, CONNECTING, LISTENING, SPEAKING, ERROR }

/** App-wide state shared by Activity, Service and floating button. */
object JarvisState {
    @Volatile var state = State.IDLE
    @Volatile var detail = "Ready"
    @Volatile var muted = false
    @Volatile var outputChoice = 0   // 0 Earpiece, 1 Speaker, 2 Headset
    val outputNames = arrayOf("Earpiece", "Speaker", "Headset")

    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    fun add(l: () -> Unit) { listeners.add(l) }
    fun remove(l: () -> Unit) { listeners.remove(l) }
    fun fire() { main.post { listeners.forEach { it() } } }
    fun set(s: State, d: String) { state = s; detail = d; fire() }
    val active get() = state == State.CONNECTING || state == State.LISTENING || state == State.SPEAKING
}
