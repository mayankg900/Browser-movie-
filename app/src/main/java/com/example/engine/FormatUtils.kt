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

    fun extractFileName(
        url: String,
        contentDisposition: String? = null,
        mimeType: String? = null
    ): String {
        if (!contentDisposition.isNullOrBlank()) {
            val utf8Match = Regex("filename\\*\\s*=\\s*UTF-8''([^;\\r\\n]+)", RegexOption.IGNORE_CASE)
                .find(contentDisposition)
            if (utf8Match != null) {
                val decoded = runCatching {
                    URLDecoder.decode(utf8Match.groupValues[1].trim().trim('"'), "UTF-8")
                }.getOrNull()
                if (!decoded.isNullOrBlank()) return sanitizeFileName(decoded)
            }
            val normalMatch = Regex("filename\\s*=\\s*\"?([^\";\\r\\n]+)\"?", RegexOption.IGNORE_CASE)
                .find(contentDisposition)
            if (normalMatch != null) {
                val raw = normalMatch.groupValues[1].trim().trim('"')
                if (raw.isNotBlank()) return sanitizeFileName(raw)
            }
        }

        val lastSegment = runCatching {
            val path = URI(url).path.orEmpty()
            val seg = path.substringAfterLast('/', "")
            URLDecoder.decode(seg, "UTF-8")
        }.getOrDefault("")

        var name = sanitizeFileName(lastSegment)
        if (name.isBlank() || name == "download" || name == "index.html") {
            name = "aerodl_${System.currentTimeMillis()}"
        }

        if (!name.contains('.') && !mimeType.isNullOrBlank()) {
            val cleanMime = mimeType.substringBefore(';').trim()
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(cleanMime)
            if (!ext.isNullOrBlank()) {
                name = "$name.$ext"
            }
        }
        return name
    }

    fun sanitizeFileName(raw: String): String {
        return raw.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .trim()
            .trimStart('.')
            .take(160)
    }

    fun inferMimeType(fileName: String, fallback: String? = null): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        if (ext.isNotBlank()) {
            val fromMap = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            if (!fromMap.isNullOrBlank()) return fromMap
            when (ext) {
                "mkv" -> return "video/x-matroska"
                "m3u8" -> return "application/vnd.apple.mpegurl"
                "ts" -> return "video/mp2t"
                "7z" -> return "application/x-7z-compressed"
                "rar" -> return "application/vnd.rar"
                "apk" -> return "application/vnd.android.package-archive"
                "flac" -> return "audio/flac"
            }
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

    fun fileExtension(fileName: String): String {
        return fileName.substringAfterLast('.', "").uppercase(Locale.US).take(6)
    }
}
