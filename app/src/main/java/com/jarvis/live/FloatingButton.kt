package com.jarvis.live

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import kotlin.math.abs

/** Draggable round "J.A.R.V.I.S" bubble drawn over other apps. Tap = start/stop. */
class FloatingButton(private val ctx: Context, private val onTap: () -> Unit) {
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val prefs = ctx.getSharedPreferences(Config.PREFS, Context.MODE_PRIVATE)
    private val dp = ctx.resources.displayMetrics.density
    private var view: BubbleView? = null
    private var lp: WindowManager.LayoutParams? = null

    inner class BubbleView(c: Context) : View(c) {
        var on = false
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC000000.toInt() }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFFFFFFFF.toInt() }
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt(); textAlign = Paint.Align.CENTER; textSize = 9f * dp
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        override fun onDraw(c: Canvas) {
            val cx = width / 2f; val cy = height / 2f; val r = width / 2f - 3 * dp
            ring.strokeWidth = (if (on) 4f else 2f) * dp
            c.drawCircle(cx, cy, r, fill); c.drawCircle(cx, cy, r, ring)
            c.drawText("J.A.R.V.I.S", cx, cy + 3.2f * dp, text)
        }
    }

    fun canDraw() = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx)

    fun show() {
        if (view != null || !canDraw()) return
        val size = (64 * dp).toInt()
        val p = WindowManager.LayoutParams(size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT)
        p.gravity = Gravity.TOP or Gravity.START
        p.x = prefs.getInt(Config.KEY_FX, 0); p.y = prefs.getInt(Config.KEY_FY, (160 * dp).toInt())
        val v = BubbleView(ctx)
        val slop = ViewConfiguration.get(ctx).scaledTouchSlop
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var dragging = false
        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; startX = p.x; startY = p.y; dragging = false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (dragging || abs(dx) > slop || abs(dy) > slop) {
                        dragging = true; p.x = startX + dx.toInt(); p.y = startY + dy.toInt()
                        try { wm.updateViewLayout(v, p) } catch (_: Exception) {}
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragging) onTap() else snapToEdge(p, v, size)
                }
            }
            true
        }
        try { wm.addView(v, p); view = v; lp = p } catch (_: Exception) {}
    }

    private fun snapToEdge(p: WindowManager.LayoutParams, v: View, size: Int) {
        val w = ctx.resources.displayMetrics.widthPixels
        p.x = if (p.x + size / 2 < w / 2) 0 else w - size
        try { wm.updateViewLayout(v, p) } catch (_: Exception) {}
        prefs.edit().putInt(Config.KEY_FX, p.x).putInt(Config.KEY_FY, p.y).apply()
    }

    fun setActive(a: Boolean) { view?.let { it.on = a; it.invalidate() } }

    fun hide() {
        view?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        view = null; lp = null
    }
}
