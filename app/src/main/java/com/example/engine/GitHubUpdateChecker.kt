package com.example.engine

import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

sealed class UpdateCheckResult {
    data object Idle : UpdateCheckResult()
    data object Checking : UpdateCheckResult()
    data class UpToDate(val currentVersion: String) : UpdateCheckResult()
    data class UpdateAvailable(
        val currentVersion: String,
        val latestVersion: String,
        val releaseTitle: String,
        val releaseNotes: String,
        val htmlUrl: String,
        val apkDownloadUrl: String?,
        val apkFileName: String?,
        val apkSizeBytes: Long
    ) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

object GitHubUpdateChecker {

    fun normalizeRepoSlug(raw: String): String {
        val trimmed = raw.trim()
            .removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .removePrefix("github.com/")
            .trim('/')
            .removeSuffix(".git")
        val parts = trimmed.split('/')
        return if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
            "${parts[0]}/${parts[1]}"
        } else {
            ""
        }
    }

    suspend fun checkLatestRelease(rawRepo: String): UpdateCheckResult = withContext(Dispatchers.IO) {
        val slug = normalizeRepoSlug(rawRepo)
        if (slug.isBlank()) {
            return@withContext UpdateCheckResult.Error("Enter a valid GitHub repo (e.g. owner/AeroDL)")
        }

        val currentVersion = BuildConfig.VERSION_NAME
        val apiUrl = "https://api.github.com/repos/$slug/releases/latest"

        return@withContext try {
            val request = Request.Builder()
                .url(apiUrl)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "AeroDL/$currentVersion")
                .build()

            NetworkClientProvider.probeClient.newCall(request).execute().use { response ->
                when (response.code) {
                    404 -> return@withContext UpdateCheckResult.Error("No published GitHub releases found yet")
                    403 -> return@withContext UpdateCheckResult.Error("GitHub API rate limit reached — try later")
                }
                if (!response.isSuccessful) {
                    return@withContext UpdateCheckResult.Error("GitHub returned HTTP ${response.code}")
                }

                val jsonText = response.body?.string().orEmpty()
                val obj = JSONObject(jsonText)
                val latestTag = obj.optString("tag_name", "").trim()
                val title = obj.optString("name", latestTag).ifBlank { latestTag }
                val notes = obj.optString("body", "").take(600)
                val htmlUrl = obj.optString("html_url", "https://github.com/$slug/releases")

                var apkUrl: String? = null
                var apkName: String? = null
                var apkSize = -1L

                val assets = obj.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name", "")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = asset.optString("browser_download_url", "").takeIf { it.isNotBlank() }
                            apkName = name
                            apkSize = asset.optLong("size", -1L)
                            // Prefer release APK over debug APK if both exist
                            if (name.contains("release", ignoreCase = true)) break
                        }
                    }
                }

                if (latestTag.isNotBlank() && isNewerVersion(latestTag, currentVersion)) {
                    UpdateCheckResult.UpdateAvailable(
                        currentVersion = currentVersion,
                        latestVersion = latestTag,
                        releaseTitle = title,
                        releaseNotes = notes,
                        htmlUrl = htmlUrl,
                        apkDownloadUrl = apkUrl,
                        apkFileName = apkName,
                        apkSizeBytes = apkSize
                    )
                } else {
                    UpdateCheckResult.UpToDate(currentVersion)
                }
            }
        } catch (e: Exception) {
            UpdateCheckResult.Error(e.message?.take(120) ?: "Unable to reach GitHub")
        }
    }

    /**
     * Semantic version compare handling prefixes like "v1.2.0" vs "1.0"
     */
    fun isNewerVersion(latestRaw: String, currentRaw: String): Boolean {
        val latest = parseVersionNumbers(latestRaw)
        val current = parseVersionNumbers(currentRaw)
        val maxLen = maxOf(latest.size, current.size)
        for (i in 0 until maxLen) {
            val l = latest.getOrElse(i) { 0 }
            val c = current.getOrElse(i) { 0 }
            if (l > c) return true
            if (l < c) return false
        }
        return false
    }

    private fun parseVersionNumbers(raw: String): List<Int> {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
        return cleaned.split('.').mapNotNull { it.trim().toIntOrNull() }
    }
}
