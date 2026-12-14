package com.mira.capture.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.min

class OverlayView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    var onFocus: ((Float, Float) -> Boolean)? = null

    private val reticle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ACCENT
        strokeWidth = dp(1.6f)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val flashPaint = Paint().apply { color = Color.WHITE }
    private val r = RectF()
    private var focusX = -1f
    private var focusY = -1f
    private var focusAt = 0L
    private var flashAt = 0L

    fun focusAt(x: Float, y: Float) {
        focusX = x
        focusY = y
        focusAt = SystemClock.uptimeMillis()
        invalidate()
    }

    fun flash() {
        flashAt = SystemClock.uptimeMillis()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        // focus reticle
        if (focusX >= 0 && now - focusAt < 1600) {
            val t = (now - focusAt) / 1600f
            val base = dp(30f)
            val scale = 1.35f - 0.35f * min(1f, t * 4f)
            val alpha = when {
                t < 0.55f -> 255
                else -> (255 * (1f - (t - 0.55f) / 0.45f)).toInt().coerceIn(0, 255)
            }
            reticle.alpha = alpha
            val half = base * scale
            r.set(focusX - half, focusY - half, focusX + half, focusY + half)
            val arm = half * 0.45f
            // four corner brackets
            canvas.drawLine(r.left, r.top, r.left + arm, r.top, reticle)
            canvas.drawLine(r.left, r.top, r.left, r.top + arm, reticle)
            canvas.drawLine(r.right, r.top, r.right - arm, r.top, reticle)
            canvas.drawLine(r.right, r.top, r.right, r.top + arm, reticle)
            canvas.drawLine(r.left, r.bottom, r.left + arm, r.bottom, reticle)
            canvas.drawLine(r.left, r.bottom, r.left, r.bottom - arm, reticle)
            canvas.drawLine(r.right, r.bottom, r.right - arm, r.bottom, reticle)
            canvas.drawLine(r.right, r.bottom, r.right, r.bottom - arm, reticle)
            invalidate()
        }

        // shutter flash
        if (flashAt > 0 && now - flashAt < 220) {
            val t = (now - flashAt) / 220f
            flashPaint.alpha = (110 * (1f - t)).toInt().coerceIn(0, 255)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), flashPaint)
            invalidate()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) {
            if (onFocus?.invoke(event.x / width, event.y / height) == true) {
                focusAt(event.x, event.y)
                performClick()
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density

    companion object {
        const val ACCENT = 0xFFE8C27A.toInt()
    }
}
