package com.mira.capture.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.mira.capture.Lens
import com.mira.capture.R
import kotlin.math.roundToInt

internal fun View.dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
internal const val GOLD = 0xFFE8C27A.toInt()
internal const val WHITE = 0xFFF4F5F7.toInt()
internal const val MUTED = 0xFFA2A7AD.toInt()

class LensBar(context: Context) : HorizontalScrollView(context) {
    var onSelect: ((Int) -> Unit)? = null
    private val row = LinearLayout(context).apply { gravity = Gravity.CENTER }

    init {
        isFillViewport = true
        isHorizontalScrollBarEnabled = false
        addView(row, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
    }

    fun bind(lenses: List<Lens>, active: Int) {
        visibility = if (lenses.size > 1) VISIBLE else GONE
        row.removeAllViews()
        lenses.forEachIndexed { index, lens ->
            val button = TextView(context).apply {
                gravity = Gravity.CENTER
                text = lens.name
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                if (lens.isFront) {
                    setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_front, 0, 0, 0)
                    compoundDrawablePadding = dp(5)
                }
                contentDescription = (if (lens.isFront) "前置 " else "后置 ") + lens.name
                setOnClickListener { onSelect?.invoke(index) }
            }
            row.addView(button, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(48)))
        }
        select(active)
    }

    fun select(index: Int) {
        for (i in 0 until row.childCount) {
            val button = row.getChildAt(i) as TextView
            val active = i == index
            val color = if (active) GOLD else WHITE
            button.isSelected = active
            button.setTextColor(color)
            button.compoundDrawables[0]?.mutate()?.setTint(color)
            button.background = if (active) android.graphics.drawable.InsetDrawable(
                GradientDrawable().apply {
                    setColor(0x24E8C27A)
                    cornerRadius = dp(20).toFloat()
                }, dp(2), dp(8), dp(2), dp(8)
            ) else null
            button.setPadding(dp(16), 0, dp(16), 0)
            if (active) post { smoothScrollTo(button.left + (button.width - width) / 2, 0) }
        }
    }
}
