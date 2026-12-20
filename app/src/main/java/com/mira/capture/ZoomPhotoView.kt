package com.mira.capture

import android.content.Context
import android.graphics.*
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.Toast
import com.mira.capture.ui.dp
import kotlin.math.*

internal class ZoomPhotoView(context: Context, private val library: PhotoLibrary,
                            private val turn: (Int) -> Unit) : View(context) {
    private var photo: Photo? = null
    private var preview: PhotoLibrary.Preview? = null
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val sensor = Matrix()
    private val target = RectF()
    private var detail: Bitmap? = null
    private var patch = Rect()
    private var patchSample = 0
    private var scale = 1f
    private var fit = 1f
    private var x = 0f
    private var y = 0f
    private var w = 0
    private var h = 0
    private var multi = false
    var drag: ((Float)->Unit)?=null
    var lift: ((Float)->Unit)?=null
    var info:(()->Unit)?=null
    var compare:((Boolean)->Unit)?=null
    private var original:Bitmap?=null
    private var comparing=false
    private var vertical=false
    private var originY=0f
    fun original(bitmap:Bitmap?){
        original=bitmap
        invalidate()
    }
    private var origin=0f
    private var flung=false
    private var revision = 0
    private val load = Runnable { loadDetail() }

    fun bind(item: Photo?, source: PhotoLibrary.Preview? = null) {
        removeCallbacks(load)
        revision++
        scale=1f;fit=1f
        photo = item
        comparing=false;original=null
        preview = source
        detail = null
        if (source != null) {
            val swap = source.angle % 180 != 0
            w = if (swap) source.height else source.width
            h = if (swap) source.width else source.height
            fitImage()
        }
        invalidate()
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) = fitImage()

    private fun fitImage() {
        if (width == 0 || height == 0 || preview == null) return
        fit = min(width.toFloat()/w, height.toFloat()/h)
        scale = fit
        update()
    }

    private fun update() {
        val src = preview ?: return
        x = if (w*scale <= width) (width-w*scale)/2 else x.coerceIn(width-w*scale, 0f)
        y = if (h*scale <= height) (height-h*scale)/2 else y.coerceIn(height-h*scale, 0f)
        target.set(x, y, x+w*scale, y+h*scale)
        sensor.setTranslate(-src.width/2f, -src.height/2f)
        sensor.postRotate(src.angle.toFloat())
        sensor.postScale(scale, scale)
        sensor.postTranslate(target.centerX(), target.centerY())
        revision++
        removeCallbacks(load)
        if (scale > fit * 1.001f) postDelayed(load, 55) else detail = null
        invalidate()
    }

    private fun zoom(to: Float, px: Float, py: Float, dx: Float = 0f, dy: Float = 0f) {
        val next = to.coerceIn(fit, max(5f, fit*4))
        x = px - (px-x)*next/scale + dx
        y = py - (py-y)*next/scale + dy
        scale = next
        update()
    }

    private fun loadDetail() {
        val item = photo ?: return
        val src = preview ?: return
        val inverse = Matrix()
        if (!sensor.invert(inverse)) return
        val visible = RectF(0f, 0f, width.toFloat(), height.toFloat())
        inverse.mapRect(visible)
        var sample = 1
        while (sample < 16 && sample*scale <= .5f) sample *= 2
        val area = Rect(
            max(0, floor(visible.left/sample).toInt()*sample),
            max(0, floor(visible.top/sample).toInt()*sample),
            min(src.width, ceil(visible.right/sample).toInt()*sample),
            min(src.height, ceil(visible.bottom/sample).toInt()*sample))
        if (area.isEmpty || (detail!=null && patchSample==sample && patch.contains(area))) return
        // Keep a small overscan around the viewport for the next pan.
        if (area.width().toLong()*area.height()/sample/sample < 5000000L) {
            area.inset(-96*sample,-96*sample)
            if (!area.intersect(0,0,src.width,src.height)) return
        }
        val id = revision
        library.region(item, area, sample) { bitmap ->
            if (revision != id) return@region
            if (bitmap == null) {
                Toast.makeText(context, "无法读取原图细节", Toast.LENGTH_SHORT).show()
            } else {
                detail = bitmap
                patchSample = sample
                patch = area
                invalidate()
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        val src = preview ?: return
        paint.isFilterBitmap = true
        canvas.drawBitmap(original?:src.bitmap, null, target, paint)
        if(original!=null)return
        detail?.let {
            canvas.save()
            canvas.concat(sensor)
            paint.isFilterBitmap = scale < 1f
            canvas.drawBitmap(it, null, patch, paint)
            canvas.restore()
        }
    }

    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        var lastX = 0f
        var lastY = 0f
        override fun onScaleBegin(d: ScaleGestureDetector): Boolean {
            lastX = d.focusX
            lastY = d.focusY
            return true
        }
        override fun onScale(d: ScaleGestureDetector): Boolean {
            if(photo?.job!=null||preview==null)return true
            zoom(scale*d.scaleFactor, lastX, lastY, d.focusX-lastX, d.focusY-lastY)
            lastX = d.focusX
            lastY = d.focusY
            return true
        }
    }).apply { isQuickScaleEnabled = false }

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onLongPress(e:MotionEvent){
            if(!multi && !vertical && photo?.job==null && preview!=null){
                comparing=true
                compare?.invoke(true)
            }
        }
        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (preview==null||photo?.job!=null)return true
            if (scale > fit) fitImage() else zoom(if (fit < 1f) 1f else fit*2,
                e.x, e.y, width/2f-e.x, height/2f-e.y)
            return true
        }
        override fun onScroll(e: MotionEvent?, end: MotionEvent, dx: Float, dy: Float): Boolean {
            if (pinch.isInProgress || end.pointerCount > 1 || scale <= fit) return false
            x -= dx
            y -= dy
            update()
            return true
        }
        override fun onFling(e: MotionEvent?, end: MotionEvent, vx: Float, vy: Float): Boolean {
            val dx = end.rawX - (e?.rawX ?: return false)
            if (vertical || comparing || multi || scale > fit || abs(dx) < dp(32) || abs(vx) < abs(vy)) return false
            flung=true
            turn(if (dx < 0) 1 else -1)
            return true
        }
    })

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            origin=event.rawX;originY=event.rawY;multi=false;flung=false;vertical=false
        }
        if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) drag?.invoke(0f)
        if (event.actionMasked == MotionEvent.ACTION_MOVE && !multi && scale<=fit && !comparing){
            if(abs(event.rawY-originY)>dp(14) && abs(event.rawY-originY)>abs(event.rawX-origin)*1.2f)vertical=true
            drag?.invoke(if(vertical)0f else event.rawX-origin)
        }
        if (event.pointerCount > 1) multi = true
        pinch.onTouchEvent(event)
        gestures.onTouchEvent(event)
        if (comparing && (multi || event.actionMasked==MotionEvent.ACTION_UP || event.actionMasked==MotionEvent.ACTION_CANCEL)){
            compare?.invoke(false)
            comparing=false;flung=true
        }
        if (!flung&&!multi&&scale<=fit&&event.actionMasked==MotionEvent.ACTION_UP){
            if(vertical){
                lift?.invoke(0f)
                if(originY-event.rawY>dp(54))info?.invoke()
            }else lift?.invoke(event.rawX-origin)
        }
        if(event.actionMasked==MotionEvent.ACTION_CANCEL)lift?.invoke(0f)
        return true
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(load)
        super.onDetachedFromWindow()
    }
}
