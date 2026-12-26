package com.example.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToLong

enum class SpeedTestPhase(val label: String) {
    IDLE("Ready"),
    PING("Measuring Ping & Jitter"),
    DOWNLOAD("Testing Parallel Download"),
    UPLOAD("Testing Upload Throughput"),
    COMPLETE("Completed"),
    ERROR("Failed")
}

data class SpeedBenchmarkState(
    val phase: SpeedTestPhase = SpeedTestPhase.IDLE,
    val progress: Float = 0f,
    val currentDownloadMbps: Double = 0.0,
    val peakDownloadMbps: Double = 0.0,
    val avgDownloadMbps: Double = 0.0,
    val currentUploadMbps: Double = 0.0,
    val peakUploadMbps: Double = 0.0,
    val avgUploadMbps: Double = 0.0,
    val pingMs: Long? = null,
    val jitterMs: Long? = null,
    val dnsMs: Long? = null,
    val protocol: String = "",
    val downloadHistoryBps: List<Long> = List(24) { 0L },
    val uploadHistoryBps: List<Long> = List(24) { 0L },
    val totalDownloadBytes: Long = 0L,
    val totalUploadBytes: Long = 0L,
    val errorMessage: String = "",
    val testedAtMs: Long = 0L
) {
    val isRunning: Boolean
        get() = phase == SpeedTestPhase.PING ||
            phase == SpeedTestPhase.DOWNLOAD ||
            phase == SpeedTestPhase.UPLOAD
}

/**
 * Real multi-stream Download, Upload, Latency & Jitter speed benchmark engine
 * using Cloudflare's public HTTPS speed-test edge (no API keys, zero simulated numbers).
 */
object SpeedBenchmarkEngine {
    private const val EDGE_HOST = "speed.cloudflare.com"
    private const val PING_URL = "https://speed.cloudflare.com/__down?bytes=0"
    private const val DOWNLOAD_STREAM_BYTES = 10_000_000L // 10 MB per stream
    private const val DOWNLOAD_STREAMS = 4
    private const val UPLOAD_STREAM_BYTES = 3_000_000L // 3 MB per stream
    private const val UPLOAD_STREAMS = 2
    private const val MAX_PHASE_DURATION_MS = 9_000L
    private const val PING_SAMPLES = 5

    private val OCTET_STREAM = "application/octet-stream".toMediaType()
    private val UPLOAD_CHUNK = ByteArray(64 * 1024) { idx -> (idx * 31 + 7).toByte() }

    suspend fun runFullBenchmark(
        useParallelSockets: Boolean,
        onUpdate: (SpeedBenchmarkState) -> Unit
    ): SpeedBenchmarkState = withContext(Dispatchers.IO) {
        var state = SpeedBenchmarkState(
            phase = SpeedTestPhase.PING,
            progress = 0.05f
        )
        onUpdate(state)

        try {
            // 1) DNS warm + real latency / jitter measurement
            val dnsTime = CachedDns.warmHost(EDGE_HOST)
            val latencies = mutableListOf<Long>()
            var negotiatedProtocol = ""

            repeat(PING_SAMPLES) { idx ->
                val startNs = System.nanoTime()
                val req = Request.Builder()
                    .url(PING_URL)
                    .get()
                    .header("Cache-Control", "no-store")
                    .header("User-Agent", NetworkClientProvider.DEFAULT_MOBILE_UA)
                    .build()
                NetworkClientProvider.speedTestClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("Edge probe HTTP ${resp.code}")
                    if (negotiatedProtocol.isBlank()) {
                        negotiatedProtocol = resp.protocol.toString().uppercase()
                    }
                    resp.body?.bytes()
                }
                val rttMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                latencies.add(rttMs)
                state = state.copy(
                    pingMs = latencies.minOrNull(),
                    jitterMs = computeJitterMs(latencies),
                    dnsMs = dnsTime.takeIf { it >= 0L },
                    protocol = negotiatedProtocol,
                    progress = 0.05f + ((idx + 1).toFloat() / PING_SAMPLES) * 0.15f
                )
                onUpdate(state)
                delay(60L)
            }

            // 2) Multi-stream real Download benchmark
            state = state.copy(
                phase = SpeedTestPhase.DOWNLOAD,
                progress = 0.22f
            )
            onUpdate(state)

            val dlClient = if (useParallelSockets) {
                NetworkClientProvider.speedTestParallelClient
            } else {
                NetworkClientProvider.speedTestClient
            }

            val dlBytesAtomic = AtomicLong(0L)
            val dlStartNs = System.nanoTime()
            val dlHistory = ArrayDeque<Long>(24).apply { repeat(24) { addLast(0L) } }
            var peakDlMbps = 0.0

            coroutineScope {
                val sampler = launch {
                    var lastBytes = 0L
                    var lastTimeNs = System.nanoTime()
                    while (isActive) {
                        delay(250L)
                        val nowNs = System.nanoTime()
                        val totalBytes = dlBytesAtomic.get()
                        val deltaBytes = max(0L, totalBytes - lastBytes)
                        val deltaSec = ((nowNs - lastTimeNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                        val instantBps = (deltaBytes / deltaSec).toLong()
                        val instantMbps = bytesPerSecToMbps(instantBps.toDouble())
                        peakDlMbps = max(peakDlMbps, instantMbps)
                        val elapsedMs = (nowNs - dlStartNs) / 1_000_000L
                        val overallMbps = bytesPerSecToMbps(
                            totalBytes / ((nowNs - dlStartNs) / 1_000_000_000.0).coerceAtLeast(0.1)
                        )

                        dlHistory.removeFirst()
                        dlHistory.addLast(instantBps)
                        lastBytes = totalBytes
                        lastTimeNs = nowNs

                        state = state.copy(
                            currentDownloadMbps = instantMbps,
                            peakDownloadMbps = peakDlMbps,
                            avgDownloadMbps = overallMbps,
                            totalDownloadBytes = totalBytes,
                            downloadHistoryBps = dlHistory.toList(),
                            progress = (0.22f + (elapsedMs.toFloat() / MAX_PHASE_DURATION_MS) * 0.40f)
                                .coerceIn(0.22f, 0.62f)
                        )
                        onUpdate(state)
                    }
                }

                try {
                    val deadlineNs = dlStartNs + MAX_PHASE_DURATION_MS * 1_000_000L
                    (0 until DOWNLOAD_STREAMS).map { streamIdx ->
                        async(Dispatchers.IO) {
                            runDownloadStream(dlClient, streamIdx, deadlineNs, dlBytesAtomic)
                        }
                    }.awaitAll()
                } finally {
                    sampler.cancel()
                }
            }

            val dlElapsedSec = ((System.nanoTime() - dlStartNs) / 1_000_000_000.0).coerceAtLeast(0.1)
            val totalDlBytes = dlBytesAtomic.get()
            if (totalDlBytes <= 0L) throw IOException("No download data received from speed edge")
            val finalDlMbps = bytesPerSecToMbps(totalDlBytes / dlElapsedSec)
            peakDlMbps = max(peakDlMbps, finalDlMbps)

            state = state.copy(
                phase = SpeedTestPhase.UPLOAD,
                currentDownloadMbps = finalDlMbps,
                avgDownloadMbps = finalDlMbps,
                peakDownloadMbps = peakDlMbps,
                totalDownloadBytes = totalDlBytes,
                progress = 0.64f
            )
            onUpdate(state)

            // 3) Multi-stream real Upload benchmark
            val ulBytesAtomic = AtomicLong(0L)
            val ulStartNs = System.nanoTime()
            val ulHistory = ArrayDeque<Long>(24).apply { repeat(24) { addLast(0L) } }
            var peakUlMbps = 0.0

            coroutineScope {
                val sampler = launch {
                    var lastBytes = 0L
                    var lastTimeNs = System.nanoTime()
                    while (isActive) {
                        delay(250L)
                        val nowNs = System.nanoTime()
                        val totalBytes = ulBytesAtomic.get()
                        val deltaBytes = max(0L, totalBytes - lastBytes)
                        val deltaSec = ((nowNs - lastTimeNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                        val instantBps = (deltaBytes / deltaSec).toLong()
                        val instantMbps = bytesPerSecToMbps(instantBps.toDouble())
                        peakUlMbps = max(peakUlMbps, instantMbps)
                        val elapsedMs = (nowNs - ulStartNs) / 1_000_000L
                        val overallMbps = bytesPerSecToMbps(
                            totalBytes / ((nowNs - ulStartNs) / 1_000_000_000.0).coerceAtLeast(0.1)
                        )

                        ulHistory.removeFirst()
                        ulHistory.addLast(instantBps)
                        lastBytes = totalBytes
                        lastTimeNs = nowNs

                        state = state.copy(
                            currentUploadMbps = instantMbps,
                            peakUploadMbps = peakUlMbps,
                            avgUploadMbps = overallMbps,
                            totalUploadBytes = totalBytes,
                            uploadHistoryBps = ulHistory.toList(),
                            progress = (0.64f + (elapsedMs.toFloat() / MAX_PHASE_DURATION_MS) * 0.34f)
                                .coerceIn(0.64f, 0.98f)
                        )
                        onUpdate(state)
                    }
                }

                try {
                    val deadlineNs = ulStartNs + MAX_PHASE_DURATION_MS * 1_000_000L
                    (0 until UPLOAD_STREAMS).map {
                        async(Dispatchers.IO) {
                            runUploadStream(deadlineNs, ulBytesAtomic)
                        }
                    }.awaitAll()
                } finally {
                    sampler.cancel()
                }
            }

            val ulElapsedSec = ((System.nanoTime() - ulStartNs) / 1_000_000_000.0).coerceAtLeast(0.1)
            val totalUlBytes = ulBytesAtomic.get()
            val finalUlMbps = bytesPerSecToMbps(totalUlBytes / ulElapsedSec)
            peakUlMbps = max(peakUlMbps, finalUlMbps)

            state = state.copy(
                phase = SpeedTestPhase.COMPLETE,
                progress = 1f,
                currentUploadMbps = finalUlMbps,
                avgUploadMbps = finalUlMbps,
                peakUploadMbps = peakUlMbps,
                totalUploadBytes = totalUlBytes,
                testedAtMs = System.currentTimeMillis()
            )
            onUpdate(state)
            state
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            val errorState = state.copy(
                phase = SpeedTestPhase.ERROR,
                progress = 0f,
                errorMessage = e.message?.take(120) ?: "Speed test could not reach edge server"
            )
            onUpdate(errorState)
            errorState
        }
    }

    private fun runDownloadStream(
        client: okhttp3.OkHttpClient,
        streamIndex: Int,
        deadlineNs: Long,
        counter: AtomicLong
    ) {
        val url = "https://speed.cloudflare.com/__down?bytes=$DOWNLOAD_STREAM_BYTES&s=$streamIndex&t=${System.nanoTime()}"
        val req = Request.Builder()
            .url(url)
            .get()
            .header("Cache-Control", "no-store")
            .header("Accept-Encoding", "identity")
            .header("User-Agent", NetworkClientProvider.DEFAULT_MOBILE_UA)
            .build()

        runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return
                val stream = resp.body?.byteStream() ?: return
                val buffer = ByteArray(128 * 1024)
                while (System.nanoTime() < deadlineNs) {
                    val read = stream.read(buffer)
                    if (read == -1) break
                    counter.addAndGet(read.toLong())
                }
            }
        }
    }

    private fun runUploadStream(
        deadlineNs: Long,
        counter: AtomicLong
    ) {
        val body = object : RequestBody() {
            override fun contentType() = OCTET_STREAM
            override fun contentLength(): Long = UPLOAD_STREAM_BYTES
            override fun writeTo(sink: BufferedSink) {
                var remaining = UPLOAD_STREAM_BYTES
                while (remaining > 0L && System.nanoTime() < deadlineNs) {
                    val toWrite = minOf(UPLOAD_CHUNK.size.toLong(), remaining).toInt()
                    sink.write(UPLOAD_CHUNK, 0, toWrite)
                    remaining -= toWrite.toLong()
                    counter.addAndGet(toWrite.toLong())
                }
                sink.flush()
            }
        }

        val req = Request.Builder()
            .url("https://speed.cloudflare.com/__up")
            .post(body)
            .header("Cache-Control", "no-store")
            .header("User-Agent", NetworkClientProvider.DEFAULT_MOBILE_UA)
            .build()

        runCatching {
            NetworkClientProvider.speedTestClient.newCall(req).execute().use { resp ->
                resp.body?.close()
            }
        }
    }

    fun bytesPerSecToMbps(bytesPerSec: Double): Double {
        if (bytesPerSec <= 0.0) return 0.0
        return (bytesPerSec * 8.0) / 1_000_000.0
    }

    fun computeJitterMs(samples: List<Long>): Long {
        if (samples.size < 2) return 0L
        var diffSum = 0.0
        for (i in 1 until samples.size) {
            diffSum += abs(samples[i] - samples[i - 1]).toDouble()
        }
        return (diffSum / (samples.size - 1)).roundToLong()
    }
}
