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
    fun save(context: Context, job: RawJob, result: SrEngine.Result): Uri? {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(job.id))
        val name = uniqueName(context, "IMG_$stamp")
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
            return pending.last()
        } catch (e: Exception) {
            android.util.Log.e("MiraSave", "Publication failed", e)
            pending.forEach { runCatching { resolver.delete(it, null, null) } }
            return null
        }
    }

    private fun uniqueName(context: Context, base: String): String {
        var candidate = base
        var n = 1
        while (exists(context, "$candidate.jpg") || exists(context, "$candidate.dng")) {
            candidate = "${base}_${n}"
            n++
        }
        return candidate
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
            e.setAttribute(ExifInterface.TAG_SOFTWARE, "Mira 2.3")
            e.setAttribute(ExifInterface.TAG_DATETIME, SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(Date(job.id)))
            e.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(Date(job.id)))
            e.setAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION, "${result.frames} frames, ${result.registered} registered")
            e.setAttribute(ExifInterface.TAG_ORIENTATION, (if(job.settings.look.usesJtl) ExifInterface.ORIENTATION_NORMAL else PhotoOrientation.tag(job.orientation)).toString())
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
            e.setAttribute(ExifInterface.TAG_PIXEL_X_DIMENSION, result.width.toString())
            e.setAttribute(ExifInterface.TAG_PIXEL_Y_DIMENSION, result.height.toString())
            if (job.focalMm > 0f) {
                e.setAttribute(ExifInterface.TAG_FOCAL_LENGTH, "${(job.focalMm * 1000).roundToInt()}/1000")
            }
            e.saveAttributes()
        } catch (e: Exception) {
            android.util.Log.w("MiraExif", "EXIF write failed", e)
        }
    }

}
