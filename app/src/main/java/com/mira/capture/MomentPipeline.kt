package com.mira.capture

import android.content.Context
import android.graphics.BitmapFactory
import com.prismraw.camera.SrEngine
import java.io.File

internal object MomentPipeline {
    fun run(context:Context, job:RawJob, update:(Float,String)->Unit):SrEngine.Result? {
        val dir=job.dir
        val target=File(dir,"moment.jpg")
        val count=File(dir,"registered.txt")
        val request=MomentBundle.prepare(context,job,update)
        job.checkRunning()
        val registered=count.readText().toInt()
        val info=if(!target.isFile){
            val provider=MomentCloud.provider ?: return null
            if(!provider.autoSubmitAllowed(request.model))return null
            val tmp=File(dir,"receive.part")
            try {
                provider.develop(request,tmp){p,label-> update(.65f+.32f*p.coerceIn(0f,1f),label) }
                val dimensions=validate(tmp)
                check(tmp.renameTo(target))
                MomentSession.record(context,true)
                dimensions
            } finally { tmp.delete() }
        } else validate(target)
        update(.98f,"保存一瞬照片")
        return SrEngine.Result(target,null,info.outWidth,info.outHeight,job.frames,registered)
    }

    private fun validate(file:File):BitmapFactory.Options {
        check(file.length() in 4L..134217728L)
        java.io.RandomAccessFile(file,"r").use {
            check(it.readUnsignedShort()==0xffd8)
            it.seek(it.length()-2)
            check(it.readUnsignedShort()==0xffd9)
        }
        val opts=BitmapFactory.Options().apply{inJustDecodeBounds=true}
        BitmapFactory.decodeFile(file.path,opts)
        check(opts.outMimeType=="image/jpeg" && opts.outWidth>0 && opts.outHeight>0 &&
            opts.outWidth.toLong()*opts.outHeight<=200000000L)
        val sample=BitmapFactory.Options().apply{inSampleSize=8}
        checkNotNull(BitmapFactory.decodeFile(file.path,sample)).recycle()
        return opts
    }
}
