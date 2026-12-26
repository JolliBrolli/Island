package com.sameerasw.island.ui

import com.sameerasw.island.plugins.brief.orbPageAfter
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

class IslandOrbTest {
    private val card = IslandLayoutSpec(expandedWidth = 380.dp, expandedCorner = 80.dp)

    @Test fun sizeSettingsShapeTheBall() {
        val ball = card.asOrb(380.dp, 432.dp)
        assertTrue(card.copy(expandedCorner = 30.dp).asOrb(380.dp, 432.dp).orbRoundness > ball.orbRoundness)
        assertEquals(ball.orbHeight.value + 10f, card.copy(expandedOffsetY = 10.dp).asOrb(380.dp, 432.dp).orbHeight.value, 0.01f)
        // Every step of the sliders counts, also where the wide card would already fill the screen
        val widths = (200..580 step 20).map { card.asOrb(it.dp, 432.dp).orbWidth.value }
        assertTrue(widths.drop(2).zipWithNext().all { (a, b) -> b > a })
        assertEquals(200.dp, card.asOrb(900.dp, 200.dp).orbWidth)
    }

    @Test fun blurFillsTheBallWithoutLeakingOut() {
        for (size in listOf(Size(816f, 621f), Size(600f, 600f), Size(1200f, 700f), Size(400f, 120f))) for (roundness in listOf(2.2f, 3.5f, 5f)) {
            val form = OrbForm(120f, maxOf(size.height, 121f), roundness)
            val parts = IslandOrb.cover(size, form)
            // Distance from a point to the nearest part, negative inside
            fun distance(p: Offset) = parts.minOf { (half, corner) ->
                val x = kotlin.math.abs(p.x - size.width / 2f) - half.width + corner
                val y = kotlin.math.abs(p.y - size.height / 2f) - half.height + corner
                kotlin.math.hypot(maxOf(x, 0f), maxOf(y, 0f)) + minOf(maxOf(x, y), 0f) - corner
            }
            for (step in 0..200) {
                val off = distance(form.point(size, step / 200f * PI.toFloat() / 2f))
                assertTrue("$size $roundness $step $off", off > -3f && off < 6f)
            }
        }
    }

    @Test fun neverSlidesOffTheCamera() =
        assertEquals(0.dp, card.copy(expandedOffsetY = 10.dp).asOrb(380.dp, 432.dp).expandedOffsetY)

    @Test fun widthFollowsTheOutlineAtEveryHeight() {
        for (roundness in listOf(2.2f, 4f)) {
            val size = Size(816f, 621f)
            val form = OrbForm(120f, size.height, roundness)
            for (step in 1..99) {
                val at = form.point(size, step / 100f * PI.toFloat() / 2f)
                assertEquals(at.x - size.width / 2f, form.halfWidth(size, at.y), 1f)
                assertEquals(form.halfWidth(size, at.y), form.halfWidth(size, size.height - at.y), 1f)
            }
            // Padding narrows it, and so do the icons near the bottom
            val open = com.sameerasw.island.plugins.brief.orbHalfRoom(form, size, 480f, 0f, 0f, 621f)
            assertEquals(open - 30f, com.sameerasw.island.plugins.brief.orbHalfRoom(form, size, 480f, 30f, 0f, 621f), 0.01f)
            assertEquals(open, com.sameerasw.island.plugins.brief.orbHalfRoom(form, size, 480f, 0f, 105f, 500f), 0f)
            assertTrue(com.sameerasw.island.plugins.brief.orbHalfRoom(form, size, 480f, 0f, 105f, 400f) < open)
        }
    }

    @Test fun swipesTurnOnePageAndStopAtTheEnds() {
        assertEquals(1, orbPageAfter(0, -0.3f, -1..1))
        assertEquals(-1, orbPageAfter(0, 0.3f, -1..1))
        assertEquals(0, orbPageAfter(0, 0.05f, -1..1))
        assertEquals(1, orbPageAfter(1, -0.9f, -1..1))
        assertEquals(0, orbPageAfter(0, 0.9f, 0..1))
    }

    @Test fun pullGetsHarderAndNeverRunsAway() {
        assertEquals(0f, orbPullShare(-50f, 600f), 0f)
        assertTrue(orbPullShare(60f, 600f) > orbPullShare(30f, 600f))
        assertTrue(orbPullShare(5000f, 600f) <= 0.16f)
    }

    @Test fun cardsKeepOneWidthInsideTheBall() {
        val size = Size(1000f, 800f)
        val form = OrbForm(120f, size.height, 2.6f)
        val room = { y: Float -> com.sameerasw.island.plugins.brief.orbHalfRoom(form, size, y, 30f, 100f, 500f) }
        for (needed in listOf(0f, 160f, 340f, 5000f)) {
            val (half, top, bottom) = com.sameerasw.island.plugins.brief.orbWindow(150f, 660f, 40f, needed, room)
            assertTrue(half > 0f && top >= 150f && bottom <= 660f && bottom > top)
            assertTrue(room(top + 40f) >= half - 0.01f && room(bottom - 40f) >= half - 0.01f)
        }
        // One card gets more width than a long list, and a flick turns the page without a long drag
        assertTrue(com.sameerasw.island.plugins.brief.orbWindow(150f, 660f, 40f, 160f, room).first >= com.sameerasw.island.plugins.brief.orbWindow(150f, 660f, 40f, 5000f, room).first)
        assertEquals(1, orbPageAfter(0, -0.1f, -1..1, flicked = true))
    }

    @Test fun cardsShrinkToFitButNeverGrow() {
        assertEquals(0.5f, IslandOrb.fit(300, 200, 220f, 100f), 0f)
        assertEquals(1f, IslandOrb.fit(100, 50, 220f, 100f), 0f)
        assertEquals(1f, IslandOrb.fit(0, 0, 220f, 100f), 0f)
    }

    @Test fun iconsKeepTheSameGapToTheEdgeWhateverTheShape() {
        for (size in listOf(Size(800f, 580f), Size(600f, 600f), Size(1200f, 500f))) for (roundness in listOf(2f, 2.2f, 3.5f)) {
            val form = OrbForm(120f, size.height, roundness)
            val edge = (0 until 4000).map { form.point(size, it / 4000f * 2f * PI.toFloat()) }
            val curve = OrbCurve(size, form, 60f)
            assertEquals(Offset(size.width / 2f, size.height - 60f), curve.at(0f))
            for (step in 0..10) {
                val right = curve.at(curve.reach * step / 10f)
                val left = curve.at(-curve.reach * step / 10f)
                assertEquals(size.width, right.x + left.x, 0.01f)
                assertEquals("$size $roundness $step", 60f, edge.minOf { (it - right).getDistance() }, 3f)
            }
        }
    }

    @Test fun onlyTheOrbMakesRoomForTheStrip() {
        assertFalse(card.orb)
        assertEquals(0.dp, card.withStrip(true).stripRoom)
        assertEquals(0.dp, card.asOrb(380.dp, 432.dp).withStrip(false).stripRoom)
        assertEquals(48.dp, card.asOrb(380.dp, 432.dp).withStrip(true).stripRoom)
    }
}
