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
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.min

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

    private val _speedHistory = MutableStateFlow(List(30) { 0L })
    val speedHistory: StateFlow<List<Long>> = _speedHistory.asStateFlow()

    private val _lastNotice = MutableStateFlow<String?>(null)
    val lastNotice: StateFlow<String?> = _lastNotice.asStateFlow()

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
        // Global sparkline ticker
        scope.launch {
            while (isActive) {
                val totalSpeed = activeSpeeds.values.sum()
                _aggregateSpeedBps.value = totalSpeed
                val current = _speedHistory.value
                _speedHistory.value = (current.drop(1) + totalSpeed)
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
                    runCatching { File(item.savePath).delete() }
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
        var segments = existingWithSegments.segments.sortedBy { it.segmentIndex }

        if (segments.isEmpty()) {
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

            segments = createSegmentPlan(downloadId, probe.totalBytes, effectiveThreads)
            repository.replaceSegments(downloadId, segments)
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

        val segmentDownloadedMap = ConcurrentHashMap<Int, AtomicLong>()
        val segmentStatusMap = ConcurrentHashMap<Int, String>()
        segments.forEach { seg ->
            segmentDownloadedMap[seg.segmentIndex] = AtomicLong(seg.downloadedBytes)
            segmentStatusMap[seg.segmentIndex] = if (seg.segmentStatus == SegmentStatus.DONE) {
                SegmentStatus.DONE.name
            } else {
                SegmentStatus.PENDING.name
            }
        }

        val totalDownloadedAtomic = AtomicLong(segments.sumOf { it.downloadedBytes })
        val bufferBytes = currentSettings.boostProfile.bufferSizeKb * 1024

        coroutineScope {
            val monitorJob = launch {
                var lastBytes = totalDownloadedAtomic.get()
                var lastTimeNs = System.nanoTime()
                var smoothedBps = 0L

                while (isActive) {
                    delay(350L)
                    val nowNs = System.nanoTime()
                    val currentBytes = totalDownloadedAtomic.get()
                    val deltaBytes = max(0L, currentBytes - lastBytes)
                    val deltaSec = ((nowNs - lastTimeNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                    val instantBps = (deltaBytes / deltaSec).toLong()
                    smoothedBps = if (smoothedBps == 0L) instantBps else ((smoothedBps * 0.65) + (instantBps * 0.35)).toLong()
                    lastBytes = currentBytes
                    lastTimeNs = nowNs

                    activeSpeeds[downloadId] = smoothedBps
                    repository.updateDownloadProgress(downloadId, currentBytes, entity.totalBytes, smoothedBps)

                    segments.forEach { seg ->
                        val segBytes = segmentDownloadedMap[seg.segmentIndex]?.get() ?: seg.downloadedBytes
                        val segState = segmentStatusMap[seg.segmentIndex] ?: seg.status
                        repository.updateSegmentProgress(downloadId, seg.segmentIndex, segBytes, segState)
                    }

                    val percent = if (entity.totalBytes > 0L) {
                        ((currentBytes * 100L) / entity.totalBytes).toInt().coerceIn(0, 100)
                    } else -1
                    DownloadForegroundService.update(
                        context = context,
                        title = entity.fileName,
                        activeCount = max(1, activeJobs.size),
                        speedBps = activeSpeeds.values.sum(),
                        progress = percent
                    )
                }
            }

            try {
                if (entity.supportsRanges && entity.totalBytes > 0L && segments.size > 1) {
                    segments.map { segment ->
                        async(Dispatchers.IO) {
                            downloadRangedSegment(
                                entity = entity,
                                segment = segment,
                                targetFile = targetFile,
                                bufferBytes = bufferBytes,
                                segmentDownloaded = segmentDownloadedMap[segment.segmentIndex]!!,
                                totalDownloaded = totalDownloadedAtomic,
                                onStatus = { st -> segmentStatusMap[segment.segmentIndex] = st.name }
                            )
                        }
                    }.awaitAll()
                } else {
                    val singleSeg = segments.first()
                    downloadSingleStream(
                        entity = entity,
                        segment = singleSeg,
                        targetFile = targetFile,
                        bufferBytes = bufferBytes,
                        segmentDownloaded = segmentDownloadedMap[singleSeg.segmentIndex]!!,
                        totalDownloaded = totalDownloadedAtomic,
                        onStatus = { st -> segmentStatusMap[singleSeg.segmentIndex] = st.name }
                    )
                }
            } finally {
                monitorJob.cancel()
                // Flush final segment counts
                segments.forEach { seg ->
                    val segBytes = segmentDownloadedMap[seg.segmentIndex]?.get() ?: seg.downloadedBytes
                    val segState = segmentStatusMap[seg.segmentIndex] ?: seg.status
                    repository.updateSegmentProgress(downloadId, seg.segmentIndex, segBytes, segState)
                }
            }
        }

        val finalSize = if (entity.totalBytes > 0L) entity.totalBytes else targetFile.length()
        val mediaStoreUri = if (currentSettings.autoExportToDownloads) {
            exportToPublicDownloads(targetFile, entity.fileName, entity.mimeType)
        } else {
            ""
        }

        repository.markDownloadCompleted(downloadId, finalSize, mediaStoreUri)
        activeSpeeds.remove(downloadId)
    }

    private suspend fun downloadRangedSegment(
        entity: DownloadEntity,
        segment: DownloadSegmentEntity,
        targetFile: File,
        bufferBytes: Int,
        segmentDownloaded: AtomicLong,
        totalDownloaded: AtomicLong,
        onStatus: (SegmentStatus) -> Unit
    ) {
        val expectedLength = segment.endByte - segment.startByte + 1L
        if (segmentDownloaded.get() >= expectedLength) {
            onStatus(SegmentStatus.DONE)
            return
        }

        var attempt = 0
        while (attempt <= MAX_SEGMENT_RETRIES) {
            val currentOffset = segmentDownloaded.get()
            if (currentOffset >= expectedLength) {
                onStatus(SegmentStatus.DONE)
                return
            }

            val rangeStart = segment.startByte + currentOffset
            val rangeEnd = segment.endByte
            onStatus(SegmentStatus.ACTIVE)

            try {
                val request = buildRequest(entity, entity.url, "bytes=$rangeStart-$rangeEnd", head = false)
                NetworkClientProvider.downloadClient.newCall(request).execute().use { response ->
                    validateRangeResponse(response, rangeStart)
                    val body = response.body ?: throw IOException("Empty server response")
                    body.byteStream().use { input ->
                        RandomAccessFile(targetFile, "rw").use { raf ->
                            raf.seek(rangeStart)
                            val buffer = ByteArray(bufferBytes)
                            var remaining = expectedLength - currentOffset
                            while (remaining > 0L) {
                                val toRead = min(buffer.size.toLong(), remaining).toInt()
                                val read = input.read(buffer, 0, toRead)
                                if (read == -1) break
                                raf.write(buffer, 0, read)
                                segmentDownloaded.addAndGet(read.toLong())
                                totalDownloaded.addAndGet(read.toLong())
                                remaining -= read.toLong()
                                throttleIfNeeded(read, activeThreadsHint = entity.threadCount)
                            }
                        }
                    }
                }
                if (segmentDownloaded.get() >= expectedLength) {
                    onStatus(SegmentStatus.DONE)
                    return
                } else {
                    throw IOException("Incomplete segment received")
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                attempt++
                if (attempt > MAX_SEGMENT_RETRIES) {
                    onStatus(SegmentStatus.ERROR)
                    throw e
                }
                delay(400L * attempt)
            }
        }
    }

    private suspend fun downloadSingleStream(
        entity: DownloadEntity,
        segment: DownloadSegmentEntity,
        targetFile: File,
        bufferBytes: Int,
        segmentDownloaded: AtomicLong,
        totalDownloaded: AtomicLong,
        onStatus: (SegmentStatus) -> Unit
    ) {
        onStatus(SegmentStatus.ACTIVE)
        val resumeOffset = if (entity.supportsRanges && targetFile.exists()) {
            segmentDownloaded.get()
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
                segmentDownloaded.set(0L)
                totalDownloaded.set(0L)
            }

            body.byteStream().use { input ->
                RandomAccessFile(targetFile, "rw").use { raf ->
                    if (isResumed) raf.seek(resumeOffset) else raf.setLength(0L)
                    val buffer = ByteArray(bufferBytes)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        raf.write(buffer, 0, read)
                        segmentDownloaded.addAndGet(read.toLong())
                        totalDownloaded.addAndGet(read.toLong())
                        throttleIfNeeded(read, activeThreadsHint = 1)
                    }
                }
            }
        }
        onStatus(SegmentStatus.DONE)
    }

    private suspend fun throttleIfNeeded(bytesRead: Int, activeThreadsHint: Int) {
        val limitKb = currentSettings.speedLimitKbPerSec
        if (limitKb <= 0) return
        val totalLimitBytesPerSec = limitKb * 1024L
        val perThreadBytesPerSec = max(4096L, totalLimitBytesPerSec / max(1, activeThreadsHint))
        val idealMs = (bytesRead * 1000L) / perThreadBytesPerSec
        if (idealMs >= 4L) {
            delay(idealMs.coerceAtMost(250L))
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
        private const val MAX_SEGMENT_RETRIES = 3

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
    }
}
