package com.mira.capture

import android.content.Context
import com.prismraw.camera.Develop
import com.prismraw.camera.SrEngine
import org.json.JSONObject
import java.io.File

internal object RenderCheckpoint {
    fun process(context: Context, job: RawJob, update: (Float,String)->Unit): SrEngine.Result {
        val marker=android.util.AtomicFile(File(job.dir,"rendered.json"))
        val cached=runCatching {
            val o=JSONObject(marker.readFully().toString(Charsets.UTF_8))
            require(o.getLong("id")==job.id)
            fun output(key:String, required:Boolean):File? {
                if(!required) return null
                val name=o.getString(key)
                require(name in setOf("developed.jpg","result.jpg","input0.dng","linear.dng"))
                return File(job.dir,name).also { require(it.length()>0 && it.length()==o.getLong(key+"Size")) }
            }
            SrEngine.Result(output("jpg",job.settings.savedFormat.jpeg),output("raw",job.settings.savedFormat.raw),
                o.getInt("w"),o.getInt("h"),o.optInt("frames",job.frames),o.getInt("registered"))
        }.getOrNull()
        if(cached!=null){
            update(.98f,"保存照片")
            return cached
        }
        marker.delete()
        val rendered=if(job.sourceUri!=null) Adjustments.export(context,job,update)
            else Develop.process(context,job,update)
        val result=if(job.sourceUri==null)rendered else rendered.copy(
            frames=job.originalFrames.takeIf{it>0}?:if(job.settings.multiFrame)0 else 1,
            registered=job.originalRegistered.takeIf{it>0}?:if(job.settings.multiFrame)0 else 1)

        runCatching {
            val o=JSONObject().put("id",job.id).put("w",result.width).put("h",result.height)
                .put("registered",result.registered).put("frames",result.frames)
            fun add(key:String,file:File?) {
                if(file!=null)o.put(key,file.name).put(key+"Size",file.length())
            }
            add("jpg",result.jpeg)
            add("raw",result.dng)
            val stream=marker.startWrite()
            try {
                stream.write(o.toString().toByteArray())
                marker.finishWrite(stream)
            } catch(e:Exception){marker.failWrite(stream)}
        }
        return result
    }
}
