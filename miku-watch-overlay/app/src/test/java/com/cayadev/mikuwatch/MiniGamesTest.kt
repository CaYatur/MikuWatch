package com.cayadev.mikuwatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class MiniGamesTest {

    private fun watch() = GameWorld().apply {
        left = 4f; top = 4f; right = 476f; bottom = 476f; roundRadius = 236f; screenW = 480f
        density = 2f; mikuSize = 137f; mikuX = 240f; mikuY = 330f
    }

    private fun phone() = GameWorld().apply {
        top = 90f; right = 1080f; bottom = 2270f; screenW = 1080f
        density = 2.75f; mikuSize = 308f; mikuX = 540f; mikuY = 1700f
    }

    // ---- leek rain

    @Test fun `standing under every leek catches them all`() {
        val w = watch()
        val g = LeekRain(Random(1))
        g.start(w)
        val seen = HashSet<LeekRain.Drop>()
        while (g.active) {
            g.drops.maxByOrNull { it.y }?.let { w.mikuX = it.x; w.mikuY = it.y }
            g.update(0.033f, w)
            seen.addAll(g.drops)
        }
        val all = seen.sumOf { if (it.golden) LeekRain.GOLDEN_POINTS else 1 }
        assertTrue("${seen.size} leeks", seen.size in 30..60)
        // at most the last few were still falling when the time was up (a leek caught in the very step
        // it appears in is not in "seen", so the score may even be a little higher)
        assertTrue("score ${g.score} of $all", g.score >= all - 6)
    }

    @Test fun `leeks start on the visible part of a round screen`() {
        val w = watch().apply { mikuY = 9999f }
        val g = LeekRain(Random(2))
        g.start(w)
        val seen = HashSet<LeekRain.Drop>()
        while (g.active) {
            g.update(0.01f, w)
            for (d in g.drops) if (seen.add(d)) {
                assertTrue(kotlin.math.hypot(d.x - 240f, d.y - 240f) < 240f)
            }
        }
    }

    // ---- hide and seek

    private fun playHide(w: GameWorld, react: Boolean): HideSeek {
        val g = HideSeek(Random(3))
        g.start(w)
        var guard = 0
        while (g.active && guard++ < 10_000) {
            g.update(0.033f, w)
            if (react && g.phase == HideSeek.Phase.SEEK && g.peek > 0.6f) g.touch(w, g.x, g.y)
        }
        return g
    }

    @Test fun `a quick player finds her five times`() {
        for (w in listOf(watch(), phone())) {
            val g = playHide(w, react = true)
            assertEquals(5, g.found)
            assertEquals(50, g.score)
        }
    }

    @Test fun `nobody looking means no points`() = assertEquals(0, playHide(watch(), react = false).score)

    @Test fun `a hidden Miku cannot be found by tapping blindly`() {
        val w = watch()
        val g = HideSeek(Random(4))
        g.start(w)
        g.touch(w, g.x, g.y)
        assertEquals(0, g.found)
    }

    // ---- hoop

    private fun HoopThrow.fly(w: GameWorld, fromX: Float, fromY: Float, toX: Float, toY: Float, frames: Int) {
        w.flying = true
        for (i in 0..frames) {
            w.mikuX = fromX + (toX - fromX) * i / frames
            w.mikuY = fromY + (toY - fromY) * i / frames
            update(0.033f, w)
        }
        w.flying = false
        update(0.033f, w)
    }

    @Test fun `a very fast throw through the hoop counts and a streak grows`() {
        val w = watch()
        val g = HoopThrow(Random(5))
        g.start(w)
        repeat(3) { g.fly(w, g.hoopX - 300f, g.hoopY, g.hoopX + 300f, g.hoopY, 2) }
        assertEquals(3, g.streak)
        assertEquals(1 + 2 + 3, g.score)
        g.fly(w, 0f, g.hoopY + 300f, 480f, g.hoopY + 300f, 6)
        assertEquals(0, g.streak)
    }

    @Test fun `carrying her or starting inside the hoop does not count`() {
        val w = watch()
        val g = HoopThrow(Random(6))
        g.start(w)
        w.mikuX = g.hoopX; w.mikuY = g.hoopY
        g.update(0.033f, w)
        g.fly(w, g.hoopX, g.hoopY, g.hoopX + 200f, g.hoopY, 6)
        assertEquals(0, g.score)
    }

    // ---- tap to the beat

    private class Player(var now: Double = 100.0) {
        val g = BeatTap { now }
        val w = GameWorld()
        fun wait(seconds: Double) {
            val end = now + seconds
            while (now < end - 1e-9) { now = minOf(end, now + 0.033); g.update(0.033f, w) }
        }
        fun tap() = g.touch(w, 0f, 0f)
    }

    @Test fun `learns the tempo and rewards staying on it`() {
        val p = Player()
        p.g.start(p.w)
        repeat(4) { p.tap(); p.wait(0.5) }
        assertFalse(p.g.learning)
        assertEquals(0.5, p.g.period, 0.01)
        repeat(20) { p.tap(); p.wait(0.5) }
        assertEquals(20, p.g.combo)
        assertEquals(BeatTap.Judge.PERFECT, p.g.judge)
        assertTrue(p.g.score > 40)
    }

    @Test fun `waits when it was picked in the settings of a watch`() {
        val p = Player()
        p.g.start(p.w)
        p.wait(0.05) // one last frame while the settings are still open
        p.now += 14.0 // she is hidden until the watch face is back
        p.wait(1.0)
        assertTrue(p.g.active)
        repeat(6) { p.tap(); p.wait(0.5) }
        assertFalse(p.g.learning)
        p.now += 6.0 // a song that was being played is over when it is left
        p.wait(0.1)
        assertFalse(p.g.active)
    }

    @Test fun `follows a song that is slightly faster than the first taps`() {
        val p = Player()
        p.g.start(p.w)
        repeat(4) { p.tap(); p.wait(0.5) }
        repeat(40) { p.tap(); p.wait(0.485) }
        assertTrue("combo ${p.g.combo}", p.g.combo >= 35)
    }

    @Test fun `missing beats and wild tapping break the combo`() {
        val p = Player()
        p.g.start(p.w)
        repeat(8) { p.tap(); p.wait(0.6) }
        assertTrue(p.g.combo > 0)
        p.wait(1.2)
        assertEquals(0, p.g.combo)
        repeat(20) { p.tap(); p.wait(0.11) }
        assertTrue(p.g.combo < 3)
    }

    @Test fun `ends by itself, after the song or when nobody taps`() {
        val a = Player(); a.g.start(a.w); a.wait(13.0)
        assertFalse(a.g.active)
        val b = Player(); b.g.start(b.w)
        repeat(60) { if (b.g.active) b.tap(); b.wait(0.5) }
        assertFalse(b.g.active)
        val c = Player(); c.g.start(c.w); c.wait(1.0); c.now += 60.0; c.g.update(0.033f, c.w)
        assertFalse(c.g.active)
    }

    // ---- small helpers

    @Test fun `special days`() {
        assertEquals(SpecialDay.NEW_YEAR_EVE, SpecialDays.of(12, 31))
        assertEquals(SpecialDay.NEW_YEAR, SpecialDays.of(1, 1))
        assertEquals(SpecialDay.MIKU_DAY, SpecialDays.of(3, 9))
        assertEquals(SpecialDay.MIKU_BIRTHDAY, SpecialDays.of(8, 31))
        assertNull(SpecialDays.of(12, 25))
    }

    @Test fun `banner text wraps between words`() {
        val width: (String) -> Float = { it.length.toFloat() }
        assertEquals(listOf("one two", "three"), FunLayer.wrap("one two three", 8f, width))
        assertEquals(listOf("extraordinary", "word"), FunLayer.wrap("extraordinary word", 5f, width))
    }
}
