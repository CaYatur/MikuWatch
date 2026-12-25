package com.cayadev.mikuwatch

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.format.DateFormat
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.hypot

/**
 * The overlay window itself moves while being dragged, so view-local coordinates stay almost
 * constant. Feed screen (raw) coordinates to the VelocityTracker so fling speed is correct.
 */
private fun addRawMovement(tracker: VelocityTracker?, event: MotionEvent) {
    if (tracker == null) return
    val copy = MotionEvent.obtain(event)
    copy.setLocation(event.rawX, event.rawY)
    tracker.addMovement(copy)
    copy.recycle()
}

/** Small floating window that draws the draggable digital clock. */
@SuppressLint("ViewConstructor")
class ClockOverlayView(
    context: Context,
    private val controller: MikuController
) : View(context) {

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downRawX = 0f
    private var downRawY = 0f
    private var startClockX = 0f
    private var startClockY = 0f
    private var dragging = false
    private var tracking = false
    private var tracker: VelocityTracker? = null
    val isTouching: Boolean get() = tracking || dragging

    private val renderer = ClockRenderer(context.assets, context.resources.displayMetrics.density)

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null) // needed for setShadowLayer glow
        setBackgroundColor(0)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        reloadAppearance()
    }

    fun cancelTouch() {
        if (!tracking && !dragging) return
        val wasDragging = dragging
        tracking = false
        dragging = false
        tracker?.recycle(); tracker = null
        if (wasDragging) controller.onClockRelease(0f, 0f)
        controller.onClockTapCancelled()
    }

    /** v0.3: re-reads clock design + font from preferences and redraws immediately. */
    fun reloadAppearance() {
        val p = Prefs.get(context)
        renderer.setAppearance(Prefs.clockDesign(p), Prefs.clockFont(p), Prefs.clockAccent(p))
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        renderer.draw(
            canvas, width.toFloat(), height.toFloat(),
            controller.currentTimeText(DateFormat.is24HourFormat(context)),
            controller.clockDragging
        )
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tracking = true
                tracker?.recycle()
                tracker = VelocityTracker.obtain().also { addRawMovement(it, event) }
                downRawX = event.rawX; downRawY = event.rawY
                startClockX = controller.clockX; startClockY = controller.clockY
                dragging = false
                controller.onClockTapDown()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                addRawMovement(tracker, event)
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (!dragging && hypot(dx, dy) > touchSlop) {
                    dragging = true
                    controller.onClockTapCancelled()
                    controller.onClockDragStart()
                }
                if (dragging) {
                    controller.onClockDragTo(startClockX + dx, startClockY + dy)
                    controller.host?.requestFrame()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                tracking = false
                if (dragging) {
                    var vx = 0f; var vy = 0f
                    tracker?.let {
                        addRawMovement(it, event)
                        it.computeCurrentVelocity(1000)
                        vx = it.xVelocity; vy = it.yVelocity
                    }
                    if (event.actionMasked == MotionEvent.ACTION_CANCEL) { vx = 0f; vy = 0f }
                    controller.onClockRelease(vx, vy)
                } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                    controller.onClockTapUp() // v0.4.1: double-tap throws a leek
                } else {
                    controller.onClockTapCancelled()
                }
                dragging = false
                tracker?.recycle(); tracker = null
                controller.host?.requestFrame()
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}

/** Small floating square window that draws Miku and handles tap / double-tap / drag / fling. */
@SuppressLint("ViewConstructor")
class MikuOverlayView(
    context: Context,
    private val controller: MikuController,
    private val sprites: (Pose, Float) -> Bitmap?
) : View(context) {

    var windowLeft = 0f
    var windowTop = 0f

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val handler = Handler(Looper.getMainLooper())
    private var downRawX = 0f
    private var downRawY = 0f
    private var dragging = false
    private var tracking = false
    private var draggingClock = false
    private var startClockX = 0f
    private var startClockY = 0f
    private var lastMoveTime = 0L
    private var tracker: VelocityTracker? = null
    private var lastTapTime = 0L
    private var pendingSingleTap: Runnable? = null
    // v0.5.0: head pat detection (horizontal rub on the top of Miku's head)
    private val density = context.resources.displayMetrics.density
    private var headCandidate = false
    private var patting = false
    private var patTravelX = 0f
    private var patLastX = 0f
    private var patDir = 0
    private var patReversals = 0
    private var patMaxDy = 0f

    // v0.4: long-press (~450 ms without moving) throws a leek
    private var longPressFired = false
    private val longPressRunnable = Runnable {
        if (tracking && !dragging && !draggingClock) {
            longPressFired = true
            cancelPendingTap()
            controller.onMikuLongPress()
            controller.host?.requestFrame()
        }
    }

    val isTouching: Boolean get() = tracking || dragging || patting

    init {
        setBackgroundColor(0)
        // satisfy accessibility / lint; the view is a touch target
        isClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun cancelTouch() {
        handler.removeCallbacks(longPressRunnable)
        cancelPendingTap()
        val wasActive = tracking || dragging || patting || draggingClock
        tracking = false
        longPressFired = false
        if (patting) {
            patting = false
            controller.onPatEnd()
        }
        headCandidate = false
        if (draggingClock) {
            if (dragging) controller.onClockRelease(0f, 0f)
            controller.onClockTapCancelled()
            draggingClock = false
        } else if (dragging) {
            controller.onMikuRelease(0f, 0f)
        }
        dragging = false
        tracker?.recycle(); tracker = null
        if (wasActive) controller.host?.requestFrame()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (changedView === this && visibility != View.VISIBLE && isTouching) {
            cancelTouch()
        }
    }

    override fun onDraw(canvas: Canvas) {
        controller.drawMiku(canvas, sprites, windowLeft, windowTop)
    }

    private fun scheduleSingleTap() {
        cancelPendingTap()
        val r = Runnable {
            pendingSingleTap = null
            controller.onMikuTap()
            controller.host?.requestFrame()
        }
        pendingSingleTap = r
        handler.postDelayed(r, 260L)
    }

    private fun cancelPendingTap() {
        pendingSingleTap?.let { handler.removeCallbacks(it) }
        pendingSingleTap = null
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // v0.7.0: hide and seek / tap to beat react at once instead of waiting for a tap
                if (controller.mikuHit(event.x, event.y, windowLeft, windowTop) && controller.onGameTouch(event.rawX, event.rawY)) {
                    tracking = false
                    draggingClock = false
                    return true
                }
                val grabClock = controller.prefersClockAt(event.rawX, event.rawY)
                if (!grabClock && !controller.mikuHit(event.x, event.y, windowLeft, windowTop)) {
                    tracking = false
                    draggingClock = false
                    return false
                }
                tracking = true
                draggingClock = grabClock
                tracker?.recycle()
                tracker = VelocityTracker.obtain().also { addRawMovement(it, event) }
                downRawX = event.rawX; downRawY = event.rawY
                startClockX = controller.clockX; startClockY = controller.clockY
                dragging = false
                lastMoveTime = SystemClock.uptimeMillis()
                if (draggingClock) controller.onClockTapDown() else controller.onMikuDown()
                longPressFired = false
                handler.removeCallbacks(longPressRunnable)
                if (!draggingClock) handler.postDelayed(longPressRunnable, 450L)
                // v0.5.0
                patting = false
                headCandidate = !draggingClock && controller.isHeadArea(event.rawX, event.rawY)
                patTravelX = 0f
                patLastX = event.rawX
                patDir = 0
                patReversals = 0
                patMaxDy = 0f
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!tracking) return false
                addRawMovement(tracker, event)
                if (longPressFired) return true
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (draggingClock) {
                    if (!dragging && hypot(dx, dy) > touchSlop) {
                        dragging = true
                        controller.onClockTapCancelled()
                        controller.onClockDragStart()
                    }
                    if (dragging) {
                        controller.onClockDragTo(startClockX + dx, startClockY + dy)
                        controller.host?.requestFrame()
                    }
                    return true
                }
                // v0.5.0: rubbing her head horizontally pats her instead of dragging
                if (patting) {
                    val pdy = event.rawY - downRawY
                    val pdx = event.rawX - downRawX
                    if (kotlin.math.abs(pdy) > 34f * density || hypot(pdx, pdy) > controller.mikuSize * 0.95f) {
                        // pulled decisively away: turn the pat into a normal grab
                        patting = false
                        headCandidate = false
                        controller.onPatEnd()
                        dragging = true
                        controller.onMikuDragStart(event.rawX, event.rawY)
                        controller.onMikuDrag(event.rawX, event.rawY, 0.016f)
                    } else {
                        controller.onPatMove()
                    }
                    controller.host?.requestFrame()
                    return true
                }
                if (headCandidate && !dragging) {
                    val step = event.rawX - patLastX
                    patLastX = event.rawX
                    patTravelX += kotlin.math.abs(step)
                    if (kotlin.math.abs(step) > 1.2f * density) {
                        val d = if (step > 0f) 1 else -1
                        if (patDir != 0 && d != patDir) patReversals++
                        patDir = d
                    }
                    patMaxDy = maxOf(patMaxDy, kotlin.math.abs(dy))
                    val pulledAway = dy > 24f * density || kotlin.math.abs(dy) > 26f * density ||
                        hypot(dx, dy) > controller.mikuSize * 0.75f
                    if (pulledAway) {
                        headCandidate = false
                    } else {
                        val rub = patTravelX > 18f * density && patMaxDy < 26f * density &&
                            (patReversals >= 1 || patTravelX > 30f * density)
                        if (rub) {
                            patting = true
                            cancelPendingTap()
                            handler.removeCallbacks(longPressRunnable)
                            controller.onPatStart()
                            controller.host?.requestFrame()
                        }
                        // horizontal motion on the head: wait, don't grab her yet
                        return true
                    }
                }
                if (!dragging && hypot(dx, dy) > touchSlop) {
                    dragging = true
                    cancelPendingTap()
                    handler.removeCallbacks(longPressRunnable)
                    controller.onMikuDragStart(event.rawX, event.rawY)
                }
                if (dragging) {
                    val now = SystemClock.uptimeMillis()
                    val dt = (now - lastMoveTime) / 1000f
                    lastMoveTime = now
                    controller.onMikuDrag(event.rawX, event.rawY, dt)
                    controller.host?.requestFrame()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!tracking) return false
                tracking = false
                handler.removeCallbacks(longPressRunnable)
                if (patting) {
                    patting = false
                    headCandidate = false
                    controller.onPatEnd()
                    dragging = false
                    tracker?.recycle(); tracker = null
                    controller.host?.requestFrame()
                    performClick()
                    return true
                }
                if (longPressFired) {
                    longPressFired = false
                    draggingClock = false
                    dragging = false
                    tracker?.recycle(); tracker = null
                    controller.host?.requestFrame()
                    return true
                }
                if (draggingClock) {
                    if (dragging) {
                        var vx = 0f; var vy = 0f
                        tracker?.let {
                            addRawMovement(it, event)
                            it.computeCurrentVelocity(1000)
                            vx = it.xVelocity; vy = it.yVelocity
                        }
                        controller.onClockRelease(vx, vy)
                    } else {
                        controller.onClockTapUp() // v0.4.1: double-tap on the clock throws a leek
                    }
                    draggingClock = false
                    dragging = false
                    tracker?.recycle(); tracker = null
                    controller.host?.requestFrame()
                    return true
                }
                if (dragging) {
                    var vx = 0f; var vy = 0f
                    tracker?.let {
                        addRawMovement(it, event)
                        it.computeCurrentVelocity(1000)
                        vx = it.xVelocity; vy = it.yVelocity
                    }
                    controller.onMikuRelease(vx, vy)
                } else {
                    val now = SystemClock.uptimeMillis()
                    if (now - lastTapTime < 300L) {
                        cancelPendingTap()
                        lastTapTime = 0L
                        controller.onMikuDoubleTap()
                    } else {
                        lastTapTime = now
                        scheduleSingleTap()
                    }
                }
                dragging = false
                tracker?.recycle(); tracker = null
                controller.host?.requestFrame()
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (!tracking) return false
                tracking = false
                handler.removeCallbacks(longPressRunnable)
                longPressFired = false
                if (patting) {
                    patting = false
                    controller.onPatEnd()
                }
                headCandidate = false
                if (draggingClock) {
                    if (dragging) controller.onClockRelease(0f, 0f)
                    controller.onClockTapCancelled()
                    draggingClock = false
                } else if (dragging) controller.onMikuRelease(0f, 0f)
                dragging = false
                tracker?.recycle(); tracker = null
                controller.host?.requestFrame()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onDetachedFromWindow() {
        cancelPendingTap()
        handler.removeCallbacks(longPressRunnable)
        super.onDetachedFromWindow()
    }

    @Suppress("unused")
    private val pixelFormat = PixelFormat.TRANSLUCENT
}


/**
 * v0.7.0: invisible window over the body of a big Miku. It hands every touch to her own view, which
 * is larger and lets touches through, so the rest of the screen stays usable.
 */
@SuppressLint("ViewConstructor")
class MikuTouchView(context: Context, private val miku: MikuOverlayView) : View(context) {
    var windowLeft = 0f
    var windowTop = 0f

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    @SuppressLint("ClickableViewAccessibility") // clicks are handled by her own view
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val e = MotionEvent.obtain(event)
        e.offsetLocation(windowLeft - miku.windowLeft, windowTop - miku.windowTop) // raw position stays
        val used = miku.onTouchEvent(e)
        e.recycle()
        return used
    }
}

/**
 * v0.4.2: 56dp x 56dp touch window that draws the leek (spring onion) at ~38dp visual size:
 * white bulb with roots, vibrant green leafy stem, subtle dark outline. Spins while flying and
 * scales up slightly (~1.18x) while the finger holds it.
 * While the leek is active the window is touchable: grab, drag, tease Miku, fling.
 * The service keeps it GONE and FLAG_NOT_TOUCHABLE while no leek is active.
 */
@SuppressLint("ViewConstructor")
class LeekOverlayView(context: Context, private val controller: MikuController) : View(context) {
    var angle = 0f

    private val density = context.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val bulb = RectF()
    private val leaf = Path()
    private var tracker: VelocityTracker? = null
    private var touching = false
    private var heldScale = 1f

    val isTouching: Boolean get() = touching

    init {
        setBackgroundColor(0)
        isClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun cancelTouch() {
        if (!touching && !controller.leekHeld) return
        touching = false
        tracker?.recycle(); tracker = null
        if (controller.leekHeld) controller.onLeekUp(0f, 0f)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cx = w / 2f; val cy = h / 2f
        // smooth held scale (1.0 -> 1.18)
        val target = if (controller.leekHeld) 1.18f else 1f
        heldScale += (target - heldScale) * 0.35f
        if (kotlin.math.abs(target - heldScale) < 0.004f) heldScale = target else postInvalidateOnAnimation()

        canvas.save()
        canvas.rotate(angle, cx, cy)
        // art is authored on a 36-unit grid; draw it ~38dp wide inside the 56dp touch window
        val unit = 38f * density / 36f * heldScale

        // leaves (two blades fanning up from the bulb)
        val leafColor = Color.parseColor("#FF3DBE4F")
        val leafDark = Color.parseColor("#FF1F7A33")
        val leafLight = Color.parseColor("#FF8BE07A")
        stroke.strokeWidth = 1.2f * unit
        stroke.color = leafDark

        // main stem
        leaf.reset()
        leaf.moveTo(cx - 3.2f * unit, cy + 6f * unit)
        leaf.cubicTo(cx - 4.5f * unit, cy - 4f * unit, cx - 4f * unit, cy - 12f * unit, cx - 1.5f * unit, cy - 16f * unit)
        leaf.lineTo(cx + 2.5f * unit, cy - 15.5f * unit)
        leaf.cubicTo(cx + 4.5f * unit, cy - 10f * unit, cx + 4f * unit, cy - 2f * unit, cx + 3.2f * unit, cy + 6f * unit)
        leaf.close()
        fill.shader = LinearGradient(cx, cy - 16f * unit, cx, cy + 6f * unit, leafLight, leafColor, Shader.TileMode.CLAMP)
        canvas.drawPath(leaf, fill)
        fill.shader = null
        canvas.drawPath(leaf, stroke)
        // side leaf
        leaf.reset()
        leaf.moveTo(cx + 1f * unit, cy + 4f * unit)
        leaf.cubicTo(cx + 5f * unit, cy - 2f * unit, cx + 9f * unit, cy - 7f * unit, cx + 13f * unit, cy - 10f * unit)
        leaf.cubicTo(cx + 11f * unit, cy - 4f * unit, cx + 7f * unit, cy + 2f * unit, cx + 3f * unit, cy + 6f * unit)
        leaf.close()
        fill.color = leafColor
        canvas.drawPath(leaf, fill)
        canvas.drawPath(leaf, stroke)

        // white bulb
        bulb.set(cx - 5.6f * unit, cy + 3.5f * unit, cx + 5.6f * unit, cy + 14.5f * unit)
        fill.shader = LinearGradient(bulb.left, 0f, bulb.right, 0f,
            Color.parseColor("#FFD8D8D8"), Color.parseColor("#FFFFFFFF"), Shader.TileMode.CLAMP)
        canvas.drawOval(bulb, fill)
        fill.shader = null
        stroke.color = Color.parseColor("#FF6B7A6B")
        canvas.drawOval(bulb, stroke)
        // pale green neck where the leaves meet the bulb
        fill.color = Color.parseColor("#FFCDEFC2")
        canvas.drawOval(RectF(cx - 3.6f * unit, cy + 3.2f * unit, cx + 3.6f * unit, cy + 7f * unit), fill)
        // roots
        stroke.strokeWidth = 0.9f * unit
        stroke.color = Color.parseColor("#FFB0A890")
        canvas.drawLine(cx - 2f * unit, cy + 14f * unit, cx - 3.2f * unit, cy + 17f * unit, stroke)
        canvas.drawLine(cx, cy + 14.5f * unit, cx, cy + 17.5f * unit, stroke)
        canvas.drawLine(cx + 2f * unit, cy + 14f * unit, cx + 3.2f * unit, cy + 17f * unit, stroke)
        canvas.restore()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!controller.leekActive) { touching = false; return false }
                touching = true
                tracker?.recycle()
                tracker = VelocityTracker.obtain().also { addRawMovement(it, event) }
                controller.onLeekDown(event.rawX, event.rawY)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!touching) return false
                addRawMovement(tracker, event)
                controller.onLeekMove(event.rawX, event.rawY)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!touching) return false
                touching = false
                var vx = 0f; var vy = 0f
                tracker?.let {
                    addRawMovement(it, event)
                    it.computeCurrentVelocity(1000)
                    vx = it.xVelocity; vy = it.yVelocity
                }
                if (event.actionMasked == MotionEvent.ACTION_CANCEL) { vx = 0f; vy = 0f }
                tracker?.recycle(); tracker = null
                controller.onLeekUp(vx, vy)
                invalidate()
                if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}

/**
 * v0.4: compact non-touchable speech bubble window placed above Miku's head by the service.
 * Dark translucent pill with a thin Miku-teal border and bold white 11sp text.
 */
class BubbleOverlayView(context: Context) : View(context) {
    var text: String = ""
        set(value) { field = value; requestLayout(); invalidate() }
    var bubbleAlpha = 1f
        set(value) { field = value; invalidate() }

    private val density = context.resources.displayMetrics.density
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#FF39C5BB")
    }
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val rect = RectF()
    private val tail = Path()

    private fun dp(v: Float) = v * density

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
        setBackgroundColor(0)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        tp.textSize = dp(11f)
    }

    fun padH() = dp(9f)
    fun padV() = dp(4.5f)
    fun tailH() = dp(5f)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val tw = tp.measureText(text)
        val fm = tp.fontMetrics
        val th = fm.descent - fm.ascent
        setMeasuredDimension(
            (tw + padH() * 2f + dp(2f)).toInt().coerceAtLeast(dp(24f).toInt()),
            (th + padV() * 2f + tailH() + dp(2f)).toInt()
        )
    }

    override fun onDraw(canvas: Canvas) {
        val a = (bubbleAlpha.coerceIn(0f, 1f) * 255f).toInt()
        if (a <= 0 || text.isEmpty()) return
        val w = width.toFloat(); val h = height.toFloat()
        val bodyBottom = h - tailH() - dp(1f)
        rect.set(dp(1f), dp(1f), w - dp(1f), bodyBottom)
        val r = (bodyBottom - dp(1f)) / 2f
        bg.color = Color.argb(215, 6, 16, 20)
        bg.alpha = (215 * a / 255f).toInt()
        canvas.drawRoundRect(rect, r, r, bg)
        // tail pointing down to Miku
        tail.reset()
        tail.moveTo(w / 2f - dp(4.5f), bodyBottom - dp(0.5f))
        tail.lineTo(w / 2f + dp(4.5f), bodyBottom - dp(0.5f))
        tail.lineTo(w / 2f, h - dp(0.5f))
        tail.close()
        canvas.drawPath(tail, bg)
        border.strokeWidth = dp(1.2f)
        border.alpha = a
        canvas.drawRoundRect(rect, r, r, border)
        canvas.drawLine(w / 2f - dp(4.5f), bodyBottom, w / 2f, h - dp(0.5f), border)
        canvas.drawLine(w / 2f + dp(4.5f), bodyBottom, w / 2f, h - dp(0.5f), border)
        tp.alpha = a
        val fm = tp.fontMetrics
        val baseline = (dp(1f) + bodyBottom) / 2f - (fm.ascent + fm.descent) / 2f
        canvas.drawText(text, w / 2f, baseline, tp)
    }
}


/**
 * v0.5.1: full-screen, never-touchable layer placed BEHIND the clock, Miku and leek windows.
 * Draws concert stage lights and full-screen drifting level-reward particles (sakura, snow, stars)
 * so they cover the whole round watch face instead of being clipped to Miku's small window.
 */
@SuppressLint("ViewConstructor")
class EffectsOverlayView(context: Context, private val controller: MikuController) : View(context) {
    init {
        setBackgroundColor(0)
        isClickable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onDraw(canvas: Canvas) {
        controller.drawFullScreenEffects(canvas)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean = false
}
