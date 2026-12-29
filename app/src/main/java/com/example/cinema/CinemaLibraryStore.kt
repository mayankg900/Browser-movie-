package com.example.cinema

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * Local persistence for Aero Cinema watch history, resume timestamps, user preferences,
 * and zero-permission discovery of AeroDL-downloaded videos.
 */
object CinemaLibraryStore {
    private const val PREFS = "aerodl_cinema_library"
    private const val KEY_HISTORY = "watch_history_json"
    private const val KEY_SPEED = "pref_speed"
    private const val KEY_ASPECT = "pref_aspect"
    private const val KEY_SUB_SCALE = "pref_sub_scale"
    private const val KEY_SUB_BG = "pref_sub_bg"
    private const val MAX_HISTORY = 30

    private val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "webm", "mov", "m4v", "ts", "3gp", "avi", "m2ts")

    private val _historyFlow = MutableStateFlow<List<CinemaVideoItem>>(emptyList())
    val historyFlow: StateFlow<List<CinemaVideoItem>> = _historyFlow.asStateFlow()

    fun loadHistory(context: Context): List<CinemaVideoItem> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_HISTORY, null).orEmpty()
        val parsed = parseHistoryJson(raw)
        _historyFlow.value = parsed
        return parsed
    }

    fun saveWatchProgress(context: Context, item: CinemaVideoItem): List<CinemaVideoItem> {
        if (item.uri.isBlank()) return loadHistory(context)
        val current = loadHistory(context).toMutableList()
        current.removeAll { it.uri == item.uri }
        val updated = item.copy(lastPlayedMs = System.currentTimeMillis())
        current.add(0, updated)
        val trimmed = current.take(MAX_HISTORY)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_HISTORY, serializeHistoryJson(trimmed))
            .apply()
        _historyFlow.value = trimmed
        return trimmed
    }

    fun getSavedPosition(context: Context, uri: String): Long {
        val match = loadHistory(context).firstOrNull { it.uri == uri } ?: return 0L
        // If user finished >95% of video, restart from beginning cleanly
        if (match.durationMs > 5_000L && match.positionMs >= (match.durationMs * 0.95).toLong()) {
            return 0L
        }
        return match.positionMs.coerceAtLeast(0L)
    }

    fun removeFromHistory(context: Context, uri: String): List<CinemaVideoItem> {
        val filtered = loadHistory(context).filterNot { it.uri == uri }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_HISTORY, serializeHistoryJson(filtered))
            .apply()
        _historyFlow.value = filtered
        return filtered
    }

    fun loadPreferredAspect(context: Context): CinemaAspectMode {
        val name = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ASPECT, null)
        return CinemaAspectMode.entries.firstOrNull { it.name == name } ?: CinemaAspectMode.FIT
    }

    fun savePreferredAspect(context: Context, mode: CinemaAspectMode) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_ASPECT, mode.name)
            .apply()
    }

    fun loadSubtitleScale(context: Context): Float =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getFloat(KEY_SUB_SCALE, 1.0f).coerceIn(0.75f, 1.75f)

    fun saveSubtitleScale(context: Context, scale: Float) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putFloat(KEY_SUB_SCALE, scale.coerceIn(0.75f, 1.75f))
            .apply()
    }

    fun loadSubtitleBgOpacity(context: Context): Float =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getFloat(KEY_SUB_BG, 0.62f).coerceIn(0f, 0.95f)

    fun saveSubtitleBgOpacity(context: Context, opacity: Float) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putFloat(KEY_SUB_BG, opacity.coerceIn(0f, 0.95f))
            .apply()
    }

    fun loadPreferredSpeed(context: Context): Float =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getFloat(KEY_SPEED, 1.0f).coerceIn(0.25f, 4.0f)

    fun savePreferredSpeed(context: Context, speed: Float) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putFloat(KEY_SPEED, speed.coerceIn(0.25f, 4.0f))
            .apply()
    }

    internal fun serializeHistoryJson(items: List<CinemaVideoItem>): String {
        val arr = JSONArray()
        for (item in items) {
            // Note: raw Cookie headers are intentionally NOT persisted to disk prefs.
            arr.put(
                JSONObject()
                    .put("uri", item.uri)
                    .put("title", item.title)
                    .put("durationMs", item.durationMs)
                    .put("positionMs", item.positionMs)
                    .put("sizeBytes", item.sizeBytes)
                    .put("resolutionLabel", item.resolutionLabel)
                    .put("sourceTag", item.sourceTag)
                    .put("lastPlayedMs", item.lastPlayedMs)
                    .put("refererUrl", item.refererUrl.orEmpty())
                    .put("originUrl", item.originUrl.orEmpty())
                    .put("userAgent", item.userAgent.orEmpty())
            )
        }
        return arr.toString()
    }

    internal fun parseHistoryJson(raw: String): List<CinemaVideoItem> {
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<CinemaVideoItem>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val uri = obj.optString("uri").trim()
                if (uri.isEmpty()) continue
                list.add(
                    CinemaVideoItem(
                        uri = uri,
                        title = obj.optString("title").ifBlank { "Video" },
                        durationMs = obj.optLong("durationMs", 0L),
                        positionMs = obj.optLong("positionMs", 0L),
                        sizeBytes = obj.optLong("sizeBytes", 0L),
                        resolutionLabel = obj.optString("resolutionLabel"),
                        sourceTag = obj.optString("sourceTag").ifBlank { "Local" },
                        lastPlayedMs = obj.optLong("lastPlayedMs", 0L),
                        refererUrl = obj.optString("refererUrl").takeIf { it.isNotBlank() },
                        originUrl = obj.optString("originUrl").takeIf { it.isNotBlank() },
                        userAgent = obj.optString("userAgent").takeIf { it.isNotBlank() }
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun resolveRawFileName(context: Context, uri: Uri, fallback: String = "video.mp4"): String {
        if (uri.scheme == "content") {
            try {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val name = c.getString(0)?.trim().orEmpty()
                        if (name.isNotEmpty()) return name
                    }
                }
            } catch (_: Exception) {}
        }
        val segment = uri.lastPathSegment?.substringAfterLast('/')?.trim().orEmpty()
        return segment.ifBlank { fallback }
    }

    fun resolveDisplayName(context: Context, uri: Uri, fallback: String = "Cinema Video"): String {
        val raw = resolveRawFileName(context, uri, "")
        val stripped = raw.substringBeforeLast('.').trim()
        return stripped.ifBlank { raw.ifBlank { fallback } }
    }

    fun isPlayableVideoFileName(fileName: String, mimeType: String = ""): Boolean {
        val lowerMime = mimeType.lowercase(Locale.ROOT)
        if (lowerMime.startsWith("video/") ||
            lowerMime.contains("mpegurl") ||
            lowerMime.contains("dash+xml")
        ) {
            return true
        }
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in VIDEO_EXTENSIONS || ext == "m3u8" || ext == "mpd"
    }

    /**
     * Zero-permission scan of videos downloaded by AeroDL:
     * 1. App-scoped external & internal download folders.
     * 2. App-owned MediaStore entries in `Downloads/AeroDL` & `MediaStore.Video` (Android 10+).
     */
    fun scanAppDownloadedVideos(context: Context): List<CinemaVideoItem> {
        val found = LinkedHashMap<String, CinemaVideoItem>()
        val historyByUri = loadHistory(context).associateBy { it.uri }

        // 1. App-private download directories
        val appDirs = listOfNotNull(
            context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
            File(context.filesDir, "downloads")
        )
        for (dir in appDirs) {
            try {
                dir.listFiles()?.forEach { f ->
                    if (f.isFile && f.extension.lowercase(Locale.ROOT) in VIDEO_EXTENSIONS && f.length() > 4_096L) {
                        val itemUri = Uri.fromFile(f).toString()
                        val prev = historyByUri[itemUri]
                        found[itemUri] = CinemaVideoItem(
                            uri = itemUri,
                            title = f.nameWithoutExtension,
                            durationMs = prev?.durationMs ?: 0L,
                            positionMs = prev?.positionMs ?: 0L,
                            sizeBytes = f.length(),
                            resolutionLabel = prev?.resolutionLabel.orEmpty(),
                            sourceTag = "AeroDL",
                            lastPlayedMs = maxOf(prev?.lastPlayedMs ?: 0L, f.lastModified())
                        )
                    }
                }
            } catch (_: Exception) {}
        }

        // 2. App-owned MediaStore Downloads/AeroDL entries (Android 10+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
                val proj = arrayOf(
                    MediaStore.Downloads._ID,
                    MediaStore.Downloads.DISPLAY_NAME,
                    MediaStore.Downloads.MIME_TYPE,
                    MediaStore.Downloads.SIZE,
                    MediaStore.Downloads.DATE_MODIFIED
                )
                val sel = "${MediaStore.Downloads.RELATIVE_PATH} LIKE ?"
                val args = arrayOf("%AeroDL%")
                context.contentResolver.query(
                    collection,
                    proj,
                    sel,
                    args,
                    "${MediaStore.Downloads.DATE_MODIFIED} DESC"
                )?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        val name = c.getString(1).orEmpty()
                        val mime = c.getString(2).orEmpty().lowercase(Locale.ROOT)
                        val size = c.getLong(3)
                        val modifiedMs = c.getLong(4) * 1000L
                        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                        if (mime.startsWith("video/") || ext in VIDEO_EXTENSIONS) {
                            val itemUri = ContentUris.withAppendedId(collection, id).toString()
                            if (!found.containsKey(itemUri)) {
                                val prev = historyByUri[itemUri]
                                found[itemUri] = CinemaVideoItem(
                                    uri = itemUri,
                                    title = name.substringBeforeLast('.').ifBlank { name },
                                    durationMs = prev?.durationMs ?: 0L,
                                    positionMs = prev?.positionMs ?: 0L,
                                    sizeBytes = size,
                                    resolutionLabel = prev?.resolutionLabel.orEmpty(),
                                    sourceTag = "Download",
                                    lastPlayedMs = maxOf(prev?.lastPlayedMs ?: 0L, modifiedMs)
                                )
                            }
                        }
                    }
                }
            } catch (_: Exception) {}

            // 2b. App-owned MediaStore.Video entries
            try {
                val vidCollection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                val vProj = arrayOf(
                    MediaStore.Video.Media._ID,
                    MediaStore.Video.Media.DISPLAY_NAME,
                    MediaStore.Video.Media.DURATION,
                    MediaStore.Video.Media.SIZE,
                    MediaStore.Video.Media.HEIGHT,
                    MediaStore.Video.Media.DATE_MODIFIED
                )
                val vSel = "${MediaStore.Video.Media.OWNER_PACKAGE_NAME} = ?"
                val vArgs = arrayOf(context.packageName)
                context.contentResolver.query(
                    vidCollection,
                    vProj,
                    vSel,
                    vArgs,
                    "${MediaStore.Video.Media.DATE_MODIFIED} DESC"
                )?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        val name = c.getString(1).orEmpty()
                        val dur = c.getLong(2)
                        val size = c.getLong(3)
                        val height = c.getInt(4)
                        val modifiedMs = c.getLong(5) * 1000L
                        val itemUri = ContentUris.withAppendedId(vidCollection, id).toString()
                        if (!found.containsKey(itemUri)) {
                            val prev = historyByUri[itemUri]
                            found[itemUri] = CinemaVideoItem(
                                uri = itemUri,
                                title = name.substringBeforeLast('.').ifBlank { name },
                                durationMs = prev?.durationMs?.takeIf { it > 0L } ?: dur,
                                positionMs = prev?.positionMs ?: 0L,
                                sizeBytes = size,
                                resolutionLabel = prev?.resolutionLabel?.ifBlank { if (height > 0) "${height}p" else "" }
                                    ?: if (height > 0) "${height}p" else "",
                                sourceTag = "Download",
                                lastPlayedMs = maxOf(prev?.lastPlayedMs ?: 0L, modifiedMs)
                            )
                        }
                    }
                }
            } catch (_: Exception) {}
        }

        return found.values.sortedByDescending { it.lastPlayedMs }
    }
}
