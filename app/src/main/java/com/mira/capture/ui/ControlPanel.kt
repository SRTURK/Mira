package com.mira.capture.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.mira.capture.BurstPolicy
import com.mira.capture.CaptureSettings
import com.mira.capture.Lens
import com.mira.capture.OutputFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

class ControlPanel(context: Context) : LinearLayout(context) {
    private enum class Param(val label: String) {
        EXPOSURE("快门"), ISO("ISO"), EV("EV"), WB("色温"), FOCUS("对焦")
    }

    var onChange: ((CaptureSettings) -> Unit)? = null
    var onShutter: (() -> Unit)? = null
    private lateinit var lens: Lens
    private var settings = CaptureSettings()
    private var selected = Param.EXPOSURE
    private var meterIso = 0
    private var meterExposure = 0L
    private var meterFocus = 0f
    private var exposures = listOf<Long>()
    private var sensitivities = listOf<Int>()

    private val controls = LinearLayout(context).apply { gravity = Gravity.CENTER }
    private val labels = mutableMapOf<Param, TextView>()
    private val values = mutableMapOf<Param, TextView>()
    private val auto = caption(13).apply {
        background = android.graphics.drawable.InsetDrawable(GradientDrawable().apply {
            setColor(0x18FFFFFF)
            cornerRadius = dp(18).toFloat()
        }, 0, dp(8), 0, dp(8))
        setOnClickListener { toggleAuto() }
    }
    private val slider = SeekBar(context).apply {
        thumbTintList = ColorStateList.valueOf(GOLD)
        progressTintList = ColorStateList.valueOf(GOLD)
        progressBackgroundTintList = ColorStateList.valueOf(0x44FFFFFF)
        splitTrack = false
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) adjust(progress)
            }
            override fun onStartTrackingTouch(bar: SeekBar) {}
            override fun onStopTrackingTouch(bar: SeekBar) {}
        })
    }
    val album = android.widget.ImageView(context).apply {
        contentDescription = "相册"
        background = GradientDrawable().apply {
            setColor(0xFF242529.toInt())
            cornerRadius = dp(12).toFloat()
        }
        clipToOutline = true
        scaleType = android.widget.ImageView.ScaleType.CENTER
        setImageResource(com.mira.capture.R.drawable.album)
    }
    private val format = caption(13).apply {
        setOnClickListener {
            val modes = OutputFormat.entries
            publish(settings.copy(output = modes[(settings.output.ordinal + 1) % modes.size]))
        }
        background = android.graphics.drawable.InsetDrawable(GradientDrawable().apply {
            setColor(0x18FFFFFF)
            cornerRadius = dp(18).toFloat()
        }, 0, dp(7), 0, dp(7))
        setPadding(dp(6), 0, dp(6), 0)
    }
    private val shutter = Shutter(context).apply {
        contentDescription = "拍摄"
        setOnClickListener { onShutter?.invoke() }
        isEnabled = false
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(8), 0, dp(8), 0)
        Param.entries.forEach { param ->
            val cell = LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER
                addView(caption(11).also { it.text = param.label; labels[param] = it }, -1, dp(18))
                addView(caption(14).also { values[param] = it }, -1, dp(22))
                setOnClickListener {
                    selected = param
                    render()
                }
            }
            controls.addView(cell, LayoutParams(0, dp(52), 1f))
        }
        addView(controls, -1, dp(52))
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, 0, 0)
            addView(auto, dp(60), dp(48))
            addView(slider, LayoutParams(0, dp(48), 1f))
        }, -1, dp(48))
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER
                addView(album, dp(48), dp(48))
            }, LayoutParams(0, dp(48), 1f))
            addView(shutter, dp(92), dp(92))
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER
                addView(format, dp(88), dp(48))
            }, LayoutParams(0, dp(48), 1f))
        }, -1, dp(92))
        visibility = INVISIBLE
    }

    private fun caption(size: Int) = TextView(context).apply {
        gravity = Gravity.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        maxLines = 1
        includeFontPadding = false
        setAutoSizeTextTypeUniformWithConfiguration(8, size, 1, TypedValue.COMPLEX_UNIT_DIP)
    }

    fun setup(lens: Lens, initial: CaptureSettings) {
        this.lens = lens
        meterIso = 0
        meterExposure = 0
        meterFocus = 0f
        val range = lens.exposureRange ?: 125_000L..1_000_000_000L
        val iso = lens.isoRange ?: 50..12800
        exposures = (listOf(8000,6400,5000,4000,3200,2500,2000,1600,1250,1000,800,640,
            500,400,320,250,200,160,125,100,80,60,50,40,30,25,20,15,13,10,8,6,5,4,3,2,1)
            .map { (1_000_000_000L / it).coerceIn(range) }).distinct()
        sensitivities = listOf(50,64,80,100,125,160,200,250,320,400,500,640,800,1000,1250,
            1600,2000,2500,3200,4000,5000,6400,8000,10000,12800,16000,20000,25600)
            .map { it.coerceIn(iso) }.distinct()

        settings = initial.copy(
            iso = initial.iso?.coerceIn(iso),
            exposureNs = initial.exposureNs?.coerceIn(range),
            focusDiopters = initial.focusDiopters?.coerceAtMost(lens.minFocus)?.takeIf { lens.minFocus > 0 },
            ev = evIndex(initial.ev) * lens.evSteps
        )
        for (p in Param.entries) {
            val visible = when (p) {
                Param.FOCUS -> lens.minFocus > 0
                Param.EV -> lens.evRange.first < lens.evRange.last
                else -> true
            }
            controls.getChildAt(p.ordinal).visibility = if (visible) VISIBLE else GONE
            if (p == selected && !visible) selected = Param.EXPOSURE
        }
        visibility = VISIBLE
        publish(settings)
    }

    fun setReady(ready: Boolean) {
        shutter.isEnabled = ready
        shutter.invalidate()
    }

    fun plannedFrames() = BurstPolicy.frames(settings, meterExposure, meterIso, lens.focal35)

    fun setBurst(done: Int, total: Int) {
        shutter.counter = if (total > 0) "$done/$total" else null
        shutter.progress = if (total == 0) null else done.toFloat() / total
        shutter.isEnabled = total == 0
        for (i in 0 until controls.childCount) controls.getChildAt(i).isEnabled = total == 0
        slider.isEnabled = total == 0
        auto.isEnabled = total == 0
        album.isEnabled = total == 0
        shutter.invalidate()
    }

    fun setMeter(iso: Int, exposure: Long, focus: Float) {
        if (shutter.progress != null) return
        if (meterIso == iso && meterExposure == exposure && meterFocus == focus) return
        meterIso = iso
        meterExposure = exposure
        meterFocus = focus
        render()
    }

    private fun evIndex(ev: Float) = (ev / lens.evSteps).roundToInt().coerceIn(lens.evRange)

    private fun render() {
        format.text = settings.output.label
        format.contentDescription = "输出格式 ${settings.output.label}，点按切换"
        format.setTextColor(if (settings.output.raw) GOLD else WHITE)
        val ns = settings.exposureNs ?: meterExposure
        val iso = settings.iso ?: meterIso
        val focus = settings.focusDiopters ?: meterFocus
        for (p in Param.entries) {
            val value = when (p) {
                Param.EXPOSURE -> when {
                    ns <= 0 -> "—"
                    ns >= 1_000_000_000 -> "%.1fs".format(Locale.US, ns / 1e9)
                    else -> "1/${(1e9 / ns).roundToInt()}"
                }
                Param.ISO -> if (iso > 0) iso.toString() else "—"
                Param.EV -> if (settings.manualExposure) "—" else "%+.1f".format(Locale.US, settings.ev)
                Param.WB -> settings.kelvin?.let { "${it}K" } ?: "自动"
                Param.FOCUS -> when {
                    settings.focusDiopters == null -> "AF"
                    focus <= 0.02f -> "∞"
                    else -> "%.2fm".format(Locale.US, 1f / focus)
                }
            }
            val active = p == selected
            val labelColor = if (active) GOLD else MUTED
            labels.getValue(p).apply { if (currentTextColor != labelColor) setTextColor(labelColor) }
            values.getValue(p).apply {
                if (text != value) text = value
                val color = if (active) GOLD else WHITE
                if (currentTextColor != color) setTextColor(color)
            }
            controls.getChildAt(p.ordinal).isSelected = active
        }
        val (limit, position) = when (selected) {
            Param.EXPOSURE -> exposures.lastIndex to exposures.indices.minBy { abs(ns - exposures[it]) }
            Param.ISO -> sensitivities.lastIndex to sensitivities.indices.minBy { abs(iso - sensitivities[it]) }
            Param.EV -> (lens.evRange.last - lens.evRange.first) to
                (evIndex(if (settings.manualExposure) 0f else settings.ev) - lens.evRange.first)
            Param.WB -> 77 to (((settings.kelvin ?: 5200) - 2300) / 100)
            Param.FOCUS -> 100 to (100 * focus / lens.minFocus).roundToInt()
        }
        slider.contentDescription = selected.label
        slider.max = limit
        slider.progress = position
        val action = if (selected == Param.EV) "归零" else "自动"
        if (auto.text != action) auto.text = action
        auto.setTextColor(if (isAuto()) GOLD else WHITE)
    }

    private fun isAuto() = when (selected) {
        Param.EXPOSURE, Param.ISO -> !settings.manualExposure
        Param.EV -> false
        Param.WB -> settings.kelvin == null
        Param.FOCUS -> settings.focusDiopters == null
    }

    private fun manual() = settings.copy(
        iso = settings.iso ?: meterIso.takeIf { it > 0 } ?: sensitivities.first(),
        exposureNs = settings.exposureNs ?: meterExposure.takeIf { it > 0 } ?: exposures.first(),
        ev = 0f
    )

    private fun toggleAuto() {
        publish(when (selected) {
            Param.EXPOSURE, Param.ISO -> if (isAuto()) manual() else settings.copy(iso = null, exposureNs = null)
            Param.EV -> settings.copy(iso = null, exposureNs = null, ev = 0f)
            Param.WB -> settings.copy(kelvin = if (isAuto()) 5200 else null)
            Param.FOCUS -> settings.copy(focusDiopters = if (isAuto()) meterFocus else null)
        })
    }

    private fun adjust(value: Int) {
        publish(when (selected) {
            Param.EXPOSURE -> manual().copy(exposureNs = exposures[value])
            Param.ISO -> manual().copy(iso = sensitivities[value])
            Param.EV -> settings.copy(iso = null, exposureNs = null, ev = (value + lens.evRange.first) * lens.evSteps)
            Param.WB -> settings.copy(kelvin = 2300 + 100 * value)
            Param.FOCUS -> settings.copy(focusDiopters = lens.minFocus * value / 100f)
        })
    }

    private fun publish(next: CaptureSettings) {
        settings = next
        render()
        onChange?.invoke(next)
    }

    private class Shutter(context: Context) : View(context) {
        var progress: Float? = null
        var counter: String? = null
        private val countPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF090A0C.toInt()
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
            textSize = dp(13).toFloat()
        }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun drawableStateChanged() {
            super.drawableStateChanged()
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val c = width / 2f
            val radius = dp(35).toFloat()
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(3).toFloat()
            paint.color = if (isEnabled) WHITE else 0x55FFFFFF
            canvas.drawCircle(c, c, radius, paint)
            progress?.let {
                paint.color = GOLD
                canvas.drawArc(c-radius, c-radius, c+radius, c+radius, -90f, 360f * it, false, paint)
            }
            paint.style = Paint.Style.FILL
            paint.color = if (progress != null) GOLD else if (isEnabled) WHITE else 0x66FFFFFF
            canvas.drawCircle(c, c, dp(if (isPressed || progress != null) 25 else 29).toFloat(), paint)
            counter?.let {
                val baseline = c - (countPaint.ascent() + countPaint.descent()) / 2f
                canvas.drawText(it, c, baseline, countPaint)
            }
        }
    }
}
