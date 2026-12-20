package com.mira.capture

import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.UUID

/**
 * Xiaomi's Leica Essential cloud endpoints. The signatures, multipart field order and
 * polling rules mirror the editor client; no credential or image content is logged.
 */
internal class XiaomiMomentApi(
    private val cookie: String,
    private val accountId: String,
    private val secret: String,
) {
    private val base = "https://avatar-ai.sec.miui.com/aiPhotoCloud/api/"

    private fun md5(bytes: ByteArray): String =
        MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun signer(inner: String, stamp: String): String =
        md5("$inner&appSecret=$secret&timeStamp=$stamp".toByteArray(Charsets.ISO_8859_1))

    private fun parse(text: String): JSONObject =
        try { JSONObject(text) } catch (_: Exception) { JSONObject() }

    private fun isSignatureFailure(json: JSONObject): Boolean {
        val code = json.optString("code")
        val result = json.optString("result")
        return result.contains("Signature", ignoreCase = true) || code == "401"
    }

    private fun fail(route: String, http: Int, json: JSONObject): Nothing {
        val message = json.optString("message").ifBlank { json.optString("result") }
        throw IOException(
            if (message.isNotBlank()) "云端请求失败：$message"
            else "云端请求失败（$route $http）"
        )
    }

    private fun json(vararg fields: Pair<String, Any?>): ByteArray {
        val text = StringBuilder("{")
        fields.forEachIndexed { index, (key, value) ->
            if (index > 0) text.append(',')
            text.append('"').append(escape(key)).append("\":")
            when (value) {
                null -> text.append("null")
                is Number -> text.append(value.toString())
                is Boolean -> text.append(value)
                else -> text.append('"').append(escape(value.toString())).append('"')
            }
        }
        text.append('}')
        return text.toString().toByteArray(Charsets.UTF_8)
    }

    /** Compact JSON without escaped slashes: the server signs these exact bytes. */
    private fun escape(value: String): String {
        val text = StringBuilder(value.length + 16)
        for (ch in value) {
            if (ch == '\\' || ch == '"') text.append('\\')
            text.append(ch)
        }
        return text.toString()
    }

    private fun callJson(route: String, body: ByteArray): JSONObject {
        var hashed: Boolean? = true
        while (true) {
            val stamp = (System.currentTimeMillis() / 1000L).toString()
            val inner = if (hashed == true) md5(body) else ""
            val connection = URL(base + route).openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.connectTimeout = 20_000
                connection.readTimeout = 180_000
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.setRequestProperty("Cookie", cookie)
                connection.setRequestProperty("signature", signer(inner, stamp))
                connection.setRequestProperty("timeStamp", stamp)
                connection.setRequestProperty("Accept", "application/json")
                connection.setRequestProperty("User-Agent", "LeicaInstantCloud/1")
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
                val code = connection.responseCode
                val text = (if (code in 200..299) connection.inputStream else connection.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                val json = parse(text)
                if (isSignatureFailure(json)) {
                    if (hashed != null) {
                        hashed = !hashed
                        continue
                    }
                }
                if (code !in 200..299 || json.optString("code") != "0") fail(route, code, json)
                return json
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun field(boundary: String, name: String, value: String): ByteArray {
        val bytes = value.toByteArray(Charsets.UTF_8)
        return ("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n" +
            "Content-Length: ${bytes.size}\r\n\r\n").toByteArray(Charsets.UTF_8) +
            bytes + "\r\n".toByteArray(Charsets.UTF_8)
    }

    private class MultipartBody(
        val boundary: String,
        val fileHeader: ByteArray,
        val file: File,
        val fields: List<ByteArray>,
        val trailer: ByteArray,
    ) {
        val length: Long
            get() = fileHeader.size.toLong() + file.length() + 2L +
                fields.sumOf { it.size.toLong() } + trailer.size

        fun writeTo(out: OutputStream) {
            out.write(fileHeader)
            file.inputStream().use { it.copyTo(out, 256 * 1024) }
            out.write("\r\n".toByteArray(Charsets.UTF_8))
            for (part in fields) out.write(part)
            out.write(trailer)
        }

        fun md5(): String {
            val digest = MessageDigest.getInstance("MD5")
            val sink = object : OutputStream() {
                override fun write(b: Int) {}
                override fun write(b: ByteArray, off: Int, len: Int) {}
            }
            DigestOutputStream(sink, digest).use { writeTo(it) }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }

    private fun multipart(file: File, source: String): MultipartBody {
        val boundary = "MiraMoment" + UUID.randomUUID().toString().replace("-", "")
        val filename = file.name.replace("\"", "_")
        val fileHeader = ("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; " +
            "filename=\"$filename\"\r\nContent-Type: image/jpg\r\n\r\n").toByteArray(Charsets.UTF_8)
        val values = mutableListOf("source" to source, "miId" to accountId, "oaid" to "", "type" to "img")
        return MultipartBody(
            boundary,
            fileHeader,
            file,
            values.map { field(boundary, it.first, it.second) },
            "--$boundary--\r\n".toByteArray(Charsets.UTF_8),
        )
    }

    private fun upload(route: String, source: String, file: File): String {
        val body = multipart(file, source)
        val contentType = "multipart/form-data; boundary=${body.boundary}"
        var hashed: Boolean? = false
        while (true) {
            val stamp = (System.currentTimeMillis() / 1000L).toString()
            val inner = if (hashed == true) body.md5() else ""
            val connection = URL(base + route).openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.connectTimeout = 20_000
                connection.readTimeout = 180_000
                connection.setRequestProperty("Content-Type", contentType)
                connection.setRequestProperty("Cookie", cookie)
                connection.setRequestProperty("signature", signer(inner, stamp))
                connection.setRequestProperty("timeStamp", stamp)
                connection.setRequestProperty("Accept", "application/json")
                connection.setRequestProperty("User-Agent", "LeicaInstantCloud/1")
                connection.setFixedLengthStreamingMode(body.length)
                connection.outputStream.use { body.writeTo(it) }
                val code = connection.responseCode
                val text = (if (code in 200..299) connection.inputStream else connection.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                val json = parse(text)
                if (isSignatureFailure(json) && hashed == false) {
                    hashed = true
                    continue
                }
                if (code !in 200..299 || json.optString("code") != "0") fail(route, code, json)
                return json.getJSONObject("data").getString("url")
            } finally {
                connection.disconnect()
            }
        }
    }

    fun uploadV1(file: File): String = upload("file/upload", "legend", file)

    fun createV1(imgUrl: String, requestId: String): String {
        val response = callJson(
            "legend/create",
            json(
                "miId" to accountId,
                "oaid" to "",
                "requestId" to requestId,
                "imgUrl" to imgUrl,
            ),
        )
        return response.getJSONObject("data").getString("taskId")
    }

    private fun await(
        route: String,
        taskId: String,
        requestId: String,
        update: (Float, String) -> Unit,
    ): String {
        val deadline = System.currentTimeMillis() + 6 * 60_000L
        var attempts = 0
        var delay = 2_000L
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(delay)
            val body = json(
                "miId" to accountId, "oaid" to "", "requestId" to requestId,
                "taskId" to taskId,
            )
            val response = callJson(route, body)
            val data = response.optJSONObject("data")
                ?: throw IOException("云端返回缺少任务状态")
            when (val status = data.optString("status")) {
                "completed" -> {
                    val url = data.optString("imgUrl")
                    if (!url.startsWith("https://")) throw IOException("云端结果缺少下载地址")
                    return url
                }
                "failed" -> {
                    val code = data.optString("errCode")
                    val message = data.optString("message").ifBlank { "云端处理失败" }
                    throw IOException(if (code.isBlank()) message else "$message（$code）")
                }
                "processing", "queued", "pending", "" -> {
                    val progress = data.optDouble("progress", 0.0)
                        .toFloat().coerceIn(0f, 1f)
                    val label = data.optString("currentStep")
                        .ifBlank { data.optString("current_step") }
                        .ifBlank { data.optString("message") }
                        .ifBlank { "云端显影" }
                    update(0.15f + 0.7f * progress, label)
                }
                else -> throw IOException("云端任务状态未知")
            }
            attempts++
            if (attempts > 20) delay = 5_000L
        }
        throw IOException("等待云端处理超时")
    }

    fun awaitV1(taskId: String, requestId: String, update: (Float, String) -> Unit): String =
        await("legend/getResult", taskId, requestId, update)

    fun download(url: String, destination: File) {
        val parsed = URL(url)
        if (parsed.protocol != "https") throw IOException("云端结果地址无效")
        val host = parsed.host.lowercase()
        if (!(host.endsWith(".mi-fds.com") || host.endsWith(".miui.com") || host.endsWith(".mi.com")))
            throw IOException("云端结果域名不在允许列表")
        val connection = parsed.openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 20_000
            connection.readTimeout = 180_000
            connection.setRequestProperty("User-Agent", "LeicaInstantCloud/1")
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("云端成片下载失败（$code）")
            val max = 128L * 1024L * 1024L
            var copied = 0L
            BufferedInputStream(connection.inputStream, 256 * 1024).use { input ->
                destination.outputStream().use { output ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        copied += count
                        if (copied > max) throw IOException("云端成片超过大小限制")
                        output.write(buffer, 0, count)
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
    }
}
