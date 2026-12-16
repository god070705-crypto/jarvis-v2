package com.jarvis.live

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {
    private val prefs by lazy { getSharedPreferences(Config.PREFS, Context.MODE_PRIVATE) }
    private lateinit var ring: RingView
    private lateinit var tvStatus: TextView
    private lateinit var tvOutput: TextView
    private lateinit var tvVolume: TextView
    private lateinit var btnStart: Button
    private lateinit var btnMic: ImageButton

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasMic()) KeepAliveService.send(this, KeepAliveService.ACTION_TOGGLE)
        else JarvisState.set(State.ERROR, "Mic permission missing")
    }

    private val stateListener: () -> Unit = { render() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        ring = findViewById(R.id.ring)
        tvStatus = findViewById(R.id.tvStatus)
        tvOutput = findViewById(R.id.tvOutput)
        tvVolume = findViewById(R.id.tvVolume)
        btnStart = findViewById(R.id.btnStart)
        btnMic = findViewById(R.id.btnMic)

        findViewById<Button>(R.id.btnSettings).setOnClickListener { showSettings() }
        btnStart.setOnClickListener { onStartClicked() }

        btnMic.setOnClickListener { JarvisState.muted = !JarvisState.muted; JarvisState.fire() }
        findViewById<ImageButton>(R.id.btnSpeaker).setOnClickListener {
            JarvisState.outputChoice = (JarvisState.outputChoice + 1) % 3
            val s = KeepAliveService.session
            if (s != null && s.active) s.applyOutput()
            JarvisState.fire()
        }

        val seek = findViewById<SeekBar>(R.id.seekVolume)
        val gain = prefs.getInt(Config.KEY_GAIN, 200)
        seek.progress = gain; tvVolume.text = "Volume $gain%"
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                tvVolume.text = "Volume $p%"
                if (fromUser) prefs.edit().putInt(Config.KEY_GAIN, p).apply()
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        JarvisState.add(stateListener)
        render()
    }

    override fun onResume() {
        super.onResume()
        if (hasMic() && prefs.getBoolean(Config.KEY_FLOAT, false) && Settings.canDrawOverlays(this)) {
            KeepAliveService.send(this, KeepAliveService.ACTION_ENSURE)
        }
        render()
    }

    override fun onDestroy() { JarvisState.remove(stateListener); super.onDestroy() }

    private fun hasMic() = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun onStartClicked() {
        if (hasMic()) { KeepAliveService.send(this, KeepAliveService.ACTION_TOGGLE); return }
        val need = ArrayList<String>().apply {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permLauncher.launch(need.toTypedArray())
    }

    private fun render() {
        val st = JarvisState.state
        ring.setState(st)
        tvStatus.text = when (st) {
            State.IDLE -> JarvisState.detail
            State.CONNECTING -> "Connecting..."
            State.LISTENING -> if (JarvisState.muted) "Mic muted" else "Listening..."
            State.SPEAKING -> JarvisState.detail
            State.ERROR -> "Error: " + JarvisState.detail
        }
        btnStart.text = if (JarvisState.active) "STOP" else "START"
        btnMic.setImageResource(if (JarvisState.muted) R.drawable.ic_mic_off else R.drawable.ic_mic)
        tvOutput.text = "Output: " + JarvisState.outputNames[JarvisState.outputChoice]
    }

    private fun showSettings() {
        val v = layoutInflater.inflate(R.layout.dialog_settings, null)
        val etModels = v.findViewById<EditText>(R.id.etModels)
        val etKeys = v.findViewById<EditText>(R.id.etKeys)
        val sw = v.findViewById<SwitchCompat>(R.id.swFloat)
        etModels.setText(prefs.getString(Config.KEY_MODELS, null)?.takeIf { it.isNotBlank() } ?: Config.DEFAULT_MODELS)
        etKeys.setText(prefs.getString(Config.KEY_API, "") ?: "")
        sw.isChecked = prefs.getBoolean(Config.KEY_FLOAT, false)
        v.findViewById<Button>(R.id.btnOverlay).setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        AlertDialog.Builder(this, R.style.JarvisDialog)
            .setTitle("Settings")
            .setView(v)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                // text is saved exactly as typed: old lines are never removed automatically
                prefs.edit()
                    .putString(Config.KEY_MODELS, etModels.text.toString())
                    .putString(Config.KEY_API, etKeys.text.toString())
                    .putBoolean(Config.KEY_FLOAT, sw.isChecked)
                    .apply()
                if (sw.isChecked && !Settings.canDrawOverlays(this)) {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                } else if (hasMic()) {
                    KeepAliveService.send(this, KeepAliveService.ACTION_ENSURE)
                }
            }
            .show()
    }
}
