package com.example.engine

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class FilterSubscription(
    val id: String,
    val name: String,
    val url: String
)

data class FilterEngineStats(
    val totalRules: Int = 0,
    val exceptionRules: Int = 0,
    val cosmeticRules: Int = 0,
    val lastUpdatedMs: Long = 0L,
    val isUpdating: Boolean = false,
    val lastError: String = ""
)

object FilterListParser {
    data class ParsedRules(
        val blockedDomains: Set<String>,
        val allowedDomains: Set<String>,
        val blockedSubstrings: Set<String>,
        val cosmeticSelectors: Set<String>
    )

    fun parseLines(lines: Sequence<String>, maxRules: Int = 120_000): ParsedRules {
        val blocked = HashSet<String>(minOf(maxRules, 32_768))
        val allowed = HashSet<String>(1024)
        val substrings = HashSet<String>(1024)
        val cosmetics = HashSet<String>(2048)

        var count = 0
        for (rawLine in lines) {
            if (count >= maxRules) break
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("!") || line.startsWith("[")) continue

            // Cosmetic hiding rule (global): ##.selector
            if (line.startsWith("##")) {
                val selector = line.removePrefix("##").trim()
                if (selector.isNotEmpty() && selector.length <= 80 && !selector.contains(":has") && cosmetics.size < 600) {
                    cosmetics.add(selector)
                }
                continue
            }
            if (line.contains("#@#") || line.contains("##")) continue

            // Hosts-file format: "0.0.0.0 domain.com" or "127.0.0.1 domain.com"
            if (line.startsWith("0.0.0.0 ") || line.startsWith("127.0.0.1 ")) {
                val host = line.substringAfter(' ')
                    .substringBefore('#')
                    .trim()
                    .lowercase(Locale.US)
                    .removePrefix("www.")
                if (isValidDomain(host)) {
                    blocked.add(host)
                    count++
                }
                continue
            }

            // Exception allowlist rule: @@||example.com^
            if (line.startsWith("@@||")) {
                val domain = line.removePrefix("@@||")
                    .substringBefore('^')
                    .substringBefore('/')
                    .substringBefore('$')
                    .trim()
                    .lowercase(Locale.US)
                    .removePrefix("www.")
                if (isValidDomain(domain)) {
                    allowed.add(domain)
                }
                continue
            }

            // Standard uBlock/ABP domain anchor rule: ||ads.example.com^ or ||ads.example.com^$third-party
            if (line.startsWith("||")) {
                val withoutAnchor = line.removePrefix("||")
                val options = withoutAnchor.substringAfter('$', "")
                // Skip document-only or scriptlet modifiers we don't emulate directly
                if (options.contains("redirect=") || options.contains("removeparam=")) continue
                val target = withoutAnchor.substringBefore('$')
                if (target.contains('/') && !target.endsWith("/")) {
                    // Path-anchored rule (e.g. ||example.com/ads/)
                    val cleanSub = target.substringBefore('^').lowercase(Locale.US)
                    if (cleanSub.length in 6..80 && substrings.size < 2500) {
                        substrings.add(cleanSub)
                        count++
                    }
                } else {
                    val domain = target
                        .substringBefore('^')
                        .substringBefore('/')
                        .trim()
                        .lowercase(Locale.US)
                        .removePrefix("www.")
                    if (isValidDomain(domain)) {
                        blocked.add(domain)
                        count++
                    }
                }
            }
        }

        return ParsedRules(
            blockedDomains = blocked,
            allowedDomains = allowed,
            blockedSubstrings = substrings,
            cosmeticSelectors = cosmetics
        )
    }

    private fun isValidDomain(candidate: String): Boolean {
        if (candidate.length < 4 || candidate.length > 253) return false
        if (!candidate.contains('.')) return false
        if (candidate == "localhost" || candidate.contains('*') || candidate.contains(' ')) return false
        return candidate.all { it.isLetterOrDigit() || it == '.' || it == '-' }
    }
}

class FilterListEngine(private val context: Context) {

    val subscriptions: List<FilterSubscription> = listOf(
        FilterSubscription(
            id = "peter_lowe",
            name = "Peter Lowe's Ad & Tracking",
            url = "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=adblockplus&showintro=0&mimetype=plaintext"
        ),
        FilterSubscription(
            id = "easylist",
            name = "EasyList Core",
            url = "https://easylist.to/easylist/easylist.txt"
        ),
        FilterSubscription(
            id = "easyprivacy",
            name = "EasyPrivacy Trackers",
            url = "https://easylist.to/easylist/easyprivacy.txt"
        ),
        FilterSubscription(
            id = "ublock_badware",
            name = "uBlock Badware & Redirects",
            url = "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/badware.txt"
        )
    )

    private val filtersDir: File by lazy {
        File(context.filesDir, "filters").apply { mkdirs() }
    }

    @Volatile
    private var dynamicBlockedDomains: Set<String> = emptySet()

    @Volatile
    private var dynamicAllowedDomains: Set<String> = emptySet()

    @Volatile
    private var dynamicSubstrings: Set<String> = emptySet()

    @Volatile
    private var dynamicCosmeticCss: String = ""

    private val hostVerdictCache = ConcurrentHashMap<String, Boolean>()

    private val _stats = MutableStateFlow(FilterEngineStats())
    val stats: StateFlow<FilterEngineStats> = _stats.asStateFlow()

    suspend fun loadCachedLists() = withContext(Dispatchers.IO) {
        val mergedBlocked = HashSet<String>(32_768)
        val mergedAllowed = HashSet<String>(1024)
        val mergedSubstrings = HashSet<String>(1024)
        val mergedCosmetics = HashSet<String>(600)
        var latestModified = 0L

        subscriptions.forEach { sub ->
            val file = File(filtersDir, "${sub.id}.txt")
            if (file.exists() && file.length() > 0L) {
                latestModified = maxOf(latestModified, file.lastModified())
                runCatching {
                    file.bufferedReader().useLines { lines ->
                        val parsed = FilterListParser.parseLines(lines)
                        mergedBlocked.addAll(parsed.blockedDomains)
                        mergedAllowed.addAll(parsed.allowedDomains)
                        mergedSubstrings.addAll(parsed.blockedSubstrings)
                        mergedCosmetics.addAll(parsed.cosmeticSelectors)
                    }
                }
            }
        }

        applyRules(mergedBlocked, mergedAllowed, mergedSubstrings, mergedCosmetics, latestModified)
    }

    suspend fun updateAllLists(): Boolean = withContext(Dispatchers.IO) {
        _stats.value = _stats.value.copy(isUpdating = true, lastError = "")
        var successCount = 0
        val errors = mutableListOf<String>()

        subscriptions.forEach { sub ->
            runCatching {
                val request = Request.Builder()
                    .url(sub.url)
                    .header("User-Agent", NetworkClientProvider.DEFAULT_MOBILE_UA)
                    .build()
                NetworkClientProvider.downloadClient.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                    val body = resp.body ?: throw IllegalStateException("Empty body")
                    val tempFile = File(filtersDir, "${sub.id}.tmp")
                    val targetFile = File(filtersDir, "${sub.id}.txt")
                    tempFile.outputStream().use { out ->
                        body.byteStream().copyTo(out)
                    }
                    if (tempFile.length() > 500L) {
                        tempFile.renameTo(targetFile)
                        successCount++
                    } else {
                        tempFile.delete()
                    }
                }
            }.onFailure {
                errors.add(sub.name)
            }
        }

        loadCachedLists()
        _stats.value = _stats.value.copy(
            isUpdating = false,
            lastError = if (successCount == 0 && errors.isNotEmpty()) {
                "Failed to update filter lists (check connection)"
            } else {
                ""
            }
        )
        return@withContext successCount > 0
    }

    private fun applyRules(
        blocked: Set<String>,
        allowed: Set<String>,
        substrings: Set<String>,
        cosmetics: Set<String>,
        lastUpdatedMs: Long
    ) {
        dynamicBlockedDomains = blocked
        dynamicAllowedDomains = allowed
        dynamicSubstrings = substrings
        dynamicCosmeticCss = if (cosmetics.isNotEmpty()) {
            cosmetics.take(350).joinToString(",") + " { display: none !important; visibility: hidden !important; pointer-events: none !important; }"
        } else {
            ""
        }
        hostVerdictCache.clear()
        _stats.value = _stats.value.copy(
            totalRules = blocked.size + substrings.size,
            exceptionRules = allowed.size,
            cosmeticRules = cosmetics.size,
            lastUpdatedMs = lastUpdatedMs
        )
    }

    fun isBlockedByDynamicRules(url: String, host: String): Boolean {
        if (dynamicBlockedDomains.isEmpty() && dynamicSubstrings.isEmpty()) return false
        if (isHostMatching(host, dynamicAllowedDomains)) return false

        val cached = hostVerdictCache[host]
        if (cached == true) return true

        if (isHostMatching(host, dynamicBlockedDomains)) {
            if (hostVerdictCache.size < 4000) hostVerdictCache[host] = true
            return true
        }

        if (dynamicSubstrings.isNotEmpty()) {
            val lowerUrl = url.lowercase(Locale.US)
            for (sub in dynamicSubstrings) {
                if (lowerUrl.contains(sub)) return true
            }
        }

        if (hostVerdictCache.size < 4000) hostVerdictCache[host] = false
        return false
    }

    fun cosmeticCssInjectionScript(): String {
        val css = dynamicCosmeticCss
        if (css.isBlank()) return ""
        val escaped = css.replace("\\", "\\\\").replace("'", "\\'")
        return """
            (function(){
              if(document.getElementById('__aero_easylist_css')) return;
              var s=document.createElement('style');
              s.id='__aero_easylist_css';
              s.textContent='$escaped';
              (document.head||document.documentElement).appendChild(s);
            })();
        """.trimIndent()
    }

    private fun isHostMatching(host: String, domainSet: Set<String>): Boolean {
        if (host.isBlank() || domainSet.isEmpty()) return false
        if (domainSet.contains(host)) return true
        var dotIdx = host.indexOf('.')
        while (dotIdx != -1) {
            val parent = host.substring(dotIdx + 1)
            if (domainSet.contains(parent)) return true
            dotIdx = host.indexOf('.', dotIdx + 1)
        }
        return false
    }
}
