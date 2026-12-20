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

internal data class Photo(val uri: Uri, val name: String, val job: RawJob?=null, val taken: Long=0,
    val companionRaw:Photo?=null,val original:Uri?=null) {
    val raw = name.endsWith(".dng", true)
    val negative get()=if(raw)this else companionRaw
    val stem get()=name.substringBeforeLast('.')
    val look get()=Look.entries.firstOrNull { it!=Look.NONE && stem.endsWith(PhotoSink.suffix(it)) } ?: Look.NONE
    companion object {
        fun group(files:List<Photo>):List<Photo>{
            val byName=files.filter{it.raw}.associateBy{it.stem}
            val paired=files.filter{!it.raw}.mapTo(hashSetOf()){it.stem}
            return files.mapNotNull{photo->
                when{
                    photo.raw && photo.stem in paired->null
                    photo.raw->photo
                    else->photo.copy(companionRaw=byName[photo.stem])
                }
            }
        }
    }
}

internal class PhotoLibrary(private val activity: Activity) {
    private var rawStream:java.io.InputStream?=null
    private var rawView:Pair<Uri,MiraRaw>?=null
    private var decoder: Pair<Uri, BitmapRegionDecoder>? = null
    private val thumbs = object:android.util.LruCache<String,Bitmap>(6*1024*1024) {
        override fun sizeOf(key:String,value:Bitmap)=value.allocationByteCount
    }
    private fun thumbnail(photo:Photo,limit:Int):Bitmap? {
        val key="$limit:"+photo.uri+":"+photo.taken
        thumbs.get(key)?.let{return it}
        val bitmap=if(photo.job!=null) BitmapFactory.decodeFile(java.io.File(photo.job.dir,"thumb.jpg").path)
            else decode(photo,limit)?.bitmap
        if(bitmap!=null) thumbs.put(key,bitmap)
        return bitmap
    }
    private fun releaseDecoder() {
        decoder?.second?.recycle()
        decoder=null
        rawView=null
        runCatching { rawStream?.close() }
        rawStream=null
    }
    private var bayer:Pair<Uri,Bitmap>?=null
    private val resolver = activity.contentResolver
    private val worker = Executors.newSingleThreadExecutor()
    private val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    @Volatile private var ticket = 0

    fun close() {
        ticket++
        worker.execute { releaseDecoder(); bayer=null; thumbs.evictAll() }
        worker.shutdown()
    }

    private fun <T> request(load: () -> T, show: (T?) -> Unit) {
        if(worker.isShutdown)return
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
        val columns = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.DATE_TAKEN)
        val filter = "owner_package_name=? AND is_pending=0 AND relative_path=?"
        val args = arrayOf(activity.packageName, "DCIM/Camera/")
        checkNotNull(resolver.query(images, columns, filter, args, "datetaken DESC, _id DESC")).use {
            while (it.moveToNext()) {
                val name = it.getString(1) ?: continue
                if (!name.endsWith(".jpg", true) && !name.endsWith(".dng", true)) continue
                list.add(Photo(ContentUris.withAppendedId(images, it.getLong(0)), name, taken=it.getLong(2)))
                if (firstOnly) break
            }
        }
        if(firstOnly)return list
        val originals=list.filter { it.raw }.associateBy { it.uri.toString() }
        val links=ShotInfo.links(activity)
        return Photo.group(list).map { item ->
            val original=originals[links.getString(item.uri.lastPathSegment,null)]
            if(original==null)item else item.copy(original=original.uri)
        }
    }

    fun list(show: (List<Photo>?) -> Unit) = request({ query(false) }, show)

    fun delete(photo: Photo, done: (Boolean?) -> Unit) =
        request({
            (resolver.delete(photo.uri,null,null)==1).also { if(it)ShotInfo.remove(activity,photo.uri) }
        },done)

    fun cover(view: ImageView) {
        request({ query(true).firstOrNull()?.let { thumbnail(it,240) } }) { bitmap ->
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

    fun neighbor(photo: Photo, show: (Bitmap?) -> Unit) = request({ thumbnail(photo,1280) },show)

    @Synchronized fun batchThumb(photo:Photo)=decode(photo,512)?.bitmap
    fun details(photo:Photo,show:(ShotInfo?)->Unit)=request({ShotInfo.read(activity,photo)},show)
    fun preview(photo: Photo, show: (Preview?) -> Unit) = request({ decode(photo, 3072) }, show)

    @Suppress("DEPRECATION")
    fun region(photo: Photo, area: Rect, sample: Int, show: (Bitmap?) -> Unit) {
        val current = ticket + 1
        request({
            bayer?.takeIf{it.first==photo.uri}?.second?.let{
                return@request Bitmap.createBitmap(it,area.left,area.top,area.width(),area.height())
            }
            if (!photo.raw) {
                if (decoder?.first!=photo.uri) {
                    releaseDecoder()
                    resolver.openFileDescriptor(photo.uri,"r")!!.use { fd ->
                        decoder=photo.uri to checkNotNull(BitmapRegionDecoder.newInstance(fd.fileDescriptor,false))
                    }
                }
                return@request decoder!!.second.decodeRegion(area,BitmapFactory.Options().apply { inSampleSize=sample })
            }
            if(rawView?.first!=photo.uri){
                releaseDecoder()
                val fd=checkNotNull(resolver.openFileDescriptor(photo.uri,"r"))
                val input=android.os.ParcelFileDescriptor.AutoCloseInputStream(fd)
                rawStream=input
                rawView=photo.uri to MiraRaw(input.channel)
            }
            val colors=checkNotNull(rawView).second.region(area.left,area.top,area.right,area.bottom,sample){
                current!=ticket
            } ?: return@request null
            Bitmap.createBitmap(colors,(area.width()+sample-1)/sample,
                (area.height()+sample-1)/sample,Bitmap.Config.ARGB_8888)
        }, show)
    }

    private fun decode(photo: Photo, limit: Int): Preview? {
        if(decoder?.first!=photo.uri && rawView?.first!=photo.uri)releaseDecoder()
        if(bayer?.first!=photo.uri)bayer=null
        var width: Int
        var height: Int
        var angle = 0
        var start = 0L
        val fd = checkNotNull(resolver.openFileDescriptor(photo.uri, "r"))
        val bitmap = android.os.ParcelFileDescriptor.AutoCloseInputStream(fd).use { input ->
            if (photo.raw) {
                val raw=runCatching { MiraRaw(input.channel) }.getOrNull()
                if(raw==null){
                    val full=bayer?.takeIf{it.first==photo.uri}?.second?:
                        com.prismraw.camera.Develop.bayerPreview(fd.fd)
                    if(limit>1280) bayer=photo.uri to full
                    val ratio=minOf(1f,limit.toFloat()/maxOf(full.width,full.height))
                    val small=Bitmap.createScaledBitmap(full,(full.width*ratio).toInt(),(full.height*ratio).toInt(),true)
                    val preview=Preview(small,full.width,full.height,0)
                    if(limit<=1280 && small!==full && bayer?.second!==full)full.recycle()
                    return preview
                }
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
        if(rotated!==bitmap)bitmap.recycle()
        return Preview(rotated, width, height, angle)
    }
}
