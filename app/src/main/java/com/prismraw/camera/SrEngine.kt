package com.prismraw.camera

import com.mira.capture.*

import android.content.Context
import android.graphics.Bitmap
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureResult
import android.media.Image
import android.os.ParcelFileDescriptor
import android.util.Log
import dalvik.system.InMemoryDexClassLoader
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.nio.ByteBuffer
import java.util.function.Consumer

/** N7 Java and JNI are compiled into Mira. Only the upstream sharpness Smali needs a loader. */
internal object SrEngine {
    private const val TAG = "MiraEngine"
    private lateinit var loader: ClassLoader

    fun init(context: Context) {
        val dex = context.assets.open("sharpness.dex").use { it.readBytes() }
        loader = InMemoryDexClassLoader(arrayOf(ByteBuffer.wrap(dex)),
            context.applicationInfo.nativeLibraryDir, context.classLoader)
    }

    fun prewarm(context: Context, night: Boolean) {
        val resources=QueuePolicy.measure(context)
        if(resources.threads<2 || resources.thermal>=2 || JobStore.list().isNotEmpty())return
        if(night)NightNet.warm(context)
        else N7Htp.prewarm(context.applicationContext){ Log.i(TAG,"Preview backend: ${it.reason}") }
    }

    private fun type(name: String) = loader.loadClass("com.prismraw.camera.$name")
    private fun Any.field(name: String): Any =
        javaClass.getDeclaredField(name).apply { isAccessible = true }.get(this)!!

    private fun create(name: String, vararg args: Any?): Any =
        type(name).declaredConstructors.single().apply { isAccessible = true }.newInstance(*args)

    private fun call(owner: Any, name: String, vararg args: Any?): Any? {
        val clazz = if (owner is String) type(owner) else owner.javaClass
        val method = clazz.declaredMethods.single { it.name == name && it.parameterCount == args.size }
        method.isAccessible = true
        try {
            return method.invoke(if (owner is String) null else owner, *args)
        } catch (e: InvocationTargetException) {
            throw e.targetException
        }
    }

    data class Exposure(val ns: Long, val iso: Int, val untrimmed: AutoExposure?) {
        fun scale(first: FrameMeta): Float = if (untrimmed == null) 1f else
            untrimmed.ratioTo(first.exposureNs, first.iso)
                .coerceIn(1.0, Math.pow(2.0, 2.0 / 3)).toFloat()
    }

    fun exposure(lens: Lens, ns: Long, iso: Int, pixels: IntArray, night:Boolean=false): Exposure {
        val times = lens.exposureRange ?: return Exposure(ns, iso, null)
        val isos = lens.isoRange ?: return Exposure(ns, iso, null)
        val diagonal = Math.hypot(lens.sensorSize.width.toDouble(), lens.sensorSize.height.toDouble())
        val equivalent = if (diagonal > 0) (lens.focal * 43.27 / diagonal).toFloat() else 24f
        val limit=AutoExposure.handheldLimitNs(equivalent)
        val handheld=if(night)minOf(times.last,limit*2) else minOf(limit,BurstPolicy.limitNs(lens.focal35))
        val measured=AutoExposure.fromMeter(ns,iso,handheld,times.first,times.last,isos.first,isos.last)
        val full=if(night)measured.recoverN7Underexposure(ns,iso,handheld,isos.last) else measured
        val shot = full.withHighlightHeadroom(AutoExposure.n7HighlightScale(pixels), times.first, isos.first)
        return Exposure(shot.shutterNs, shot.iso, full.takeIf { it.ratioTo(shot.shutterNs, shot.iso) > 1.0 })
    }

    fun score(image: Image, sensor: CameraCharacteristics, result: CaptureResult): DoubleArray {
        val scores = DoubleArray(12)
        val white = result.get(CaptureResult.SENSOR_DYNAMIC_WHITE_LEVEL)
            ?: sensor.get(CameraCharacteristics.SENSOR_INFO_WHITE_LEVEL)
        val frame = create("JsrSfBurst\$Frame", image, null)
        call("N7Sharpness", "score", frame,
            sensor.get(CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT), white, scores)
        return scores
    }

    data class Selection(val indices: IntArray, val sharpness: FloatArray)

    fun rank(scores: Array<DoubleArray>): Selection {
        require(scores.size in BurstPolicy.range)
        val ranked = call("N7Sharpness", "rank", scores)!!
        val indices = ranked.field("indices") as IntArray
        validateSelection(scores.size, indices)
        val values = ranked.field("scores") as DoubleArray
        val sharpness = FloatArray(indices.size) { i ->
            values[indices[i]].takeIf { it.isFinite() && it >= 0 }?.coerceAtMost(2.0)?.toFloat() ?: 1f
        }
        return Selection(indices, sharpness)
    }

    data class Result(val jpeg: File?, val dng: File?, val width: Int, val height: Int, val frames: Int, val registered: Int)

    private fun decode(dir: File, index: Int, source: Int): N7Job.Decoded {
        val dng = File(dir, "input$source.dng")
        val prefix = File(dir, index.toString()).path
        if (index == 0) {
            val reference = File(dir, "0.dng")
            // The worker only reads the reference. Drop any old link before copying.
            if (reference.exists()) check(reference.delete())
            try { java.nio.file.Files.createLink(reference.toPath(), dng.toPath()) }
            catch (_: Exception) { dng.copyTo(reference, bufferSize = 262144) }
        } else {
            val levels = File("$prefix.levels")
            if (levels.exists()) check(levels.delete())
            if (N7Job.COMPACT) {
                N7Job.compactRaw(dng.path, prefix)?.let {
                    val meta = JSONObject(it)
                    val phase = meta.getJSONArray("phase")
                    return N7Job.Decoded(meta, IntArray(4) { i -> phase.getInt(i) }, meta.getJSONArray("classic"))
                }
                if (levels.exists()) check(levels.delete())
            }
        }
        return ParcelFileDescriptor.open(dng, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            val handle = NativeRaw.open(fd.fd)
            try {
                val meta = JSONObject(NativeRaw.metadata(handle))
                val cfa = NativeRaw.n7Mosaic(handle, "$prefix.f32", "$prefix.u8", "$prefix.u16")
                N7Job.Decoded(meta, cfa, JSONArray(NativeRaw.classicSpec(handle)))
            } finally {
                NativeRaw.close(handle)
            }
        }
    }

    private fun decodeBurst(context:Context,job: RawJob, update: (Float, String) -> Unit): List<N7Job.Decoded> {
        val pool = Executors.newFixedThreadPool(QueuePolicy.measure(context).threads)
        try {
            val tasks = job.indices.mapIndexed { i, source ->
                pool.submit<N7Job.Decoded> { decode(job.dir, i, source) }
            }
            return tasks.mapIndexed { i, task ->
                job.checkRunning()
                val decoded = task.get()
                update(0.2f * (i + 1) / tasks.size, "解码中")
                decoded
            }
        } finally {
            pool.shutdownNow()
            var interrupted = false
            while (!pool.isTerminated) {
                try { pool.awaitTermination(1, TimeUnit.SECONDS) }
                catch (_: InterruptedException) { interrupted = true }
            }
            if (interrupted) Thread.currentThread().interrupt()
        }
    }

    // Night 601750 clips luminance to white before its exposure LUT. For
    // an out-of-range meter, normalize only the JPEG matrix, and compensate
    // in the LUT. Preserve the sensor raster and effective DNG exposure.
    private inline fun renderNight(dir: File, stops: Int, matrix: DoubleArray,
                                   run: (DoubleArray) -> DoubleArray): DoubleArray {
        if (stops == 0) return run(matrix)
        require(stops in 1..16)
        val factor = 1 shl stops
        val transform = DoubleArray(matrix.size) { matrix[it] / factor }
        return java.io.RandomAccessFile(File(dir,"n7-render.bin"),"rw").use { file ->
            val bits = file.readInt()
            val gain = Float.fromBits(Integer.reverseBytes(bits))
            try {
                file.seek(0)
                file.writeInt(Integer.reverseBytes((gain * factor).toRawBits()))
                run(transform).also { it[21] = it[21] / factor }
            } finally {
                file.seek(0)
                file.writeInt(bits)
            }
        }
    }

    fun merge(context: Context, job: RawJob, update: (Float, String) -> Unit): Result {
        val dir = job.dir
        require(job.frames in BurstPolicy.range &&
            (0 until job.frames).all { File(dir, "input$it.dng").length() > 0 }) { "缺少 RAW 帧，预期 ${job.frames} 帧" }
        val order=job.indices
        val night=job.settings.night
        val flag=File(dir,"night.flag")
        if(night){
            require(order.contentEquals(BurstPolicy.nightOrder(job.frames)))
            check(flag.createNewFile() || flag.isFile)
        }else if(flag.exists())check(flag.delete())
        validateSelection(job.frames, order)
        check(dir.usableSpace > BurstPolicy.workspace(job.width.toLong() * job.height, order.size, job.settings.output.raw)) { "临时空间不足" }
        Log.i(TAG, "Captured ${job.frames}, ${job.settings.modeLabel} order ${order.contentToString()}")
        val progress=N7Job.Progress{done,total->
            when {
                total>0 -> update(.32f+.6f*done/total,if(night)"夜景合成" else "超分重建")
                done == -3 -> update(.30f,"估算噪声")
            }
        }
        val engine=N7Job(progress,dir)
        val fallback = Consumer<N7Htp.Fallback> { Log.w(TAG, "Backend fallback: ${it.reason}") }
        val kernel = File(dir, "kernels.cl")
        update(.005f,"准备处理引擎")
        if(!night){
            context.assets.open("n7v5/kernels.cl").use { input -> kernel.outputStream().use { input.copyTo(it) } }
            N7Job.warm(kernel)
            N7Htp.prewarm(context.applicationContext, fallback)
        }
        val noise = FloatArray(order.size * 8)
        val frames = JSONArray()
        val inputs = decodeBurst(context,job, update)
        val reference = inputs.first()
        val width = reference.width
        val height = reference.height
        val flip = reference.flip
        val phase = reference.phase
        val matrix = DngColor.cameraToSrgb(reference.metadata, EditRecipe())
        var iso = 0
        for ((i, decoded) in inputs.withIndex()) {
            check(decoded.width == width && decoded.height == height &&
                decoded.flip == flip && phase.contentEquals(decoded.phase))
            val sensitivity = FrameSidecar.read(File(dir, "f${order[i]}.json")).iso
            if (i == 0) iso = sensitivity
            N7Job.writeNoise(noise, i * 8, sensitivity)
            frames.put(decoded.classic)
        }
        val compact = inputs.indices.count { File(dir, "$it.levels").isFile }
        Log.i(TAG, "Compact auxiliary frames $compact/${order.size - 1}")
        val spec = JSONObject().put("width", width).put("height", height).put("iso", iso)
            .put("cfa", JSONArray(phase)).put("frames", frames)
            .put("renderExposureScale", job.renderScale.toDouble()).put("measureNoise", true)
        if (!job.settings.manualExposure) {
            spec.put("autoEv", job.settings.ev.toDouble()).put("cameraToSrgb", JSONArray(matrix))
        }
        job.checkRunning()
        NativeAlignment.prepare(dir, spec, job.sharpness)
        update(0.22f, "对齐中")
        val matcher = NativeAlignment.start(context, dir)
        try {
            engine.prepare(matcher, reference, noise)
            job.checkRunning()
            val factor=if(night)1 else 2
            val w=factor*width
            val h=factor*height
            val registered: Int
            val format = if (job.settings.filtered) com.mira.capture.OutputFormat.RAW else job.settings.output
            // Film reads the N7 raster directly. Only JTL needs additional TIFF tags.
            val packRaw = format.raw && job.settings.look.film < 0
            val stats: DoubleArray
            // Night writes an oriented JPEG bitmap and a sensor-order RGB16 raster.
            val turned=night && flip in 5..6
            val bitmap=Bitmap.createBitmap(if(turned)h else w,if(turned)w else h,Bitmap.Config.ARGB_8888)
            val jpeg=if(format.jpeg)File(dir,"result.jpg") else null
            var writer:LinearDng.Writer?=null
            try {
                update(.24f,if(night)"准备夜景引擎" else "准备超分引擎")
                if(night){
                    stats=NightNet.load(context.applicationContext).use{net->
                        update(.27f,"等待配准")
                        engine.finishPreparation()
                        job.checkRunning()
                        update(.32f,"准备夜景合成")
                        val stops=if(job.settings.manualExposure)0 else flag.readText().toInt()
                        renderNight(dir,stops,matrix){transform->
                            net.run(dir,width,height,flip,phase,noise,transform,job.renderScale,bitmap,progress)
                        }
                    }
                }else{
                    val inference=N7Htp.openJob(context.applicationContext,fallback)
                    try {
                        update(.27f,"等待配准")
                        Log.i(TAG, "Backend ${inference.backend()}, raw ${width}x$height flip=$flip")
                        stats=inference.fuse {
                            engine.runNative(inference,kernel.path,dir.path,width,height,
                                0,phase,noise,matrix,job.renderScale,bitmap,320,false,context.assets)
                        }
                    } finally {inference.releaseAfterFusion()}
                }
                job.checkRunning()
                registered = stats[14].toInt()
                Log.i(TAG, "Native complete, registered=${stats.getOrNull(14)}, tiles=${stats.getOrNull(7)}, ${w}x$h")
                update(0.94f, "编码中")
                if(packRaw)LinearDng.preview(bitmap,dir,if(night)flip else null)
                // The DNG worker only reads the completed raster and thumbnail.
                // It can encode independent 16-bit tiles while Skia writes JPEG.
                if(packRaw && jpeg!=null && QueuePolicy.measure(context).threads>1)
                    writer=LinearDng.start(context,job,w,h,phase,stats)
                if(jpeg!=null){
                    val profile=context.assets.open("srgb.icc").use{it.readBytes()}
                    N7Job.encodeJpeg(bitmap,jpeg,95,profile)
                }
            } catch(e:Throwable){
                writer?.close()
                throw e
            } finally {
                bitmap.recycle()
            }
            val dng=if(packRaw){
                (writer?:LinearDng.start(context,job,w,h,phase,stats)).use{
                    job.checkRunning()
                    update(.96f,"封装 RAW")
                    it.finish()
                }
            }else null
            if (job.settings.filtered || format.raw) {
                File(dir, "develop.json").writeText(JSONObject()
                    .put("offset", stats[17].toLong()).put("black", stats[18])
                    .put("scale", stats[19]).put("phase", JSONArray(phase))
                    .put("meta", reference.metadata).toString())
            }
            return Result(jpeg, dng, w, h, job.frames, registered)
        } finally {
            engine.stopAlignment()
        }
    }
}
