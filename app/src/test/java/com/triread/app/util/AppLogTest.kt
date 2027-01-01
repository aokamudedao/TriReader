package com.triread.app.util

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AppLogTest {
    @Before
    fun setUp() {
        AppLog.clear()
    }

    @After
    fun tearDown() {
        AppLog.clear()
    }

    @Test
    fun `captures info warn and error entries with tag and throwable summary`() {
        AppLog.i("Repo", "hello")
        AppLog.w("Repo", "careful")
        AppLog.e("Reader", "boom", IllegalStateException("bad state"))

        val list = AppLog.snapshot()
        assertEquals(3, list.size)
        assertEquals('I', list[0].level)
        assertEquals("Repo", list[0].tag)
        assertEquals("hello", list[0].message)
        assertEquals('W', list[1].level)
        assertEquals("careful", list[1].message)
        assertEquals('E', list[2].level)
        assertEquals("Reader", list[2].tag)
        assertTrue(list[2].message.contains("boom"))
        assertTrue(list[2].message.contains("IllegalStateException"))
        assertTrue(list[2].message.contains("bad state"))
    }

    @Test
    fun `ring buffer keeps only newest 600 entries`() {
        repeat(650) { AppLog.i("Loop", "m$it") }
        val list = AppLog.snapshot()
        assertEquals(600, list.size)
        assertEquals("m50", list.first().message)
        assertEquals("m649", list.last().message)
    }

    @Test
    fun `formatAll includes header and entries and clear resets state`() {
        AppLog.i("Diag", "ping")
        val text = AppLog.formatAll()
        assertTrue(text.contains("TriReader 诊断日志"))
        assertTrue(text.contains("TriReader "))
        assertTrue(text.contains("I/Diag: ping"))

        AppLog.clear()
        assertTrue(AppLog.snapshot().isEmpty())
        assertTrue(AppLog.formatAll().contains("暂无日志"))
    }

    @Test
    fun `version counter advances on write and clear`() {
        val start = AppLog.version.value
        AppLog.i("V", "one")
        val afterWrite = AppLog.version.value
        assertTrue(afterWrite > start)
        AppLog.clear()
        assertTrue(AppLog.version.value > afterWrite)
    }
}
