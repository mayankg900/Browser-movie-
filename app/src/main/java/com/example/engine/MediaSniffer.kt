package com.example.engine

import com.example.data.model.SniffedMedia
import java.net.URI
import java.util.Locale

object MediaSniffer {
    private val videoExtensions = setOf("mp4", "mkv", "webm", "mov", "avi", "flv", "m4v", "wmv", "3gp", "m3u8")
    private val audioExtensions = setOf("mp3", "m4a", "aac", "flac", "wav", "ogg", "opus")
    private val archiveExtensions = setOf("zip", "rar", "7z", "tar", "gz", "iso", "apk", "pdf", "epub")

    private val allExtensions = videoExtensions + audioExtensions + archiveExtensions

    private val ignoredHints = listOf(
        "favicon", "sprite", "analytics", "pixel", "beacon", "doubleclick",
        "googlesyndication", "gstatic.com", "fonts.googleapis", "jquery", "bootstrap"
    )

    fun sniff(
        url: String,
        pageUrl: String,
        cookies: String,
        userAgent: String
    ): SniffedMedia? {
        if (!FormatUtils.isSafeHttpUrl(url)) return null
        val lower = url.lowercase(Locale.US)
        if (ignoredHints.any { lower.contains(it) }) return null
        if (AdShield.shouldBlock(url)) return null

        val path = runCatching { URI(url).path?.lowercase(Locale.US) }.getOrNull()
            ?: lower.substringBefore('?').substringBefore('#')
        val ext = path.substringAfterLast('.', "")
            .substringBefore('?')
            .substringBefore('&')

        val matchedExt = when {
            ext in allExtensions -> ext
            lower.contains(".mp4?") || lower.contains(".mp4&") -> "mp4"
            lower.contains(".mkv?") || lower.contains(".mkv&") -> "mkv"
            lower.contains(".webm?") -> "webm"
            lower.contains(".m3u8?") -> "m3u8"
            lower.contains(".zip?") -> "zip"
            lower.contains(".mp3?") -> "mp3"
            else -> return null
        }

        val mime = when {
            matchedExt == "m3u8" -> "application/vnd.apple.mpegurl"
            matchedExt == "mkv" -> "video/x-matroska"
            matchedExt in videoExtensions -> "video/$matchedExt"
            matchedExt in audioExtensions -> "audio/$matchedExt"
            matchedExt == "pdf" -> "application/pdf"
            matchedExt == "apk" -> "application/vnd.android.package-archive"
            else -> "application/octet-stream"
        }

        val fileName = FormatUtils.extractFileName(url, mimeType = mime).let {
            if (it.contains('.')) it else "$it.$matchedExt"
        }

        return SniffedMedia(
            url = url,
            fileName = fileName,
            mimeType = mime,
            extension = matchedExt.uppercase(Locale.US),
            pageUrl = pageUrl,
            referer = pageUrl,
            cookies = cookies,
            userAgent = userAgent
        )
    }

    fun isDownloadableFileUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        val path = runCatching { URI(lower).path }.getOrNull() ?: lower.substringBefore('?')
        val ext = path.substringAfterLast('.', "")
        return ext in allExtensions
    }
}
