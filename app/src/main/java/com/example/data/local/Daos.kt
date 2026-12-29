package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {
    @Transaction
    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun observeAllWithSegments(): Flow<List<DownloadWithSegments>>

    @Transaction
    @Query("SELECT * FROM downloads WHERE id = :id")
    suspend fun getWithSegments(id: Long): DownloadWithSegments?

    @Query("SELECT * FROM downloads WHERE id = :id")
    suspend fun getById(id: Long): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE status IN ('DOWNLOADING', 'PROBING', 'QUEUED', 'MERGING', 'SCANNING', 'EXPORTING')")
    suspend fun getUnfinishedDownloads(): List<DownloadEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDownload(entity: DownloadEntity): Long

    @Update
    suspend fun updateDownload(entity: DownloadEntity)

    @Query(
        "UPDATE downloads SET status = :status, speedBytesPerSec = :speed, errorMessage = :error, phaseMessage = '', phaseProgress = -1 WHERE id = :id"
    )
    suspend fun updateStatus(id: Long, status: String, speed: Long = 0L, error: String = "")

    @Query(
        "UPDATE downloads SET status = :status, speedBytesPerSec = :speed, phaseMessage = :phaseMessage, phaseProgress = :phaseProgress WHERE id = :id"
    )
    suspend fun updatePhase(
        id: Long,
        status: String,
        phaseMessage: String,
        phaseProgress: Int,
        speed: Long = 0L
    )

    @Query(
        "UPDATE downloads SET downloadedBytes = :downloaded, totalBytes = :total, speedBytesPerSec = :speed, peakSpeedBytesPerSec = MAX(peakSpeedBytesPerSec, :speed) WHERE id = :id"
    )
    suspend fun updateProgress(id: Long, downloaded: Long, total: Long, speed: Long)

    @Query(
        "UPDATE downloads SET fileName = :fileName, savePath = :savePath, mimeType = :mimeType, totalBytes = :totalBytes, supportsRanges = :supportsRanges, threadCount = :threadCount, url = :resolvedUrl WHERE id = :id"
    )
    suspend fun updateProbeMetadata(
        id: Long,
        fileName: String,
        savePath: String,
        mimeType: String,
        totalBytes: Long,
        supportsRanges: Boolean,
        threadCount: Int,
        resolvedUrl: String
    )

    @Query(
        "UPDATE downloads SET status = 'COMPLETED', downloadedBytes = :finalBytes, totalBytes = :finalBytes, speedBytesPerSec = 0, savePath = :savePath, fileName = :fileName, mediaStoreUri = :mediaStoreUri, completedAt = :completedAt, errorMessage = '', phaseMessage = '', phaseProgress = -1 WHERE id = :id"
    )
    suspend fun markCompleted(
        id: Long,
        finalBytes: Long,
        mediaStoreUri: String,
        savePath: String,
        fileName: String,
        completedAt: Long
    )

    @Query(
        "UPDATE downloads SET securityStatus = :status, securityScore = :score, securitySummary = :summary, sha256Hash = :sha256, securityFindings = :findings, isSampledHash = :isSampledHash WHERE id = :id"
    )
    suspend fun updateSecurityScan(
        id: Long,
        status: String,
        score: Int,
        summary: String,
        sha256: String,
        findings: String,
        isSampledHash: Boolean = false
    )

    @Query(
        "UPDATE downloads SET isQuarantined = :quarantined, savePath = :savePath, mediaStoreUri = :mediaStoreUri, securitySummary = :summary WHERE id = :id"
    )
    suspend fun updateQuarantine(
        id: Long,
        quarantined: Boolean,
        savePath: String,
        mediaStoreUri: String,
        summary: String
    )

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM downloads WHERE status = 'COMPLETED'")
    suspend fun deleteCompleted()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSegments(segments: List<DownloadSegmentEntity>)

    @Query("DELETE FROM download_segments WHERE downloadId = :downloadId")
    suspend fun deleteSegmentsForDownload(downloadId: Long)

    @Query(
        "UPDATE download_segments SET downloadedBytes = :downloaded, status = :status WHERE downloadId = :downloadId AND segmentIndex = :segmentIndex"
    )
    suspend fun updateSegmentProgress(
        downloadId: Long,
        segmentIndex: Int,
        downloaded: Long,
        status: String
    )

    @Query(
        "UPDATE download_segments SET endByte = :endByte, downloadedBytes = :downloaded, status = :status WHERE downloadId = :downloadId AND segmentIndex = :segmentIndex"
    )
    suspend fun updateSegmentBoundsAndProgress(
        downloadId: Long,
        segmentIndex: Int,
        endByte: Long,
        downloaded: Long,
        status: String
    )

    @Query("SELECT * FROM download_segments WHERE downloadId = :downloadId ORDER BY segmentIndex ASC")
    suspend fun getSegmentsForDownload(downloadId: Long): List<DownloadSegmentEntity>
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks ORDER BY isPinned DESC, createdAt ASC")
    fun observeAll(): Flow<List<BookmarkEntity>>

    @Query("SELECT COUNT(*) FROM bookmarks")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(bookmark: BookmarkEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(bookmarks: List<BookmarkEntity>)

    @Query("DELETE FROM bookmarks WHERE url = :url")
    suspend fun deleteByUrl(url: String)

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT EXISTS(SELECT 1 FROM bookmarks WHERE url = :url)")
    fun observeIsBookmarked(url: String): Flow<Boolean>
}

@Dao
interface HistoryDao {
    @Query("SELECT * FROM history ORDER BY visitedAt DESC LIMIT 100")
    fun observeRecent(): Flow<List<HistoryEntity>>

    @Insert
    suspend fun insert(entry: HistoryEntity)

    @Query("DELETE FROM history")
    suspend fun clearAll()
}
