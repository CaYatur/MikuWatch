package com.cayadev.mikuwatch

/**
 * v0.7.0: daily step bookkeeping on top of the hardware counter (which counts since the last boot).
 * Plain Kotlin so it can be unit tested; the service stores the fields in the preferences.
 */
class StepTracker(
    var day: String? = null,
    var baseline: Float = -1f,
    var lastRaw: Float = -1f,
    var count: Int = 0,
    var milestone: Int = 0
) {
    private var savedCount = count
    private var savedDay = day

    /** Feeds one sensor reading. Returns the newly reached milestone, or 0. */
    fun onReading(raw: Float, today: String): Int {
        if (day != today || lastRaw < 0f) {
            // new day (or first reading): start counting from now. The baseline itself is no sign of
            // that: after a reboot it is rightly negative.
            day = today
            baseline = raw
            milestone = 0
        } else if (raw < lastRaw - 0.5f) {
            // reboot: the hardware counter restarted from zero; keep today's count so far
            baseline = raw - count
        }
        lastRaw = raw
        count = (raw - baseline).toInt().coerceAtLeast(0)
        val reached = milestoneFor(count)
        if (reached <= milestone) return 0
        milestone = reached
        return reached
    }

    /** True when enough changed to be worth a write to flash (not on every single step). */
    fun needsSave(): Boolean = day != savedDay || kotlin.math.abs(count - savedCount) >= SAVE_EVERY

    fun markSaved() {
        savedDay = day
        savedCount = count
    }

    companion object {
        const val SAVE_EVERY = 20

        /** 1000 / 2500 / 5000 / 7500 / 10000, then every +5000. */
        fun milestoneFor(count: Int): Int {
            if (count >= 15000) return count / 5000 * 5000
            return intArrayOf(10000, 7500, 5000, 2500, 1000).firstOrNull { count >= it } ?: 0
        }
    }
}
