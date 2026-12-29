package com.example.engine

import com.example.data.model.SniffedMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.net.URI
import java.util.Locale

/**
 * Unified Media Sniffer & Non-DRM Stream Extractor for AeroDL.
 * Combines live WebView request sniffing with recursive HTML/iframe extraction
 * patterns (HLS .m3u8, DASH .mpd, MP4, WebM, MKV, M4V, MOV) passing exact headers.
 * Uses AeroDL's own [AdShield] for ad/tracker filtering.
 */
object MediaSniffer {
    private val videoExtensions = setOf("mp4", "mkv", "webm", "mov", "avi", "flv", "m4v", "wmv", "3gp", "m3u8", "mpd")
    private val audioExtensions = setOf("mp3", "m4a", "aac", "flac", "wav", "ogg", "opus")
    private val archiveExtensions = setOf("zip", "rar", "7z", "tar", "gz", "iso", "apk", "pdf", "epub")

    private val allExtensions = videoExtensions + audioExtensions + archiveExtensions

    private val ignoredHints = listOf(
        "favicon", "sprite", "analytics", "pixel", "beacon", "doubleclick",
        "googlesyndication", "gstatic.com", "fonts.googleapis", "jquery", "bootstrap",
        "vast.xml", "vpaid", "preview_ad", "trailer_ad", "/ads/"
    )

    private val DIRECT_STREAM_EXT_REGEX = Regex(
        """\.(m3u8|mpd|mp4|webm|m4v|mov|mkv)(\?|#|$)""",
        RegexOption.IGNORE_CASE
    )
    private val QUOTED_MEDIA_REGEX = Regex(
        """["'](https?:\\?/\\?/[^"'\s<>\\]+?\.(?:m3u8|mpd|mp4|webm)(?:[^"'\s<>\\]*))["']""",
        RegexOption.IGNORE_CASE
    )
    private val RELATIVE_MEDIA_REGEX = Regex(
        """(?:src|file|url|source)\s*[:=]\s*["']((?:/|\./)[^"'\s<>]+?\.(?:m3u8|mpd|mp4|webm)(?:[^"'\s<>]*))["']""",
        RegexOption.IGNORE_CASE
    )
    private val IFRAME_SRC_REGEX = Regex(
        """<iframe[^>]+src\s*=\s*["']([^"']+)["']""",
        RegexOption.IGNORE_CASE
    )
    private val TITLE_REGEX = Regex(
        """<title[^>]*>(.*?)</title>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    fun extractOrigin(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val scheme = uri.scheme ?: return null
        val host = uri.host ?: return null
        return if (uri.port > 0) "$scheme://$host:${uri.port}" else "$scheme://$host"
    }

    fun isDirectStreamUrl(url: String?, contentType: String? = null): Boolean {
        if (url.isNullOrBlank()) return false
        val lower = url.lowercase(Locale.US)
        if (ignoredHints.any { lower.contains(it) }) return false
        if (AdShield.shouldBlock(url)) return false
        if (DIRECT_STREAM_EXT_REGEX.containsMatchIn(lower)) return true
        val ct = contentType?.lowercase(Locale.US).orEmpty()
        return ct.contains("application/vnd.apple.mpegurl") ||
            ct.contains("application/x-mpegurl") ||
            ct.contains("application/dash+xml") ||
            ct.startsWith("video/")
    }

    fun sniff(
        url: String,
        pageUrl: String,
        cookies: String,
        userAgent: String,
        origin: String = ""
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
            lower.contains(".webm?") || lower.contains(".webm&") -> "webm"
            lower.contains(".m3u8?") || lower.contains(".m3u8&") -> "m3u8"
            lower.contains(".mpd?") || lower.contains(".mpd&") -> "mpd"
            lower.contains(".zip?") -> "zip"
            lower.contains(".mp3?") -> "mp3"
            else -> return null
        }

        val mime = when {
            matchedExt == "m3u8" -> "application/vnd.apple.mpegurl"
            matchedExt == "mpd" -> "application/dash+xml"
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

        val resolvedOrigin = origin.ifBlank { extractOrigin(pageUrl).orEmpty() }

        return SniffedMedia(
            url = url,
            fileName = fileName,
            mimeType = mime,
            extension = matchedExt.uppercase(Locale.US),
            pageUrl = pageUrl,
            referer = pageUrl,
            origin = resolvedOrigin,
            cookies = cookies,
            userAgent = userAgent
        )
    }

    /**
     * Scans a non-DRM webpage and up to [maxDepth] nested player iframes for playable
     * HLS (.m3u8), DASH (.mpd), MP4, or WebM URLs while inheriting Referer, Origin, Cookie, and UA.
     */
    suspend fun extractFromPage(
        pageUrl: String,
        maxDepth: Int = 2,
        cookies: String = "",
        userAgent: String = NetworkClientProvider.DEFAULT_MOBILE_UA
    ): SniffedMedia? = withContext(Dispatchers.IO) {
        val clean = pageUrl.trim()
        if (!FormatUtils.isSafeHttpUrl(clean)) return@withContext null
        if (isDirectStreamUrl(clean)) {
            val origin = extractOrigin(clean).orEmpty()
            return@withContext sniff(
                url = clean,
                pageUrl = origin.ifBlank { clean },
                cookies = cookies,
                userAgent = userAgent,
                origin = origin
            )
        }
        val visited = HashSet<String>()
        scanPageRecursive(
            url = clean,
            referer = extractOrigin(clean)?.let { "$it/" }.orEmpty(),
            cookies = cookies,
            userAgent = userAgent,
            depth = maxDepth,
            visited = visited
        )
    }

    internal fun extractMediaUrlsFromHtml(html: String, baseUrl: String): List<String> {
        val normalizedHtml = html
            .replace("\\/", "/")
            .replace("\\u002F", "/")
            .replace("\\u002f", "/")
        val mediaCandidates = ArrayList<String>()
        QUOTED_MEDIA_REGEX.findAll(normalizedHtml).forEach { match ->
            val raw = match.groupValues[1].replace("&amp;", "&")
            if (FormatUtils.isSafeHttpUrl(raw) && !AdShield.shouldBlock(raw) &&
                ignoredHints.none { raw.lowercase(Locale.US).contains(it) }
            ) {
                mediaCandidates.add(raw)
            }
        }
        RELATIVE_MEDIA_REGEX.findAll(normalizedHtml).forEach { match ->
            val resolved = resolveRelative(baseUrl, match.groupValues[1].replace("&amp;", "&"))
            if (resolved != null && FormatUtils.isSafeHttpUrl(resolved) && !AdShield.shouldBlock(resolved) &&
                ignoredHints.none { resolved.lowercase(Locale.US).contains(it) }
            ) {
                mediaCandidates.add(resolved)
            }
        }
        return mediaCandidates.distinct().sortedBy { scoreCandidate(it) }
    }

    internal fun extractIframeUrlsFromHtml(html: String, baseUrl: String): List<String> {
        return IFRAME_SRC_REGEX.findAll(html)
            .mapNotNull { resolveRelative(baseUrl, it.groupValues[1].replace("&amp;", "&")) }
            .filter { FormatUtils.isSafeHttpUrl(it) }
            .filterNot { AdShield.shouldBlock(it) }
            .distinct()
            .take(3)
            .toList()
    }

    private fun scanPageRecursive(
        url: String,
        referer: String,
        cookies: String,
        userAgent: String,
        depth: Int,
        visited: MutableSet<String>
    ): SniffedMedia? {
        if (depth < 0 || !visited.add(url) || visited.size > 6) return null
        if (AdShield.shouldBlock(url)) return null

        val response = runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .apply {
                    if (referer.isNotBlank()) header("Referer", referer)
                    extractOrigin(referer)?.let { header("Origin", it) }
                    if (cookies.isNotBlank()) header("Cookie", cookies)
                }
                .build()
            NetworkClientProvider.probeClient.newCall(req).execute()
        }.getOrNull() ?: return null

        response.use { resp ->
            val finalUrl = resp.request.url.toString()
            val contentType = resp.header("Content-Type").orEmpty()
            if (isDirectStreamUrl(finalUrl, contentType)) {
                return sniff(
                    url = finalUrl,
                    pageUrl = referer.ifBlank { finalUrl },
                    cookies = cookies,
                    userAgent = userAgent,
                    origin = extractOrigin(referer).orEmpty()
                )
            }
            if (!resp.isSuccessful) return null
            val bodyBytes = resp.body?.source()?.let { src ->
                src.request(650_000L)
                src.buffer.readUtf8(minOf(src.buffer.size, 650_000L))
            } ?: return null

            val title = TITLE_REGEX.find(bodyBytes)?.groupValues?.getOrNull(1)
                ?.replace(Regex("\\s+"), " ")
                ?.replace("&amp;", "&")
                ?.trim()
                ?.take(80)
                ?.takeIf { it.isNotBlank() }

            val best = extractMediaUrlsFromHtml(bodyBytes, finalUrl).firstOrNull()
            if (best != null) {
                val baseSniffed = sniff(
                    url = best,
                    pageUrl = finalUrl,
                    cookies = cookies,
                    userAgent = userAgent,
                    origin = extractOrigin(finalUrl).orEmpty()
                )
                return if (baseSniffed != null && title != null) {
                    val ext = baseSniffed.extension.lowercase(Locale.US)
                    baseSniffed.copy(fileName = "${FormatUtils.sanitizeFileName(title)}.$ext")
                } else {
                    baseSniffed
                }
            }

            if (depth > 0) {
                for (iframeUrl in extractIframeUrlsFromHtml(bodyBytes, finalUrl)) {
                    val found = scanPageRecursive(
                        url = iframeUrl,
                        referer = finalUrl,
                        cookies = cookies,
                        userAgent = userAgent,
                        depth = depth - 1,
                        visited = visited
                    )
                    if (found != null) return found
                }
            }
        }
        return null
    }

    private fun scoreCandidate(url: String): Int {
        val lower = url.lowercase(Locale.US)
        return when {
            lower.contains(".m3u8") && lower.contains("master") -> 0
            lower.contains(".m3u8") -> 1
            lower.contains(".mp4") -> 2
            lower.contains(".mpd") -> 3
            else -> 4
        }
    }

    fun resolveRelative(baseUrl: String, ref: String): String? {
        val clean = ref.trim()
        if (clean.isEmpty() || clean.startsWith("javascript:", true) || clean.startsWith("data:", true)) return null
        if (clean.startsWith("http://", true) || clean.startsWith("https://", true)) return clean
        if (clean.startsWith("//")) return "https:$clean"
        return runCatching { URI(baseUrl).resolve(clean).toString() }.getOrNull()
    }

    fun isDownloadableFileUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        val path = runCatching { URI(lower).path }.getOrNull() ?: lower.substringBefore('?')
        val ext = path.substringAfterLast('.', "")
        return ext in allExtensions
    }
}
