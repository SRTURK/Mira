package com.mira.capture

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Sizes in sensor coordinates until rotated for display. */
internal data class PreviewSize(val width:Int, val height:Int) {
    init { require(width>0 && height>0) }
    val ratio get()=width.toDouble()/height

    fun rotated(degrees:Int)=if(degrees%180==0)this else PreviewSize(height,width)

    fun fit(maxWidth:Int,maxHeight:Int):PreviewSize {
        val scale=min(maxWidth.toDouble()/width,maxHeight.toDouble()/height)
        return PreviewSize((width*scale).roundToInt().coerceAtLeast(1),
            (height*scale).roundToInt().coerceAtLeast(1))
    }

    /** Compare the fraction of the active array that Camera2 can show. */
    fun chooseStream(sizes:List<PreviewSize>):PreviewSize {
        fun coverage(size:PreviewSize)=min(ratio/size.ratio,size.ratio/ratio)
        fun edge(size:PreviewSize)=max(size.width,size.height)
        val preferred=sizes.filter{edge(it)<=1920 && coverage(it)>=.99}
        return preferred.ifEmpty{sizes}.maxWith(compareBy<PreviewSize> { coverage(it) }
            .thenBy { if(edge(it)<=1920)edge(it) else -edge(it) })
    }
}

/** Keep the camera buffer, the sensor field and the Android view separate. */
internal class PreviewGeometry(
    val active:PreviewSize, val stream:PreviewSize, mount:Int, val displayDegrees:Int
) {
    val rotation=(mount-displayDegrees+360)%360
    val frame=active.rotated(rotation)
    private val buffer=stream.rotated(mount)
    private val oriented=stream.rotated(rotation)

    // TextureView already applies the sensor mount. Undo its independent X/Y
    // scaling before rotating the window, using one uniform scale for the image.
    private fun cover(w:Int,h:Int)=max(w.toFloat()/oriented.width,h.toFloat()/oriented.height)
    fun textureScale(w:Int,h:Int):Pair<Float,Float> {
        val scale=cover(w,h)
        return buffer.width*scale/w to buffer.height*scale/h
    }

    // Inverse of the display crop, rotation and the HAL's centred stream crop.
    fun sensorPoint(x:Float,y:Float,w:Int,h:Int):Pair<Float,Float> {
        val scale=cover(w,h)
        val dx=(x-.5f)*w/(oriented.width*scale)
        val dy=(y-.5f)*h/(oriented.height*scale)
        val (u,v)=when(rotation){
            90 -> dy to -dx
            180 -> -dx to -dy
            270 -> -dy to dx
            else -> dx to dy
        }
        val crop=stream.ratio/active.ratio
        return (.5f+u*min(1.0,crop).toFloat()).coerceIn(0f,1f) to
            (.5f+v*min(1.0,1/crop).toFloat()).coerceIn(0f,1f)
    }
}
