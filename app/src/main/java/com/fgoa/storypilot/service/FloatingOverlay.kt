package com.fgoa.storypilot.service

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.fgoa.storypilot.R
import kotlin.math.abs

class FloatingOverlay(
    private val context: Context,
    private val onToggleRun: () -> Unit,
    private val onClose: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var rootView: View? = null
    private var btnToggle: ImageButton? = null
    private var tvStatus: TextView? = null
    private var params: WindowManager.LayoutParams? = null

    val isShowing: Boolean
        get() = rootView != null

    fun getScreenBounds(): android.graphics.Rect? {
        val view = rootView ?: return null
        if (!view.isAttachedToWindow) return null
        val loc = IntArray(2)
        view.getLocationOnScreen(loc)
        return android.graphics.Rect(
            loc[0] - 16,
            loc[1] - 16,
            loc[0] + view.width + 16,
            loc[1] + view.height + 16
        )
    }

    @SuppressLint("InflateParams", "ClickableViewAccessibility")
    fun show(initialRunning: Boolean, statusText: String) {
        if (rootView != null) {
            updateState(initialRunning, statusText)
            return
        }

        try {
            val themedContext = android.view.ContextThemeWrapper(context, R.style.Theme_FGOa)
            val view = LayoutInflater.from(themedContext).inflate(R.layout.overlay_control, null)
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = 24
                y = 140
            }

            btnToggle = view.findViewById(R.id.btnTogglePlay)
            tvStatus = view.findViewById(R.id.tvPillStatus)
            val btnClose = view.findViewById<ImageButton>(R.id.btnCloseOverlay)

            btnToggle?.setOnClickListener { onToggleRun() }
            btnClose?.setOnClickListener { onClose() }

            // Make the entire pill draggable so it never blocks important buttons in FGO.
            var downRawX = 0f
            var downRawY = 0f
            var startX = 0
            var startY = 0
            var moved = false

            view.setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downRawX = event.rawX
                        downRawY = event.rawY
                        startX = lp.x
                        startY = lp.y
                        moved = false
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - downRawX).toInt()
                        val dy = (event.rawY - downRawY).toInt()
                        if (abs(dx) > 6 || abs(dy) > 6) moved = true
                        lp.x = startX + dx
                        lp.y = startY + dy
                        try {
                            windowManager.updateViewLayout(view, lp)
                        } catch (_: Exception) {
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved) onToggleRun()
                        true
                    }
                    else -> false
                }
            }

            windowManager.addView(view, lp)
            rootView = view
            params = lp
            updateState(initialRunning, statusText)
        } catch (e: Exception) {
            rootView = null
            android.widget.Toast.makeText(
                context,
                "Lỗi hiện thanh nổi: ${e.message}",
                android.widget.Toast.LENGTH_LONG
            ).show()
        }
    }

    fun updateState(isRunning: Boolean, statusText: String) {
        tvStatus?.text = statusText
        btnToggle?.apply {
            setImageResource(if (isRunning) R.drawable.ic_pause else R.drawable.ic_play)
            val tintColor = if (isRunning) R.color.green_ok else R.color.gold_accent
            backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(context, tintColor))
        }
    }

    fun hide() {
        rootView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
            }
        }
        rootView = null
        btnToggle = null
        tvStatus = null
        params = null
    }
}
