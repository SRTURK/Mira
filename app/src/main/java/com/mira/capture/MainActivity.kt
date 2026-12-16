package com.mira.capture

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.os.Bundle
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.Toast
import com.mira.capture.ui.AspectBox
import com.mira.capture.ui.ControlPanel
import com.mira.capture.ui.GOLD
import com.mira.capture.ui.LensBar
import com.mira.capture.ui.OverlayView
import com.mira.capture.ui.dp
import kotlin.math.abs

class MainActivity : Activity(), MergeListener {
    private lateinit var box: AspectBox
    private lateinit var preview: TextureView
    private lateinit var overlay: OverlayView
    private lateinit var bar: LensBar
    private lateinit var panel: ControlPanel
    private lateinit var progress: View
    private var lenses = emptyList<Lens>()
    private var lensIndex = 0
    private var controller: CameraController? = null
    private var releasing = false
    private var resumed = false
    private var generation = 0
    private var settings = CaptureSettings()
    private val photos by lazy { PhotoLibrary(this) }
    private var deviceAngle: Int? = null
    private val orientationListener by lazy {
        object : android.view.OrientationEventListener(this@MainActivity) {
            override fun onOrientationChanged(orientation: Int) {
                deviceAngle = PhotoOrientation.update(deviceAngle, orientation)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT in 30..34) window.setDecorFitsSystemWindows(false)
        buildUi()
        if (!hasCamera()) requestPermissions(arrayOf(Manifest.permission.CAMERA), 1)
        ProcessingService.listeners.add(this)
        if (JobStore.peek() != null) ProcessingService.start(this)
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF090A0C.toInt())
        }
        root.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(safe.left, safe.top, safe.right, maxOf(safe.bottom, view.dp(16)))
            } else {
                @Suppress("DEPRECATION")
                view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
        preview = TextureView(this)
        overlay = OverlayView(this)
        box = AspectBox(this).apply {
            addView(preview)
            addView(this@MainActivity.overlay)
        }
        root.addView(box, LinearLayout.LayoutParams(-1, 0, 1f))
        progress = View(this).apply {
            setBackgroundColor(GOLD)
            pivotX = 0f
            scaleX = 0f
        }
        root.addView(progress, -1, root.dp(2))
        bar = LensBar(this)
        root.addView(bar, -1, root.dp(50))
        val prefs = getSharedPreferences("capture", MODE_PRIVATE)
        settings = settings.copy(output = OutputFormat.restore(prefs.getString("output", null)))
        panel = ControlPanel(this)
        panel.album.setOnClickListener {
            if (controller?.isBusy() != true)
                startActivity(android.content.Intent(this, AlbumActivity::class.java))
        }
        root.addView(panel, -1, -2)
        panel.onChange = {
            if (it.output != settings.output) prefs.edit().putString("output", it.output.name).apply()
            settings = it
            controller?.updateSettings(it)
        }
        panel.onShutter = {
            if (controller?.captureBurst(deviceAngle ?: 0) == true) {
                panel.setBurst(0, panel.plannedFrames())
                overlay.flash()
            }
        }
        bar.onSelect = { index ->
            if (index != lensIndex && controller?.isBusy() != true) {
                closeCamera()
                lensIndex = index
                bar.select(index)
                openIfReady()
            }
        }
        preview.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) = openIfReady()
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {}
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                closeCamera()
                return true
            }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
        setContentView(root)
        root.requestApplyInsets()
    }

    private fun hasCamera() = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code == 1) {
            if (hasCamera()) openIfReady() else toast("需要相机权限")
        }
    }

    private fun openIfReady() {
        if (!resumed || releasing || controller != null || !hasCamera()) return
        val texture = preview.surfaceTexture ?: return
        if (lenses.isEmpty()) {
            lenses = try {
                Lens.readAll(getSystemService(CameraManager::class.java))
            } catch (e: Exception) {
                toast("无法读取相机信息")
                return
            }
            if (lenses.isEmpty()) {
                toast("没有可用的 RAW 镜头")
                return
            }
            lensIndex = lenses.indices.filter { lenses[it].facing == CameraCharacteristics.LENS_FACING_BACK }
                .minByOrNull { abs(lenses[it].focal35 - 24) } ?: 0
            bar.bind(lenses, lensIndex)
        }
        val lens = lenses[lensIndex]
        val size = lens.previewSize
        val rotated = lens.sensorOrientation % 180 != 0
        box.aspect = if (rotated) size.width.toFloat() / size.height else size.height.toFloat() / size.width
        texture.setDefaultBufferSize(size.width, size.height)
        val target = Surface(texture)
        panel.setup(lens, settings)
        overlay.onFocus = if (lens.minFocus > 0) { x, y ->
            val canFocus = settings.focusDiopters == null && controller?.isBusy() == false
            if (canFocus) controller?.tapFocus(x, y)
            canFocus
        } else null

        val token = ++generation
        val camera = CameraController(this, lens, object : CameraController.Listener {
            private fun current(action: () -> Unit) = runOnUiThread { if (generation == token) action() }

            override fun onOpened() = current {
                panel.setReady(true)
                android.util.Log.i("MiraCamera", "Ready ${lens.id} ${lens.name} preview $size")
            }
            override fun onClosed() = current { panel.setReady(false) }
            override fun onError(message: String) = current {
                panel.setBurst(0, 0)
                panel.setReady(false)
                toast(message)
            }
            override fun onBurstFailed(message: String) = current {
                panel.setBurst(0, 0)
                toast(message)
            }
            override fun onMeter(sample: CameraController.MeterSample) = current {
                panel.setMeter(sample.iso, sample.exposureNs, sample.focusDiopters)
            }
            override fun onBurstProgress(done: Int, total: Int) = current { panel.setBurst(done, total) }
            override fun onBurstDone(job: RawJob) {
                JobStore.enqueue(job)
                ProcessingService.start(applicationContext)
                current { panel.setBurst(0, 0) }
            }
        })
        controller = camera
        camera.updateSettings(settings)
        camera.start(target)
    }

    private fun closeCamera() {
        generation++
        val old = controller
        controller = null
        if (old != null) {
            releasing = true
            old.close {
                runOnUiThread {
                    releasing = false
                    if (!isDestroyed && preview.isAvailable) openIfReady()
                }
            }
        }
        panel.setBurst(0, 0)
        panel.setReady(false)
        overlay.onFocus = null
    }

    override fun onStatus(status: MergeStatus) = runOnUiThread {
        progress.scaleX = if (status.active) status.progress.coerceIn(0f, 1f) else 0f
    }

    override fun onFailed(message: String) = runOnUiThread { toast("合成失败，$message") }

    override fun onSaved() = runOnUiThread {
        if (resumed) photos.cover(panel.album)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        orientationListener.enable()
        photos.cover(panel.album)
        openIfReady()
    }

    override fun onPause() {
        resumed = false
        orientationListener.disable()
        super.onPause()
    }

    override fun onStop() {
        closeCamera()
        super.onStop()
    }

    override fun onDestroy() {
        photos.close()
        ProcessingService.listeners.remove(this)
        super.onDestroy()
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}
