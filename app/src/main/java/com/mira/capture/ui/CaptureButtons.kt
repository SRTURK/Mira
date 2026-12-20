package com.mira.capture.ui

import android.graphics.*
import com.mira.capture.Look

internal class CaptureButtons(font: Typeface, context: android.content.Context) {
    private val leica by lazy {
        context.assets.open("card.webp").use {
            val decoder=BitmapRegionDecoder.newInstance(it,false)!!
            try { decoder.decodeRegion(Rect(749,551,847,649),BitmapFactory.Options())!! }
            finally { decoder.recycle() }
        }
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = font
        strokeCap = Paint.Cap.ROUND
    }

    private fun vertical(radius: Float, top: Int, bottom: Int) =
        LinearGradient(0f, -radius, 0f, radius, top, bottom, Shader.TileMode.CLAMP)

    private val rim = vertical(90f, 0xffee2637.toInt(), 0xff790000.toInt())
    private val enamel = vertical(84f, 0xff510000.toInt(), 0xffce0909.toInt())
    private val lip = vertical(68f, 0xff494949.toInt(), 0xff191919.toInt())
    private val face = vertical(65f, 0xff1c1c1c.toInt(), 0xff181818.toInt())

    fun shutter(c: Canvas, ready: Boolean, busy: Boolean, fraction: Float, depth: Float) {
        val p = paint
        p.style = Paint.Style.FILL
        p.color = 0xff303030.toInt()
        c.drawCircle(0f, 0f, 108f, p)
        p.color = 0xff0c0c0c.toInt()
        c.drawCircle(0f, 0f, 102f, p)
        p.alpha = if (ready || busy) 255 else 95
        p.shader = rim
        c.drawCircle(0f, 0f, 90f - 5f * depth, p)
        p.shader = enamel
        c.drawCircle(0f, 3f * depth, 84f - 5f * depth, p)
        p.shader = null
        if (busy) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = 6f
            p.color = WHITE
            c.drawArc(-105f, -105f, 105f, 105f, -90f, 360f * fraction, false, p)
        }
    }

    // All coordinates, including the label bounds, are local to the rotating capsule.
    fun filter(c: Canvas, look: Look, depth: Float) {
        val p = paint
        p.style = Paint.Style.FILL
        p.color = Color.BLACK
        c.drawRoundRect(-132f, -74f, 132f, 74f, 74f, 74f, p)
        c.translate(0f, 3f * depth)
        p.shader = lip
        c.drawRoundRect(-125f, -68f, 125f, 67f, 68f, 68f, p)
        p.shader = face
        c.drawRoundRect(-125f, -65f + depth * 3f, 125f, 67f, 66f, 66f, p)
        p.shader = null
        p.color = 0xffe60012.toInt()
        c.drawCircle(-59f, 0f, 42f, p)
        val label = look.badge
        val brand = when (look) {
            Look.M9, Look.M10R -> "L"
            Look.GOLD, Look.EKTAR, Look.PORTRA -> "K"
            Look.PRO -> "F"
            Look.NONE, Look.MOMENT_M9 -> ""
        }
        if (look.moment) {
            c.save()
            c.clipPath(Path().apply { addCircle(-59f,0f,40f,Path.Direction.CW) })
            p.isFilterBitmap=true
            c.drawBitmap(leica,null,RectF(-101f,-42f,-17f,42f),p)
            c.restore()
        } else if (brand.isEmpty()) {
            p.color = WHITE
            p.style = Paint.Style.STROKE
            p.strokeWidth = 3.5f
            c.drawCircle(-59f, -11f, 14f, p)
            c.drawCircle(-71f, 10f, 14f, p)
            c.drawCircle(-47f, 10f, 14f, p)
        } else p.center(c, brand, -59f, 0f, 56f)
        p.textSize = 49f
        val size = 49f * (108f / p.measureText(label)).coerceAtMost(1f)
        p.center(c, label, 51f, 0f, size, if (look != Look.NONE) WHITE else 0xffb5b5b5.toInt())
    }
}
