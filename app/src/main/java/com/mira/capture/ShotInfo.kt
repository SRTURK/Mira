package com.mira.capture

import android.content.Context
import android.media.ExifInterface
import android.net.Uri
import android.text.format.Formatter
import android.util.AtomicFile
import com.prismraw.camera.SrEngine
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

internal data class ShotInfo(
    val width:Int, val height:Int, val rotation:Int, val iso:Int, val ns:Long, val focal:Float,
    val equivalent:Int, val aperture:Float, val frames:Int, val registered:Int, val elapsed:Long,
    val time:Long, val bytes:Long, val look:Look, val night:Boolean=false
){
    fun details(context:Context,photo:Photo):List<Pair<String,String>> = buildList {
        if(time>0)add("拍摄时间" to SimpleDateFormat("yyyy.MM.dd   HH:mm:ss",Locale.US).format(Date(time)))
        if(width>0 && height>0)add("分辨率" to if(rotation%180==0)"$width × $height" else "$height × $width")
        if(bytes>0)add("文件大小" to Formatter.formatFileSize(context,bytes))
        if(equivalent>0 || focal>0)add("焦距" to buildString{
            if(focal>0)append(String.format(Locale.US,"%.1f mm",focal))
            if(equivalent>0){if(isNotEmpty())append("  ·  ");append("等效 $equivalent mm")}
        })
        val exposure=listOfNotNull(
            if(aperture>0)String.format(Locale.US,"ƒ/%.1f",aperture) else null,
            if(ns<=0)null else if(ns>=1000000000L)String.format(Locale.US,"%.1f s",ns/1e9)
                else "1/"+(1e9/ns).roundToInt()+" s",
            if(iso>0)"ISO $iso" else null
        )
        if(exposure.isNotEmpty())add("曝光" to exposure.joinToString("    "))
        if(!photo.raw)add("滤镜" to look.title)
        if(frames>0)add("采集" to when {
            frames==1->"单帧"
            night->"夜景  ·  $frames 帧"
            registered>0->"$frames 帧  ·  合成 $registered 帧"
            else->"$frames 帧"
        })
        if(elapsed>0)add("处理用时" to String.format(Locale.US,"%.1f 秒",elapsed/1000f))
    }
    companion object {
        fun links(context:Context)=context.getSharedPreferences("originals",Context.MODE_PRIVATE)
        private fun record(context:Context,uri:Uri):AtomicFile{
            val dir=File(context.filesDir,"photos").apply{mkdirs()}
            return AtomicFile(File(dir,android.content.ContentUris.parseId(uri).toString()+".json"))
        }
        fun remove(context:Context,uri:Uri){
            record(context,uri).delete()
            links(context).edit().remove(uri.lastPathSegment).apply()
        }
        fun save(context:Context,job:RawJob,result:SrEngine.Result,ms:Long,uris:List<Uri>){
            val ref=runCatching{FrameSidecar.read(File(job.dir,"f"+job.indices.first()+".json"))}.getOrNull()
            val data=JSONObject().put("w",result.width).put("h",result.height)
                .put("look",job.settings.look.name).put("ms",ms).put("time",job.shotTime)
                .put("iso",ref?.iso).put("ns",ref?.exposureNs).put("angle",job.orientation)
                .put("frames",result.frames).put("registered",result.registered).put("night",job.settings.night)
                .put("focal",job.focalMm.toDouble()).put("eq",job.focal35).put("f",job.aperture.toDouble())
            for((i,uri) in uris.withIndex()){
                val raw=result.dng!=null && i==0
                val item=JSONObject(data.toString())
                if(raw && job.settings.multiFrame){
                    val spec=File(job.dir,"develop.json")
                    val render=File(job.dir,"n7-render.bin")
                    if(spec.isFile && render.isFile){
                        val obj=JSONObject(spec.readText()).put("offset",0)
                        item.put("linear",obj)
                        item.put("gain",java.nio.ByteBuffer.wrap(render.inputStream().use{
                            java.io.DataInputStream(it).run { ByteArray(4).also{b->readFully(b)} }
                        }).order(java.nio.ByteOrder.LITTLE_ENDIAN).float.toDouble())
                    }
                }
                if(!raw && (job.settings.look.usesJtl || job.settings.look.moment))item.put("angle",0)
                val file=record(context,uri)
                val stream=file.startWrite()
                try{stream.write(item.toString().toByteArray());file.finishWrite(stream)}
                catch(e:Exception){file.failWrite(stream);throw e}
                if(!raw && job.sourceUri!=null)links(context).edit().putString(uri.lastPathSegment,job.sourceUri).apply()
            }
        }
        fun stored(context:Context,uri:Uri)=runCatching{
            JSONObject(record(context,uri).readFully().toString(Charsets.UTF_8))
        }.getOrNull()
        fun read(context:Context,photo:Photo):ShotInfo {
            val uri=photo.uri
            val info=stored(context,uri)
            context.contentResolver.openFileDescriptor(uri,"r")!!.use{fd->
                val exif=runCatching{ExifInterface(fd.fileDescriptor)}.getOrNull()
                fun n(key:String,tag:String)=info?.optInt(key)?:exif?.getAttributeInt(tag,0)?:0
                fun decimal(key:String,tag:String)=
                    (info?.optDouble(key,0.0)?:exif?.getAttributeDouble(tag,0.0)?:0.0).toFloat()
                val text=exif?.getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION).orEmpty()
                val counts=Regex("([0-9]+) frames(?:, ([0-9]+) registered)?").find(text)?.groupValues
                val linear=if(photo.raw && info==null)runCatching{
                    context.contentResolver.openFileDescriptor(uri,"r")!!.let{
                        android.os.ParcelFileDescriptor.AutoCloseInputStream(it).use{stream->MiraRaw(stream.channel)}
                    }
                }.getOrNull() else null
                return ShotInfo(linear?.width?:n("w",ExifInterface.TAG_IMAGE_WIDTH),
                    linear?.height?:n("h",ExifInterface.TAG_IMAGE_LENGTH),
                    linear?.angle?:info?.optInt("angle")?:PhotoOrientation.degrees(n("angle",ExifInterface.TAG_ORIENTATION)),
                    n("iso",ExifInterface.TAG_ISO_SPEED_RATINGS),
                    info?.optLong("ns")?:((exif?.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME,0.0)?:0.0)*1e9).toLong(),
                    decimal("focal",ExifInterface.TAG_FOCAL_LENGTH),n("eq",ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM),
                    decimal("f",ExifInterface.TAG_F_NUMBER),info?.optInt("frames")?:counts?.get(1)?.toIntOrNull()?:0,
                    info?.optInt("registered")?:counts?.get(2)?.toIntOrNull()?:0,info?.optLong("ms")?:0,
                    info?.optLong("time")?:photo.taken,fd.statSize,if(info==null)photo.look else Look.restore(info.optString("look")),
                    info?.optBoolean("night") ?: text.contains("Night 601750"))
            }
        }
    }
}
