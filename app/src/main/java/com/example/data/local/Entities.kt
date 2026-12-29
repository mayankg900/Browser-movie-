package com.example.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.example.data.model.DownloadStatus
import com.example.data.model.SegmentStatus

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val fileName: String,
    val savePath: String = "",
    val mediaStoreUri: String = "",
    val mimeType: String = "application/octet-stream",
    val totalBytes: Long = -1L,
    val downloadedBytes: Long = 0L,
    val status: String = DownloadStatus.QUEUED.name,
    val threadCount: Int = 8,
    val supportsRanges: Boolean = false,
    val referer: String = "",
    val origin: String = "",
    val cookies: String = "",
    val userAgent: String = "",
    val speedBytesPerSec: Long = 0L,
    val peakSpeedBytesPerSec: Long = 0L,
    val errorMessage: String = "",
    val retryCount: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long = 0L,
    val securityStatus: String = "UNSCANNED",
    val securityScore: Int = -1,
    val securitySummary: String = "",
    val sha256Hash: String = "",
    val securityFindings: String = "",
    val storageMode: String = "",
    val customTreeUri: String = "",
    val phaseMessage: String = "",
    val phaseProgress: Int = -1,
    val isQuarantined: Boolean = false,
    val isSampledHash: Boolean = false
) {
    val downloadStatus: DownloadStatus
        get() = runCatching { DownloadStatus.valueOf(status) }.getOrDefault(DownloadStatus.QUEUED)

    val securityVerdict: com.example.engine.SecurityVerdict
        get() = runCatching { com.example.engine.SecurityVerdict.valueOf(securityStatus) }
            .getOrDefault(com.example.engine.SecurityVerdict.UNSCANNED)

    val findingsList: List<String>
        get() = securityFindings.split('\n').filter { it.isNotBlank() }

    val progressFraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

@Entity(
    tableName = "download_segments",
    foreignKeys = [
        ForeignKey(
            entity = DownloadEntity::class,
            parentColumns = ["id"],
            childColumns = ["downloadId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("downloadId")]
)
data class DownloadSegmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val downloadId: Long,
    val segmentIndex: Int,
    val startByte: Long,
    val endByte: Long,
    val downloadedBytes: Long = 0L,
    val status: String = SegmentStatus.PENDING.name
) {
    val segmentStatus: SegmentStatus
        get() = runCatching { SegmentStatus.valueOf(status) }.getOrDefault(SegmentStatus.PENDING)

    val totalBytes: Long
        get() = if (endByte >= startByte) (endByte - startByte + 1L) else -1L

    val progressFraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

data class DownloadWithSegments(
    @Embedded val download: DownloadEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "downloadId"
    )
    val segments: List<DownloadSegmentEntity>
)

@Entity(
    tableName = "bookmarks",
    indices = [Index(value = ["url"], unique = true)]
)
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val url: String,
    val subtitle: String = "",
    val isPinned: Boolean = false,
    val accentKey: String = "cyan",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "history")
data class HistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val url: String,
    val visitedAt: Long = System.currentTimeMillis()
)
