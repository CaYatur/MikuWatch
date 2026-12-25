package com.cayadev.mikuwatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MikuSwitchTest {

    @Test fun `existing users keep Miku on after the update`() {
        assertTrue(Prefs.mikuEnabled(FakePrefs()))
    }

    @Test fun `switching off is on disk at once and survives a restart`() {
        val p = FakePrefs()
        MikuSwitch.set(p, false)
        assertFalse(Prefs.mikuEnabled(p))
        assertFalse(Prefs.mikuEnabled(p.reopen()))
        MikuSwitch.set(p, true)
        assertTrue(Prefs.mikuEnabled(p.reopen()))
    }

    @Test fun `setting the same value again changes nothing`() {
        val p = FakePrefs()
        assertFalse(MikuSwitch.set(p, true))
        assertEquals(0, Prefs.enabledSeq(p))
    }

    @Test fun `a tile tap toggles once and an old tap is ignored`() {
        val p = FakePrefs()
        val tap = MikuSwitch.tapId(p)
        assertTrue(MikuSwitch.applyTap(p, tap))
        assertFalse(Prefs.mikuEnabled(p))
        // the system may deliver the same clicked id with a later refresh
        assertFalse(MikuSwitch.applyTap(p, tap))
        assertFalse(Prefs.mikuEnabled(p))
        // also after the user switched it back on somewhere else
        MikuSwitch.set(p, true)
        assertFalse(MikuSwitch.applyTap(p, tap))
        assertTrue(Prefs.mikuEnabled(p))
    }

    @Test fun `empty and unknown tile ids do nothing`() {
        val p = FakePrefs()
        assertFalse(MikuSwitch.applyTap(p, ""))
        assertFalse(MikuSwitch.applyTap(p, "settings"))
        assertTrue(Prefs.mikuEnabled(p))
    }

    @Test fun `broken stored values fall back to defaults`() {
        val p = FakePrefs()
        p.edit().putString(Prefs.KEY_FOCUS_MINUTES, "7").putString(Prefs.KEY_OPACITY, "x")
            .putString(Prefs.KEY_ANIM_SPEED, "warp").commit()
        assertEquals(25L * 60_000L, Prefs.focusDurationMs(p))
        assertEquals(1f, Prefs.opacityAlpha(p), 0f)
        assertEquals(Prefs.ANIM_SMOOTH, Prefs.animSpeed(p))
    }
}
