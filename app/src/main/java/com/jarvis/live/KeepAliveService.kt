package com.jarvis.live

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat

/** Foreground service: keeps the mic session alive and owns the floating button. */
class KeepAliveService : Service() {
    companion object {
        const val ACTION_TOGGLE = "com.jarvis.live.TOGGLE"
        const val ACTION_STOP = "com.jarvis.live.STOP"
        const val ACTION_EXIT = "com.jarvis.live.EXIT"
        const val ACTION_ENSURE = "com.jarvis.live.ENSURE"
        private const val CH_ID = "jarvis_service"
        private const val NOTIF_ID = 7
        @Volatile var session: JarvisSession? = null

        fun send(ctx: Context, action: String) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, KeepAliveService::class.java).setAction(action))
        }
    }

    private var floating: FloatingButton? = null
    private val listener: () -> Unit = { refresh() }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CH_ID, "JARVIS", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        session = JarvisSession(this)
        floating = FloatingButton(this) { send(this, ACTION_TOGGLE) }
        JarvisState.add(listener)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startFg()
        when (intent?.action) {
            ACTION_TOGGLE -> session?.toggle()
            ACTION_STOP -> session?.stop()
            ACTION_EXIT -> {
                session?.stop(); floating?.hide()
                stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
                return START_NOT_STICKY
            }
        }
        refreshOverlay()
        return START_STICKY
    }

    private fun refreshOverlay() {
        val want = getSharedPreferences(Config.PREFS, MODE_PRIVATE).getBoolean(Config.KEY_FLOAT, false)
        if (want) floating?.show() else floating?.hide()
        floating?.setActive(JarvisState.active)
        if (!want && !JarvisState.active) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
    }

    private fun refresh() {
        floating?.setActive(JarvisState.active)
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIF_ID, notification())
    }

    private fun startFg() {
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        else startForeground(NOTIF_ID, notification())
    }

    private fun pi(action: String, code: Int) = PendingIntent.getService(
        this, code, Intent(this, KeepAliveService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val text = if (JarvisState.active) "JARVIS is listening" else "JARVIS ready"
        return Notification.Builder(this, CH_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("JARVIS").setContentText(text)
            .setContentIntent(open).setOngoing(true)
            .addAction(Notification.Action.Builder(0, "Stop", pi(ACTION_STOP, 1)).build())
            .addAction(Notification.Action.Builder(0, "Exit", pi(ACTION_EXIT, 2)).build())
            .build()
    }

    override fun onDestroy() {
        JarvisState.remove(listener)
        session?.stop(); floating?.hide(); session = null
        super.onDestroy()
    }
}
