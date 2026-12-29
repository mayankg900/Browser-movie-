package com.example.engine

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.example.data.model.StorageMode
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.util.Locale

data class StorageVolumeInfo(
    val mode: StorageMode,
    val label: String,
    val detail: String,
    val path: String = "",
    val freeBytes: Long = -1L,
    val totalBytes: Long = -1L,
    val isAvailable: Boolean = false,
    val isRemovable: Boolean = false,
    val treeUri: String = ""
) {
    val isLowSpace: Boolean
        get() = freeBytes in 0L until StorageManager.LOW_SPACE_THRESHOLD_BYTES
}

data class ResolvedStorageTarget(
    val workingDir: File,
    val effectiveMode: StorageMode,
    val warning: String? = null
)

data class ExportResult(
    val contentUri: String,
    val finalFileName: String,
    val bytesCopied: Long,
    val verified: Boolean
)

/**
 * Storage volume discovery, SAF folder management, filename deduplication,
 * 4 MB FileChannel.transferTo fast export, and temp cache hygiene.
 */
object StorageManager {

    const val COPY_BUFFER_BYTES = 4 * 1024 * 1024L // 4 MB fast transfer chunks
    const val LOW_SPACE_THRESHOLD_BYTES = 200L * 1024L * 1024L // 200 MB warning floor
    private const val PROGRESS_EMIT_INTERVAL_MS = 250L

    fun detectVolumes(context: Context, customTreeUri: String = ""): List<StorageVolumeInfo> {
        val dirs = runCatching {
            context.getExternalFilesDirs(Environment.DIRECTORY_DOWNLOADS).filterNotNull()
        }.getOrDefault(emptyList())

        var internalDir: File? = null
        var sdCardDir: File? = null

        for (dir in dirs) {
            val state = runCatching { Environment.getExternalStorageState(dir) }.getOrDefault("")
            if (state != Environment.MEDIA_MOUNTED) continue
            val removable = runCatching { Environment.isExternalStorageRemovable(dir) }.getOrDefault(false)
            if (removable && sdCardDir == null) {
                sdCardDir = dir
            } else if (!removable && internalDir == null) {
                internalDir = dir
            }
        }

        if (internalDir == null) {
            internalDir = File(context.filesDir, "downloads")
        }
        internalDir.mkdirs()
        val (intFree, intTotal) = queryStatFs(internalDir)

        val internalInfo = StorageVolumeInfo(
            mode = StorageMode.INTERNAL_DOWNLOADS,
            label = "Internal Storage",
            detail = "Downloads/AeroDL",
            path = internalDir.absolutePath,
            freeBytes = intFree,
            totalBytes = intTotal,
            isAvailable = true,
            isRemovable = false
        )

        val sdInfo = if (sdCardDir != null) {
            sdCardDir.mkdirs()
            val (sdFree, sdTotal) = queryStatFs(sdCardDir)
            StorageVolumeInfo(
                mode = StorageMode.SD_CARD,
                label = "SD Card",
                detail = if (sdFree in 0L until LOW_SPACE_THRESHOLD_BYTES) "Low space warning" else "Removable storage",
                path = sdCardDir.absolutePath,
                freeBytes = sdFree,
                totalBytes = sdTotal,
                isAvailable = true,
                isRemovable = true
            )
        } else {
            StorageVolumeInfo(
                mode = StorageMode.SD_CARD,
                label = "SD Card",
                detail = "Not inserted or unavailable",
                isAvailable = false,
                isRemovable = true
            )
        }

        val hasCustomPermission = customTreeUri.isNotBlank() && isTreeUriPersisted(context, customTreeUri)
        val customLabel = if (hasCustomPermission) {
            resolveSafFolderDisplayName(customTreeUri)
        } else {
            "Tap to choose folder"
        }
        val customFree = if (hasCustomPermission) querySafFreeBytes(context, customTreeUri) else -1L
        val customInfo = StorageVolumeInfo(
            mode = StorageMode.CUSTOM_SAF,
            label = "Custom Folder",
            detail = customLabel,
            path = customTreeUri,
            freeBytes = customFree,
            totalBytes = -1L,
            isAvailable = hasCustomPermission,
            isRemovable = false,
            treeUri = customTreeUri
        )

        return listOf(internalInfo, sdInfo, customInfo)
    }

    fun resolveWorkingTarget(
        context: Context,
        requestedMode: StorageMode,
        customTreeUri: String,
        expectedBytes: Long = -1L
    ): ResolvedStorageTarget {
        val volumes = detectVolumes(context, customTreeUri)
        val internal = volumes.first { it.mode == StorageMode.INTERNAL_DOWNLOADS }
        val sdCard = volumes.firstOrNull { it.mode == StorageMode.SD_CARD }
        val custom = volumes.firstOrNull { it.mode == StorageMode.CUSTOM_SAF }

        val minNeeded = maxOf(LOW_SPACE_THRESHOLD_BYTES, if (expectedBytes > 0L) expectedBytes else 0L)

        return when (requestedMode) {
            StorageMode.SD_CARD -> {
                if (sdCard != null && sdCard.isAvailable && sdCard.path.isNotBlank()) {
                    val dir = File(sdCard.path).apply { mkdirs() }
                    val warn = if (sdCard.freeBytes in 0L until minNeeded) {
                        "SD Card is low on space (${FormatUtils.formatBytes(sdCard.freeBytes)} free)"
                    } else null
                    ResolvedStorageTarget(dir, StorageMode.SD_CARD, warn)
                } else {
                    val dir = File(internal.path).apply { mkdirs() }
                    ResolvedStorageTarget(
                        workingDir = dir,
                        effectiveMode = StorageMode.INTERNAL_DOWNLOADS,
                        warning = "SD Card missing or unmounted — saving to Internal Storage"
                    )
                }
            }
            StorageMode.CUSTOM_SAF -> {
                if (custom != null && custom.isAvailable && customTreeUri.isNotBlank()) {
                    // Use the mounted app-files volume with the most free space (never cacheDir)
                    val bestVol = listOfNotNull(internal, sdCard?.takeIf { it.isAvailable })
                        .maxByOrNull { it.freeBytes } ?: internal
                    val dir = File(bestVol.path).apply { mkdirs() }
                    val warn = if (bestVol.freeBytes in 0L until minNeeded) {
                        "Low space for transfer (${FormatUtils.formatBytes(bestVol.freeBytes)} free)"
                    } else null
                    ResolvedStorageTarget(dir, StorageMode.CUSTOM_SAF, warn)
                } else {
                    val dir = File(internal.path).apply { mkdirs() }
                    ResolvedStorageTarget(
                        workingDir = dir,
                        effectiveMode = StorageMode.INTERNAL_DOWNLOADS,
                        warning = "Custom folder access missing — saving to Internal Storage"
                    )
                }
            }
            StorageMode.INTERNAL_DOWNLOADS -> {
                val dir = File(internal.path).apply { mkdirs() }
                val warn = if (internal.freeBytes in 0L until minNeeded) {
                    "Internal storage is low (${FormatUtils.formatBytes(internal.freeBytes)} free)"
                } else null
                ResolvedStorageTarget(dir, StorageMode.INTERNAL_DOWNLOADS, warn)
            }
        }
    }

    fun isTreeUriPersisted(context: Context, treeUriString: String): Boolean {
        if (treeUriString.isBlank()) return false
        return runCatching {
            val target = Uri.parse(treeUriString)
            context.contentResolver.persistedUriPermissions.any { perm ->
                perm.uri == target && perm.isWritePermission
            }
        }.getOrDefault(false)
    }

    fun resolveSafFolderDisplayName(treeUriString: String): String {
        return runCatching {
            val docId = DocumentsContract.getTreeDocumentId(Uri.parse(treeUriString))
            val cleaned = docId.substringAfter(':').trim('/')
            if (cleaned.isBlank()) docId.substringBefore(':').ifBlank { "Selected folder" } else cleaned
        }.getOrDefault("Selected folder")
    }

    fun uniqueFileInDir(dir: File, desiredName: String): File {
        dir.mkdirs()
        val existing = dir.list()?.toSet().orEmpty()
        return File(dir, FormatUtils.deduplicateFileName(desiredName, existing))
    }

    fun uniqueMediaStoreName(context: Context, desiredName: String): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return desiredName
        val existing = HashSet<String>()
        runCatching {
            val projection = arrayOf(MediaStore.Downloads.DISPLAY_NAME)
            val selection = "${MediaStore.Downloads.RELATIVE_PATH} LIKE ?"
            val args = arrayOf("${Environment.DIRECTORY_DOWNLOADS}/AeroDL%")
            context.contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                args,
                null
            )?.use { cursor ->
                val nameCol = cursor.getColumnIndex(MediaStore.Downloads.DISPLAY_NAME)
                if (nameCol >= 0) {
                    while (cursor.moveToNext()) {
                        cursor.getString(nameCol)?.let { existing.add(it) }
                    }
                }
            }
        }
        return FormatUtils.deduplicateFileName(desiredName, existing)
    }

    fun uniqueSafName(context: Context, treeUri: Uri, desiredName: String): String {
        val existing = HashSet<String>()
        runCatching {
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                treeUri,
                DocumentsContract.getTreeDocumentId(treeUri)
            )
            context.contentResolver.query(
                childrenUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                val col = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                if (col >= 0) {
                    while (cursor.moveToNext()) {
                        cursor.getString(col)?.let { existing.add(it) }
                    }
                }
            }
        }
        return FormatUtils.deduplicateFileName(desiredName, existing)
    }

    /**
     * Fast export to public `Downloads/AeroDL` via MediaStore using a 4 MB FileChannel.transferTo loop.
     */
    suspend fun exportToMediaStore(
        context: Context,
        sourceFile: File,
        desiredName: String,
        mimeType: String,
        onProgress: suspend (percent: Int, speedBps: Long) -> Unit
    ): ExportResult? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !sourceFile.exists()) return null
        val resolver = context.contentResolver
        val uniqueName = uniqueMediaStoreName(context, desiredName)
        val totalBytes = sourceFile.length().coerceAtLeast(1L)

        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, uniqueName)
            put(MediaStore.Downloads.MIME_TYPE, mimeType)
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/AeroDL")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null

        return try {
            val copied = copyFileToContentUri(context, sourceFile, uri, totalBytes, onProgress)
            val verified = copied == sourceFile.length()
            if (!verified) {
                runCatching { resolver.delete(uri, null, null) }
                null
            } else {
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                ExportResult(uri.toString(), uniqueName, copied, true)
            }
        } catch (_: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }

    /**
     * Fast export to user-selected SAF folder via DocumentsContract using a 4 MB FileChannel.transferTo loop.
     */
    suspend fun exportToSafTree(
        context: Context,
        sourceFile: File,
        treeUriString: String,
        desiredName: String,
        mimeType: String,
        onProgress: suspend (percent: Int, speedBps: Long) -> Unit
    ): ExportResult? {
        if (!sourceFile.exists() || treeUriString.isBlank()) return null
        val treeUri = runCatching { Uri.parse(treeUriString) }.getOrNull() ?: return null
        val parentDocUri = runCatching {
            DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
        }.getOrNull() ?: return null

        val uniqueName = uniqueSafName(context, treeUri, desiredName)
        val docUri = runCatching {
            DocumentsContract.createDocument(context.contentResolver, parentDocUri, mimeType, uniqueName)
        }.getOrNull() ?: return null

        return try {
            val copied = copyFileToContentUri(context, sourceFile, docUri, sourceFile.length().coerceAtLeast(1L), onProgress)
            val verified = copied == sourceFile.length()
            if (!verified) {
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, docUri) }
                null
            } else {
                ExportResult(docUri.toString(), uniqueName, copied, true)
            }
        } catch (_: Exception) {
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, docUri) }
            null
        }
    }

    /**
     * Instant same-volume move via renameTo(), falling back to 4 MB FileChannel copy only across volumes.
     */
    suspend fun moveFileFast(
        sourceFile: File,
        destFile: File,
        onProgress: suspend (percent: Int, speedBps: Long) -> Unit
    ): Boolean {
        destFile.parentFile?.mkdirs()
        if (sourceFile.absolutePath == destFile.absolutePath) return true
        if (sourceFile.renameTo(destFile)) {
            onProgress(100, 0L)
            return destFile.exists()
        }
        val expected = sourceFile.length()
        val copied = copyFileChannel(sourceFile, destFile, onProgress)
        if (copied == expected) {
            runCatching { sourceFile.delete() }
            return true
        }
        runCatching { destFile.delete() }
        return false
    }

    private suspend fun copyFileChannel(
        sourceFile: File,
        destFile: File,
        onProgress: suspend (percent: Int, speedBps: Long) -> Unit
    ): Long {
        val total = sourceFile.length().coerceAtLeast(1L)
        val startNs = System.nanoTime()
        var lastEmitMs = 0L
        var transferred = 0L

        FileInputStream(sourceFile).channel.use { src ->
            FileOutputStream(destFile, false).channel.use { dst ->
                while (transferred < sourceFile.length()) {
                    val chunk = minOf(COPY_BUFFER_BYTES, sourceFile.length() - transferred)
                    val written = src.transferTo(transferred, chunk, dst)
                    if (written <= 0L) throw IOException("Zero-byte FileChannel transfer")
                    transferred += written
                    val nowMs = System.currentTimeMillis()
                    if (nowMs - lastEmitMs >= PROGRESS_EMIT_INTERVAL_MS || transferred >= sourceFile.length()) {
                        lastEmitMs = nowMs
                        val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                        val speed = (transferred / elapsedSec).toLong()
                        val pct = ((transferred * 100L) / total).toInt().coerceIn(0, 100)
                        onProgress(pct, speed)
                    }
                }
                dst.force(false)
            }
        }
        return transferred
    }

    private suspend fun copyFileToContentUri(
        context: Context,
        sourceFile: File,
        destUri: Uri,
        totalBytes: Long,
        onProgress: suspend (percent: Int, speedBps: Long) -> Unit
    ): Long {
        val startNs = System.nanoTime()
        var lastEmitMs = 0L
        val expected = sourceFile.length()

        // Prefer FileChannel.transferTo on writable ParcelFileDescriptor (zero extra heap copy)
        val pfd = runCatching { context.contentResolver.openFileDescriptor(destUri, "w") }.getOrNull()
        if (pfd != null) {
            pfd.use { descriptor ->
                FileInputStream(sourceFile).channel.use { src ->
                    FileOutputStream(descriptor.fileDescriptor).channel.use { dst ->
                        var pos = 0L
                        while (pos < expected) {
                            val chunk = minOf(COPY_BUFFER_BYTES, expected - pos)
                            val written = src.transferTo(pos, chunk, dst)
                            if (written <= 0L) {
                                // Fallback for non-seekable SAF pipes
                                return copyViaBufferedStream(context, sourceFile, destUri, totalBytes, startNs, onProgress)
                            }
                            pos += written
                            val nowMs = System.currentTimeMillis()
                            if (nowMs - lastEmitMs >= PROGRESS_EMIT_INTERVAL_MS || pos >= expected) {
                                lastEmitMs = nowMs
                                val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                                val speed = (pos / elapsedSec).toLong()
                                val pct = ((pos * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                onProgress(pct, speed)
                            }
                        }
                        runCatching { dst.force(false) }
                        return pos
                    }
                }
            }
        }
        return copyViaBufferedStream(context, sourceFile, destUri, totalBytes, startNs, onProgress)
    }

    private suspend fun copyViaBufferedStream(
        context: Context,
        sourceFile: File,
        destUri: Uri,
        totalBytes: Long,
        startNs: Long,
        onProgress: suspend (percent: Int, speedBps: Long) -> Unit
    ): Long {
        var lastEmitMs = 0L
        var copied = 0L
        val buf = ByteArray(COPY_BUFFER_BYTES.toInt())
        context.contentResolver.openOutputStream(destUri, "w")?.use { out ->
            FileInputStream(sourceFile).use { input ->
                var read = input.read(buf)
                while (read != -1) {
                    out.write(buf, 0, read)
                    copied += read
                    val nowMs = System.currentTimeMillis()
                    if (nowMs - lastEmitMs >= PROGRESS_EMIT_INTERVAL_MS || copied >= sourceFile.length()) {
                        lastEmitMs = nowMs
                        val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                        val speed = (copied / elapsedSec).toLong()
                        val pct = ((copied * 100L) / totalBytes).toInt().coerceIn(0, 100)
                        onProgress(pct, speed)
                    }
                    read = input.read(buf)
                }
            }
            out.flush()
        } ?: throw IOException("Unable to open destination URI for writing")
        return copied
    }

    fun calculateTempCacheSize(context: Context, activeDownloadIds: Set<Long> = emptySet()): Long {
        var total = 0L
        for (root in collectSearchRoots(context)) {
            total += sumTempEntries(root, activeDownloadIds, isCacheRoot = (root == context.cacheDir))
        }
        return total
    }

    fun clearTempCache(context: Context, activeDownloadIds: Set<Long> = emptySet()): Long {
        var freed = 0L
        for (root in collectSearchRoots(context)) {
            freed += deleteTempEntries(root, activeDownloadIds, isCacheRoot = (root == context.cacheDir))
        }
        return freed
    }

    private fun collectSearchRoots(context: Context): List<File> {
        val roots = ArrayList<File>()
        runCatching { context.cacheDir }.getOrNull()?.let { roots.add(it) }
        runCatching {
            context.getExternalFilesDirs(Environment.DIRECTORY_DOWNLOADS).filterNotNull().forEach { roots.add(it) }
        }
        val internalFallback = File(context.filesDir, "downloads")
        if (internalFallback.exists()) roots.add(internalFallback)
        return roots.distinctBy { it.absolutePath }
    }

    private fun isActiveHlsCache(name: String, activeIds: Set<Long>): Boolean {
        if (!name.startsWith(".hls_cache_")) return false
        val id = name.removePrefix(".hls_cache_").toLongOrNull() ?: return false
        return id in activeIds
    }

    private fun isTempFile(name: String): Boolean {
        val lower = name.lowercase(Locale.US)
        return lower.endsWith(".part") || lower.endsWith(".seg") || lower.endsWith(".tmp")
    }

    private fun sumTempEntries(dir: File, activeIds: Set<Long>, isCacheRoot: Boolean): Long {
        if (!dir.exists() || !dir.isDirectory) return 0L
        var sum = 0L
        dir.listFiles()?.forEach { child ->
            val name = child.name
            if (isActiveHlsCache(name, activeIds)) return@forEach
            if (child.isDirectory) {
                if (name.startsWith(".hls_cache_")) {
                    sum += folderSize(child)
                } else if (isCacheRoot) {
                    sum += folderSize(child)
                }
            } else if (isCacheRoot || isTempFile(name)) {
                sum += child.length()
            }
        }
        return sum
    }

    private fun deleteTempEntries(dir: File, activeIds: Set<Long>, isCacheRoot: Boolean): Long {
        if (!dir.exists() || !dir.isDirectory) return 0L
        var freed = 0L
        dir.listFiles()?.forEach { child ->
            val name = child.name
            if (isActiveHlsCache(name, activeIds)) return@forEach
            if (child.isDirectory) {
                if (name.startsWith(".hls_cache_") || isCacheRoot) {
                    val sz = folderSize(child)
                    if (child.deleteRecursively()) freed += sz
                }
            } else if (isCacheRoot || isTempFile(name)) {
                val sz = child.length()
                if (child.delete()) freed += sz
            }
        }
        return freed
    }

    private fun folderSize(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        var sum = 0L
        file.listFiles()?.forEach { sum += folderSize(it) }
        return sum
    }

    private fun queryStatFs(dir: File): Pair<Long, Long> = runCatching {
        val stat = StatFs(dir.absolutePath)
        stat.availableBytes to stat.totalBytes
    }.getOrDefault(-1L to -1L)

    private fun querySafFreeBytes(context: Context, treeUriString: String): Long = runCatching {
        val uri = Uri.parse(treeUriString)
        val docUri = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
        context.contentResolver.query(docUri, arrayOf("available_bytes"), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L
        } ?: -1L
    }.getOrDefault(-1L)
}
