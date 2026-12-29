package com.example.engine

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.data.local.DownloadEntity
import com.example.data.local.DownloadSegmentEntity
import com.example.data.model.AppSettings
import com.example.data.model.DownloadStatus
import com.example.data.model.PendingDownloadRequest
import com.example.data.model.SegmentStatus
import com.example.data.repository.AeroRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

class MultiThreadDownloadEngine(
    private val context: Context,
    private val repository: AeroRepository,
    private val networkDiagnostics: NetworkDiagnostics
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<Long, Job>()
    private val activeSpeeds = ConcurrentHashMap<Long, Long>()

    @Volatile
    private var currentSettings: AppSettings = AppSettings()

    private val _aggregateSpeedBps = MutableStateFlow(0L)
    val aggregateSpeedBps: StateFlow<Long> = _aggregateSpeedBps.asStateFlow()

    private val _peakAggregateSpeedBps = MutableStateFlow(0L)
    val peakAggregateSpeedBps: StateFlow<Long> = _peakAggregateSpeedBps.asStateFlow()

    private val _speedStabilityPercent = MutableStateFlow(-1)
    val speedStabilityPercent: StateFlow<Int> = _speedStabilityPercent.asStateFlow()

    private val _autoRecoveriesCount = MutableStateFlow(0)
    val autoRecoveriesCount: StateFlow<Int> = _autoRecoveriesCount.asStateFlow()

    private val _speedHistory = MutableStateFlow(List(30) { 0L })
    val speedHistory: StateFlow<List<Long>> = _speedHistory.asStateFlow()

    private val _lastNotice = MutableStateFlow<String?>(null)
    val lastNotice: StateFlow<String?> = _lastNotice.asStateFlow()

    private class WorkerTelemetry(
        val workerId: Int,
        @Volatile var activeCall: okhttp3.Call? = null,
        @Volatile var lastReadNs: Long = System.nanoTime(),
        @Volatile var startedNs: Long = System.nanoTime(),
        @Volatile var recentBps: Long = 0L,
        @Volatile var lastSampleBytes: Long = 0L,
        @Volatile var lastSampleNs: Long = System.nanoTime(),
        @Volatile var slowDurationMs: Long = 0L,
        @Volatile var triggeredByWatchdog: Boolean = false
    ) {
        val sessionBytes = AtomicLong(0L)
    }

    private class RuntimeSegment(
        val index: Int,
        val startByte: Long,
        @Volatile var endByte: Long,
        initialDownloaded: Long,
        initialStatus: SegmentStatus
    ) {
        val downloadedBytes = AtomicLong(initialDownloaded)
        @Volatile var status: SegmentStatus = initialStatus
        @Volatile var lastPersistedDownloaded: Long = initialDownloaded
        @Volatile var lastPersistedEnd: Long = endByte
        @Volatile var lastPersistedStatus: SegmentStatus = initialStatus
        @Volatile var inFlightEnd: Long = startByte + initialDownloaded - 1L
    }

    init {
        scope.launch {
            repository.settings.collect { settings ->
                currentSettings = settings
            }
        }
        // Reset stale "downloading" items from any prior crashed/killed process back to PAUSED so user can resume cleanly
        scope.launch {
            val unfinished = repository.getUnfinishedDownloads()
            unfinished.forEach { entity ->
                if (entity.downloadStatus == DownloadStatus.DOWNLOADING ||
                    entity.downloadStatus == DownloadStatus.PROBING
                ) {
                    repository.updateDownloadStatus(entity.id, DownloadStatus.PAUSED.name, 0L)
                }
            }
        }
        // Global sparkline & stability ticker
        scope.launch {
            while (isActive) {
                val totalSpeed = activeSpeeds.values.sum()
                _aggregateSpeedBps.value = totalSpeed
                if (totalSpeed > _peakAggregateSpeedBps.value) {
                    _peakAggregateSpeedBps.value = totalSpeed
                }
                val nextHistory = _speedHistory.value.drop(1) + totalSpeed
                _speedHistory.value = nextHistory
                _speedStabilityPercent.value = if (activeJobs.isEmpty()) {
                    -1
                } else {
                    DownloadStabilityEngine.computeStabilityPercent(nextHistory.takeLast(16))
                }
                if (activeJobs.isEmpty()) {
                    DownloadForegroundService.stop(context)
                }
                delay(700L)
            }
        }
    }

    fun clearNotice() {
        _lastNotice.value = null
    }

    suspend fun enqueue(
        request: PendingDownloadRequest,
        threadCount: Int = currentSettings.defaultThreads
    ): Long {
        val cleanUrl = request.url.trim()
        if (!FormatUtils.isSafeHttpUrl(cleanUrl)) {
            _lastNotice.value = "Only HTTP/HTTPS download URLs are supported"
            return -1L
        }

        val initialName = request.suggestedFileName.trim().ifBlank {
            FormatUtils.extractFileName(cleanUrl, mimeType = request.mimeType)
        }
        val safeName = FormatUtils.sanitizeFileName(initialName)
        val mime = FormatUtils.inferMimeType(safeName, request.mimeType)
        val targetDir = resolveDownloadDirectory()
        val uniqueFile = uniqueFileInDir(targetDir, safeName)

        val entity = DownloadEntity(
            url = cleanUrl,
            fileName = uniqueFile.name,
            savePath = uniqueFile.absolutePath,
            mimeType = mime,
            totalBytes = request.contentLength,
            downloadedBytes = 0L,
            status = DownloadStatus.QUEUED.name,
            threadCount = threadCount.coerceIn(1, 16),
            referer = request.referer,
            cookies = request.cookies,
            userAgent = request.userAgent.ifBlank { NetworkClientProvider.DEFAULT_MOBILE_UA }
        )

        val id = repository.createDownload(entity)
        tryStartQueued()
        return id
    }

    fun pause(downloadId: Long) {
        val job = activeJobs.remove(downloadId)
        activeSpeeds.remove(downloadId)
        job?.cancel()
        scope.launch {
            repository.updateDownloadStatus(downloadId, DownloadStatus.PAUSED.name, 0L)
            tryStartQueued()
        }
    }

    fun resume(downloadId: Long) {
        if (activeJobs.containsKey(downloadId)) return
        if (currentSettings.wifiOnly && !networkDiagnostics.isWifiConnected()) {
            _lastNotice.value = "Wi-Fi Only mode is enabled in Boost settings"
            return
        }
        scope.launch {
            repository.updateDownloadStatus(downloadId, DownloadStatus.QUEUED.name, 0L, "")
            tryStartQueued()
        }
    }

    fun pauseAll() {
        val ids = activeJobs.keys.toList()
        ids.forEach { pause(it) }
    }

    fun delete(downloadId: Long, deleteLocalFile: Boolean = true) {
        val job = activeJobs.remove(downloadId)
        activeSpeeds.remove(downloadId)
        job?.cancel()
        scope.launch {
            val item = repository.getDownload(downloadId)
            if (deleteLocalFile && item != null) {
                if (item.savePath.isNotBlank()) {
                    val savedFile = File(item.savePath)
                    runCatching { savedFile.delete() }
                    savedFile.parentFile?.let { parent ->
                        runCatching {
                            HlsStreamDownloader.cacheDirForDownload(parent, downloadId).deleteRecursively()
                        }
                    }
                }
                if (item.mediaStoreUri.isNotBlank()) {
                    runCatching {
                        context.contentResolver.delete(Uri.parse(item.mediaStoreUri), null, null)
                    }
                }
            }
            repository.deleteDownload(downloadId)
            tryStartQueued()
        }
    }

    fun rescanFile(downloadId: Long) {
        scope.launch(Dispatchers.IO) {
            val entity = repository.getDownload(downloadId) ?: return@launch
            if (entity.savePath.isBlank()) return@launch
            repository.updateSecurityScan(
                id = downloadId,
                status = SecurityVerdict.SCANNING.name,
                score = -1,
                summary = "Running SHA-256, magic-byte & archive audit...",
                sha256 = entity.sha256Hash,
                findings = ""
            )
            val result = FileSecurityScanner.scanFile(File(entity.savePath), entity.fileName)
            repository.updateSecurityScan(
                id = downloadId,
                status = result.verdict.name,
                score = result.score,
                summary = result.summary,
                sha256 = result.sha256,
                findings = result.serializedFindings()
            )
            if (result.verdict == SecurityVerdict.DANGEROUS) {
                _lastNotice.value = "Security warning: ${result.summary}"
            } else if (result.verdict == SecurityVerdict.CLEAN) {
                _lastNotice.value = "File verified clean (Score ${result.score}/100)"
            }
        }
    }

    fun openFile(entity: DownloadEntity): Boolean {
        return try {
            val uri = resolveShareableUri(entity) ?: return false
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, entity.mimeType.ifBlank { "*/*" })
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            _lastNotice.value = "No app found to open this file type"
            false
        }
    }

    fun shareFile(entity: DownloadEntity): Boolean {
        return try {
            val uri = resolveShareableUri(entity) ?: return false
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = entity.mimeType.ifBlank { "*/*" }
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "Share ${entity.fileName}").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        } catch (_: Exception) {
            _lastNotice.value = "Unable to share this file"
            false
        }
    }

    private fun resolveShareableUri(entity: DownloadEntity): Uri? {
        if (entity.mediaStoreUri.isNotBlank()) {
            return Uri.parse(entity.mediaStoreUri)
        }
        if (entity.savePath.isNotBlank()) {
            val file = File(entity.savePath)
            if (file.exists()) {
                return FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )
            }
        }
        return null
    }

    private fun tryStartQueued() {
        scope.launch {
            if (currentSettings.wifiOnly && !networkDiagnostics.isWifiConnected()) {
                return@launch
            }
            val availableSlots = currentSettings.maxConcurrentDownloads - activeJobs.size
            if (availableSlots <= 0) return@launch

            val queued = repository.getUnfinishedDownloads()
                .filter { it.downloadStatus == DownloadStatus.QUEUED && !activeJobs.containsKey(it.id) }
                .sortedBy { it.createdAt }
                .take(availableSlots)

            queued.forEach { startJob(it.id) }
        }
    }

    private fun startJob(downloadId: Long) {
        if (activeJobs.containsKey(downloadId)) return
        val job = scope.launch {
            try {
                executeDownload(downloadId)
            } catch (_: CancellationException) {
                activeSpeeds.remove(downloadId)
                repository.updateDownloadStatus(downloadId, DownloadStatus.PAUSED.name, 0L)
            } catch (e: Exception) {
                activeSpeeds.remove(downloadId)
                repository.updateDownloadStatus(
                    downloadId,
                    DownloadStatus.FAILED.name,
                    0L,
                    e.message?.take(180) ?: "Transfer failed"
                )
            } finally {
                activeJobs.remove(downloadId)
                activeSpeeds.remove(downloadId)
                tryStartQueued()
            }
        }
        activeJobs[downloadId] = job
    }

    private data class ProbeResult(
        val finalUrl: String,
        val totalBytes: Long,
        val supportsRanges: Boolean,
        val contentDisposition: String?,
        val contentType: String?
    )

    private fun probeUrl(entity: DownloadEntity): ProbeResult {
        // Attempt 1: HEAD request
        runCatching {
            val headReq = buildRequest(entity, entity.url, includeRange = null, head = true)
            NetworkClientProvider.probeClient.newCall(headReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val length = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                    val acceptRanges = resp.header("Accept-Ranges")
                        ?.equals("bytes", ignoreCase = true) == true
                    if (length > 0L) {
                        return ProbeResult(
                            finalUrl = resp.request.url.toString(),
                            totalBytes = length,
                            supportsRanges = acceptRanges,
                            contentDisposition = resp.header("Content-Disposition"),
                            contentType = resp.header("Content-Type")
                        )
                    }
                }
            }
        }

        // Attempt 2: Ranged GET bytes=0-0 (works on servers blocking HEAD)
        val probeGet = buildRequest(entity, entity.url, includeRange = "bytes=0-0", head = false)
        NetworkClientProvider.probeClient.newCall(probeGet).execute().use { resp ->
            val finalUrl = resp.request.url.toString()
            val cd = resp.header("Content-Disposition")
            val ct = resp.header("Content-Type")
            if (resp.code == 206) {
                val contentRange = resp.header("Content-Range").orEmpty()
                val total = contentRange.substringAfter('/', "").trim().toLongOrNull() ?: -1L
                return ProbeResult(finalUrl, total, total > 0L, cd, ct)
            }
            val length = resp.header("Content-Length")?.toLongOrNull() ?: -1L
            val acceptRanges = resp.header("Accept-Ranges")
                ?.equals("bytes", ignoreCase = true) == true
            return ProbeResult(finalUrl, length, acceptRanges && length > 0L, cd, ct)
        }
    }

    private suspend fun executeDownload(downloadId: Long) {
        val existingWithSegments = repository.getDownloadWithSegments(downloadId) ?: return
        var entity = existingWithSegments.download
        var persistedSegments = existingWithSegments.segments.sortedBy { it.segmentIndex }

        if (HlsStreamDownloader.isHlsUrl(entity.url, entity.mimeType)) {
            executeHlsDownload(downloadId, entity)
            return
        }

        if (persistedSegments.isEmpty()) {
            repository.updateDownloadStatus(downloadId, DownloadStatus.PROBING.name, 0L)
            val probe = probeUrl(entity)
            val resolvedFileName = if (entity.fileName.startsWith("aerodl_")) {
                FormatUtils.extractFileName(probe.finalUrl, probe.contentDisposition, probe.contentType)
            } else {
                entity.fileName
            }
            val targetDir = resolveDownloadDirectory()
            val existingFile = File(entity.savePath)
            val finalFile = if (entity.fileName == resolvedFileName && existingFile.parentFile == targetDir) {
                existingFile
            } else {
                uniqueFileInDir(targetDir, resolvedFileName)
            }
            val mime = FormatUtils.inferMimeType(finalFile.name, probe.contentType ?: entity.mimeType)
            val effectiveThreads = if (probe.supportsRanges && probe.totalBytes >= MIN_MULTI_THREAD_BYTES) {
                entity.threadCount.coerceIn(1, 16)
            } else {
                1
            }

            repository.updateProbeMetadata(
                id = downloadId,
                fileName = finalFile.name,
                savePath = finalFile.absolutePath,
                mimeType = mime,
                totalBytes = probe.totalBytes,
                supportsRanges = probe.supportsRanges,
                threadCount = effectiveThreads,
                resolvedUrl = probe.finalUrl
            )

            entity = entity.copy(
                url = probe.finalUrl,
                fileName = finalFile.name,
                savePath = finalFile.absolutePath,
                mimeType = mime,
                totalBytes = probe.totalBytes,
                supportsRanges = probe.supportsRanges,
                threadCount = effectiveThreads
            )

            persistedSegments = createSegmentPlan(downloadId, probe.totalBytes, effectiveThreads)
            repository.replaceSegments(downloadId, persistedSegments)
        }

        val targetFile = File(entity.savePath).apply { parentFile?.mkdirs() }
        if (entity.totalBytes > 0L && entity.supportsRanges) {
            RandomAccessFile(targetFile, "rw").use { raf ->
                if (raf.length() != entity.totalBytes) {
                    raf.setLength(entity.totalBytes)
                }
            }
        }

        repository.updateDownloadStatus(downloadId, DownloadStatus.DOWNLOADING.name, 0L)

        val runtimeSegments = CopyOnWriteArrayList(
            persistedSegments.map { seg ->
                RuntimeSegment(
                    index = seg.segmentIndex,
                    startByte = seg.startByte,
                    endByte = seg.endByte,
                    initialDownloaded = seg.downloadedBytes,
                    initialStatus = if (seg.segmentStatus == SegmentStatus.DONE) {
                        SegmentStatus.DONE
                    } else {
                        SegmentStatus.PENDING
                    }
                )
            }
        )
        val nextSegmentIndex = AtomicInteger((persistedSegments.maxOfOrNull { it.segmentIndex } ?: -1) + 1)
        val stealLock = Any()

        val totalDownloadedAtomic = AtomicLong(runtimeSegments.sumOf { it.downloadedBytes.get() })
        val bufferBytes = currentSettings.boostProfile.bufferSizeKb.coerceIn(128, 512) * 1024
        val activeWorkerCount = if (entity.supportsRanges && entity.totalBytes > 0L) {
            max(1, min(entity.threadCount.coerceIn(1, 16), runtimeSegments.size))
        } else {
            1
        }
        val segmentClient: OkHttpClient = if (currentSettings.parallelSocketsEnabled && activeWorkerCount > 1) {
            NetworkClientProvider.parallelHttp1Client
        } else {
            NetworkClientProvider.downloadClient
        }

        val jobStartNs = System.nanoTime()
        val rateLimiterStartBytes = totalDownloadedAtomic.get()
        val workerRegistry = CopyOnWriteArrayList<WorkerTelemetry>()

        // One shared thread-safe FileChannel eliminates descriptor churn across all parallel workers
        RandomAccessFile(targetFile, "rw").use { sharedRaf ->
            val sharedChannel: FileChannel = sharedRaf.channel

            coroutineScope {
                val monitorJob = launch {
                    var lastBytes = totalDownloadedAtomic.get()
                    var lastTimeNs = System.nanoTime()
                    var smoothedBps = 0L
                    var tickCount = 0

                    while (isActive) {
                        delay(350L)
                        tickCount++
                        val nowNs = System.nanoTime()
                        val currentBytes = totalDownloadedAtomic.get()
                        val deltaBytes = max(0L, currentBytes - lastBytes)
                        val deltaSec = ((nowNs - lastTimeNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                        val instantBps = (deltaBytes / deltaSec).toLong()
                        smoothedBps = if (smoothedBps == 0L) instantBps else ((smoothedBps * 0.58) + (instantBps * 0.42)).toLong()
                        lastBytes = currentBytes
                        lastTimeNs = nowNs

                        activeSpeeds[downloadId] = smoothedBps
                        repository.updateDownloadProgress(downloadId, currentBytes, entity.totalBytes, smoothedBps)

                        // Update per-worker throughput & run Stall/Slow-Socket Watchdog
                        if (currentSettings.stabilityLockEnabled && workerRegistry.size > 1) {
                            workerRegistry.forEach { w ->
                                val wBytes = w.sessionBytes.get()
                                val wDeltaBytes = max(0L, wBytes - w.lastSampleBytes)
                                val wDeltaSec = ((nowNs - w.lastSampleNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                                w.recentBps = (wDeltaBytes / wDeltaSec).toLong()
                                w.lastSampleBytes = wBytes
                                w.lastSampleNs = nowNs
                            }
                            val peerMedian = DownloadStabilityEngine.medianBps(workerRegistry.map { it.recentBps })
                            workerRegistry.forEach { w ->
                                val call = w.activeCall ?: return@forEach
                                val sinceReadMs = (nowNs - w.lastReadNs) / 1_000_000L
                                val ageMs = (nowNs - w.startedNs) / 1_000_000L
                                val isSlow = peerMedian >= DownloadStabilityEngine.MIN_HEALTHY_PEER_BPS &&
                                    w.recentBps < (peerMedian * DownloadStabilityEngine.SLOW_RATIO_THRESHOLD).toLong()
                                w.slowDurationMs = if (isSlow) w.slowDurationMs + 350L else 0L

                                val health = DownloadStabilityEngine.evaluateWorkerHealth(
                                    timeSinceLastByteMs = sinceReadMs,
                                    workerSpeedBps = w.recentBps,
                                    slowDurationMs = w.slowDurationMs,
                                    healthyPeerMedianBps = peerMedian,
                                    workerAgeMs = ageMs
                                )
                                if (health != DownloadStabilityEngine.WorkerHealth.HEALTHY) {
                                    w.triggeredByWatchdog = true
                                    w.slowDurationMs = 0L
                                    w.lastReadNs = nowNs
                                    runCatching { call.cancel() }
                                }
                            }
                        }

                        // Persist segment rows every ~1050ms and only when changed to eliminate SQLite write contention
                        if (tickCount % 3 == 0) {
                            flushChangedSegments(downloadId, runtimeSegments)
                        }

                        val percent = if (entity.totalBytes > 0L) {
                            ((currentBytes * 100L) / entity.totalBytes).toInt().coerceIn(0, 100)
                        } else -1
                        DownloadForegroundService.update(
                            context = context,
                            title = entity.fileName,
                            activeCount = max(1, activeJobs.size),
                            speedBps = activeSpeeds.values.sum(),
                            progress = percent,
                            holdPowerLock = currentSettings.stabilityLockEnabled
                        )
                    }
                }

                try {
                    if (entity.supportsRanges && entity.totalBytes > 0L && runtimeSegments.isNotEmpty()) {
                        val pendingInitial = runtimeSegments.toList()
                        val workerCount = max(1, min(entity.threadCount.coerceIn(1, 16), pendingInitial.size))
                        (0 until workerCount).map { workerIdx ->
                            async(Dispatchers.IO) {
                                val telemetry = WorkerTelemetry(workerId = workerIdx)
                                workerRegistry.add(telemetry)
                                // Reusable DirectByteBuffer + staging array per worker avoids GC & heap-copy churn
                                val directBuffer = ByteBuffer.allocateDirect(bufferBytes)
                                val stagingArray = ByteArray(min(64 * 1024, bufferBytes))
                                var currentSeg: RuntimeSegment? = pendingInitial.getOrNull(workerIdx)
                                try {
                                    while (true) {
                                        val seg = currentSeg
                                            ?: claimNextOrStealSegment(
                                                downloadId = downloadId,
                                                runtimeSegments = runtimeSegments,
                                                nextSegmentIndex = nextSegmentIndex,
                                                stealLock = stealLock,
                                                dynamicStealingEnabled = currentSettings.dynamicStealingEnabled
                                            )
                                            ?: break

                                        downloadRangedSegment(
                                            client = segmentClient,
                                            entity = entity,
                                            segment = seg,
                                            stealLock = stealLock,
                                            sharedChannel = sharedChannel,
                                            directBuffer = directBuffer,
                                            stagingArray = stagingArray,
                                            telemetry = telemetry,
                                            totalDownloaded = totalDownloadedAtomic,
                                            jobStartNs = jobStartNs,
                                            rateLimiterStartBytes = rateLimiterStartBytes
                                        )
                                        currentSeg = null
                                    }
                                } finally {
                                    telemetry.activeCall = null
                                    workerRegistry.remove(telemetry)
                                }
                            }
                        }.awaitAll()
                    } else {
                        val singleSeg = runtimeSegments.first()
                        downloadSingleStream(
                            entity = entity,
                            segment = singleSeg,
                            targetFile = targetFile,
                            sharedChannel = sharedChannel,
                            bufferBytes = bufferBytes,
                            totalDownloaded = totalDownloadedAtomic,
                            jobStartNs = jobStartNs,
                            rateLimiterStartBytes = rateLimiterStartBytes
                        )
                    }
                } finally {
                    monitorJob.cancel()
                    flushChangedSegments(downloadId, runtimeSegments, forceAll = true)
                }
            }
        }

        val finalSize = if (entity.totalBytes > 0L) entity.totalBytes else targetFile.length()
        // Run real virus/security integrity check before exporting
        repository.updateSecurityScan(
            id = downloadId,
            status = SecurityVerdict.SCANNING.name,
            score = -1,
            summary = "Scanning downloaded file...",
            sha256 = "",
            findings = ""
        )
        val scanResult = FileSecurityScanner.scanFile(targetFile, entity.fileName)
        repository.updateSecurityScan(
            id = downloadId,
            status = scanResult.verdict.name,
            score = scanResult.score,
            summary = scanResult.summary,
            sha256 = scanResult.sha256,
            findings = scanResult.serializedFindings()
        )
        if (scanResult.verdict == SecurityVerdict.DANGEROUS) {
            _lastNotice.value = "Threat flagged in ${entity.fileName}: review before opening"
        }

        val mediaStoreUri = if (currentSettings.autoExportToDownloads && scanResult.verdict != SecurityVerdict.DANGEROUS) {
            exportToPublicDownloads(targetFile, entity.fileName, entity.mimeType)
        } else {
            ""
        }

        repository.markDownloadCompleted(downloadId, finalSize, mediaStoreUri)
        activeSpeeds.remove(downloadId)
    }

    private suspend fun executeHlsDownload(downloadId: Long, initialEntity: DownloadEntity) {
        repository.updateDownloadStatus(downloadId, DownloadStatus.PROBING.name, 0L)
        val targetDir = resolveDownloadDirectory()
        val baseFile = if (initialEntity.savePath.isNotBlank()) {
            File(initialEntity.savePath)
        } else {
            uniqueFileInDir(targetDir, initialEntity.fileName)
        }
        val origin = MediaSniffer.extractOrigin(initialEntity.referer).orEmpty()
        val hlsClient = if (currentSettings.parallelSocketsEnabled && initialEntity.threadCount > 1) {
            NetworkClientProvider.parallelHttp1Client
        } else {
            NetworkClientProvider.downloadClient
        }

        var activeEntity = initialEntity
        var bucketCount = 1

        val result = HlsStreamDownloader.downloadHlsStream(
            downloadId = downloadId,
            playlistUrl = initialEntity.url,
            targetFile = baseFile,
            threadCount = initialEntity.threadCount.coerceIn(1, 16),
            referer = initialEntity.referer,
            origin = origin,
            cookies = initialEntity.cookies,
            userAgent = initialEntity.userAgent.ifBlank { NetworkClientProvider.DEFAULT_MOBILE_UA },
            client = hlsClient,
            onSegmentPlanReady = { segmentCount, isFmp4, resolvedOut ->
                val resolvedMime = if (isFmp4) "video/mp4" else "video/mp2t"
                bucketCount = segmentCount.coerceIn(1, 16)
                repository.updateProbeMetadata(
                    id = downloadId,
                    fileName = resolvedOut.name,
                    savePath = resolvedOut.absolutePath,
                    mimeType = resolvedMime,
                    totalBytes = -1L,
                    supportsRanges = true,
                    threadCount = initialEntity.threadCount.coerceIn(1, 16),
                    resolvedUrl = initialEntity.url
                )
                activeEntity = initialEntity.copy(
                    fileName = resolvedOut.name,
                    savePath = resolvedOut.absolutePath,
                    mimeType = resolvedMime,
                    supportsRanges = true
                )
                val buckets = (0 until bucketCount).map { idx ->
                    DownloadSegmentEntity(
                        downloadId = downloadId,
                        segmentIndex = idx,
                        startByte = idx.toLong(),
                        endByte = idx.toLong(),
                        downloadedBytes = 0L,
                        status = SegmentStatus.ACTIVE.name
                    )
                }
                repository.replaceSegments(downloadId, buckets)
                repository.updateDownloadStatus(downloadId, DownloadStatus.DOWNLOADING.name, 0L)
            },
            onProgress = { dlBytes, estTotal, doneSegs, totalSegs, speedBps ->
                activeSpeeds[downloadId] = speedBps
                repository.updateDownloadProgress(downloadId, dlBytes, estTotal, speedBps)
                val pct = if (totalSegs > 0) ((doneSegs * 100) / totalSegs).coerceIn(0, 99) else -1
                DownloadForegroundService.update(
                    context = context,
                    title = "${activeEntity.fileName} ($doneSegs/$totalSegs)",
                    activeCount = max(1, activeJobs.size),
                    speedBps = activeSpeeds.values.sum(),
                    progress = pct,
                    holdPowerLock = currentSettings.stabilityLockEnabled
                )
            },
            onBucketProgress = { bucketIdx, done ->
                repository.updateSegmentProgress(
                    downloadId = downloadId,
                    segmentIndex = bucketIdx,
                    downloaded = if (done) 1L else 0L,
                    status = if (done) SegmentStatus.DONE.name else SegmentStatus.ACTIVE.name
                )
            }
        )

        val finalFile = result.outputFile
        repository.updateSecurityScan(
            id = downloadId,
            status = SecurityVerdict.SCANNING.name,
            score = -1,
            summary = "Scanning assembled HLS video...",
            sha256 = "",
            findings = ""
        )
        val scanResult = FileSecurityScanner.scanFile(finalFile, finalFile.name)
        repository.updateSecurityScan(
            id = downloadId,
            status = scanResult.verdict.name,
            score = scanResult.score,
            summary = scanResult.summary,
            sha256 = scanResult.sha256,
            findings = scanResult.serializedFindings()
        )
        if (scanResult.verdict == SecurityVerdict.DANGEROUS) {
            _lastNotice.value = "Threat flagged in ${finalFile.name}: review before opening"
        }

        val mediaStoreUri = if (currentSettings.autoExportToDownloads && scanResult.verdict != SecurityVerdict.DANGEROUS) {
            exportToPublicDownloads(finalFile, finalFile.name, activeEntity.mimeType)
        } else {
            ""
        }

        repository.markDownloadCompleted(downloadId, result.totalBytes, mediaStoreUri)
        activeSpeeds.remove(downloadId)
        _lastNotice.value = "HLS video assembled (${result.segmentCount} segments): ${finalFile.name}"
    }

    private suspend fun flushChangedSegments(
        downloadId: Long,
        runtimeSegments: List<RuntimeSegment>,
        forceAll: Boolean = false
    ) {
        runtimeSegments.forEach { seg ->
            val dl = seg.downloadedBytes.get()
            val end = seg.endByte
            val st = seg.status
            val changed = forceAll ||
                dl != seg.lastPersistedDownloaded ||
                end != seg.lastPersistedEnd ||
                st != seg.lastPersistedStatus
            if (changed) {
                if (end != seg.lastPersistedEnd) {
                    repository.updateSegmentBoundsAndProgress(downloadId, seg.index, end, dl, st.name)
                } else {
                    repository.updateSegmentProgress(downloadId, seg.index, dl, st.name)
                }
                seg.lastPersistedDownloaded = dl
                seg.lastPersistedEnd = end
                seg.lastPersistedStatus = st
            }
        }
    }

    private suspend fun claimNextOrStealSegment(
        downloadId: Long,
        runtimeSegments: CopyOnWriteArrayList<RuntimeSegment>,
        nextSegmentIndex: AtomicInteger,
        stealLock: Any,
        dynamicStealingEnabled: Boolean
    ): RuntimeSegment? {
        var newEntityToPersist: DownloadSegmentEntity? = null
        var donorToPersist: Triple<Int, Long, Long>? = null

        val claimed = synchronized(stealLock) {
            // First pick any untouched pending segment
            val pending = runtimeSegments.firstOrNull {
                it.status == SegmentStatus.PENDING && it.downloadedBytes.get() < (it.endByte - it.startByte + 1L)
            }
            if (pending != null) {
                pending.status = SegmentStatus.ACTIVE
                return@synchronized pending
            }

            // Dynamic Work-Stealing: split the slowest remaining active segment in half
            if (!dynamicStealingEnabled || runtimeSegments.size >= MAX_DYNAMIC_SEGMENTS) {
                return@synchronized null
            }

            var bestDonor: RuntimeSegment? = null
            var bestRemaining = 0L
            for (seg in runtimeSegments) {
                if (seg.status != SegmentStatus.ACTIVE) continue
                val cursor = max(seg.startByte + seg.downloadedBytes.get(), seg.inFlightEnd + 1L)
                val rem = seg.endByte - cursor + 1L
                if (rem > bestRemaining) {
                    bestRemaining = rem
                    bestDonor = seg
                }
            }

            val donor = bestDonor ?: return@synchronized null
            val safeCursor = max(donor.startByte + donor.downloadedBytes.get(), donor.inFlightEnd + 1L)
            val splitPoint = computeStealSplit(safeCursor, donor.endByte, MIN_STEAL_BYTES)
                ?: return@synchronized null

            val oldEnd = donor.endByte
            donor.endByte = splitPoint - 1L
            donorToPersist = Triple(donor.index, donor.endByte, donor.downloadedBytes.get())

            val newIdx = nextSegmentIndex.getAndIncrement()
            val stolen = RuntimeSegment(
                index = newIdx,
                startByte = splitPoint,
                endByte = oldEnd,
                initialDownloaded = 0L,
                initialStatus = SegmentStatus.ACTIVE
            )
            runtimeSegments.add(stolen)
            newEntityToPersist = DownloadSegmentEntity(
                downloadId = downloadId,
                segmentIndex = newIdx,
                startByte = splitPoint,
                endByte = oldEnd,
                downloadedBytes = 0L,
                status = SegmentStatus.ACTIVE.name
            )
            stolen
        }

        donorToPersist?.let { (idx, newEnd, dl) ->
            repository.updateSegmentBoundsAndProgress(downloadId, idx, newEnd, dl, SegmentStatus.ACTIVE.name)
        }
        newEntityToPersist?.let { newSeg ->
            repository.replaceSegmentAppend(newSeg)
        }
        return claimed
    }

    private suspend fun AeroRepository.replaceSegmentAppend(segment: DownloadSegmentEntity) {
        // Reuses DAO insertSegments without removing existing segments
        val existing = getSegments(segment.downloadId)
        if (existing.none { it.segmentIndex == segment.segmentIndex }) {
            replaceSegments(segment.downloadId, existing + segment)
        }
    }

    private suspend fun downloadRangedSegment(
        client: OkHttpClient,
        entity: DownloadEntity,
        segment: RuntimeSegment,
        stealLock: Any,
        sharedChannel: FileChannel,
        directBuffer: ByteBuffer,
        stagingArray: ByteArray,
        telemetry: WorkerTelemetry,
        totalDownloaded: AtomicLong,
        jobStartNs: Long,
        rateLimiterStartBytes: Long
    ) {
        val initialExpected = synchronized(stealLock) { segment.endByte - segment.startByte + 1L }
        if (segment.downloadedBytes.get() >= initialExpected) {
            segment.status = SegmentStatus.DONE
            return
        }

        var attempt = 0
        while (attempt <= MAX_SEGMENT_RETRIES) {
            val (rangeStart, rangeEnd) = synchronized(stealLock) {
                val cur = segment.startByte + segment.downloadedBytes.get()
                val end = segment.endByte
                if (cur > end) {
                    segment.status = SegmentStatus.DONE
                    return
                }
                segment.inFlightEnd = cur - 1L
                cur to end
            }
            segment.status = SegmentStatus.ACTIVE
            telemetry.triggeredByWatchdog = false
            telemetry.startedNs = System.nanoTime()
            telemetry.lastReadNs = telemetry.startedNs
            telemetry.lastSampleNs = telemetry.startedNs
            telemetry.lastSampleBytes = telemetry.sessionBytes.get()
            telemetry.slowDurationMs = 0L

            var retryAfterHeader: String? = null
            var wasRateLimited = false

            try {
                val request = buildRequest(entity, entity.url, "bytes=$rangeStart-$rangeEnd", head = false)
                val call = client.newCall(request)
                telemetry.activeCall = call
                var fileOffset = rangeStart
                directBuffer.clear()

                fun flushDirectBuffer() {
                    val count = directBuffer.position()
                    if (count <= 0) return
                    directBuffer.flip()
                    var pos = fileOffset
                    while (directBuffer.hasRemaining()) {
                        pos += sharedChannel.write(directBuffer, pos)
                    }
                    fileOffset += count
                    segment.downloadedBytes.addAndGet(count.toLong())
                    totalDownloaded.addAndGet(count.toLong())
                    telemetry.sessionBytes.addAndGet(count.toLong())
                    directBuffer.clear()
                }

                try {
                    call.execute().use { response ->
                        if (response.code == 429 || response.code == 503) {
                            wasRateLimited = true
                            retryAfterHeader = response.header("Retry-After")
                            throw IOException("HTTP ${response.code} rate limit")
                        }
                        validateRangeResponse(response, rangeStart)
                        val body = response.body ?: throw IOException("Empty server response")
                        body.byteStream().use { input ->
                            while (true) {
                                // Reserve read room under stealLock so a donor split never overlaps our in-flight read
                                val allowedBytes = synchronized(stealLock) {
                                    val cursor = fileOffset + directBuffer.position()
                                    val remaining = segment.endByte - cursor + 1L
                                    if (remaining <= 0L) return@synchronized 0
                                    val cap = minOf(
                                        directBuffer.remaining(),
                                        stagingArray.size,
                                        remaining.toInt()
                                    )
                                    segment.inFlightEnd = cursor + cap - 1L
                                    cap
                                }
                                if (allowedBytes <= 0) {
                                    flushDirectBuffer()
                                    break
                                }

                                val read = input.read(stagingArray, 0, allowedBytes)
                                if (read == -1) {
                                    flushDirectBuffer()
                                    break
                                }
                                telemetry.lastReadNs = System.nanoTime()
                                directBuffer.put(stagingArray, 0, read)
                                if (!directBuffer.hasRemaining()) {
                                    flushDirectBuffer()
                                    throttleSmoothIfNeeded(totalDownloaded.get(), rateLimiterStartBytes, jobStartNs)
                                }
                            }
                        }
                    }
                } finally {
                    // Always commit buffered bytes cleanly even on watchdog cancel so zero bytes are lost
                    flushDirectBuffer()
                    telemetry.activeCall = null
                }

                val isDone = synchronized(stealLock) {
                    (segment.startByte + segment.downloadedBytes.get()) > segment.endByte
                }
                if (isDone) {
                    segment.status = SegmentStatus.DONE
                    return
                } else if (telemetry.triggeredByWatchdog) {
                    _autoRecoveriesCount.value += 1
                    // Seamless fast re-dial without burning retry budget too quickly
                    delay(120L)
                    continue
                } else {
                    throw IOException("Incomplete segment received")
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                if (telemetry.triggeredByWatchdog) {
                    _autoRecoveriesCount.value += 1
                    delay(120L)
                    continue
                }
                attempt++
                if (attempt > MAX_SEGMENT_RETRIES) {
                    segment.status = SegmentStatus.ERROR
                    throw e
                }
                val jitter = Random.nextDouble(-0.2, 0.2)
                val fallback = DownloadStabilityEngine.computeAdaptiveBackoffMs(attempt, wasRateLimited, jitter)
                val waitMs = if (wasRateLimited) {
                    DownloadStabilityEngine.parseRetryAfterMs(retryAfterHeader, fallback)
                } else {
                    fallback
                }
                delay(waitMs)
            }
        }
    }

    private suspend fun downloadSingleStream(
        entity: DownloadEntity,
        segment: RuntimeSegment,
        targetFile: File,
        sharedChannel: FileChannel,
        bufferBytes: Int,
        totalDownloaded: AtomicLong,
        jobStartNs: Long,
        rateLimiterStartBytes: Long
    ) {
        segment.status = SegmentStatus.ACTIVE
        val resumeOffset = if (entity.supportsRanges && targetFile.exists()) {
            segment.downloadedBytes.get()
        } else {
            0L
        }
        val rangeHeader = if (entity.supportsRanges && resumeOffset > 0L) {
            "bytes=$resumeOffset-"
        } else {
            null
        }

        val request = buildRequest(entity, entity.url, rangeHeader, head = false)
        NetworkClientProvider.downloadClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful && response.code != 206) {
                throw IOException("HTTP ${response.code}: ${response.message}")
            }
            val body = response.body ?: throw IOException("Empty server response")
            val isResumed = response.code == 206 && resumeOffset > 0L
            if (!isResumed) {
                segment.downloadedBytes.set(0L)
                totalDownloaded.set(0L)
                sharedChannel.truncate(0L)
            }

            body.byteStream().use { input ->
                val directBuffer = ByteBuffer.allocateDirect(bufferBytes)
                val stagingArray = ByteArray(min(64 * 1024, bufferBytes))
                var fileOffset = if (isResumed) resumeOffset else 0L

                fun flushDirectBuffer() {
                    val count = directBuffer.position()
                    if (count <= 0) return
                    directBuffer.flip()
                    var pos = fileOffset
                    while (directBuffer.hasRemaining()) {
                        pos += sharedChannel.write(directBuffer, pos)
                    }
                    fileOffset += count
                    segment.downloadedBytes.addAndGet(count.toLong())
                    totalDownloaded.addAndGet(count.toLong())
                    directBuffer.clear()
                }

                try {
                    while (true) {
                        val toRead = min(directBuffer.remaining(), stagingArray.size)
                        val read = input.read(stagingArray, 0, toRead)
                        if (read == -1) {
                            flushDirectBuffer()
                            break
                        }
                        directBuffer.put(stagingArray, 0, read)
                        if (!directBuffer.hasRemaining()) {
                            flushDirectBuffer()
                            throttleSmoothIfNeeded(totalDownloaded.get(), rateLimiterStartBytes, jobStartNs)
                        }
                    }
                } finally {
                    flushDirectBuffer()
                }
            }
        }
        segment.status = SegmentStatus.DONE
    }

    /**
     * Smooth cumulative byte-window rate limiter — avoids jittery per-read micro-sleeps
     * while accurately enforcing the user's configured bandwidth cap.
     */
    private suspend fun throttleSmoothIfNeeded(
        totalDownloadedNow: Long,
        startBytes: Long,
        startNs: Long
    ) {
        val limitKb = currentSettings.speedLimitKbPerSec
        if (limitKb <= 0) return
        val maxBps = limitKb * 1024.0
        val transferred = max(0L, totalDownloadedNow - startBytes)
        val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.01)
        val targetSec = transferred / maxBps
        val sleepMs = ((targetSec - elapsedSec) * 1000.0).toLong()
        if (sleepMs in 8L..300L) {
            delay(sleepMs)
        }
    }

    private fun validateRangeResponse(response: Response, rangeStart: Long) {
        if (response.code == 206) return
        if (response.code == 200 && rangeStart == 0L) return
        throw IOException("Server returned HTTP ${response.code} for range request")
    }

    private fun buildRequest(
        entity: DownloadEntity,
        url: String,
        includeRange: String?,
        head: Boolean
    ): Request {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", entity.userAgent.ifBlank { NetworkClientProvider.DEFAULT_MOBILE_UA })
            .header("Accept", "*/*")
            .header("Accept-Encoding", "identity")
            .header("Connection", "keep-alive")

        if (entity.referer.isNotBlank()) {
            builder.header("Referer", entity.referer)
            MediaSniffer.extractOrigin(entity.referer)?.let { origin ->
                builder.header("Origin", origin)
            }
        }
        if (entity.cookies.isNotBlank()) {
            builder.header("Cookie", entity.cookies)
        }
        if (!includeRange.isNullOrBlank()) {
            builder.header("Range", includeRange)
        }
        if (head) builder.head() else builder.get()
        return builder.build()
    }

    private fun createSegmentPlan(
        downloadId: Long,
        totalBytes: Long,
        threadCount: Int
    ): List<DownloadSegmentEntity> {
        if (totalBytes <= 0L || threadCount <= 1) {
            return listOf(
                DownloadSegmentEntity(
                    downloadId = downloadId,
                    segmentIndex = 0,
                    startByte = 0L,
                    endByte = max(-1L, totalBytes - 1L)
                )
            )
        }

        val chunkSize = totalBytes / threadCount
        return (0 until threadCount).map { idx ->
            val start = idx * chunkSize
            val end = if (idx == threadCount - 1) totalBytes - 1L else ((idx + 1) * chunkSize) - 1L
            DownloadSegmentEntity(
                downloadId = downloadId,
                segmentIndex = idx,
                startByte = start,
                endByte = end
            )
        }
    }

    private fun resolveDownloadDirectory(): File {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(context.filesDir, "downloads")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun uniqueFileInDir(dir: File, desiredName: String): File {
        var candidate = File(dir, desiredName)
        if (!candidate.exists()) return candidate

        val dotIdx = desiredName.lastIndexOf('.')
        val base = if (dotIdx > 0) desiredName.substring(0, dotIdx) else desiredName
        val ext = if (dotIdx > 0) desiredName.substring(dotIdx) else ""
        var counter = 1
        while (candidate.exists() && counter < 999) {
            candidate = File(dir, "$base ($counter)$ext")
            counter++
        }
        return candidate
    }

    private fun exportToPublicDownloads(sourceFile: File, fileName: String, mimeType: String): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !sourceFile.exists()) {
            return ""
        }
        return runCatching {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/AeroDL")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@runCatching ""
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(out, bufferSize = 256 * 1024)
                }
            }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri.toString()
        }.getOrDefault("")
    }

    companion object {
        private const val MIN_MULTI_THREAD_BYTES = 256L * 1024L
        private const val MIN_STEAL_BYTES = 512L * 1024L // Aggressive 512 KB anti-tail split keeps all threads saturated
        private const val MAX_DYNAMIC_SEGMENTS = 64
        private const val MAX_SEGMENT_RETRIES = 4

        fun calculateSegmentRanges(totalBytes: Long, threadCount: Int): List<Pair<Long, Long>> {
            val safeThreads = threadCount.coerceIn(1, 16)
            if (totalBytes <= 0L || safeThreads <= 1) {
                return listOf(0L to max(-1L, totalBytes - 1L))
            }
            val chunk = totalBytes / safeThreads
            return (0 until safeThreads).map { idx ->
                val start = idx * chunk
                val end = if (idx == safeThreads - 1) totalBytes - 1L else ((idx + 1) * chunk) - 1L
                start to end
            }
        }

        /**
         * Returns the start byte of the stolen second half if [safeCursor..endByte]
         * has enough remaining bytes to split cleanly without overlapping active writes.
         */
        fun computeStealSplit(safeCursor: Long, endByte: Long, minStealBytes: Long = MIN_STEAL_BYTES): Long? {
            if (endByte < safeCursor) return null
            val remaining = endByte - safeCursor + 1L
            if (remaining < minStealBytes) return null
            val splitPoint = safeCursor + (remaining / 2L)
            return if (splitPoint in (safeCursor + 1L)..endByte) splitPoint else null
        }
    }
}
