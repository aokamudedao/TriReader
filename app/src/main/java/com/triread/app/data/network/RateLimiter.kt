package com.triread.app.data.network

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Serializes calls per source and enforces a minimum interval between requests.
 * [System.nanoTime] keeps it usable from plain JVM tests as well.
 */
class RateLimiter(private val minIntervalMs: Long) {
    private val mutex = Mutex()
    private var nextAllowedAtNanos = 0L

    suspend fun acquire() {
        mutex.withLock {
            val now = System.nanoTime()
            val waitNanos = nextAllowedAtNanos - now
            if (waitNanos > 0L) {
                delay(waitNanos / 1_000_000L + 1L)
            }
            val afterWait = System.nanoTime()
            nextAllowedAtNanos = maxOf(afterWait, nextAllowedAtNanos) + minIntervalMs * 1_000_000L
        }
    }
}
