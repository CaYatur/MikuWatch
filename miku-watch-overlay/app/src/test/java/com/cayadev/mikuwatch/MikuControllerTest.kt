package com.cayadev.mikuwatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone
import kotlin.math.hypot

/** Runs the real simulation on the JVM; drawing is not involved. */
class MikuControllerTest {

    private class Host : MikuController.Host {
        var clockMoves = 0
        var focusEnded = 0
        override fun requestFrame() {}
        override fun onClockMoved() { clockMoves++ }
        override fun onFocusEnded() { focusEnded++ }
    }

    private val host = Host()

    private fun watch() = MikuController(2f).also {
        it.host = host
        it.setScreenShape(true)
        it.setScreen(480, 480)
    }

    private fun phone() = MikuController(2.75f).also {
        it.host = host
        it.setScreenShape(false)
        it.setScreen(1080, 2400)
        it.setInsets(0, 90, 0, 130)
    }

    private fun MikuController.run(seconds: Float, step: Float = 0.033f) {
        var t = 0f
        while (t < seconds) { update(step); t += step }
    }

    @Test fun `the first layout does not report a clock move`() {
        // it used to, which overwrote the saved clock position at every start of the service
        watch(); phone()
        assertEquals(0, host.clockMoves)
    }

    @Test fun `a saved clock position is restored`() {
        val c = watch()
        c.restoreClock(200f, 300f)
        assertEquals(200f, c.clockX, 0.01f)
        assertEquals(300f, c.clockY, 0.01f)
    }

    @Test fun `quiet stops everything that was going on`() {
        val c = watch()
        c.effectMode = Prefs.EFFECT_SAKURA
        c.startConcert()
        c.run(2f)
        c.throwLeek()
        c.onMusicChanged(true)
        c.say("hi", true)
        assertTrue(c.hasFullScreenEffects())
        c.quiet()
        assertEquals(MikuState.IDLE, c.state)
        assertFalse(c.leekActive)
        assertFalse(c.concertActive)
        assertFalse(c.musicActive)
        assertFalse(c.hasFullScreenEffects())
        assertNull(c.speechText)
    }

    @Test fun `quiet lets go of Miku while she is being dragged`() {
        val c = watch()
        c.onMikuDragStart(c.mx, c.my)
        assertEquals(MikuState.HELD, c.state)
        c.quiet()
        assertFalse(c.isUserInteracting())
        c.run(1f)
        assertNotEquals(MikuState.HELD, c.state)
    }

    @Test fun `Miku and the clock stay on the round screen for ten minutes`() {
        val c = watch()
        repeat(18000) {
            c.update(0.033f)
            if (it % 900 == 0) { c.onMikuDragStart(c.mx, c.my); c.onMikuRelease(6000f, -5000f) }
            if (it % 1500 == 0) c.throwLeek()
            assertTrue(hypot(c.mx - c.cx, c.my - c.cy) <= c.safeR)
            assertTrue(hypot(c.clockX - c.cx, c.clockY - c.cy) <= c.safeR)
        }
    }

    @Test fun `Miku stays inside the safe area of a phone and survives rotation`() {
        val c = phone()
        repeat(9000) {
            c.update(0.033f)
            if (it % 700 == 0) { c.onMikuDragStart(c.mx, c.my); c.onMikuRelease(-9000f, 9000f) }
            if (it == 4500) { c.setScreen(2400, 1080); c.setInsets(90, 0, 130, 0) }
            assertTrue(c.mx in c.insetLeft..(c.screenW - c.insetRight))
            assertTrue(c.my in c.insetTop..(c.screenH - c.insetBottom))
        }
    }

    @Test fun `slow frames do not slow Miku down`() {
        // a 12 s concert must take 12 s whether it is drawn at 30 or at 10 frames per second
        fun concertLength(step: Float): Float {
            val c = watch()
            c.startConcert()
            var t = 0f
            while (c.concertActive && t < 60f) { c.update(step); t += step }
            return t
        }
        assertEquals(12f, concertLength(0.033f), 0.2f)
        assertEquals(12f, concertLength(0.1f), 0.2f)
    }

    @Test fun `frame rate drops only when nothing needs it`() {
        val c = watch()
        c.effectMode = Prefs.EFFECT_OFF
        assertEquals(40L, c.frameDelayMs(Prefs.ANIM_SMOOTH))
        assertTrue(c.frameDelayMs(Prefs.ANIM_BALANCED) > 40L)
        assertTrue(c.frameDelayMs(Prefs.ANIM_SAVER) > c.frameDelayMs(Prefs.ANIM_BALANCED))
        c.onMikuDragStart(c.mx, c.my)
        for (s in Prefs.ANIM_SPEEDS) assertEquals(MikuController.FRAME_MS, c.frameDelayMs(s))
    }

    @Test fun `focus session ends once and tells the host`() {
        val c = watch()
        c.setFocusEnd(System.currentTimeMillis() + 60_000L)
        assertTrue(c.focusActive)
        c.checkFocusEnd()
        assertEquals(0, host.focusEnded)
        c.setFocusEnd(System.currentTimeMillis() - 1L)
        c.checkFocusEnd()
        c.checkFocusEnd()
        assertEquals(1, host.focusEnded)
        assertEquals(0L, c.focusEndMs)
    }

    @Test fun `sitting through a focus session needs few frames`() {
        val c = watch()
        c.effectMode = Prefs.EFFECT_OFF
        c.setFocusEnd(System.currentTimeMillis() + 600_000L)
        c.run(12f)
        assertEquals(MikuState.FOCUS, c.state)
        assertEquals(66L, c.frameDelayMs(Prefs.ANIM_SMOOTH))
    }

    @Test fun `the clock follows a time zone change`() {
        val before = TimeZone.getDefault()
        try {
            val c = watch()
            val noonUtc = 1_767_009_600_000L // 2025-12-29 12:00 UTC
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            assertEquals("12:00", c.currentTimeText(true, noonUtc))
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Istanbul"))
            assertEquals("15:00", c.currentTimeText(true, noonUtc))
            assertEquals("03:00", c.currentTimeText(false, noonUtc))
        } finally {
            TimeZone.setDefault(before)
        }
    }
}
