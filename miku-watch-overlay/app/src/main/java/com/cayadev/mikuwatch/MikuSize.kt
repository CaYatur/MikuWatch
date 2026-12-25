package com.cayadev.mikuwatch

import kotlin.math.min
import kotlin.math.roundToInt

/**
 * v0.7.0: how big Miku is. A size is either one of the named steps from earlier versions, which keep
 * their exact pixels, or "p<number>": per cent of the short side of the screen, set with the slider.
 */
object MikuSize {
    val NAMED = listOf(Prefs.SIZE_SMALL, Prefs.SIZE_MEDIUM, Prefs.SIZE_LARGE, Prefs.SIZE_GIANT)
    const val MIN_PERCENT = 15
    /** Her drawing has empty space at the sides, so on an upright phone even 120 % fits. */
    const val MAX_PHONE = 120
    const val MAX_WATCH = 80
    /** Extra steps in the list, only on phones. */
    val HUGE = percent(85)

    /** Before anything was picked: clearly bigger on phones, unchanged on watches. */
    val DEFAULT_PHONE = percent(50)
    const val DEFAULT_WATCH = Prefs.SIZE_MEDIUM

    /** The mini games are made for this size (the old "giant"); a bigger Miku shrinks while she plays. */
    const val GAME_FRACTION = 0.46f

    /** Half extents of her body in the drawing. */
    const val HALF_W = 0.36f
    const val HALF_H = 0.47f

    fun percent(p: Int) = "p$p"
    fun max(phone: Boolean) = if (phone) MAX_PHONE else MAX_WATCH

    /** The number in "p<number>", or null for a named size. */
    fun percentOf(size: String): Int? = if (size.startsWith("p")) size.substring(1).toIntOrNull() else null

    fun valid(size: String?, phone: Boolean): String = when {
        size == null -> if (phone) DEFAULT_PHONE else DEFAULT_WATCH
        size in NAMED -> size
        else -> percentOf(size)?.let { percent(it.coerceIn(MIN_PERCENT, max(phone))) } ?: if (phone) DEFAULT_PHONE else DEFAULT_WATCH
    }

    /**
     * Side of the square drawing in px. [freeW] and [freeH] are the screen without system bars: she
     * never gets so big that she could not stand on the screen, also after turning the phone.
     */
    fun pixels(size: String, round: Boolean, screenW: Float, screenH: Float, freeW: Float, freeH: Float, density: Float): Float {
        val short = min(screenW, screenH)
        percentOf(size)?.let { p ->
            val wanted = short * p / 100f
            // on a round screen the corners of her body have to stay inside the circle, with some room to walk
            if (round) return min(wanted, short * MAX_WATCH / 100f)
            return min(wanted, min(freeW * 0.98f / (2f * HALF_W), freeH * 0.98f / (2f * HALF_H)))
        }
        val px = short * when (size) {
            Prefs.SIZE_SMALL -> 0.22f
            Prefs.SIZE_LARGE -> 0.35f
            Prefs.SIZE_GIANT -> 0.46f
            else -> 0.285f
        }
        if (round) return px
        // v0.6.0: on phones keep Miku well proportioned in dp (not tiny on small / low-density
        // screens, not gigantic on tablets or unfolded foldables).
        return when (size) {
            Prefs.SIZE_SMALL -> px.coerceIn(60f * density, 104f * density)
            Prefs.SIZE_LARGE -> px.coerceIn(92f * density, 160f * density)
            Prefs.SIZE_GIANT -> px.coerceIn(116f * density, 210f * density)
            else -> px.coerceIn(76f * density, 132f * density)
        }
    }

    /** Where the slider stands for any size. */
    fun toPercent(px: Float, screenW: Float, screenH: Float, phone: Boolean): Int =
        (px * 100f / min(screenW, screenH)).roundToInt().coerceIn(MIN_PERCENT, max(phone))
}
