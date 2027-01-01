package com.triread.app.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PrefetchPlannerTest {
    private val ids = listOf("c1", "c2", "c3", "c4", "c5")

    @Test
    fun returnsFollowingNChapters() {
        assertEquals(listOf("c2", "c3", "c4"), PrefetchPlanner.plan(ids, "c1", 3))
        assertEquals(listOf("c4", "c5"), PrefetchPlanner.plan(ids, "c3", 2))
    }

    @Test
    fun clipsAtEndOfBookAndHandlesInvalidInputs() {
        assertEquals(listOf("c5"), PrefetchPlanner.plan(ids, "c4", 8))
        assertTrue(PrefetchPlanner.plan(ids, "c5", 3).isEmpty())
        assertTrue(PrefetchPlanner.plan(ids, "missing", 3).isEmpty())
        assertTrue(PrefetchPlanner.plan(ids, "c1", 0).isEmpty())
        assertTrue(PrefetchPlanner.plan(emptyList(), "c1", 3).isEmpty())
    }

    @Test
    fun coercesExcessiveCountToMaxWindow() {
        val many = (1..30).map { "id$it" }
        assertEquals(10, PrefetchPlanner.plan(many, "id1", 50).size)
    }
}
