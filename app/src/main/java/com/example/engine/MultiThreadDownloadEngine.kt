package com.example.engine

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.core.content.FileProvider
import com.example.cinema.CinemaLibraryStore
import com.example.cinema.CinemaPlayerActivity
import com.example.data.local.DownloadEntity
import com.example.data.local.DownloadSegmentEntity
import com.example.data.model.AppSettings
import com.example.data.model.DownloadStatus
import com.example.data.model.PendingDownloadRequest
import com.example.data.model.SegmentStatus
import com.example.data.model.StorageMode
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
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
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

    private val _tempCacheSizeBytes = MutableStateFlow(0L)
    val tempCacheSizeBytes: StateFlow<Long> = _tempCacheSizeBytes.asStateFlow()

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
        // Reset stale in-flight items from any prior killed process back to PAUSED so user can resume cleanly
        scope.launch {
            val unfinished = repository.getUnfinishedDownloads()
            unfinished.forEach { entity ->
                if (entity.downloadStatus in setOf(
                        DownloadStatus.DOWNLOADING,
                        DownloadStatus.PROBING,
                        DownloadStatus.MERGING,
                        DownloadStatus.SCANNING,
                        DownloadStatus.EXPORTING
                    )
                ) {
                    repository.updateDownloadStatus(entity.id, DownloadStatus.PAUSED.name, 0L)
                }
            }
            refreshTempCacheSize()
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

    fun refreshTempCacheSize() {
        scope.launch {
            _tempCacheSizeBytes.value = StorageManager.calculateTempCacheSize(context, activeJobs.keys.toSet())
        }
    }

    fun clearTempCache() {
        scope.launch {
            val freed = StorageManager.clearTempCache(context, activeJobs.keys.toSet())
            _tempCacheSizeBytes.value = StorageManager.calculateTempCacheSize(context, activeJobs.keys.toSet())
            _lastNotice.value = if (freed > 0L) {
                "Cleared ${FormatUtils.formatBytes(freed)} of temp cache"
            } else {
                "Temp cache is already clean"
            }
        }
    }

    suspend fun enqueue(
        request: PendingDownloadRequest,
        threadCount: Int = currentSettings.defaultThreads
    ): Long {
        // Keep raw URL completely untouched for SigV4 presigned S3/R2 links
        val cleanUrl = request.url.trim()
        if (!FormatUtils.isSafeHttpUrl(cleanUrl)) {
            _lastNotice.value = "Only HTTP/HTTPS download URLs are supported"
            return -1L
        }

        val requestedMode = if (request.storageMode.isNotBlank()) {
            StorageMode.fromName(request.storageMode)
        } else {
            currentSettings.storageMode
        }
        val requestedTree = request.customTreeUri.ifBlank { currentSettings.customTreeUri }
        val storageTarget = StorageManager.resolveWorkingTarget(
            context = context,
            requestedMode = requestedMode,
            customTreeUri = requestedTree,
            expectedBytes = request.contentLength
        )
        storageTarget.warning?.let { _lastNotice.value = it }

        val initialName = request.suggestedFileName.trim().ifBlank {
            FormatUtils.extractFileName(cleanUrl, mimeType = request.mimeType)
        }
        val safeName = FormatUtils.sanitizeFileName(initialName)
        val mime = FormatUtils.inferMimeType(safeName, request.mimeType)
        val uniqueFile = StorageManager.uniqueFileInDir(storageTarget.workingDir, safeName)
        val resolvedOrigin = request.origin.ifBlank { MediaSniffer.extractOrigin(request.referer).orEmpty() }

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
            origin = resolvedOrigin,
            cookies = request.cookies,
            userAgent = request.userAgent.ifBlank { NetworkClientProvider.DEFAULT_MOBILE_UA },
            storageMode = storageTarget.effectiveMode.name,
            customTreeUri = if (storageTarget.effectiveMode == StorageMode.CUSTOM_SAF) requestedTree else ""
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
                    deleteContentUriQuietly(item.mediaStoreUri)
                }
            }
            repository.deleteDownload(downloadId)
            refreshTempCacheSize()
            tryStartQueued()
        }
    }

    private fun deleteContentUriQuietly(rawUri: String) {
        runCatching {
            val uri = Uri.parse(rawUri)
            if (DocumentsContract.isDocumentUri(context, uri)) {
                DocumentsContract.deleteDocument(context.contentResolver, uri)
            } else {
                context.contentResolver.delete(uri, null, null)
            }
        }
    }

    fun rescanFile(downloadId: Long, fullHash: Boolean = false) {
        scope.launch(Dispatchers.IO) {
            val entity = repository.getDownload(downloadId) ?: return@launch
            var tempCopy: File? = null
            val targetFile: File? = when {
                entity.savePath.isNotBlank() && File(entity.savePath).exists() -> File(entity.savePath)
                entity.mediaStoreUri.isNotBlank() -> {
                    val tmpDir = File(context.filesDir, "scan_tmp").apply { mkdirs() }
                    val dest = File(tmpDir, "scan_${downloadId}_${FormatUtils.sanitizeFileName(entity.fileName)}")
                    val ok = runCatching {
                        context.contentResolver.openInputStream(Uri.parse(entity.mediaStoreUri))?.use { input ->
                            FileOutputStream(dest).use { out ->
                                input.copyTo(out, bufferSize = 1024 * 1024)
                            }
                            true
                        } ?: false
                    }.getOrDefault(false)
                    if (ok) {
                        tempCopy = dest
                        dest
                    } else null
                }
                else -> null
            }

            if (targetFile == null) {
                _lastNotice.value = "File could not be accessed for Checkpost scan"
                return@launch
            }

            repository.updateSecurityScan(
                id = downloadId,
                status = SecurityVerdict.SCANNING.name,
                score = -1,
                summary = if (fullHash) "Computing full SHA-256 in :scanner checkpost…" else "Scanning in :scanner checkpost…",
                sha256 = entity.sha256Hash,
                findings = "",
                isSampledHash = entity.isSampledHash
            )
            try {
                val result = SecurityScanClient.scanIsolated(
                    context = context,
                    file = targetFile,
                    claimedFileName = entity.fileName,
                    fullHash = fullHash
                )
                repository.updateSecurityScan(
                    id = downloadId,
                    status = result.verdict.name,
                    score = result.score,
                    summary = result.summary,
                    sha256 = result.sha256,
                    findings = result.serializedFindings(),
                    isSampledHash = result.isSampledHash
                )
                _lastNotice.value = when (result.verdict) {
                    SecurityVerdict.DANGEROUS -> "Checkpost blocked: ${result.summary}"
                    SecurityVerdict.CLEAN -> if (fullHash) "Full SHA-256 verified clean" else "Checkpost verified clean (${result.score}/100)"
                    SecurityVerdict.CAUTION -> "Checkpost caution: ${result.summary}"
                    else -> "Checkpost scan complete"
                }
            } finally {
                tempCopy?.delete()
            }
        }
    }

    fun quarantineDownload(downloadId: Long) {
        scope.launch(Dispatchers.IO) {
            val entity = repository.getDownload(downloadId) ?: return@launch
            val qDir = File(context.filesDir, "quarantine").apply { mkdirs() }
            val qFile = File(qDir, "${downloadId}_${FormatUtils.sanitizeFileName(entity.fileName)}.quarantined")

            var moved = false
            if (entity.savePath.isNotBlank()) {
                val src = File(entity.savePath)
                if (src.exists()) {
                    moved = StorageManager.moveFileFast(src, qFile) { _, _ -> }
                }
            }
            if (!moved && entity.mediaStoreUri.isNotBlank()) {
                moved = runCatching {
                    context.contentResolver.openInputStream(Uri.parse(entity.mediaStoreUri))?.use { input ->
                        FileOutputStream(qFile).use { out -> input.copyTo(out, bufferSize = 1024 * 1024) }
                        true
                    } ?: false
                }.getOrDefault(false)
            }
            if (entity.mediaStoreUri.isNotBlank()) {
                deleteContentUriQuietly(entity.mediaStoreUri)
            }
            repository.updateQuarantine(
                id = downloadId,
                quarantined = true,
                savePath = if (moved) qFile.absolutePath else entity.savePath,
                mediaStoreUri = "",
                summary = "Quarantined inside app private storage (access blocked)"
            )
            _lastNotice.value = "${entity.fileName} moved to quarantine"
        }
    }

    fun openFile(entity: DownloadEntity): Boolean {
        if (entity.isQuarantined || entity.securityVerdict == SecurityVerdict.DANGEROUS) {
            _lastNotice.value = "Blocked by Checkpost — quarantine or delete ${entity.fileName}"
            return false
        }
        val resolvedMime = FormatUtils.inferMimeType(entity.fileName, entity.mimeType)
        val isVideo = CinemaLibraryStore.isPlayableVideoFileName(entity.fileName, resolvedMime)

        val uri = try {
            resolveShareableUri(entity)
        } catch (_: IllegalArgumentException) {
            if (isVideo && entity.savePath.isNotBlank() && File(entity.savePath).exists()) {
                launchCinemaFallback(entity, entity.savePath)
                return true
            }
            _lastNotice.value = "Cannot expose removable SD Card path to external apps"
            return false
        }

        if (uri == null) {
            _lastNotice.value = "File not found — it may have been moved or deleted"
            return false
        }

        return try {
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, resolvedMime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                clipData = ClipData.newRawUri(entity.fileName, uri)
            }
            val canHandle = viewIntent.resolveActivity(context.packageManager) != null
            if (!canHandle && isVideo) {
                launchCinemaFallback(entity, uri.toString())
                return true
            }
            val chooser = Intent.createChooser(viewIntent, "Open with").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(chooser)
            true
        } catch (e: Exception) {
            if (isVideo) {
                launchCinemaFallback(entity, uri.toString())
                true
            } else {
                _lastNotice.value = "No app found to open ${FormatUtils.fileExtension(entity.fileName).ifBlank { "this" }} files"
                false
            }
        }
    }

    private fun launchCinemaFallback(entity: DownloadEntity, videoTarget: String) {
        val intent = Intent(context, CinemaPlayerActivity::class.java).apply {
            putExtra(CinemaPlayerActivity.EXTRA_VIDEO_URI, videoTarget)
            if (videoTarget.startsWith("content://", true)) {
                clipData = ClipData.newRawUri("cinema_video", Uri.parse(videoTarget))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            putExtra(CinemaPlayerActivity.EXTRA_VIDEO_TITLE, entity.fileName.substringBeforeLast('.'))
            putExtra(CinemaPlayerActivity.EXTRA_SOURCE_TAG, "AeroDL")
            if (entity.referer.isNotBlank()) putExtra(CinemaPlayerActivity.EXTRA_REFERER, entity.referer)
            if (entity.origin.isNotBlank()) putExtra(CinemaPlayerActivity.EXTRA_ORIGIN, entity.origin)
            if (entity.userAgent.isNotBlank()) putExtra(CinemaPlayerActivity.EXTRA_USER_AGENT, entity.userAgent)
            putExtra(CinemaPlayerActivity.EXTRA_RESUME, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        runCatching { context.startActivity(intent) }
            .onFailure { _lastNotice.value = "Unable to open video player: ${it.message?.take(60) ?: "error"}" }
    }

    fun shareFile(entity: DownloadEntity): Boolean {
        if (entity.isQuarantined || entity.securityVerdict == SecurityVerdict.DANGEROUS) {
            _lastNotice.value = "Sharing blocked for quarantined/risky file"
            return false
        }
        return try {
            val uri = resolveShareableUri(entity) ?: run {
                _lastNotice.value = "File not found for sharing"
                return false
            }
            val resolvedMime = FormatUtils.inferMimeType(entity.fileName, entity.mimeType)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = resolvedMime
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri(entity.fileName, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "Share ${entity.fileName}").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(chooser)
            true
        } catch (e: Exception) {
            _lastNotice.value = "Unable to share this file: ${e.message?.take(60) ?: "error"}"
            false
        }
    }

    private fun resolveShareableUri(entity: DownloadEntity): Uri? {
        if (entity.mediaStoreUri.isNotBlank()) {
            val contentUri = Uri.parse(entity.mediaStoreUri)
            val readable = runCatching {
                context.contentResolver.openAssetFileDescriptor(contentUri, "r")?.use { true } ?: false
            }.getOrDefault(false)
            if (readable) return contentUri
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
        val contentType: String?,
        val stripReferer: Boolean = false
    )

    private fun probeUrl(entity: DownloadEntity): ProbeResult {
        val isPresigned = FormatUtils.isPresignedUrl(entity.url)
        var stripRef = false

        // Attempt 1: HEAD request (presigned URLs signed only for GET may return 403 -> fall through cleanly)
        runCatching {
            val headReq = buildRequest(entity, entity.url, includeRange = null, head = true, omitReferrer = false)
            NetworkClientProvider.probeClient.newCall(headReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val length = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                    val acceptRanges = resp.header("Accept-Ranges")
                        ?.equals("bytes", ignoreCase = true) == true
                    if (length > 0L) {
                        return ProbeResult(
                            finalUrl = if (isPresigned) entity.url else resp.request.url.toString(),
                            totalBytes = length,
                            supportsRanges = acceptRanges,
                            contentDisposition = resp.header("Content-Disposition"),
                            contentType = resp.header("Content-Type"),
                            stripReferer = false
                        )
                    }
                } else if (isPresigned && (resp.code == 403 || resp.code == 400) &&
                    (entity.referer.isNotBlank() || entity.origin.isNotBlank())
                ) {
                    val retryHead = buildRequest(entity, entity.url, includeRange = null, head = true, omitReferrer = true)
                    NetworkClientProvider.probeClient.newCall(retryHead).execute().use { retryResp ->
                        if (retryResp.isSuccessful) {
                            val length = retryResp.header("Content-Length")?.toLongOrNull() ?: -1L
                            val acceptRanges = retryResp.header("Accept-Ranges")
                                ?.equals("bytes", ignoreCase = true) == true
                            if (length > 0L) {
                                return ProbeResult(
                                    finalUrl = entity.url,
                                    totalBytes = length,
                                    supportsRanges = acceptRanges,
                                    contentDisposition = retryResp.header("Content-Disposition"),
                                    contentType = retryResp.header("Content-Type"),
                                    stripReferer = true
                                )
                            }
                        }
                    }
                }
            }
        }

        // Attempt 2: Ranged GET bytes=0-0 (works on servers blocking HEAD and S3/R2 GET-only signatures)
        fun executeRangeProbe(omitRef: Boolean): ProbeResult {
            val probeGet = buildRequest(entity, entity.url, includeRange = "bytes=0-0", head = false, omitReferrer = omitRef)
            NetworkClientProvider.probeClient.newCall(probeGet).execute().use { resp ->
                if (!omitRef && isPresigned && (resp.code == 403 || resp.code == 400) &&
                    (entity.referer.isNotBlank() || entity.origin.isNotBlank())
                ) {
                    stripRef = true
                    return executeRangeProbe(omitRef = true)
                }
                val finalUrl = if (isPresigned) entity.url else resp.request.url.toString()
                val cd = resp.header("Content-Disposition")
                val ct = resp.header("Content-Type")
                if (resp.code == 206) {
                    val contentRange = resp.header("Content-Range").orEmpty()
                    val total = contentRange.substringAfter('/', "").trim().toLongOrNull() ?: -1L
                    return ProbeResult(finalUrl, total, total > 0L, cd, ct, stripRef)
                }
                val length = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                val acceptRanges = resp.header("Accept-Ranges")
                    ?.equals("bytes", ignoreCase = true) == true
                return ProbeResult(finalUrl, length, acceptRanges && length > 0L, cd, ct, stripRef)
            }
        }
        return executeRangeProbe(omitRef = false)
    }

    private suspend fun executeDownload(downloadId: Long) {
        val existingWithSegments = repository.getDownloadWithSegments(downloadId) ?: return
        var entity = existingWithSegments.download
        var persistedSegments = existingWithSegments.segments.sortedBy { it.segmentIndex }

        if (HlsStreamDownloader.isHlsUrl(entity.url, entity.mimeType)) {
            executeHlsDownload(downloadId, entity)
            return
        }

        val effectiveMode = if (entity.storageMode.isNotBlank()) {
            StorageMode.fromName(entity.storageMode)
        } else {
            currentSettings.storageMode
        }
        val effectiveTreeUri = entity.customTreeUri.ifBlank { currentSettings.customTreeUri }
        val storageTarget = StorageManager.resolveWorkingTarget(
            context = context,
            requestedMode = effectiveMode,
            customTreeUri = effectiveTreeUri,
            expectedBytes = entity.totalBytes
        )
        storageTarget.warning?.let { _lastNotice.value = it }

        val stripRefererFlag = AtomicBoolean(false)

        if (persistedSegments.isEmpty()) {
            repository.updateDownloadStatus(downloadId, DownloadStatus.PROBING.name, 0L)
            val probe = probeUrl(entity)
            stripRefererFlag.set(probe.stripReferer)

            // Re-resolve filename from response Content-Disposition or response-content-disposition query param
            val hasRealName = !entity.fileName.startsWith("aerodl_") && entity.fileName.contains('.')
            val resolvedFileName = if (!hasRealName || !probe.contentDisposition.isNullOrBlank()) {
                val fromProbe = FormatUtils.extractFileName(probe.finalUrl, probe.contentDisposition, probe.contentType)
                if (!hasRealName || (!fromProbe.startsWith("aerodl_") && fromProbe.contains('.'))) fromProbe else entity.fileName
            } else {
                entity.fileName
            }

            val existingFile = File(entity.savePath)
            val finalFile = if (entity.fileName == resolvedFileName && existingFile.parentFile == storageTarget.workingDir) {
                existingFile
            } else {
                StorageManager.uniqueFileInDir(storageTarget.workingDir, resolvedFileName)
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
                                            rateLimiterStartBytes = rateLimiterStartBytes,
                                            stripRefererFlag = stripRefererFlag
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
                            rateLimiterStartBytes = rateLimiterStartBytes,
                            stripRefererFlag = stripRefererFlag
                        )
                    }
                    // Single metadata flush at completion (never per-chunk)
                    sharedChannel.force(false)
                } finally {
                    monitorJob.cancel()
                    flushChangedSegments(downloadId, runtimeSegments, forceAll = true)
                }
            }
        }

        finalizeCheckpostAndExport(
            downloadId = downloadId,
            entity = entity,
            workingFile = targetFile,
            effectiveMode = storageTarget.effectiveMode,
            customTreeUri = effectiveTreeUri,
            isHls = false,
            hlsSegmentCount = 0
        )
    }

    private suspend fun executeHlsDownload(downloadId: Long, initialEntity: DownloadEntity) {
        repository.updateDownloadStatus(downloadId, DownloadStatus.PROBING.name, 0L)
        val effectiveMode = if (initialEntity.storageMode.isNotBlank()) {
            StorageMode.fromName(initialEntity.storageMode)
        } else {
            currentSettings.storageMode
        }
        val effectiveTreeUri = initialEntity.customTreeUri.ifBlank { currentSettings.customTreeUri }
        val storageTarget = StorageManager.resolveWorkingTarget(
            context = context,
            requestedMode = effectiveMode,
            customTreeUri = effectiveTreeUri,
            expectedBytes = initialEntity.totalBytes
        )
        storageTarget.warning?.let { _lastNotice.value = it }

        val baseFile = if (initialEntity.savePath.isNotBlank()) {
            File(initialEntity.savePath)
        } else {
            StorageManager.uniqueFileInDir(storageTarget.workingDir, initialEntity.fileName)
        }
        val origin = initialEntity.origin.ifBlank { MediaSniffer.extractOrigin(initialEntity.referer).orEmpty() }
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
            },
            onMergeProgress = { pct, speedBps ->
                activeSpeeds[downloadId] = speedBps
                repository.updateDownloadPhase(
                    id = downloadId,
                    status = DownloadStatus.MERGING.name,
                    phaseMessage = "Joining segments… $pct%",
                    phaseProgress = pct,
                    speed = speedBps
                )
            }
        )

        finalizeCheckpostAndExport(
            downloadId = downloadId,
            entity = activeEntity.copy(fileName = result.outputFile.name, savePath = result.outputFile.absolutePath),
            workingFile = result.outputFile,
            effectiveMode = storageTarget.effectiveMode,
            customTreeUri = effectiveTreeUri,
            isHls = true,
            hlsSegmentCount = result.segmentCount
        )
    }

    private suspend fun finalizeCheckpostAndExport(
        downloadId: Long,
        entity: DownloadEntity,
        workingFile: File,
        effectiveMode: StorageMode,
        customTreeUri: String,
        isHls: Boolean,
        hlsSegmentCount: Int
    ) {
        val finalSize = workingFile.length().coerceAtLeast(if (entity.totalBytes > 0L) entity.totalBytes else 0L)

        // Phase 1: Isolated :scanner Checkpost
        activeSpeeds.remove(downloadId)
        repository.updateDownloadPhase(
            id = downloadId,
            status = DownloadStatus.SCANNING.name,
            phaseMessage = "Checkpost scanning…",
            phaseProgress = -1,
            speed = 0L
        )
        repository.updateSecurityScan(
            id = downloadId,
            status = SecurityVerdict.SCANNING.name,
            score = -1,
            summary = "Scanning in isolated :scanner checkpost…",
            sha256 = "",
            findings = "",
            isSampledHash = false
        )
        val scanResult = SecurityScanClient.scanIsolated(
            context = context,
            file = workingFile,
            claimedFileName = entity.fileName,
            fullHash = false
        )
        repository.updateSecurityScan(
            id = downloadId,
            status = scanResult.verdict.name,
            score = scanResult.score,
            summary = scanResult.summary,
            sha256 = scanResult.sha256,
            findings = scanResult.serializedFindings(),
            isSampledHash = scanResult.isSampledHash
        )

        var finalUri = ""
        var finalPath = workingFile.absolutePath
        var finalName = entity.fileName

        if (scanResult.verdict == SecurityVerdict.DANGEROUS) {
            _lastNotice.value = "Checkpost blocked ${entity.fileName}: review, quarantine, or delete"
        } else {
            val resolvedMime = FormatUtils.inferMimeType(entity.fileName, entity.mimeType)
            when (effectiveMode) {
                StorageMode.CUSTOM_SAF -> {
                    if (customTreeUri.isNotBlank()) {
                        repository.updateDownloadPhase(
                            id = downloadId,
                            status = DownloadStatus.EXPORTING.name,
                            phaseMessage = "Moving to Custom Folder… 0%",
                            phaseProgress = 0,
                            speed = 0L
                        )
                        val exp = StorageManager.exportToSafTree(
                            context = context,
                            sourceFile = workingFile,
                            treeUriString = customTreeUri,
                            desiredName = entity.fileName,
                            mimeType = resolvedMime
                        ) { pct, spd ->
                            activeSpeeds[downloadId] = spd
                            repository.updateDownloadPhase(
                                id = downloadId,
                                status = DownloadStatus.EXPORTING.name,
                                phaseMessage = "Moving to Custom Folder… $pct%",
                                phaseProgress = pct,
                                speed = spd
                            )
                        }
                        if (exp != null && exp.verified) {
                            finalUri = exp.contentUri
                            finalName = exp.finalFileName
                            // Instant cleanup of working file once destination length verified
                            runCatching { workingFile.delete() }
                            finalPath = ""
                        } else {
                            _lastNotice.value = "Custom folder export failed — kept safely in app storage"
                        }
                    }
                }
                StorageMode.INTERNAL_DOWNLOADS -> {
                    if (currentSettings.autoExportToDownloads && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        repository.updateDownloadPhase(
                            id = downloadId,
                            status = DownloadStatus.EXPORTING.name,
                            phaseMessage = "Moving to Downloads… 0%",
                            phaseProgress = 0,
                            speed = 0L
                        )
                        val exp = StorageManager.exportToMediaStore(
                            context = context,
                            sourceFile = workingFile,
                            desiredName = entity.fileName,
                            mimeType = resolvedMime
                        ) { pct, spd ->
                            activeSpeeds[downloadId] = spd
                            repository.updateDownloadPhase(
                                id = downloadId,
                                status = DownloadStatus.EXPORTING.name,
                                phaseMessage = "Moving to Downloads… $pct%",
                                phaseProgress = pct,
                                speed = spd
                            )
                        }
                        if (exp != null && exp.verified) {
                            finalUri = exp.contentUri
                            finalName = exp.finalFileName
                            // Delete app-private working copy immediately so disk usage never doubles
                            runCatching { workingFile.delete() }
                            finalPath = ""
                        }
                    }
                }
                StorageMode.SD_CARD -> {
                    // Written directly on SD Card volume — instant zero-copy finalization!
                    finalPath = workingFile.absolutePath
                }
            }
        }

        // Instant cleanup of any leftover HLS cache or temp files for this download
        workingFile.parentFile?.let { parent ->
            runCatching {
                HlsStreamDownloader.cacheDirForDownload(parent, downloadId).deleteRecursively()
            }
        }
        activeSpeeds.remove(downloadId)
        repository.markDownloadCompleted(
            id = downloadId,
            finalBytes = finalSize,
            mediaStoreUri = finalUri,
            savePath = finalPath,
            fileName = finalName
        )
        refreshTempCacheSize()

        if (isHls && scanResult.verdict != SecurityVerdict.DANGEROUS) {
            _lastNotice.value = "HLS video assembled ($hlsSegmentCount segments): $finalName"
        }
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
        rateLimiterStartBytes: Long,
        stripRefererFlag: AtomicBoolean
    ) {
        val initialExpected = synchronized(stealLock) { segment.endByte - segment.startByte + 1L }
        if (segment.downloadedBytes.get() >= initialExpected) {
            segment.status = SegmentStatus.DONE
            return
        }

        var attempt = 0
        var retriedWithoutRef = false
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
            var retryNoReferer = false

            try {
                val request = buildRequest(
                    entity = entity,
                    url = entity.url,
                    includeRange = "bytes=$rangeStart-$rangeEnd",
                    head = false,
                    omitReferrer = stripRefererFlag.get()
                )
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
                        if (!retriedWithoutRef &&
                            !stripRefererFlag.get() &&
                            FormatUtils.isPresignedUrl(entity.url) &&
                            (response.code == 403 || response.code == 400) &&
                            (entity.referer.isNotBlank() || entity.origin.isNotBlank())
                        ) {
                            stripRefererFlag.set(true)
                            retriedWithoutRef = true
                            retryNoReferer = true
                        } else if (response.code == 429 || response.code == 503) {
                            wasRateLimited = true
                            retryAfterHeader = response.header("Retry-After")
                            throw IOException("HTTP ${response.code} rate limit")
                        } else {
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
                    }
                } finally {
                    flushDirectBuffer()
                    telemetry.activeCall = null
                }

                if (retryNoReferer) continue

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
        rateLimiterStartBytes: Long,
        stripRefererFlag: AtomicBoolean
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

        suspend fun executeAttempt(omitRef: Boolean) {
            val request = buildRequest(entity, entity.url, rangeHeader, head = false, omitReferrer = omitRef)
            NetworkClientProvider.downloadClient.newCall(request).execute().use { response ->
                if (!omitRef &&
                    FormatUtils.isPresignedUrl(entity.url) &&
                    (response.code == 403 || response.code == 400) &&
                    (entity.referer.isNotBlank() || entity.origin.isNotBlank())
                ) {
                    stripRefererFlag.set(true)
                    executeAttempt(omitRef = true)
                    return
                }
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
        }

        executeAttempt(omitRef = stripRefererFlag.get())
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
        head: Boolean,
        omitReferrer: Boolean = false
    ): Request {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", entity.userAgent.ifBlank { NetworkClientProvider.DEFAULT_MOBILE_UA })
            .header("Accept", "*/*")
            .header("Accept-Encoding", "identity")
            .header("Connection", "keep-alive")

        if (!omitReferrer) {
            if (entity.referer.isNotBlank()) {
                builder.header("Referer", entity.referer)
            }
            val resolvedOrigin = entity.origin.ifBlank { MediaSniffer.extractOrigin(entity.referer).orEmpty() }
            if (resolvedOrigin.isNotBlank()) {
                builder.header("Origin", resolvedOrigin)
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
