package com.triread.app.ui.shelf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ByteBudgetLruTest {
    @Test
    fun evictsLeastRecentlyUsedItemWhenOverByteBudget() {
        val lru = ByteBudgetLru<String, Int>(sizeOf = { it.toLong() })
        lru.updateBudgetBytes(100)
        lru.put("a", 40)
        lru.put("b", 40)
        // 访问 a 让 b 变成最久未使用
        assertEquals(40, lru.get("a"))
        lru.put("c", 40)
        assertEquals(80L, lru.usedBytes)
        assertNull(lru.get("b"))
        assertTrue(lru.get("a") != null && lru.get("c") != null)
    }

    @Test
    fun replacingSameKeyAdjustsByteAccounting() {
        val lru = ByteBudgetLru<String, Int>(sizeOf = { it.toLong() })
        lru.updateBudgetBytes(500)
        lru.put("a", 100)
        lru.put("a", 60)
        assertEquals(60L, lru.usedBytes)
        assertEquals(1, lru.cachedCount)
    }

    @Test
    fun oversizedEntryIsNotCached() {
        val lru = ByteBudgetLru<String, Int>(sizeOf = { it.toLong() })
        lru.updateBudgetBytes(50)
        lru.put("huge", 80)
        assertNull(lru.get("huge"))
        assertEquals(0L, lru.usedBytes)
    }

    @Test
    fun shrinkingBudgetTrimsImmediatelyAndClearResets() {
        val lru = ByteBudgetLru<String, Int>(sizeOf = { it.toLong() })
        lru.updateBudgetBytes(200)
        lru.put("a", 70)
        lru.put("b", 70)
        lru.updateBudgetBytes(80)
        assertEquals(70L, lru.usedBytes)
        assertEquals(1, lru.cachedCount)
        lru.clear()
        assertEquals(0L, lru.usedBytes)
        assertEquals(0, lru.cachedCount)
    }
}
