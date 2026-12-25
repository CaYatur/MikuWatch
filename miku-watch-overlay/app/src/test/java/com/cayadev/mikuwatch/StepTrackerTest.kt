package com.cayadev.mikuwatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StepTrackerTest {

    @Test fun `counts from the first reading of the day`() {
        val t = StepTracker()
        assertEquals(0, t.onReading(5000f, "d1"))
        assertEquals(0, t.onReading(5999f, "d1"))
        assertEquals(1000, t.onReading(6000f, "d1"))
        assertEquals(0, t.onReading(6001f, "d1"))
        assertEquals(1001, t.count)
    }

    @Test fun `keeps today's count when the counter restarts after a reboot`() {
        val t = StepTracker("d1", 5000f, 7000f, 2000, 1000)
        assertEquals(0, t.onReading(10f, "d1"))
        assertEquals(2000, t.count)
        assertEquals(2500, t.onReading(510f, "d1"))
    }

    @Test fun `a new day starts at zero`() {
        val t = StepTracker("d1", 0f, 12000f, 12000, 10000)
        assertEquals(0, t.onReading(12050f, "d2"))
        assertEquals(0, t.count)
        assertEquals(1000, t.onReading(13050f, "d2"))
    }

    @Test fun `milestones above ten thousand come every five thousand`() {
        assertEquals(10000, StepTracker.milestoneFor(14999))
        assertEquals(15000, StepTracker.milestoneFor(15000))
        assertEquals(20000, StepTracker.milestoneFor(24999))
        assertEquals(0, StepTracker.milestoneFor(999))
    }

    @Test fun `does not ask for a write on every step`() {
        val t = StepTracker()
        t.onReading(0f, "d1")
        assertTrue(t.needsSave()) // new day
        t.markSaved()
        t.onReading(19f, "d1")
        assertFalse(t.needsSave())
        t.onReading(20f, "d1")
        assertTrue(t.needsSave())
    }
}
