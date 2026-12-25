package com.cayadev.mikuwatch

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

enum class Pose { IDLE, WAVE, WALK1, WALK2, GRAB, HELD, FLUNG, POKE, HAPPY, PUSH, SIT, BONK, SLEEP }

enum class MikuState {
    IDLE, WALK, STEAL_CLOCK, PUSH_CLOCK, SIT_ON_CLOCK,
    HELD, FLUNG, BONK, POKE, HAPPY, SLEEP,
    DANCE, CHASE_LEEK,
    // v0.5.0
    CONCERT, FOCUS, HOURLY_SHOW, SLEEPY_POKE,
    // v0.5.4: short contextual greeting wave (wake-up / startup / light tap)
    WAVE,
    // v0.7.0
    TRICK, GAME
}

/**
 * 12-pose state machine + real-time 2D physics for Miku and the draggable clock.
 * All coordinates are screen pixels; positions are CENTERS of each object.
 * Everything is kept inside the safe circle of the round display.
 */
class MikuController(val density: Float) {

    interface Host {
        fun requestFrame()
        fun onClockMoved()
        /** v0.4: subtle vibration cue (HAPTIC_BONK / HAPTIC_GRAB / HAPTIC_HAPPY). */
        fun onHaptic(kind: Int) {}
        /** v0.4: friendship XP earned; the host persists it. */
        fun onFriendship(delta: Int) {}
        /** v0.4: remember the last :39 celebration hour key across restarts. */
        fun onMikuTime(hourKey: Long) {}
        /** v0.5.0: remember the last hourly mini show key (yyyy-MM-dd-HH). */
        fun onHourlyShow(hourKey: String) {}
        /** v0.5.0: a focus session ended or was stopped; the host clears focus_end_ms. */
        fun onFocusEnded() {}
        /** v0.7.0: best score of a mini game so far, and a new record to store. */
        fun gameBest(kind: String): Int = 0
        fun onGameBest(kind: String, score: Int) {}
        /** v0.7.0: remember that this special day (yyyyMMdd) was celebrated. */
        fun onSpecialDay(dayKey: Int) {}
        /** Her window has another size now, for a game or after it. */
        fun onMikuResized() {}
    }

    companion object {
        /** Full-rate animation step (~30 fps). */
        const val FRAME_MS = 33L
        /** Longest time one frame may advance; anything above is a stall and is skipped. */
        private const val MAX_FRAME_S = 0.25f

        const val HAPTIC_BONK = 1
        const val HAPTIC_GRAB = 2
        const val HAPTIC_HAPPY = 3
        /** v0.5.0: very soft tick (head pat, concert beat). */
        const val HAPTIC_TICK = 4
        /** v0.5.0: light single tap (hourly show, step milestone). */
        const val HAPTIC_LIGHT = 5
    }

    var host: Host? = null

    // Screen geometry
    var screenW = 450f; private set
    var screenH = 450f; private set
    var cx = 225f; private set
    var cy = 225f; private set
    var safeR = 200f; private set

    /**
     * v0.6.0: true on round screens (round Wear OS watches) -> circular bezel geometry, untouched.
     * false on rectangular screens (Android phones, square watches) -> rectangular safe-area geometry.
     */
    var roundScreen = true; private set
    // v0.6.0: system bar / cutout safe insets (rectangular screens only; always 0 on round watches)
    var insetLeft = 0f; private set
    var insetTop = 0f; private set
    var insetRight = 0f; private set
    var insetBottom = 0f; private set

    // Sizes
    var mikuSize = 128f; private set
    var mikuWin = 200; private set
    var clockW = 150f; private set
    var clockH = 70f; private set

    // Miku (center)
    var mx = 0f; private set
    var my = 0f; private set
    private var mvx = 0f
    private var mvy = 0f

    // Clock (center)
    var clockX = 0f; private set
    var clockY = 0f; private set
    private var cvx = 0f
    private var cvy = 0f
    var clockEnabled = true
    private var clockUserDragging = false
    val clockDragging: Boolean get() = clockUserDragging
    private var initialized = false

    // Visual state (read by the views)
    var state = MikuState.IDLE; private set
    var pose = Pose.IDLE; private set
    var facingRight = true; private set
    var rotation = 0f; private set
    var scaleX = 1f; private set
    var scaleY = 1f; private set
    var bob = 0f; private set

    private var stateTime = 0f
    private var animTime = 0f
    private var idleDecisionAt = 3f
    private var timeSinceInteraction = 0f

    // behaviour bookkeeping
    private enum class Phase { APPROACH, ACT }
    private var phase = Phase.APPROACH
    private var targetX = 0f
    private var targetY = 0f
    private var stealDestX = 0f
    private var stealDestY = 0f
    private var pushDirX = 1f
    private var pushDirY = 0f
    private var pushApplied = false
    private var forcedSteal = false

    // dragging
    private var grabDX = 0f
    private var grabDY = 0f
    private var swing = 0f
    private var swingVel = 0f
    private var dragSpeedX = 0f
    private var lastDragX = 0f

    private class Particle(
        var x: Float, var y: Float, var vx: Float, var vy: Float,
        var life: Float, val maxLife: Float, val size: Float, val color: Int, val kind: Int
    ) {
        companion object {
            const val HEART = 0
            const val ZZZ = 1
            const val SPARK = 2
            const val BUBBLE = 3
            const val NOTE = 4
        }
        var note = "♪"
    }
    private val particles = ArrayList<Particle>()
    private var spawnTimer = 0f

    private val rnd = Random(System.nanoTime())
    /** Replaceable so tests do not depend on the time of day (night sleep, :39, full hours, special days). */
    internal var wallClock: () -> Calendar = { Calendar.getInstance() }

    // ---- v0.2 settings / environment
    var sizePref = Prefs.SIZE_MEDIUM
    /** Accelerometer tilt mapped to screen coordinates, m/s^2 (points downhill). */
    var tiltX = 0f
    var tiltY = 0f
    var accelEnabled = true
    var batteryPct = 100
    var isCharging = false
    private var sparkleTimer = 0f
    private var tiltVx = 0f
    private var tiltVy = 0f
    private var actualTiltSpeed = 0f

    // ---- v0.4 fun update
    var musicActive = false
    var musicReactionEnabled = true
    var speechEnabled = true
    var turkish = false
    private var danceForcedUntil = 0L
    private var danceNoteTimer = 0f
    private var danceXpTimer = 0f

    // leek toy
    var leekActive = false; private set
    var leekX = 0f; private set
    var leekY = 0f; private set
    var leekAngle = 0f; private set
    private var leekVx = 0f
    private var leekVy = 0f
    private var leekSpin = 0f
    private var leekAge = 0f
    // v0.4.2: interactive leek (grab / drag / tease / fling)
    var leekHeld = false; private set
    private var leekGrabDX = 0f
    private var leekGrabDY = 0f
    private var leekCatchGrace = 0f
    private var leekIdleTime = 0f
    private var leekHeldTime = 0f
    private var teaseSayTimer = 0f
    private var leekBounceCooldown = 0f
    private var chaseTimer = 0f
    private var chaseStuck = 0f
    val leekRadius: Float get() = dp(17f)

    // speech bubble
    var speechText: String? = null; private set
    var speechAge = 0f; private set
    private var speechCooldown = 0f
    private val speechHold = 2.2f
    private val speechFadeTime = 0.45f

    var friendshipXp = 0

    // clock size (v0.4)
    var clockSizePref = Prefs.CLOCK_SIZE_MEDIUM; private set

    // day / night + :39
    private var clockCheckTimer = 0f
    var lastMikuTimeHour = -1L
    private var lowBatterySpoken = false
    private var nightSleepSpoken = false

    private fun wantsDance() = (musicActive && musicReactionEnabled) || SystemClockUp() < danceForcedUntil
    private fun SystemClockUp() = android.os.SystemClock.uptimeMillis()

    private fun lowBattery() = batteryPct <= 15 && !isCharging

    private fun dp(v: Float) = v * density

    // ---------------------------------------------------------------- setup

    /** v0.6.0: choose round (circular bezel) or rectangular screen geometry. */
    fun setScreenShape(round: Boolean) {
        if (roundScreen == round) return
        roundScreen = round
        if (round) { insetLeft = 0f; insetTop = 0f; insetRight = 0f; insetBottom = 0f }
        applySizeInternal()
        if (initialized) { clampMiku(); clampClock(); if (leekActive) clampLeek() }
    }

    /** v0.6.0: safe insets (status bar, navigation bar, cutout) for rectangular screens, in px. */
    fun setInsets(l: Int, t: Int, r: Int, b: Int) {
        val nl = if (roundScreen) 0f else l.coerceAtLeast(0).toFloat()
        val nt = if (roundScreen) 0f else t.coerceAtLeast(0).toFloat()
        val nr = if (roundScreen) 0f else r.coerceAtLeast(0).toFloat()
        val nb = if (roundScreen) 0f else b.coerceAtLeast(0).toFloat()
        if (nl == insetLeft && nt == insetTop && nr == insetRight && nb == insetBottom) return
        insetLeft = nl; insetTop = nt; insetRight = nr; insetBottom = nb
        applySizeInternal()
        if (initialized) { clampMiku(); clampClock(); if (leekActive) clampLeek() }
    }

    fun setScreen(w: Int, h: Int) {
        screenW = w.toFloat(); screenH = h.toFloat()
        cx = screenW / 2f; cy = screenH / 2f
        safeR = min(screenW, screenH) / 2f - dp(4f)
        applySizeInternal()
        applyClockSizeInternal()
        if (!initialized) {
            resetPositions()
            initialized = true
        } else {
            clampMiku(); clampClock()
        }
    }

    private fun applySizeInternal() {
        mikuSize = MikuSize.pixels(
            sizePref, roundScreen, screenW, screenH,
            screenW - insetLeft - insetRight - dp(6f), screenH - insetTop - insetBottom - dp(6f), density
        )
        // the games need room: a very big Miku shrinks until the game is over
        if (extras.game != null) mikuSize = min(mikuSize, min(screenW, screenH) * MikuSize.GAME_FRACTION)
        mikuWin = (mikuSize * 1.22f).toInt()
    }

    /** Live size change from settings. Returns true if the window size changed. */
    fun setSize(pref: String): Boolean {
        val old = mikuWin
        sizePref = pref
        applySizeInternal()
        clampMiku()
        return old != mikuWin
    }

    private fun applyClockSizeInternal() {
        when (clockSizePref) {
            Prefs.CLOCK_SIZE_SMALL -> { clockW = dp(96f); clockH = dp(42f) }
            Prefs.CLOCK_SIZE_LARGE -> { clockW = dp(144f); clockH = dp(60f) }
            else -> { clockW = dp(118f); clockH = dp(50f) }
        }
    }

    /** v0.4 live clock size change from settings. Returns true if the window size changed. */
    fun setClockSize(pref: String): Boolean {
        val ow = clockW; val oh = clockH
        clockSizePref = pref
        applyClockSizeInternal()
        clampClock()
        return ow != clockW || oh != clockH
    }

    fun restoreClock(x: Float, y: Float) {
        if (x >= 0f && y >= 0f) { clockX = x; clockY = y; clampClock() }
    }

    fun resetPositions() {
        if (roundScreen) {
            clockX = cx; clockY = cy - safeR * 0.42f
            mx = cx; my = cy + safeR * 0.38f
        } else {
            // v0.6.0: rectangular screen -> clock in the upper area, Miku in the lower area
            clockX = cx; clockY = insetTop + screenH * 0.16f
            mx = cx; my = screenH - insetBottom - screenH * 0.24f
        }
        mvx = 0f; mvy = 0f; cvx = 0f; cvy = 0f
        clampClock(); clampMiku()
        leekActive = false
        leekHeld = false
        concertActive = false
        patting = false
        enter(MikuState.IDLE)
        // v0.7.0: the first layout must not overwrite the clock position saved in the preferences
        if (initialized) host?.onClockMoved()
    }

    // ---------------------------------------------------------------- geometry helpers

    private fun mikuHalfW() = mikuSize * MikuSize.HALF_W
    private fun mikuHalfH() = mikuSize * MikuSize.HALF_H

    /**
     * A big Miku's window is mostly empty but would still swallow every touch in it. From this size
     * on her window lets touches through and a small one that only covers her body takes them.
     */
    val splitTouch: Boolean get() = !roundScreen && mikuSize > dp(150f) && extras.game == null
    val touchW: Float get() = mikuSize * 0.50f
    val touchH: Float get() = mikuSize * 0.86f

    /** Size for the running (or no) game; tells the host when her window has to change. */
    private fun fitGame() {
        val old = mikuWin
        applySizeInternal()
        clampMiku()
        if (mikuWin != old) host?.onMikuResized()
    }
    private fun clockHalfW() = clockW * 0.46f
    private fun clockHalfH() = clockH * 0.40f

    /** Allowed distance from screen center for a box of half extents (hw, hh), using its farthest corner. */
    private fun allowedRadius(hw: Float, hh: Float) = safeR - hypot(hw, hh) * 0.98f

    private fun finiteOr(v: Float, fallback: Float): Float = if (v.isFinite()) v else fallback

    private fun clampPoint(x: Float, y: Float, allowed: Float): FloatArray {
        val fx = finiteOr(x, cx)
        val fy = finiteOr(y, cy)
        val dx = fx - cx; val dy = fy - cy
        val d = hypot(dx, dy)
        val a = max(finiteOr(allowed, dp(10f)), dp(10f))
        if (!d.isFinite()) return floatArrayOf(cx, cy)
        return if (d > a && d > 0.001f) floatArrayOf(cx + dx / d * a, cy + dy / d * a) else floatArrayOf(fx, fy)
    }

    private fun clampMiku() {
        val p = clampBox(mx, my, allowedRadius(mikuHalfW(), mikuHalfH()), mikuHalfW(), mikuHalfH())
        mx = p[0]; my = p[1]
    }

    private fun clampClock() {
        val p = clampBox(clockX, clockY, allowedRadius(clockHalfW(), clockHalfH()), clockHalfW(), clockHalfH())
        clockX = p[0]; clockY = p[1]
    }

    // ---------------------------------------------------------------- v0.6.0 rectangular geometry

    /** Allowed [minX, minY, maxX, maxY] for the CENTER of a box with half extents (hw, hh). */
    private fun rectBounds(hw: Float, hh: Float): FloatArray {
        val pad = dp(3f)
        var l = insetLeft + pad + hw
        var r = screenW - insetRight - pad - hw
        var t = insetTop + pad + hh
        var b = screenH - insetBottom - pad - hh
        if (r < l) { val m = (l + r) / 2f; l = m; r = m }
        if (b < t) { val m = (t + b) / 2f; t = m; b = m }
        return floatArrayOf(l, t, r, b)
    }

    /** Round screens: unchanged circular clamp. Rectangular screens: clamp inside the safe rectangle. */
    private fun clampBox(x: Float, y: Float, allowed: Float, hw: Float, hh: Float): FloatArray {
        if (roundScreen) return clampPoint(x, y, allowed)
        val b = rectBounds(hw, hh)
        val fx = finiteOr(x, cx).coerceIn(b[0], b[2])
        val fy = finiteOr(y, cy).coerceIn(b[1], b[3])
        return floatArrayOf(fx, fy)
    }

    /** Round screens: unchanged circle bounce. Rectangular screens: bounce off all 4 safe edges. */
    private fun bounceBox(
        px: Float, py: Float, vx: Float, vy: Float, allowed: Float, restitution: Float, hw: Float, hh: Float
    ): FloatArray {
        if (roundScreen) return bounceInCircle(px, py, vx, vy, allowed, restitution)
        var x = finiteOr(px, cx); var y = finiteOr(py, cy)
        var ax = finiteOr(vx, 0f); var ay = finiteOr(vy, 0f)
        val b = rectBounds(hw, hh)
        var impact = 0f
        if (x < b[0]) { x = b[0]; if (ax < 0f) { impact = max(impact, -ax); ax = -ax * restitution } }
        else if (x > b[2]) { x = b[2]; if (ax > 0f) { impact = max(impact, ax); ax = -ax * restitution } }
        if (y < b[1]) { y = b[1]; if (ay < 0f) { impact = max(impact, -ay); ay = -ay * restitution } }
        else if (y > b[3]) { y = b[3]; if (ay > 0f) { impact = max(impact, ay); ay = -ay * restitution } }
        return floatArrayOf(x, y, ax, ay, impact)
    }

    /** Round screens: unchanged random point in circle. Rectangular: random point in the safe rectangle. */
    private fun randomBox(allowed: Float, hw: Float, hh: Float): FloatArray {
        if (roundScreen) return randomPointInside(allowed)
        val b = rectBounds(hw, hh)
        return floatArrayOf(b[0] + rnd.nextFloat() * (b[2] - b[0]), b[1] + rnd.nextFloat() * (b[3] - b[1]))
    }

    private fun randomPointInside(allowed: Float): FloatArray {
        val a = rnd.nextFloat() * 2f * Math.PI.toFloat()
        val r = Math.sqrt(rnd.nextFloat().toDouble()).toFloat() * max(allowed, 1f) * 0.9f
        return floatArrayOf(cx + cos(a) * r, cy + sin(a) * r)
    }

    // ---------------------------------------------------------------- state helpers

    private fun enter(s: MikuState) {
        val prev = state
        state = s
        stateTime = 0f
        onStateEntered(prev, s)
        when (s) {
            MikuState.IDLE -> {
                // v0.5.4: short natural pauses (2-4 s) between activities so she stays lively
                idleDecisionAt = if (lowBattery()) 1.2f + rnd.nextFloat() * 1.6f else 2f + rnd.nextFloat() * 2f
                glanceAt = stateTime + 1.6f + rnd.nextFloat() * 2.2f
                glanceUntil = -1f
                glanceFacing = facingRight
                waveReturnToWalk = false
                rotation = 0f
            }
            MikuState.STEAL_CLOCK, MikuState.PUSH_CLOCK, MikuState.SIT_ON_CLOCK -> {
                phase = Phase.APPROACH
                pushApplied = false
            }
            else -> {}
        }
    }


    // ================================================================ v0.4 fun update

    private fun pick(en: List<String>, tr: List<String>): String {
        val l = if (turkish) tr else en
        return l[rnd.nextInt(l.size)]
    }

    /** Shows a speech bubble. [force] replaces whatever is currently shown. */
    fun say(text: String, force: Boolean = false) {
        if (!speechEnabled) return
        if (!force && speechVisible() && speechCooldown > 0f) return
        speechText = text
        speechAge = 0f
        speechCooldown = 1.1f
        host?.requestFrame()
    }

    /** v0.4.1: immediately drops any speech bubble that is currently showing. */
    fun clearSpeech() {
        speechText = null
        speechAge = 0f
        speechCooldown = 0f
    }

    // v0.4.1: double-tap on the floating clock throws a leek (shared by ClockOverlayView and
    // by MikuOverlayView when it handles a clock touch via draggingClock).
    private var lastClockTapUp = 0L
    private var clockTapDownTime = 0L

    fun onClockTapDown() {
        clockTapDownTime = android.os.SystemClock.uptimeMillis()
    }

    /** A clock drag started: forget any earlier clock tap so drags never count as taps. */
    fun onClockTapCancelled() {
        lastClockTapUp = 0L
    }

    /** Called on ACTION_UP of a non-drag clock touch. Returns true if a leek was thrown. */
    fun onClockTapUp(): Boolean {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - clockTapDownTime > 350L) { // long hold on the clock is not a quick tap
            lastClockTapUp = 0L
            return false
        }
        if (lastClockTapUp != 0L && now - lastClockTapUp <= 350L) {
            lastClockTapUp = 0L
            throwLeek()
            host?.requestFrame()
            return true
        }
        lastClockTapUp = now
        return false
    }

    fun speechVisible(): Boolean = speechText != null && speechAge < speechHold + speechFadeTime

    /** 1 = fully visible, fading to 0 during the last [speechFadeTime] seconds. */
    fun speechAlpha(): Float {
        if (!speechVisible()) return 0f
        if (speechAge <= speechHold) return min(1f, speechAge / 0.15f)
        return (1f - (speechAge - speechHold) / speechFadeTime).coerceIn(0f, 1f)
    }

    fun addFriendship(delta: Int) {
        if (delta <= 0) return
        friendshipXp += delta
        host?.onFriendship(delta)
    }

    private fun goSleep() {
        enter(MikuState.SLEEP)
        val cal = wallClock()
        val h = cal.get(Calendar.HOUR_OF_DAY)
        val m = cal.get(Calendar.MINUTE)
        val late = h >= 23 || h < 5 || (h == 5 && m < 30)
        if (late && !nightSleepSpoken) {
            nightSleepSpoken = true
            say(if (turkish) "Uyku vakti..." else "Sleepy time...")
        }
        if (!late) nightSleepSpoken = false
    }

    private fun onStateEntered(prev: MikuState, s: MikuState) {
        if (s == MikuState.DANCE) {
            danceNoteTimer = 0.1f
            danceXpTimer = 0f
            addFriendship(1)
            say(pick(listOf("♪ Lalala~", "Vibing! ♫"), listOf("♪ Lalala~", "Ritim! ♫")))
        }
    }

    private fun startDance() {
        if (state == MikuState.HELD || state == MikuState.FLUNG) return
        enter(MikuState.DANCE)
    }

    /** Settings "Dance Now": dance for 6 seconds. */
    fun triggerDance() {
        danceForcedUntil = android.os.SystemClock.uptimeMillis() + 6000L
        if (state != MikuState.HELD && state != MikuState.FLUNG && state != MikuState.DANCE) startDance()
        host?.requestFrame()
    }

    /** v0.5.2 alias: music state from local audio or phone media sessions. */
    fun setMusicPlaying(playing: Boolean) = onMusicChanged(playing)

    /** Music state polled by the service. */
    fun onMusicChanged(active: Boolean) {
        if (musicActive == active) return
        musicActive = active
        // v0.5.2: don't wake sleeping Miku with music; she starts dancing once she wakes up (wantsDance)
        if (active && musicReactionEnabled && !focusActive && !concertActive &&
            (state == MikuState.IDLE || state == MikuState.WALK)
        ) {
            startDance()
        }
        host?.requestFrame()
    }

    fun onMusicReactionSettingChanged(enabled: Boolean) {
        musicReactionEnabled = enabled
        if (!enabled && state == MikuState.DANCE && android.os.SystemClock.uptimeMillis() >= danceForcedUntil) enter(MikuState.IDLE)
    }

    private fun updateDance(dt: Float) {
        val beat = 0.5f // 120 BPM
        val t = stateTime / beat
        val phase = t - t.toInt()
        bobY = -sin(phase * Math.PI.toFloat()) * mikuSize * 0.13f
        val step = t.toInt()
        pose = when (step % 4) {
            0 -> Pose.HAPPY
            1 -> Pose.WALK1
            2 -> Pose.IDLE
            else -> Pose.WALK2
        }
        facingRight = (step / 2) % 2 == 0
        val rot = sin(t * Math.PI.toFloat()) * 11f
        danceNoteTimer -= dt
        if (danceNoteTimer <= 0f) {
            spawnNote()
            danceNoteTimer = 0.32f + rnd.nextFloat() * 0.25f
        }
        if (leekActive) { enter(MikuState.CHASE_LEEK); return }
        if (!wantsDance()) enter(MikuState.IDLE)
        danceRot = rot
    }
    private var danceRot = 0f

    private fun spawnNote() {
        val side = if (rnd.nextBoolean()) 1f else -1f
        val p = Particle(
            mx + side * mikuSize * (0.30f + rnd.nextFloat() * 0.18f),
            my - mikuSize * (0.25f + rnd.nextFloat() * 0.2f),
            side * dp(6f + rnd.nextFloat() * 8f), -dp(22f + rnd.nextFloat() * 14f),
            0f, 1.2f + rnd.nextFloat() * 0.5f, dp(11f + rnd.nextFloat() * 4f),
            if (rnd.nextBoolean()) Color.parseColor("#FF39C5BB") else Color.parseColor("#FFFF7EB6"),
            Particle.NOTE
        )
        p.note = if (rnd.nextBoolean()) "♪" else "♫"
        particles.add(p)
    }

    // ---------------------------------------------------------------- leek toy

    /** Largest distance of the leek center from the screen center (inside the round bezel). */
    private fun leekSafeRadius() = min(screenW, screenH) * 0.43f

    private fun clampLeek() {
        val p = clampBox(leekX, leekY, leekSafeRadius(), leekRadius, leekRadius)
        leekX = p[0]; leekY = p[1]
    }

    /** Distance at which Miku can reach the leek. */
    private fun leekCatchDist() = mikuSize * 0.48f + leekRadius

    /** Throws a leek from Miku toward a spot on the watch face, away from her so it is easy to grab. */
    fun throwLeek() {
        if (state == MikuState.HELD || extras.game != null) return
        timeSinceInteraction = 0f
        // aim for a spot well away from Miku
        var target = randomBox(leekSafeRadius(), leekRadius, leekRadius)
        var best = hypot(target[0] - mx, target[1] - my)
        repeat(8) {
            if (best < leekSafeRadius() * 0.9f) {
                val t = randomBox(leekSafeRadius(), leekRadius, leekRadius)
                val dd = hypot(t[0] - mx, t[1] - my)
                if (dd > best) { target = t; best = dd }
            }
        }
        var dx = target[0] - mx; var dy = target[1] - my
        var d = hypot(dx, dy)
        if (d < dp(60f)) {
            val a = rnd.nextFloat() * 2f * Math.PI.toFloat()
            dx = cos(a); dy = sin(a); d = 1f
        }
        val speed = dp(430f + rnd.nextFloat() * 120f)
        leekX = mx; leekY = my - mikuSize * 0.2f
        leekVx = dx / d * speed
        leekVy = dy / d * speed
        leekSpin = (if (rnd.nextBoolean()) 1f else -1f) * (420f + rnd.nextFloat() * 300f)
        leekAngle = rnd.nextFloat() * 360f
        leekAge = 0f
        leekIdleTime = 0f
        leekHeld = false
        leekHeldTime = 0f
        // she throws it herself: give it time to fly away before she can catch it
        leekCatchGrace = 0.9f
        teaseSayTimer = 1.2f
        chaseTimer = 0f
        chaseStuck = 0f
        leekActive = true
        if (state != MikuState.FLUNG) enter(MikuState.CHASE_LEEK)
        say(if (turkish) "Pırasa!" else "Leek!", true)
        host?.requestFrame()
    }

    /** Long-press on Miku (~450 ms without dragging). */
    fun onMikuLongPress() {
        throwLeek()
    }

    // v0.4.2: finger grabs the leek

    /** ACTION_DOWN on the active leek window: the user picks the leek up. */
    fun onLeekDown(rawX: Float, rawY: Float) {
        if (!leekActive || !rawX.isFinite() || !rawY.isFinite()) return
        leekHeld = true
        leekHeldTime = 0f
        leekVx = 0f; leekVy = 0f
        leekSpin *= 0.2f
        leekGrabDX = leekX - rawX
        leekGrabDY = leekY - rawY
        // don't let the leek jump if the finger landed near the edge of the touch window
        val maxOff = dp(26f)
        val off = hypot(leekGrabDX, leekGrabDY)
        if (off > maxOff) { leekGrabDX *= maxOff / off; leekGrabDY *= maxOff / off }
        leekIdleTime = 0f
        leekCatchGrace = 0f
        timeSinceInteraction = 0f
        host?.onHaptic(HAPTIC_GRAB)
        if (state != MikuState.HELD && state != MikuState.FLUNG && state != MikuState.CHASE_LEEK) {
            enter(MikuState.CHASE_LEEK)
        }
        host?.requestFrame()
    }

    /** ACTION_MOVE while holding the leek: the leek follows the finger inside the round bezel. */
    fun onLeekMove(rawX: Float, rawY: Float) {
        if (!leekActive || !leekHeld || !rawX.isFinite() || !rawY.isFinite()) return
        val nx = rawX + leekGrabDX
        val ny = rawY + leekGrabDY
        val dx = nx - leekX
        leekX = nx; leekY = ny
        clampLeek()
        // gentle tilt in the drag direction
        leekAngle = (leekAngle + (dx * 0.35f).coerceIn(-14f, 14f)) % 360f
        leekIdleTime = 0f
        host?.requestFrame()
    }

    /** ACTION_UP / ACTION_CANCEL while holding the leek: drop or fling it with [vx], [vy] px/s. */
    fun onLeekUp(vx: Float, vy: Float) {
        if (!leekHeld) return
        leekHeld = false
        if (!leekActive) return
        var fx = finiteOr(vx, 0f); var fy = finiteOr(vy, 0f)
        val sp = hypot(fx, fy)
        val maxSpeed = dp(520f) // ~1000 px/s on a typical watch density
        if (sp > maxSpeed) { fx *= maxSpeed / sp; fy *= maxSpeed / sp }
        if (sp < dp(40f)) { fx = 0f; fy = 0f } // gentle drop
        leekVx = fx; leekVy = fy
        val throwSpeed = hypot(fx, fy)
        if (throwSpeed > 0f) {
            val dir = if (fx < -1f || (abs(fx) <= 1f && fy < 0f)) -1f else 1f
            leekSpin = dir * (160f + throwSpeed / dp(1f) * 0.9f)
        } else {
            leekSpin *= 0.3f
        }
        // short grace so a fling past Miku from right next to her really flies away
        leekCatchGrace = 0.18f
        leekIdleTime = 0f
        chaseStuck = 0f
        if (state != MikuState.HELD && state != MikuState.FLUNG && state != MikuState.CHASE_LEEK) {
            enter(MikuState.CHASE_LEEK)
        }
        host?.requestFrame()
    }

    private fun updateLeek(dt: Float) {
        if (!leekActive) { leekHeld = false; return }
        leekAge += dt
        if (leekBounceCooldown > 0f) leekBounceCooldown -= dt
        if (leekHeld) {
            // held by the finger: no physics, never times out while playing
            leekHeldTime += dt
            leekIdleTime = 0f
            leekVx = 0f; leekVy = 0f
            leekSpin *= Math.pow(0.05, dt.toDouble()).toFloat()
            leekAngle = (leekAngle + leekSpin * dt) % 360f
            clampLeek()
            return
        }
        if (leekCatchGrace > 0f) leekCatchGrace -= dt
        leekX += leekVx * dt; leekY += leekVy * dt
        val fr = kotlin.math.exp(-2.4f * dt)
        leekVx *= fr; leekVy *= fr
        leekSpin *= Math.pow(0.35, dt.toDouble()).toFloat()
        leekAngle = (leekAngle + leekSpin * dt) % 360f
        val b = bounceBox(leekX, leekY, leekVx, leekVy, leekSafeRadius(), 0.72f, leekRadius, leekRadius)
        leekX = b[0]; leekY = b[1]; leekVx = b[2]; leekVy = b[3]
        if (b[4] > 0f) {
            // flip and boost the spin on a bezel bounce
            leekSpin = -leekSpin * 1.1f + (if (leekVx + leekVy >= 0f) 140f else -140f)
            if (b[4] > dp(120f) && leekBounceCooldown <= 0f) {
                leekBounceCooldown = 0.15f
                host?.onHaptic(HAPTIC_GRAB)
            }
        }
        if (hypot(leekVx, leekVy) < dp(3f)) { leekVx = 0f; leekVy = 0f }
        // inactivity timeout: ~19 s without being grabbed / flung / thrown again
        leekIdleTime += dt
        if (leekIdleTime > 19f) {
            leekActive = false
            if (state == MikuState.CHASE_LEEK) enter(MikuState.IDLE)
        }
    }

    private fun updateChase(dt: Float) {
        if (!leekActive) { enter(MikuState.IDLE); return }
        chaseTimer += dt
        if (teaseSayTimer > 0f) teaseSayTimer -= dt
        val dist = hypot(leekX - mx, leekY - my)
        val near = dist < leekCatchDist() || (chaseStuck > 1.2f && dist < mikuSize * 0.9f)

        if (leekHeld && near) {
            // teasing: she lunges / hops at the held leek but cannot take it while the finger holds it
            if (abs(leekX - mx) > dp(2f)) facingRight = leekX > mx
            val hop = abs(sin(animTime * 13f))
            pose = if (((animTime * 2.6f).toInt()) % 2 == 0) Pose.POKE else Pose.HAPPY
            bobY = -hop * mikuSize * 0.15f
            chaseRot = (if (facingRight) 1f else -1f) * (6f + hop * 7f)
            // eager little steps, stopping just short of the leek
            if (dist > mikuSize * 0.36f + leekRadius * 0.5f) {
                moveToward(leekX, leekY + mikuSize * 0.08f, dt, walkSpeed() * 1.6f)
                if (abs(leekX - mx) > dp(2f)) facingRight = leekX > mx
            }
            chaseStuck = 0f
            if (teaseSayTimer <= 0f && leekHeldTime > 0.35f) {
                teaseSayTimer = 2.8f
                say(pick(
                    listOf("Give it! 🥬", "Stop teasing!", "Almost got it!", "Hey, my leek!"),
                    listOf("Ver onu! 🥬", "Dalga geçme!", "Neredeyse yakaladım!", "Heyy pırasam!")
                ), true)
            }
            return
        }

        walkPose()
        val sprint = leekHeld || hypot(leekVx, leekVy) > dp(60f)
        bobY = -abs(sin(animTime * 20f)) * mikuSize * (if (sprint) 0.07f else 0.05f)
        chaseRot = sin(animTime * 20f) * 6f
        val prevX = mx; val prevY = my
        // aim slightly below the leek so she looks like she runs up to it; lively sprint while it moves
        moveToward(leekX, leekY + mikuSize * 0.08f, dt, walkSpeed() * (if (sprint) 2.9f else 2.4f))
        val moved = hypot(mx - prevX, my - prevY)
        if (moved < dp(2f) * dt * 30f) chaseStuck += dt else chaseStuck = 0f
        val dist2 = hypot(leekX - mx, leekY - my)
        val near2 = dist2 < leekCatchDist() || (chaseStuck > 1.2f && dist2 < mikuSize * 0.9f)
        // while the user holds the leek, Miku can never claim it
        if (!leekHeld && leekCatchGrace <= 0f && near2) catchLeek()
    }
    private var chaseRot = 0f

    private fun catchLeek() {
        leekActive = false
        leekHeld = false
        enter(MikuState.HAPPY)
        repeat(6) { spawnHeart(true) }
        repeat(5) { spawnSparkle() }
        addFriendship(5)
        host?.onHaptic(HAPTIC_HAPPY)
        say(if (turkish) "Pırasaaa! ♪" else "Leek!! ♪", true)
    }

    // ---------------------------------------------------------------- day / night / :39

    /** Called by the service when the screen wakes (or the service connects while awake). */
    fun onWake(lastMorningDay: Int): Int {
        val cal = wallClock()
        val h = cal.get(Calendar.HOUR_OF_DAY)
        if (h in 6..10) {
            val day = cal.get(Calendar.YEAR) * 10000 + (cal.get(Calendar.MONTH) + 1) * 100 + cal.get(Calendar.DAY_OF_MONTH)
            if (day != lastMorningDay) {
                if (state != MikuState.HELD && state != MikuState.FLUNG) {
                    enter(MikuState.HAPPY)
                    repeat(4) { spawnHeart(false) }
                    repeat(5) { spawnSparkle() }
                }
                say(if (turkish) "Günaydın! ♪" else "Good morning! ♪", true)
                host?.requestFrame()
                return day
            }
        }
        return -1
    }

    private fun checkMikuTime() {
        val cal = wallClock()
        if (cal.get(Calendar.MINUTE) != 39) return
        val key = (cal.get(Calendar.YEAR) * 1000000L + (cal.get(Calendar.MONTH) + 1) * 10000L +
            cal.get(Calendar.DAY_OF_MONTH) * 100L + cal.get(Calendar.HOUR_OF_DAY))
        if (key == lastMikuTimeHour || extras.game != null) return
        lastMikuTimeHour = key
        host?.onMikuTime(key)
        if (state != MikuState.HELD && state != MikuState.FLUNG) {
            enter(MikuState.HAPPY)
            repeat(6) { spawnHeart(true) }
            repeat(6) { spawnSparkle() }
        }
        host?.onHaptic(HAPTIC_HAPPY)
        say("39! Mi-Ku! ♪", true)
    }

    private fun updateFun(dt: Float) {
        updateLeek(dt)
        if (leekActive && (state == MikuState.IDLE || state == MikuState.WALK || state == MikuState.SLEEP || state == MikuState.WAVE)) {
            enter(MikuState.CHASE_LEEK)
        }
        if (speechText != null) {
            speechAge += dt
            speechCooldown -= dt
            if (!speechVisible()) speechText = null
        }
        clockCheckTimer -= dt
        if (clockCheckTimer <= 0f) {
            clockCheckTimer = 1f
            checkMikuTime()
            checkHourlyShow()
            checkFocusEnd()
            checkSpecialDay(wallClock())
        }
        updateExtras(dt)
        updatePat(dt)
        updateFx(dt)
    }

    fun hideLeek() { leekActive = false; leekHeld = false }

    private fun clockAvailable() = clockEnabled

    private fun isLateNight(): Boolean {
        val h = wallClock().get(Calendar.HOUR_OF_DAY)
        return h >= 23 || h < 5
    }

    private fun chooseNextBehavior() {
        if (focusActive && !leekActive) { enter(MikuState.FOCUS); return }
        if (concertActive) { enter(MikuState.CONCERT); return }
        if (wantsDance()) { startDance(); return }
        if (tricksEnabled && !lowBattery() && !isLateNight() && rnd.nextFloat() < 0.13f) { startTrick(); return }
        val roll = rnd.nextFloat()
        if (lowBattery()) {
            // tired: much more likely to curl up and sleep (even more at night)
            val sleepCut = if (isLateNight()) 0.85f else 0.70f
            when {
                roll < sleepCut -> goSleep()
                roll < 0.92f -> startWalkRandom()
                else -> idleDecisionAt = stateTime + 1.5f + rnd.nextFloat() * 1.5f
            }
            return
        }
        if (isLateNight()) {
            // extra sleepy late at night
            when {
                roll < 0.20f -> startWalkRandom()
                roll < 0.32f && clockAvailable() -> enter(MikuState.STEAL_CLOCK)
                roll < 0.42f && clockAvailable() -> enter(MikuState.PUSH_CLOCK)
                roll < 0.50f && clockAvailable() -> enter(MikuState.SIT_ON_CLOCK)
                roll < 0.88f -> goSleep()
                else -> idleDecisionAt = stateTime + 1f + rnd.nextFloat() * 1f
            }
            return
        }
        if (lowBattery()) {
            // tired: much more likely to curl up and sleep
            when {
                roll < 0.70f -> goSleep()
                roll < 0.90f -> startWalkRandom()
                else -> idleDecisionAt = stateTime + 1.5f + rnd.nextFloat() * 1.5f
            }
            return
        }
        if (!clockAvailable()) {
            val sleepChance = if (isCharging) 0f else 0.20f
            when {
                roll < 0.55f -> startWalkRandom()
                roll < 0.55f + sleepChance -> goSleep()
                roll < 0.80f && isCharging -> enter(MikuState.HAPPY)
                else -> idleDecisionAt = stateTime + 1f + rnd.nextFloat() * 1f
            }
            return
        }
        when {
            roll < 0.30f -> startWalkRandom()
            roll < 0.52f -> enter(MikuState.STEAL_CLOCK)
            roll < 0.70f -> enter(MikuState.PUSH_CLOCK)
            roll < 0.84f -> enter(MikuState.SIT_ON_CLOCK)
            roll < 0.94f -> if (isCharging) enter(MikuState.HAPPY) else goSleep()
            else -> idleDecisionAt = stateTime + 1f + rnd.nextFloat() * 1f
        }
    }

    // ---- v0.5.4 roaming: a walk is a route of 2-3 far-side waypoints lasting ~2.5-5 s
    private val roamX = FloatArray(3)
    private val roamY = FloatArray(3)
    private var roamCount = 0
    private var roamIdx = 0
    private var roamMinTime = 2.5f
    private var roamMaxTime = 5f
    private var roamPending = false

    /** A walkable point on the far side of the round face relative to (fx, fy). */
    private fun farSidePoint(fx: Float, fy: Float): FloatArray {
        if (!roundScreen) return farSidePointRect(fx, fy)
        val allowed = max(allowedRadius(mikuHalfW(), mikuHalfH()), dp(12f))
        val dx = fx - cx; val dy = fy - cy
        val away = atan2(-dy, -dx) // direction from Miku toward the opposite side through the center
        val ang = if (hypot(dx, dy) < allowed * 0.25f) rnd.nextFloat() * 2f * Math.PI.toFloat()
        else away + (rnd.nextFloat() - 0.5f) * 1.3f
        val r = allowed * (0.55f + rnd.nextFloat() * 0.42f)
        return clampPoint(cx + cos(ang) * r, cy + sin(ang) * r, allowed)
    }

    /** v0.6.0: rectangular screens -> pick the candidate farthest from (fx, fy) across the safe area. */
    private fun farSidePointRect(fx: Float, fy: Float): FloatArray {
        val hw = mikuHalfW(); val hh = mikuHalfH()
        var best = randomBox(0f, hw, hh)
        var bestD = hypot(best[0] - fx, best[1] - fy)
        repeat(7) {
            val c = randomBox(0f, hw, hh)
            val dd = hypot(c[0] - fx, c[1] - fy)
            if (dd > bestD) { best = c; bestD = dd }
        }
        return best
    }

    private fun planRoam() {
        roamCount = 2 + rnd.nextInt(2) // 2 or 3 connected waypoints
        var fx = mx; var fy = my
        var i = 0
        var tries = 0
        while (i < roamCount) {
            var p = farSidePoint(fx, fy)
            // make sure each leg is a real stride, not a tiny step
            if (hypot(p[0] - fx, p[1] - fy) < mikuSize * 0.9f && tries < 6) { tries++; continue }
            tries = 0
            p = clampBox(p[0], p[1], allowedRadius(mikuHalfW(), mikuHalfH()), mikuHalfW(), mikuHalfH())
            roamX[i] = p[0]; roamY[i] = p[1]
            fx = p[0]; fy = p[1]
            i++
        }
        roamIdx = 0
        targetX = roamX[0]; targetY = roamY[0]
        roamMinTime = 2.5f
        roamMaxTime = 4.2f + rnd.nextFloat() * 0.8f
    }

    private fun startWalkRandom() {
        planRoam()
        roamPending = false
        enter(MikuState.WALK)
    }

    /** Called when Miku reaches the current waypoint. Returns true if the walk continues. */
    private fun advanceRoam(): Boolean {
        if (stateTime >= roamMaxTime) return false
        if (roamIdx + 1 < roamCount) {
            roamIdx++
        } else if (stateTime < roamMinTime) {
            // route finished too early: add another far-side leg so the stroll stays long
            val p = farSidePoint(mx, my)
            roamCount = 1; roamIdx = 0
            roamX[0] = p[0]; roamY[0] = p[1]
        } else {
            return false
        }
        targetX = roamX[roamIdx]; targetY = roamY[roamIdx]
        return true
    }

    // ---------------------------------------------------------------- v0.5.4 idle glance + greeting wave

    private var glanceAt = 2f
    private var glanceUntil = -1f
    private var glanceFacing = true
    /** Greeting wave started mid-walk: resume the remaining route afterwards. */
    private var waveReturnToWalk = false
    private var lastScreenGreetMs = 0L

    private fun canGreet(): Boolean =
        !busyWithUser() && !concertActive && !focusActive && !patting && !leekActive &&
            state != MikuState.SLEEP && state != MikuState.SLEEPY_POKE && state != MikuState.DANCE

    /** Starts a ~1.6 s friendly greeting wave. Returns true if the wave started. */
    private fun startGreetingWave(resumeWalk: Boolean): Boolean {
        if (!canGreet()) return false
        val keepRoute = resumeWalk && state == MikuState.WALK
        enter(MikuState.WAVE)
        waveReturnToWalk = keepRoute
        host?.requestFrame()
        return true
    }

    /**
     * v0.5.4: the watch screen woke up / the wrist was raised (or the overlay just started).
     * Miku gives a brief greeting wave, unless she is sleepy late at night or busy.
     * Debounced because SCREEN_ON and display-state callbacks can both fire for one wake.
     */
    fun onScreenWake() {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastScreenGreetMs < 2500L) return
        lastScreenGreetMs = now
        if (isLateNight()) return
        if (state == MikuState.HAPPY && stateTime < 1.5f) return // e.g. the morning greeting is already playing
        // don't interrupt clock play, focus, concerts or other activities; greet from rest / roaming only
        if (state != MikuState.IDLE && state != MikuState.WALK && state != MikuState.WAVE) return
        startGreetingWave(resumeWalk = true)
    }

    private fun updateWave() {
        pose = Pose.WAVE
        val t = stateTime
        // gentle side-to-side sway while waving
        val sway = sin(t * 9f)
        rotation = sway * 3.5f
        bobY = -abs(sin(t * 4.5f)) * mikuSize * 0.02f
        if (t >= 1.6f) {
            if (waveReturnToWalk && roamIdx < roamCount) {
                waveReturnToWalk = false
                enter(MikuState.WALK)
                roamPending = true
            } else {
                enter(MikuState.IDLE)
            }
        }
    }

    fun triggerSteal() {
        if (!clockAvailable()) { startWalkRandom(); return }
        forcedSteal = true
        if (state != MikuState.HELD) enter(MikuState.STEAL_CLOCK)
    }

    private fun releaseClockAttachment() {
        // Miku lets go of the clock
        if (state == MikuState.STEAL_CLOCK || state == MikuState.SIT_ON_CLOCK || state == MikuState.PUSH_CLOCK) {
            enter(MikuState.IDLE)
        }
    }

    // ---------------------------------------------------------------- user input: Miku

    fun onMikuDown() {
        timeSinceInteraction = 0f
    }

    fun isUserInteracting(): Boolean =
        state == MikuState.HELD || patting || clockUserDragging || leekHeld

    fun cancelActiveInteractions() {
        if (patting) patting = false
        if (leekHeld) onLeekUp(0f, 0f)
        if (clockUserDragging) {
            clockUserDragging = false
            cvx = 0f; cvy = 0f
        }
        if (state == MikuState.HELD) {
            mvx = 0f; mvy = 0f
            swing = 0f; swingVel = 0f
            dragSpeedX = 0f
            enter(MikuState.IDLE)
        }
    }

    fun onMikuDragStart(fingerX: Float, fingerY: Float) {
        val fx = finiteOr(fingerX, mx)
        val fy = finiteOr(fingerY, my)
        host?.onHaptic(HAPTIC_GRAB)
        grabDX = (mx - fx).coerceIn(-mikuSize * 0.6f, mikuSize * 0.6f)
        grabDY = my - fy
        // hold roughly by the head so she dangles below the finger
        grabDY = mikuSize * 0.25f
        lastDragX = fx
        dragSpeedX = 0f
        swing = 0f; swingVel = 0f
        mvx = 0f; mvy = 0f
        enter(MikuState.HELD)
    }

    fun onMikuDrag(fingerX: Float, fingerY: Float, dtHint: Float) {
        if (state != MikuState.HELD) return
        if (!fingerX.isFinite() || !fingerY.isFinite()) return
        val nx = fingerX + grabDX
        val ny = fingerY + grabDY
        val dt = if (dtHint.isFinite()) max(dtHint, 0.008f) else 0.016f
        val instSpeed = ((fingerX - lastDragX) / dt).coerceIn(-dp(4000f), dp(4000f))
        dragSpeedX = dragSpeedX * 0.6f + instSpeed * 0.4f
        lastDragX = fingerX
        mx = nx; my = ny
        clampMiku()
    }

    fun onMikuRelease(vx: Float, vy: Float) {
        if (state != MikuState.HELD) return
        val svx = finiteOr(vx, 0f)
        val svy = finiteOr(vy, 0f)
        val speed = hypot(svx, svy)
        if (speed.isFinite() && speed > dp(450f)) {
            mvx = svx.coerceIn(-dp(3500f), dp(3500f))
            mvy = svy.coerceIn(-dp(3500f), dp(3500f))
            enter(MikuState.FLUNG)
            say(pick(listOf("Whoa!", "Ayy!"), listOf("Ayy!", "Hey!")))
        } else {
            mvx = 0f; mvy = 0f
            enter(MikuState.IDLE)
        }
    }

    fun onMikuTap() {
        timeSinceInteraction = 0f
        if (state == MikuState.HELD || state == MikuState.FLUNG) return
        // v0.5.0: tapping during a concert ends the show
        if (concertActive) {
            stopConcert()
            return
        }
        // v0.5.0: a gentle tap on a sleeping Miku late at night only makes her stir sleepily
        if (state == MikuState.SLEEP && isLateNight()) {
            sleepyPoke()
            return
        }
        // v0.5.4: a light tap while she is idle, walking or waving is a greeting -> she waves back
        if ((state == MikuState.IDLE || state == MikuState.WALK || state == MikuState.WAVE) && canGreet()) {
            startGreetingWave(resumeWalk = true)
            say(pick(listOf("Hi~ ♪", "Hello!", "Hey there~"), listOf("Selam~ ♪", "Merhaba!", "Heyy!")))
            return
        }
        enter(MikuState.POKE)
        say(pick(listOf("Hey!", "Hehe~", "Tickles!"), listOf("Hey!", "Hihi~", "Gıdıklandım!")))
    }

    fun onMikuDoubleTap() {
        timeSinceInteraction = 0f
        if (state == MikuState.HELD || state == MikuState.FLUNG) return
        if (concertActive) {
            stopConcert()
            return
        }
        enter(MikuState.HAPPY)
        repeat(7) { spawnHeart(true) }
        say(pick(listOf("Yay! ♥", "Thank you~"), listOf("Yaşasın! ♥", "Teşekkürler~")), true)
        host?.onHaptic(HAPTIC_HAPPY)
        addFriendship(2)
    }

    // ---------------------------------------------------------------- user input: clock

    fun onClockDragStart() {
        host?.onHaptic(HAPTIC_GRAB)
        clockUserDragging = true
        cvx = 0f; cvy = 0f
        releaseClockAttachment()
    }

    fun onClockDragTo(x: Float, y: Float) {
        if (!x.isFinite() || !y.isFinite()) return
        clockX = x; clockY = y
        clampClock()
    }

    fun onClockRelease(vx: Float, vy: Float) {
        clockUserDragging = false
        val svx = finiteOr(vx, 0f)
        val svy = finiteOr(vy, 0f)
        val speed = hypot(svx, svy)
        if (speed.isFinite() && speed > dp(300f)) {
            cvx = svx.coerceIn(-dp(3000f), dp(3000f))
            cvy = svy.coerceIn(-dp(3000f), dp(3000f))
        }
        host?.onClockMoved()
    }

    fun onClockVisibilityChanged(enabled: Boolean) {
        clockEnabled = enabled
        if (!enabled) releaseClockAttachment()
    }

    // ---------------------------------------------------------------- simulation

    /** Long legs, long steps: above the old largest size she walks faster in proportion. */
    private fun walkSpeed() = dp(55f) * (if (lowBattery()) 0.7f else 1f) *
        (if (roundScreen) 1f else (mikuSize / dp(210f)).coerceIn(1f, 2.4f))

    /** Moves Miku toward (tx,ty) clamped inside the screen; returns true when arrived. */
    private fun moveToward(tx: Float, ty: Float, dt: Float, speed: Float = walkSpeed()): Boolean {
        val clamped = clampBox(tx, ty, allowedRadius(mikuHalfW(), mikuHalfH()), mikuHalfW(), mikuHalfH())
        val cxTarget = clamped[0]; val cyTarget = clamped[1]
        val dx = cxTarget - mx; val dy = cyTarget - my
        val d = hypot(dx, dy)
        if (d < dp(3f)) return true
        val step = min(d, speed * dt)
        val prevX = mx; val prevY = my
        mx += dx / d * step
        my += dy / d * step
        clampMiku()
        val movedX = mx - prevX
        if (abs(movedX) > 0.3f) facingRight = movedX > 0
        val rem = hypot(cxTarget - mx, cyTarget - my)
        return rem < dp(3f) || hypot(movedX, my - prevY) < 0.2f
    }

    private fun bounceInCircle(px: Float, py: Float, vx: Float, vy: Float, allowed: Float, restitution: Float): FloatArray {
        // returns [x, y, vx, vy, impactSpeed]
        var x = finiteOr(px, cx); var y = finiteOr(py, cy)
        var ax = finiteOr(vx, 0f); var ay = finiteOr(vy, 0f)
        val dx = x - cx; val dy = y - cy
        val d = hypot(dx, dy)
        val a = max(finiteOr(allowed, dp(10f)), dp(10f))
        var impact = 0f
        if (!d.isFinite()) return floatArrayOf(cx, cy, 0f, 0f, 0f)
        if (d > a && d > 0.001f) {
            val nx = dx / d; val ny = dy / d
            x = cx + nx * a; y = cy + ny * a
            val vn = ax * nx + ay * ny
            if (vn > 0f) {
                impact = vn
                ax -= (1f + restitution) * vn * nx
                ay -= (1f + restitution) * vn * ny
            }
        }
        return floatArrayOf(x, y, ax, ay, impact)
    }

    /** Advances the simulation. Slow frames are split into small steps so time and physics stay true. */
    fun update(dtRaw: Float) {
        var left = if (dtRaw.isFinite()) dtRaw.coerceIn(0.001f, MAX_FRAME_S) else 0.033f
        while (left > 0.0005f) {
            val dt = min(left, 0.05f)
            step(dt)
            left -= dt
        }
    }

    private fun step(dt: Float) {
        stateTime += dt
        animTime += dt
        timeSinceInteraction += dt
        applyTilt(dt)
        updateFun(dt)
        if (isCharging) {
            sparkleTimer -= dt
            if (sparkleTimer <= 0f) {
                spawnSparkle()
                sparkleTimer = 0.45f + rnd.nextFloat() * 0.6f
            }
        }

        // ---- clock physics (sliding after a push / fling)
        if (!clockUserDragging && (cvx != 0f || cvy != 0f) &&
            !(state == MikuState.STEAL_CLOCK && phase == Phase.ACT)
        ) {
            clockX += cvx * dt; clockY += cvy * dt
            val fr = Math.pow(0.12, dt.toDouble()).toFloat()
            cvx *= fr; cvy *= fr
            val b = bounceBox(clockX, clockY, cvx, cvy, allowedRadius(clockHalfW(), clockHalfH()), 0.55f, clockHalfW(), clockHalfH())
            clockX = b[0]; clockY = b[1]; cvx = b[2]; cvy = b[3]
            if (hypot(cvx, cvy) < dp(6f)) { cvx = 0f; cvy = 0f; host?.onClockMoved() }
        }

        var sx = 1f; var sy = 1f; var rot = 0f; bobY = 0f

        when (state) {
            MikuState.IDLE -> {
                val movingByTilt = actualTiltSpeed > dp(10f)
                if (movingByTilt) {
                    walkPose()
                    bobY = -abs(sin(animTime * 16f)) * mikuSize * 0.04f
                    rot = sin(animTime * 16f) * 5.5f
                } else {
                    // v0.5.4: calm idle = standing pose with gentle breathing, soft sway and
                    // an occasional glance to the other side. Never waves while idle.
                    pose = Pose.IDLE
                    val breath = sin(animTime * 1.9f)
                    bobY = breath * dp(1.5f)
                    sy = 1f + breath * 0.014f
                    sx = 1f - breath * 0.006f
                    if (glanceUntil < 0f && stateTime >= glanceAt) {
                        glanceUntil = stateTime + 0.9f + rnd.nextFloat() * 0.7f
                        glanceFacing = !glanceFacing
                    }
                    if (glanceUntil >= 0f && stateTime >= glanceUntil) {
                        glanceUntil = -1f
                        glanceFacing = facingRight
                        glanceAt = stateTime + 2.2f + rnd.nextFloat() * 2.6f
                    }
                    val look = if (glanceUntil >= 0f) (if (glanceFacing) 1f else -1f) * 3.2f else 0f
                    val swayTarget = sin(animTime * 0.8f) * 1.6f + look
                    rotation += (swayTarget - rotation) * min(1f, dt * 5f)
                    rot = rotation
                }
                if (wantsDance() && stateTime > 0.4f) startDance()
                else if (stateTime > idleDecisionAt) chooseNextBehavior()
            }
            MikuState.WALK -> {
                if (roamPending) { roamPending = false; stateTime = 0f }
                walkPose()
                bobY = -abs(sin(animTime * 16f)) * mikuSize * 0.045f
                rot = sin(animTime * 16f) * 5.5f
                if (moveToward(targetX, targetY, dt)) {
                    if (!advanceRoam()) enter(MikuState.IDLE)
                } else if (wantsDance() && stateTime > 0.6f) startDance()
                if (state == MikuState.WALK && stateTime > 5.2f) enter(MikuState.IDLE)
            }
            MikuState.WAVE -> {
                updateWave()
                rot = rotation
            }
            MikuState.TRICK -> {
                updateTrick(dt)
                rot = trickRot
                sx = trickSx
            }
            MikuState.GAME -> {
                if (extras.game === extras.hide) {
                    // she is behind the edge of the screen; the game knows where
                    val h = extras.hide
                    mx = h.x; my = h.y
                    rot = h.tilt
                    pose = if (h.phase == HideSeek.Phase.FOUND) Pose.HAPPY else if (h.phase == HideSeek.Phase.GAVE_UP) Pose.POKE else Pose.IDLE
                    if (h.phase == HideSeek.Phase.FOUND) bobY = -abs(sin(animTime * 12f)) * mikuSize * 0.08f
                } else {
                    if (extras.game?.kind == MiniGame.BEAT) moveToward(cx, cy + (if (roundScreen) safeR * 0.10f else 0f), dt, walkSpeed() * 3f)
                    pose = if (gameCheer > 0f) Pose.HAPPY else Pose.IDLE
                    bobY = -abs(sin(animTime * (if (gameCheer > 0f) 14f else 4f))) * mikuSize * (if (gameCheer > 0f) 0.09f else 0.03f)
                    rot = sin(animTime * 4f) * 2f
                }
                if (extras.game == null) enter(MikuState.IDLE)
            }
            MikuState.STEAL_CLOCK -> updateSteal(dt)
            MikuState.PUSH_CLOCK -> updatePush(dt)
            MikuState.SIT_ON_CLOCK -> updateSit(dt)
            MikuState.HELD -> {
                pose = Pose.HELD
                // pendulum: swing opposite to horizontal drag acceleration/speed
                val target = (-dragSpeedX / dp(900f) * 28f).coerceIn(-38f, 38f)
                swingVel += ((target - swing) * 60f - swingVel * 7f) * dt
                swing += swingVel * dt
                dragSpeedX *= Math.pow(0.05, dt.toDouble()).toFloat()
                rot = swing
            }
            MikuState.FLUNG -> {
                pose = Pose.FLUNG
                mvy += dp(260f) * dt // gentle gravity
                mx += mvx * dt; my += mvy * dt
                val b = bounceBox(mx, my, mvx, mvy, allowedRadius(mikuHalfW(), mikuHalfH()), 0.62f, mikuHalfW(), mikuHalfH())
                mx = b[0]; my = b[1]; mvx = b[2]; mvy = b[3]
                // mild air drag
                val drag = Math.pow(0.55, dt.toDouble()).toFloat()
                mvx *= drag; mvy *= drag
                val impact = b[4]
                if (impact > 0f) {
                    squash = 1f
                    if (abs(mvx) > dp(5f)) facingRight = mvx > 0
                }
                rot = (mvx / dp(60f)).coerceIn(-35f, 35f)
                                val speed = hypot(mvx, mvy)
                if (impact > dp(750f) && extras.game == null) {
                    enter(MikuState.BONK)
                    host?.onHaptic(HAPTIC_BONK)
                    say(pick(listOf("Ayy!", "Bonk!", "Dizzy!"), listOf("Ayy!", "Bonk!", "Başım döndü!")))
                } else if (speed < dp(40f) && stateTime > 0.4f) {
                    mvx = 0f; mvy = 0f
                    enter(MikuState.IDLE)
                }
                if (stateTime > 6f) enter(MikuState.IDLE)
            }
            MikuState.BONK -> {
                pose = Pose.BONK
                rot = sin(stateTime * 22f) * 9f * (1f - stateTime / 1.4f).coerceAtLeast(0f)
                if (stateTime > 1.4f) enter(MikuState.IDLE)
            }
            MikuState.POKE -> {
                pose = Pose.POKE
                val t = stateTime / 1.1f
                bobY = -abs(sin(t * Math.PI.toFloat() * 2f)) * mikuSize * 0.12f * (1f - t).coerceAtLeast(0f)
                rot = sin(stateTime * 30f) * 4f * (1f - t).coerceAtLeast(0f)
                if (stateTime > 1.1f) enter(MikuState.IDLE)
            }
            MikuState.HAPPY -> {
                pose = Pose.HAPPY
                val t = stateTime / 1.8f
                bobY = -abs(sin(t * Math.PI.toFloat() * 3f)) * mikuSize * 0.14f * (1f - t).coerceAtLeast(0f)
                spawnTimer -= dt
                if (spawnTimer <= 0f && stateTime < 1.4f) { spawnHeart(false); spawnTimer = 0.22f }
                if (stateTime > 1.8f) enter(MikuState.IDLE)
            }
            MikuState.DANCE -> {
                updateDance(dt)
                rot = danceRot
                sy = 1f + sin(stateTime / 0.5f * Math.PI.toFloat()) * 0.03f
            }
            MikuState.CHASE_LEEK -> {
                updateChase(dt)
                rot = chaseRot
            }
            MikuState.CONCERT -> {
                updateConcert(dt)
                rot = concertRot
                sy = 1f + sin(concertTime / 0.42f * Math.PI.toFloat()) * 0.035f
            }
            MikuState.FOCUS -> {
                focusSy = 1f
                updateFocus(dt)
                rot = focusRot
                if (pose == Pose.SIT) sy = focusSy
            }
            MikuState.HOURLY_SHOW -> {
                updateHourlyShow(dt)
                rot = hourlyShowRot
            }
            MikuState.SLEEPY_POKE -> {
                sleepySy = 1f
                updateSleepyPoke(dt)
                rot = sleepyRot
                sy = sleepySy
            }
            MikuState.SLEEP -> {
                pose = Pose.SLEEP
                sy = 1f + sin(animTime * 1.4f) * 0.02f
                spawnTimer -= dt
                if (spawnTimer <= 0f) { spawnZ(); spawnTimer = 1.1f }
                if (stateTime > 25f) enter(MikuState.IDLE)
            }
        }

        // v0.5.0: while being patted, Miku stays put with a gentle happy squish (never yanked around)
        if (patting && !busyWithUser() && state != MikuState.CONCERT) {
            pose = Pose.HAPPY
            val q = sin(animTime * 7f)
            bobY = -abs(q) * mikuSize * 0.035f
            sx = 1f + q * 0.035f
            sy = 1f - q * 0.03f
            rot = sin(animTime * 3.5f) * 3f
            if (state == MikuState.HAPPY) stateTime = 0f
        }

        // squash & stretch decays
        if (squash > 0f) {
            squash = (squash - dt * 4f).coerceAtLeast(0f)
            val s = sin(squash * Math.PI.toFloat()) * 0.22f * squash
            sx *= 1f + s
            sy *= 1f - s
        }
        // v0.5.5: guarantee finite on-screen coordinates so Miku can never vanish off-screen
        if (!mx.isFinite() || !my.isFinite()) {
            mx = cx; my = cy
            mvx = 0f; mvy = 0f
            enter(MikuState.IDLE)
        } else if (!isHidingInGame()) {
            clampMiku()
        }
        if (!clockX.isFinite() || !clockY.isFinite()) {
            clockX = cx; clockY = cy - safeR * 0.42f
            cvx = 0f; cvy = 0f
        } else {
            clampClock()
        }
        scaleX = if (sx.isFinite()) sx else 1f
        scaleY = if (sy.isFinite()) sy else 1f
        bob = if (bobY.isFinite()) bobY else 0f
        if (!(state == MikuState.SIT_ON_CLOCK && phase == Phase.ACT)) {
            rotation = if (rot.isFinite()) rot else 0f
        }

        updateParticles(dt)
    }

    private var squash = 0f
    private var bobY = 0f

    private fun walkPose() {
        pose = if (((animTime / 0.18f).toInt() % 2) == 0) Pose.WALK1 else Pose.WALK2
    }

    private fun updateSteal(dt: Float) {
        if (!clockAvailable()) { enter(MikuState.IDLE); return }
        when (phase) {
            Phase.APPROACH -> {
                pose = if (((animTime / 0.18f).toInt() % 2) == 0) Pose.WALK1 else Pose.WALK2
                bobY = -abs(sin(animTime * 17f)) * mikuSize * 0.035f
                // stand just below the clock
                val tx = clockX
                val ty = clockY + clockHalfH() + mikuHalfH() * 0.75f
                if (moveToward(tx, ty, dt, walkSpeed() * 1.25f) || stateTime > 8f) {
                    phase = Phase.ACT
                    stateTime = 0f
                    say(if (turkish) "Saat benim!" else "My clock!")
                    host?.onHaptic(HAPTIC_GRAB)
                    val p = randomBox(allowedRadius(clockHalfW(), clockHalfH()), clockHalfW(), clockHalfH())
                    stealDestX = p[0]; stealDestY = p[1]
                    cvx = 0f; cvy = 0f
                }
            }
            Phase.ACT -> {
                pose = Pose.GRAB
                if (stateTime < 0.45f) return // grab pause
                val dx = stealDestX - clockX; val dy = stealDestY - clockY
                val d = hypot(dx, dy)
                val speed = dp(70f)
                if (d < dp(4f) || stateTime > 7f) {
                    forcedSteal = false
                    enter(MikuState.IDLE)
                    host?.onClockMoved()
                    return
                }
                val step = min(d, speed * dt)
                val ox = dx / d * step; val oy = dy / d * step
                clockX += ox; clockY += oy
                clampClock()
                mx += ox; my += oy
                if (abs(ox) > 0.05f) facingRight = ox > 0
                clampMiku()
                bobY = -abs(sin(animTime * 14f)) * mikuSize * 0.03f
            }
        }
    }

    private fun updatePush(dt: Float) {
        if (!clockAvailable()) { enter(MikuState.IDLE); return }
        when (phase) {
            Phase.APPROACH -> {
                walkPose()
                bobY = -abs(sin(animTime * 17f)) * mikuSize * 0.035f
                // approach from the side farther from the screen center so the push goes inward-ish
                val side = if (mx < clockX) -1f else 1f
                val tx = clockX + side * (clockHalfW() + mikuHalfW() * 1.05f)
                val ty = clockY + mikuSize * 0.08f
                if (moveToward(tx, ty, dt, walkSpeed() * 1.2f) || stateTime > 8f) {
                    phase = Phase.ACT
                    stateTime = 0f
                    facingRight = side < 0
                    var ddx = cx - clockX; var ddy = cy - clockY
                    val dd = hypot(ddx, ddy)
                    if (dd < dp(20f)) { ddx = -side; ddy = (rnd.nextFloat() - 0.5f) } else { ddx /= dd; ddy /= dd }
                    val n = hypot(ddx, ddy).coerceAtLeast(0.001f)
                    pushDirX = ddx / n; pushDirY = ddy / n
                }
            }
            Phase.ACT -> {
                pose = Pose.PUSH
                bobY = 0f
                if (!pushApplied && stateTime > 0.35f) {
                    pushApplied = true
                    val v = dp(520f)
                    cvx = pushDirX * v; cvy = pushDirY * v
                    // little lunge
                    mx += pushDirX * dp(4f)
                }
                if (stateTime > 1.0f) enter(MikuState.IDLE)
            }
        }
    }

    /** A big Miku has no room above a clock at the top of the screen. */
    private fun seatOutOfReach(seatY: Float): Boolean =
        !roundScreen && rectBounds(mikuHalfW(), mikuHalfH())[1] > seatY + mikuSize * 0.15f

    private fun updateSit(dt: Float) {
        if (!clockAvailable()) { enter(MikuState.IDLE); return }
        when (phase) {
            Phase.APPROACH -> {
                walkPose()
                bobY = -abs(sin(animTime * 17f)) * mikuSize * 0.035f
                val tx = clockX
                val ty = clockY + clockHalfH() + mikuHalfH()
                if (moveToward(tx, ty, dt, walkSpeed() * 1.2f) || stateTime > 8f) {
                    phase = Phase.ACT
                    stateTime = 0f
                }
            }
            Phase.ACT -> {
                pose = Pose.SIT
                // hop onto the top edge during the first 0.45 s, then rest there
                val seatY = clockY - clockHalfH() - mikuSize * 0.20f
                if (seatOutOfReach(seatY)) { enter(MikuState.IDLE); return } // she would cover the clock instead
                if (stateTime < 0.45f) {
                    val t = stateTime / 0.45f
                    mx += (clockX - mx) * min(1f, dt * 12f)
                    my += (seatY - my) * min(1f, dt * 12f)
                    bobY = -sin(t * Math.PI.toFloat()) * mikuSize * 0.25f
                } else {
                    mx += (clockX - mx) * min(1f, dt * 12f)
                    my += (seatY + sin(animTime * 3f) * mikuSize * 0.012f - my) * min(1f, dt * 12f)
                    bobY = 0f
                    rotation = sin(animTime * 2.5f) * 3f
                }
                clampMiku()
                if (stateTime > 6.5f) {
                    // hop off
                    my += mikuSize * 0.6f
                    clampMiku()
                    enter(MikuState.IDLE)
                }
            }
        }
    }

    // ---------------------------------------------------------------- particles

    private fun spawnHeart(burst: Boolean) {
        val ang = -Math.PI.toFloat() / 2f + (rnd.nextFloat() - 0.5f) * 1.6f
        val sp = dp(if (burst) 45f else 25f)
        val color = if (rnd.nextBoolean()) Color.parseColor("#FF39C5BB") else Color.parseColor("#FFFF7EB6")
        particles.add(
            Particle(
                mx + (rnd.nextFloat() - 0.5f) * mikuSize * 0.5f,
                my - mikuSize * 0.35f,
                cos(ang) * sp, sin(ang) * sp,
                0f, 1.3f + rnd.nextFloat() * 0.4f, dp(4f + rnd.nextFloat() * 3f), color, Particle.HEART
            )
        )
    }

    private fun spawnZ() {
        particles.add(
            Particle(
                mx + mikuSize * 0.22f, my - mikuSize * 0.30f,
                dp(8f), -dp(16f),
                0f, 2.2f, dp(9f), Color.parseColor("#FFB8F3EE"), Particle.ZZZ
            )
        )
    }

    private fun spawnSparkle() {
        val a = rnd.nextFloat() * 2f * Math.PI.toFloat()
        val r = mikuSize * (0.42f + rnd.nextFloat() * 0.18f)
        particles.add(
            Particle(
                mx + cos(a) * r, my + sin(a) * r * 0.9f,
                0f, -dp(6f),
                0f, 0.7f + rnd.nextFloat() * 0.4f, mikuSize * (0.05f + rnd.nextFloat() * 0.035f),
                Color.parseColor("#FF7FF5EC"), Particle.SPARK
            )
        )
    }

    private var bubbleMusic = false
    private fun spawnBubble() {
        bubbleMusic = rnd.nextBoolean()
        particles.add(
            Particle(
                mx + mikuSize * 0.28f, my - mikuSize * 0.52f,
                0f, -dp(5f),
                0f, 1.8f, mikuSize * 0.17f, Color.parseColor("#FF39C5BB"), Particle.BUBBLE
            )
        )
    }

    // ---------------------------------------------------------------- v0.2 reactions

    /** Battery status update from the service. */
    fun onBattery(pct: Int, charging: Boolean) {
        val started = charging && !isCharging
        batteryPct = pct
        isCharging = charging
        if (started) {
            if (state != MikuState.HELD) {
                enter(MikuState.HAPPY)
                repeat(7) { spawnHeart(true) }
            }
            say(if (turkish) "Enerji doldu!" else "Charging! ♪", true)
            lowBatterySpoken = false
            host?.requestFrame()
        }
        if (charging && state == MikuState.SLEEP) enter(MikuState.IDLE)
        if (lowBattery() && !lowBatterySpoken) {
            lowBatterySpoken = true
            say(if (turkish) "Pil bitiyor..." else "Low battery...", true)
        }
        if (pct > 20 || charging) lowBatterySpoken = false
    }

    /** Shake detected: launch Miku into a fun FLUNG burst. */
    fun onShake() {
        if (state == MikuState.HELD) return
        val dir = if (rnd.nextBoolean()) 1f else -1f
        mvx = dir * dp(350f + rnd.nextFloat() * 650f)
        mvy = -dp(950f + rnd.nextFloat() * 450f)
        facingRight = dir > 0
        enter(MikuState.FLUNG)
        host?.requestFrame()
    }

    /** New notification: cheerful hop + HAPPY reaction with a floating ! / music bubble. */
    fun onNotification() {
        if (state == MikuState.HELD || state == MikuState.FLUNG || extras.game != null) return
        enter(MikuState.HAPPY)
        repeat(3) { spawnHeart(false) }
        spawnBubble()
        host?.requestFrame()
    }

    private fun applyTilt(dt: Float) {
        actualTiltSpeed = 0f
        if (!accelEnabled) { tiltVx = 0f; tiltVy = 0f; return }
        val dead = 3.6f
        val fx = if (abs(tiltX) > dead) tiltX else 0f
        val fy = if (abs(tiltY) > dead) tiltY else 0f
        when (state) {
            MikuState.FLUNG -> {
                mvx += fx * dp(45f) * dt
                mvy += fy * dp(45f) * dt
            }
            MikuState.IDLE, MikuState.WALK, MikuState.SLEEP -> {
                val k = min(1f, dt * 4f)
                tiltVx += (fx * dp(16f) - tiltVx) * k
                tiltVy += (fy * dp(16f) - tiltVy) * k
                if (abs(tiltVx) > 0.5f || abs(tiltVy) > 0.5f) {
                    if (state == MikuState.SLEEP && hypot(fx, fy) > 4.5f) enter(MikuState.IDLE)
                    val prevX = mx; val prevY = my
                    mx += tiltVx * dt
                    my += tiltVy * dt
                    clampMiku()
                    val movedX = mx - prevX; val movedY = my - prevY
                    actualTiltSpeed = hypot(movedX, movedY) / dt
                    if (abs(movedX) > dp(8f) * dt) facingRight = movedX > 0
                    if (actualTiltSpeed < dp(4f)) {
                        tiltVx *= 0.4f; tiltVy *= 0.4f
                    }
                }
            }
            else -> { tiltVx *= 0.8f; tiltVy *= 0.8f }
        }
    }

    private fun updateParticles(dt: Float) {
        val it = particles.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p.life += dt
            p.x += p.vx * dt; p.y += p.vy * dt
            if (p.kind == Particle.ZZZ) p.x += sin(p.life * 3f) * dp(6f) * dt
            if (p.life >= p.maxLife) it.remove()
        }
    }

    fun isCalm(): Boolean =
        (state == MikuState.IDLE || state == MikuState.SLEEP || focusSitting()) &&
            cvx == 0f && cvy == 0f && (particles.isEmpty() || state == MikuState.SLEEP) && !isUserInteracting() &&
            !leekActive && !speechVisible() && concertFx.isEmpty() && !concertActive

    /** Sitting quietly in the focus corner: only a slow breathing motion, so few frames are enough. */
    private fun focusSitting() = state == MikuState.FOCUS && focusArrived && pose == Pose.SIT

    /**
     * v0.7.0: delay until the next animation frame. Touches and fast action always run at full rate;
     * the calmer the scene (or the more the user wants to save battery), the longer the pause.
     */
    fun frameDelayMs(speed: String): Long {
        if (isUserInteracting()) return FRAME_MS
        val drifting = hasFullScreenEffects()
        val base = when {
            !isCalm() -> FRAME_MS
            drifting -> 40L
            state == MikuState.SLEEP || state == MikuState.FOCUS -> 66L
            else -> 40L
        }
        return when (speed) {
            Prefs.ANIM_SAVER -> maxOf(base * 2L, 66L)
            Prefs.ANIM_BALANCED -> maxOf(base * 3L / 2L, 50L)
            else -> base
        }
    }

    /** v0.7.0: Miku was switched off. Drop everything that is in progress so she comes back rested. */
    fun quiet() {
        cancelActiveInteractions()
        leekActive = false
        leekHeld = false
        concertActive = false
        danceForcedUntil = 0L
        forcedSteal = false
        musicActive = false
        mvx = 0f; mvy = 0f; cvx = 0f; cvy = 0f
        extras.clear()
        particles.clear()
        fx.clear()
        concertFx.clear()
        clearSpeech()
        enter(MikuState.IDLE)
    }

    // ---------------------------------------------------------------- drawing

    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val zPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val heartPath = Path()
    private val spriteRect = RectF()

    /** Draws Miku into her window whose top-left on screen is (winLeft, winTop). */
    fun drawMiku(canvas: Canvas, sprites: (Pose, Float) -> Bitmap?, winLeft: Float, winTop: Float) {
        val bmp = sprites(pose, mikuSize) ?: return
        val centerX = mx - winLeft
        val centerY = my - winTop + bob
        canvas.save()
        canvas.translate(centerX, centerY)
        canvas.rotate(rotation)
        val flip = if (facingRight) 1f else -1f
        // sprites mostly face the viewer; flip only the side-facing action poses for direction
        val directional = pose == Pose.WALK1 || pose == Pose.WALK2 || pose == Pose.PUSH || pose == Pose.GRAB || pose == Pose.FLUNG
        // v0.5.4: during a calm-idle glance Miku turns to look the other way
        val idleGlance = pose == Pose.IDLE && state == MikuState.IDLE && glanceUntil >= 0f
        val flipX = if (idleGlance) (if (glanceFacing) 1f else -1f) else flip
        canvas.scale(scaleX * (if (directional || idleGlance) flipX else 1f), scaleY)
        val half = mikuSize / 2f
        bmpPaint.alpha = 255
        spriteRect.set(-half, -half, half, half)
        val hat = if (partyHatToday && (wardrobe?.outfit?.hatIsAuto ?: true)) "party" else null
        wardrobe?.draw(canvas, spriteStyle, pose, mikuSize, behind = true, hat)
        canvas.drawBitmap(bmp, null, spriteRect, bmpPaint)
        wardrobe?.draw(canvas, spriteStyle, pose, mikuSize, behind = false, hat)
        canvas.restore()
        drawV5Front(canvas, winLeft, winTop) // v0.5.1: only crown, headphones and focus pill stay in Miku's window

        for (p in particles) {
            val frac = p.life / p.maxLife
            var a = (255 * (1f - frac)).toInt().coerceIn(0, 255)
            val px = p.x - winLeft; val py = p.y - winTop
            when (p.kind) {
                Particle.HEART -> {
                    particlePaint.color = p.color
                    particlePaint.alpha = a
                    drawHeart(canvas, px, py, p.size * (0.7f + 0.3f * (1f - frac)))
                }
                Particle.SPARK -> {
                    val tw = sin(frac * Math.PI.toFloat())
                    particlePaint.color = p.color
                    particlePaint.alpha = (255 * tw).toInt().coerceIn(0, 255)
                    drawSparkle(canvas, px, py, p.size * (0.6f + 0.6f * tw))
                }
                Particle.NOTE -> {
                    zPaint.color = p.color
                    zPaint.alpha = a
                    zPaint.textSize = p.size
                    canvas.drawText(p.note, px + sin(p.life * 5f) * dp(3f), py, zPaint)
                }
                Particle.BUBBLE -> {
                    a = if (frac < 0.7f) 255 else (255 * (1f - frac) / 0.3f).toInt().coerceIn(0, 255)
                    drawBubble(canvas, px, py, p.size, a)
                }
                else -> {
                    zPaint.color = p.color
                    zPaint.alpha = a
                    zPaint.textSize = p.size * (0.8f + frac * 0.6f)
                    canvas.drawText("z", px, py, zPaint)
                }
            }
        }
    }

    private val sparkPath = Path()
    private val glowColor = Color.parseColor("#FF39C5BB")
    private fun drawSparkle(canvas: Canvas, x: Float, y: Float, s: Float) {
        sparkPath.reset()
        sparkPath.moveTo(x, y - s * 1.6f)
        sparkPath.quadTo(x + s * 0.25f, y - s * 0.25f, x + s * 1.6f, y)
        sparkPath.quadTo(x + s * 0.25f, y + s * 0.25f, x, y + s * 1.6f)
        sparkPath.quadTo(x - s * 0.25f, y + s * 0.25f, x - s * 1.6f, y)
        sparkPath.quadTo(x - s * 0.25f, y - s * 0.25f, x, y - s * 1.6f)
        sparkPath.close()
        particlePaint.setShadowLayer(s * 0.8f, 0f, 0f, glowColor)
        canvas.drawPath(sparkPath, particlePaint)
        particlePaint.clearShadowLayer()
    }

    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private fun drawBubble(canvas: Canvas, x: Float, y: Float, r: Float, a: Int) {
        bubblePaint.style = Paint.Style.FILL
        bubblePaint.color = Color.argb((a * 0.85f).toInt(), 8, 20, 22)
        canvas.drawCircle(x, y, r, bubblePaint)
        bubblePaint.style = Paint.Style.STROKE
        bubblePaint.strokeWidth = r * 0.14f
        bubblePaint.color = Color.parseColor("#FF39C5BB")
        bubblePaint.alpha = a
        canvas.drawCircle(x, y, r, bubblePaint)
        bubblePaint.style = Paint.Style.FILL
        zPaint.color = Color.WHITE
        zPaint.alpha = a
        zPaint.textSize = r * 1.35f
        val fm = zPaint.fontMetrics
        canvas.drawText(if (bubbleMusic) "♪" else "!", x, y - (fm.ascent + fm.descent) / 2f, zPaint)
    }

    private fun drawHeart(canvas: Canvas, x: Float, y: Float, s: Float) {
        heartPath.reset()
        heartPath.moveTo(x, y + s * 0.9f)
        heartPath.cubicTo(x - s * 1.6f, y - s * 0.2f, x - s * 0.6f, y - s * 1.3f, x, y - s * 0.35f)
        heartPath.cubicTo(x + s * 0.6f, y - s * 1.3f, x + s * 1.6f, y - s * 0.2f, x, y + s * 0.9f)
        heartPath.close()
        canvas.drawPath(heartPath, particlePaint)
    }

    private val calendar = Calendar.getInstance()

    fun currentTimeText(is24h: Boolean, nowMs: Long = System.currentTimeMillis()): String {
        // v0.7.0: follow time zone changes (travel, manual change) without a restart
        calendar.timeZone = java.util.TimeZone.getDefault()
        calendar.timeInMillis = nowMs
        val h = if (is24h) calendar.get(Calendar.HOUR_OF_DAY) else {
            val hh = calendar.get(Calendar.HOUR); if (hh == 0) 12 else hh
        }
        val m = calendar.get(Calendar.MINUTE)
        return String.format(java.util.Locale.US, "%02d:%02d", h, m)
    }

    /** Hit test for touches inside the Miku window (window-local coords). */
    fun mikuHit(localX: Float, localY: Float, winLeft: Float, winTop: Float): Boolean {
        val x = localX + winLeft; val y = localY + winTop
        return abs(x - mx) <= mikuSize * 0.58f && abs(y - my) <= mikuSize * 0.60f
    }

    /** Generous hit test for the floating clock in screen (raw) coordinates. */
    fun clockHitScreen(rawX: Float, rawY: Float): Boolean {
        if (!clockEnabled) return false
        return abs(rawX - clockX) <= clockW * 0.58f && abs(rawY - clockY) <= clockH * 0.72f
    }

    /** True when a touch inside Miku's window actually belongs to the overlapping clock underneath. */
    fun prefersClockAt(rawX: Float, rawY: Float): Boolean {
        if (!clockHitScreen(rawX, rawY)) return false
        val dClock = hypot((rawX - clockX) / (clockW * 0.5f), (rawY - clockY) / (clockH * 0.5f))
        val dMiku = hypot((rawX - mx) / (mikuSize * 0.42f), (rawY - my) / (mikuSize * 0.46f))
        return dClock < dMiku
    }

    // ================================================================ v0.5.0 interactive features

    var effectMode = Prefs.EFFECT_AUTO
    var hourlyShowEnabled = true
    var lastHourlyShowKey = ""
    /** Epoch ms when the current focus session ends (0 = none). Kept in sync with Prefs by the host. */
    var focusEndMs = 0L
    val focusActive: Boolean get() = focusEndMs > System.currentTimeMillis()

    // ---- head pat
    var patting = false; private set
    private var patXpAt = 0L
    private var patHeartTimer = 0f
    private var patHapticTimer = 0f
    private var patSayTimer = 0f
    private var patIdleTimer = 0f

    // ---- concert
    var concertActive = false; private set
    private val concertDuration = 12f
    private var concertBeatTimer = 0f
    private var concertNoteTimer = 0f
    private var concertTime = 0f

    // ---- hourly mini show
    private var hourlyPhase = 0
    private var hourlyTargetX = 0f
    private var hourlyTargetY = 0f
    private var hourlyHour = 0

    // ---- sleepy poke
    private var sleepyReturnToSleep = true

    // ---- focus
    private var focusArrived = false

    // ---- level reward particles
    private class Fx(
        var x: Float, var y: Float, var vx: Float, var vy: Float,
        var rot: Float, val spin: Float, var life: Float, val maxLife: Float,
        val size: Float, val kind: Int, val color: Int, val phase: Float
    ) {
        companion object {
            const val PETAL = 0
            const val SNOW = 1
            const val SPARK = 2
            const val CNOTE = 3
            const val CSPARK = 4
        }
        var note = "♪"
    }
    private val fx = ArrayList<Fx>()
    private var fxSpawnTimer = 0f
    private var fxTime = 0f

    private fun wallMs() = System.currentTimeMillis()

    private fun busyWithUser() = state == MikuState.HELD || state == MikuState.FLUNG

    // ---------------------------------------------------------------- head pat

    /** True when a screen point is on the top ~40% of Miku's sprite. */
    fun isHeadArea(rawX: Float, rawY: Float): Boolean {
        val top = my - mikuSize * 0.58f
        val headBottom = my - mikuSize * 0.5f + mikuSize * 0.40f
        return rawY >= top && rawY <= headBottom && abs(rawX - mx) <= mikuSize * 0.58f
    }

    fun onPatStart() {
        if (busyWithUser()) return
        patting = true
        patHeartTimer = 0f
        patHapticTimer = 0f
        patSayTimer = 0.25f
        patIdleTimer = 0f
        timeSinceInteraction = 0f
        if (state != MikuState.CONCERT) {
            // settle into a happy pose without moving
            if (state != MikuState.HAPPY) enter(MikuState.HAPPY)
        }
        val now = SystemClockUp()
        if (now - patXpAt > 3000L) {
            patXpAt = now
            addFriendship(3)
        }
        host?.onHaptic(HAPTIC_TICK)
        host?.requestFrame()
    }

    /** Finger keeps rubbing; keeps the pat session alive. */
    fun onPatMove() {
        if (!patting) return
        patIdleTimer = 0f
        timeSinceInteraction = 0f
    }

    fun onPatEnd() {
        if (!patting) return
        patting = false
        if (state == MikuState.HAPPY) stateTime = 1.2f // short happy finish
        host?.requestFrame()
    }

    private fun updatePat(dt: Float) {
        if (!patting) return
        patIdleTimer += dt
        if (patIdleTimer > 1.4f || busyWithUser()) { onPatEnd(); return }
        patHeartTimer -= dt
        if (patHeartTimer <= 0f) {
            patHeartTimer = 0.28f
            val side = if (rnd.nextBoolean()) 1f else -1f
            particles.add(
                Particle(
                    mx + side * mikuSize * (0.18f + rnd.nextFloat() * 0.22f),
                    my - mikuSize * (0.38f + rnd.nextFloat() * 0.08f),
                    side * dp(5f + rnd.nextFloat() * 6f), -dp(20f + rnd.nextFloat() * 10f),
                    0f, 1.2f, dp(3.5f + rnd.nextFloat() * 2f), Color.parseColor("#FFFF8FC4"), Particle.HEART
                )
            )
        }
        patHapticTimer -= dt
        if (patHapticTimer <= 0f) {
            patHapticTimer = 0.45f
            host?.onHaptic(HAPTIC_TICK)
        }
        patSayTimer -= dt
        if (patSayTimer <= 0f) {
            patSayTimer = 3.2f
            say(pick(
                listOf("Mmm, thank you! ♥", "Ehehe, keep going!", "So cozy~", "Almost as good as leeks!"),
                listOf("Mmm, teşekkürler! ♥", "Ehehe, devam et!", "Çok güzel~", "Pırasa kadar güzel!")
            ), true)
        }
    }

    // ---------------------------------------------------------------- concert

    fun startConcert() {
        if (busyWithUser()) return
        stopGame()
        timeSinceInteraction = 0f
        if (concertActive) { concertTime = 0f; return } // restart the show
        concertActive = true
        concertTime = 0f
        concertBeatTimer = 0f
        concertNoteTimer = 0.2f
        if (patting) patting = false
        enter(MikuState.CONCERT)
        addFriendship(4)
        say(if (turkish) "Konser zamanı! ♪" else "Concert time! ♪", true)
        host?.onHaptic(HAPTIC_HAPPY)
        host?.requestFrame()
    }

    fun stopConcert() {
        if (!concertActive) return
        concertActive = false
        if (state == MikuState.CONCERT) enter(MikuState.HAPPY)
        host?.requestFrame()
    }

    /** Settings quick action: start, or stop if already running. */
    fun toggleConcert() {
        if (concertActive) stopConcert() else startConcert()
    }

    /** Double-shake of the wrist. */
    fun onDoubleShake() {
        if (concertActive) { concertTime = 0f; return }
        startConcert()
    }

    private fun updateConcert(dt: Float) {
        concertTime += dt
        if (concertTime >= concertDuration || leekActive) {
            concertActive = false
            enter(if (leekActive) MikuState.CHASE_LEEK else MikuState.IDLE)
            return
        }
        // glide to the center-ish area
        val tx = cx
        val ty = cy + safeR * 0.06f
        if (hypot(tx - mx, ty - my) > dp(3f)) moveToward(tx, ty, dt, walkSpeed() * 2.2f)
        val beat = 0.42f
        val t = concertTime / beat
        val ph = t - t.toInt()
        val step = t.toInt()
        bobY = -sin(ph * Math.PI.toFloat()) * mikuSize * 0.16f
        pose = when (step % 4) {
            0 -> Pose.HAPPY
            1 -> Pose.WALK1
            2 -> Pose.HAPPY
            else -> Pose.WALK2
        }
        facingRight = (step / 2) % 2 == 0
        concertRot = sin(t * Math.PI.toFloat()) * 13f
        concertBeatTimer -= dt
        if (concertBeatTimer <= 0f) {
            concertBeatTimer = beat
            host?.onHaptic(HAPTIC_TICK)
        }
        concertNoteTimer -= dt
        if (concertNoteTimer <= 0f) {
            concertNoteTimer = 0.38f + rnd.nextFloat() * 0.2f
            spawnNote()
            if (rnd.nextBoolean()) spawnSparkle()
        }
    }
    private var concertRot = 0f

    // ---------------------------------------------------------------- hourly mini show

    private fun hourKeyNow(cal: Calendar): String = String.format(
        java.util.Locale.US, "%04d-%02d-%02d-%02d",
        cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH), cal.get(Calendar.HOUR_OF_DAY)
    )

    private fun checkHourlyShow() {
        if (!hourlyShowEnabled) return
        val cal = wallClock()
        if (cal.get(Calendar.MINUTE) != 0) return
        val key = hourKeyNow(cal)
        if (key == lastHourlyShowKey) return
        lastHourlyShowKey = key
        host?.onHourlyShow(key)
        if (busyWithUser() || leekActive || concertActive || patting || extras.game != null) return
        startHourlyShow(cal.get(Calendar.HOUR_OF_DAY))
    }

    private fun startHourlyShow(hour: Int) {
        hourlyHour = hour
        hourlyPhase = 0
        if (clockEnabled) {
            // stand beside the floating clock, on the side with more room
            val side = if (clockX > cx) -1f else 1f
            hourlyTargetX = clockX + side * (clockHalfW() + mikuHalfW() * 1.15f)
            hourlyTargetY = clockY + clockHalfH() + mikuHalfH() * 0.55f
        } else {
            hourlyTargetX = cx
            hourlyTargetY = cy + safeR * 0.38f
        }
        val p = clampBox(hourlyTargetX, hourlyTargetY, allowedRadius(mikuHalfW(), mikuHalfH()), mikuHalfW(), mikuHalfH())
        hourlyTargetX = p[0]; hourlyTargetY = p[1]
        enter(MikuState.HOURLY_SHOW)
    }

    private fun updateHourlyShow(dt: Float) {
        if (hourlyPhase == 0) {
            walkPose()
            bobY = -abs(sin(animTime * 18f)) * mikuSize * 0.05f
            hourlyShowRot = sin(animTime * 18f) * 5f
            if (moveToward(hourlyTargetX, hourlyTargetY, dt, walkSpeed() * 2.6f) || stateTime > 3.5f) {
                hourlyPhase = 1
                stateTime = 0f
                facingRight = if (clockEnabled) clockX > mx else true
                repeat(5) { spawnSparkle() }
                host?.onHaptic(HAPTIC_LIGHT)
                say(String.format(java.util.Locale.US, if (turkish) "Saat %02d:00! ♪" else "It's %02d:00! ♪", hourlyHour), true)
            }
            return
        }
        // ~4 s celebratory wave / hop
        val t = stateTime
        pose = if (((t / 0.5f).toInt() % 2) == 0) Pose.HAPPY else Pose.POKE
        bobY = -abs(sin(t * 5.2f)) * mikuSize * 0.12f
        hourlyShowRot = sin(t * 5.2f) * 7f
        spawnTimer -= dt
        if (spawnTimer <= 0f && t < 3.4f) { spawnSparkle(); spawnTimer = 0.35f }
        if (t > 4f) enter(MikuState.IDLE)
    }
    private var hourlyShowRot = 0f

    // ---------------------------------------------------------------- sleepy night poke

    private fun sleepyPoke() {
        sleepyReturnToSleep = true
        enter(MikuState.SLEEPY_POKE)
        say(pick(
            listOf("5 more minutes...", "Mmm... so sleepy...", "Zzz... dreaming of leeks..."),
            listOf("5 dakika daha...", "Hımm... uykum var...", "Zzz... pırasa rüyası...")
        ), true)
        host?.onHaptic(HAPTIC_TICK)
    }

    private fun updateSleepyPoke(dt: Float) {
        val t = stateTime
        pose = if (t < 1.3f) Pose.SIT else Pose.SLEEP
        // gentle stretch then settle
        val stretch = sin((t / 1.3f).coerceAtMost(1f) * Math.PI.toFloat())
        bobY = -stretch * mikuSize * 0.05f
        sleepyRot = sin(t * 6f) * 3.5f * (1f - t / 2.5f).coerceAtLeast(0f)
        sleepySy = 1f + stretch * 0.05f
        if (t > 2.5f) {
            if (sleepyReturnToSleep) goSleep() else enter(MikuState.IDLE)
        }
    }
    private var sleepyRot = 0f
    private var sleepySy = 1f

    // ================================================================ v0.7.0 fun extras

    /** Games, fireworks and banners; drawn in the full-screen effects window. */
    val extras = FunLayer(this, density, rnd)
    var tricksEnabled = true
    var specialDaysEnabled = true
        set(value) { field = value; if (!value) partyHatToday = false }
    var lastSpecialDay = 0
    var partyHatToday = false; private set
    /** Accessories; null only in unit tests, which have no pictures. */
    var wardrobe: CosmeticRenderer? = null
    /** Drawing style on screen, needed to place the accessories. */
    var spriteStyle = Prefs.STYLE_SHIMEJI

    /**
     * How far her window moves up with a jump. Tall hats would be cut off at the window's edge
     * otherwise; without a hat the window stays put, which is one window update less per frame.
     */
    fun windowBob(): Float =
        if (wardrobe?.wears(CosmeticSlot.HAT) == true || partyHatToday) bob else 0f
    private var gameCheer = 0f

    private fun updateExtras(dt: Float) {
        if (gameCheer > 0f) gameCheer -= dt
        val points = extras.update(dt)
        if (points > 0) {
            gameCheer = 0.35f
            repeat(min(points, 3)) { spawnHeart(true) }
            host?.onHaptic(if (points > 1) HAPTIC_LIGHT else HAPTIC_TICK)
        }
        extras.finished?.let { finishGame(it) }
        // after being carried, thrown or poked she goes on playing
        if (extras.game != null && !busyWithUser() && !patting &&
            state != MikuState.GAME && state != MikuState.POKE
        ) enter(MikuState.GAME)
    }

    /** Hide and seek puts her outside the screen on purpose. */
    fun isHidingInGame(): Boolean = state == MikuState.GAME && extras.game === extras.hide

    /** Quick action: starts a mini game (one of [MiniGame.KINDS]); anything else ends the running one. */
    fun playGame(kind: String) {
        cancelActiveInteractions()
        if (concertActive) stopConcert()
        leekActive = false
        leekHeld = false
        timeSinceInteraction = 0f
        if (!extras.startGame(kind)) { stopGame(); return }
        fitGame()
        extras.startGame(kind) // laid out for the size she plays in
        mvx = 0f; mvy = 0f
        enter(MikuState.GAME)
        host?.requestFrame()
    }

    fun stopGame() {
        if (extras.game == null) return
        extras.stopGame()
        if (state == MikuState.GAME) enter(MikuState.IDLE)
        fitGame()
    }

    /** Finger down on Miku's window. True when the running game used the touch. */
    fun onGameTouch(x: Float, y: Float): Boolean {
        val g = extras.game ?: return false
        val before = extras.hide.found
        if (!extras.touch(x, y)) return false
        if (g === extras.hide && extras.hide.found > before) {
            repeat(6) { spawnHeart(true) }
            host?.onHaptic(HAPTIC_HAPPY)
        }
        host?.requestFrame()
        return true
    }

    private fun finishGame(g: MiniGame) {
        fitGame()
        if (state == MikuState.GAME) enter(MikuState.IDLE)
        val score = g.score
        if (score <= 0) return
        val best = host?.gameBest(g.kind) ?: 0
        val record = score > best
        if (record) host?.onGameBest(g.kind, score)
        extras.showBanner(
            when {
                record -> if (turkish) "Yeni rekor: $score puan!" else "New record: $score points!"
                turkish -> "$score puan! Rekorun $best"
                else -> "$score points! Your best is $best"
            }, 4.5f
        )
        if (record) extras.party(2.5f) else extras.confetti(mx, my, 24)
        addFriendship((score / 4).coerceIn(1, 10))
        host?.onHaptic(HAPTIC_HAPPY)
        if (!busyWithUser()) enter(MikuState.HAPPY)
    }

    // ---- special days

    internal fun checkSpecialDay(cal: Calendar) {
        val day = if (specialDaysEnabled) SpecialDays.of(cal) else null
        partyHatToday = day != null
        if (day == null) return
        val key = SpecialDays.dayKey(cal)
        if (key == lastSpecialDay || busyWithUser() || patting || focusActive || extras.game != null) return
        lastSpecialDay = key
        host?.onSpecialDay(key)
        concertActive = false
        enter(MikuState.HAPPY)
        repeat(6) { spawnHeart(true) }
        extras.showBanner(SpecialDays.greeting(day, cal.get(Calendar.YEAR), turkish), 6f)
        extras.party(6f)
        host?.onHaptic(HAPTIC_HAPPY)
    }

    // ---- fortune

    fun tellFortune() {
        if (busyWithUser() || extras.game != null) return
        timeSinceInteraction = 0f
        if (concertActive) stopConcert()
        enter(MikuState.HAPPY)
        repeat(8) { spawnSparkle() }
        extras.showBanner(
            pick(
                listOf(
                    "Great luck: today is your leek day!", "Good luck: a song you love will find you.",
                    "Good luck: say yes to one new thing.", "Small luck: take a short walk.",
                    "Small luck: drink some water first.", "Great luck: finish it today, it will work!",
                    "Good luck: someone is thinking of you.", "Small luck: rest your eyes for a minute.",
                    "Lucky number: 39, of course!", "Great luck: your next idea is the good one."
                ),
                listOf(
                    "Büyük şans: bugün pırasa günün!", "İyi şans: sevdiğin bir şarkı seni bulacak.",
                    "İyi şans: yeni bir şeye evet de.", "Küçük şans: kısa bir yürüyüş yap.",
                    "Küçük şans: önce biraz su iç.", "Büyük şans: bugün bitir, olacak!",
                    "İyi şans: biri seni düşünüyor.", "Küçük şans: gözlerini bir dakika dinlendir.",
                    "Şanslı sayın: tabii ki 39!", "Büyük şans: sıradaki fikrin iyi olan."
                )
            ), 4.5f
        )
        host?.onHaptic(HAPTIC_LIGHT)
        host?.requestFrame()
    }

    // ---- tricks

    private enum class Trick { FLIP, SPIN, MOONWALK }
    private var trick = Trick.FLIP
    private var trickRot = 0f
    private var trickSx = 1f
    private var trickBaseY = 0f
    private var trickDir = 1f

    /** Quick action. */
    fun showTrick() {
        if (busyWithUser() || extras.game != null) return
        timeSinceInteraction = 0f
        if (concertActive) stopConcert()
        startTrick()
        host?.requestFrame()
    }

    private fun startTrick() {
        trick = Trick.values()[rnd.nextInt(3)]
        trickRot = 0f
        trickSx = 1f
        trickBaseY = my
        trickDir = if (mx > cx) -1f else 1f
        enter(MikuState.TRICK)
    }

    private fun updateTrick(dt: Float) {
        val length = when (trick) { Trick.FLIP -> 0.95f; Trick.SPIN -> 1.3f; Trick.MOONWALK -> 2.4f }
        val t = (stateTime / length).coerceIn(0f, 1f)
        when (trick) {
            Trick.FLIP -> {
                // real jump: her window moves along, so nothing is cut off at its edge
                pose = Pose.FLUNG
                facingRight = trickDir > 0f
                trickRot = trickDir * 360f * t * t * (3f - 2f * t)
                my = trickBaseY - sin(t * Math.PI.toFloat()) * mikuSize * 0.55f
                clampMiku()
            }
            Trick.SPIN -> {
                pose = Pose.HAPPY
                val turn = cos(t * 3f * 2f * Math.PI.toFloat())
                trickSx = if (abs(turn) < 0.06f) 0.06f else turn
                bobY = -sin(t * Math.PI.toFloat()) * mikuSize * 0.05f
            }
            Trick.MOONWALK -> {
                // glides one way while facing the other
                walkPose()
                facingRight = trickDir < 0f
                mx += trickDir * dp(34f) * dt
                clampMiku()
                trickRot = -trickDir * 5f
            }
        }
        if (t >= 1f) {
            trickRot = 0f
            trickSx = 1f
            if (trick == Trick.FLIP) { my = trickBaseY; clampMiku(); squash = 1f }
            if (rnd.nextFloat() < 0.5f) repeat(3) { spawnSparkle() }
            enter(MikuState.IDLE)
        }
    }

    // ---------------------------------------------------------------- focus buddy

    /** Host tells the controller about the persisted focus end time. */
    fun setFocusEnd(endMs: Long) {
        focusEndMs = endMs
        focusArrived = false
        if (focusActive) {
            if (!busyWithUser() && !leekActive && !concertActive &&
                (state == MikuState.IDLE || state == MikuState.WALK || state == MikuState.SLEEP || state == MikuState.DANCE || state == MikuState.WAVE)
            ) enter(MikuState.FOCUS)
        } else if (state == MikuState.FOCUS) {
            enter(MikuState.IDLE)
        }
        host?.requestFrame()
    }

    private fun focusSpot(): FloatArray {
        val fx0 = if (roundScreen) cx + safeR * 0.40f else screenW - insetRight - mikuSize * 0.6f
        val fy0 = if (roundScreen) cy + safeR * 0.42f else screenH - insetBottom - mikuSize * 0.7f
        val p = clampBox(fx0, fy0, allowedRadius(mikuHalfW(), mikuHalfH()), mikuHalfW(), mikuHalfH())
        return p
    }

    /** Ends the focus session once its time is up. Also called by the service's alarm while the screen is off. */
    fun checkFocusEnd() {
        if (focusEndMs == 0L) return
        if (wallMs() < focusEndMs) return
        focusEndMs = 0L
        host?.onFocusEnded()
        if (!busyWithUser()) {
            enter(MikuState.HAPPY)
            repeat(6) { spawnHeart(true) }
            repeat(7) { spawnSparkle() }
        }
        host?.onHaptic(HAPTIC_HAPPY)
        addFriendship(10)
        say(if (turkish) "Mola vakti! Harika çalıştın!" else "Break time! Great focus!", true)
    }

    private fun updateFocus(dt: Float) {
        if (!focusActive) { enter(MikuState.IDLE); return }
        if (leekActive) { enter(MikuState.CHASE_LEEK); return }
        val spot = focusSpot()
        if (!focusArrived) {
            walkPose()
            bobY = -abs(sin(animTime * 16f)) * mikuSize * 0.04f
            focusRot = sin(animTime * 16f) * 5f
            if (moveToward(spot[0], spot[1], dt, walkSpeed() * 1.8f) || stateTime > 6f) {
                focusArrived = true
                facingRight = false
            }
            return
        }
        // gently drift back if dragged/poked away
        if (hypot(spot[0] - mx, spot[1] - my) > mikuSize * 0.35f) {
            walkPose()
            moveToward(spot[0], spot[1], dt, walkSpeed())
            focusRot = sin(animTime * 16f) * 5f
            return
        }
        pose = Pose.SIT
        bobY = sin(animTime * 1.6f) * mikuSize * 0.012f
        focusRot = sin(animTime * 1.3f) * 2.5f
        focusSy = 1f + sin(animTime * 1.6f) * 0.015f
    }
    private var focusRot = 0f
    private var focusSy = 1f

    /** Remaining focus time as MM:SS, or null when inactive. */
    fun focusRemainingText(): String? {
        if (!focusActive) return null
        val rem = ((focusEndMs - wallMs() + 999L) / 1000L).coerceAtLeast(0L)
        return String.format(java.util.Locale.US, "%02d:%02d", rem / 60L, rem % 60L)
    }

    // ---------------------------------------------------------------- step milestones

    fun onStepMilestone(count: Int) {
        if (!busyWithUser() && !leekActive) {
            enter(MikuState.HAPPY)
            stateTime = -0.0f
        }
        repeat(8) { spawnSparkle() }
        repeat(3) { spawnHeart(false) }
        host?.onHaptic(HAPTIC_HAPPY)
        addFriendship(5)
        say(if (turkish) "$count adım! Harikasın!" else "$count steps! You rock!", true)
        host?.requestFrame()
    }

    // ---------------------------------------------------------------- level rewards drawing

    /** Resolves the effect layers for the current mode: [sparkles, sakura, stars, snow, crown, headphones]. */
    private fun effectLayers(): BooleanArray {
        val out = BooleanArray(6)
        when (effectMode) {
            Prefs.EFFECT_OFF -> {}
            Prefs.EFFECT_SAKURA -> out[1] = true
            Prefs.EFFECT_STARS -> out[2] = true
            Prefs.EFFECT_SNOW -> out[3] = true
            Prefs.EFFECT_CROWN -> out[4] = true
            Prefs.EFFECT_HEADPHONES -> out[5] = true
            else -> {
                val lv = Prefs.friendshipLevel(friendshipXp)
                when {
                    lv <= 2 -> out[0] = true
                    lv <= 4 -> out[1] = true
                    lv <= 7 -> out[2] = true
                    lv <= 11 -> { out[5] = true; out[2] = true }
                    else -> { out[4] = true; out[1] = true; out[2] = true }
                }
            }
        }
        return out
    }

    /** v0.5.1: particles live in screen coordinates and drift across the whole round screen. */
    private fun spawnFx(kind: Int) {
        val d = min(screenW, screenH)
        if (!roundScreen) { spawnFxRect(kind, d); return }
        when (kind) {
            Fx.PETAL -> fx.add(
                Fx(
                    cx - safeR * 0.9f + rnd.nextFloat() * safeR * 1.5f, cy - safeR - dp(6f) - rnd.nextFloat() * safeR * 0.25f,
                    dp(9f + rnd.nextFloat() * 10f), dp(17f + rnd.nextFloat() * 9f),
                    rnd.nextFloat() * 360f, (rnd.nextFloat() - 0.5f) * 200f,
                    0f, 9f + rnd.nextFloat() * 3f, d * (0.020f + rnd.nextFloat() * 0.010f), Fx.PETAL,
                    if (rnd.nextBoolean()) Color.parseColor("#FFFFB7D5") else Color.parseColor("#FFFF9CC4"), rnd.nextFloat() * 6.28f
                )
            )
            Fx.SNOW -> fx.add(
                Fx(
                    cx - safeR + rnd.nextFloat() * safeR * 2f, cy - safeR - dp(6f) - rnd.nextFloat() * safeR * 0.2f,
                    (rnd.nextFloat() - 0.5f) * dp(5f), dp(13f + rnd.nextFloat() * 8f),
                    rnd.nextFloat() * 360f, (rnd.nextFloat() - 0.5f) * 50f,
                    0f, 11f + rnd.nextFloat() * 3f, d * (0.016f + rnd.nextFloat() * 0.010f), Fx.SNOW,
                    Color.parseColor("#FFEAF8FF"), rnd.nextFloat() * 6.28f
                )
            )
            else -> {
                val p = randomPointInside(safeR * 0.92f)
                fx.add(
                    Fx(
                        p[0], p[1],
                        0f, -dp(3f), 0f, 0f,
                        0f, 0.9f + rnd.nextFloat() * 0.5f, d * (0.014f + rnd.nextFloat() * 0.010f), Fx.SPARK,
                        Color.parseColor("#FFB8F3EE"), 0f
                    )
                )
            }
        }
    }

    /** v0.6.0: rectangular screens -> particles span the full screen width and fall from the top edge. */
    private fun spawnFxRect(kind: Int, d: Float) {
        val w = screenW
        when (kind) {
            Fx.PETAL -> fx.add(
                Fx(
                    rnd.nextFloat() * w, -dp(6f) - rnd.nextFloat() * dp(40f),
                    dp(9f + rnd.nextFloat() * 10f), dp(17f + rnd.nextFloat() * 9f),
                    rnd.nextFloat() * 360f, (rnd.nextFloat() - 0.5f) * 200f,
                    0f, 9f + rnd.nextFloat() * 3f, d * (0.020f + rnd.nextFloat() * 0.010f), Fx.PETAL,
                    if (rnd.nextBoolean()) Color.parseColor("#FFFFB7D5") else Color.parseColor("#FFFF9CC4"), rnd.nextFloat() * 6.28f
                )
            )
            Fx.SNOW -> fx.add(
                Fx(
                    rnd.nextFloat() * w, -dp(6f) - rnd.nextFloat() * dp(40f),
                    (rnd.nextFloat() - 0.5f) * dp(5f), dp(13f + rnd.nextFloat() * 8f),
                    rnd.nextFloat() * 360f, (rnd.nextFloat() - 0.5f) * 50f,
                    0f, 11f + rnd.nextFloat() * 3f, d * (0.016f + rnd.nextFloat() * 0.010f), Fx.SNOW,
                    Color.parseColor("#FFEAF8FF"), rnd.nextFloat() * 6.28f
                )
            )
            else -> fx.add(
                Fx(
                    dp(8f) + rnd.nextFloat() * max(w - dp(16f), 1f), dp(8f) + rnd.nextFloat() * max(screenH - dp(16f), 1f),
                    0f, -dp(3f), 0f, 0f,
                    0f, 0.9f + rnd.nextFloat() * 0.5f, d * (0.014f + rnd.nextFloat() * 0.010f), Fx.SPARK,
                    Color.parseColor("#FFB8F3EE"), 0f
                )
            )
        }
    }

    private fun spawnConcertFx(note: Boolean) {
        val d = min(screenW, screenH)
        val colors = intArrayOf(Color.parseColor("#FF39C5BB"), Color.parseColor("#FFFF6FA8"), Color.parseColor("#FFB388FF"))
        val p = randomPointInside(safeR * 0.9f)
        val rect = !roundScreen
        val f = Fx(
            if (rect) rnd.nextFloat() * screenW else p[0],
            if (rect) screenH * (0.78f + rnd.nextFloat() * 0.2f) else cy + safeR * (0.55f + rnd.nextFloat() * 0.35f),
            (rnd.nextFloat() - 0.5f) * dp(10f), -dp(22f + rnd.nextFloat() * 16f),
            0f, 0f,
            0f, 2.6f + rnd.nextFloat() * 1.2f,
            if (note) d * (0.045f + rnd.nextFloat() * 0.02f) else d * (0.016f + rnd.nextFloat() * 0.012f),
            if (note) Fx.CNOTE else Fx.CSPARK, colors[rnd.nextInt(3)], rnd.nextFloat() * 6.28f
        )
        if (note) f.note = if (rnd.nextBoolean()) "♪" else "♫"
        // start anywhere vertically sometimes so the screen fills quickly
        if (rnd.nextBoolean()) f.y = if (rect) rnd.nextFloat() * screenH else p[1]
        concertFx.add(f)
    }
    private val concertFx = ArrayList<Fx>()

    private fun updateFx(dt: Float) {
        fxTime += dt
        val L = effectLayers()
        val subtleAuto = effectMode == Prefs.EFFECT_AUTO && Prefs.friendshipLevel(friendshipXp) <= 2
        fxSpawnTimer -= dt
        if (fxSpawnTimer <= 0f) {
            if (L[1] && fx.count { it.kind == Fx.PETAL } < 16) spawnFx(Fx.PETAL)
            if (L[3] && fx.count { it.kind == Fx.SNOW } < 20) spawnFx(Fx.SNOW)
            if (L[0] && fx.count { it.kind == Fx.SPARK } < 3) spawnFx(Fx.SPARK)
            fxSpawnTimer = when {
                L[1] || L[3] -> 0.42f
                subtleAuto -> 1.6f + rnd.nextFloat() * 1.6f
                else -> 0.6f
            }
        }
        val it = fx.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p.life += dt
            p.x += (p.vx + sin(p.life * 2.2f + p.phase) * dp(7f)) * dt
            p.y += p.vy * dt
            p.rot += p.spin * dt
            // drop particles that are no longer part of the active effect
            val keep = when (p.kind) { Fx.PETAL -> L[1]; Fx.SNOW -> L[3]; else -> L[0] }
            val leftScreen = if (roundScreen)
                p.y > cy + safeR + dp(12f) || hypot(p.x - cx, p.y - cy) > safeR + dp(30f) && p.life > 1f
            else
                p.y > screenH + dp(12f) || (p.x < -dp(30f) || p.x > screenW + dp(30f)) && p.life > 1f
            if (p.life >= p.maxLife || !keep || leftScreen) it.remove()
        }
        // concert notes / sparkles across the whole screen
        if (concertActive) {
            concertFxTimer -= dt
            if (concertFxTimer <= 0f) {
                concertFxTimer = 0.22f + rnd.nextFloat() * 0.12f
                spawnConcertFx(rnd.nextFloat() < 0.55f)
            }
        }
        val ci = concertFx.iterator()
        while (ci.hasNext()) {
            val p = ci.next()
            p.life += dt
            p.x += (p.vx + sin(p.life * 3f + p.phase) * dp(9f)) * dt
            p.y += p.vy * dt
            if (p.life >= p.maxLife || (!concertActive && p.life > 0.6f)) ci.remove()
        }
    }
    private var concertFxTimer = 0f


    private val fxPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fxStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val fxPath = Path()
    private val concertPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun fxAlpha(p: Fx): Int {
        val f = p.life / p.maxLife
        val a = when {
            f < 0.15f -> f / 0.15f
            f > 0.75f -> (1f - f) / 0.25f
            else -> 1f
        }
        return (255f * a.coerceIn(0f, 1f)).toInt()
    }

    private fun drawPetal(canvas: Canvas, s: Float) {
        fxPath.reset()
        fxPath.moveTo(0f, -s)
        fxPath.cubicTo(s * 0.9f, -s * 0.6f, s * 0.8f, s * 0.6f, 0f, s)
        fxPath.cubicTo(-s * 0.8f, s * 0.6f, -s * 0.9f, -s * 0.6f, 0f, -s)
        fxPath.close()
        canvas.drawPath(fxPath, fxPaint)
        // tiny notch
    }

    private fun drawSnowflake(canvas: Canvas, s: Float, alpha: Int) {
        fxStroke.color = Color.parseColor("#FFEAF8FF")
        fxStroke.alpha = alpha
        fxStroke.strokeWidth = (s * 0.22f).coerceAtLeast(dp(0.8f))
        for (i in 0 until 6) {
            canvas.save()
            canvas.rotate(i * 60f)
            canvas.drawLine(0f, 0f, 0f, -s, fxStroke)
            canvas.drawLine(0f, -s * 0.55f, s * 0.28f, -s * 0.82f, fxStroke)
            canvas.drawLine(0f, -s * 0.55f, -s * 0.28f, -s * 0.82f, fxStroke)
            canvas.restore()
        }
    }

    private fun drawStar4(canvas: Canvas, x: Float, y: Float, s: Float, paint: Paint) {
        fxPath.reset()
        fxPath.moveTo(x, y - s)
        fxPath.quadTo(x + s * 0.18f, y - s * 0.18f, x + s, y)
        fxPath.quadTo(x + s * 0.18f, y + s * 0.18f, x, y + s)
        fxPath.quadTo(x - s * 0.18f, y + s * 0.18f, x - s, y)
        fxPath.quadTo(x - s * 0.18f, y - s * 0.18f, x, y - s)
        fxPath.close()
        canvas.drawPath(fxPath, paint)
    }

    /** v0.5.1: Miku's own window keeps only the crown, headphones and the focus timer pill. */
    private fun drawV5Front(canvas: Canvas, winLeft: Float, winTop: Float) {
        val L = effectLayers()
        val asleep = pose == Pose.SLEEP
        if (!asleep && state != MikuState.FLUNG) {
            // the level rewards give way to a hat the user picked
            if (wardrobe?.outfit?.hatIsAuto ?: true) {
                if (L[5]) drawHeadphones(canvas, winLeft, winTop)
                if (L[4] && !partyHatToday) drawCrown(canvas, winLeft, winTop)
            }
        }
        val ft = focusRemainingText()
        if (ft != null && state != MikuState.HELD && state != MikuState.FLUNG) drawFocusPill(canvas, winLeft, winTop, ft)
    }

    /** v0.5.1: true when the full-screen effects layer has something to draw. */
    fun hasFullScreenEffects(): Boolean = extras.busy || concertActive || fx.isNotEmpty() || concertFx.isNotEmpty() || effectLayers()[2]

    private val screenClip = Path()
    private val concertColors = intArrayOf(
        Color.parseColor("#FF39C5BB"), Color.parseColor("#FFFF6FA8"), Color.parseColor("#FFB388FF")
    )
    private val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    /**
     * v0.5.1: draws concert visuals and drifting level-reward particles across the whole round screen.
     * The canvas is in screen coordinates (full-screen, touch-pass-through EffectsOverlayView).
     */
    fun drawFullScreenEffects(canvas: Canvas) {
        val R = min(screenW, screenH) / 2f
        canvas.save()
        if (roundScreen) {
            screenClip.reset()
            screenClip.addCircle(cx, cy, R, Path.Direction.CW)
            canvas.clipPath(screenClip)
        }
        val L = effectLayers()
        if (concertActive) drawConcertFullScreen(canvas, R)

        // drifting sakura / snow / subtle sparkles
        for (p in fx) {
            val a = fxAlpha(p)
            canvas.save()
            canvas.translate(p.x, p.y)
            canvas.rotate(p.rot)
            when (p.kind) {
                Fx.PETAL -> {
                    fxPaint.color = p.color; fxPaint.alpha = (a * 0.92f).toInt()
                    drawPetal(canvas, p.size)
                }
                Fx.SNOW -> drawSnowflake(canvas, p.size, (a * 0.9f).toInt())
                else -> {
                    val tw = sin(p.life / p.maxLife * Math.PI.toFloat())
                    fxPaint.color = p.color; fxPaint.alpha = (230 * tw).toInt().coerceIn(0, 255)
                    drawStar4(canvas, 0f, 0f, p.size * (0.6f + 0.6f * tw), fxPaint)
                }
            }
            canvas.restore()
        }
        if (L[2]) {
            drawStarHalo(canvas, 0f, 0f, subtle = L[5])
            drawAmbientStars(canvas)
        }
        if (extras.busy) extras.draw(canvas)
        canvas.restore()
    }

    private fun drawAmbientStars(canvas: Canvas) {
        val d = min(screenW, screenH)
        if (!roundScreen) {
            for (i in 0 until 10) {
                val x = screenW * (((i * 37) % 10) + 0.5f) / 10f
                val y = screenH * (((i * 61) % 10) + 0.5f) / 10f
                val tw = 0.5f + 0.5f * sin(fxTime * 2.3f + i * 1.3f)
                fxPaint.color = if (i % 2 == 0) Color.parseColor("#FFFFE6A3") else Color.parseColor("#FFB8F3EE")
                fxPaint.alpha = (40 + 120 * tw).toInt()
                drawStar4(canvas, x, y, d * 0.012f * (0.6f + 0.5f * tw), fxPaint)
            }
            return
        }
        for (i in 0 until 7) {
            val ang = i * 2.39996f + 0.7f
            val rr = safeR * (0.55f + 0.38f * ((i * 37) % 10) / 10f)
            val x = cx + cos(ang) * rr
            val y = cy + sin(ang) * rr
            val tw = 0.5f + 0.5f * sin(fxTime * 2.3f + i * 1.3f)
            fxPaint.color = if (i % 2 == 0) Color.parseColor("#FFFFE6A3") else Color.parseColor("#FFB8F3EE")
            fxPaint.alpha = (40 + 120 * tw).toInt()
            drawStar4(canvas, x, y, d * 0.012f * (0.6f + 0.5f * tw), fxPaint)
        }
    }

    private fun drawConcertFullScreen(canvas: Canvas, R: Float) {
        val t = concertTime
        val colors = concertColors
        val beat = 0.42f
        val bph = (t / beat) % 1f
        val pulse = (1f - bph) * (1f - bph)
        val d = min(screenW, screenH)
        val fadeIn = (t / 0.5f).coerceIn(0f, 1f) * ((12f - t) / 0.8f).coerceIn(0f, 1f)

        // stage spotlight cones from the lower bezel sweeping across the whole face
        for (i in 0 until 4) {
            val ang = 90f + (i - 1.5f) * 34f // around the bottom, pointing upward
            val rad = Math.toRadians(ang.toDouble()).toFloat()
            val bx: Float; val by: Float
            if (roundScreen) {
                bx = cx + cos(rad) * R * 0.98f
                by = cy + sin(rad) * R * 0.98f
            } else {
                // v0.6.0: rectangular screen -> spotlights spread along the bottom edge
                bx = screenW * (i + 0.5f) / 4f
                by = screenH
            }
            val sweep = sin(t * 1.7f + i * 1.6f) * 26f
            canvas.save()
            canvas.translate(bx, by)
            canvas.rotate(ang + 270f + sweep)
            beamPath.reset()
            beamPath.moveTo(-d * 0.012f, 0f)
            beamPath.lineTo(d * 0.012f, 0f)
            beamPath.lineTo(d * 0.20f, -d * 1.05f)
            beamPath.lineTo(-d * 0.20f, -d * 1.05f)
            beamPath.close()
            concertPaint.style = Paint.Style.FILL
            val col = colors[(i + (t / 1.6f).toInt()) % 3]
            concertPaint.color = col
            concertPaint.alpha = ((40 + 45 * pulse) * fadeIn).toInt()
            canvas.drawPath(beamPath, concertPaint)
            canvas.restore()
        }

        // pulsing beat rings centered on Miku
        val mxr = mx
        val myr = my + bob
        for (i in 0 until 3) {
            val ph = ((t / beat) + i / 3f) % 1f
            val r = mikuSize * 0.45f + ph * R * 0.75f
            concertPaint.style = Paint.Style.STROKE
            concertPaint.strokeWidth = dp(3.2f) * (1f - ph) + dp(0.6f)
            concertPaint.color = colors[i]
            concertPaint.alpha = (190 * (1f - ph) * fadeIn).toInt().coerceIn(0, 255)
            canvas.drawCircle(mxr, myr, r, concertPaint)
        }

        // neon bezel rim glow pulsing to the beat, cycling colors
        val seg = t / 1.26f
        val idx = seg.toInt()
        val mix = seg - idx
        val c1 = colors[idx % 3]
        val c2 = colors[(idx + 1) % 3]
        val rim = blend(c1, c2, mix)
        for (k in 0 until 3) {
            concertPaint.style = Paint.Style.STROKE
            concertPaint.strokeWidth = dp(9f - k * 3f)
            concertPaint.color = rim
            concertPaint.alpha = (((28 + k * 30) + 70 * pulse) * fadeIn).toInt().coerceIn(0, 255)
            if (roundScreen) {
                canvas.drawCircle(cx, cy, R - dp(4.5f) - k * dp(1.5f), concertPaint)
            } else {
                // v0.6.0: rectangular screen -> neon frame along the screen edges
                val o = dp(4.5f) + k * dp(1.5f)
                canvas.drawRoundRect(o, o, screenW - o, screenH - o, dp(28f), dp(28f), concertPaint)
            }
        }

        // waving glowsticks around the lower bezel
        val n = 7
        for (i in 0 until n) {
            val ang = 90f + (i - (n - 1) / 2f) * 19f
            val rad = Math.toRadians(ang.toDouble()).toFloat()
            val bx: Float; val by: Float
            if (roundScreen) {
                bx = cx + cos(rad) * (R - dp(7f))
                by = cy + sin(rad) * (R - dp(7f))
            } else {
                bx = screenW * (i + 1f) / (n + 1f)
                by = screenH - dp(4f)
            }
            val wave = sin(t * (2f * Math.PI.toFloat() / beat) * 0.5f + i * 0.8f) * 24f
            canvas.save()
            canvas.translate(bx, by)
            canvas.rotate(ang + 270f + wave)
            val len = d * 0.085f
            val w = d * 0.016f
            val col = colors[i % 3]
            concertPaint.style = Paint.Style.FILL
            concertPaint.color = col
            concertPaint.alpha = (70 * fadeIn).toInt()
            stickRect.set(-w * 1.5f, -len * 1.12f, w * 1.5f, len * 0.05f)
            canvas.drawRoundRect(stickRect, w * 1.5f, w * 1.5f, concertPaint)
            concertPaint.alpha = (245 * fadeIn).toInt()
            stickRect.set(-w / 2f, -len, w / 2f, 0f)
            canvas.drawRoundRect(stickRect, w / 2f, w / 2f, concertPaint)
            concertPaint.color = Color.parseColor("#FF263238")
            concertPaint.alpha = (240 * fadeIn).toInt()
            stickRect.set(-w * 0.55f, 0f, w * 0.55f, len * 0.38f)
            canvas.drawRoundRect(stickRect, w * 0.3f, w * 0.3f, concertPaint)
            concertPaint.color = Color.WHITE
            concertPaint.alpha = (140 * fadeIn).toInt()
            stickRect.set(-w * 0.2f, -len * 0.9f, 0f, -len * 0.15f)
            canvas.drawRoundRect(stickRect, w * 0.2f, w * 0.2f, concertPaint)
            canvas.restore()
        }

        // notes and sparkles drifting across the screen
        for (p in concertFx) {
            val f = p.life / p.maxLife
            val a = (when {
                f < 0.15f -> f / 0.15f
                f > 0.7f -> (1f - f) / 0.3f
                else -> 1f
            }).coerceIn(0f, 1f) * fadeIn
            if (p.kind == Fx.CNOTE) {
                notePaint.color = p.color
                notePaint.alpha = (235 * a).toInt()
                notePaint.textSize = p.size
                canvas.drawText(p.note, p.x, p.y, notePaint)
            } else {
                concertPaint.style = Paint.Style.FILL
                concertPaint.color = p.color
                concertPaint.alpha = (240 * a).toInt()
                drawStar4(canvas, p.x, p.y, p.size * (0.7f + 0.3f * sin(p.life * 6f + p.phase)), concertPaint)
            }
        }
    }

    private fun blend(a: Int, b: Int, f: Float): Int {
        val r = (Color.red(a) + (Color.red(b) - Color.red(a)) * f).toInt()
        val g = (Color.green(a) + (Color.green(b) - Color.green(a)) * f).toInt()
        val bl = (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f).toInt()
        return Color.rgb(r, g, bl)
    }

    private fun drawStarHalo(canvas: Canvas, winLeft: Float, winTop: Float, subtle: Boolean) {
        val n = if (subtle) 3 else 5
        val ccx = mx - winLeft
        val ccy = my - winTop + bob - mikuSize * 0.06f
        val rx = mikuSize * 0.50f
        val ry = mikuSize * 0.40f
        for (i in 0 until n) {
            val a = fxTime * (if (subtle) 0.6f else 0.9f) + i * 2f * Math.PI.toFloat() / n
            val x = ccx + cos(a) * rx
            val y = ccy + sin(a) * ry - mikuSize * 0.02f
            val depth = (sin(a) + 1f) / 2f // front stars slightly bigger
            val tw = 0.75f + 0.25f * sin(fxTime * 4f + i * 1.7f)
            val s = mikuSize * (if (subtle) 0.045f else 0.06f) * (0.75f + 0.35f * depth) * tw
            fxPaint.color = if (i % 2 == 0) Color.parseColor("#FFFFD166") else Color.parseColor("#FF7FF5EC")
            fxPaint.alpha = ((if (subtle) 170 else 235) * (0.6f + 0.4f * depth)).toInt()
            drawStar4(canvas, x, y, s, fxPaint)
        }
    }

    /** Applies Miku's current transform (rotation, squash, bob) so accessories follow her. */
    private fun withMikuTransform(canvas: Canvas, winLeft: Float, winTop: Float, block: () -> Unit) {
        canvas.save()
        canvas.translate(mx - winLeft, my - winTop + bob)
        canvas.rotate(rotation)
        canvas.scale(scaleX, scaleY)
        block()
        canvas.restore()
    }

    private fun drawCrown(canvas: Canvas, winLeft: Float, winTop: Float) = withMikuTransform(canvas, winLeft, winTop) {
        val s = mikuSize
        val w = s * 0.30f
        val h = s * 0.13f
        val base = -s * 0.415f
        val top = base - h
        fxPath.reset()
        fxPath.moveTo(-w / 2f, base)
        fxPath.lineTo(-w / 2f, top + h * 0.30f)
        fxPath.lineTo(-w * 0.25f, top + h * 0.62f)
        fxPath.lineTo(0f, top)
        fxPath.lineTo(w * 0.25f, top + h * 0.62f)
        fxPath.lineTo(w / 2f, top + h * 0.30f)
        fxPath.lineTo(w / 2f, base)
        fxPath.close()
        fxPaint.style = Paint.Style.FILL
        fxPaint.color = Color.parseColor("#FFFFC93C")
        fxPaint.alpha = 255
        canvas.drawPath(fxPath, fxPaint)
        fxStroke.color = Color.parseColor("#FFB8860B")
        fxStroke.alpha = 255
        fxStroke.strokeWidth = (s * 0.012f).coerceAtLeast(dp(0.7f))
        fxStroke.strokeJoin = Paint.Join.ROUND
        canvas.drawPath(fxPath, fxStroke)
        // band + gems
        fxPaint.color = Color.parseColor("#FFFFE08A")
        canvas.drawRect(-w / 2f, base - h * 0.26f, w / 2f, base, fxPaint)
        fxPaint.color = Color.parseColor("#FFFF5C8A")
        canvas.drawCircle(0f, base - h * 0.13f, h * 0.10f, fxPaint)
        fxPaint.color = Color.parseColor("#FF39C5BB")
        canvas.drawCircle(-w * 0.30f, base - h * 0.13f, h * 0.08f, fxPaint)
        canvas.drawCircle(w * 0.30f, base - h * 0.13f, h * 0.08f, fxPaint)
        fxPaint.color = Color.parseColor("#FFFFF3C4")
        canvas.drawCircle(0f, top + h * 0.12f, h * 0.08f, fxPaint)
    }

    private fun drawHeadphones(canvas: Canvas, winLeft: Float, winTop: Float) = withMikuTransform(canvas, winLeft, winTop) {
        val s = mikuSize
        val rx = s * 0.285f
        val ry = s * 0.30f
        val cyH = -s * 0.25f
        fxStroke.color = Color.parseColor("#FF1F2A33")
        fxStroke.alpha = 255
        fxStroke.strokeWidth = s * 0.045f
        arcRect.set(-rx, cyH - ry, rx, cyH + ry)
        canvas.drawArc(arcRect, 195f, 150f, false, fxStroke)
        fxStroke.color = Color.parseColor("#FF39C5BB")
        fxStroke.strokeWidth = s * 0.022f
        canvas.drawArc(arcRect, 200f, 140f, false, fxStroke)
        for (side in intArrayOf(-1, 1)) {
            val ex = side * rx
            val ey = cyH + s * 0.02f
            fxPaint.color = Color.parseColor("#FF1F2A33")
            fxPaint.alpha = 255
            cupRect.set(ex - s * 0.055f, ey - s * 0.085f, ex + s * 0.055f, ey + s * 0.085f)
            canvas.drawRoundRect(cupRect, s * 0.04f, s * 0.04f, fxPaint)
            fxPaint.color = Color.parseColor("#FF39C5BB")
            cupRect.inset(s * 0.018f, s * 0.022f)
            canvas.drawRoundRect(cupRect, s * 0.03f, s * 0.03f, fxPaint)
        }
    }
    private val arcRect = RectF()
    private val cupRect = RectF()

    private val beamPath = Path()
    private val stickRect = RectF()
    private val focusPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val focusText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    private fun drawFocusPill(canvas: Canvas, winLeft: Float, winTop: Float, text: String) {
        val s = mikuSize
        focusText.textSize = (s * 0.13f).coerceIn(dp(8f), dp(24f))
        val tw = focusText.measureText(text)
        val fm = focusText.fontMetrics
        val th = fm.descent - fm.ascent
        val pw = tw + s * 0.12f
        val ph = th + s * 0.04f
        val cxp = mx - winLeft
        var top = my - winTop + s * 0.40f
        // keep the pill inside the window
        val winBottom = winTop + mikuWin
        if (top + ph > winBottom) top = winBottom - ph
        focusRect.set(cxp - pw / 2f, top, cxp + pw / 2f, top + ph)
        focusPaint.style = Paint.Style.FILL
        focusPaint.color = Color.argb(170, 4, 14, 16)
        canvas.drawRoundRect(focusRect, ph / 2f, ph / 2f, focusPaint)
        focusPaint.style = Paint.Style.STROKE
        focusPaint.strokeWidth = dp(0.9f)
        focusPaint.color = Color.parseColor("#8839C5BB")
        canvas.drawRoundRect(focusRect, ph / 2f, ph / 2f, focusPaint)
        focusText.color = Color.parseColor("#FF7FE8DF")
        canvas.drawText(text, cxp, top + ph / 2f - (fm.ascent + fm.descent) / 2f, focusText)
    }
    private val focusRect = RectF()

}
