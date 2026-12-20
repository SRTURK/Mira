package com.mira.capture

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.graphics.Bitmap
import android.graphics.Matrix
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
import android.widget.FrameLayout
import android.widget.ImageView
import android.graphics.Color
import com.mira.capture.ui.*
import android.widget.Toast
import com.mira.capture.ui.AspectBox
import com.mira.capture.ui.ControlPanel
import com.mira.capture.ui.GOLD
import com.mira.capture.ui.LensBar
import com.mira.capture.ui.OverlayView
import com.mira.capture.ui.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import android.view.HapticFeedbackConstants

class MainActivity : Activity(), MergeListener {
    private lateinit var box: AspectBox
    private lateinit var preview: TextureView
    private lateinit var overlay: OverlayView
    private lateinit var bar: LensBar
    private lateinit var panel: ControlPanel
    private lateinit var root: FrameLayout
    private lateinit var top: CameraTop
    private lateinit var frozen: ImageView
    private var picker: Picker? = null
    private val guides by lazy { CameraGuides(this,overlay) }
    private var angle = 0f
    private var haptic=true
    private var peaking=true
    private var shake=true
    private var slideEv=true
    private var prewarm=true
    private val prepareEngine=Runnable {
        if(resumed && prewarm && settings.multiFrame && controller?.isBusy()==false)
            com.prismraw.camera.SrEngine.prewarm(applicationContext,settings.night)
    }
    private fun scheduleEngine(){
        preview.removeCallbacks(prepareEngine)
        if(resumed && prewarm && settings.multiFrame)preview.postDelayed(prepareEngine,900)
    }
    private fun readOptions(){
        val prefs=getSharedPreferences("capture",MODE_PRIVATE)
        overlay.grid=prefs.getBoolean("grid",false)
        guides.level=prefs.getBoolean("level",false)
        overlay.showHistogram=prefs.getBoolean("histogram",true)
        overlay.showClipping=prefs.getBoolean("clipping",true)
        haptic=prefs.getBoolean("haptic",true)
        shake=prefs.getBoolean("shake",true)
        peaking=prefs.getBoolean("peaks",true)
        if(!peaking)overlay.clearPeaks()
        prewarm=prefs.getBoolean("prewarm",true)
        slideEv=prefs.getBoolean("slideEv",true)
        overlay.ev=settings.ev.takeIf {slideEv && settings.iso==null && settings.exposureNs==null}
        overlay.invalidate()
    }
    private var histogramAt=0L
    private var peakAt=0L
    private var geometry:PreviewGeometry?=null
    private var peakBitmap:Bitmap?=null
    private var meterBitmap:Bitmap?=null
    private var rotating: android.animation.ValueAnimator? = null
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
                val next=PhotoOrientation.update(deviceAngle,orientation) ?: return
                if(next==deviceAngle)return
                deviceAngle=next
                var end=-next.toFloat()
                while(end-angle>180)end-=360
                while(end-angle< -180)end+=360
                rotating?.cancel()
                rotating=top.motion(angle,end,240){
                    angle=it
                    top.angle=it
                    panel.angle=it
                    overlay.angle=it
                    for(i in 0 until bar.childCount)bar.getChildAt(i).rotation=it
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT in 30..34) window.setDecorFitsSystemWindows(false)
        if(Build.VERSION.SDK_INT>=30){
            window.attributes=window.attributes.apply{layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS}

        }
        buildUi()
        if (!hasCamera()) requestPermissions(arrayOf(Manifest.permission.CAMERA), 1)
        ProcessingService.listeners.add(this)
    }

    private fun buildUi() {
        root=FrameLayout(this).apply {setBackgroundColor(0xff131313.toInt())}
        val column=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        root.addView(column,-1,-1)
        top=CameraTop(this)
        preview=TextureView(this)
        overlay=OverlayView(this)
        frozen=ImageView(this).apply{scaleType=ImageView.ScaleType.CENTER_CROP;visibility=View.GONE}
        bar=LensBar(this)
        box=AspectBox(this).apply{
            addView(preview)
            addView(frozen)
            addView(this@MainActivity.overlay)
            addView(bar)
        }
        panel=ControlPanel(this)
        column.addView(top,-1,1)
        column.addView(box,LinearLayout.LayoutParams(-1,0,1f))
        column.addView(panel,-1,1)
        root.setOnApplyWindowInsetsListener { view, insets ->
            val safe=if(Build.VERSION.SDK_INT>=30)insets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                else android.graphics.Insets.of(insets.systemWindowInsetLeft,insets.systemWindowInsetTop,insets.systemWindowInsetRight,insets.systemWindowInsetBottom)
            view.setPadding(safe.left,safe.top,safe.right,safe.bottom)
            val w=resources.displayMetrics.widthPixels-safe.left-safe.right
            val h=resources.displayMetrics.heightPixels-safe.top-safe.bottom
            val scale=minOf(w/1200f,h/2220f)
            top.layoutParams=top.layoutParams.apply{height=(178*scale).toInt()}
            panel.layoutParams=panel.layoutParams.apply{height=(660*scale).toInt()}
            val margin=(w*.0467f).toInt()
            box.layoutParams=(box.layoutParams as LinearLayout.LayoutParams).apply{setMargins(margin,0,margin,0)}
            column.setPadding(0,0,0,maxOf(0,h-(2289*w/1200f).toInt()))
            preview.corner(w*.019f);frozen.corner(w*.019f);overlay.corner(w*.019f)
            insets
        }
        val prefs=getSharedPreferences("capture", MODE_PRIVATE)
        settings=settings.copy(output=OutputFormat.restore(prefs.getString("output",null)),
            look=Look.restore(prefs.getString("look",null)),superRes=prefs.getBoolean("super",true),night=prefs.getBoolean("night",false))
        top.settings=settings
        top.onTools={startActivity(android.content.Intent(this,SettingsActivity::class.java))}
        panel.album.setOnClickListener {
            if(controller?.isBusy()!=true)startActivity(android.content.Intent(this,AlbumActivity::class.java))
        }
        panel.onChange = {
            prefs.edit().putString("output",it.output.name).putBoolean("super",it.superRes).putBoolean("night",it.night).putString("look",it.look.name).apply()
            val changedMode=it.night!=settings.night || it.superRes!=settings.superRes
            settings=it
            if(changedMode)scheduleEngine()
            overlay.ev=it.ev.takeIf { _ -> slideEv && settings.iso==null && settings.exposureNs==null }
            if(it.focusDiopters==null)overlay.clearPeaks()
            top.settings=it
            panel.options(it)
            controller?.updateSettings(it)
        }
        top.notifyChange={panel.onChange?.invoke(it)}
        top.onExpand={if(it)panel.collapse()}
        panel.onReset={confirmSheet("重置参数","确认将当前参数重置为默认参数？","确认"){panel.reset()}}
        panel.onFilter={
            top.collapse()
            if(picker==null){
                val sheet=Picker(this,settings.look){look->
                    if(look!=null)panel.onChange?.invoke(settings.copy(look=look))
                    dismissPicker()
                }
                picker=sheet
                root.addView(sheet,-1,-1)
                sheet.translationY=root.height.toFloat()
                sheet.animate().translationY(0f).setDuration(315).setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
            }
        }
        panel.onShutter = onShutterClick@{
            if(top.collapse())return@onShutterClick
            if (controller?.captureBurst(deviceAngle ?: 0) == true) {
                panel.setBurst(0, panel.plannedFrames())
                if(haptic)panel.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                guides.capture(shake && settings.multiFrame)
                top.isEnabled=false
                overlay.isEnabled=false
                overlay.flash()
            }
        }
        bar.onSelect = { index ->
            if (index != lensIndex && controller?.isBusy() != true) {
                if(preview.isAvailable && preview.width>0 && preview.height>0){
                    frozen.animate().cancel()
                    val sample=PreviewSize(preview.width,preview.height).fit(32,32)
                    frozen.setImageBitmap(preview.getBitmap(sample.width,sample.height))
                    frozen.alpha=1f
                    frozen.visibility=View.VISIBLE
                }
                closeCamera()
                lensIndex = index
                bar.select(index)
                openIfReady()
            }
        }
        preview.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                // Finish the first TextureView layout before choosing camera buffers.
                preview.post { if(preview.surfaceTexture===st)openIfReady() }
            }
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                geometry?.let{st.setDefaultBufferSize(it.stream.width,it.stream.height)}
                updateTransform()
            }
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                closeCamera()
                return true
            }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
                val now=android.os.SystemClock.uptimeMillis()
                if(peaking && settings.focusDiopters!=null && now-peakAt>=80 && picker==null && controller?.isBusy()==false){
                    peakAt=now
                    val bitmap=peakBitmap?:sampleBitmap(576)?.also{peakBitmap=it}?:return
                    preview.getBitmap(bitmap)?.let { overlay.showPeaks(it) }
                }
                if(overlay.showHistogram && now-histogramAt>250 && controller?.isBusy()==false && picker==null){
                    histogramAt=now
                    val bitmap=meterBitmap?:sampleBitmap(96)?.also{meterBitmap=it}?:return
                    preview.getBitmap(bitmap)?.let { overlay.histogram(it) }
                }
            }
        }
        preview.addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_->updateTransform() }
        setContentView(root)
        if(Build.VERSION.SDK_INT>=30)root.post{root.windowInsetsController?.hide(WindowInsets.Type.statusBars())}
        root.requestApplyInsets()
    }

    private fun refreshCover(){
        val newest=JobStore.list().lastOrNull()
        val thumb=newest?.let{android.graphics.BitmapFactory.decodeFile(java.io.File(it.dir,"thumb.jpg").path)}
        if(thumb==null)photos.cover(panel.album)
        else {panel.album.scaleType=ImageView.ScaleType.CENTER_CROP;panel.album.setImageBitmap(thumb)}
    }

    private fun dismissPicker(){
        picker?.let{sheet->
            sheet.animate().translationY(root.height.toFloat()).setDuration(245).withEndAction{
                root.removeView(sheet);picker=null
            }.start()
        }
    }

    @Deprecated("legacy navigation")
    override fun onBackPressed(){
        if(picker!=null)dismissPicker()
        else if(!top.collapse()&&!panel.collapse())super.onBackPressed()
    }

    private fun hasCamera() = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code == 1) {
            if (hasCamera()) openIfReady() else toast("需要相机权限")
        }
    }

    private fun sampleBitmap(limit:Int):Bitmap? {
        val size=geometry?.frame?.fit(limit,limit)?:return null
        return Bitmap.createBitmap(size.width,size.height,Bitmap.Config.ARGB_8888)
    }

    private fun updateTransform(){
        val view=geometry?:return
        val w=preview.width
        val h=preview.height
        if(w<=0 || h<=0)return
        val (sx,sy)=view.textureScale(w,h)
        preview.setTransform(Matrix().apply {
            setScale(sx,sy,w*.5f,h*.5f)
            postRotate(-view.displayDegrees.toFloat(),w*.5f,h*.5f)
        })
    }

    private fun configurePreview(lens:Lens) {
        val degrees=when(preview.display?.rotation){
            Surface.ROTATION_90->90
            Surface.ROTATION_180->180
            Surface.ROTATION_270->270
            else->0
        }
        val next=lens.previewGeometry(degrees)
        if(geometry?.frame!=next.frame) {
            overlay.clearPeaks()
            peakBitmap=null
            meterBitmap=null
        }
        geometry=next
        box.frame=next.frame
        updateTransform()
    }

    override fun onConfigurationChanged(config:android.content.res.Configuration){
        super.onConfigurationChanged(config)
        root.requestApplyInsets()
        controller?.let{configurePreview(it.lens)}
    }

    private fun openIfReady() {
        if (!resumed || releasing || controller != null || !hasCamera()) return
        val texture = preview.surfaceTexture ?: return
        if (lenses.isEmpty()) {
            lenses = try {
                Lens.readAll(getSystemService(CameraManager::class.java)).filter { !it.isFront }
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
            box.requestLayout()
        }
        val lens = lenses[lensIndex]
        val size = lens.previewSize
        configurePreview(lens)
        texture.setDefaultBufferSize(size.width, size.height)
        panel.setup(lens, settings)
        overlay.onEv={ value ->
            if(settings.iso==null && settings.exposureNs==null && controller?.isBusy()==false){
                val ev=(value/lens.evSteps).roundToInt().coerceIn(lens.evRange)*lens.evSteps
                if(settings.ev!=ev){
                    panel.onChange?.invoke(settings.copy(ev=ev))
                    if(ev==0f)overlay.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
            }
        }
        overlay.onFocus = { x, y, hold ->
            panel.collapse()
            top.collapse()
            val canFocus=controller?.isBusy()==false
            if(canFocus){
                val (u,v)=checkNotNull(geometry).sensorPoint(x,y,overlay.width,overlay.height)
                controller?.tapFocus(u,v,hold)
            }
            canFocus
        }

        val token = ++generation
        val camera = CameraController(this, lens, object : CameraController.Listener {
            private fun current(action: () -> Unit) = runOnUiThread { if (generation == token) action() }

            override fun onFocusLock(locked:Boolean)=current { overlay.focusLock(locked) }
            override fun onOpened() = current {
                panel.setReady(true)
                scheduleEngine()
                frozen.animate().alpha(0f).setStartDelay(120).setDuration(280).withEndAction{
                    frozen.visibility=View.GONE;frozen.setImageDrawable(null)
                }.start()
                android.util.Log.i("MiraCamera", "Ready ${lens.id} ${lens.name} preview $size active=${lens.activeArray.width()}x${lens.activeArray.height()} view=${preview.width}x${preview.height}")
            }
            override fun onClosed() = current { panel.setReady(false) }
            override fun onError(message: String) = current {
                finishBurst()
                panel.setReady(false)
                toast(message)
            }
            override fun onBurstFailed(message: String) = current {
                finishBurst()
                toast(message)
            }
            override fun onMeter(sample: CameraController.MeterSample) = current {
                panel.setMeter(sample.iso, sample.exposureNs, sample.focusDiopters,sample.temperature)
            }
            override fun onBurstProgress(done: Int, total: Int) = current { panel.setBurst(done, total) }
            override fun onBurstDone(job: RawJob) {
                JobStore.enqueue(job)
                ProcessingService.start(applicationContext)
                current { finishBurst(true); refreshCover() }
            }
        })
        controller = camera
        camera.updateSettings(settings)
        camera.start(texture)
    }

    private fun finishBurst(success:Boolean=false){
        panel.setBurst(0,0)
        top.isEnabled=true
        overlay.isEnabled=true
        guides.capture(false)
        if(success && haptic)panel.performHapticFeedback(if(Build.VERSION.SDK_INT>=30)
            HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CLOCK_TICK)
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
        finishBurst()
        panel.setReady(false)
        overlay.clearPeaks()
        overlay.resetReticle()
        overlay.onEv=null
        overlay.onFocus = null
    }

    override fun onStatus(status: MergeStatus) = runOnUiThread {
        if (!status.active && resumed) refreshCover()
    }

    override fun onFailed(message: String) = runOnUiThread { toast(message) }

    override fun onSaved() = runOnUiThread {
        if (resumed && JobStore.list().size<=1) photos.cover(panel.album)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        if(!ProcessingService.current.active && JobStore.peek()!=null)ProcessingService.start(this)
        readOptions()
        if(controller!=null)scheduleEngine()
        guides.resume(true)
        orientationListener.enable()
        refreshCover()
        openIfReady()
    }

    override fun onPause() {
        resumed = false
        preview.removeCallbacks(prepareEngine)
        guides.resume(false)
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
