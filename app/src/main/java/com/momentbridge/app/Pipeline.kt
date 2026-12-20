package com.momentbridge.app

import android.content.Context
import android.graphics.Bitmap
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** RAW in, 一瞬 container out. Shared by the UI and the debug entry points. */
object Pipeline {

    data class Result(
        val file: File,
        val width: Int,
        val height: Int,
        val decodeMs: Long,
        val resizeMs: Long,
        val packMs: Long,
        val bytes: Long,
    )

    fun convert(
        context: Context,
        raw: File,
        folder: File,
        ev: Float = 0f,
        half: Boolean? = null,
        centreX: Float = 0.5f,
        centreY: Float = 0.5f,
        portrait: Boolean? = null,
        zoom: Float = 1f,
        progress: (String) -> Unit = {},
    ): Result {
        val profile = context.assets.open("profile.bin").readBytes()
        val codec = context.assets.open("codec.bin").readBytes()

        progress("读取尺寸")
        val sizes = RawNative.probe(raw.absolutePath)
        val sourceWidth = sizes[0]
        val sourceHeight = sizes[1]
        val portraitFrame = portrait ?: (sourceHeight > sourceWidth)
        val outWidth = if (portraitFrame) 3072 else 4096
        val outHeight = if (portraitFrame) 4096 else 3072
        // The sensor buffer is always landscape: a portrait canvas is stored rotated
        // -90° and the container declares Orient=90 so the viewer turns it back.
        val mosaicAngle = if (portraitFrame) 3 else 0
        val orient = if (portraitFrame) 90 else 0

        progress("解码 RAW")
        var stamp = System.currentTimeMillis()
        val decoded = RawNative.decode(raw.absolutePath, half ?: RawNative.shouldDecodeHalf(sourceWidth), false)
        val decodeMs = System.currentTimeMillis() - stamp
        val buffer = decoded[2] as ByteBuffer
        val width = decoded[0] as Int
        val height = decoded[1] as Int

        progress("生成画布")
        stamp = System.currentTimeMillis()
        val canvas = RawNative.resize(buffer, width, height, outWidth, outHeight, false, ev, 0, centreX, centreY, zoom)
        val resizeMs = System.currentTimeMillis() - stamp
        // The decoded frame is no longer needed; freeing it here keeps a 61 MP
        // source from competing with the cover bitmap below.
        RawNative.release(buffer)

        val now = Calendar.getInstance()
        val name = "IMG_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(now.time) + ".jpg"
        val dateTime = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(now.time)
        val subSeconds = String.format(Locale.US, "%03d", now.get(Calendar.MILLISECOND))

        val meta = Meta(profile).rewrite(
            mapOf(
                1 to (name.toByteArray(Charsets.US_ASCII) + 0x00.toByte()),
                11 to if (portraitFrame) byteArrayOf(0x5A) else null,
            ),
        )

        progress("封装 M9")
        stamp = System.currentTimeMillis()
        val packed = Mosaic.packCanvas(canvas, outWidth, outHeight, Meta(meta), mosaicAngle)
        val payload = Container.crypt(packed, name, codec)
        val packMs = System.currentTimeMillis() - stamp

        progress("生成封面")
        val level = Container.brightness(canvas, outWidth, outHeight)
        val cover = Container.previewBitmap(canvas, outWidth, outHeight)
        val coverJpeg = java.io.ByteArrayOutputStream().use { stream ->
            cover.compress(Bitmap.CompressFormat.JPEG, 94, stream)
            stream.toByteArray()
        }
        val thumbJpeg = java.io.ByteArrayOutputStream().use { stream ->
            val scale = 320f / maxOf(cover.width, cover.height)
            val thumb = Bitmap.createScaledBitmap(
                cover,
                maxOf(1, (cover.width * scale).toInt()),
                maxOf(1, (cover.height * scale).toInt()),
                true,
            )
            thumb.compress(Bitmap.CompressFormat.JPEG, 82, stream)
            stream.toByteArray()
        }

        RawNative.release(canvas)
        progress("写出容器")
        // EXIF describes the stored JPEG (the preview), matching the desktop writer.
        val exif = Exif.build(cover.width, cover.height, dateTime, subSeconds, thumbJpeg)
        folder.mkdirs()
        val target = File(folder, name)
        Container.write(target, name, coverJpeg, outWidth, outHeight, orient, payload, meta, exif, thumbJpeg, level)
        cover.recycle()
        return Result(target, outWidth, outHeight, decodeMs, resizeMs, packMs, target.length())
    }
}
