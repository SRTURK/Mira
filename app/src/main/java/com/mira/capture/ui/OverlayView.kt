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

    var angle=0f
        set(value){field=value;invalidate()}
    private val samples=IntArray(72*96)
    private val bins=IntArray(32)
    private val graph=Paint(Paint.ANTI_ALIAS_FLAG)
    fun histogram(bitmap:android.graphics.Bitmap){
        bitmap.getPixels(samples,0,72,0,0,72,96)
        bins.fill(0)
        for(pixel in samples)bins[(Color.red(pixel)*3+Color.green(pixel)*6+Color.blue(pixel))/80]++
        invalidate()
    }

    private var peaks: android.graphics.Bitmap? = null
    private val edges by lazy { IntArray(432*576) }
    private val luminance by lazy { IntArray(432*576) }
    private val peakPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val bounds = RectF()

    fun clearPeaks() {
        peaks = null
        invalidate()
    }

    fun showPeaks(frame: android.graphics.Bitmap) {
        val w = frame.width
        val h = frame.height
        val pixels = edges
        val y = luminance
        frame.getPixels(pixels,0,w,0,0,w,h)
        for (i in pixels.indices) {
            val rgb = pixels[i]
            y[i] = (Color.green(rgb)*6 + Color.red(rgb)*3 + Color.blue(rgb))/10
        }
        pixels.fill(0)
        // A steep local edge with high curvature rejects broad, defocused transitions.
        for (row in 1 until h-1) for (col in 1 until w-1) {
            val i = row*w+col
            val dx = kotlin.math.abs(y[i+1]-y[i-1])
            val dy = kotlin.math.abs(y[i+w]-y[i-w])
            val lap = kotlin.math.abs(4*y[i]-y[i-1]-y[i+1]-y[i-w]-y[i+w])
            if (dx+dy>52 && lap>38) pixels[i] = 0x00ff3020 or (min(225,lap*2) shl 24)
        }
        frame.setPixels(pixels,0,w,0,0,w,h)
        peaks = frame
        invalidate()
    }

    fun flash() {
        flashAt = SystemClock.uptimeMillis()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        peaks?.let {
            bounds.set(0f,0f,width.toFloat(),height.toFloat())
            canvas.drawBitmap(it,null,bounds,peakPaint)
        }
        val unit=width/1088f
        val heightMax=bins.maxOrNull()?:0
        if(heightMax>0){
            canvas.save()
            canvas.scale(unit,unit)
            canvas.translate(132f,77f)
            canvas.rotate(angle)
            if(kotlin.math.abs(kotlin.math.sin(Math.toRadians(angle.toDouble())))>.5)canvas.translate(55f,0f)
            graph.color=0x42000000
            canvas.drawRoundRect(-110f,-43f,110f,43f,14f,14f,graph)
            graph.color=Color.WHITE
            bins.forEachIndexed{i,v->
                val x=-94f+i*6
                canvas.drawRect(x,31f-62f*v/heightMax,x+4f,32f,graph)
            }
            canvas.restore()
        }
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
        const val ACCENT = 0xFFFFFFFF.toInt()
    }
}
