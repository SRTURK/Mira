package com.mira.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import java.io.File

internal object LinearDng {
    // N7 rotates its display bitmap, but writes the linear raster in sensor coordinates.
    fun preview(bitmap: Bitmap, flip: Int, dir: File) {
        val swap = flip == 5 || flip == 6
        val scale = minOf(1f, 1024f / maxOf(bitmap.width, bitmap.height))
        val w = (bitmap.width * scale).toInt()
        val h = (bitmap.height * scale).toInt()
        val small = Bitmap.createBitmap(if (swap) h else w, if (swap) w else h, Bitmap.Config.ARGB_8888)
        try {
            Canvas(small).apply {
                translate(small.width / 2f, small.height / 2f)
                rotate(when (flip) { 5 -> 90f; 6 -> -90f; 3 -> 180f; else -> 0f })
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

    fun pack(context: Context, job: RawJob, width: Int, height: Int, phase: IntArray, stats: DoubleArray): File {
        val dir = job.dir
        val ref = FrameSidecar.read(File(dir, "f${job.indices.first()}.json"))
        val lib = context.applicationInfo.nativeLibraryDir
        val args = listOf("$lib/libMiraAlign.so", "dng", width, height,
            stats[17].toLong(), stats[18].toInt(), stats[19], stats[20].toInt(),
            stats[21], if (stats[24] > 0) 1 else 0, ref.iso, ref.exposureNs, job.aperture,
            job.focal35, phase.joinToString("")).map { it.toString() }
        val process = ProcessBuilder(args).directory(dir).redirectErrorStream(true).apply {
            environment()["LD_LIBRARY_PATH"] = lib
        }.start()
        val message = process.inputStream.bufferedReader().use { it.readText() }
        check(process.waitFor() == 0) { "DNG 封装失败 $message" }
        val out = File(dir, "linear.dng")
        check(out.length() > 0)
        android.util.Log.i("MiraDng", "$width x $height, ${out.length()} bytes")
        return out
    }
}
