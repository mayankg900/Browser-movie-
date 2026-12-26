package com.example.engine

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure algorithmic stability engine for flagship sustained-speed downloads:
 * - Detects stalled sockets & crawling tail workers for instant seamless re-dial.
 * - Parses HTTP Retry-After headers and computes jittered congestion backoff.
 * - Computes honest real-time throughput stability percentage (0..100%).
 */
object DownloadStabilityEngine {
    const val STALL_TIMEOUT_MS = 5_000L
    const val SLOW_WORKER_DURATION_MS = 6_000L
    const val MIN_HEALTHY_PEER_BPS = 150L * 1024L // 150 KB/s baseline before relative checks apply
    const val SLOW_RATIO_THRESHOLD = 0.20 // worker < 20% of healthy peer average

    enum class WorkerHealth {
        HEALTHY,
        STALLED,
        TOO_SLOW
    }

    /**
     * Evaluates whether a multi-thread worker should disconnect and re-dial a fresher CDN socket.
     * Zero bytes are lost because the caller flushes buffered bytes before reconnecting.
     */
    fun evaluateWorkerHealth(
        timeSinceLastByteMs: Long,
        workerSpeedBps: Long,
        slowDurationMs: Long,
        healthyPeerMedianBps: Long,
        workerAgeMs: Long
    ): WorkerHealth {
        // Give fresh sockets TCP slow-start warm-up time
        if (workerAgeMs < 3_500L) return WorkerHealth.HEALTHY
        if (timeSinceLastByteMs >= STALL_TIMEOUT_MS) return WorkerHealth.STALLED

        if (healthyPeerMedianBps >= MIN_HEALTHY_PEER_BPS &&
            slowDurationMs >= SLOW_WORKER_DURATION_MS &&
            workerSpeedBps < (healthyPeerMedianBps * SLOW_RATIO_THRESHOLD).toLong()
        ) {
            return WorkerHealth.TOO_SLOW
        }
        return WorkerHealth.HEALTHY
    }

    fun medianBps(speeds: List<Long>): Long {
        val positive = speeds.filter { it > 0L }.sorted()
        if (positive.isEmpty()) return 0L
        val mid = positive.size / 2
        return if (positive.size % 2 == 0) {
            (positive[mid - 1] + positive[mid]) / 2L
        } else {
            positive[mid]
        }
    }

    /**
     * Parses numeric seconds from an HTTP Retry-After header and clamps safely.
     */
    fun parseRetryAfterMs(headerValue: String?, fallbackMs: Long): Long {
        val seconds = headerValue?.trim()?.toLongOrNull() ?: return fallbackMs.coerceIn(300L, 10_000L)
        return (seconds * 1000L).coerceIn(500L, 10_000L)
    }

    /**
     * Computes jittered backoff for transient HTTP 429/503/network drops to avoid
     * thundering-herd retries that crash server throughput.
     */
    fun computeAdaptiveBackoffMs(attempt: Int, isRateLimited: Boolean, jitterRatio: Double = 0.0): Long {
        val baseMs = if (isRateLimited) 900L else 300L
        val exp = (baseMs * (1L shl (attempt - 1).coerceIn(0, 4))).coerceAtMost(8_000L)
        val clampedJitter = jitterRatio.coerceIn(-0.25, 0.25)
        return (exp + (exp * clampedJitter)).toLong().coerceIn(250L, 10_000L)
    }

    /**
     * Returns an honest 0..100 stability percentage based on active throughput consistency.
     * Uses coefficient-of-variation (1 - stddev / mean) over non-zero recent samples.
     * Returns -1 if fewer than 4 active samples exist yet.
     */
    fun computeStabilityPercent(samples: List<Long>): Int {
        val active = samples.filter { it > 16L * 1024L } // ignore idle zero ticks
        if (active.size < 4) return -1
        val mean = active.average()
        if (mean <= 0.0) return -1
        var sumSq = 0.0
        for (s in active) {
            val diff = s - mean
            sumSq += diff * diff
        }
        val stdDev = sqrt(sumSq / active.size)
        val cv = stdDev / mean
        val score = ((1.0 - min(cv, 1.0)) * 100.0).roundToInt()
        return max(0, min(100, score))
    }
}
