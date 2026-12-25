package com.cayadev.mikuwatch

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * v0.7.0: full-screen extras drawn in the touch-transparent effects window: the mini games,
 * confetti / fireworks and short text banners. Costs nothing while [busy] is false.
 */
class FunLayer(private val c: MikuController, private val density: Float, private val rnd: Random) {

    private class Bit(
        var x: Float, var y: Float, var vx: Float, var vy: Float, val gravity: Float,
        val maxLife: Float, val size: Float, val color: Int, val confetti: Boolean, val phase: Float
    ) { var life = 0f }

    private val rain = LeekRain(rnd)
    val hide = HideSeek(rnd)
    private val hoop = HoopThrow(rnd)
    private val beat = BeatTap { android.os.SystemClock.uptimeMillis() / 1000.0 }
    private val world = GameWorld()
    /** The game being played, or null. */
    var game: MiniGame? = null; private set
    private val bits = ArrayList<Bit>()
    private var partyLeft = 0f
    private var fireworkIn = 0f
    private var bannerText = ""
    private var bannerAge = 0f
    private var bannerLength = 0f

    val busy: Boolean get() = game != null || bits.isNotEmpty() || partyLeft > 0f || bannerVisible
    val bannerVisible: Boolean get() = bannerText.isNotEmpty() && bannerAge < bannerLength
    val banner: String get() = if (bannerVisible) bannerText else ""

    private fun dp(v: Float) = v * density

    fun clear() {
        stopGame()
        bits.clear()
        partyLeft = 0f
        bannerText = ""
    }

    fun showBanner(text: String, seconds: Float) {
        bannerText = text
        bannerAge = 0f
        bannerLength = seconds
    }

    /** Fireworks for [seconds]; the last sparks fade out on their own. */
    fun party(seconds: Float) {
        partyLeft = seconds
        fireworkIn = 0f
    }

    fun confetti(x: Float, y: Float, count: Int) {
        repeat(count) {
            if (bits.size >= MAX_BITS) return
            val a = -Math.PI.toFloat() / 2f + (rnd.nextFloat() - 0.5f) * 2.4f
            val sp = dp(60f + rnd.nextFloat() * 110f)
            bits.add(
                Bit(x, y, cos(a) * sp, sin(a) * sp, dp(170f), 1.3f + rnd.nextFloat() * 0.7f,
                    dp(2.6f + rnd.nextFloat() * 1.8f), COLORS[rnd.nextInt(COLORS.size)], true, rnd.nextFloat() * 6.28f)
            )
        }
    }

    private fun firework() {
        val x: Float; val y: Float
        if (c.roundScreen) {
            val a = -Math.PI.toFloat() * (0.12f + rnd.nextFloat() * 0.76f)
            val r = c.safeR * (0.35f + rnd.nextFloat() * 0.35f)
            x = c.cx + cos(a) * r; y = c.cy + sin(a) * r
        } else {
            x = c.screenW * (0.15f + rnd.nextFloat() * 0.7f)
            y = c.insetTop + c.screenH * (0.08f + rnd.nextFloat() * 0.38f)
        }
        val color = COLORS[rnd.nextInt(COLORS.size)]
        val n = 18
        val speed = min(c.screenW, c.screenH) * (0.24f + rnd.nextFloat() * 0.12f)
        for (i in 0 until n) {
            if (bits.size >= MAX_BITS) return
            val a = i * 2f * Math.PI.toFloat() / n + rnd.nextFloat() * 0.2f
            val sp = speed * (0.8f + rnd.nextFloat() * 0.25f)
            bits.add(Bit(x, y, cos(a) * sp, sin(a) * sp, dp(30f), 1f + rnd.nextFloat() * 0.35f,
                dp(1.5f + rnd.nextFloat() * 0.9f), if (i % 4 == 0) Color.WHITE else color, false, 0f))
        }
    }

    // ---------------------------------------------------------------- games

    fun startGame(kind: String): Boolean {
        stopGame()
        val g: MiniGame = when (kind) {
            MiniGame.RAIN -> rain
            MiniGame.HIDE -> hide
            MiniGame.HOOP -> hoop
            MiniGame.BEAT -> beat
            else -> return false
        }
        g.start(look())
        game = g
        bannerText = ""
        return true
    }

    fun stopGame() {
        game?.stop()
        game = null
    }

    fun touch(x: Float, y: Float): Boolean = game?.touch(look(), x, y) ?: false

    private fun look(): GameWorld = world.apply {
        if (c.roundScreen) {
            left = c.cx - c.safeR; top = c.cy - c.safeR; right = c.cx + c.safeR; bottom = c.cy + c.safeR
            roundRadius = c.safeR
        } else {
            left = c.insetLeft; top = c.insetTop; right = c.screenW - c.insetRight; bottom = c.screenH - c.insetBottom
            roundRadius = 0f
        }
        screenW = c.screenW
        density = this@FunLayer.density
        mikuX = c.mx; mikuY = c.my; mikuSize = c.mikuSize
        flying = c.state == MikuState.FLUNG
    }

    /** Points of the current step; [finished] is the game that ended in it, if any. */
    var finished: MiniGame? = null; private set

    fun update(dt: Float): Int {
        finished = null
        if (bannerVisible) bannerAge += dt else if (bannerText.isNotEmpty()) bannerText = ""
        if (partyLeft > 0f) {
            partyLeft -= dt
            fireworkIn -= dt
            if (fireworkIn <= 0f) { firework(); fireworkIn = 0.55f + rnd.nextFloat() * 0.45f }
        }
        val it = bits.iterator()
        while (it.hasNext()) {
            val b = it.next()
            b.life += dt
            if (b.life >= b.maxLife) { it.remove(); continue }
            val drag = 1f - min(0.9f, (if (b.confetti) 1.1f else 1.9f) * dt)
            b.vx *= drag
            b.vy = b.vy * drag + b.gravity * dt
            b.x += b.vx * dt
            b.y += b.vy * dt
        }
        val g = game ?: return 0
        val points = g.update(dt, look())
        if (!g.active) { finished = g; game = null }
        return points
    }

    // ---------------------------------------------------------------- drawing

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val rect = RectF()
    private val path = Path()

    fun draw(canvas: Canvas) {
        when (game) {
            rain -> for (d in rain.drops) drawLeek(canvas, d.x, d.y, d.angle, d.golden)
            hoop -> drawHoop(canvas)
            beat -> drawBeat(canvas)
            else -> {}
        }
        for (b in bits) {
            val f = b.life / b.maxLife
            paint.style = Paint.Style.FILL
            paint.color = b.color
            paint.alpha = (255 * (1f - f * f)).toInt().coerceIn(0, 255)
            if (b.confetti) {
                canvas.save()
                canvas.translate(b.x, b.y)
                canvas.rotate((b.phase + b.life * 5f) * 57.3f)
                val w = b.size * (0.25f + 0.75f * abs(cos(b.life * 7f + b.phase)))
                canvas.drawRect(-w, -b.size * 0.6f, w, b.size * 0.6f, paint)
                canvas.restore()
            } else {
                canvas.drawCircle(b.x, b.y, b.size * (1f - 0.5f * f), paint)
            }
        }
        game?.let { drawHud(canvas, it.hud(c.turkish)) }
        if (bannerVisible) drawBanner(canvas)
    }

    private fun drawLeek(canvas: Canvas, x: Float, y: Float, angle: Float, golden: Boolean) {
        val u = dp(0.92f)
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(angle)
        paint.style = Paint.Style.FILL
        // two leaves
        paint.color = if (golden) 0xFFFFC93C.toInt() else 0xFF3DBE4F.toInt()
        path.reset()
        path.moveTo(-3f * u, 5f * u); path.quadTo(-5f * u, -8f * u, 0f, -16f * u); path.quadTo(5f * u, -8f * u, 3f * u, 5f * u)
        path.close()
        canvas.drawPath(path, paint)
        paint.color = if (golden) 0xFFFFE08A.toInt() else 0xFF8BE07A.toInt()
        path.reset()
        path.moveTo(1f * u, 4f * u); path.quadTo(4f * u, -5f * u, 11f * u, -9f * u); path.quadTo(9f * u, 1f * u, 3f * u, 6f * u)
        path.close()
        canvas.drawPath(path, paint)
        // bulb
        paint.color = if (golden) 0xFFFFF3C4.toInt() else Color.WHITE
        rect.set(-4.6f * u, 3.5f * u, 4.6f * u, 13f * u)
        canvas.drawOval(rect, paint)
        canvas.restore()
    }

    private fun pill(canvas: Canvas, cx: Float, cy: Float, w: Float, h: Float, alpha: Float) {
        rect.set(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
        val r = min(h / 2f, dp(18f))
        paint.style = Paint.Style.FILL
        paint.color = Color.argb((215 * alpha).toInt(), 6, 16, 20)
        canvas.drawRoundRect(rect, r, r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(1.2f)
        paint.color = 0xFF39C5BB.toInt()
        paint.alpha = (255 * alpha).toInt()
        canvas.drawRoundRect(rect, r, r, paint)
        paint.style = Paint.Style.FILL
    }

    private fun drawHoop(canvas: Canvas) {
        val pop = if (hoop.sinceHit < 0.4f) 1f + 0.25f * sin(hoop.sinceHit / 0.4f * Math.PI.toFloat()) else 1f
        val r = hoop.hoopR * pop
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(9f)
        paint.color = 0xFFFF6FA8.toInt()
        paint.alpha = 60
        canvas.drawCircle(hoop.hoopX, hoop.hoopY, r, paint)
        paint.strokeWidth = dp(4.5f)
        paint.alpha = 255
        canvas.drawCircle(hoop.hoopX, hoop.hoopY, r, paint)
        paint.color = Color.WHITE
        paint.strokeWidth = dp(1.4f)
        paint.alpha = 200
        canvas.drawCircle(hoop.hoopX, hoop.hoopY, r - dp(1.2f), paint)
        paint.style = Paint.Style.FILL
    }

    private fun drawBeat(canvas: Canvas) {
        val target = c.mikuSize * 0.62f
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(2f)
        paint.color = Color.WHITE
        paint.alpha = 90
        canvas.drawCircle(c.mx, c.my, target, paint)
        if (!beat.learning) {
            val a = beat.approach()
            paint.strokeWidth = dp(3.5f)
            paint.color = 0xFF39C5BB.toInt()
            paint.alpha = (60 + 195 * a).toInt()
            canvas.drawCircle(c.mx, c.my, target * (1f + (1f - a) * 0.85f), paint)
        }
        if (beat.judgeAge < 0.35f && beat.judge != BeatTap.Judge.NONE) {
            paint.strokeWidth = dp(6f)
            paint.color = when (beat.judge) {
                BeatTap.Judge.PERFECT -> 0xFFFFD166.toInt()
                BeatTap.Judge.GOOD -> 0xFF7FF5EC.toInt()
                else -> 0xFFFF6B6B.toInt()
            }
            paint.alpha = (220 * (1f - beat.judgeAge / 0.35f)).toInt()
            canvas.drawCircle(c.mx, c.my, target * (1f + beat.judgeAge * 0.5f), paint)
        }
        paint.style = Paint.Style.FILL
    }

    private fun drawHud(canvas: Canvas, status: String) {
        // on a round screen the top is narrow: a long hint gets a smaller font and sits a bit lower
        textPaint.textSize = dp(15f)
        var w = textPaint.measureText(status)
        val long = w > dp(74f)
        val y = if (c.roundScreen) c.cy - c.safeR + dp(if (long) 32f else 20f) else c.insetTop + dp(26f)
        val room = if (c.roundScreen) {
            val dy = c.cy - y + dp(10f)
            2f * kotlin.math.sqrt(max(0f, c.safeR * c.safeR - dy * dy)) - dp(26f)
        } else c.screenW * 0.9f - dp(26f)
        if (w > room) { textPaint.textSize = max(dp(8.5f), textPaint.textSize * room / w); w = textPaint.measureText(status) }
        pill(canvas, c.cx, y, w + dp(22f), dp(24f), 1f)
        text(canvas, status, c.cx, y, 1f)
    }

    private fun text(canvas: Canvas, s: String, x: Float, y: Float, alpha: Float) {
        textPaint.color = Color.WHITE
        textPaint.alpha = (255 * alpha).toInt()
        canvas.drawText(s, x, y - (textPaint.ascent() + textPaint.descent()) / 2f, textPaint)
    }

    private fun drawBanner(canvas: Canvas) {
        val a = min(1f, min(bannerAge / 0.2f, (bannerLength - bannerAge) / 0.4f)).coerceIn(0f, 1f)
        textPaint.textSize = dp(15f)
        val maxW = (if (c.roundScreen) c.safeR * 1.45f else c.screenW * 0.8f) - dp(26f)
        val lines = wrap(bannerText, maxW) { textPaint.measureText(it) }
        val lineH = textPaint.textSize * 1.25f
        val h = lines.size * lineH + dp(14f)
        val w = lines.maxOf { textPaint.measureText(it) } + dp(26f)
        val y = bannerY(h)
        pill(canvas, c.cx, y, w, h, a)
        lines.forEachIndexed { i, s -> text(canvas, s, c.cx, y + (i - (lines.size - 1) / 2f) * lineH, a) }
    }

    /** Upper, middle or lower band: whichever is farthest from Miku and the clock, which are drawn on top. */
    private fun bannerY(h: Float): Float {
        val half = if (c.roundScreen) c.safeR * 0.52f else c.screenH * 0.27f
        val bands = mutableListOf(c.cy - half, c.cy + half, c.cy)
        if (!c.roundScreen) { // a big phone Miku leaves room only at the very top or bottom
            bands += c.insetTop + dp(8f) + h / 2f
            bands += c.screenH - c.insetBottom - dp(8f) - h / 2f
        }
        return bands.maxByOrNull { y ->
            val miku = abs(y - c.my) - c.mikuSize / 2f
            val clock = if (c.clockEnabled) abs(y - c.clockY) - c.clockH / 2f else Float.MAX_VALUE
            min(min(miku, clock) - h / 2f, dp(24f))
        } ?: c.cy
    }

    companion object {
        private const val MAX_BITS = 110
        private val COLORS = intArrayOf(
            0xFF39C5BB.toInt(), 0xFFFF6FA8.toInt(), 0xFFFFD166.toInt(), 0xFFB388FF.toInt(), 0xFF7FF5EC.toInt()
        )

        /** Greedy word wrap; a single word longer than the line stays whole. */
        fun wrap(text: String, maxWidth: Float, measure: (String) -> Float): List<String> {
            val out = ArrayList<String>()
            var line = ""
            for (word in text.split(' ')) {
                val next = if (line.isEmpty()) word else "$line $word"
                if (line.isNotEmpty() && measure(next) > maxWidth) { out.add(line); line = word } else line = next
            }
            out.add(line)
            return out
        }
    }
}
