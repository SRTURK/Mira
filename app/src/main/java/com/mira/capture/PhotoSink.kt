package com.mira.capture

import com.prismraw.camera.SrEngine

import android.content.ContentValues
import android.content.Context
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

internal object PhotoSink {
    fun save(context: Context, job: RawJob, result: SrEngine.Result, elapsedMs:Long=0L): Uri? {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(job.id))
        val suffixLook=if(context.getSharedPreferences("capture",Context.MODE_PRIVATE).getBoolean("suffix",true)) job.settings.look else Look.NONE
        val name = uniqueName("IMG_$stamp", suffixLook) { exists(context, it) }
        val resolver = context.contentResolver
        val pending = mutableListOf<Uri>()
        try {
            fun stage(file: File, suffix: String, mime: String) {
                check(file.length() > 0)
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, "$name.$suffix")
                    put(MediaStore.Images.Media.MIME_TYPE, mime)
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_DCIM + "/Camera")
                    put(MediaStore.Images.Media.DATE_TAKEN, job.id)
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("无法创建相册文件")
                pending.add(uri)
                checkNotNull(resolver.openOutputStream(uri)).use { out ->
                    file.inputStream().use { check(it.copyTo(out, 256 * 1024) == file.length()) }
                }
            }
            result.dng?.let { stage(it, "dng", "image/x-adobe-dng") }
            result.jpeg?.let {
                writeExif(it, job, result)
                stage(it, "jpg", "image/jpeg")
            }
            val ready = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            for (uri in pending) check(resolver.update(uri, ready, null, null) == 1)
            runCatching { ShotInfo.save(context,job,result,elapsedMs,pending) }
                .onFailure { android.util.Log.w("MiraSave","Photo details unavailable") }
            return pending.last()
        } catch (e: Exception) {
            android.util.Log.e("MiraSave", "Publication failed", e)
            pending.forEach { runCatching { resolver.delete(it, null, null) } }
            return null
        }
    }

    // Name only the published photo. The upload container keeps its original name.
    internal fun uniqueName(base: String, look: Look, exists: (String) -> Boolean): String {
        val suffix = suffix(look)
        var n = 0
        while (true) {
            val candidate = if (n == 0) base + suffix else "${base}_$n$suffix"
            if (!exists("$candidate.jpg") && !exists("$candidate.dng")) return candidate
            n++
        }
    }
    fun suffix(look:Look) = when (look) {
            Look.NONE -> ""
            Look.MOMENT_M9 -> "_MomentM9"
            Look.M9 -> "_LeicaM9"
            Look.M10R -> "_LeicaM10-R"
            Look.GOLD -> "_Gold200"
            Look.EKTAR -> "_Ektar100"
            Look.PORTRA -> "_Portra400"
            Look.PRO -> "_Pro400H"
        }
    private fun exists(context: Context, displayName: String): Boolean {
        val projection = arrayOf(MediaStore.Images.Media._ID)
        val selection = "${MediaStore.Images.Media.DISPLAY_NAME}=? AND ${MediaStore.Images.Media.RELATIVE_PATH}=?"
        val args = arrayOf(displayName, Environment.DIRECTORY_DCIM + "/Camera/")
        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, projection, selection, args, null
        )?.use { return it.moveToFirst() }
        return false
    }

    private fun writeExif(jpeg: File, job: RawJob, result: SrEngine.Result) {
        try {
            val e = ExifInterface(jpeg.absolutePath)
            val meta = FrameSidecar.read(File(job.dir, "f${job.indices.first()}.json"))
            val iso = meta.iso
            val exposureNs = meta.exposureNs
            e.setAttribute(ExifInterface.TAG_MAKE, Build.MANUFACTURER)
            e.setAttribute(ExifInterface.TAG_MODEL, Build.MODEL ?: "Android")
            e.setAttribute(ExifInterface.TAG_SOFTWARE, "Mira 2.6")
            e.setAttribute(ExifInterface.TAG_DATETIME, SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(Date(job.shotTime)))
            e.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(Date(job.shotTime)))
            if(result.frames>0)e.setAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION,
                (if(job.settings.night)"Night 601750, " else "")+"${result.frames} frames, ${result.registered} registered")
            val nativeNight=job.settings.night && !job.settings.filtered && job.sourceUri==null
            val swap=nativeNight && job.orientation%180!=0
            e.setAttribute(ExifInterface.TAG_ORIENTATION, (if(nativeNight || job.settings.look.usesJtl || job.settings.look.moment) ExifInterface.ORIENTATION_NORMAL else PhotoOrientation.tag(job.orientation)).toString())
            if (iso > 0) e.setAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS, iso.toString())
            if (exposureNs > 0) {
                e.setAttribute(ExifInterface.TAG_EXPOSURE_TIME, (exposureNs / 1e9).toString())
            }
            if (job.focal35 > 0) e.setAttribute(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, job.focal35.toString())
            if (job.aperture > 0f) {
                e.setAttribute(ExifInterface.TAG_F_NUMBER, String.format(Locale.US, "%.1f", job.aperture))
            }
            e.setAttribute(ExifInterface.TAG_WHITE_BALANCE, if (job.settings.kelvin == null) "0" else "1")
            e.setAttribute(ExifInterface.TAG_COLOR_SPACE, "1")
            e.setAttribute(ExifInterface.TAG_PIXEL_X_DIMENSION, (if(swap)result.height else result.width).toString())
            e.setAttribute(ExifInterface.TAG_PIXEL_Y_DIMENSION, (if(swap)result.width else result.height).toString())
            if (job.focalMm > 0f) {
                e.setAttribute(ExifInterface.TAG_FOCAL_LENGTH, "${(job.focalMm * 1000).roundToInt()}/1000")
            }
            e.saveAttributes()
        } catch (e: Exception) {
            android.util.Log.w("MiraExif", "EXIF write failed", e)
        }
    }

}
