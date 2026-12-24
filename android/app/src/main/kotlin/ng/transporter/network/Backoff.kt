package ng.transporter.network

import kotlin.random.Random

/**
 * How long to wait before the next try: doubling from [baseMs] up to [maxMs], then a
 * random point in the upper half of that ("equal jitter"), so phones that lost the same
 * server don't all come back in the same second. [random] gives a number in [0, 1).
 */
class Backoff(
    private val baseMs: Long = 1_000L,
    private val maxMs: Long = 30_000L,
    private val random: () -> Double = { Random.nextDouble() },
) {
    private var attempt = 0

    @Synchronized
    fun next(): Long {
        val cap = (baseMs shl attempt.coerceAtMost(MAX_SHIFT)).coerceAtMost(maxMs)
        if (cap < maxMs) attempt++
        val half = cap / 2
        return half + (half * random().coerceIn(0.0, 1.0)).toLong()
    }

    @Synchronized
    fun reset() {
        attempt = 0
    }

    private companion object {
        const val MAX_SHIFT = 20
    }
}
