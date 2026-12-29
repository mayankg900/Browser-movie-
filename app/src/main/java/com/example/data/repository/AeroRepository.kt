package com.example.data.repository

import com.example.data.local.BookmarkDao
import com.example.data.local.BookmarkEntity
import com.example.data.local.DownloadDao
import com.example.data.local.DownloadEntity
import com.example.data.local.DownloadSegmentEntity
import com.example.data.local.DownloadWithSegments
import com.example.data.local.HistoryDao
import com.example.data.local.HistoryEntity
import com.example.data.local.SettingsStore
import com.example.data.model.AppSettings
import com.example.data.model.BoostProfile
import com.example.data.model.PresetSites
import com.example.data.model.SearchEngine
import com.example.engine.RedirectGuardMode
import kotlinx.coroutines.flow.Flow

class AeroRepository(
    private val downloadDao: DownloadDao,
    private val bookmarkDao: BookmarkDao,
    private val historyDao: HistoryDao,
    private val settingsStore: SettingsStore
) {
    val downloads: Flow<List<DownloadWithSegments>> = downloadDao.observeAllWithSegments()
    val bookmarks: Flow<List<BookmarkEntity>> = bookmarkDao.observeAll()
    val history: Flow<List<HistoryEntity>> = historyDao.observeRecent()
    val settings: Flow<AppSettings> = settingsStore.settingsFlow

    suspend fun seedDefaultBookmarksIfEmpty() {
        if (bookmarkDao.count() == 0) {
            bookmarkDao.insertAll(
                listOf(
                    BookmarkEntity(
                        title = "HDHub4u",
                        url = PresetSites.HDHUB4U_PRIMARY_URL,
                        subtitle = "Primary movie hub",
                        isPinned = true,
                        accentKey = "cyan"
                    ),
                    BookmarkEntity(
                        title = "HDHub4u CL",
                        url = PresetSites.HDHUB4U_MIRROR_URL,
                        subtitle = "Fast mirror portal",
                        isPinned = true,
                        accentKey = "violet"
                    )
                )
            )
        }
    }

    suspend fun createDownload(entity: DownloadEntity): Long = downloadDao.insertDownload(entity)

    suspend fun getDownload(id: Long): DownloadEntity? = downloadDao.getById(id)

    suspend fun getDownloadWithSegments(id: Long): DownloadWithSegments? =
        downloadDao.getWithSegments(id)

    suspend fun getUnfinishedDownloads(): List<DownloadEntity> =
        downloadDao.getUnfinishedDownloads()

    suspend fun updateDownloadStatus(id: Long, status: String, speed: Long = 0L, error: String = "") =
        downloadDao.updateStatus(id, status, speed, error)

    suspend fun updateDownloadPhase(
        id: Long,
        status: String,
        phaseMessage: String,
        phaseProgress: Int,
        speed: Long = 0L
    ) = downloadDao.updatePhase(id, status, phaseMessage, phaseProgress, speed)

    suspend fun updateDownloadProgress(id: Long, downloaded: Long, total: Long, speed: Long) =
        downloadDao.updateProgress(id, downloaded, total, speed)

    suspend fun updateProbeMetadata(
        id: Long,
        fileName: String,
        savePath: String,
        mimeType: String,
        totalBytes: Long,
        supportsRanges: Boolean,
        threadCount: Int,
        resolvedUrl: String
    ) = downloadDao.updateProbeMetadata(
        id, fileName, savePath, mimeType, totalBytes, supportsRanges, threadCount, resolvedUrl
    )

    suspend fun markDownloadCompleted(
        id: Long,
        finalBytes: Long,
        mediaStoreUri: String,
        savePath: String,
        fileName: String
    ) = downloadDao.markCompleted(id, finalBytes, mediaStoreUri, savePath, fileName, System.currentTimeMillis())

    suspend fun updateSecurityScan(
        id: Long,
        status: String,
        score: Int,
        summary: String,
        sha256: String,
        findings: String,
        isSampledHash: Boolean = false
    ) = downloadDao.updateSecurityScan(id, status, score, summary, sha256, findings, isSampledHash)

    suspend fun updateQuarantine(
        id: Long,
        quarantined: Boolean,
        savePath: String,
        mediaStoreUri: String,
        summary: String
    ) = downloadDao.updateQuarantine(id, quarantined, savePath, mediaStoreUri, summary)

    suspend fun replaceSegments(downloadId: Long, segments: List<DownloadSegmentEntity>) {
        downloadDao.deleteSegmentsForDownload(downloadId)
        downloadDao.insertSegments(segments)
    }

    suspend fun updateSegmentProgress(
        downloadId: Long,
        segmentIndex: Int,
        downloaded: Long,
        status: String
    ) = downloadDao.updateSegmentProgress(downloadId, segmentIndex, downloaded, status)

    suspend fun updateSegmentBoundsAndProgress(
        downloadId: Long,
        segmentIndex: Int,
        endByte: Long,
        downloaded: Long,
        status: String
    ) = downloadDao.updateSegmentBoundsAndProgress(downloadId, segmentIndex, endByte, downloaded, status)

    suspend fun getSegments(downloadId: Long): List<DownloadSegmentEntity> =
        downloadDao.getSegmentsForDownload(downloadId)

    suspend fun deleteDownload(id: Long) = downloadDao.deleteById(id)

    suspend fun clearCompletedDownloads() = downloadDao.deleteCompleted()

    suspend fun addBookmark(title: String, url: String, subtitle: String = "Saved site") {
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank()) return
        bookmarkDao.insert(
            BookmarkEntity(
                title = title.ifBlank { cleanUrl.removePrefix("https://").removePrefix("http://").substringBefore("/") },
                url = cleanUrl,
                subtitle = subtitle,
                isPinned = false,
                accentKey = "emerald"
            )
        )
    }

    suspend fun removeBookmark(id: Long) = bookmarkDao.deleteById(id)

    suspend fun removeBookmarkByUrl(url: String) = bookmarkDao.deleteByUrl(url)

    suspend fun recordHistory(title: String, url: String) {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return
        historyDao.insert(
            HistoryEntity(
                title = title.ifBlank { url },
                url = url
            )
        )
    }

    suspend fun clearHistory() = historyDao.clearAll()

    suspend fun setAppTheme(themeId: com.example.ui.theme.AeroThemeId) = settingsStore.setAppTheme(themeId)
    suspend fun setBoostProfile(profile: BoostProfile) = settingsStore.setBoostProfile(profile)
    suspend fun setDefaultThreads(threads: Int) = settingsStore.setDefaultThreads(threads)
    suspend fun setMaxConcurrent(maxConcurrent: Int) = settingsStore.setMaxConcurrent(maxConcurrent)
    suspend fun setParallelSocketsEnabled(enabled: Boolean) = settingsStore.setParallelSocketsEnabled(enabled)
    suspend fun setDynamicStealingEnabled(enabled: Boolean) = settingsStore.setDynamicStealingEnabled(enabled)
    suspend fun setStabilityLockEnabled(enabled: Boolean) = settingsStore.setStabilityLockEnabled(enabled)
    suspend fun setAdShieldEnabled(enabled: Boolean) = settingsStore.setAdShieldEnabled(enabled)
    suspend fun setPopupBlockEnabled(enabled: Boolean) = settingsStore.setPopupBlockEnabled(enabled)
    suspend fun setRedirectBlockEnabled(enabled: Boolean) = settingsStore.setRedirectBlockEnabled(enabled)
    suspend fun setAntiOverlayEnabled(enabled: Boolean) = settingsStore.setAntiOverlayEnabled(enabled)
    suspend fun setRedirectGuardMode(mode: RedirectGuardMode) = settingsStore.setRedirectGuardMode(mode)
    suspend fun addTrustedHost(hostOrUrl: String) = settingsStore.addTrustedHost(hostOrUrl)
    suspend fun removeTrustedHost(host: String) = settingsStore.removeTrustedHost(host)
    suspend fun togglePausedShieldHost(hostOrUrl: String): Boolean = settingsStore.togglePausedShieldHost(hostOrUrl)
    suspend fun setAutoSniffEnabled(enabled: Boolean) = settingsStore.setAutoSniffEnabled(enabled)
    suspend fun setWifiOnly(enabled: Boolean) = settingsStore.setWifiOnly(enabled)
    suspend fun setDesktopModeDefault(enabled: Boolean) = settingsStore.setDesktopModeDefault(enabled)
    suspend fun setSpeedLimitKbPerSec(limitKb: Int) = settingsStore.setSpeedLimitKbPerSec(limitKb)
    suspend fun setSearchEngine(engine: SearchEngine) = settingsStore.setSearchEngine(engine)
    suspend fun setAutoExport(enabled: Boolean) = settingsStore.setAutoExport(enabled)
    suspend fun setStorageMode(mode: com.example.data.model.StorageMode) = settingsStore.setStorageMode(mode)
    suspend fun setCustomTreeUri(uri: String) = settingsStore.setCustomTreeUri(uri)
    suspend fun setGithubRepo(repo: String) = settingsStore.setGithubRepo(repo)
    suspend fun setAutoCheckUpdates(enabled: Boolean) = settingsStore.setAutoCheckUpdates(enabled)
}
