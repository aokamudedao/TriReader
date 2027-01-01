package com.triread.app.ui.shelf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ShelfMathTest {

    @Test
    fun geometryMatchesReferenceProportions() {
        assertEquals(15.48f, ShelfGeometry.spineFor(360f), 0.01f)
        assertEquals(26.48f, ShelfGeometry.pitchFor(360f), 0.01f)
        assertEquals(115.2f, ShelfGeometry.coverFor(360f), 0.01f)
        assertTrue(ShelfGeometry.spineFor(200f) >= 14f)
        assertTrue(ShelfGeometry.coverFor(1000f) <= 128f)

        val cover = ShelfGeometry.coverFor(360f)
        val height = ShelfGeometry.bodyHeight(cover)
        val origin = ShelfGeometry.origin(cover, height, 1f)
        // Pulled-out selected book slides left and lifts above the shelf.
        assertTrue(origin.x < 0f)
        assertTrue(ShelfGeometry.rowHeight(cover, height) > height)
        // Resting book is only offset by baseY.
        val resting = ShelfGeometry.origin(cover, height, 0f)
        assertEquals(0f, resting.x, 0.001f)
        assertEquals(ShelfGeometry.baseY(cover, height), resting.y, 0.001f)
    }

    @Test
    fun weightPeaksAtCenterAndVanishesOutsideRadius() {
        assertEquals(1f, ShelfGeometry.weight(0f), 0.0001f)
        assertTrue(ShelfGeometry.weight(0.5f) < 1f)
        assertEquals(0f, ShelfGeometry.weight(ShelfGeometry.RADIUS), 0.0001f)
        assertEquals(0f, ShelfGeometry.weight(3f), 0.0001f)
        assertEquals(ShelfGeometry.weight(-1f), ShelfGeometry.weight(1f), 0.0001f)
    }

    @Test
    fun spineRunsKeepLatinWordsTogether() {
        assertEquals(listOf("Re:Zero", "魔", "法"), archiveSpineRuns("Re:Zero 魔法"))
        assertEquals(listOf("轻", "小", "说"), archiveSpineRuns("轻小说"))
        assertEquals(listOf("Volume 1"), archiveSpineRuns("Volume 1"))
        assertTrue(archiveSpineRuns("   ").isEmpty())
    }

    @Test
    fun lowVelocitySettlesOnNearestLane() {
        val sim = ShelfFling(position = 1.3f, velocity = 0f)
        assertEquals(1f, sim.target, 0.001f)
        assertTrue(abs(sim.valueAt(2f) - 1f) < 0.01f)
        assertTrue(sim.isDone(2f))
    }

    @Test
    fun smoothFlingStartsFromCurrentPositionAndEndsOnDetent() {
        val sim = ShelfFling(position = 1.1f, velocity = 8f)
        assertEquals(1.1f, sim.valueAt(0f), 0.05f)
        assertTrue(sim.target >= 2f)
        assertEquals(sim.target, sim.valueAt(5f), 0.001f)
        assertTrue(sim.isDone(5f))
    }

    @Test
    fun backwardFlingLandsOnEarlierDetent() {
        val sim = ShelfFling(position = 2.9f, velocity = -8f)
        assertTrue(sim.target <= 1f)
        assertEquals(sim.target, sim.valueAt(5f), 0.001f)
        assertTrue(sim.isDone(5f))
    }

    @Test
    fun poseWrapsFocusForInfiniteCarousel() {
        val pose = ShelfPose(initialCount = 4)
        pose.edgeSlots = 3
        pose.logicalFocus = 0f
        assertEquals(3f, pose.focus, 0.001f)
        pose.logicalFocus = -0.25f
        assertEquals(6.75f, pose.focus, 0.001f)
        assertEquals(0, pose.bookIndex(3))
        assertEquals(3, pose.bookIndex(6))
        assertEquals(3, pose.bookIndex(2))
        assertEquals(0, pose.bookIndex(3 + 4))

        pose.logicalFocus = 4.2f
        assertEquals(3.2f, pose.focus, 0.001f)
        // Slot 4 belongs to the next loop cycle once focus moved past lane 4.
        assertEquals(5, pose.logicalLane(4))
    }

    @Test
    fun poseClampsWhenNotRepeating() {
        val pose = ShelfPose(initialCount = 3)
        pose.repeatFill = false
        pose.move(5f, allowWrap = false)
        assertEquals(2f, pose.logicalFocus, 0.001f)
        pose.move(-1f, allowWrap = false)
        assertEquals(0f, pose.logicalFocus, 0.001f)
        assertNotNull(pose.logicalLane(2))
    }

    @Test
    fun singleBookPoseDoesNotWrap() {
        val pose = ShelfPose(initialCount = 1)
        pose.move(2f)
        assertEquals(0f, pose.logicalFocus, 0.001f)
        assertEquals(0, pose.bookIndex(5))
        assertNull((null as Int?))
    }
}
