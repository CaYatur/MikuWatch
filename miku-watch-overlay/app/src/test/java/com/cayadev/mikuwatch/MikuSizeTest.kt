package com.cayadev.mikuwatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.hypot

class MikuSizeTest {
    private class Host : MikuController.Host {
        var resized = 0
        override fun requestFrame() {}
        override fun onClockMoved() {}
        override fun onMikuResized() { resized++ }
    }
    private val host = Host()

    /** About a Redmi Note 9 Pro: 1080 x 2400, density 2.75. */
    private fun phone(size: String) = MikuController(2.75f).also {
        it.host = host
        it.wallClock = { java.util.Calendar.getInstance().apply { set(2026, 4, 20, 10, 15, 0) } }
        it.setScreenShape(false)
        it.setScreen(1080, 2400)
        it.setInsets(0, 90, 0, 130)
        it.setSize(size)
    }

    private fun watch(size: String) = MikuController(2f).also {
        it.host = host
        it.wallClock = { java.util.Calendar.getInstance().apply { set(2026, 4, 20, 10, 15, 0) } }
        it.setScreenShape(true)
        it.setScreen(480, 480)
        it.setSize(size)
    }

    private fun MikuController.assertOnScreen(l: Float, t: Float, r: Float, b: Float, where: String) {
        val hw = mikuSize * MikuSize.HALF_W; val hh = mikuSize * MikuSize.HALF_H
        assertTrue("$where x=$mx", mx - hw >= l - 1f && mx + hw <= r + 1f)
        assertTrue("$where y=$my", my - hh >= t - 1f && my + hh <= b + 1f)
    }

    @Test fun `sizes picked in earlier versions keep their pixels`() {
        assertEquals(480 * .285f, watch("medium").mikuSize, .5f)
        assertEquals(480 * .46f, watch("giant").mikuSize, .5f)
        assertEquals(1080 * .22f, phone("small").mikuSize, .5f)
        assertEquals(1080 * .285f, phone("medium").mikuSize, .5f)
        assertEquals(1080 * .35f, phone("large").mikuSize, .5f)
        assertEquals(1080 * .46f, phone("giant").mikuSize, .5f)
    }

    @Test fun `without a choice only phones change`() {
        val p = FakePrefs()
        assertEquals("medium", Prefs.mikuSize(p, phone = false))
        assertEquals("p50", Prefs.mikuSize(p, phone = true))
        p.edit().putString(Prefs.KEY_MIKU_SIZE, "medium").apply()
        assertEquals("medium", Prefs.mikuSize(p, phone = true))
        p.edit().putString(Prefs.KEY_MIKU_SIZE, "p999").apply()
        assertEquals("p120", Prefs.mikuSize(p, phone = true))
        assertEquals("p80", Prefs.mikuSize(p, phone = false))
        p.edit().putString(Prefs.KEY_MIKU_SIZE, "pizza").apply()
        assertEquals("p50", Prefs.mikuSize(p, phone = true))
    }

    @Test fun `the largest phone size really is large and still fits both ways round`() {
        val c = phone("p120")
        assertEquals(1296f, c.mikuSize, 1f)
        assertTrue(c.mikuSize > 2.5f * phone("giant").mikuSize)
        c.assertOnScreen(0f, 90f, 1080f, 2270f, "upright")
        c.setScreen(2400, 1080); c.setInsets(90, 60, 130, 0)
        c.assertOnScreen(90f, 60f, 2270f, 1080f, "turned")
        assertTrue(c.mikuSize < 1100f)
        c.setScreen(1080, 2400); c.setInsets(0, 90, 0, 130)
        assertEquals("back to full size", 1296f, c.mikuSize, 1f)
    }

    @Test fun `a big Miku lives on the phone without leaving the screen`() {
        for (size in listOf("p50", "p85", "p120")) {
            val c = phone(size)
            var walked = 0f
            repeat(20_000) {
                val x = c.mx; val y = c.my
                when (it) {
                    3000 -> { c.onMikuDragStart(500f, 900f); c.onMikuDrag(1070f, 60f, .016f) }
                    3010 -> c.onMikuRelease(6000f, -7000f)
                    6000 -> c.throwLeek()
                    9000 -> c.startConcert()
                    12000 -> c.showTrick()
                    15000 -> c.triggerSteal()
                }
                c.update(.033f)
                walked += hypot(c.mx - x, c.my - y)
                assertTrue(c.mx.isFinite() && c.my.isFinite())
                c.assertOnScreen(0f, 90f, 1080f, 2270f, "$size step $it ${c.state}")
            }
            assertTrue("$size walked $walked", walked > 3000f)
        }
    }

    @Test fun `a big Miku stays inside the round watch`() {
        val c = watch("p80")
        repeat(20_000) {
            c.update(.033f)
            assertTrue("step $it", hypot(c.mx - 240f, c.my - 240f) + c.mikuSize * .40f < 240f)
        }
    }

    @Test fun `she shrinks for a game and grows back`() {
        for (kind in MiniGame.KINDS) {
            val c = phone("p120")
            host.resized = 0
            c.playGame(kind)
            assertEquals(1080 * .46f, c.mikuSize, 1f)
            assertEquals(1, host.resized)
            assertFalse("the whole window takes touches in a game", c.splitTouch)
            repeat(30) { c.update(.033f) }
            c.stopGame()
            assertEquals(1296f, c.mikuSize, 1f)
            assertEquals(2, host.resized)
            assertTrue(c.splitTouch)
        }
        // sizes that already fit do not touch the window
        val c = phone("medium"); host.resized = 0
        c.playGame(MiniGame.HOOP); c.stopGame()
        assertEquals(0, host.resized)
    }

    @Test fun `touches outside the body of a big Miku reach the app below`() {
        val c = phone("p120")
        assertTrue(c.touchW < c.mikuSize * .6f)
        assertTrue("room left and right of her", c.touchW < 1080f * .62f)
        assertFalse(watch("p80").splitTouch)
    }

    @Test fun `every drawing has a sharp version`() {
        for (style in MikuCharacter.STYLES) for (pose in MikuCharacter.POSES.keys) {
            val f = File("src/main/res/drawable-nodpi/${MikuCharacter.hdDrawableName(style, pose)}.webp")
            assertTrue(f.name, f.length() > 20_000)
        }
        assertEquals(0, SpriteStore.sampleFor(308f))
        assertEquals(2, SpriteStore.sampleFor(540f))
        assertEquals(1, SpriteStore.sampleFor(1296f))
    }
}
