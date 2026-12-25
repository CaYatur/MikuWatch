package com.cayadev.mikuwatch

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Full-screen pure-black page on top of the settings, used by the option lists and the wardrobe.
 * Round-watch friendly; Back or a swipe to the right closes it. Fill [column], then call [show].
 */
class FullScreenPage(private val activity: Activity, private val phoneLayout: Boolean, title: String) {
    val dialog = Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
    val scroll = ScrollView(activity).apply {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        isFocusable = true
        isFocusableInTouchMode = true
    }
    val column = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        // generous padding so nothing is clipped by the round bezel
        if (phoneLayout) setPadding(dp(20f), dp(20f), dp(20f), dp(28f))
        else setPadding(dp(34f), dp(40f), dp(34f), dp(64f))
    }
    private val pageWidth =
        if (phoneLayout) minOf(dp(460f), activity.resources.displayMetrics.widthPixels) else activity.resources.displayMetrics.widthPixels
    /** Width left for the content of [column]. */
    val contentWidth: Int get() = pageWidth - column.paddingLeft - column.paddingRight

    init {
        column.addView(TextView(activity).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(12f))
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    private fun dp(v: Float): Int = (v * activity.resources.displayMetrics.density).roundToInt()

    fun show() {
        // swipe right anywhere (even over the list) cancels
        val slop = ViewConfiguration.get(activity).scaledTouchSlop * 3
        var downX = 0f
        var downY = 0f
        val root = object : FrameLayout(activity) {
            override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = e.x - downX
                        val dy = e.y - downY
                        if (dx > slop && dx > abs(dy) * 1.5f) return true
                    }
                }
                return super.onInterceptTouchEvent(e)
            }

            override fun onTouchEvent(e: MotionEvent): Boolean {
                if (e.actionMasked == MotionEvent.ACTION_UP) dialog.cancel()
                return true
            }
        }.apply { setBackgroundColor(Color.BLACK) }

        scroll.addView(column, FrameLayout.LayoutParams(
            if (phoneLayout) pageWidth else FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL
        ))
        root.addView(scroll, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        if (phoneLayout) {
            root.setOnApplyWindowInsetsListener { _, insets ->
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    val sys = insets.getInsets(
                        android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout()
                    )
                    column.setPadding(dp(20f) + sys.left, dp(20f) + sys.top, dp(20f) + sys.right, dp(28f) + sys.bottom)
                }
                insets
            }
        }

        dialog.setContentView(root)
        dialog.window?.let { w ->
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            w.setBackgroundDrawable(ColorDrawable(Color.BLACK))
        }
        dialog.setCancelable(true)
        dialog.show()
        scroll.requestFocus() // Wear OS rotary bezel / crown scrolling
    }
}
