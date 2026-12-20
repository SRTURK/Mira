package com.mira.capture

import com.prismraw.camera.SrEngine

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.DngCreator
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import java.io.File
import kotlin.math.roundToInt

/**
 * Camera2 engine: one lens, a RAW_SENSOR stream and a preview stream.
 * All still captures are RAW bursts; the merge stage does everything else.
 */
class CameraController(
    context: Context,
    val lens: Lens,
    private val listener: Listener
) {
    interface Listener {
        fun onFocusLock(locked:Boolean)
        fun onOpened()
        fun onClosed()
        fun onError(message: String)
        fun onMeter(sample: MeterSample)
        fun onBurstProgress(done: Int, total: Int)
        fun onBurstDone(job: RawJob)
        fun onBurstFailed(message: String)
    }

    data class MeterSample(
        val iso: Int,
        val exposureNs: Long,
        val focusDiopters: Float,
        val temperature:Int
    )

    private val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val sensor by lazy { manager.getCameraCharacteristics(lens.id) }
    private val thread = HandlerThread("mira-camera").apply { start() }
    private val handler = Handler(thread.looper)

    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var previewSurface: Surface? = null
    private lateinit var previewTexture: SurfaceTexture

    @Volatile private var settings = CaptureSettings()
    @Volatile private var lastResult: CaptureResult? = null
    @Volatile private var locked:CaptureResult?=null
    @Volatile private var locking=false
    private var lockSince=0L
    private val lockTimeout=Runnable { finishFocusLock(lastResult) }
    @Volatile private var closing = false

    @Volatile private var burst: Burst? = null

    private val readerListener = ImageReader.OnImageAvailableListener { r -> onImage(r) }

    fun start(texture: SurfaceTexture) {
        previewTexture = texture
        previewSurface = Surface(texture)
        handler.post { if (!closing) openDevice() }
    }

    fun updateSettings(next: CaptureSettings) {
        settings = next
        handler.post {
            if (burst == null) {
                if(locked!=null || locking) clearFocusLock()
                repreview()
            }
        }
    }

    private var onReleased: (() -> Unit)? = null
    private var opening = false

    fun close(released: () -> Unit) {
        closing = true
        handler.post {
            handler.removeCallbacks(lockTimeout)
            handler.removeCallbacks(resetFocus)
            onReleased = released
            burst?.let { discard(it) }
            session?.close()
            session = null
            device?.close()
            if (device == null && !opening) finishClose()
        }
    }

    private fun finishClose() {
        val released = onReleased ?: return
        onReleased = null
        reader?.close()
        reader = null
        previewSurface?.release()
        previewSurface = null
        thread.quitSafely()
        released()
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun openDevice() {
        try {
            opening = true
            manager.openCamera(lens.openId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    opening = false
                    device = camera
                    if (closing) camera.close() else createSession()
                }

                override fun onClosed(camera: CameraDevice) {
                    device = null
                    if (closing) finishClose()
                }

                override fun onDisconnected(camera: CameraDevice) {
                    opening = false
                    camera.close()
                    device = camera
                    listener.onClosed()
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    opening = false
                    camera.close()
                    device = camera
                    listener.onError("相机打开失败 ($error)")
                }
            }, handler)
        } catch (e: SecurityException) {
            opening = false
            listener.onError("相机权限被拒绝")
        } catch (e: Exception) {
            opening = false
            listener.onError("相机打开失败: ${e.message}")
        }
    }

    private fun createSession() {
        val cam = device ?: return
        val preview = previewSurface ?: return
        val size = lens.rawSize
        reader?.close()
        val r = ImageReader.newInstance(size.width, size.height, ImageFormat.RAW_SENSOR, 8)
        r.setOnImageAvailableListener(readerListener, handler)
        reader = r
        try {
            // A TextureView layout can reset the default to its on-screen size
            // while the camera is opening. Pin the stream again at session creation.
            previewTexture.setDefaultBufferSize(lens.previewSize.width,lens.previewSize.height)
            val outputs = listOf(preview, r.surface).map { surface ->
                OutputConfiguration(surface).apply {
                    if (lens.id != lens.openId) setPhysicalCameraId(lens.id)
                }
            }
            cam.createCaptureSession(SessionConfiguration(
                SessionConfiguration.SESSION_REGULAR, outputs, { handler.post(it) },
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(s: CameraCaptureSession) {
                        if (closing) {
                            s.close()
                            return
                        }
                        session = s
                        repreview()
                        listener.onOpened()
                    }

                    override fun onConfigureFailed(s: CameraCaptureSession) {
                        listener.onError("无法建立 RAW + 预览会话")
                    }
                }
            ))
        } catch (e: Exception) {
            listener.onError("会话创建失败: ${e.message}")
        }
    }

    // ------------------------------------------------------------- requests

    private fun applyCommon(b: CaptureRequest.Builder) {
        val s = lockedSettings(locked)
        b.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
        // Exposure
        if (s.manualExposure) {
            b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            b.set(CaptureRequest.SENSOR_EXPOSURE_TIME, s.exposureNs)
            b.set(CaptureRequest.SENSOR_SENSITIVITY, s.iso)
            b.set(CaptureRequest.SENSOR_FRAME_DURATION, frameDurationFor(s.exposureNs!!))
        } else {
            b.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            val ev = (s.ev / lens.evSteps).roundToInt().coerceIn(lens.evRange)
            b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, ev)
        }
        // White balance
        val k = s.kelvin
        if (k != null) {
            b.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_OFF)
            val g = whiteBalanceGains(k)
            lastResult?.get(CaptureResult.COLOR_CORRECTION_TRANSFORM)?.let {
                b.set(CaptureRequest.COLOR_CORRECTION_MODE, CaptureRequest.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX)
                b.set(CaptureRequest.COLOR_CORRECTION_TRANSFORM, it)
            }
            b.set(
                CaptureRequest.COLOR_CORRECTION_GAINS,
                android.hardware.camera2.params.RggbChannelVector(g[0], g[1], g[3], g[2])
            )
        } else {
            b.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO)
        }
        // Focus
        val d = s.focusDiopters
        if (d != null || lens.minFocus == 0f) {
            b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
            if (d != null) b.set(CaptureRequest.LENS_FOCUS_DISTANCE, d)
        } else {
            b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        }
        b.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
    }

    private fun frameDurationFor(exposure: Long): Long {
        val fps30 = 1_000_000_000L / 30
        return maxOf(exposure + 8_000_000L, fps30)
    }

    private fun repreview() {
        val s = session ?: return
        if (closing) return
        try {
            val b = (device ?: return).createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
            previewSurface?.let { b.addTarget(it) }
            applyCommon(b)
            s.setRepeatingRequest(b.build(), previewCallback, handler)
        } catch (e: Exception) {
            Log.w(TAG, "repreview failed", e)
        }
    }

    // Match the sensor's calibration and RAW buffer to its own capture metadata.
    @Suppress("DEPRECATION")
    private fun sensorResult(result: TotalCaptureResult): CaptureResult? {
        if (lens.id == lens.openId) return result
        result.physicalCameraResults[lens.id]?.let { return it }
        val active = result.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID)
        return result.takeIf { active.isNullOrEmpty() || active == lens.id }
    }

    private val previewCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            s: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult
        ) {
            val reading = sensorResult(result) ?: return
            if (lastResult == null) {
                Log.i(TAG, "Preview ${lens.openId}/${lens.id} focal=${reading.get(CaptureResult.LENS_FOCAL_LENGTH)} physical=${reading !== result}")
            }
            lastResult = reading
            if(locking && android.os.SystemClock.uptimeMillis()-lockSince>=180){
                val af=reading.get(CaptureResult.CONTROL_AF_STATE)
                if(lens.minFocus==0f || settings.focusDiopters!=null ||
                    af==CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED ||
                    af==CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED) finishFocusLock(reading)
            }
            val iso = reading.get(CaptureResult.SENSOR_SENSITIVITY) ?: 0
            val exp = reading.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: 0L
            val focus = reading.get(CaptureResult.LENS_FOCUS_DISTANCE) ?: 0f
            val gains=reading.get(CaptureResult.COLOR_CORRECTION_GAINS)
            val kelvin=if(gains!=null) (5000f*kotlin.math.sqrt(gains.blue/gains.red.coerceAtLeast(.01f))/50).roundToInt().coerceIn(40,160)*50 else 0
            listener.onMeter(MeterSample(iso, exp, focus,kelvin))
        }
    }

    private val resetFocus = Runnable {
        if (!closing && burst == null && locked==null && !locking && settings.focusDiopters == null) {
            runCatching {
                val cancel = device?.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW) ?: return@runCatching
                cancel.addTarget(checkNotNull(previewSurface))
                applyCommon(cancel)
                cancel.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_CANCEL)
                session?.capture(cancel.build(), previewCallback, handler)
                repreview()
            }
        }
    }

    private fun lockedSettings(reading:CaptureResult?):CaptureSettings {
        val st=settings
        if(reading==null)return st
        val iso=reading.get(CaptureResult.SENSOR_SENSITIVITY) ?: return st
        val ns=reading.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: return st
        val product=ns.toDouble()*iso
        return st.copy(
            iso=st.iso ?: st.exposureNs?.let{(product/it).roundToInt().coerceIn(lens.isoRange?:50..12800)} ?: iso,
            exposureNs=st.exposureNs ?: st.iso?.let{(product/it).toLong().coerceIn(lens.exposureRange?:125000L..1000000000L)} ?: ns,
            focusDiopters=st.focusDiopters ?: reading.get(CaptureResult.LENS_FOCUS_DISTANCE))
    }

    private fun clearFocusLock(){
        handler.removeCallbacks(lockTimeout)
        locked=null
        locking=false
        listener.onFocusLock(false)
    }

    private fun finishFocusLock(reading:CaptureResult?){
        if(!locking || closing)return
        handler.removeCallbacks(lockTimeout)
        locked=reading?.takeIf { lockedSettings(it).manualExposure }
        locking=false
        repreview()
        listener.onFocusLock(locked!=null)
    }

    fun tapFocus(nx: Float, ny: Float, hold:Boolean=false) {
        handler.post {
            if(closing || burst!=null)return@post
            if(locked!=null || locking)clearFocusLock()
            focusAt(nx, ny, hold)
        }
    }

    private fun focusAt(nx: Float, ny: Float, hold:Boolean) {
        val s = session ?: return
        val cam = device ?: return
        try {
            val b = cam.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
            previewSurface?.let { b.addTarget(it) }
            applyCommon(b)
            val size = lens.activeArray
            val half = 0.12f
            val aw = size.width()
            val ah = size.height()
            val cx = size.left + (nx * aw).toInt()
            val cy = size.top + (ny * ah).toInt()
            val hw = (aw * half).toInt() / 2
            val hh = (ah * half).toInt() / 2
            val rect = android.graphics.Rect(
                (cx - hw).coerceAtLeast(size.left), (cy - hh).coerceAtLeast(size.top),
                (cx + hw).coerceAtMost(size.right), (cy + hh).coerceAtMost(size.bottom)
            )
            val region=arrayOf(android.hardware.camera2.params.MeteringRectangle(rect, 1000))
            if(lens.supportsAfRegions)b.set(CaptureRequest.CONTROL_AF_REGIONS,region)
            if(hold){
                if((sensor.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE)?:0)>0)
                    b.set(CaptureRequest.CONTROL_AE_REGIONS,region)
                if(lens.minFocus>0 && settings.focusDiopters==null)
                    b.set(CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_AUTO)
            }
            s.setRepeatingRequest(b.build(), previewCallback, handler)
            if (b.get(CaptureRequest.CONTROL_AF_MODE) != CaptureRequest.CONTROL_AF_MODE_OFF) {
                b.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START)
            }
            s.capture(b.build(), previewCallback, handler)
            handler.removeCallbacks(resetFocus)
            if(hold){
                locking=true
                lockSince=android.os.SystemClock.uptimeMillis()
                handler.postDelayed(lockTimeout,1100)
            }else handler.postDelayed(resetFocus, 2500L)
        } catch (e: Exception) {
            if(hold) clearFocusLock()
            repreview()
            Log.w(TAG, "tap focus failed", e)
        }
    }

    // --------------------------------------------------------------- burst

    private class Burst(val dir: File, val settings: CaptureSettings, val base: CaptureResult?, val rotation: Int) {
        var total = 0
        lateinit var scores: Array<DoubleArray>
        val timestamp = System.currentTimeMillis()
        val metas = mutableMapOf<Long, FrameResult>()
        var first: FrameMeta? = null
        var reference: FrameMeta? = null
        var exposure: SrEngine.Exposure? = null
        val pending = mutableMapOf<Long, Image>()
        var progress = 0
    }

    fun captureBurst(deviceAngle: Int): Boolean {
        if (closing || burst != null || locking) return false
        val rotation = PhotoOrientation.rotation(lens.sensorOrientation, deviceAngle,
            lens.facing == CameraCharacteristics.LENS_FACING_FRONT)
        Log.i(TAG, "Orientation sensor=${lens.sensorOrientation} device=$deviceAngle rotation=$rotation")
        val fixed=locked
        val b = Burst(JobStore.newJobDir(), lockedSettings(fixed), fixed ?: lastResult, rotation)
        burst = b
        return handler.post {
            if (closing) {
                b.dir.delete()
                return@post
            }
            try {
                val pixels = lens.rawSize.width.toLong() * lens.rawSize.height
                val queued = JobStore.list().filter { it.waitReason==null }.maxOfOrNull {
                    BurstPolicy.workspace(it.width.toLong() * it.height, it.indices.size, it.settings.output.raw||it.settings.filtered)
                } ?: 0L
                val fit = BurstPolicy.capacity(b.dir.usableSpace, pixels, queued, b.settings.output.raw||b.settings.filtered)
                val requested = if (!b.settings.multiFrame) 1 else BurstPolicy.frames(b.settings,
                    b.base?.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: 0,
                    b.base?.get(CaptureResult.SENSOR_SENSITIVITY) ?: 0, lens.focal35)
                if (b.settings.multiFrame) check(fit >= BurstPolicy.MIN) { "临时空间不足，无法采集 20 帧" }
                else check(b.dir.usableSpace > pixels*24 + maxOf(queued, 500000000L)) { "临时空间不足" }
                b.total = if (requested == 1) 1 else minOf(requested, fit)
                b.scores = Array(b.total) { DoubleArray(12) }
                listener.onBurstProgress(0, b.total)
                samplePreview(b)
            } catch (e: Exception) {
                failBurst("拍摄失败，${e.message}")
            }
        }
    }

    private fun samplePreview(b: Burst) {
        val preview = checkNotNull(previewSurface)
        val bmp = android.graphics.Bitmap.createBitmap(96, 72, android.graphics.Bitmap.Config.ARGB_8888)
        var sent = false
        fun send(pixels: IntArray) {
            if (sent || closing || burst !== b) return
            sent = true
            try {
                submit(b, pixels)
            } catch (e: Exception) {
                failBurst("拍摄失败，${e.message}")
            }
        }
        handler.postDelayed({ send(IntArray(0)) }, b, 120L)
        try {
            android.view.PixelCopy.request(preview, bmp, { result ->
                if (!sent && result == android.view.PixelCopy.SUCCESS) {
                    val pixels = IntArray(96 * 72)
                    bmp.getPixels(pixels, 0, 96, 0, 0, 96, 72)
                    runCatching {
                        val thumb=android.graphics.Bitmap.createScaledBitmap(bmp,72,96,true)
                        File(b.dir, "thumb.jpg").outputStream().use { thumb.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it) }
                        thumb.recycle()
                    }
                    send(pixels)
                } else send(IntArray(0))
                bmp.recycle()
            }, handler)
        } catch (_: IllegalArgumentException) {
            bmp.recycle()
            send(IntArray(0))
        }
    }

    private class FrameResult(val index: Int, val metadata: CaptureResult)
    private class Shot(val burst: Burst, val index: Int)

    private fun submit(b: Burst, pixels: IntArray) {
        val s = checkNotNull(session)
        val cam = checkNotNull(device)
        val st = b.settings
        val base = b.base
        // Freeze exposure / WB / focus for the whole burst from the settled preview state.
        val meteredIso=base?.get(CaptureResult.SENSOR_SENSITIVITY) ?: 200
        val meteredNs=base?.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: 16_000_000L
        val product=meteredNs.toDouble()*meteredIso
        val iso=st.iso?:st.exposureNs?.let{(product/it).roundToInt().coerceIn(lens.isoRange?:50..12800)}?:meteredIso
        val ns=st.exposureNs?:st.iso?.let{(product/it).toLong().coerceIn(lens.exposureRange?:125000L..1000000000L)}?:meteredNs
        val lockFocus = st.focusDiopters ?: base?.get(CaptureResult.LENS_FOCUS_DISTANCE) ?: 0f
        val exposure = if (st.iso!=null || st.exposureNs!=null || !st.multiFrame) SrEngine.Exposure(ns, iso, null)
            else SrEngine.exposure(lens, ns, iso, pixels, st.night)
        b.exposure = exposure
        val lockExp = exposure.ns
        val lockIso = exposure.iso

        Log.i(TAG, "Burst mode=AUTO count=${b.total} lens=${lens.name} " +
            "meter=${ns}ns/ISO$iso capture=${lockExp}ns/ISO$lockIso manual=${st.manualExposure}")
        val request = cam.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
            addTarget(checkNotNull(reader).surface)
            applyCommon(this)
            set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            set(CaptureRequest.SENSOR_EXPOSURE_TIME, lockExp)
            set(CaptureRequest.SENSOR_SENSITIVITY, lockIso)
            set(CaptureRequest.SENSOR_FRAME_DURATION, frameDurationFor(lockExp))
            if (st.kelvin == null && sensor.get(CameraCharacteristics.CONTROL_AWB_LOCK_AVAILABLE) == true) {
                set(CaptureRequest.CONTROL_AWB_LOCK, true)
            }
            if (android.os.Build.MODEL != "SM-S908B" &&
                sensor.get(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_LENS_SHADING_MAP_MODES)
                    ?.contains(CaptureRequest.STATISTICS_LENS_SHADING_MAP_MODE_ON) == true) {
                set(CaptureRequest.STATISTICS_LENS_SHADING_MAP_MODE, CaptureRequest.STATISTICS_LENS_SHADING_MAP_MODE_ON)
            }
            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
            if (lens.minFocus > 0) set(CaptureRequest.LENS_FOCUS_DISTANCE, lockFocus)
        }
        // Bound each Camera2 transaction while keeping the sensor pipeline fed.
        for (start in 0 until b.total step 20) {
            s.captureBurst(List(minOf(20, b.total - start)) { offset ->
                request.setTag(Shot(b, start + offset))
                request.build()
            }, burstCallback, handler)
        }
        val timeoutMs = 25_000L + b.total * frameDurationFor(lockExp) / 1_000_000L
        handler.postDelayed({
            if (burst === b) failBurst("拍摄超时，仅收到 ${b.progress}/${b.total} 帧")
        }, b, timeoutMs)
    }

    private val burstCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            s: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult
        ) {
            val b = burst ?: return
            val shot = request.tag as? Shot ?: return
            if (shot.burst !== b) return
            val reading = sensorResult(result) ?: return failBurst("未收到所选镜头的数据")
            val ts = reading.get(CaptureResult.SENSOR_TIMESTAMP) ?: return failBurst("缺少拍摄时间戳")
            if (shot.index == 0) {
                Log.i(TAG, "RAW ${lens.openId}/${lens.id} focal=${reading.get(CaptureResult.LENS_FOCAL_LENGTH)} physical=${reading !== result} timestampDelta=${ts - (result.get(CaptureResult.SENSOR_TIMESTAMP) ?: ts)}")
            }
            val frame = FrameResult(shot.index, reading)
            val img = b.pending.remove(ts)
            if (img != null) persistFrame(b, img, frame) else b.metas[ts] = frame
        }

        override fun onCaptureFailed(
            s: CameraCaptureSession,
            request: CaptureRequest,
            failure: CaptureFailure
        ) {
            if ((request.tag as Shot).burst === burst) failBurst("单帧拍摄失败 (${failure.reason})")
        }
    }

    private fun onImage(r: ImageReader) {
        val img = try {
            r.acquireNextImage()
        } catch (e: Exception) {
            null
        } ?: return
        val b = burst
        if (b == null) {
            img.close()
            return
        }
        val ts = img.timestamp
        val meta = b.metas.remove(ts)
        if (meta == null) {
            b.pending[ts] = img
            return
        }
        persistFrame(b, img, meta)
    }

    private fun persistFrame(b: Burst, img: Image, frame: FrameResult) {
        // Serialize matching, file writes and completion on the camera handler.
        try {
            img.use {
                val i = frame.index
                val result = frame.metadata
                val meta = FrameMeta(checkNotNull(result.get(CaptureResult.SENSOR_EXPOSURE_TIME)),
                    checkNotNull(result.get(CaptureResult.SENSOR_SENSITIVITY)))
                if (i == 0) b.reference = meta
                val first = b.first ?: meta.also { first -> b.first = first }
                require(first.matches(meta)) { "连拍曝光不一致" }
                if (b.total > 1 && !b.settings.night) b.scores[i] = SrEngine.score(img, sensor, result)
                DngCreator(sensor, result).use { creator ->
                    creator.setOrientation(PhotoOrientation.tag(b.rotation))
                    File(b.dir, "input$i.dng").outputStream().buffered(256 * 1024).use { out ->
                        creator.writeImage(out, img)
                    }
                }
                FrameSidecar.write(File(b.dir, "f$i.json"), meta)
            }
            b.progress++
            if (b.progress == b.total) finishBurst(b)
            else listener.onBurstProgress(b.progress, b.total)
        } catch (e: Exception) {
            Log.e(TAG, "RAW capture", e)
            failBurst("写入 RAW 失败，${e.message}")
        }
    }

    private fun finishBurst(b: Burst) {
        check(burst === b && b.progress == b.total)
        val selection=when {
            b.total==1 -> SrEngine.Selection(intArrayOf(0),floatArrayOf(1f))
            b.settings.night -> SrEngine.Selection(BurstPolicy.nightOrder(b.total),FloatArray(b.total){1f})
            else -> SrEngine.rank(b.scores)
        }
        val job = RawJob(
            id = b.timestamp,
            dir = b.dir,
            width = lens.rawSize.width,
            height = lens.rawSize.height,
            frames = b.progress,
            cfa = lens.cfa,
            whiteLevel = lens.whiteLevel,
            orientation = b.rotation,
            lensName = lens.name,
            sensorWidth = lens.sensorSize.width,
            focal35 = lens.focal35,
            aperture = lens.aperture,
            focalMm = lens.focal,
            indices = selection.indices,
            sharpness = selection.sharpness,
            renderScale = checkNotNull(b.exposure).scale(checkNotNull(b.reference)),
            settings = b.settings
        )
        JobStore.writeJobMeta(job)
        handler.removeCallbacksAndMessages(b)
        Log.i(TAG, "Captured ${job.frames} RAW frames, lens ${lens.id}, ${job.lensName}")
        burst = null
        handler.post(resetFocus)
        listener.onBurstDone(job)
    }

    private fun discard(b: Burst) {
        handler.removeCallbacksAndMessages(b)
        burst = null
        b.pending.values.forEach { it.close() }
        b.dir.deleteRecursively()
    }

    private fun failBurst(message: String) {
        val b = burst ?: return
        Log.w(TAG, message)
        discard(b)
        runCatching { session?.abortCaptures() }
        repreview()
        listener.onBurstFailed(message)
    }

    fun isBusy(): Boolean = burst != null

    private fun whiteBalanceGains(kelvin: Int) = sensorGains(kelvin, lens.xyzToSensor)

    companion object {
        private const val TAG = "MiraCamera"
    }
}
