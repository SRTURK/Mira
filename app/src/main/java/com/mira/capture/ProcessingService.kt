package com.mira.capture

import android.os.PowerManager

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.util.Log
import java.util.concurrent.CopyOnWriteArrayList

data class MergeStatus(val active: Boolean, val progress: Float, val label: String, val queued: Int, val id:Long=0,
                       val remaining:Int?=null) {
    fun description():String {
        if(progress<=0f)return label
        val pct=(progress*100).toInt().coerceIn(0,100)
        return label+"  "+pct+"%"+(remaining?.let{"  ·  约 "+QueuePolicy.duration(it)}?:"")
    }
}

interface MergeListener {
    fun onStatus(status: MergeStatus)
    fun onFailed(message: String)
    fun onSaved() {}
}

/**
 * Background merge queue. The camera UI hands over a finished RAW burst and goes straight back to
 * shooting; this service publishes only the selected outputs in capture order.
 */
class ProcessingService : Service() {

    companion object {
        private const val TAG = "MiraProcess"
        private const val CHANNEL = "mira_merge"
        private const val NOTIF_ID = 41

        val listeners = CopyOnWriteArrayList<MergeListener>()

        fun start(context: Context) {
            if(JobStore.paused)return
            val intent = Intent(context, ProcessingService::class.java)
            try {
                context.startForegroundService(intent)
            } catch (e: Exception) {
                Log.w(TAG, "cannot start service", e)
            }
        }

        @Volatile var current = MergeStatus(false,0f,"",0)
            private set
        fun broadcast(status: MergeStatus) {
            current = status
            listeners.forEach { it.onStatus(status) }
        }
    }

    private var draining=false
    private var latestStart=0
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel()
        latestStart=startId
        if(!draining){
            startForegroundCompat()
            draining=true
            scheduleDrain()
        }
        return START_STICKY
    }

    private fun scheduleDrain(){
        worker.execute {
            drain()
            // Synchronize the idle transition with onStartCommand on the main thread.
            mainExecutor.execute {
                if(!worker.isShutdown){
                    if(JobStore.peek()!=null) scheduleDrain()
                    else {
                        draining=false
                        stopSelfResult(latestStart)
                    }
                }
            }
        }
    }

    private fun startForegroundCompat() {
        val notification = buildNotification("准备处理", 0f)
        startForeground(NOTIF_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    private fun drain() {
        while (true) {
            val job = JobStore.claim() ?: break
            broadcast(MergeStatus(true, 0f, "读取 RAW", JobStore.runnableCount(),job.id))
            notify("合成中", 0.05f)
            // Bound the lock to this job, even if a vendor driver stops responding.
            val cpu=getSystemService(PowerManager::class.java).newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,"Mira:Develop")
            cpu.setReferenceCounted(false)
            var hold:String?=null
            var deferred=false
            try {
                cpu.acquire(10*60*1000L)
                val waitStart=android.os.SystemClock.elapsedRealtime()
                while(true){
                    job.checkRunning()
                    val reason=QueuePolicy.measure(this).waitFor?:break
                    if(JobStore.paused){deferred=true;break}
                    if(android.os.SystemClock.elapsedRealtime()-waitStart>=120_000L){
                        hold=reason
                        break
                    }
                    if(current.label!=reason){
                        broadcast(MergeStatus(true,0f,reason,JobStore.runnableCount(),job.id))
                        notify(reason,0f)
                    }
                    Thread.sleep(1000)
                }
                if(deferred || hold!=null)continue
                check(job.dir.usableSpace>QueuePolicy.required(job)){"临时空间不足"}
                val timings=getSharedPreferences("processing-times",MODE_PRIVATE)
                val key=QueuePolicy.timeKey(job)
                val typical=timings.getLong(key,0L)
                val started=android.os.SystemClock.elapsedRealtime()
                var lastProgress = -1f
                var lastLabel = ""
                var lastNotification = 0L
                // Some progress callbacks come through JNI. Interrupt only at
                // explicit Kotlin checkpoints, never by throwing through native code.
                val update:(Float,String)->Unit = { fraction, stage ->
                    val now=android.os.SystemClock.elapsedRealtime()
                    val progress=maxOf(lastProgress,fraction.coerceIn(0f,1f))
                    val label=when {
                        job.stopRequested -> "正在停止"
                        job.settings.look.moment && fraction in 0.775f..0.936f -> "云端显影"
                        else -> stage
                    }
                    val changed=label!=lastLabel
                    if(changed || progress-lastProgress>=.01f || now-lastNotification>=1000){
                        val eta=if(job.stopRequested)null else QueuePolicy.remaining(now-started,progress,typical)
                        broadcast(MergeStatus(true, progress, label, JobStore.runnableCount(),job.id,eta))
                        lastProgress=progress
                        lastLabel=label
                    }
                    if(changed || now-lastNotification>=500L){
                        notify(current.description(), progress)
                        lastNotification=now
                    }
                }
                job.checkRunning()
                val result=if(job.settings.look.moment)MomentPipeline.run(this,job,update)
                    else RenderCheckpoint.process(this,job,update)
                if(result==null){
                    hold="已封装"
                    continue
                }
                JobStore.beginPublish(job)
                update(.99f,"保存照片")
                val elapsed=android.os.SystemClock.elapsedRealtime()-started
                val uri = PhotoSink.save(this, job, result,elapsed)
                if (uri == null) {
                    hold="保存失败"
                    listeners.forEach { it.onFailed("写入相册失败") }
                } else {
                    if(elapsed>500)timings.edit().putLong(key,if(typical>0)(typical*2+elapsed)/3 else elapsed).apply()
                    listeners.forEach { it.onSaved() }
                    Log.i(TAG, "Saved ${job.settings.savedFormat.label} ${result.frames} frames, ${result.width}x${result.height}")
                }
            } catch (e: Throwable) {
                if (e is VirtualMachineError && e !is OutOfMemoryError) throw e
                if(job.stopRequested)continue
                val reason=FailureReason.describe(e,job.settings.look.moment)
                if(reason==FailureReason.LOGIN)MomentSession.record(this,false)
                hold=reason
                Log.e(TAG,reason+" ("+e.javaClass.simpleName+")")
                listeners.forEach { it.onFailed("$reason，已保留任务") }
            } finally {
                try { JobStore.finish(job,hold,deferred) } finally { if(cpu.isHeld)cpu.release() }
            }
        }
        com.prismraw.camera.Develop.idle()
        broadcast(MergeStatus(false, 0f, "", 0))
    }

    override fun onDestroy() {
        worker.shutdown()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun ensureChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL) == null) {
            val ch = NotificationChannel(CHANNEL, "合成", NotificationManager.IMPORTANCE_LOW)
            ch.setShowBadge(false)
            ch.enableVibration(false)
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(label: String, progress: Float): Notification {
        val builder = Notification.Builder(this, CHANNEL)
        builder.setContentTitle("Mira")
            .setContentText(label)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        if (progress > 0f) builder.setProgress(1000, (progress * 1000).toInt(), false)
        else builder.setProgress(0, 0, true)
        return builder.build()
    }

    private fun notify(label: String, progress: Float) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification(label, progress))
    }
}
