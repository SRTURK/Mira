package com.mira.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.prismraw.camera.Develop
import com.prismraw.camera.SrEngine
import java.io.File

internal object AdjustNative {
    init { System.loadLibrary("MiraAdjust") }
    external fun apply(bitmap:Bitmap, values:IntArray):Boolean
}

// The first 23 slots follow the tool strip. HSL uses 23..40, split tone 41..44,
// and the five master curve offsets 45..49. One snapshot per completed gesture.
internal class Adjustments(val values:IntArray=IntArray(50)) {
    init { require(values.size==50 && values.all{it in -100..100}) }
    fun changed()=values.any{it!=0}
    fun apply(bitmap:Bitmap){
        if(changed())check(AdjustNative.apply(bitmap,values))
    }
    fun write(dir:File){
        if(changed())File(dir,"adjust-v1.txt").writeText(values.joinToString(","))
    }
    companion object {
        fun read(dir:File):Adjustments {
            val file=File(dir,"adjust-v1.txt")
            return if(file.exists())Adjustments(file.readText().split(',').map{it.toInt()}.toIntArray())
                else Adjustments()
        }
        fun export(context:Context,job:RawJob,update:(Float,String)->Unit):SrEngine.Result {
            val edits=read(job.dir)
            val file=File(job.dir,"developed.jpg")
            val cached=File(job.dir,"filter.jpg")
            val result=if(cached.isFile){
                val info=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                BitmapFactory.decodeFile(cached.path,info)
                check(info.outWidth>0 && info.outHeight>0)
                SrEngine.Result(file,null,info.outWidth,info.outHeight,1,1)
            } else Develop.process(context,job,update)
            job.checkRunning()
            if(!edits.changed()){
                if(cached.isFile)cached.copyTo(file,overwrite=true)
                return result
            }
            update(.98f,"应用调节")
            val bitmap=checkNotNull(BitmapFactory.decodeFile((if(cached.isFile)cached else file).path,
                BitmapFactory.Options().apply{inMutable=true}))
            try {
                edits.apply(bitmap)
                job.checkRunning()
                file.outputStream().buffered(262144).use{check(bitmap.compress(Bitmap.CompressFormat.JPEG,97,it))}
            } finally { bitmap.recycle() }
            return result
        }
    }
}

internal class EditHistory {
    val values=IntArray(50)
    var look=Look.NONE
    private val states=mutableListOf(look to values.copyOf())
    private var at=0
    val canUndo get()=at>0
    val canRedo get()=at<states.lastIndex
    fun commit(){
        if(states[at].first==look && states[at].second.contentEquals(values))return
        states.subList(at+1,states.size).clear()
        states.add(look to values.copyOf())
        at++
    }
    fun move(step:Int){
        at=(at+step).coerceIn(0,states.lastIndex)
        look=states[at].first
        states[at].second.copyInto(values)
    }
}
