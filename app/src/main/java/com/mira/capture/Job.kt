package com.mira.capture

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** A queued multi-frame job: a directory of RAW frames plus everything needed to merge them. */
data class RawJob(
    val id: Long,
    val dir: File,
    val width: Int,
    val height: Int,
    val frames: Int,
    val cfa: String,
    val whiteLevel: Int,
    val orientation: Int,
    val lensName: String,
    val sensorWidth: Float,
    val focal35: Int,
    val aperture: Float,
    val settings: CaptureSettings,
    val focalMm: Float = 0f,
    val renderScale: Float = 1f,
    val indices: IntArray = IntArray(frames) { it },
    val sharpness: FloatArray = FloatArray(indices.size) { 1f }
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("dir", dir.name)
        put("width", width)
        put("height", height)
        put("frames", frames)
        put("cfa", cfa)
        put("white", whiteLevel)
        put("orientation", orientation)
        put("lens", lensName)
        put("sensorWidth", sensorWidth.toDouble())
        put("focal35", focal35)
        put("indices", JSONArray(indices.toList()))
        put("sharpness", JSONArray(sharpness.toList()))
        put("renderScale", renderScale.toDouble())
        put("focalMm", focalMm.toDouble())
        put("aperture", aperture.toDouble())
        put("output", settings.output.name)
        put("superRes", settings.superRes)
        put("look", settings.look.name)
        put("iso", settings.iso ?: -1)
        put("exposure", settings.exposureNs ?: -1L)
        put("ev", settings.ev.toDouble())
        put("kelvin", settings.kelvin ?: -1)
    }

    companion object {
        fun fromJson(root: File, o: JSONObject): RawJob {
            val dir = File(root, o.getString("dir"))
            return RawJob(
                id = o.getLong("id"),
                dir = dir,
                width = o.getInt("width"),
                height = o.getInt("height"),
                frames = o.getInt("frames"),
                cfa = o.getString("cfa"),
                whiteLevel = o.getInt("white"),
                orientation = o.getInt("orientation"),
                lensName = o.getString("lens"),
                sensorWidth = o.getDouble("sensorWidth").toFloat(),
                focal35 = o.getInt("focal35"),
                renderScale = o.optDouble("renderScale", 1.0).toFloat(),
                indices = o.optJSONArray("indices")?.let { a -> IntArray(a.length()) { a.getInt(it) } }
                    ?: IntArray(o.getInt("frames")) { it },
                sharpness = o.optJSONArray("sharpness")?.let { a -> FloatArray(a.length()) { a.getDouble(it).toFloat() } }
                    ?: FloatArray(o.optJSONArray("indices")?.length() ?: o.getInt("frames")) { 1f },
                focalMm = o.optDouble("focalMm", 0.0).toFloat(),
                aperture = o.optDouble("aperture", 0.0).toFloat(),
                settings = CaptureSettings(
                    superRes = o.optBoolean("superRes", true),
                    look = Look.restore(o.optString("look")),
                    output = OutputFormat.restore(o.optString("output")),
                    ev = o.optDouble("ev", 0.0).toFloat(),
                    iso = o.optInt("iso", -1).takeIf { it > 0 },
                    exposureNs = o.optLong("exposure", -1).takeIf { it > 0 },
                    kelvin = o.optInt("kelvin", -1).takeIf { it > 0 }
                )
            )
        }
    }
}

object FrameSidecar {
    fun write(file: File, m: FrameMeta) {
        file.writeText(JSONObject().put("exposure", m.exposureNs).put("iso", m.iso).toString())
    }

    fun read(file: File): FrameMeta {
        val o = JSONObject(file.readText())
        return FrameMeta(o.getLong("exposure"), o.getInt("iso"))
    }
}

/**
 * Persistent FIFO of pending merges. Frames live in app-private storage until all selected files are published,
 * so shooting never blocks on the merge and a killed process does not lose queued work.
 */
object JobStore {
    private lateinit var root: File
    private val pending = ArrayList<RawJob>()
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<(List<RawJob>) -> Unit>()

    val burstsRoot: File get() = File(root, "bursts")
    private val indexPath: File get() = File(root, "queue.json")

    fun init(context: Context) {
        root = File(context.filesDir, "jobs")
        root.mkdirs()
        burstsRoot.mkdirs()
        pending.clear()
        if (indexPath.isFile) {
            try {
                val arr = JSONArray(android.util.AtomicFile(indexPath).readFully().toString(Charsets.UTF_8))
                for (i in 0 until arr.length()) {
                    val job = RawJob.fromJson(burstsRoot, arr.getJSONObject(i))
                    if (job.dir.isDirectory) pending.add(job)
                }
            } catch (_: Exception) {
            }
        }
        persist()
    }

    fun newJobDir(): File {
        val dir = File(burstsRoot, UUID.randomUUID().toString().take(8))
        dir.mkdirs()
        return dir
    }

    fun writeJobMeta(job: RawJob) {
        File(job.dir, "job.json").writeText(job.toJson().toString())
    }

    @Synchronized
    fun enqueue(job: RawJob) {
        pending.removeAll { it.dir.name == job.dir.name }
        pending.add(job)
        persist()
        notifyListeners()
    }

    @Synchronized
    fun peek(): RawJob? = pending.firstOrNull()

    @Synchronized
    fun remove(job: RawJob) {
        pending.removeAll { it.dir.name == job.dir.name }
        persist()
        notifyListeners()
        job.dir.deleteRecursively()
    }

    @Synchronized
    fun list(): List<RawJob> = ArrayList(pending)

    fun addListener(l: (List<RawJob>) -> Unit) {
        listeners.add(l)
        l(list())
    }

    fun removeListener(l: (List<RawJob>) -> Unit) {
        listeners.remove(l)
    }

    private fun notifyListeners() {
        val snapshot = list()
        listeners.forEach { it(snapshot) }
    }

    private fun persist() {
        val arr = JSONArray()
        pending.forEach { arr.put(it.toJson()) }
        try {
            val index=android.util.AtomicFile(indexPath)
            val stream=index.startWrite()
            try{
                stream.write(arr.toString().toByteArray())
                index.finishWrite(stream)
            }catch(e:Exception){
                index.failWrite(stream)
                throw e
            }
        } catch (_: Exception) {
        }
    }
}
