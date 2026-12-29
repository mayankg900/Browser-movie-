package com.example.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

data class HlsQualityVariant(
    val url: String,
    val label: String,
    val bandwidthBps: Long,
    val width: Int = 0,
    val height: Int = 0,
    val codecs: String = ""
)

data class HlsKey(
    val method: String,
    val uri: String? = null,
    val iv: ByteArray? = null,
    val keyFormat: String = "identity"
)

data class HlsSegment(
    val url: String,
    val sequence: Long,
    val durationSec: Double,
    val byteRange: String? = null,
    val key: HlsKey? = null
)

data class HlsMediaPlaylist(
    val targetDurationSec: Double,
    val initMapUrl: String? = null,
    val initMapByteRange: String? = null,
    val segments: List<HlsSegment>,
    val isEndList: Boolean = true
)

data class HlsDownloadResult(
    val outputFile: File,
    val totalBytes: Long,
    val segmentCount: Int,
    val isFmp4: Boolean
)

/**
 * Multi-threaded non-DRM HLS (.m3u8) playlist parser, AES-128 decryptor,
 * resumable segment downloader, and sequential assembler.
 */
object HlsStreamDownloader {

    private const val MAX_SEGMENT_RETRIES = 4
    private const val MERGE_BUFFER_BYTES = 4L * 1024L * 1024L // 4 MB fast channel transfer
    private const val MERGE_EMIT_INTERVAL_MS = 250L

    fun isHlsUrl(url: String, mimeType: String = ""): Boolean {
        val lowerUrl = url.lowercase(Locale.US)
        val lowerMime = mimeType.lowercase(Locale.US)
        if (lowerMime.contains("application/vnd.apple.mpegurl") ||
            lowerMime.contains("application/x-mpegurl") ||
            lowerMime.contains("audio/mpegurl")
        ) {
            return true
        }
        val path = runCatching { URI(lowerUrl).path.orEmpty() }.getOrDefault(lowerUrl.substringBefore('?'))
        return path.endsWith(".m3u8") || lowerUrl.contains(".m3u8?") || lowerUrl.contains(".m3u8&")
    }

    fun isMasterPlaylist(content: String): Boolean {
        return content.contains("#EXT-X-STREAM-INF", ignoreCase = true)
    }

    /**
     * Parses `#EXTM3U` master playlists (`#EXT-X-STREAM-INF`) into selectable quality variants
     * ordered from highest resolution/bandwidth to lowest.
     */
    fun parseMasterPlaylist(content: String, baseUrl: String): List<HlsQualityVariant> {
        val lines = content.lineSequence().map { it.trim() }.toList()
        val variants = ArrayList<HlsQualityVariant>()
        var pendingAttrs: Map<String, String>? = null

        for (line in lines) {
            if (line.isEmpty()) continue
            if (line.startsWith("#EXT-X-STREAM-INF:", ignoreCase = true)) {
                pendingAttrs = parseAttributeList(line.substringAfter(':'))
            } else if (!line.startsWith("#") && pendingAttrs != null) {
                val resolvedUrl = resolveUrl(baseUrl, line)
                if (resolvedUrl != null && FormatUtils.isSafeHttpUrl(resolvedUrl)) {
                    val bandwidth = pendingAttrs["AVERAGE-BANDWIDTH"]?.toLongOrNull()
                        ?: pendingAttrs["BANDWIDTH"]?.toLongOrNull()
                        ?: 0L
                    val res = pendingAttrs["RESOLUTION"].orEmpty()
                    val (w, h) = parseResolution(res)
                    val codecs = pendingAttrs["CODECS"].orEmpty().trim('"')
                    val nameAttr = pendingAttrs["NAME"].orEmpty().trim('"')
                    val mbpsLabel = if (bandwidth > 0L) {
                        String.format(Locale.US, "%.1f Mbps", bandwidth / 1_000_000.0)
                    } else ""
                    val qLabel = when {
                        h > 0 -> "${h}p"
                        nameAttr.isNotBlank() -> nameAttr
                        bandwidth > 0L -> mbpsLabel
                        else -> "Stream"
                    }
                    val fullLabel = if (h > 0 && mbpsLabel.isNotEmpty()) "$qLabel • $mbpsLabel" else qLabel
                    variants.add(
                        HlsQualityVariant(
                            url = resolvedUrl,
                            label = fullLabel,
                            bandwidthBps = bandwidth,
                            width = w,
                            height = h,
                            codecs = codecs
                        )
                    )
                }
                pendingAttrs = null
            }
        }

        return variants
            .distinctBy { it.url }
            .sortedWith(compareByDescending<HlsQualityVariant> { it.height }.thenByDescending { it.bandwidthBps })
    }

    /**
     * Parses media playlists (`#EXTINF`, `#EXT-X-MAP`, `#EXT-X-KEY`, `#EXT-X-BYTERANGE`).
     * Supports `METHOD=NONE` and standard `METHOD=AES-128` (non-DRM).
     */
    fun parseMediaPlaylist(content: String, baseUrl: String): HlsMediaPlaylist {
        val lines = content.lineSequence().map { it.trim() }.toList()
        var targetDuration = 6.0
        var mediaSequence = 0L
        var isEndList = false
        var initMapUrl: String? = null
        var initMapByteRange: String? = null
        var currentKey: HlsKey? = null
        var pendingDuration = 0.0
        var pendingByteRange: String? = null
        var hasExtInf = false
        val segments = ArrayList<HlsSegment>()

        for (line in lines) {
            if (line.isEmpty()) continue
            when {
                line.startsWith("#EXT-X-TARGETDURATION:", ignoreCase = true) -> {
                    targetDuration = line.substringAfter(':').trim().toDoubleOrNull() ?: targetDuration
                }
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:", ignoreCase = true) -> {
                    mediaSequence = line.substringAfter(':').trim().toLongOrNull() ?: mediaSequence
                }
                line.equals("#EXT-X-ENDLIST", ignoreCase = true) -> {
                    isEndList = true
                }
                line.startsWith("#EXT-X-MAP:", ignoreCase = true) -> {
                    val attrs = parseAttributeList(line.substringAfter(':'))
                    val uri = attrs["URI"]?.trim('"')
                    if (!uri.isNullOrBlank()) {
                        initMapUrl = resolveUrl(baseUrl, uri)
                        initMapByteRange = attrs["BYTERANGE"]?.trim('"')
                    }
                }
                line.startsWith("#EXT-X-KEY:", ignoreCase = true) -> {
                    val attrs = parseAttributeList(line.substringAfter(':'))
                    val method = attrs["METHOD"]?.uppercase(Locale.US)?.trim().orEmpty().ifBlank { "NONE" }
                    val keyFormat = attrs["KEYFORMAT"]?.trim('"')?.lowercase(Locale.US).orEmpty().ifBlank { "identity" }
                    if (method == "NONE") {
                        currentKey = null
                    } else {
                        val rawUri = attrs["URI"]?.trim('"')
                        val keyUrl = if (!rawUri.isNullOrBlank()) resolveUrl(baseUrl, rawUri) else null
                        val iv = attrs["IV"]?.let { parseHexIv(it) }
                        currentKey = HlsKey(method = method, uri = keyUrl, iv = iv, keyFormat = keyFormat)
                    }
                }
                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    pendingDuration = line.substringAfter(':').substringBefore(',').trim().toDoubleOrNull() ?: targetDuration
                    hasExtInf = true
                }
                line.startsWith("#EXT-X-BYTERANGE:", ignoreCase = true) -> {
                    pendingByteRange = line.substringAfter(':').trim()
                }
                !line.startsWith("#") && hasExtInf -> {
                    val segUrl = resolveUrl(baseUrl, line)
                    if (segUrl != null && FormatUtils.isSafeHttpUrl(segUrl)) {
                        segments.add(
                            HlsSegment(
                                url = segUrl,
                                sequence = mediaSequence++,
                                durationSec = pendingDuration,
                                byteRange = pendingByteRange,
                                key = currentKey
                            )
                        )
                    }
                    hasExtInf = false
                    pendingDuration = 0.0
                    pendingByteRange = null
                }
            }
        }

        return HlsMediaPlaylist(
            targetDurationSec = targetDuration,
            initMapUrl = initMapUrl,
            initMapByteRange = initMapByteRange,
            segments = segments,
            isEndList = isEndList
        )
    }

    fun decryptAes128Cbc(encrypted: ByteArray, keyBytes: ByteArray, ivBytes: ByteArray): ByteArray {
        require(keyBytes.size == 16) { "AES-128 key must be 16 bytes (got ${keyBytes.size})" }
        require(ivBytes.size == 16) { "AES-128 IV must be 16 bytes (got ${ivBytes.size})" }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(ivBytes))
        return cipher.doFinal(encrypted)
    }

    fun sequenceToIv(sequence: Long): ByteArray {
        val buf = ByteBuffer.allocate(16)
        buf.putLong(0L)
        buf.putLong(sequence)
        return buf.array()
    }

    fun parseHexIv(raw: String): ByteArray? {
        val hex = raw.trim().removePrefix("0x").removePrefix("0X")
        if (hex.isEmpty() || hex.length > 32) return null
        val padded = hex.padStart(32, '0')
        return runCatching {
            ByteArray(16) { idx ->
                padded.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
            }
        }.getOrNull()
    }

    fun cacheDirForDownload(parentDir: File, downloadId: Long): File =
        File(parentDir, ".hls_cache_$downloadId")

    suspend fun fetchQualityVariants(
        url: String,
        referer: String = "",
        origin: String = "",
        cookies: String = "",
        userAgent: String = NetworkClientProvider.DEFAULT_MOBILE_UA,
        client: OkHttpClient = NetworkClientProvider.probeClient
    ): List<HlsQualityVariant> = withContext(Dispatchers.IO) {
        if (!FormatUtils.isSafeHttpUrl(url)) return@withContext emptyList()
        val resolvedOrigin = origin.ifBlank { MediaSniffer.extractOrigin(referer).orEmpty() }
        runCatching {
            val req = buildRequest(url, referer, resolvedOrigin, cookies, userAgent)
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val body = resp.body?.string().orEmpty()
                if (!isMasterPlaylist(body)) return@withContext emptyList()
                parseMasterPlaylist(body, resp.request.url.toString())
            }
        }.getOrDefault(emptyList())
    }

    suspend fun downloadHlsStream(
        downloadId: Long,
        playlistUrl: String,
        targetFile: File,
        threadCount: Int,
        referer: String,
        origin: String,
        cookies: String,
        userAgent: String,
        client: OkHttpClient = NetworkClientProvider.downloadClient,
        onSegmentPlanReady: suspend (segmentCount: Int, isFmp4: Boolean, resolvedOutputFile: File) -> Unit = { _, _, _ -> },
        onProgress: suspend (
            downloadedBytes: Long,
            estimatedTotalBytes: Long,
            completedSegments: Int,
            totalSegments: Int,
            speedBps: Long
        ) -> Unit = { _, _, _, _, _ -> },
        onBucketProgress: suspend (bucketIndex: Int, done: Boolean) -> Unit = { _, _ -> },
        onMergeProgress: suspend (percent: Int, speedBps: Long) -> Unit = { _, _ -> }
    ): HlsDownloadResult = withContext(Dispatchers.IO) {
        val resolvedUa = userAgent.ifBlank { NetworkClientProvider.DEFAULT_MOBILE_UA }
        val resolvedOrigin = origin.ifBlank { MediaSniffer.extractOrigin(referer).orEmpty() }

        // 1. Fetch & resolve master -> media playlist
        var currentPlaylistUrl = playlistUrl
        var playlistText = fetchText(client, currentPlaylistUrl, referer, resolvedOrigin, cookies, resolvedUa)
        if (isMasterPlaylist(playlistText)) {
            val variants = parseMasterPlaylist(playlistText, currentPlaylistUrl)
            val best = variants.firstOrNull()
                ?: throw IOException("Master HLS playlist contains no playable variants")
            currentPlaylistUrl = best.url
            playlistText = fetchText(client, currentPlaylistUrl, referer, resolvedOrigin, cookies, resolvedUa)
        }

        val mediaPlaylist = parseMediaPlaylist(playlistText, currentPlaylistUrl)
        if (mediaPlaylist.segments.isEmpty()) {
            throw IOException("HLS playlist contains no downloadable segments")
        }

        // Refuse DRM-protected streams honestly
        mediaPlaylist.segments.firstOrNull { seg ->
            seg.key != null && (
                !seg.key.method.equals("AES-128", ignoreCase = true) ||
                    (seg.key.keyFormat != "identity" && seg.key.keyFormat.isNotBlank())
                )
        }?.key?.let { drmKey ->
            throw IOException("DRM-protected HLS stream (${drmKey.method}) is not supported")
        }

        val initMapUrl = mediaPlaylist.initMapUrl
        val isFmp4 = !initMapUrl.isNullOrBlank()
        val desiredExt = if (isFmp4) ".mp4" else ".ts"
        val resolvedOut = ensureExtension(targetFile, desiredExt)
        resolvedOut.parentFile?.mkdirs()

        val totalSegments = mediaPlaylist.segments.size
        val bucketCount = totalSegments.coerceIn(1, 16)
        onSegmentPlanReady(totalSegments, isFmp4, resolvedOut)

        val cacheDir = cacheDirForDownload(resolvedOut.parentFile ?: targetFile.parentFile!!, downloadId)
        cacheDir.mkdirs()

        // 2. Download init map segment if fMP4
        val initFile = File(cacheDir, "init.mp4")
        if (!initMapUrl.isNullOrBlank() && (!initFile.exists() || initFile.length() == 0L)) {
            val initBytes = fetchBytesWithRetry(
                client,
                initMapUrl,
                referer,
                resolvedOrigin,
                cookies,
                resolvedUa,
                mediaPlaylist.initMapByteRange
            )
            initFile.writeBytes(initBytes)
        }

        // 3. Key cache so AES-128 keys are fetched once per URI
        val keyCache = ConcurrentHashMap<String, ByteArray>()

        // Account for already-completed cached segments (instant resume!)
        val completedBytesAtomic = AtomicLong(if (initFile.exists()) initFile.length() else 0L)
        val completedCountAtomic = AtomicInteger(0)
        val segFiles = Array(totalSegments) { idx -> File(cacheDir, String.format(Locale.US, "seg_%06d.part", idx)) }
        val pendingIndices = ArrayList<Int>(totalSegments)
        for (i in 0 until totalSegments) {
            val f = segFiles[i]
            if (f.exists() && f.length() > 0L) {
                completedBytesAtomic.addAndGet(f.length())
                completedCountAtomic.incrementAndGet()
            } else {
                pendingIndices.add(i)
            }
        }

        val concurrency = threadCount.coerceIn(1, 16)
        val semaphore = Semaphore(concurrency)
        val startTimeNs = System.nanoTime()
        val sessionStartBytes = completedBytesAtomic.get()
        val lastProgressMs = AtomicLong(0L)

        suspend fun emitProgress(force: Boolean = false) {
            val nowMs = System.currentTimeMillis()
            val prev = lastProgressMs.get()
            if (!force && nowMs - prev < 300L) return
            if (!force && !lastProgressMs.compareAndSet(prev, nowMs)) return
            val doneCount = completedCountAtomic.get()
            val dlBytes = completedBytesAtomic.get()
            val avgPerSeg = if (doneCount > 0) dlBytes.toDouble() / doneCount else 0.0
            val estTotal = if (doneCount > 0) (avgPerSeg * totalSegments).toLong().coerceAtLeast(dlBytes) else -1L
            val elapsedSec = ((System.nanoTime() - startTimeNs) / 1_000_000_000.0).coerceAtLeast(0.05)
            val speedBps = ((dlBytes - sessionStartBytes).coerceAtLeast(0L) / elapsedSec).toLong()
            onProgress(dlBytes, estTotal, doneCount, totalSegments, speedBps)
        }

        emitProgress(force = true)

        // 4. Download segments concurrently
        val bucketCompleted = Array(bucketCount) { AtomicInteger(0) }
        val bucketSizes = IntArray(bucketCount)
        for (i in 0 until totalSegments) {
            val b = (i * bucketCount) / totalSegments
            bucketSizes[b]++
            if (segFiles[i].exists() && segFiles[i].length() > 0L) {
                bucketCompleted[b].incrementAndGet()
            }
        }
        for (b in 0 until bucketCount) {
            if (bucketSizes[b] > 0 && bucketCompleted[b].get() >= bucketSizes[b]) {
                onBucketProgress(b, true)
            }
        }

        coroutineScope {
            pendingIndices.map { idx ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        val seg = mediaPlaylist.segments[idx]
                        val outPart = segFiles[idx]
                        val tmpPart = File(cacheDir, String.format(Locale.US, "seg_%06d.tmp", idx))

                        var data = fetchBytesWithRetry(
                            client,
                            seg.url,
                            referer,
                            resolvedOrigin,
                            cookies,
                            resolvedUa,
                            seg.byteRange
                        )

                        val key = seg.key
                        if (key != null && key.method.equals("AES-128", ignoreCase = true)) {
                            val keyUri = key.uri ?: throw IOException("AES-128 HLS key missing URI")
                            val keyBytes = keyCache[keyUri] ?: run {
                                val fetched = fetchBytesWithRetry(client, keyUri, referer, resolvedOrigin, cookies, resolvedUa, null)
                                if (fetched.size != 16) {
                                    throw IOException("Invalid AES-128 key length: ${fetched.size}")
                                }
                                keyCache[keyUri] = fetched
                                fetched
                            }
                            val iv = key.iv ?: sequenceToIv(seg.sequence)
                            data = decryptAes128Cbc(data, keyBytes, iv)
                        }

                        tmpPart.writeBytes(data)
                        if (!tmpPart.renameTo(outPart)) {
                            tmpPart.copyTo(outPart, overwrite = true)
                            tmpPart.delete()
                        }

                        completedBytesAtomic.addAndGet(data.size.toLong())
                        completedCountAtomic.incrementAndGet()
                        val b = (idx * bucketCount) / totalSegments
                        if (bucketCompleted[b].incrementAndGet() >= bucketSizes[b]) {
                            onBucketProgress(b, true)
                        }
                        emitProgress(force = false)
                    }
                }
            }.awaitAll()
        }

        emitProgress(force = true)

        // 5. Fast 4 MB FileChannel.transferTo sequential assembly with immediate per-segment deletion
        val totalExpectedBytes = (if (initFile.exists()) initFile.length() else 0L) +
            segFiles.sumOf { if (it.exists()) it.length() else 0L }.coerceAtLeast(1L)
        var assembledBytes = 0L
        val mergeStartNs = System.nanoTime()
        var lastMergeEmitMs = 0L
        onMergeProgress(0, 0L)

        FileOutputStream(resolvedOut, false).channel.use { outChannel ->
            suspend fun appendAndDelete(source: File) {
                val segLen = source.length()
                FileInputStream(source).channel.use { inChannel ->
                    var pos = 0L
                    while (pos < segLen) {
                        val chunk = minOf(MERGE_BUFFER_BYTES, segLen - pos)
                        val written = inChannel.transferTo(pos, chunk, outChannel)
                        if (written <= 0L) throw IOException("Zero-byte transfer during HLS assembly")
                        pos += written
                        assembledBytes += written
                    }
                }
                // Delete immediately after appending so peak storage never doubles
                runCatching { source.delete() }
                val nowMs = System.currentTimeMillis()
                if (nowMs - lastMergeEmitMs >= MERGE_EMIT_INTERVAL_MS) {
                    lastMergeEmitMs = nowMs
                    val elapsedSec = ((System.nanoTime() - mergeStartNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                    val speed = (assembledBytes / elapsedSec).toLong()
                    val pct = ((assembledBytes * 100L) / totalExpectedBytes).toInt().coerceIn(0, 99)
                    onMergeProgress(pct, speed)
                }
            }

            if (isFmp4 && initFile.exists()) {
                appendAndDelete(initFile)
            }
            for (i in 0 until totalSegments) {
                val segFile = segFiles[i]
                if (!segFile.exists()) throw IOException("Missing HLS segment #$i during assembly")
                appendAndDelete(segFile)
            }
            outChannel.force(false)
        }
        onMergeProgress(100, 0L)

        // Clean up temporary segment cache folder immediately after assembly
        runCatching { cacheDir.deleteRecursively() }

        HlsDownloadResult(
            outputFile = resolvedOut,
            totalBytes = assembledBytes,
            segmentCount = totalSegments,
            isFmp4 = isFmp4
        )
    }

    private fun fetchText(
        client: OkHttpClient,
        url: String,
        referer: String,
        origin: String,
        cookies: String,
        userAgent: String
    ): String {
        val req = buildRequest(url, referer, origin, cookies, userAgent)
        client.newCall(req).execute().use { resp ->
            if ((resp.code == 403 || resp.code == 400) && FormatUtils.isPresignedUrl(url) &&
                (referer.isNotBlank() || origin.isNotBlank())
            ) {
                // Retry once without Referer/Origin on presigned S3/R2 playlists
                val retryReq = buildRequest(url, "", "", cookies, userAgent)
                client.newCall(retryReq).execute().use { retryResp ->
                    if (!retryResp.isSuccessful) {
                        throw IOException("HLS playlist HTTP ${retryResp.code}: ${retryResp.message}")
                    }
                    return retryResp.body?.string() ?: throw IOException("Empty HLS playlist response")
                }
            }
            if (!resp.isSuccessful) {
                throw IOException("HLS playlist HTTP ${resp.code}: ${resp.message}")
            }
            return resp.body?.string() ?: throw IOException("Empty HLS playlist response")
        }
    }

    private suspend fun fetchBytesWithRetry(
        client: OkHttpClient,
        url: String,
        referer: String,
        origin: String,
        cookies: String,
        userAgent: String,
        byteRange: String?
    ): ByteArray {
        var attempt = 0
        var stripRef = false
        var lastError: Exception? = null
        while (attempt <= MAX_SEGMENT_RETRIES) {
            try {
                val req = buildRequest(
                    url = url,
                    referer = if (stripRef) "" else referer,
                    origin = if (stripRef) "" else origin,
                    cookies = cookies,
                    userAgent = userAgent,
                    hlsByteRange = byteRange
                )
                client.newCall(req).execute().use { resp ->
                    if (!stripRef && (resp.code == 403 || resp.code == 400) &&
                        FormatUtils.isPresignedUrl(url) &&
                        (referer.isNotBlank() || origin.isNotBlank())
                    ) {
                        stripRef = true
                        continue
                    }
                    if (!resp.isSuccessful && resp.code != 206) {
                        throw IOException("HLS segment HTTP ${resp.code}")
                    }
                    return resp.body?.bytes() ?: throw IOException("Empty HLS segment body")
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                lastError = e
                attempt++
                if (attempt <= MAX_SEGMENT_RETRIES) {
                    delay(350L * attempt)
                }
            }
        }
        throw lastError ?: IOException("Failed to fetch HLS segment after $MAX_SEGMENT_RETRIES retries")
    }

    private fun buildRequest(
        url: String,
        referer: String,
        origin: String,
        cookies: String,
        userAgent: String,
        hlsByteRange: String? = null
    ): Request {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent.ifBlank { NetworkClientProvider.DEFAULT_MOBILE_UA })
            .header("Accept", "*/*")
            .header("Connection", "keep-alive")

        if (referer.isNotBlank()) builder.header("Referer", referer)
        if (origin.isNotBlank()) builder.header("Origin", origin)
        if (cookies.isNotBlank()) builder.header("Cookie", cookies)

        if (!hlsByteRange.isNullOrBlank()) {
            val parts = hlsByteRange.split('@')
            val len = parts.getOrNull(0)?.toLongOrNull()
            val offset = parts.getOrNull(1)?.toLongOrNull()
            if (len != null && offset != null && len > 0L) {
                builder.header("Range", "bytes=$offset-${offset + len - 1L}")
            }
        }
        return builder.build()
    }

    private fun ensureExtension(target: File, ext: String): File {
        val name = target.name
        val base = when {
            name.endsWith(".m3u8", ignoreCase = true) -> name.dropLast(5)
            name.endsWith(".ts", ignoreCase = true) || name.endsWith(".mp4", ignoreCase = true) -> {
                return target
            }
            else -> name.substringBeforeLast('.').ifBlank { name }
        }
        var candidate = File(target.parentFile, "$base$ext")
        var idx = 1
        while (candidate.exists() && candidate != target && idx < 999) {
            candidate = File(target.parentFile, "$base ($idx)$ext")
            idx++
        }
        return candidate
    }

    private fun parseAttributeList(raw: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        val regex = Regex("""([A-Z0-9-]+)=("[^"]*"|[^,]*)""", RegexOption.IGNORE_CASE)
        regex.findAll(raw).forEach { m ->
            result[m.groupValues[1].uppercase(Locale.US)] = m.groupValues[2].trim()
        }
        return result
    }

    private fun parseResolution(raw: String): Pair<Int, Int> {
        val parts = raw.lowercase(Locale.US).split('x')
        if (parts.size != 2) return 0 to 0
        return (parts[0].trim().toIntOrNull() ?: 0) to (parts[1].trim().toIntOrNull() ?: 0)
    }

    fun resolveUrl(baseUrl: String, ref: String): String? {
        val clean = ref.trim()
        if (clean.isEmpty() || clean.startsWith("javascript:", true) || clean.startsWith("data:", true)) return null
        if (clean.startsWith("http://", true) || clean.startsWith("https://", true)) return clean
        if (clean.startsWith("//")) return "https:$clean"
        return runCatching { URI(baseUrl).resolve(clean).toString() }.getOrNull()
    }
}
