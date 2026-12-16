package com.mira.capture

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.mira.capture.ui.GOLD
import com.mira.capture.ui.dp

class AlbumActivity : Activity() {
    private val library by lazy { PhotoLibrary(this) }
    private var items = emptyList<Photo>()
    private var index = 0
    private var deleting = false
    private val image by lazy { ZoomPhotoView(this, library, ::move) }
    private val message by lazy { label("") }
    private val title by lazy { label("") }
    private val count by lazy { label("") }
    private val previous by lazy { label("‹", "上一张") { move(-1) } }
    private val next by lazy { label("›", "下一张") { move(1) } }
    private val remove by lazy { label("删除") { confirm() }.apply { setTextColor(0xFFFF8585.toInt()) } }

    private fun label(value: String, description: String = value, action: (() -> Unit)? = null) =
        TextView(this).apply {
            text = value
            textSize = if (value == "‹" || value == "›") 32f else 16f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            if (action != null) {
                contentDescription = description
                setBackgroundResource(android.R.drawable.list_selector_background)
                setOnClickListener { action() }
            }
        }

    private fun row(left: TextView, center: TextView, right: TextView) = LinearLayout(this).apply {
        addView(left, dp(76), -1)
        addView(center, LinearLayout.LayoutParams(0, -1, 1f))
        addView(right, dp(76), -1)
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            addView(row(label("返回") { finish() }, title, remove), -1, dp(56))
            addView(FrameLayout(context).apply {
                addView(image, -1, -1)
                addView(message, -1, -1)
            }, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(row(previous, count, next), -1, dp(64))
        }
        if (Build.VERSION.SDK_INT >= 30) {
            @Suppress("DEPRECATION")
            window.setDecorFitsSystemWindows(false)
            root.setOnApplyWindowInsetsListener { v, insets ->
                val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(safe.left, safe.top, safe.right, safe.bottom)
                insets
            }
        }
        title.setTextColor(GOLD)
        setContentView(root)
        refresh(state?.getString("uri"))
    }

    private fun refresh(selected: String?) {
        remove.isEnabled = false
        library.list { result ->
            deleting = false
            items = result.orEmpty()
            val found = items.indexOfFirst { it.uri.toString() == selected }
            index = if (found >= 0) found else index.coerceAtMost(items.lastIndex).coerceAtLeast(0)
            showPhoto()
            if (result == null) message.text = "无法读取相册"
        }
    }

    private fun move(delta: Int) {
        if (deleting || index + delta !in items.indices) return
        index += delta
        showPhoto()
    }

    private fun showPhoto() {
        val photo = items.getOrNull(index)
        image.bind(photo)
        image.contentDescription = photo?.name
        previous.isEnabled = index > 0
        next.isEnabled = index < items.lastIndex
        remove.isEnabled = photo != null
        for (button in listOf(previous, next, remove)) button.alpha = if (button.isEnabled) 1f else .25f
        count.text = if (photo == null) "" else "${index + 1} / ${items.size}"
        title.text = when {
            photo == null -> "相册"
            photo.raw -> "RAW"
            else -> "JPG"
        }
        message.text = if (photo == null) "还没有照片" else ""
        if (photo != null) library.preview(photo) {
            image.bind(photo, it)
            if (it == null) message.text = "无法预览"
        }
    }

    private fun confirm() {
        val photo = items.getOrNull(index) ?: return
        AlertDialog.Builder(this)
            .setTitle("永久删除这张照片？")
            .setMessage(photo.name)
            .setNegativeButton("取消", null)
            .setPositiveButton("删除") { _, _ ->
                deleting = true
                image.bind(null)
                remove.isEnabled = false
                library.delete(photo) { ok ->
                    if (ok != true) Toast.makeText(this, "删除失败", Toast.LENGTH_SHORT).show()
                    refresh(null)
                }
            }.show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("uri", items.getOrNull(index)?.uri?.toString())
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        library.close()
        super.onDestroy()
    }
}
