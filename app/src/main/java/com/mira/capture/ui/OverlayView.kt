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
import kotlin.math.*
import android.view.ViewConfiguration
import android.view.HapticFeedbackConstants

class OverlayView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    var onFocus: ((Float, Float, Boolean) -> Boolean)? = null
    var onEv:((Float)->Unit)?=null
    var ev:Float?=0f
    var grid=false
        set(value){field=value;invalidate()}
    var horizon:Float?=null
        set(value){field=value;invalidate()}
    var shaky=false
        set(value){if(field!=value){field=value;invalidate()}}
    private var locked=false
    private var holding=false
    var showHistogram=true
    var showClipping=true
    private var shadows=false
    private var highlights=false
    private val guide=Paint(Paint.ANTI_ALIAS_FLAG).apply{
        typeface=font(true)
        strokeCap=Paint.Cap.ROUND
        setShadowLayer(dp(1.5f),0f,1f,0x99000000.toInt())
    }
    fun focusLock(value:Boolean){
        locked=value
        holding=false
        if(value)performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        invalidate()
    }
    fun resetReticle(){
        removeCallbacks(longPress)
        focusX=-1f
        locked=false;holding=false;dragging=false
        invalidate()
    }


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
    private var samples=IntArray(0)
    private val bins=IntArray(32)
    private val graph=Paint(Paint.ANTI_ALIAS_FLAG)
    fun histogram(bitmap:android.graphics.Bitmap){
        val w=bitmap.width
        val h=bitmap.height
        if(samples.size!=w*h)samples=IntArray(w*h)
        bitmap.getPixels(samples,0,w,0,0,w,h)
        bins.fill(0)
        var dark=0
        var light=0
        for(pixel in samples){
            val value=Color.red(pixel)*3+Color.green(pixel)*6+Color.blue(pixel)
            bins[value/80]++
            if(value<=20)dark++
            if(value>=2530)light++
        }
        shadows=showClipping && dark>samples.size/200
        highlights=showClipping && light>samples.size/200
        invalidate()
    }

    private var peaks: android.graphics.Bitmap? = null
    private var edges=IntArray(0)
    private var luminance=IntArray(0)
    private val peakPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val bounds = RectF()

    fun clearPeaks() {
        peaks = null
        invalidate()
    }

    fun showPeaks(frame: android.graphics.Bitmap) {
        val w = frame.width
        val h = frame.height
        if(edges.size!=w*h){
            edges=IntArray(w*h)
            luminance=IntArray(w*h)
        }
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
        drawGuides(canvas,unit)
        val heightMax=bins.maxOrNull()?:0
        if(showHistogram && heightMax>0){
            canvas.save()
            canvas.scale(unit,unit)
            canvas.translate(132f,77f)
            canvas.rotate(angle)
            if(kotlin.math.abs(kotlin.math.sin(Math.toRadians(angle.toDouble())))>.5)canvas.translate(55f,0f)
            graph.color=0x42000000
            canvas.drawRoundRect(-110f,-43f,110f,43f,14f,14f,graph)
            graph.color=Color.WHITE
            bins.forEachIndexed{i,v->
                graph.color=when{
                    i==0 && shadows->0xff79beff.toInt()
                    i==31 && highlights->0xffff434c.toInt()
                    else->WHITE
                }
                val x=-94f+i*6
                canvas.drawRect(x,31f-62f*v/heightMax,x+4f,32f,graph)
            }
            if(shadows || highlights){
                for(side in listOf(-1,1)){
                    if(if(side<0)shadows else highlights){
                        graph.color=if(side<0)0xff79beff.toInt() else 0xffff434c.toInt()
                        canvas.drawCircle(94f*side,-30f,6f,graph)
                    }
                }
            }
            canvas.restore()
        }
        // focus reticle
        if (focusX >= 0 && (locked || holding || dragging || now - focusAt < 2500)) {
            val t = ((now - focusAt) / 2500f).coerceAtMost(1f)
            val base = dp(30f)
            val scale = 1.35f - 0.35f * min(1f, t * 4f)
            val alpha = when {
                locked || holding || dragging || t < 0.55f -> 255
                else -> (255 * (1f - (t - 0.55f) / 0.45f)).toInt().coerceIn(0, 255)
            }
            reticle.color=if(locked)0xffffcf62.toInt() else WHITE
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
            if(locked || holding){
                val label=if(locked)"AE / AF 锁定" else "对焦中"
                guide.style=Paint.Style.FILL
                val cy=if(r.top>dp(38f))r.top-dp(19f) else r.bottom+dp(19f)
                val cx=focusX.coerceIn(min(width*.5f,dp(54f)),max(width*.5f,width-dp(54f)))
                guide.color=0x99000000.toInt()
                canvas.drawRoundRect(cx-dp(49f),cy-dp(12f),cx+dp(49f),cy+dp(12f),dp(12f),dp(12f),guide)
                guide.center(canvas,label,cx,cy,dp(12f),reticle.color)
            }else if(ev!=null)drawSun(canvas,alpha)
            if(t<.1f || (!locked && !holding && !dragging))postInvalidateOnAnimation()
        }

        // shutter flash
        if (flashAt > 0 && now - flashAt < 220) {
            val t = (now - flashAt) / 220f
            flashPaint.alpha = (110 * (1f - t)).toInt().coerceIn(0, 255)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), flashPaint)
            invalidate()
        }
    }

    private fun drawGuides(c:Canvas,u:Float){
        guide.strokeWidth=max(1f,u*1.6f)
        if(grid){
            guide.color=0x75ffffff
            for(i in 1..2){
                val x=width*i/3f;val y=height*i/3f
                c.drawLine(x,0f,x,height.toFloat(),guide)
                c.drawLine(0f,y,width.toFloat(),y,guide)
            }
        }
        val overlap=focusX>=0 && abs(focusY-height*.5f)<dp(55f) && abs(focusX-width*.5f)<dp(100f)
        if(overlap && (locked || holding || dragging || SystemClock.uptimeMillis()-focusAt<2500L)){
            if(!shaky)return
        }else horizon?.let{roll->
            val x=width*.5f
            val y=height*.5f
            c.save()
            c.rotate(angle,x,y)
            guide.strokeWidth=5*u
            guide.color=0xbfffffff.toInt()
            c.drawLine(x-151*u,y,x-102*u,y,guide)
            c.drawLine(x+102*u,y,x+151*u,y,guide)
            val level=abs(roll)<1.2f
            guide.color=if(level)0xfff9cd65.toInt() else WHITE
            c.rotate(if(level)0f else roll,x,y)
            c.drawLine(x-84*u,y,x+84*u,y,guide)
            c.restore()
        }
        if(shaky){
            guide.color=0xaa151515.toInt()
            val x=width*.5f;val y=height*.75f
            c.drawRoundRect(x-139*u,y-39*u,x+139*u,y+39*u,39*u,39*u,guide)
            guide.center(c,"请保持稳定",x,y,38*u)
        }
    }

    private fun drawSun(c:Canvas,alpha:Int){
        val x=if(focusX+dp(70f)>width)focusX-dp(48f) else focusX+dp(48f)
        val y=focusY.coerceIn(min(height*.5f,dp(66f)),max(height*.5f,height-dp(66f)))
        val cy=y-dp(44f)*((ev?:0f)/3f).coerceIn(-1f,1f)
        guide.color=WHITE
        guide.alpha=alpha/2
        guide.strokeWidth=dp(1f)
        if(dragging){
            c.drawLine(x,y-dp(58f),x,cy-dp(12f),guide)
            c.drawLine(x,cy+dp(12f),x,y+dp(58f),guide)
        }
        guide.alpha=alpha
        guide.style=Paint.Style.FILL
        c.drawCircle(x,cy,dp(4.3f),guide)
        guide.strokeWidth=dp(1.4f)
        c.save()
        repeat(8){
            c.drawLine(x,cy+dp(6.7f),x,cy+dp(9f),guide)
            c.rotate(45f,x,cy)
        }
        c.restore()
    }

    private var x0=0f
    private var y0=0f
    private var startEv=0f
    private var dragging=false
    private var moved=false
    private var pressedLong=false
    private val slop=ViewConfiguration.get(context).scaledTouchSlop
    private val longPress=Runnable{
        if(!moved && onFocus?.invoke(x0/width,y0/height,true)==true){
            pressedLong=true
            holding=true
            focusAt(x0,y0)
        }
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if(!isEnabled)return false
        when(event.actionMasked){
            MotionEvent.ACTION_DOWN->{
                x0=event.x;y0=event.y;startEv=ev?:0f
                moved=false;pressedLong=false;dragging=false
                postDelayed(longPress,ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE->{
                val dy=y0-event.y
                if(!moved && (abs(dy)>slop || abs(x0-event.x)>slop)){
                    moved=true
                    removeCallbacks(longPress)
                    dragging=abs(dy)>abs(x0-event.x) && ev!=null && !pressedLong && !locked && !holding
                    if(dragging && (focusX<0 || SystemClock.uptimeMillis()-focusAt>2500)){
                        focusAt(x0,y0)
                    }
                }
                if(dragging){
                    onEv?.invoke(startEv+dy/dp(58f))
                    focusAt=SystemClock.uptimeMillis()
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP->{
                removeCallbacks(longPress)
                if(!moved && !pressedLong && onFocus?.invoke(x0/width,y0/height,false)==true){
                    locked=false;holding=false
                    focusAt(x0,y0)
                    performClick()
                }
                dragging=false;invalidate()
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL->{
                moved=true;dragging=false;removeCallbacks(longPress);invalidate()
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
