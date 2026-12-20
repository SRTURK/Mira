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
    val sharpness: FloatArray = FloatArray(indices.size) { 1f },
    val sourceUri:String?=null,
    val shotTime:Long=id,
    val originalFrames:Int=0,
    val originalRegistered:Int=0
) {
    @Volatile var waitReason:String?=null
    @Volatile var stopRequested=false
        internal set
    internal fun checkRunning(){
        if(stopRequested)throw java.util.concurrent.CancellationException()
    }
    var autoSubmit=false
    fun toJson(): JSONObject = JSONObject().apply {
        put("sourceUri",sourceUri)
        put("shotTime",shotTime)
        put("originalFrames",originalFrames)
        put("originalRegistered",originalRegistered)
        put("wait",if(stopRequested)"已停止" else waitReason)
        put("autoSubmit",autoSubmit)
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
        put("night",settings.night)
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
                sourceUri=o.optString("sourceUri").takeIf { it.startsWith("content://media/") },
                shotTime=o.optLong("shotTime",o.getLong("id")),
                originalFrames=o.optInt("originalFrames"),
                originalRegistered=o.optInt("originalRegistered"),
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
                    superRes = o.optBoolean("superRes", true) && !o.optBoolean("night"),
                    night = o.optBoolean("night"),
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
    private val cleanup = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val pending = ArrayList<RawJob>()
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<(List<RawJob>) -> Unit>()

    private lateinit var prefs: android.content.SharedPreferences
    @Volatile var paused=false
        private set
    @Volatile var active:RawJob?=null
        private set
    private var publishing=false

    val burstsRoot: File get() = File(root, "bursts")
    private val indexPath: File get() = File(root, "queue.json")

    fun init(context: Context) {
        prefs=context.getSharedPreferences("processing",Context.MODE_PRIVATE)
        paused=prefs.getBoolean("paused",false)
        root = File(context.filesDir, "jobs")
        root.mkdirs()
        burstsRoot.mkdirs()
        pending.clear()
        if (indexPath.isFile || File(root, "queue.json.bak").isFile) {
            try {
                val arr = JSONArray(android.util.AtomicFile(indexPath).readFully().toString(Charsets.UTF_8))
                for (i in 0 until arr.length()) {
                    val item = arr.getJSONObject(i)
                    val lookName = item.optString("look")
                    if (lookName.isNotEmpty() && Look.entries.none { it.name == lookName }) continue
                    if(!item.optString("dir").matches(Regex("[a-f0-9]{8}")) || item.optInt("frames") !in 1..BurstPolicy.MAX) continue
                    val job = RawJob.fromJson(burstsRoot, item)
                    job.autoSubmit=arr.getJSONObject(i).optBoolean("autoSubmit",false)
                    job.waitReason=item.optString("wait").takeIf{it.isNotBlank()}
                    if(job.settings.look.moment && job.waitReason=="已封装" &&
                        File(job.dir,"moment.zip").isFile && !File(job.dir,"bridge").isDirectory)job.waitReason=null
                    if(job.settings.look.moment && job.waitReason=="已封装" &&
                        runCatching { MomentCloud.provider?.autoSubmitAllowed(job.settings.look.badge) == true }.getOrDefault(false)) {
                        job.waitReason=null
                    }
                    if(job.settings.look.moment && !MomentCloud.available && job.waitReason==null)job.waitReason="等待导入密钥"
                    if (job.dir.isDirectory && !File(job.dir,"finished").exists()) pending.add(job)
                }
            } catch (e: Exception) {
                android.util.Log.w("MiraQueue","Recovering job index",e)
            }
        }
        val known=pending.mapTo(HashSet()) { it.dir.name }
        burstsRoot.listFiles()?.forEach { dir ->
            val manifest=File(dir,"job.json").takeIf{it.isFile}?:File(dir,"job.tmp")
            if(dir.name in known || !dir.name.matches(Regex("[a-f0-9]{8}"))) return@forEach
            if(File(dir,"finished").exists()){
                cleanup.execute { dir.deleteRecursively() }
                return@forEach
            }
            if(!manifest.isFile) {
                // An interrupted capture has no trustworthy lens or selection metadata.
                // Only reap an empty reservation, never an unindexed original.
                if(dir.isDirectory && dir.list()?.isEmpty()==true)dir.delete()
                return@forEach
            }
            runCatching {
                val item=JSONObject(manifest.readText())
                if(item.getString("dir")!=dir.name || Look.entries.none{it.name==item.optString("look")}) return@forEach
                if(item.getInt("frames") !in 1..BurstPolicy.MAX) return@forEach
                val job=RawJob.fromJson(burstsRoot,item)
                val packaged=job.settings.look.moment && (File(dir,"bridge").isDirectory ||
                    File(dir,"moment.zip").isFile || File(dir,"moment.jpg").isFile)
                if(!packaged && job.sourceUri==null && !(0 until job.frames).all { File(dir,"input$it.dng").length()>0 }) return@forEach
                job.waitReason="已恢复底片"
                pending.add(job)
            }
        }
        // Partial private copies can be recreated. A complete archive or rendered
        // output must survive a process restart even if the index was interrupted.
        for(job in pending){
            for(name in listOf("source.part","raster.part","receive.part","rendered.json.new"))File(job.dir,name).delete()
        }
        pending.sortBy { it.id }
        persist()
    }

    fun newJobDir(): File {
        val dir = File(burstsRoot, UUID.randomUUID().toString().take(8))
        dir.mkdirs()
        return dir
    }

    fun writeJobMeta(job: RawJob) {
        val tmp=File(job.dir,"job.tmp")
        tmp.writeText(job.toJson().toString())
        check(tmp.renameTo(File(job.dir,"job.json")))
    }

    @Synchronized
    fun enqueue(job: RawJob) {
        if(job.settings.look.moment)job.autoSubmit=runCatching {
            MomentCloud.provider?.autoSubmitAllowed(job.settings.look.badge)==true
        }.getOrDefault(false)
        pending.removeAll { it.dir.name == job.dir.name }
        pending.add(job)
        persist()
        notifyListeners()
    }

    @Synchronized
    fun peek(): RawJob? = if(paused)null else pending.firstOrNull { it.waitReason==null }

    @Synchronized
    fun setPaused(context:Context, value:Boolean){
        paused=value
        prefs.edit().putBoolean("paused",value).apply()
        notifyListeners()
        if(!value && peek()!=null)ProcessingService.start(context)
    }

    @Synchronized
    fun claim():RawJob? {
        if(active!=null)return null
        return peek()?.also{active=it;publishing=false}
    }

    @Synchronized
    fun beginPublish(job:RawJob) {
        check(active===job)
        job.checkRunning()
        publishing=true
    }

    // Only the worker may release a directory while a native stage is using it.
    @Synchronized
    fun stop(job:RawJob):Boolean {
        if(job !in pending || job.waitReason!=null || (active===job && publishing))return false
        if(active===job){
            job.stopRequested=true
            persist()
            notifyListeners()
        }else if(job.sourceUri!=null)remove(job) else hold(job,"已停止")
        return true
    }

    @Synchronized
    fun finish(job:RawJob,reason:String?,defer:Boolean){
        check(job===active)
        active=null
        publishing=false
        val stopped=job.stopRequested
        job.stopRequested=false
        when{
            stopped && job.sourceUri==null -> hold(job,"已停止")
            stopped -> remove(job)
            defer -> notifyListeners()
            reason!=null -> hold(job,reason)
            else -> remove(job)
        }
    }

    @Synchronized
    fun clearCache(context:Context):Boolean{
        if(active!=null || pending.isNotEmpty())return false
        ProcessingCache.clear(context)
        return true
    }

    @Synchronized
    private fun hold(job:RawJob, reason:String) {
        job.waitReason=reason
        persist()
        notifyListeners()
    }

    @Synchronized
    fun resume(job:RawJob):Boolean {
        if(job !in pending || job.waitReason==null)return false
        job.waitReason=null
        persist()
        notifyListeners()
        return true
    }

    @Synchronized
    fun discard(job:RawJob){
        if(job.waitReason!=null && job in pending)remove(job)
    }

    @Synchronized
    private fun remove(job: RawJob) {
        runCatching { File(job.dir,"finished").createNewFile() }
        pending.removeAll { it.dir.name == job.dir.name }
        persist()
        notifyListeners()
        cleanup.execute { job.dir.deleteRecursively() }
    }

    @Synchronized
    fun runnableCount() = pending.count { it.waitReason == null }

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
        } catch (e: Exception) {
            android.util.Log.e("MiraQueue","Cannot persist queue",e)
        }
    }
}
