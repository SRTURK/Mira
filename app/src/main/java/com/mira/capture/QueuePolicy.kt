package com.mira.capture

import android.app.ActivityManager
import android.content.Context
import android.os.PowerManager
import java.io.File
import kotlin.math.roundToLong

/** Vary resource use, never frame selection, calibration or the rendering recipe. */
internal object QueuePolicy {
    private const val MB = 1024L * 1024
    data class Resources(val thermal:Int, val available:Long, val low:Boolean) {
        val threads:Int get()=when {
            low || thermal>=3 || available<1600*MB -> 1
            thermal>=2 || available<3000*MB -> 2
            else -> 3
        }
        val waitFor:String? get()=when {
            thermal>=3 -> "等待机身降温"
            low || available<550*MB -> "等待释放内存"
            else -> null
        }
    }

    fun measure(context:Context):Resources {
        val memory=ActivityManager.MemoryInfo()
        val am=runCatching { context.getSystemService(ActivityManager::class.java) }.getOrNull()
        am?.getMemoryInfo(memory)
        val thermal=runCatching { context.getSystemService(PowerManager::class.java).currentThermalStatus }.getOrDefault(0)
        return Resources(thermal,if(am==null)Long.MAX_VALUE else memory.availMem,memory.lowMemory)
    }

    fun required(job:RawJob):Long {
        val dir=job.dir
        if(File(dir,"rendered.json").isFile || File(dir,"moment.jpg").isFile)return 64*MB
        if(File(dir,"bridge").isDirectory)return 160*MB
        val pixels=job.width.toLong()*job.height
        val scratch=when {
            job.sourceUri!=null && job.settings.multiFrame -> {
                val packed=if(File(dir,"input0.dng").isFile)0L else pixels*6
                val raster=if(File(dir,"restored.ok").isFile)0L else pixels*6
                packed+raster+pixels*2
            }
            job.settings.multiFrame -> BurstPolicy.workspace(pixels,job.indices.size,job.settings.savedFormat.raw || job.settings.filtered)
            else -> pixels*6
        }
        return scratch+128*MB
    }

    fun timeKey(job:RawJob):String {
        val mode=when {
            !job.settings.multiFrame -> "single"
            job.settings.night && job.sourceUri==null -> "night"
            job.sourceUri!=null -> "linear"
            else -> "burst"+job.frames
        }
        val look=job.settings.look
        val path=if(look.film>=0)"film" else look.name
        return mode+"_"+path+"_"+job.settings.savedFormat.name+"_"+job.width
    }
    fun remaining(elapsed:Long, fraction:Float, typical:Long):Int? {
        if(fraction>=.99f || fraction<=0f)return null
        val ms=when {
            typical>0 && elapsed<typical -> maxOf(typical-elapsed,((1-fraction)*typical*.45f).roundToLong())
            else -> return null
        }
        return ((ms+999)/1000).coerceIn(1,3599).toInt()
    }
    fun duration(sec:Int):String=when{
        sec<60 -> sec.toString()+" 秒"
        sec%60==0 -> (sec/60).toString()+" 分钟"
        else -> (sec/60).toString()+" 分 "+(sec%60)+" 秒"
    }
}
