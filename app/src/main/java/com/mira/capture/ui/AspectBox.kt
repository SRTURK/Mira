package com.mira.capture.ui

import android.content.Context
import android.widget.FrameLayout
import com.mira.capture.PreviewSize

/** The preview, focus overlay and lens controls share the visible capture rectangle. */
class AspectBox(context: Context) : FrameLayout(context) {

    internal var frame: PreviewSize? = null
        set(value) {
            if(field==value)return
            field = value
            requestLayout()
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val hAvail = MeasureSpec.getSize(heightMeasureSpec)
        val fitted=frame?.fit(w,hAvail)
        val childW=fitted?.width?:w
        val childH=fitted?.height?:hAvail
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if(child is LensBar){
                child.measure(MeasureSpec.makeMeasureSpec(minOf((childW*.106f*child.childCount).toInt(),(childW*.93f).toInt()),MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec((childW*.106f).toInt(),MeasureSpec.EXACTLY))
                continue
            }
            child.measure(
                MeasureSpec.makeMeasureSpec(childW, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(childH, MeasureSpec.EXACTLY)
            )
        }
        setMeasuredDimension(w, hAvail)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val cw = r - l
        val ch = b - t
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val w = child.measuredWidth
            val h = child.measuredHeight
            val x = (cw - w) / 2
            val y = if(child is LensBar)(ch+getChildAt(0).measuredHeight)/2-h-(getChildAt(0).measuredWidth*.028f).toInt() else (ch-h)/2
            child.layout(x, y, x + w, y + h)
        }
    }
}
