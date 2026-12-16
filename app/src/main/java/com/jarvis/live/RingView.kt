package com.jarvis.live

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.min
import kotlin.math.sin

/** The black JARVIS ring: dotted ring, rotating arcs, cross-hair ticks, centre text. */
class RingView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    private val dp = resources.displayMetrics.density
    private var rot = 0f
    private var pulse = 0f
    private var state = State.IDLE
    private val rect = RectF()

    private fun paint(w: Float, a: Int = 255, cap: Paint.Cap = Paint.Cap.BUTT) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = w * dp; color = 0xFFFFFFFF.toInt(); alpha = a; strokeCap = cap
    }
    private val thin = paint(1.2f, 200)
    private val thin2 = paint(1f, 120)
    private val dots = paint(2.4f, 220, Paint.Cap.ROUND).apply { pathEffect = DashPathEffect(floatArrayOf(0.1f, 7f * dp), 0f) }
    private val arcs = paint(7f, 255, Paint.Cap.ROUND)
    private val tick = paint(1.2f, 230)
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt(); textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL); letterSpacing = 0.12f
    }
    private val under = paint(1.2f, 230)

    private val anim = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 12000; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
        addUpdateListener {
            val speed = when (state) { State.IDLE, State.ERROR -> 0.25f; State.CONNECTING -> 2.5f; State.LISTENING -> 1f; State.SPEAKING -> 1.8f }
            rot = (rot + speed) % 360f
            pulse += if (state == State.SPEAKING) 0.12f else 0.03f
            invalidate()
        }
    }

    fun setState(s: State) { state = s }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); if (!anim.isStarted) anim.start() }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val scale = 1f + if (state == State.SPEAKING) 0.02f * sin(pulse) else 0f
        val r = min(width, height) / 2f * 0.80f * scale

        // cross-hair ticks (left/right long, top/bottom short)
        c.drawLine(cx - r * 1.12f, cy, cx - r * 0.86f, cy, tick)
        c.drawLine(cx + r * 0.86f, cy, cx + r * 1.12f, cy, tick)
        c.drawLine(cx, cy - r * 1.10f, cx, cy - r * 0.97f, tick)
        c.drawLine(cx, cy + r * 0.97f, cx, cy + r * 1.10f, tick)

        c.drawCircle(cx, cy, r, thin)                 // outer thin ring
        c.drawCircle(cx, cy, r * 0.94f, dots)         // dotted ring
        c.drawCircle(cx, cy, r * 0.78f, thin)
        c.drawCircle(cx, cy, r * 0.73f, thin2)

        // rotating white arcs
        val ar = r * 0.86f
        rect.set(cx - ar, cy - ar, cx + ar, cy + ar)
        val sweeps = floatArrayOf(30f, 22f, 12f, 34f, 14f, 26f, 18f)
        var a = rot
        for (sw in sweeps) { c.drawArc(rect, a, sw, false, arcs); a += sw + 360f / sweeps.size - 12f }

        // centre text
        txt.textSize = r * 0.30f
        val ty = cy + txt.textSize * 0.35f
        c.drawText("JARVIS", cx, ty, txt)
        c.drawLine(cx - r * 0.50f, ty + r * 0.14f, cx + r * 0.50f, ty + r * 0.14f, under)
    }
}
