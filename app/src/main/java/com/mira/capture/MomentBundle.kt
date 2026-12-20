package com.mira.capture

import java.io.File
import java.util.zip.ZipFile
import android.content.Context
import com.momentbridge.app.Pipeline

internal data class MomentRequest(val id:String, val model:String, val archive:File)

internal interface MomentProvider {
    // Only allow new captures after the user has opted in to this provider.
    fun autoSubmitAllowed(model:String):Boolean = false
    // Use the same id on every retry. Return only when the completed JPEG is closed.
    fun develop(request:MomentRequest, destination:File, update:(Float,String)->Unit)
}

internal object MomentCloud {
    @Volatile var provider:MomentProvider?=null
    val available get()=provider!=null
}

internal object MomentBundle {
    // LibRaw applies the shutter EXIF before resizing. Probe dimensions are sensor-order.
    fun portrait(width:Int,height:Int,orientation:Int):Boolean =
        if(orientation==90 || orientation==270) width>height else height>width

    fun request(job:RawJob,file:File):MomentRequest {
        require(job.settings.look.moment)
        return MomentRequest("mira-${job.id}-${job.dir.name}",job.settings.look.badge,file)
    }

    // Read only the known entry of an existing 2.4 queue item.
    fun legacySource(archive:File):File {
        val raw=File(archive.parentFile,"restored.dng")
        ZipFile(archive).use { zip ->
            val entry=checkNotNull(zip.getEntry("source.dng"))
            require(entry.size in 1..1_500_000_000L)
            zip.getInputStream(entry).use { input ->
                raw.outputStream().use { check(input.copyTo(it,262144)==entry.size) }
            }
        }
        return raw
    }

    fun prepare(context:Context,job:RawJob,update:(Float,String)->Unit):MomentRequest {
        val dir=job.dir
        val ready=File(dir,"bridge")
        val legacy=File(dir,"moment.zip")
        val count=File(dir,"registered.txt")
        if(!ready.isDirectory){
            val raw=when {
                legacy.isFile -> legacySource(legacy)
                job.settings.multiFrame -> {
                    val result=com.prismraw.camera.SrEngine.merge(context,job){p,msg->update(.48f*p,msg)}
                    count.writeText(result.registered.toString())
                    checkNotNull(result.dng)
                }
                else -> {
                    count.writeText("1")
                    File(dir,"input0.dng")
                }
            }
            val temp=File(dir,"bridge-stage")
            temp.listFiles()?.forEach{it.delete()}
            val start=if(job.settings.multiFrame && !legacy.isFile).48f else .02f
            var step=0
            val result=Pipeline.convert(context,raw,temp,
                portrait=portrait(job.width,job.height,job.orientation),progress={stage->
                val label=if(stage.startsWith("封装"))"封装一瞬 ${job.settings.look.badge}" else stage
                update(start+(.64f-start)*step++/6,label)
            })
            check(result.file.length()>15728640L && count.isFile)
            check(temp.renameTo(ready))
        }
        val file=checkNotNull(ready.listFiles()?.singleOrNull{it.extension=="jpg"})
        check(file.length()>15728640L)
        // Keep the original IMG name and all attachment bytes unchanged.
        // Preserve the 2.4 source archive until the job is saved or explicitly discarded.
        dir.listFiles()?.filter{it.isFile && it.extension in setOf("dng","raw","bin","f16")}?.forEach{it.delete()}
        android.util.Log.i("MiraMoment","Local container ${job.settings.look.badge}, ${file.length()} bytes")
        return request(job,file)
    }
}
