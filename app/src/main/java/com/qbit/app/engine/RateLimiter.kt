package com.qbit.app.engine

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A token-bucket shared across all segments/tasks, so a global speed limit
 * is enforced as one aggregate rate (not N x limit).
 */
class RateLimiter {
    @Volatile var limitBytesPerSec: Long = 0L // 0 = unlimited

    private val mutex = Mutex()
    private var tokens = 0.0
    private var lastNanos = System.nanoTime()

    private fun refillLocked() {
        val now = System.nanoTime()
        val elapsedSec = (now - lastNanos) / 1_000_000_000.0
        lastNanos = now
        val l = limitBytesPerSec
        if (l > 0) tokens = minOf(l.toDouble(), tokens + elapsedSec * l)
    }

    suspend fun acquire(bytes: Long) {
        val l = limitBytesPerSec
        if (l <= 0 || bytes <= 0) return
        while (true) {
            val waitMs = mutex.withLock {
                refillLocked()
                if (tokens >= bytes) {
                    tokens -= bytes
                    0L
                } else {
                    val need = bytes - tokens
                    (need / l * 1000.0).toLong() + 1
                }
            }
            if (waitMs == 0L) return
            delay(waitMs)
        }
    }
}
