package com.mira.capture

import android.content.Context
import android.net.Uri
import android.graphics.Bitmap
import android.util.Size
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/** The queue owns only its private copy. Re-rendering never modifies the MediaStore source. */
internal object RawImport {
    private val worker=Executors.newSingleThreadExecutor()
    private val lastId=AtomicLong()
    val looks=Look.pickerOrder

    fun create(app:Context,photo:Photo,look:Look,dir:File):RawJob {
        val info=ShotInfo.read(app,photo)
        val linear=app.contentResolver.openFileDescriptor(photo.uri,"r")!!.let { fd ->
            android.os.ParcelFileDescriptor.AutoCloseInputStream(fd).use{stream->
                runCatching { MiraRaw(stream.channel) }.isSuccess
            }
        }
        val id=lastId.updateAndGet{maxOf(System.currentTimeMillis(),it+1)}
        val job=RawJob(id,dir,info.width,info.height,1,"",0,info.rotation,"RAW",
            0f,info.equivalent,info.aperture,CaptureSettings(superRes=linear && !info.night,night=linear && info.night,look=look),
            focalMm=info.focal,sourceUri=photo.uri.toString(),shotTime=info.time.takeIf{it>0}?:id,
            originalFrames=info.frames,originalRegistered=info.registered)
        FrameSidecar.write(File(dir,"f0.json"),FrameMeta(info.ns,info.iso))
        return job
    }

    fun enqueue(context:Context,photos:List<Photo>,look:Look,adjustments:Adjustments,base:File,done:(Int)->Unit) {
        require(look in looks)
        val app=context.applicationContext
        worker.execute {
            var count=0
            for(photo in photos.distinctBy{it.uri}){
                if(!photo.raw || photo.job!=null)continue
                val dir=JobStore.newJobDir()
                try {
                    val job=create(app,photo,look,dir)
                    adjustments.write(dir)
                    if(photo==photos.first() && base.isFile)base.copyTo(File(dir,"filter.jpg"))
                    runCatching {
                        val src=app.contentResolver.loadThumbnail(photo.uri,Size(240,240),null)
                        // MediaStore may return a sensor-oriented DNG thumbnail.
                        val rotate=job.orientation%180!=0 && (src.width>src.height)==(job.width>job.height)
                        val bmp=if(rotate)Bitmap.createBitmap(src,0,0,src.width,src.height,
                            android.graphics.Matrix().apply{setRotate(job.orientation.toFloat())},true) else src
                        try {File(dir,"thumb.jpg").outputStream().use{bmp.compress(Bitmap.CompressFormat.JPEG,82,it)}}
                        finally {bmp.recycle();if(src!==bmp)src.recycle()}
                    }
                    JobStore.writeJobMeta(job)
                    JobStore.enqueue(job)
                    count++
                    if(count==1)ProcessingService.start(app)
                }catch(e:Exception){
                    dir.deleteRecursively()
                    android.util.Log.w("MiraAlbum","Cannot queue RAW: "+e.javaClass.simpleName)
                }
            }
            if(count>1)ProcessingService.start(app)
            app.mainExecutor.execute { done(count) }
        }
    }

    fun prepare(context:Context,job:RawJob,update:(Float,String)->Unit){
        val uri=Uri.parse(checkNotNull(job.sourceUri))
        val dir=job.dir
        val input=File(dir,"input0.dng")
        if(!input.isFile){
            update(.01f,"读取底片")
            val tmp=File(dir,"source.part")
            try {
                context.contentResolver.openAssetFileDescriptor(uri,"r")!!.use{fd->
                    check(dir.usableSpace>maxOf(fd.length,0L)+job.width.toLong()*job.height*8+134217728L){"临时空间不足"}
                    fd.createInputStream().use{stream->
                        val length=tmp.outputStream().use{stream.copyTo(it,262144)}
                        check(length>0 && (fd.length<0 || length==fd.length))
                    }
                }
                check(tmp.renameTo(input))
            } finally {tmp.delete()}
        }
        if(job.settings.multiFrame){
            if(File(dir,"restored.ok").isFile && File(dir,"result.dng").length()==job.width.toLong()*job.height*6 &&
                File(dir,"develop.json").isFile && File(dir,"n7-render.bin").length()>=12)return
            input.inputStream().use{
                val raw=MiraRaw(it.channel)
                check(raw.width==job.width && raw.height==job.height)
                raw.restore(dir,ShotInfo.stored(context,uri),QueuePolicy.measure(context).threads){p->job.checkRunning();update(.03f+.19f*p,"解码"+job.settings.modeLabel+"底片")}
            }
            File(dir,"restored.ok").createNewFile()
        }
    }
}
