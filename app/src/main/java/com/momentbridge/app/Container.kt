package com.momentbridge.app

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/**
 * Writes the Leica "一瞬" container: cover JPEG with Xiaomi EXIF and XMP directory,
 * followed by the encrypted RAW10 attachment and its metadata blob.
 *
 * Byte layout follows the desktop writer in container.py.
 */
object Container {

    const val MODEL = "Xiaomi 17 Ultra by Leica"
    private const val NS = "http://ns.xiaomi.com/photos/1.0/container/"
    private const val ITEM = NS + "item/"
    private const val XMP_NS = "http://ns.adobe.com/xap/1.0/\u0000"
    private val CUSTOM = byteArrayOf(0x58, 0x49, 0x41, 0x4F, 0x4D, 0x49, 0x5F, 0x43, 0x55, 0x53, 0x54, 0x4F, 0x4D, 0x49, 0x5A, 0x45, 0x00, 0x01, 0x01)

    val MODE = "{\"mirror\":false,\"sensorType\":\"rear\",\"Hdr\":\"off\",\"OpMode\":36866," +
        "\"smallPicture\":false,\"AIScene\":0,\"filterId\":66048,\"zoomMultiple\":1}"
    val DEVICE = "{\"buildDevice\":\"nezha\",\"customize\":\"P1_Leica\",\"cvLensName\":\"\"," +
        "\"filterName\":\"Standard\",\"livephotoInfo\":\"\",\"version\":3,\"waterLogo\":\"XIAOMI\"," +
        "\"waterName\":\"17 Ultra by Leica\"}"
    private val APP4 = "{\"version\":\"32\",\"8895\":\"0\",\"10f\":\"Xiaomi\",\"88a3\":\"{}\"," +
        "\"110\":\"$MODEL\",\"889d\":\"Madrid\",\"889a\":\"0\",\"9a00\":\"$MODEL\",\"88b0\":\"1\"," +
        "\"889e\":$DEVICE,\"9999\":$MODE,\"a661\":\"256\"}"

    /** ARC4 keeps the payload encrypted with a key derived from the file name. */
    fun crypt(data: ByteArray, name: String, template: ByteArray): ByteArray {
        val expanded = String(template, Charsets.ISO_8859_1).replace("%s", name).toByteArray(Charsets.ISO_8859_1)
        val key = expanded.copyOfRange(0, minOf(254, expanded.size))
        val s = IntArray(256) { it }
        var j = 0
        for (i in 0 until 256) {
            j = (j + s[i] + (key[i % key.size].toInt() and 0xFF)) and 0xFF
            val t = s[i]; s[i] = s[j]; s[j] = t
        }
        val out = ByteArray(data.size)
        var i = 0
        j = 0
        for (k in data.indices) {
            i = (i + 1) and 0xFF
            j = (j + s[i]) and 0xFF
            val t = s[i]; s[i] = s[j]; s[j] = t
            out[k] = (data[k].toInt() xor s[(s[i] + s[j]) and 0xFF]).toByte()
        }
        return out
    }

    private fun sha(data: ByteArray, length: Int = data.size): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(data.copyOfRange(0, minOf(length, data.size)))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun segment(marker: Int, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(payload.size + 4)
        out.write(0xFF); out.write(marker)
        val size = payload.size + 2
        out.write((size shr 8) and 0xFF); out.write(size and 0xFF)
        out.write(payload)
        return out.toByteArray()
    }

    private fun sosOffset(jpeg: ByteArray): Int {
        var i = 2
        while (i + 1 < jpeg.size) {
            if ((jpeg[i].toInt() and 0xFF) == 0xFF && (jpeg[i + 1].toInt() and 0xFF) == 0xDA) return i
            if ((jpeg[i].toInt() and 0xFF) != 0xFF) error("JPEG 扫描段损坏")
            val length = ((jpeg[i + 2].toInt() and 0xFF) shl 8) or (jpeg[i + 3].toInt() and 0xFF)
            i += 2 + length
        }
        error("JPEG 缺少扫描段")
    }

    /** Builds the XMP directory that points at both EOF-relative attachments. */
    private fun directory(
        scan: ByteArray, payload: ByteArray, meta: ByteArray,
        width: Int, height: Int, angle: Int, level: Double,
    ): ByteArray {
        val raw = Attachment("Legend.M9", "image/mipiraw10", payload, payload.size + meta.size,
            // The sensor layout is always 4096x3072/5120; Orient carries a rotation.
            listOf("Orient" to angle, "width" to 4096, "height" to 3072, "stride" to 5120))
        val metadata = Attachment("Legend.M9.meta", "meta/protobuf", meta, meta.size,
            listOf("CenterBrightness" to java.lang.String.format(java.util.Locale.US, "%.6f", level).trimEnd('0').trimEnd('.')))
        val items = listOf(
            raw.render(), metadata.render(),
            "<rdf:li rdf:parseType=\"Resource\">\n<MiContainer:Item\n" +
                "              MiItem:name=\"Primary\"\n              MiItem:Mime=\"info\"\n" +
                "              MiItem:SHA_Start=\"SOS\"\n" +
                "              MiItem:SHA_length=\"${minOf(3000000, scan.size)}\"\n" +
                "              MiItem:SHA=\"${sha(scan, 3000000)}\"/>\n</rdf:li>",
        ).joinToString("\n")
        return (
            "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\">\n" +
                "<rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">\n" +
                "<rdf:Description rdf:about=\"http://xiaomi.com/photos/1.0/MiContainer\" " +
                "xmlns:MiContainer=\"" + NS + "\" xmlns:MiItem=\"" + ITEM + "\" MiContainer:Version=\"1.0\">\n" +
                "<MiContainer:Directory><rdf:Seq>\n" + items +
                "\n</rdf:Seq></MiContainer:Directory></rdf:Description></rdf:RDF></x:xmpmeta>"
            ).toByteArray(Charsets.UTF_8)
    }

    private class Attachment(
        val name: String,
        val mime: String,
        val data: ByteArray,
        val offset: Int,
        val extra: List<Pair<String, Any>>,
    ) {
        fun render(): String {
            val attributes = mutableListOf(
                "MiItem:name=\"$name\"",
                "MiItem:length=\"${data.size}\"",
                "MiItem:Offset=\"$offset\"",
                "MiItem:OffsetType=\"EOF\"",
                "MiItem:Mime=\"$mime\"",
            )
            for ((key, value) in extra) attributes += "MiItem:$key=\"${(value as Any)}\""
            attributes += "MiItem:SHA_length=\"1000\""
            attributes += "MiItem:SHA=\"${sha(data, 1000)}\""
            return "<rdf:li rdf:parseType=\"Resource\">\n<MiContainer:Item\n" +
                attributes.joinToString("\n              ") + "/>\n</rdf:li>"
        }
    }

    /** Streams the container to disk to avoid holding every section in memory. */
    fun write(
        target: java.io.File,
        name: String,
        cover: ByteArray,
        width: Int,
        height: Int,
        angle: Int,
        payload: ByteArray,
        meta: ByteArray,
        exif: ByteArray,
        thumb: ByteArray,
        level: Double,
    ) {
        val scan = cover.copyOfRange(sosOffset(cover), cover.size)
        val xmp = directory(scan, payload, meta, width, height, angle, level)
        val exifSegment = segment(0xE1, byteArrayOf(0x45, 0x78, 0x69, 0x66, 0x00, 0x00) + exif)
        val customSegment = segment(0xE4, CUSTOM + APP4.toByteArray(Charsets.UTF_8))
        val xmpSegment = segment(0xE1, XMP_NS.toByteArray(Charsets.ISO_8859_1) + xmp)
        java.io.BufferedOutputStream(target.outputStream(), 1 shl 20).use { out ->
            out.write(cover, 0, 2)
            out.write(exifSegment)
            out.write(customSegment)
            out.write(xmpSegment)
            out.write(cover, 2, cover.size - 2)
            out.write(payload)
            out.write(meta)
        }
    }

    /** Small preview drawn from the canvas; the cloud renders the RAW attachment. */
    fun previewBitmap(canvas: ByteBuffer, width: Int, height: Int): android.graphics.Bitmap {
        val portrait = height > width
        val previewWidth = if (portrait) PREVIEW_WIDTH * 3 / 4 else PREVIEW_WIDTH
        val previewHeight = if (portrait) PREVIEW_WIDTH else PREVIEW_WIDTH * 3 / 4
        val small = RawNative.resize(
            canvas, width, height, previewWidth, previewHeight, false, 0f, 0, 0.5f, 0.5f, 1f,
        )
        val bitmap = coverJpeg(small, PREVIEW_WIDTH, PREVIEW_WIDTH * 3 / 4)
        RawNative.release(small)
        return bitmap
    }

    const val PREVIEW_WIDTH = 640

    /**
     * Editor brightness: the centre 640 square of a 1024 square preview, measured on
     * the sRGB encoded image (the desktop reference averages the 8 bit cover).
     */
    fun brightness(canvas: ByteBuffer, width: Int, height: Int): Double {
        val data = canvas.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        var total = 0.0
        for (y in 0 until 640) {
            val sy = ((y + 192) * height) / 1024
            for (x in 0 until 640) {
                val sx = ((x + 192) * width) / 1024
                val at = (sy * width + sx) * 3
                for (c in 0 until 3) {
                    val linear = (data.get(at + c).toInt() and 0xFFFF) / 65535.0
                    total += gamma01(linear)
                }
            }
        }
        return total / (640.0 * 640.0 * 3.0)
    }

    private fun Double.roundToIntCompat(): Int = if (this <= 0.0) 0 else if (this >= 255.0) 255 else Math.round(this).toInt()

    private fun gamma01(value: Double): Double {
        val encoded = if (value <= 0.0031308) 12.92 * value else 1.055 * Math.pow(value, 1 / 2.4) - 0.055
        return (encoded * 255.0).roundToIntCompat().coerceIn(0, 255) / 255.0
    }

    /** Cover pixels: linear 16 bit to 8 bit sRGB, then a quality 94 JPEG. */
    fun coverJpeg(canvas: ByteBuffer, width: Int, height: Int, quality: Int = 94): android.graphics.Bitmap {
        val data = canvas.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val pixels = IntArray(width * height)
        for (i in pixels.indices) {
            val r = gamma((data.get(i * 3).toInt() and 0xFFFF) / 65535.0)
            val g = gamma((data.get(i * 3 + 1).toInt() and 0xFFFF) / 65535.0)
            val b = gamma((data.get(i * 3 + 2).toInt() and 0xFFFF) / 65535.0)
            pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return android.graphics.Bitmap.createBitmap(pixels, width, height, android.graphics.Bitmap.Config.ARGB_8888)
    }

    private fun gamma(value: Double): Int {
        val encoded = if (value <= 0.0031308) 12.92 * value else 1.055 * Math.pow(value, 1 / 2.4) - 0.055
        return (encoded * 255.0).roundToIntCoerce()
    }

    private fun Double.roundToIntCoerce(): Int = when {
        this <= 0.0 -> 0
        this >= 255.0 -> 255
        else -> Math.round(this).toInt()
    }
}
