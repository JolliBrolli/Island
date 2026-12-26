package com.sameerasw.island.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandFlexTest {
    @Test fun cameraStaysStill() {
        assertEquals(0f, flexAt(0f, hold = 45f, reach = 215f), 0f)
        assertEquals(0f, flexAt(45f, hold = 45f, reach = 215f), 0f)
    }

    @Test fun bendsMoreTowardsTheEnd() {
        val bend = (45..215 step 10).map { flexAt(it.toFloat(), 45f, 215f) }
        assertTrue(bend.zipWithNext().all { (near, far) -> far > near })
        assertEquals(1f, flexAt(215f, 45f, 215f), 1e-4f)
    }

    @Test fun shortStubsStayStraight() {
        assertEquals(0f, flexAt(40f, hold = 45f, reach = 40f), 0f)
        assertEquals(0f, flexAt(46f, hold = 45f, reach = 46f), 0f)
        assertTrue(flexAt(60f, hold = 45f, reach = 60f) < 0.2f)
    }
}
