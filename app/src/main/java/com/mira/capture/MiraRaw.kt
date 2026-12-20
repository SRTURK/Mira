package com.mira.capture

import java.io.File
import org.json.JSONObject
import org.json.JSONArray
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.pow

// Decoder for Mira's own LinearRaw layout (dng.cpp), not arbitrary camera DNGs.
internal class MiraRaw(private val file: FileChannel) {
    private val fileLength = file.size()
    private fun read(offset: Long, size: Int, into: ByteBuffer? = null): ByteBuffer {
        require(offset >= 0 && size in 1..1048576 && offset + size <= fileLength)
        val data = into ?: ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        data.clear()
        data.limit(size)
        while (data.hasRemaining()) check(file.read(data, offset + data.position()) > 0)
        data.flip()
        return data
    }

    private val header = read(0, minOf(file.size(), 1048576L).toInt())
    private fun directory(at: Int): Map<Int, Int> {
        val n = header.getShort(at).toInt() and 65535
        require(n <= 256)
        return (0 until n).associate {
            val pos = at + 2 + 12 * it
            (header.getShort(pos).toInt() and 65535) to header.getInt(pos + 8)
        }
    }

    private val main = directory(header.getInt(4))
    private val raw = directory(main.getValue(330))
    val width = raw.getValue(256)
    val height = raw.getValue(257)
    val angle = PhotoOrientation.degrees(main[274] ?: 1)
    val previewOffset = main.getValue(273).toLong() and 0xffffffffL
    private val across = (width + 511) / 512
    private val offsets = raw.getValue(324)
    private val lengths = raw.getValue(325)
    private fun ratio(pos: Int) = header.getInt(pos).toDouble() / header.getInt(pos + 4)
    private val black = ratio(raw.getValue(50714)).toInt()
    private val white = header.getInt(raw.getValue(50717))
    private val exposure = 2.0.pow(main[50730]?.let { ratio(it) } ?: 0.0)
    private val matrix = FloatArray(9)
    private val gamma = IntArray(4096) {
        val v = it / 4095.0
        (255 * (if (v <= .0031308) 12.92 * v else 1.055 * v.pow(1.0 / 2.4) - .055) + .5).toInt()
    }

    init {
        require(header.getInt(0) == 0x002a4949 && width in 1..65535 && height in 1..65535)
        require(raw[322] == 512 && raw[323] == 128 && raw[259] == 7 && white > black)
        // D50 XYZ to linear sRGB, following the camera's forward matrix and as-shot WB.
        val rgb = doubleArrayOf(3.13386,-1.61687,-.49061, -.97877,1.91614,.03345, .07195,-.22899,1.40524)
        val forward = main[50964] ?: main[50965]
        for (i in 0..2) for (j in 0..2) {
            val gain = exposure * 4095 / ((white - black) * ratio(main.getValue(50728) + 8*j))
            val value = if (forward != null) (0..2).sumOf { k ->
                rgb[3*i+k] * ratio(forward + 8*(3*k+j))
            } else if (i == j) 1.0 else 0.0
            matrix[3*i+j] = (gain * value).toFloat()
        }
    }

    // Stream one tile row at a time back into the same uint16 layout the local
    // film and JTL engines consume directly after a burst.
    @JvmOverloads
    fun restore(folder:File,saved:JSONObject?,threads:Int=1,tick:(Float)->Unit){
        require(width<=16384 && height<=16384 && width.toLong()*height<=100_000_000)
        val lanes=minOf(across,threads.coerceIn(1,3))
        val row=ByteBuffer.allocateDirect(width*128*6).order(ByteOrder.LITTLE_ENDIAN)
        val out=File(folder,"result.dng")
        val tmp=File(folder,"raster.part")
        // Workers fill disjoint columns in one shared row. Each owns its
        // compressed bytes, decoded shorts, and a separate buffer position.
        val decoders=Array(lanes){TileDecoder()}
        val columns=Array(lanes){row.asShortBuffer()}
        fun fill(y:Int,lines:Int,lane:Int){
            val dst=columns[lane]
            for(tx in lane until across step lanes){
                val src=decoders[lane].unpack(y/128*across+tx)
                val length=minOf(512,width-tx*512)*3
                for(j in 0 until lines){
                    dst.position((j*width+tx*512)*3)
                    dst.put(src,j*1536,length)
                }
            }
        }
        val pool=if(lanes>1)java.util.concurrent.Executors.newFixedThreadPool(lanes) else null
        try {
            tmp.outputStream().channel.use{channel->
                for(y in 0 until height step 128){
                    val lines=minOf(128,height-y)
                    if(pool==null)fill(y,lines,0)
                    else pool.invokeAll((0 until lanes).map{lane->
                        java.util.concurrent.Callable{fill(y,lines,lane)}
                    }).forEach{it.get()}
                    row.position(0);row.limit(lines*width*6)
                    while(row.hasRemaining())check(channel.write(row)>0)
                    tick((y+lines).toFloat()/height)
                }
            }
            check(tmp.length()==width.toLong()*height*6 && tmp.renameTo(out))
        }finally{
            pool?.shutdownNow()
            tmp.delete()
        }

        val entries=header.getInt(4)
        val shade=(0 until (header.getShort(entries).toInt() and 65535)).map { entries+2+12*it }
            .firstOrNull{(header.getShort(it).toInt() and 65535)==50740}
            ?.let { read(header.getInt(it+8).toLong(),header.getInt(it+4)).array() }
            ?.takeIf{it.size>16 && String(it,0,12,Charsets.US_ASCII)=="JCam\u0000N7Lens\u0001"}
        val phase=shade?.let{data->List(4){ data[12+it].toInt() }}?:listOf(0,1,1,2)
        require(phase.all { it in 0..3 })
        val gain=saved?.optDouble("gain",exposure)?:exposure
        val render=ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).putFloat(gain.toFloat())
        File(folder,"n7-render.bin").outputStream().use{
            it.write(render.array())
            if(shade!=null)it.write(shade,16,shade.size-16)
        }
        val spec=saved?.optJSONObject("linear") ?: JSONObject()
            .put("meta",cameraMetadata()).put("black",black).put("scale",white-black)
            .put("phase",JSONArray(phase))
        File(folder,"develop.json").writeText(spec.put("offset",0).toString())
    }

    // Older Mira files predate the capture record. Recover both illuminants
    // and the shot white point from their standard DNG tags.
    private fun cameraMetadata():JSONObject{
        fun array(tag:Int,n:Int,default:Double=0.0)=JSONArray(List(n){i->
            main[tag]?.let{ratio(it+8*i)}?:default
        })
        val profiles=JSONArray()
        for(i in 0..1)profiles.put(JSONObject().put("illuminant",main[50778+i]?:0)
            .put("color",array(50721+i,9)).put("calibration",array(50723+i,9))
            .put("forward",array(50964+i,9)))
        return JSONObject().put("profiles",profiles).put("neutral",array(50728,3))
            .put("analog",array(50727,3,1.0))
    }

    // SOF3 with predictor 1 and Mira's fixed five-bit category table.
    private inner class TileDecoder {
        private val encoded = ByteBuffer.allocate(1048576)
        private val pixels = ShortArray(512*128*3)
        fun unpack(index:Int): ShortArray {
            val offset = header.getInt(offsets + index*4).toLong() and 0xffffffffL
            val size = header.getInt(lengths + index*4)
            val bytes = read(offset, size, encoded).array()
            require(bytes[41] == 0xc3.toByte() && bytes[60] == 0xda.toByte())
            var pos = 73
            var bits = 0
            var count = 0
            for (i in pixels.indices) {
                while (count < 21 && pos < size - 2) {
                    val b = bytes[pos++].toInt() and 255
                    if (b == 255) require(bytes[pos++].toInt() == 0)
                    bits = (bits shl 8) or b
                    count += 8
                }
                count -= 5
                val n = (bits ushr count) and 31
                require(n <= 16 && count >= 0)
                val delta = when (n) {
                    0 -> 0
                    16 -> -32768
                    else -> {
                        count -= n
                        require(count >= 0)
                        val mask = (1 shl n) - 1
                        val code = (bits ushr count) and mask
                        if (code < (1 shl (n-1))) code - mask else code
                    }
                }
                val prev = when {
                    i % 1536 >= 3 -> pixels[i-3].toInt()
                    i >= 1536 -> pixels[i-1536].toInt()
                    else -> 32768
                }
                pixels[i] = (prev + delta).toShort()
            }
            return pixels
        }
    }

    // Cache only display pixels for 1:1 panning. A full 50 MP RGB16 raster never enters the heap.
    private val tiles=object:LinkedHashMap<Int,IntArray>(64,.75f,true) {
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<Int,IntArray>?)=size>48
    }
    private val viewer by lazy { TileDecoder() }

    fun region(left: Int, top: Int, right: Int, bottom: Int, sample: Int, cancelled: () -> Boolean): IntArray? {
        val stride = (right-left + sample-1) / sample
        val result = IntArray(stride * ((bottom-top + sample-1) / sample))
        val m = matrix
        for (ty in top/128..(bottom-1)/128) for (tx in left/512..(right-1)/512) {
            if (cancelled()) return null
            val index=ty*across+tx
            val x0 = tx*512
            val y0 = ty*128
            val begin=maxOf(left,x0)
            val end=minOf(right,x0+512)
            val first=maxOf(top,y0)
            val last=minOf(bottom,y0+128)
            val cached=if(sample==1)tiles[index] else null
            if(cached!=null){
                for(y in first until last){
                    val start=(y-y0)*512+begin-x0
                    cached.copyInto(result,(y-top)*stride+begin-left,start,start+end-begin)
                }
                continue
            }
            val pixels=viewer.unpack(index)
            for (y in first until last step sample) {
                var dst = ((y-top)/sample)*stride + (begin-left)/sample
                for (x in begin until end step sample) {
                    val p = ((y-y0)*512 + x-x0)*3
                    val r = (pixels[p].toInt() and 65535)-black
                    val g = (pixels[p+1].toInt() and 65535)-black
                    val b = (pixels[p+2].toInt() and 65535)-black
                    val red = gamma[(m[0]*r + m[1]*g + m[2]*b).toInt().coerceIn(0,4095)]
                    val green = gamma[(m[3]*r + m[4]*g + m[5]*b).toInt().coerceIn(0,4095)]
                    val blue = gamma[(m[6]*r + m[7]*g + m[8]*b).toInt().coerceIn(0,4095)]
                    result[dst++] = (255 shl 24) or (red shl 16) or (green shl 8) or blue
                }
            }
            if(sample==1 && end-begin==512 && last-first==128){
                val tile=IntArray(512*128)
                for(y in first until last){
                    val start=(y-top)*stride+begin-left
                    result.copyInto(tile,(y-first)*512,start,start+512)
                }
                tiles[index]=tile
            }
        }
        return result
    }
}
