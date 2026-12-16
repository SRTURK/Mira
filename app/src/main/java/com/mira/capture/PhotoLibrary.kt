package com.mira.capture

import android.app.Activity
import android.content.ContentUris
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.graphics.Matrix
import android.net.Uri
import android.provider.MediaStore
import android.widget.ImageView
import java.util.concurrent.Executors

internal data class Photo(val uri: Uri, val name: String) {
    val raw = name.endsWith(".dng", true)
}

internal class PhotoLibrary(private val activity: Activity) {
    private val resolver = activity.contentResolver
    private val worker = Executors.newSingleThreadExecutor()
    private val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    @Volatile private var ticket = 0

    fun close() {
        ticket++
        worker.shutdownNow()
    }

    private fun <T> request(load: () -> T, show: (T?) -> Unit) {
        val id = ++ticket
        worker.execute {
            if (ticket != id) return@execute
            val value = try { load() } catch (e: Exception) {
                android.util.Log.w("MiraAlbum", "MediaStore", e)
                null
            }
            activity.runOnUiThread {
                if (ticket == id && !activity.isFinishing && !activity.isDestroyed) show(value)
            }
        }
    }

    private fun query(firstOnly: Boolean): List<Photo> {
        val list = mutableListOf<Photo>()
        val columns = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME)
        val filter = "owner_package_name=? AND is_pending=0 AND relative_path=?"
        val args = arrayOf(activity.packageName, "DCIM/Camera/")
        checkNotNull(resolver.query(images, columns, filter, args, "datetaken DESC, _id DESC")).use {
            while (it.moveToNext()) {
                val name = it.getString(1) ?: continue
                if (!name.endsWith(".jpg", true) && !name.endsWith(".dng", true)) continue
                list.add(Photo(ContentUris.withAppendedId(images, it.getLong(0)), name))
                if (firstOnly) break
            }
        }
        return list
    }

    fun list(show: (List<Photo>?) -> Unit) = request({ query(false) }, show)

    fun delete(photo: Photo, done: (Boolean?) -> Unit) =
        request({ resolver.delete(photo.uri, null, null) == 1 }, done)

    fun cover(view: ImageView) {
        request({ query(true).firstOrNull()?.let { decode(it, 240)?.bitmap } }) { bitmap ->
            if (bitmap == null) {
                view.scaleType = ImageView.ScaleType.CENTER
                view.setImageResource(R.drawable.album)
            } else {
                view.scaleType = ImageView.ScaleType.CENTER_CROP
                view.setImageBitmap(bitmap)
            }
        }
    }

    data class Preview(val bitmap: Bitmap, val width: Int, val height: Int, val angle: Int)

    fun preview(photo: Photo, show: (Preview?) -> Unit) = request({ decode(photo, 3072) }, show)

    @Suppress("DEPRECATION")
    fun region(photo: Photo, area: Rect, sample: Int, show: (Bitmap?) -> Unit) {
        val current = ticket + 1
        request({
            checkNotNull(resolver.openFileDescriptor(photo.uri, "r")).use { fd ->
                if (photo.raw) {
                    android.os.ParcelFileDescriptor.AutoCloseInputStream(fd).use { input ->
                        val raw = MiraRaw(input.channel)
                        val colors = raw.region(area.left, area.top, area.right, area.bottom, sample) {
                            current != ticket
                        } ?: return@request null
                        Bitmap.createBitmap(colors, (area.width()+sample-1)/sample,
                            (area.height()+sample-1)/sample, Bitmap.Config.ARGB_8888)
                    }
                } else {
                    val decoder = checkNotNull(BitmapRegionDecoder.newInstance(fd.fileDescriptor, false))
                    try {
                        decoder.decodeRegion(area, BitmapFactory.Options().apply { inSampleSize = sample })
                    } finally {
                        decoder.recycle()
                    }
                }
            }
        }, show)
    }

    private fun decode(photo: Photo, limit: Int): Preview? {
        var width: Int
        var height: Int
        var angle = 0
        var start = 0L
        val fd = checkNotNull(resolver.openFileDescriptor(photo.uri, "r"))
        val bitmap = android.os.ParcelFileDescriptor.AutoCloseInputStream(fd).use { input ->
            if (photo.raw) {
                val raw = MiraRaw(input.channel)
                angle = raw.angle
                start = raw.previewOffset
                require(start in 1 until input.channel.size())
                width = raw.width
                height = raw.height
            } else {
                val exif = android.media.ExifInterface(fd.fileDescriptor)
                angle = PhotoOrientation.degrees(exif.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1))
                width = 0
                height = 0
            }
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true; inSampleSize = 1 }
            input.channel.position(start)
            BitmapFactory.decodeStream(input, null, options)
            if (!photo.raw) {
                width = options.outWidth
                height = options.outHeight
            }
            options.inJustDecodeBounds = false
            while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > limit)
                options.inSampleSize = options.inSampleSize * 2
            input.channel.position(start)
            BitmapFactory.decodeStream(input, null, options)
        } ?: return null
        val rotated = if (angle == 0) bitmap else Bitmap.createBitmap(bitmap, 0, 0,
            bitmap.width, bitmap.height, Matrix().apply { setRotate(angle.toFloat()) }, true)
        return Preview(rotated, width, height, angle)
    }
}
