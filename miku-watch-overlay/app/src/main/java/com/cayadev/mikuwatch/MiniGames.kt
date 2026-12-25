package com.cayadev.mikuwatch

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * v0.7.0: rules of the mini games. No Android classes here, so every game is unit tested;
 * [FunLayer] draws them and [MikuController] feeds them with touches and Miku's position.
 */
class GameWorld {
    var left = 0f; var top = 0f; var right = 0f; var bottom = 0f
    var screenW = 0f
    /** Radius of a round screen, 0 on rectangular screens. */
    var roundRadius = 0f
    var density = 1f
    var mikuX = 0f; var mikuY = 0f
    var mikuSize = 0f
    /** Miku was thrown and is still in the air. */
    var flying = false
    val cx get() = (left + right) / 2f
    val cy get() = (top + bottom) / 2f
}

abstract class MiniGame(val kind: String) {
    var active = false; protected set
    var score = 0; protected set

    open fun start(w: GameWorld) { active = true; score = 0 }
    open fun stop() { active = false }

    /** Points earned during this step. A game switches itself off when it is over. */
    abstract fun update(dt: Float, w: GameWorld): Int

    /** Finger down on Miku. True = the game used the touch (no drag, no tap). */
    open fun touch(w: GameWorld, x: Float, y: Float): Boolean = false

    /** Short status line shown at the top of the screen. */
    abstract fun hud(turkish: Boolean): String

    protected fun seconds(s: Float) = kotlin.math.ceil(s).toInt().toString()

    companion object {
        const val RAIN = "rain"
        const val HIDE = "hide"
        const val HOOP = "hoop"
        const val BEAT = "beat"
        val KINDS = listOf(RAIN, HIDE, HOOP, BEAT)
    }
}

/** Leeks fall for 30 seconds; carry Miku to catch them. Green 1 point, golden 3. */
class LeekRain(private val rnd: Random = Random.Default) : MiniGame(RAIN) {

    class Drop(var x: Float, var y: Float, val vy: Float, var angle: Float, val spin: Float, val golden: Boolean)

    val drops = ArrayList<Drop>()
    var timeLeft = 0f; private set
    /** Seconds until the first leek falls ("get ready"). */
    var countdown = 0f; private set
    private var spawnIn = 0f

    override fun start(w: GameWorld) {
        super.start(w)
        drops.clear()
        timeLeft = DURATION_S
        countdown = COUNTDOWN_S
        spawnIn = 0f
    }

    override fun stop() {
        super.stop()
        drops.clear()
    }

    override fun update(dt: Float, w: GameWorld): Int {
        if (countdown > 0f) { countdown -= dt; return 0 }
        timeLeft -= dt
        if (timeLeft <= 0f) { timeLeft = 0f; stop(); return 0 }

        spawnIn -= dt
        if (spawnIn <= 0f) {
            drops.add(newDrop(w))
            // from one leek every 0.95 s to one every 0.5 s
            spawnIn = 0.5f + 0.45f * (timeLeft / DURATION_S)
        }
        val reach = w.mikuSize * 0.40f + 8f * w.density
        var points = 0
        val it = drops.iterator()
        while (it.hasNext()) {
            val d = it.next()
            d.y += d.vy * dt
            d.angle = (d.angle + d.spin * dt) % 360f
            if (hypot(d.x - w.mikuX, d.y - w.mikuY) < reach) {
                points += if (d.golden) GOLDEN_POINTS else 1
                it.remove()
            } else if (d.y > w.bottom + reach) {
                it.remove()
            }
        }
        score += points
        return points
    }

    private fun newDrop(w: GameWorld): Drop {
        val x = w.left + (w.right - w.left) * (0.14f + rnd.nextFloat() * 0.72f)
        var y = w.top
        if (w.roundRadius > 0f) {
            // start on the curved edge above x, so the leek is visible from its first moment
            val dx = abs(x - w.cx).coerceAtMost(w.roundRadius)
            y = w.cy - sqrt(w.roundRadius * w.roundRadius - dx * dx)
        }
        val golden = rnd.nextFloat() < 0.12f
        // crosses the screen in about 3.2 s at first and 2 s at the end; golden ones are faster
        val fall = (2f + 1.2f * (timeLeft / DURATION_S)) * (if (golden) 0.75f else 1f)
        return Drop(
            x, y, (w.bottom - w.top) / fall, rnd.nextFloat() * 60f - 30f, (rnd.nextFloat() - 0.5f) * 160f, golden
        )
    }

    override fun hud(turkish: Boolean) =
        if (countdown > 0f) (if (turkish) "Miku'yu taşı, pırasaları yakala!" else "Carry Miku, catch the leeks!")
        else "$score  ·  ${seconds(timeLeft)}"

    companion object {
        const val DURATION_S = 30f
        const val COUNTDOWN_S = 2f
        const val GOLDEN_POINTS = 3
    }
}

/** Miku hides behind the edge of the screen and peeks out head first. Five rounds; faster finds score more. */
class HideSeek(private val rnd: Random = Random.Default) : MiniGame(HIDE) {

    enum class Phase { HIDING, SEEK, FOUND, GAVE_UP }

    var phase = Phase.HIDING; private set
    var round = 0; private set
    var found = 0; private set
    private var t = 0f
    private var angle = 0f       // direction from the screen centre to the hiding place
    private var edgeX = 0f
    private var edgeY = 0f

    /** Where Miku has to be drawn, and how she is tilted. */
    var x = 0f; private set
    var y = 0f; private set
    var tilt = 0f; private set
    /** 0 = completely hidden, 1 = as far out as she dares. */
    var peek = 0f; private set

    override fun start(w: GameWorld) {
        super.start(w)
        round = 0
        found = 0
        nextRound(w)
    }

    private fun nextRound(w: GameWorld) {
        round++
        phase = Phase.HIDING
        t = 0f
        peek = 0f
        val before = angle
        if (w.roundRadius > 0f) {
            do { angle = rnd.nextFloat() * 2f * PI.toFloat() }
            while (round > 1 && cos(angle - before) > 0.6f) // not next to the last place
            edgeX = w.cx + cos(angle) * (w.roundRadius + 4f * w.density)
            edgeY = w.cy + sin(angle) * (w.roundRadius + 4f * w.density)
        } else {
            val right = rnd.nextBoolean()
            angle = if (right) 0f else PI.toFloat()
            edgeX = if (right) w.screenW else 0f
            val pad = w.mikuSize * 0.7f
            edgeY = w.top + pad + rnd.nextFloat() * (w.bottom - w.top - pad * 2f).coerceAtLeast(1f)
        }
        place(w)
    }

    /** Head points to the middle of the screen; the body stays behind the edge. */
    private fun place(w: GameWorld) {
        val out = w.mikuSize * when (phase) {
            Phase.HIDING -> 0.75f
            Phase.SEEK -> 0.62f - 0.50f * peek
            else -> -0.55f
        }
        x = edgeX + cos(angle) * out
        y = edgeY + sin(angle) * out
        tilt = if (phase == Phase.FOUND || phase == Phase.GAVE_UP) 0f
        else atan2(-sin(angle), -cos(angle)) * 180f / PI.toFloat() + 90f
    }

    override fun update(dt: Float, w: GameWorld): Int {
        t += dt
        when (phase) {
            Phase.HIDING -> if (t > 1.1f) { phase = Phase.SEEK; t = 0f }
            Phase.SEEK -> {
                // out for a second, hidden for 0.7 s; a little longer out on later peeks
                val cycle = (t - 0.3f) % 1.7f
                peek = if (t < 0.3f || cycle > 1f) 0f else sin(cycle * PI.toFloat()).coerceAtLeast(0f)
                if (t > SEEK_S) { phase = Phase.GAVE_UP; t = 0f; peek = 1f }
            }
            Phase.FOUND, Phase.GAVE_UP -> if (t > 1.3f) {
                if (round >= ROUNDS) stop() else nextRound(w)
            }
        }
        place(w)
        return 0
    }

    override fun touch(w: GameWorld, x: Float, y: Float): Boolean {
        if (phase == Phase.SEEK && peek > 0.12f && hypot(x - this.x, y - this.y) < w.mikuSize * 0.8f) {
            score += (10 - t.toInt()).coerceAtLeast(2)
            found++
            phase = Phase.FOUND
            t = 0f
            peek = 1f
            place(w)
        }
        return true
    }

    override fun hud(turkish: Boolean) = when (phase) {
        Phase.HIDING -> if (turkish) "Miku saklanıyor..." else "Miku is hiding..."
        Phase.SEEK -> if (turkish) "Kafasını çıkarınca dokun!  $round/$ROUNDS" else "Tap when she peeks!  $round/$ROUNDS"
        Phase.FOUND -> if (turkish) "Buldun!  $score puan" else "Found!  $score points"
        Phase.GAVE_UP -> if (turkish) "Buradaydım!" else "Here I was!"
    }

    companion object {
        const val ROUNDS = 5
        const val SEEK_S = 9f
    }
}

/** Fling Miku through the hoop. Every hit in a row is worth one point more (up to 5). */
class HoopThrow(private val rnd: Random = Random.Default) : MiniGame(HOOP) {

    var hoopX = 0f; private set
    var hoopY = 0f; private set
    var hoopR = 0f; private set
    var streak = 0; private set
    var timeLeft = 0f; private set
    /** Seconds since the last hit, for the drawing. */
    var sinceHit = 9f; private set
    private var lastX = 0f
    private var lastY = 0f
    private var wasFlying = false
    private var cameFromOutside = false
    private var hitThisThrow = false

    override fun start(w: GameWorld) {
        super.start(w)
        streak = 0
        timeLeft = DURATION_S
        sinceHit = 9f
        wasFlying = false
        lastX = w.mikuX; lastY = w.mikuY
        moveHoop(w)
    }

    private fun moveHoop(w: GameWorld) {
        hoopR = w.mikuSize * 0.52f
        val pad = hoopR + 4f * w.density
        var best = -1f
        repeat(8) {
            val x: Float; val y: Float
            if (w.roundRadius > 0f) {
                val a = rnd.nextFloat() * 2f * PI.toFloat()
                val r = sqrt(rnd.nextFloat()) * (w.roundRadius - pad).coerceAtLeast(1f)
                x = w.cx + cos(a) * r; y = w.cy + sin(a) * r
            } else {
                x = w.left + pad + rnd.nextFloat() * (w.right - w.left - pad * 2f).coerceAtLeast(1f)
                // upper two thirds: easy to aim at with a thumb
                y = w.top + pad + rnd.nextFloat() * ((w.bottom - w.top) * 0.66f - pad * 2f).coerceAtLeast(1f)
            }
            val d = hypot(x - w.mikuX, y - w.mikuY)
            if (d > best) { best = d; hoopX = x; hoopY = y }
        }
    }

    override fun update(dt: Float, w: GameWorld): Int {
        timeLeft = (timeLeft - dt).coerceAtLeast(0f)
        sinceHit += dt
        var points = 0
        if (w.flying) {
            if (!wasFlying) { hitThisThrow = false; cameFromOutside = false; lastX = w.mikuX; lastY = w.mikuY }
            if (!hitThisThrow) {
                if (hypot(lastX - hoopX, lastY - hoopY) > hoopR) cameFromOutside = true
                if (cameFromOutside && segmentDistance(lastX, lastY, w.mikuX, w.mikuY) < hoopR * 0.62f) {
                    hitThisThrow = true
                    streak++
                    points = min(streak, 5)
                    score += points
                    sinceHit = 0f
                }
            }
        } else if (wasFlying) {
            if (hitThisThrow) moveHoop(w) else streak = 0
        }
        wasFlying = w.flying
        lastX = w.mikuX; lastY = w.mikuY
        // the last throw may finish
        if (timeLeft <= 0f && !w.flying) stop()
        return points
    }

    /** Distance of the hoop centre from this frame's flight path: fast throws cannot jump over the hoop. */
    private fun segmentDistance(ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax; val dy = by - ay
        val l2 = dx * dx + dy * dy
        val k = if (l2 <= 0f) 0f else (((hoopX - ax) * dx + (hoopY - ay) * dy) / l2).coerceIn(0f, 1f)
        return hypot(ax + dx * k - hoopX, ay + dy * k - hoopY)
    }

    override fun hud(turkish: Boolean) = when {
        score == 0 && timeLeft > DURATION_S - 4f -> if (turkish) "Miku'yu çemberden fırlat!" else "Fling Miku through the hoop!"
        streak > 1 -> "$score  ·  x${min(streak, 5)}  ·  ${seconds(timeLeft)}"
        else -> "$score  ·  ${seconds(timeLeft)}"
    }

    companion object {
        const val DURATION_S = 45f
    }
}

/**
 * Tap Miku to the beat. The app cannot hear the song, so the first four taps teach the tempo; after
 * that a ring closes around her on every beat and keeps following the player's timing a little.
 */
class BeatTap(private val nowSeconds: () -> Double) : MiniGame(BEAT) {

    enum class Judge { NONE, PERFECT, GOOD, MISS }

    var learning = true; private set
    var period = 0.5; private set
    var combo = 0; private set
    var judge = Judge.NONE; private set
    var judgeAge = 9f; private set
    var beatsPlayed = 0; private set
    private val taps = ArrayList<Double>()
    private var nextBeat = 0.0
    private var nextBeatHit = false
    private var startedAt = 0.0
    private var lastSeen = 0.0
    private var pending = 0

    override fun start(w: GameWorld) {
        super.start(w)
        learning = true
        taps.clear()
        combo = 0
        beatsPlayed = 0
        judge = Judge.NONE
        judgeAge = 9f
        pending = 0
        startedAt = nowSeconds()
        lastSeen = startedAt
    }

    /** 0 right after a beat .. 1 on the beat. */
    fun approach(): Float {
        if (learning) return 0f
        val left = (nextBeat - nowSeconds()) / period
        return (1.0 - left).coerceIn(0.0, 1.0).toFloat()
    }

    override fun touch(w: GameWorld, x: Float, y: Float): Boolean {
        val now = nowSeconds()
        if (learning) {
            learn(now)
            return true
        }
        // nearest beat: the coming one, or the one that has just passed
        val early = now - nextBeat
        val late = now - (nextBeat - period)
        val forNext = abs(early) <= abs(late)
        val error = if (forNext) early else late
        if (abs(error) > GOOD_S || (forNext && nextBeatHit) || (!forNext && !lateOpen)) {
            combo = 0
            show(Judge.MISS)
            return true
        }
        if (forNext) nextBeatHit = true else lateOpen = false
        combo++
        val perfect = abs(error) <= PERFECT_S
        show(if (perfect) Judge.PERFECT else Judge.GOOD)
        pending += (if (perfect) 2 else 1) + min(combo / 8, 3)
        // follow the player: their ear is on the song
        nextBeat += error * 0.18
        period = (period + error * 0.03).coerceIn(MIN_PERIOD, MAX_PERIOD)
        return true
    }

    /** The beat that has just passed was not tapped yet and may still be hit late. */
    private var lateOpen = false

    private fun learn(now: Double) {
        if (taps.isNotEmpty()) {
            val gap = now - taps.last()
            if (gap < MIN_PERIOD * 0.7) return // bounce of the same tap
            val mean = if (taps.size > 1) (taps.last() - taps.first()) / (taps.size - 1) else gap
            if (gap > MAX_PERIOD || abs(gap - mean) > mean * 0.35) taps.clear() // lost the beat: start again
        }
        taps.add(now)
        if (taps.size < TEACH_TAPS) return
        period = ((taps.last() - taps.first()) / (taps.size - 1)).coerceIn(MIN_PERIOD, MAX_PERIOD)
        nextBeat = now + period
        nextBeatHit = false
        lateOpen = false
        learning = false
    }

    val tapsSoFar: Int get() = taps.size

    private fun show(j: Judge) { judge = j; judgeAge = 0f }

    override fun update(dt: Float, w: GameWorld): Int {
        val now = nowSeconds()
        judgeAge += dt
        if (now - lastSeen > 1.5) {
            // The animation was paused (another app, settings). A song that was being played has moved on,
            // but a game just picked in the settings has only waited for the watch face to come back.
            if (!learning || now - lastSeen > MAX_WAIT_S) { stop(); return 0 }
            taps.clear()
            startedAt = now
        }
        lastSeen = now
        if (learning) {
            val idleSince = if (taps.isEmpty()) startedAt else taps.last()
            if (now - idleSince > 12.0) stop()
            return 0
        }
        if (lateOpen && now - (nextBeat - period) > GOOD_S) {
            lateOpen = false
            combo = 0
            show(Judge.MISS)
        }
        while (now >= nextBeat) {
            lateOpen = !nextBeatHit
            nextBeatHit = false
            nextBeat += period
            beatsPlayed++
        }
        val points = pending
        pending = 0
        score += points
        if (beatsPlayed >= BEATS && !lateOpen) stop()
        return points
    }

    override fun hud(turkish: Boolean) = when {
        learning -> if (turkish) "Müziğin ritmine 4 kez dokun  ${taps.size}/$TEACH_TAPS" else "Tap 4 times to the music  ${taps.size}/$TEACH_TAPS"
        combo > 1 -> "$score  ·  x$combo"
        else -> "$score"
    }

    companion object {
        const val TEACH_TAPS = 4
        /** Longer than this and the player has gone on to something else. */
        const val MAX_WAIT_S = 30.0
        const val BEATS = 48
        const val MIN_PERIOD = 0.30
        const val MAX_PERIOD = 1.20
        const val PERFECT_S = 0.065
        const val GOOD_S = 0.14
    }
}
