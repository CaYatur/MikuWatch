package com.cayadev.mikuwatch

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface

/**
 * v0.3.0: draws the floating clock in one of 6 designs, using one of 5 selectable fonts.
 * All coordinates are window-local; the window is [w] x [h] (clockW x clockH).
 *
 * Centering: each font gets a fixed text size derived from its worst-case digit pair width and
 * its digit ink height, so the size never jumps between minutes. The baseline is computed from the
 * union of the actual digit ink bounds (getTextBounds), so digits are optically centered even for
 * fonts whose glyphs sit oddly relative to the baseline (e.g. CaYa Font).
 *
 * CaYa Font has no ':' glyph, so for that font the separator is drawn as two round dots.
 */
class ClockRenderer(private val assets: AssetManager, private val density: Float) {

    var design: String = Prefs.DESIGN_CYBER_PILL; private set
    var font: String = Prefs.FONT_CAYA; private set
    var accent: String = Prefs.ACCENT_TEAL; private set

    // v0.4 accent palette (defaults reproduce the original teal look exactly)
    private var acc = Color.parseColor("#FF39C5BB")
    private var accGlowSoft = Color.parseColor("#AA39C5BB")
    private var accGlowText = Color.parseColor("#CC39C5BB")
    private var accGlowFaint = Color.parseColor("#8839C5BB")
    private var accNeonCore = Color.parseColor("#FF7FF4EC")
    private var accNeonOuter = Color.parseColor("#FF00E5FF")
    private var accDot = Color.parseColor("#FFFF8AD8")
    private val pink = Color.parseColor("#FFFF6FC1")

    private val typefaces = HashMap<String, Typeface>()

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        textAlign = Paint.Align.LEFT
    }
    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val rect = RectF()
    private val rect2 = RectF()
    private val bounds = Rect()
    private val path = Path()

    // layout cache (recomputed when font or window size changes)
    private var layoutKey = ""
    private var textSize = 20f
    private var baselineOffset = 0f   // baseline relative to vertical center
    private var inkTop = 0f           // digit ink top relative to baseline (negative)
    private var inkBottom = 0f
    private var pairWidth = 0f        // widest two-digit pair
    private var sepWidth = 0f
    private var synthColon = false

    private fun dp(v: Float) = v * density

    fun setAppearance(design: String?, font: String?, accent: String? = this.accent) {
        this.design = if (design in Prefs.CLOCK_DESIGNS) design!! else Prefs.DESIGN_CYBER_PILL
        this.font = if (font in Prefs.CLOCK_FONTS) font!! else Prefs.FONT_CAYA
        this.accent = if (accent in Prefs.CLOCK_ACCENTS) accent!! else Prefs.ACCENT_TEAL
        applyAccentPalette()
        layoutKey = ""
    }

    private fun withAlpha(c: Int, a: Int) = (c and 0x00FFFFFF) or (a shl 24)

    private fun mix(c: Int, other: Int, t: Float): Int {
        val r = (Color.red(c) + (Color.red(other) - Color.red(c)) * t).toInt()
        val g = (Color.green(c) + (Color.green(other) - Color.green(c)) * t).toInt()
        val b = (Color.blue(c) + (Color.blue(other) - Color.blue(c)) * t).toInt()
        return Color.rgb(r, g, b)
    }

    private fun applyAccentPalette() {
        accDot = pink
        when (accent) {
            Prefs.ACCENT_PINK -> {
                acc = Color.parseColor("#FFFF6FC1"); accNeonCore = Color.parseColor("#FFFFB3E0"); accNeonOuter = Color.parseColor("#FFFF4FB8")
                accDot = Color.parseColor("#FF39C5BB")
            }
            Prefs.ACCENT_GOLD -> {
                acc = Color.parseColor("#FFFFD166"); accNeonCore = Color.parseColor("#FFFFE7A8"); accNeonOuter = Color.parseColor("#FFFFC233")
            }
            Prefs.ACCENT_VIOLET -> {
                acc = Color.parseColor("#FFB388FF"); accNeonCore = Color.parseColor("#FFD9C6FF"); accNeonOuter = Color.parseColor("#FF9D6BFF")
            }
            Prefs.ACCENT_ICE -> {
                acc = Color.parseColor("#FFFFFFFF"); accNeonCore = Color.parseColor("#FFFFFFFF"); accNeonOuter = Color.parseColor("#FFBFEFFF")
            }
            else -> {
                acc = Color.parseColor("#FF39C5BB"); accNeonCore = Color.parseColor("#FF7FF4EC"); accNeonOuter = Color.parseColor("#FF00E5FF")
            }
        }
        accGlowSoft = withAlpha(acc, 0xAA)
        accGlowText = withAlpha(acc, 0xCC)
        accGlowFaint = withAlpha(acc, 0x88)
    }

    private fun isTeal() = accent == Prefs.ACCENT_TEAL

    private fun typefaceFor(f: String): Typeface = typefaces.getOrPut(f) {
        try {
            when (f) {
                Prefs.FONT_CAYA -> Typeface.createFromAsset(assets, "fonts/caya_font.otf")
                Prefs.FONT_PIXEL -> Typeface.createFromAsset(assets, "fonts/pixelify_sans.ttf")
                Prefs.FONT_MONO -> Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                Prefs.FONT_SERIF -> Typeface.create(Typeface.SERIF, Typeface.BOLD)
                else -> Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
        } catch (e: Exception) {
            Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
    }

    // ------------------------------------------------------------------ layout

    private fun inkBoundsOf(s: String): Rect {
        text.getTextBounds(s, 0, s.length, bounds)
        return Rect(bounds)
    }

    private fun ensureLayout(w: Float, h: Float) {
        val key = "$design|$font|${w}x$h"
        if (key == layoutKey) return
        text.typeface = typefaceFor(font)
        synthColon = font == Prefs.FONT_CAYA
        text.textSize = 100f

        // union of digit ink bounds
        var top = Float.MAX_VALUE; var bottom = -Float.MAX_VALUE
        for (d in '0'..'9') {
            val b = inkBoundsOf(d.toString())
            if (b.isEmpty) continue
            top = minOf(top, b.top.toFloat()); bottom = maxOf(bottom, b.bottom.toFloat())
        }
        if (top > bottom) { top = -70f; bottom = 0f }

        var pair = 0f
        for (a in '0'..'9') for (b in '0'..'9') pair = maxOf(pair, text.measureText("$a$b"))
        val sep = if (synthColon) 100f * 0.30f else maxOf(text.measureText(":"), 100f * 0.18f)
        val total = pair * 2f + sep
        val inkH = bottom - top

        // space reserved by the design's frame
        val maxTextW = w * when (design) {
            Prefs.DESIGN_NEON_GLOW, Prefs.DESIGN_MINIMAL -> 0.90f
            Prefs.DESIGN_MIKU_RIBBON -> 0.78f
            else -> 0.80f
        }
        val maxInkH = h * when (design) {
            Prefs.DESIGN_NEON_GLOW, Prefs.DESIGN_MINIMAL -> 0.74f
            else -> 0.60f
        }
        val size = 100f * minOf(maxTextW / total, maxInkH / inkH)
        textSize = size
        text.textSize = size
        val k = size / 100f
        inkTop = top * k; inkBottom = bottom * k
        pairWidth = pair * k; sepWidth = sep * k
        baselineOffset = -(inkTop + inkBottom) / 2f
        layoutKey = key
    }

    // ------------------------------------------------------------------ text

    /** Draws "HH:MM" centered at [cx], baseline [baseline]. Paints are configured by the caller. */
    private fun drawTime(canvas: Canvas, time: String, cx: Float, baseline: Float, paint: Paint) {
        val hh = time.substring(0, 2)
        val mm = time.substring(time.length - 2)
        val sep = sepWidth
        val total = pairWidth * 2f + sep
        var x = cx - total / 2f
        // each pair centered in its slot keeps proportional fonts balanced
        val hw = paint.measureText(hh)
        canvas.drawText(hh, x + (pairWidth - hw) / 2f, baseline, paint)
        x += pairWidth
        if (synthColon) {
            drawSynthColon(canvas, x + sep / 2f, baseline, paint)
        } else {
            val sw = paint.measureText(":")
            canvas.drawText(":", x + (sep - sw) / 2f, baseline, paint)
        }
        x += sep
        val mw = paint.measureText(mm)
        canvas.drawText(mm, x + (pairWidth - mw) / 2f, baseline, paint)
    }

    /** Two round dots matching CaYa Font's rounded marker strokes. */
    private fun drawSynthColon(canvas: Canvas, cx: Float, baseline: Float, paint: Paint) {
        val inkH = inkBottom - inkTop
        val r = inkH * 0.085f
        val top = baseline + inkTop
        val savedStyle = paint.style
        paint.style = Paint.Style.FILL
        canvas.drawCircle(cx, top + inkH * 0.32f, r, paint)
        canvas.drawCircle(cx, top + inkH * 0.70f, r, paint)
        paint.style = savedStyle
    }

    private fun configureText(color: Int) {
        text.shader = null
        text.color = color
        text.style = Paint.Style.FILL
        text.clearShadowLayer()
        text.textSize = textSize
    }

    // ------------------------------------------------------------------ designs

    fun draw(canvas: Canvas, w: Float, h: Float, time: String, dragging: Boolean) {
        ensureLayout(w, h)
        text.textSize = textSize
        val cx = w / 2f
        val cy = h / 2f
        val baseline = cy + baselineOffset
        when (design) {
            Prefs.DESIGN_NEON_GLOW -> drawNeon(canvas, w, h, cx, baseline, time)
            Prefs.DESIGN_MIKU_RIBBON -> drawRibbon(canvas, w, h, cx, cy, baseline, time, dragging)
            Prefs.DESIGN_RETRO_LCD -> drawLcd(canvas, w, h, cx, baseline, time)
            Prefs.DESIGN_MINIMAL -> drawMinimal(canvas, cx, baseline, time)
            Prefs.DESIGN_KAWAII_BUBBLE -> drawKawaii(canvas, w, h, cx, cy, baseline, time, dragging)
            else -> drawCyberPill(canvas, w, h, cx, baseline, time, dragging)
        }
    }

    private fun drawCyberPill(canvas: Canvas, w: Float, h: Float, cx: Float, baseline: Float, time: String, dragging: Boolean) {
        val r = h * 0.40f
        rect.set(w * 0.04f, h * 0.08f, w * 0.96f, h * 0.92f)
        // outer teal glow
        fill.style = Paint.Style.STROKE
        fill.strokeWidth = dp(1.5f)
        fill.color = acc
        fill.setShadowLayer(dp(6f), 0f, 0f, accGlowSoft)
        canvas.drawRoundRect(rect, r, r, fill)
        fill.clearShadowLayer()
        fill.style = Paint.Style.FILL
        // dark translucent glass
        fill.color = Color.argb(if (dragging) 190 else 150, 6, 16, 20)
        canvas.drawRoundRect(rect, r, r, fill)
        // crisp teal border
        stroke.shader = null
        stroke.strokeWidth = dp(1.4f)
        stroke.color = acc
        canvas.drawRoundRect(rect, r, r, stroke)
        // inner faint highlight line (glass)
        rect2.set(rect.left + dp(2.5f), rect.top + dp(2.5f), rect.right - dp(2.5f), rect.bottom - dp(2.5f))
        stroke.strokeWidth = dp(0.7f)
        stroke.color = Color.argb(60, 255, 255, 255)
        canvas.drawRoundRect(rect2, r - dp(2.5f), r - dp(2.5f), stroke)
        // corner accent dots on the left / right ends
        fill.color = accDot
        canvas.drawCircle(rect.left + h * 0.20f, h / 2f, dp(1.6f), fill)
        canvas.drawCircle(rect.right - h * 0.20f, h / 2f, dp(1.6f), fill)

        configureText(Color.WHITE)
        text.setShadowLayer(dp(5f), 0f, 0f, accGlowText)
        drawTime(canvas, time, cx, baseline, text)
        text.clearShadowLayer()
        drawTime(canvas, time, cx, baseline, text)
    }

    private fun drawNeon(canvas: Canvas, w: Float, h: Float, cx: Float, baseline: Float, time: String) {
        configureText(accNeonCore)
        // wide outer glow
        text.setShadowLayer(dp(9f), 0f, 0f, accNeonOuter)
        drawTime(canvas, time, cx, baseline, text)
        // tighter glow
        text.setShadowLayer(dp(4f), 0f, 0f, acc)
        drawTime(canvas, time, cx, baseline, text)
        // crisp bright core
        text.clearShadowLayer()
        text.color = Color.parseColor("#FFF2FFFF")
        drawTime(canvas, time, cx, baseline, text)
    }

    private fun drawRibbon(canvas: Canvas, w: Float, h: Float, cx: Float, cy: Float, baseline: Float, time: String, dragging: Boolean) {
        val rad = dp(7f)
        rect.set(w * 0.04f, h * 0.10f, w * 0.96f, h * 0.90f)
        fill.style = Paint.Style.FILL
        fill.shader = null
        fill.color = Color.argb(if (dragging) 235 else 215, 22, 30, 40)
        canvas.drawRoundRect(rect, rad, rad, fill)
        // teal -> pink gradient border
        stroke.strokeWidth = dp(1.8f)
        stroke.shader = LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
            acc, if (accent == Prefs.ACCENT_PINK) Color.parseColor("#FF39C5BB") else pink, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, rad, rad, stroke)
        stroke.shader = null
        // cyber corner ticks
        stroke.strokeWidth = dp(1.6f)
        stroke.color = acc
        val t = h * 0.13f
        val l = rect.left + dp(3f); val tp = rect.top + dp(3f)
        val rr = rect.right - dp(3f); val bt = rect.bottom - dp(3f)
        canvas.drawLine(l, tp, l + t, tp, stroke); canvas.drawLine(l, tp, l, tp + t, stroke)
        canvas.drawLine(l, bt, l + t, bt, stroke); canvas.drawLine(l, bt, l, bt - t, stroke)
        canvas.drawLine(rr, bt, rr - t, bt, stroke); canvas.drawLine(rr, bt, rr, bt - t, stroke)
        stroke.color = Color.parseColor("#FFFF6FC1")
        canvas.drawLine(rr, tp, rr - t, tp, stroke); canvas.drawLine(rr, tp, rr, tp + t, stroke)

        configureText(Color.parseColor("#FFF4FBFF"))
        text.setShadowLayer(dp(3f), 0f, 0f, accGlowFaint)
        drawTime(canvas, time, cx, baseline, text)
        text.clearShadowLayer()

        // tiny "01" badge, top-right
        val bw = dp(13f); val bh = dp(8.5f)
        rect2.set(rect.right - bw - dp(2f), rect.top - bh * 0.35f, rect.right - dp(2f), rect.top + bh * 0.65f)
        fill.color = Color.parseColor("#FFFF6FC1")
        canvas.drawRoundRect(rect2, bh / 2f, bh / 2f, fill)
        badgePaint.textSize = bh * 0.78f
        badgePaint.color = Color.parseColor("#FF1A0A14")
        val fm = badgePaint.fontMetrics
        canvas.drawText("01", rect2.centerX(), rect2.centerY() - (fm.ascent + fm.descent) / 2f, badgePaint)
    }

    private fun drawLcd(canvas: Canvas, w: Float, h: Float, cx: Float, baseline: Float, time: String) {
        val rad = dp(5f)
        // bezel
        rect.set(w * 0.02f, h * 0.04f, w * 0.98f, h * 0.96f)
        fill.style = Paint.Style.FILL
        fill.shader = null
        fill.color = Color.parseColor("#FF2B3336")
        canvas.drawRoundRect(rect, rad + dp(2f), rad + dp(2f), fill)
        stroke.shader = null
        stroke.strokeWidth = dp(1f)
        stroke.color = Color.parseColor("#FF5A666A")
        canvas.drawRoundRect(rect, rad + dp(2f), rad + dp(2f), stroke)
        // LCD glass
        rect2.set(w * 0.07f, h * 0.14f, w * 0.93f, h * 0.86f)
        val lcdTop = if (isTeal()) Color.parseColor("#FFA9C7A0") else mix(Color.parseColor("#FFA9C7A0"), acc, 0.55f)
        val lcdBottom = if (isTeal()) Color.parseColor("#FF8FB287") else mix(Color.parseColor("#FF8FB287"), acc, 0.55f)
        fill.shader = LinearGradient(0f, rect2.top, 0f, rect2.bottom, lcdTop, lcdBottom, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect2, rad, rad, fill)
        fill.shader = null
        stroke.color = if (isTeal()) Color.parseColor("#FF3E5440") else mix(Color.parseColor("#FF3E5440"), acc, 0.45f)
        canvas.drawRoundRect(rect2, rad, rad, stroke)
        if (!isTeal()) {
            // accent highlight line along the top of the glass
            stroke.color = withAlpha(acc, 0xB0)
            stroke.strokeWidth = dp(1.2f)
            canvas.drawLine(rect2.left + rad, rect2.top + dp(1.5f), rect2.right - rad, rect2.top + dp(1.5f), stroke)
            stroke.strokeWidth = dp(1f)
        }

        // ghost segments
        configureText(Color.argb(38, 20, 40, 24))
        drawTime(canvas, "88:88", cx, baseline, text)
        // live digits
        configureText(Color.parseColor("#FF142818"))
        drawTime(canvas, time, cx, baseline, text)
    }

    private fun drawMinimal(canvas: Canvas, cx: Float, baseline: Float, time: String) {
        if (!isTeal()) {
            // soft accent glow behind the digits
            configureText(acc)
            text.setShadowLayer(dp(6f), 0f, 0f, withAlpha(acc, 0xCC))
            drawTime(canvas, time, cx, baseline, text)
        }
        configureText(Color.WHITE)
        text.setShadowLayer(dp(3f), 0f, dp(1.2f), Color.argb(220, 0, 0, 0))
        drawTime(canvas, time, cx, baseline, text)
        drawTime(canvas, time, cx, baseline, text)
        text.clearShadowLayer()
    }

    private fun drawKawaii(canvas: Canvas, w: Float, h: Float, cx: Float, cy: Float, baseline: Float, time: String, dragging: Boolean) {
        val outer = h * 0.46f
        // soft shadow under the sticker
        rect.set(w * 0.03f, h * 0.08f, w * 0.97f, h * 0.96f)
        fill.style = Paint.Style.FILL
        fill.shader = null
        fill.color = Color.argb(70, 0, 0, 0)
        canvas.drawRoundRect(rect, outer, outer, fill)
        // pastel teal sticker body
        rect.set(w * 0.03f, h * 0.04f, w * 0.97f, h * 0.92f)
        val body = if (isTeal()) Color.rgb(168, 236, 230) else mix(Color.rgb(225, 235, 235), acc, 0.42f)
        fill.color = Color.argb(if (dragging) 250 else 235, Color.red(body), Color.green(body), Color.blue(body))
        canvas.drawRoundRect(rect, outer, outer, fill)
        stroke.shader = null
        stroke.strokeWidth = dp(2f)
        stroke.color = Color.parseColor("#FFFFFFFF")
        canvas.drawRoundRect(rect, outer, outer, stroke)
        // inner pink border
        rect2.set(rect.left + dp(3.2f), rect.top + dp(3.2f), rect.right - dp(3.2f), rect.bottom - dp(3.2f))
        stroke.strokeWidth = dp(1.3f)
        stroke.color = if (isTeal()) Color.parseColor("#FFFF9FD6") else withAlpha(mix(acc, Color.WHITE, 0.25f), 0xFF)
        canvas.drawRoundRect(rect2, outer - dp(3.2f), outer - dp(3.2f), stroke)

        // sparkles
        fill.color = Color.parseColor("#FFFFFFFF")
        drawSparkle(canvas, rect.left + h * 0.24f, cy - h * 0.20f, dp(3.2f))
        fill.color = Color.parseColor("#FFFF7FC6")
        drawSparkle(canvas, rect.right - h * 0.24f, cy + h * 0.18f, dp(2.8f))
        fill.color = Color.parseColor("#FFFFD166")
        canvas.drawCircle(rect.right - h * 0.30f, cy - h * 0.24f, dp(1.3f), fill)
        canvas.drawCircle(rect.left + h * 0.30f, cy + h * 0.24f, dp(1.3f), fill)

        configureText(if (isTeal()) Color.parseColor("#FF0E4F4B") else mix(acc, Color.BLACK, 0.68f))
        drawTime(canvas, time, cx, baseline + dp(-1f), text)
    }

    private fun drawSparkle(canvas: Canvas, x: Float, y: Float, s: Float) {
        path.reset()
        path.moveTo(x, y - s)
        path.quadTo(x, y, x + s, y)
        path.quadTo(x, y, x, y + s)
        path.quadTo(x, y, x - s, y)
        path.quadTo(x, y, x, y - s)
        path.close()
        canvas.drawPath(path, fill)
    }
}
