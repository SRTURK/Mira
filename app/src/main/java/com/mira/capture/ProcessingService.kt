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

data class MergeStatus(val active: Boolean, val progress: Float, val label: String, val queued: Int, val id:Long=0)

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

    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel()
        startForegroundCompat()
        worker.execute {
            drain()
            stopSelfResult(startId)
        }
        return START_STICKY
    }

    private fun startForegroundCompat() {
        val notification = buildNotification("准备合成", 0f)
        startForeground(NOTIF_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    private fun drain() {
        while (true) {
            val job = JobStore.peek() ?: break
            broadcast(MergeStatus(true, 0f, "读取 RAW", JobStore.list().size,job.id))
            notify("合成中", 0.05f)
            // Bound the lock to this job, even if a vendor driver stops responding.
            val cpu=getSystemService(PowerManager::class.java).newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,"Mira:Develop")
            cpu.setReferenceCounted(false)
            try {
                cpu.acquire(10*60*1000L)
                val result = com.prismraw.camera.Develop.process(this, job) { progress, label ->
                    broadcast(MergeStatus(true, progress, label, JobStore.list().size,job.id))
                    notify(label, progress)
                }
                val uri = PhotoSink.save(this, job, result)
                if (uri == null) {
                    listeners.forEach { it.onFailed("写入相册失败") }
                } else {
                    listeners.forEach { it.onSaved() }
                    Log.i(TAG, "Saved ${job.settings.savedFormat.label} ${result.frames} frames, ${result.width}x${result.height}")
                }
            } catch (e: Throwable) {
                if (e is VirtualMachineError && e !is OutOfMemoryError) throw e
                Log.e(TAG, "merge failed", e)
                listeners.forEach { it.onFailed(e.message ?: "合成失败") }
            } finally {
                try { JobStore.remove(job) } finally { if(cpu.isHeld)cpu.release() }
            }
        }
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
        builder.setContentTitle("Mira 合成")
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
