package com.example.engine

import android.webkit.MimeTypeMap
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

object FormatUtils {
    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "Unknown"
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "0 B/s"
        if (bytesPerSec < 1024L) return "$bytesPerSec B/s"
        val kb = bytesPerSec / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.0f KB/s", kb)
        val mb = kb / 1024.0
        return String.format(Locale.US, "%.2f MB/s", mb)
    }

    fun formatSpeedNumber(bytesPerSec: Long): Pair<String, String> {
        if (bytesPerSec <= 0L) return "0.0" to "MB/s"
        if (bytesPerSec < 1024L) return bytesPerSec.toString() to "B/s"
        val kb = bytesPerSec / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f", kb) to "KB/s"
        val mb = kb / 1024.0
        return String.format(Locale.US, "%.2f", mb) to "MB/s"
    }

    fun formatEta(remainingBytes: Long, speedBytesPerSec: Long): String {
        if (remainingBytes <= 0L || speedBytesPerSec <= 0L) return "--"
        val seconds = remainingBytes / speedBytesPerSec
        return when {
            seconds < 60L -> "${seconds}s"
            seconds < 3600L -> "${seconds / 60L}m ${seconds % 60L}s"
            else -> "${seconds / 3600L}h ${(seconds % 3600L) / 60L}m"
        }
    }

    fun formatHost(url: String): String {
        return runCatching {
            val uri = URI(url)
            (uri.host ?: url).removePrefix("www.")
        }.getOrDefault(url)
    }

    private val directDownloadExtensions = setOf(
        "mkv", "mp4", "webm", "mov", "avi", "m4v", "wmv", "3gp", "flv", "ts", "m2ts",
        "mp3", "m4a", "aac", "flac", "wav", "ogg", "opus",
        "zip", "rar", "7z", "tar", "gz", "bz2", "xz", "iso", "img",
        "apk", "xapk", "apks", "apkm", "pdf", "epub", "cbz", "cbr",
        "bin", "exe", "msi", "dmg", "deb", "rpm",
        "doc", "docx", "xls", "xlsx", "ppt", "pptx", "srt", "ass", "vtt"
    )

    fun isPresignedUrl(url: String): Boolean {
        val rawQuery = url.substringAfter('?', "").substringBefore('#')
        if (rawQuery.isBlank()) return false
        val lower = rawQuery.lowercase(Locale.US)
        return lower.contains("x-amz-signature=") ||
            lower.contains("x-amz-algorithm=") ||
            lower.contains("x-amz-credential=") ||
            lower.contains("x-goog-signature=")
    }

    fun isDirectDownloadUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (!isSafeHttpUrl(trimmed)) return false
        val lower = trimmed.lowercase(Locale.US)
        if (isPresignedUrl(trimmed)) return true
        val decodedQuery = runCatching {
            val rawQ = trimmed.substringAfter('?', "").substringBefore('#')
            URLDecoder.decode(rawQ.replace("+", "%2B"), "UTF-8").lowercase(Locale.US)
        }.getOrDefault(lower.substringAfter('?', ""))
        if (decodedQuery.contains("response-content-disposition=attachment") ||
            lower.contains("response-content-disposition=attachment") ||
            lower.contains("content-disposition=attachment")
        ) {
            return true
        }
        val path = trimmed.substringBefore('?').substringBefore('#')
        val lastSeg = path.substringAfterLast('/', "")
        val ext = lastSeg.substringAfterLast('.', "").lowercase(Locale.US)
        return ext.isNotBlank() && ext != lastSeg.lowercase(Locale.US) && ext in directDownloadExtensions
    }

    fun extractQueryParamRaw(url: String, paramName: String): String? {
        val rawQuery = url.substringAfter('?', "").substringBefore('#')
        if (rawQuery.isBlank()) return null
        for (pair in rawQuery.split('&')) {
            val idx = pair.indexOf('=')
            if (idx <= 0) continue
            val key = pair.substring(0, idx)
            if (key.equals(paramName, ignoreCase = true)) {
                val rawVal = pair.substring(idx + 1)
                return runCatching {
                    URLDecoder.decode(rawVal.replace("+", "%2B"), "UTF-8")
                }.getOrDefault(rawVal)
            }
        }
        return null
    }

    private fun parseContentDispositionFileName(contentDisposition: String?): String? {
        if (contentDisposition.isNullOrBlank()) return null
        val decodedHeader = if (contentDisposition.contains("%3D", ignoreCase = true) ||
            contentDisposition.contains("%22", ignoreCase = true) ||
            contentDisposition.contains("%3B", ignoreCase = true)
        ) {
            runCatching {
                URLDecoder.decode(contentDisposition.replace("+", "%2B"), "UTF-8")
            }.getOrDefault(contentDisposition)
        } else {
            contentDisposition
        }

        val utf8Match = Regex("filename\\*\\s*=\\s*(?:UTF-8|utf-8)''([^;\\r\\n]+)")
            .find(decodedHeader)
        if (utf8Match != null) {
            val raw = utf8Match.groupValues[1].trim().trim('"')
            val decoded = runCatching {
                URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8")
            }.getOrDefault(raw)
            if (decoded.isNotBlank()) return sanitizeFileName(decoded)
        }
        val quotedMatch = Regex("filename\\s*=\\s*\"([^\"]+)\"", RegexOption.IGNORE_CASE)
            .find(decodedHeader)
        if (quotedMatch != null) {
            val raw = quotedMatch.groupValues[1].trim()
            if (raw.isNotBlank()) return sanitizeFileName(raw)
        }
        val unquotedMatch = Regex("filename\\s*=\\s*([^;\\r\\n]+)", RegexOption.IGNORE_CASE)
            .find(decodedHeader)
        if (unquotedMatch != null) {
            val raw = unquotedMatch.groupValues[1].trim().trim('"')
            if (raw.isNotBlank()) return sanitizeFileName(raw)
        }
        return null
    }

    fun extractFileName(
        url: String,
        contentDisposition: String? = null,
        mimeType: String? = null
    ): String {
        parseContentDispositionFileName(contentDisposition)?.let { return it }

        val queryDisposition = extractQueryParamRaw(url, "response-content-disposition")
            ?: extractQueryParamRaw(url, "content-disposition")
        parseContentDispositionFileName(queryDisposition)?.let { return it }

        val lastSegment = runCatching {
            val path = url.substringAfter("://", url).substringAfter('/', "").substringBefore('?').substringBefore('#')
            val seg = path.substringAfterLast('/', "")
            URLDecoder.decode(seg.replace("+", "%2B"), "UTF-8")
        }.getOrDefault("")

        var name = sanitizeFileName(lastSegment)
        if (name.isBlank() || name == "download" || name == "index.html") {
            name = "aerodl_${System.currentTimeMillis()}"
        }

        if (!name.contains('.') && !mimeType.isNullOrBlank()) {
            val cleanMime = mimeType.substringBefore(';').trim()
            val ext = runCatching { MimeTypeMap.getSingleton().getExtensionFromMimeType(cleanMime) }.getOrNull()
            if (!ext.isNullOrBlank()) {
                name = "$name.$ext"
            }
        }
        return name
    }

    fun sanitizeFileName(raw: String): String {
        return raw.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .replace("\u202E", "")
            .trim()
            .trimStart('.')
            .take(160)
    }

    fun deduplicateFileName(desiredName: String, existingNames: Set<String>): String {
        val cleanDesired = sanitizeFileName(desiredName).ifBlank { "aerodl_${System.currentTimeMillis()}" }
        val lowerExisting = existingNames.mapTo(HashSet()) { it.lowercase(Locale.US) }
        if (cleanDesired.lowercase(Locale.US) !in lowerExisting) return cleanDesired

        val dotIdx = cleanDesired.lastIndexOf('.')
        val base = if (dotIdx > 0) cleanDesired.substring(0, dotIdx) else cleanDesired
        val ext = if (dotIdx > 0) cleanDesired.substring(dotIdx) else ""
        var counter = 1
        while (counter < 9999) {
            val candidate = "$base ($counter)$ext"
            if (candidate.lowercase(Locale.US) !in lowerExisting) return candidate
            counter++
        }
        return "${base}_${System.currentTimeMillis()}$ext"
    }

    fun inferMimeType(fileName: String, fallback: String? = null): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        if (ext.isNotBlank()) {
            when (ext) {
                "mkv" -> return "video/x-matroska"
                "mp4", "m4v" -> return "video/mp4"
                "webm" -> return "video/webm"
                "mov" -> return "video/quicktime"
                "avi" -> return "video/x-msvideo"
                "m3u8" -> return "application/vnd.apple.mpegurl"
                "mpd" -> return "application/dash+xml"
                "ts", "m2ts" -> return "video/mp2t"
                "zip" -> return "application/zip"
                "7z" -> return "application/x-7z-compressed"
                "rar" -> return "application/vnd.rar"
                "tar" -> return "application/x-tar"
                "gz" -> return "application/gzip"
                "iso" -> return "application/x-iso9660-image"
                "pdf" -> return "application/pdf"
                "epub" -> return "application/epub+zip"
                "apk", "xapk", "apks", "apkm" -> return "application/vnd.android.package-archive"
                "mp3" -> return "audio/mpeg"
                "m4a" -> return "audio/mp4"
                "flac" -> return "audio/flac"
                "opus" -> return "audio/opus"
                "ogg" -> return "audio/ogg"
                "wav" -> return "audio/wav"
            }
            val fromMap = runCatching { MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) }.getOrNull()
            if (!fromMap.isNullOrBlank()) return fromMap
        }
        val cleanFallback = fallback?.substringBefore(';')?.trim()
        return if (!cleanFallback.isNullOrBlank() && cleanFallback != "text/html") {
            cleanFallback
        } else {
            "application/octet-stream"
        }
    }

    fun normalizeInputToUrl(input: String, searchPrefix: String): String {
        val trimmed = input.trim()
        if (trimmed.isBlank()) return ""
        // Preserve raw presigned S3/R2 or full HTTP(S) URLs completely untouched
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return trimmed
        }
        val looksLikeDomain = !trimmed.contains(' ') &&
            trimmed.contains('.') &&
            trimmed.substringAfterLast('.').length in 2..12
        return if (looksLikeDomain) {
            "https://$trimmed"
        } else {
            searchPrefix + URLEncoder.encode(trimmed, "UTF-8")
        }
    }

    fun isSafeHttpUrl(url: String): Boolean {
        return url.startsWith("http://", ignoreCase = true) ||
            url.startsWith("https://", ignoreCase = true)
    }

    /**
     * Unwraps Chrome-style `intent://...#Intent;...;end` links to an in-app HTTP(S) URL
     * without ever launching an external app. Returns null for non-web schemes.
     */
    fun extractSafeIntentFallbackUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (!trimmed.startsWith("intent://", ignoreCase = true)) return null
        val intentPart = trimmed.substringAfter("#Intent;", "")
        if (intentPart.isNotBlank()) {
            val tokens = intentPart.substringBefore(";end").split(';')
            val fallbackRaw = tokens
                .firstOrNull { it.startsWith("S.browser_fallback_url=", ignoreCase = true) }
                ?.substringAfter('=')
            if (!fallbackRaw.isNullOrBlank()) {
                val decoded = runCatching {
                    URLDecoder.decode(fallbackRaw.replace("+", "%2B"), "UTF-8")
                }.getOrDefault(fallbackRaw)
                if (isSafeHttpUrl(decoded)) return decoded
            }
            val scheme = tokens
                .firstOrNull { it.startsWith("scheme=", ignoreCase = true) }
                ?.substringAfter('=')
                ?.lowercase(Locale.US)
            if (scheme == "https" || scheme == "http") {
                val hostAndPath = trimmed.substringAfter("://").substringBefore("#Intent;")
                if (hostAndPath.isNotBlank()) {
                    val candidate = "$scheme://$hostAndPath"
                    if (isSafeHttpUrl(candidate)) return candidate
                }
            }
        }
        return null
    }

    fun fileExtension(fileName: String): String {
        return fileName.substringAfterLast('.', "").uppercase(Locale.US).take(6)
    }
}
