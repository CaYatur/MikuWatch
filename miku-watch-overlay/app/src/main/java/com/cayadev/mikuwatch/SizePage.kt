package com.cayadev.mikuwatch

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.RectF
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * v0.7.0: Miku's size. A slider with a true-to-scale picture of this screen, and the named sizes from
 * earlier versions below it. Every change is saved at once, so the Miku on the screen follows.
 */
class SizePage(
    private val activity: Activity, private val prefs: SharedPreferences,
    private val phoneLayout: Boolean, private val phone: Boolean, private val onChanged: () -> Unit
) {
    private fun dp(v: Float): Int = (v * activity.resources.displayMetrics.density).roundToInt()

    fun show() {
        val page = FullScreenPage(activity, phoneLayout, activity.getString(R.string.label_size_short))
        val preview = ScalePreview(activity, prefs, phone)
        page.column.addView(preview, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, if (phoneLayout) dp(230f) else dp(92f)
        ))
        val number = TextView(activity).apply {
            setTextColor(TEAL)
            textSize = 18f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, dp(6f), 0, 0)
        }
        page.column.addView(number)

        val largest = MikuSize.max(phone)
        val slider = SeekBar(activity).apply {
            max = largest - MikuSize.MIN_PERCENT
            contentDescription = activity.getString(R.string.label_size_short)
            progressTintList = ColorStateList.valueOf(TEAL)
            thumbTintList = ColorStateList.valueOf(TEAL)
        }
        val rows = HashMap<String, View>()
        fun percentNow() = MikuSize.toPercent(preview.pixels(Prefs.mikuSize(prefs, phone)), preview.screenW, preview.screenH, phone)
        fun refresh(fromSlider: Boolean = false) {
            val size = Prefs.mikuSize(prefs, phone)
            val percent = MikuSize.percentOf(size) ?: percentNow()
            number.text = activity.getString(R.string.value_percent, percent)
            if (!fromSlider) slider.progress = percent - MikuSize.MIN_PERCENT
            for ((id, row) in rows) {
                row.setBackgroundResource(if (id == size) R.drawable.bg_picker_option_selected else R.drawable.bg_picker_option)
                row.isSelected = id == size
            }
            preview.invalidate()
            onChanged()
        }
        fun save(size: String, fromSlider: Boolean = false) {
            prefs.edit().putString(Prefs.KEY_MIKU_SIZE, size).apply()
            refresh(fromSlider)
        }
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                if (fromUser) save(MikuSize.percent(value + MikuSize.MIN_PERCENT), fromSlider = true)
            }
            override fun onStartTrackingTouch(bar: SeekBar) {}
            override fun onStopTrackingTouch(bar: SeekBar) {}
        })
        fun step(by: Int) {
            val now = MikuSize.percentOf(Prefs.mikuSize(prefs, phone)) ?: percentNow()
            save(MikuSize.percent((now + by).coerceIn(MikuSize.MIN_PERCENT, largest)))
        }
        val line = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        line.addView(button("−", R.string.size_smaller) { step(-5) }, LinearLayout.LayoutParams(dp(40f), dp(40f)))
        line.addView(slider, LinearLayout.LayoutParams(0, dp(44f), 1f))
        line.addView(button("+", R.string.size_bigger) { step(5) }, LinearLayout.LayoutParams(dp(40f), dp(40f)))
        page.column.addView(line, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(6f) })

        for (id in choices(phone)) {
            val row = button(name(activity, id), 0) { save(id) }
            rows[id] = row
            page.column.addView(row, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(44f)
            ).apply { topMargin = dp(4f); bottomMargin = dp(4f) })
        }
        refresh()
        page.show()
    }

    private fun button(label: String, description: Int, onClick: () -> Unit) = TextView(activity).apply {
        text = label
        if (description != 0) contentDescription = activity.getString(description)
        setTextColor(TEXT)
        textSize = 14f
        gravity = Gravity.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        setBackgroundResource(R.drawable.bg_picker_option)
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    /** This screen in small, with Miku as big as she will be on it. */
    @SuppressLint("ViewConstructor")
    private class ScalePreview(context: Context, private val prefs: SharedPreferences, private val phone: Boolean) : View(context) {
        private val round = resources.configuration.isScreenRound
        val screenW: Float
        val screenH: Float
        private val style = MikuCharacter.styleOrDefault(Prefs.style(prefs))
        private val sprites = SpriteStore(resources, context.packageName) { invalidate() }.apply { load(style) }
        private val wardrobe = CosmeticRenderer(resources).apply { outfit = Cosmetics.outfit(prefs) }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val frame = RectF()
        private val rect = RectF()
        private val clip = Path()

        init {
            val p = Point()
            @Suppress("DEPRECATION")
            (context as Activity).windowManager.defaultDisplay.getRealSize(p)
            screenW = p.x.coerceAtLeast(1).toFloat()
            screenH = p.y.coerceAtLeast(1).toFloat()
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        /** Same rule as on the real screen; the system bars are guessed because they hardly matter here. */
        fun pixels(size: String): Float {
            val d = resources.displayMetrics.density
            return MikuSize.pixels(size, round, screenW, screenH, screenW - 6f * d, screenH - (if (phone) 60f else 6f) * d, d)
        }

        override fun onDraw(canvas: Canvas) {
            val k = min(width / screenW, height / screenH) * 0.97f
            val w = screenW * k; val h = screenH * k
            frame.set((width - w) / 2f, (height - h) / 2f, (width + w) / 2f, (height + h) / 2f)
            val corner = if (round) w / 2f else w * 0.09f
            clip.reset()
            clip.addRoundRect(frame, corner, corner, Path.Direction.CW)
            paint.style = Paint.Style.FILL
            paint.color = 0xFF10161D.toInt()
            canvas.drawPath(clip, paint)
            val size = pixels(Prefs.mikuSize(prefs, phone)) * k
            val bmp = sprites.get(Pose.WAVE, size)
            if (bmp != null) {
                canvas.save()
                canvas.clipPath(clip)
                // standing at the bottom of a phone, in the middle of a watch
                val y = if (round) frame.centerY() else (frame.bottom - h * 0.04f - size * MikuSize.HALF_H).coerceAtMost(frame.bottom)
                canvas.translate(frame.centerX(), y)
                wardrobe.draw(canvas, style, Pose.WAVE, size, behind = true)
                rect.set(-size / 2f, -size / 2f, size / 2f, size / 2f)
                paint.color = Color.WHITE
                canvas.drawBitmap(bmp, null, rect, paint)
                wardrobe.draw(canvas, style, Pose.WAVE, size, behind = false)
                canvas.restore()
            }
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = resources.displayMetrics.density * 1.5f
            paint.color = 0xFF39C5BB.toInt()
            canvas.drawPath(clip, paint)
        }
    }

    companion object {
        private const val TEXT = 0xFFE6EBF0.toInt()
        private const val TEAL = 0xFF39C5BB.toInt()

        fun choices(phone: Boolean): List<String> =
            if (phone) listOf(Prefs.SIZE_SMALL, Prefs.SIZE_MEDIUM, Prefs.SIZE_LARGE, Prefs.SIZE_GIANT, MikuSize.HUGE, MikuSize.percent(MikuSize.MAX_PHONE))
            else MikuSize.NAMED

        fun name(context: Context, size: String): String = when (size) {
            Prefs.SIZE_SMALL -> context.getString(R.string.size_small)
            Prefs.SIZE_MEDIUM -> context.getString(R.string.size_medium)
            Prefs.SIZE_LARGE -> context.getString(R.string.size_large)
            Prefs.SIZE_GIANT -> context.getString(R.string.size_giant)
            MikuSize.HUGE -> context.getString(R.string.size_huge)
            MikuSize.percent(MikuSize.MAX_PHONE) -> context.getString(R.string.size_full)
            else -> context.getString(R.string.value_percent, MikuSize.percentOf(size) ?: 0)
        }
    }
}
