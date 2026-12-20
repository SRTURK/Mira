package com.mira.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import java.io.File

internal object LinearDng {
    fun preview(bitmap: Bitmap, dir: File, nightFlip:Int?=null) {
        if(nightFlip!=null){
            // The DNG preview must be in sensor coordinates too. JCam 11.3
            // scales the oriented bitmap first, then reverses LibRaw's flip.
            val scale=minOf(1f,1600f/maxOf(bitmap.width,bitmap.height))
            val small=Bitmap.createScaledBitmap(bitmap,Math.round(bitmap.width*scale),Math.round(bitmap.height*scale),true)
            val rotation=when(nightFlip){6->-90f;5->90f;3->180f;else->0f}
            val preview=if(rotation==0f)small else Bitmap.createBitmap(small,0,0,small.width,small.height,
                android.graphics.Matrix().apply{setRotate(rotation)},true)
            try{File(dir,"preview.jpg").outputStream().use{
                check(preview.compress(Bitmap.CompressFormat.JPEG,92,it))
            }}finally{
                if(preview!==small)preview.recycle()
                if(small!==bitmap)small.recycle()
            }
            return
        }
        val scale = minOf(1f, 1024f / maxOf(bitmap.width, bitmap.height))
        val w = (bitmap.width * scale).toInt()
        val h = (bitmap.height * scale).toInt()
        val small = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            Canvas(small).apply {
                translate(small.width / 2f, small.height / 2f)
                scale(scale, scale)
                drawBitmap(bitmap, -bitmap.width / 2f, -bitmap.height / 2f, Paint(Paint.FILTER_BITMAP_FLAG))
            }
            File(dir, "preview.jpg").outputStream().use {
                check(small.compress(Bitmap.CompressFormat.JPEG, 90, it))
            }
        } finally {
            small.recycle()
        }
    }

    fun start(context: Context, job: RawJob, width: Int, height: Int, phase: IntArray, stats: DoubleArray): Writer {
        val dir = job.dir
        val ref = FrameSidecar.read(File(dir, "f${job.indices.first()}.json"))
        val lib = context.applicationInfo.nativeLibraryDir
        val args = listOf("$lib/libMiraAlign.so", "dng", width, height,
            stats[17].toLong(), stats[18].toInt(), stats[19], stats[20].toInt(),
            stats[21], if (stats[24] > 0) 1 else 0, ref.iso, ref.exposureNs, job.aperture,
            job.focal35, phase.joinToString("")).map { it.toString() } + if (job.settings.look.usesJtl) listOf("tags") else emptyList()
        val process = ProcessBuilder(args).directory(dir).redirectErrorStream(true).apply {
            environment()["LD_LIBRARY_PATH"] = lib
        }.start()
        return Writer(process,File(dir,if(job.settings.look.usesJtl)"jtl-tags.tif" else "linear.dng"))
    }

    class Writer(private val process:Process, private val output:File) : AutoCloseable {
        fun finish():File{
            val message=process.inputStream.bufferedReader().use { it.readText() }
            check(process.waitFor()==0 && output.length()>0){"DNG 封装失败 "+message}
            return output
        }
        override fun close(){
            if(process.isAlive){
                process.destroyForcibly()
                process.waitFor()
            }
        }
    }
}
