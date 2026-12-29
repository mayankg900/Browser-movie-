package com.example.cinema

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class VideoMediaMeta(
    val thumbnail: Bitmap? = null,
    val resolutionLabel: String = "",
    val durationMs: Long = 0L
)

/**
 * Memory-bounded LRU thumbnail & metadata cache backed by MediaMetadataRetriever on Dispatchers.IO.
 */
object VideoThumbnailCache {
    private val maxCacheKb = ((Runtime.getRuntime().maxMemory() / 1024L) / 16L).toInt().coerceIn(4 * 1024, 24 * 1024)

    private val bitmapCache = object : LruCache<String, Bitmap>(maxCacheKb) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.byteCount / 1024).coerceAtLeast(1)
    }

    private val metaCache = LruCache<String, Pair<String, Long>>(120)

    fun peekThumbnail(key: String): Bitmap? = bitmapCache.get(key)
    fun peekResolution(key: String): String = metaCache.get(key)?.first.orEmpty()

    suspend fun load(
        context: Context,
        uriOrPath: String,
        frameTimeMs: Long = 2_000L
    ): VideoMediaMeta = withContext(Dispatchers.IO) {
        if (uriOrPath.isBlank()) return@withContext VideoMediaMeta()
        val isRemote = uriOrPath.startsWith("http://", true) || uriOrPath.startsWith("https://", true)
        if (isRemote) return@withContext VideoMediaMeta()

        val cachedBmp = bitmapCache.get(uriOrPath)
        val cachedMeta = metaCache.get(uriOrPath)
        if (cachedBmp != null && !cachedBmp.isRecycled && cachedMeta != null) {
            return@withContext VideoMediaMeta(cachedBmp, cachedMeta.first, cachedMeta.second)
        }

        val retriever = MediaMetadataRetriever()
        try {
            if (uriOrPath.startsWith("content://", true) || uriOrPath.startsWith("file://", true)) {
                retriever.setDataSource(context.applicationContext, Uri.parse(uriOrPath))
            } else {
                val f = File(uriOrPath)
                if (!f.exists() || f.length() < 4_096L) return@withContext VideoMediaMeta()
                retriever.setDataSource(f.absolutePath)
            }

            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val resLabel = formatQualityPill(width, height)
            metaCache.put(uriOrPath, resLabel to durMs)

            val safeTimeUs = when {
                frameTimeMs > 500L && (durMs <= 0L || frameTimeMs < durMs) -> frameTimeMs * 1000L
                durMs > 3_000L -> (durMs / 5L) * 1000L
                else -> 0L
            }
            val rawFrame = retriever.getFrameAtTime(safeTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.frameAtTime

            val finalBmp = if (rawFrame != null && (rawFrame.width > 320 || rawFrame.height > 200)) {
                val scale = minOf(320f / rawFrame.width, 200f / rawFrame.height).coerceAtMost(1f)
                val scaled = Bitmap.createScaledBitmap(
                    rawFrame,
                    (rawFrame.width * scale).toInt().coerceAtLeast(1),
                    (rawFrame.height * scale).toInt().coerceAtLeast(1),
                    true
                )
                if (scaled !== rawFrame) rawFrame.recycle()
                scaled
            } else {
                rawFrame
            }

            if (finalBmp != null) {
                bitmapCache.put(uriOrPath, finalBmp)
            }
            VideoMediaMeta(finalBmp, resLabel, durMs)
        } catch (_: Throwable) {
            VideoMediaMeta()
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun formatQualityPill(width: Int, height: Int): String {
        val shortSide = minOf(width, height)
        val longSide = maxOf(width, height)
        return when {
            longSide >= 3800 || shortSide >= 2100 -> "4K"
            longSide >= 2500 || shortSide >= 1400 -> "1440p"
            longSide >= 1800 || shortSide >= 1000 -> "1080p"
            longSide >= 1200 || shortSide >= 700 -> "720p"
            shortSide >= 460 -> "480p"
            shortSide > 0 -> "${shortSide}p"
            else -> ""
        }
    }
}
