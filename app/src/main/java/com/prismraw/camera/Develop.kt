package com.prismraw.camera

import android.content.Context
import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import com.mira.capture.*
import java.io.File
import java.nio.ByteBuffer
import org.json.JSONObject

/** Runs on the serial processing worker. All inputs belong to the shutter's immutable job. */
internal object Develop {
    private val identity = doubleArrayOf(1.0,0.0,0.0,0.0,1.0,0.0,0.0,0.0,1.0)
    private external fun render(assets: android.content.res.AssetManager, folder: String, models: String,
        bitmap: Bitmap, single: ByteBuffer?, calibration: DoubleArray, film: Int, progress: Progress)
    private external fun trimFilm()
    private var filmUsed=false
    @Synchronized fun idle(){
        if(filmUsed){trimFilm();filmUsed=false}
    }
    class Progress(private val update: (Float,String)->Unit, private val start: Float,private val job:RawJob) {
        fun stopped()=job.stopRequested
        fun send(value: Float) = update(start+(0.96f-start)*value,"显影中")
    }
    private fun models(context: Context): String {
        val dir = File(context.filesDir,"jtl-134").apply { mkdirs() }
        for (name in arrayOf("landscape_control.onnx","portrait_control.onnx","tile.onnx","paired.bin","bayer.onnx","srgb.icc",
            "spectral/m9.bin","spectral/m9.lut","spectral/m10r.bin","spectral/m10r.lut","spectral/meter.bin")) {
            val file = File(dir,name)
            if (name=="paired.bin") {
                ModelStore.expand(context,"vivid/"+name,file)
            } else if (!file.isFile) {
                file.parentFile?.mkdirs()
                val tmp = File(dir,"$name.tmp")
                context.assets.open(if(name.startsWith("spectral/")) name else "vivid/$name").use { input -> tmp.outputStream().use { input.copyTo(it, 256*1024) } }
                check(tmp.renameTo(file))
            }
        }
        return dir.path
    }

    private fun spectral(context: Context, job: RawJob, input: File, offset: Long?,
                      update: (Float,String)->Unit): SrEngine.Result {
        val lib = context.applicationInfo.nativeLibraryDir
        val args = mutableListOf("$lib/libMiraVivid.so", models(context), input.name, job.settings.look.name)
        if (offset != null) args.add(offset.toString())
        val process = ProcessBuilder(args).directory(job.dir).redirectErrorStream(true).apply {
            environment()["LD_LIBRARY_PATH"] = lib
        }.start()
        var width = 0
        var height = 0
        var message = ""
        val start = if (offset == null) .03f else if(job.sourceUri!=null) .22f else .54f
        try {
            process.inputStream.bufferedReader().useLines { lines ->
                for (line in lines) {
                    job.checkRunning()
                    val fields = line.split(' ')
                    when (fields.first()) {
                        "progress" -> update(start + (.98f-start)*fields[1].toFloat()/100f, "${job.settings.look.title} 显影中")
                        "meter" -> android.util.Log.i("MiraFilm", line)
                        "saved" -> { width=fields[1].toInt(); height=fields[2].toInt() }
                        else -> message=line.takeLast(300)
                    }
                }
            }
            val file = File(job.dir, "developed.jpg")
            val status = process.waitFor()
            check(status==0 && width>0 && height>0 && file.length()>0) { "JTL ($status) $message" }
            return SrEngine.Result(file,null,width,height,job.frames,job.indices.size)
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }

    @Synchronized
    fun bayerPreview(fd:Int):Bitmap {
        val raw=NativeRaw.open(fd)
        try {
            val meta=JSONObject(NativeRaw.metadata(raw))
            val rotate=meta.getInt("flip") in 5..6
            val w=meta.getInt("width")
            val h=meta.getInt("height")
            val bitmap=Bitmap.createBitmap(if(rotate)h else w,if(rotate)w else h,Bitmap.Config.ARGB_8888)
            NativeRaw.renderCapture(raw,bitmap,DngColor.cameraToSrgb(meta,EditRecipe()),0.0)
            return bitmap
        } finally { NativeRaw.close(raw) }
    }

    @Synchronized fun process(context: Context, job: RawJob, update: (Float,String)->Unit): SrEngine.Result {
        val settings = job.settings
        val filter = settings.look
        val format = settings.savedFormat
        val dir = job.dir
        var w = job.width
        var h = job.height
        val source = File(dir, "input0.dng")
        val film = filter.film
        var buffer: ByteBuffer? = null
        val calibration = DoubleArray(25)
        fun matrix(meta: JSONObject): DoubleArray {
            return if (film >= 0) SpectralColor.cameraInput(DngColor.cameraToProphoto(meta, EditRecipe()))
            else DngColor.cameraToSrgb(meta, EditRecipe())
        }
        if(job.sourceUri!=null)RawImport.prepare(context,job,update)
        job.checkRunning()
        if (settings.multiFrame) {
            val result = if(job.sourceUri!=null)SrEngine.Result(null,source,w,h,1,1)
                else SrEngine.merge(context,job) { value,label ->
                update(if (settings.filtered) .54f*value else value,label)
            }
            if (!settings.filtered && job.sourceUri==null) return result
            w=result.width
            h=result.height
            // result.dng is N7's uncompressed sensor raster, identical to the RGB16
            // stored in linear.dng. Keep that DNG private until development succeeds.
            val spec=JSONObject(File(dir,"develop.json").readText())
            if (filter.usesJtl) return spectral(context,job,checkNotNull(result.dng),spec.getLong("offset"),update)
            matrix(spec.getJSONObject("meta")).copyInto(calibration)
            calibration[9]=spec.getDouble("offset")
            calibration[10]=spec.getDouble("black")
            calibration[11]=spec.getDouble("scale")
            for(i in 0..3) calibration[12+i]=spec.getJSONArray("phase").getDouble(i)
        } else {
            if (filter.usesJtl) return spectral(context,job,source,null,update)
            if (!format.jpeg) return SrEngine.Result(null,source,w,h,1,1)
            update(.08f,"读取原片")
            ParcelFileDescriptor.open(source,ParcelFileDescriptor.MODE_READ_ONLY).use {
                val raw=NativeRaw.open(it.fd)
                try {
                    val meta=JSONObject(NativeRaw.metadata(raw))
                    w=meta.getInt("width")
                    h=meta.getInt("height")
                    // Use NativeRaw's direct sensor interpolation. The optional OpenMP AMaZE
                    // worker can crash after a long N7 + ONNX job on the same device.
                    update(.23f,"单帧解码")
                    buffer=ByteBuffer.allocateDirect(w*h*6)
                    NativeRaw.colorInput(raw,matrix(meta),identity,buffer)
                } finally { NativeRaw.close(raw) }
            }
        }
        if (film>=0) SpectralColor.outputToSrgb(DngColor.toSrgb()).copyInto(calibration,16)
        job.checkRunning()
        val bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        val file=File(dir,"developed.jpg")
        try {
            System.loadLibrary("spektra")
            if(film>=0)filmUsed=true
            val progress=Progress(update, if(settings.multiFrame && job.sourceUri==null) .54f else .25f,job)
            progress.send(0f)
            render(context.assets,dir.path,"",bitmap,buffer,calibration,film,progress)
            job.checkRunning()
            update(.97f,"保存照片")
            file.outputStream().buffered(256*1024).use { check(bitmap.compress(Bitmap.CompressFormat.JPEG,96,it)) }
        } finally { bitmap.recycle() }
        return SrEngine.Result(file,source.takeIf { format.raw },w,h,job.frames,job.indices.size)
    }
}
