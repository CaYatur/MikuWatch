package com.cayadev.mikuwatch

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * v0.7.0: the wardrobe in the settings. The first page shows Miku and a row per slot; a row opens the
 * items of that slot as pictures with a colour strip. Every tap is saved at once, so the Miku on the
 * screen changes together with the preview.
 */
class Wardrobe(
    private val activity: Activity, private val prefs: SharedPreferences,
    private val phoneLayout: Boolean, private val onChanged: () -> Unit
) {
    private var open: FullScreenPage? = null
    private var openItems: FullScreenPage? = null

    private fun dp(v: Float): Int = (v * activity.resources.displayMetrics.density).roundToInt()

    fun dismiss() {
        for (p in listOf(openItems, open)) try { p?.dialog?.dismiss() } catch (_: Exception) {}
        openItems = null
        open = null
    }

    fun show() {
        dismiss()
        val page = FullScreenPage(activity, phoneLayout, activity.getString(R.string.label_wardrobe))
        open = page
        val preview = MikuPreview(activity, prefs)
        page.column.addView(preview, previewParams())

        val values = HashMap<CosmeticSlot, TextView>()
        fun refresh() {
            preview.refresh()
            for ((slot, v) in values) v.text = name(slot, Cosmetics.chosen(prefs, slot))
            onChanged()
        }
        for (slot in CosmeticSlot.MENU) {
            page.column.addView(slotRow(slot, values) { showItems(slot) { refresh() } }, rowParams())
        }
        page.column.addView(textButton(R.string.wardrobe_shuffle) { Cosmetics.shuffle(prefs, Random.Default); refresh() }, rowParams())
        page.column.addView(textButton(R.string.wardrobe_reset) { Cosmetics.reset(prefs); refresh() }, rowParams())
        page.dialog.setOnDismissListener { if (open === page) open = null }
        refresh()
        page.show()
    }

    private fun previewParams(): LinearLayout.LayoutParams {
        val s = if (phoneLayout) dp(190f) else dp(104f)
        return LinearLayout.LayoutParams(s, s).apply { bottomMargin = dp(8f) }
    }

    private fun rowParams() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(4f); bottomMargin = dp(4f) }

    private fun name(slot: CosmeticSlot, id: String): String = activity.getString(
        when (id) {
            Cosmetics.AUTO -> R.string.cos_auto
            Cosmetics.NONE -> R.string.cos_none
            else -> Cosmetics.find(slot, id)?.label ?: R.string.cos_none
        }
    )

    private fun slotRow(slot: CosmeticSlot, values: MutableMap<CosmeticSlot, TextView>, onClick: () -> Unit): View {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_picker_option)
            setPadding(dp(14f), dp(7f), dp(12f), dp(7f))
            minimumHeight = dp(48f)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
        val texts = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(activity).apply {
            setText(slot.label)
            setTextColor(LABEL)
            textSize = 12f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        texts.addView(TextView(activity).apply {
            setTextColor(TEAL)
            textSize = 14f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            values[slot] = this
        })
        row.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(ImageView(activity).apply {
            setImageResource(R.drawable.ic_chevron_right)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(16f), dp(16f)).apply { marginStart = dp(6f) })
        return row
    }

    private fun textButton(label: Int, onClick: () -> Unit) = TextView(activity).apply {
        setText(label)
        setTextColor(TEXT)
        textSize = 14f
        gravity = Gravity.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        setBackgroundResource(R.drawable.bg_picker_option)
        setPadding(dp(12f), dp(9f), dp(12f), dp(9f))
        minimumHeight = dp(44f)
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    // ---------------------------------------------------------------- items of one slot

    private fun showItems(slot: CosmeticSlot, changed: () -> Unit) {
        val page = FullScreenPage(activity, phoneLayout, activity.getString(slot.label))
        openItems = page
        val preview = MikuPreview(activity, prefs)
        page.column.addView(preview, previewParams())

        val colors = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        val tiles = HashMap<String, View>()
        val pictures = HashMap<String, ImageView>()

        fun colorValue(): Int = Cosmetics.COLORS.firstOrNull { it.id == Cosmetics.chosenColor(prefs, slot) }?.color ?: 0
        fun refresh() {
            val chosen = Cosmetics.chosen(prefs, slot)
            preview.refresh()
            for ((id, tile) in tiles) {
                tile.setBackgroundResource(if (id == chosen) R.drawable.bg_picker_option_selected else R.drawable.bg_picker_option)
                tile.isSelected = id == chosen
            }
            fillColors(colors, slot, page.contentWidth) { id ->
                prefs.edit().putString(slot.colorKey, id).apply()
                val item = Cosmetics.find(slot, Cosmetics.chosen(prefs, slot))
                if (item != null) pictures[item.id]?.setImageBitmap(icon(item, colorValue()))
                refresh()
            }
            changed()
        }
        fun pick(id: String) {
            // a new item starts in its own colour
            if (id != Cosmetics.chosen(prefs, slot)) {
                val old = Cosmetics.find(slot, Cosmetics.chosen(prefs, slot))
                if (old != null && old.colorable) pictures[old.id]?.setImageBitmap(icon(old, 0))
                prefs.edit().putString(slot.itemKey, id).remove(slot.colorKey).apply()
            }
            refresh()
        }

        page.column.addView(colors, rowParams())
        for (id in if (slot == CosmeticSlot.HAT) listOf(Cosmetics.AUTO, Cosmetics.NONE) else listOf(Cosmetics.NONE)) {
            val b = textButton(if (id == Cosmetics.AUTO) R.string.cos_auto else R.string.cos_none) { pick(id) }
            tiles[id] = b
            page.column.addView(b, rowParams())
        }
        val gap = dp(6f)
        val columns = ((page.contentWidth + gap) / (dp(48f) + gap)).coerceIn(2, 5)
        val side = (page.contentWidth - gap * (columns - 1)) / columns
        var row = LinearLayout(activity)
        Cosmetics.items(slot).forEachIndexed { i, item ->
            if (i % columns == 0) {
                row = LinearLayout(activity)
                page.column.addView(row, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = gap })
            }
            val image = ImageView(activity).apply {
                setImageBitmap(icon(item, if (item.id == Cosmetics.chosen(prefs, slot)) colorValue() else 0))
                scaleType = ImageView.ScaleType.FIT_CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            pictures[item.id] = image
            val tile = FrameLayout(activity).apply {
                val p = side / 8
                setPadding(p, p, p, p)
                addView(image)
                isClickable = true
                isFocusable = true
                contentDescription = activity.getString(item.label)
                setOnClickListener { pick(item.id) }
            }
            tiles[item.id] = tile
            row.addView(tile, LinearLayout.LayoutParams(side, side).apply { if (i % columns != 0) marginStart = gap })
        }
        page.dialog.setOnDismissListener { if (openItems === page) openItems = null }
        refresh()
        page.show()
    }

    /** Colour dots for the chosen item; empty when it has none. The first dot is the item's own colour. */
    private fun fillColors(box: LinearLayout, slot: CosmeticSlot, width: Int, onPick: (String) -> Unit) {
        box.removeAllViews()
        val item = Cosmetics.find(slot, Cosmetics.chosen(prefs, slot)) ?: return
        if (!item.colorable) return
        val current = Cosmetics.chosenColor(prefs, slot)
        val dots = listOf(Triple(Cosmetics.OWN_COLOR, item.color, R.string.color_own)) +
            Cosmetics.COLORS.map { Triple(it.id, it.color, it.label) }
        val touch = dp(36f).coerceAtMost(width / 5)
        val perRow = (width / touch).coerceAtMost(dots.size)
        var row = LinearLayout(activity)
        dots.forEachIndexed { i, (id, color, label) ->
            if (i % perRow == 0) {
                row = LinearLayout(activity).apply { gravity = Gravity.CENTER }
                box.addView(row)
            }
            val cell = FrameLayout(activity).apply {
                isClickable = true
                isFocusable = true
                isSelected = id == current
                contentDescription = activity.getString(label)
                setOnClickListener { onPick(id) }
            }
            if (id == current) cell.addView(dot(Color.WHITE), FrameLayout.LayoutParams(dp(27f), dp(27f), Gravity.CENTER))
            cell.addView(dot(color), FrameLayout.LayoutParams(dp(21f), dp(21f), Gravity.CENTER))
            row.addView(cell, LinearLayout.LayoutParams(touch, touch))
        }
    }

    private fun dot(color: Int) = View(activity).apply {
        setBackgroundResource(R.drawable.bg_color_dot)
        backgroundTintList = ColorStateList.valueOf(color)
    }

    /** The item's picture without the empty area around it. */
    private fun icon(item: CosmeticItem, color: Int): Bitmap? {
        val b = CosmeticRenderer.picture(activity.resources, item, color, dp(72f)) ?: return null
        val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        var l = b.width; var t = b.height; var r = -1; var m = -1
        for (y in 0 until b.height) for (x in 0 until b.width) {
            if (px[y * b.width + x] ushr 24 > 16) {
                if (x < l) l = x
                if (x > r) r = x
                if (y < t) t = y
                if (y > m) m = y
            }
        }
        return if (r < l) b else Bitmap.createBitmap(b, l, t, r - l + 1, m - t + 1)
    }

    /** Miku in her current clothes; a tap shows the next pose. */
    private class MikuPreview(context: Context, private val prefs: SharedPreferences) : View(context) {
        private val renderer = CosmeticRenderer(resources)
        private val style = MikuCharacter.styleOrDefault(Prefs.style(prefs))
        private val poses = listOf(Pose.WAVE, Pose.IDLE, Pose.WALK1, Pose.HAPPY, Pose.SIT, Pose.SLEEP)
        private var index = 0
        private var sprite: Bitmap? = null
        private val rect = RectF()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        init {
            contentDescription = context.getString(R.string.wardrobe_preview)
            setOnClickListener { index = (index + 1) % poses.size; loadSprite(); invalidate() }
            loadSprite()
        }

        private fun loadSprite() {
            val name = MikuCharacter.drawableName(style, poses[index])
            @Suppress("DiscouragedApi") // same lookup as the overlay: the names are built from style and pose
            val id = resources.getIdentifier(name, "drawable", context.packageName)
            sprite = if (id == 0) null else
                BitmapFactory.decodeResource(resources, id, BitmapFactory.Options().apply { inScaled = false })
        }

        fun refresh() {
            renderer.outfit = Cosmetics.outfit(prefs)
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val bmp = sprite ?: return
            val size = min(width, height) / 1.12f // room for tall hats and wings
            canvas.save()
            canvas.translate(width / 2f, height / 2f + size * .05f)
            renderer.draw(canvas, style, poses[index], size, behind = true)
            rect.set(-size / 2f, -size / 2f, size / 2f, size / 2f)
            canvas.drawBitmap(bmp, null, rect, paint)
            renderer.draw(canvas, style, poses[index], size, behind = false)
            canvas.restore()
        }
    }

    private companion object {
        const val LABEL = 0xFF9BA7B4.toInt()
        const val TEXT = 0xFFE6EBF0.toInt()
        const val TEAL = 0xFF39C5BB.toInt()
    }
}
