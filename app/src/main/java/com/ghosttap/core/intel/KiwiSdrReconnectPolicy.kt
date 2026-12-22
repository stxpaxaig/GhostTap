package com.ghosttap.core.intel

/** Bounded exponential backoff for remote KiwiSDR session recovery. */
object KiwiSdrReconnectPolicy {
    const val MAX_ATTEMPTS = 3
    private val delaysMs = longArrayOf(1_000L, 2_000L, 4_000L)

    fun delayForAttempt(attempt: Int): Long? =
        delaysMs.getOrNull(attempt - 1)
}
