package com.qbit.app.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val fileName: String,
    val mimeType: String? = null,
    val totalBytes: Long = -1,
    val downloadedBytes: Long = 0,
    val completedRanges: String = "",
    val status: String = "QUEUED",
    val segments: Int = 8,
    val error: String? = null,
    val savedUri: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    /** Per-download destination folder (content tree URI string), overrides the global setting. */
    val targetDirUri: String? = null,
    /** Custom request headers, one "Name: value" per line. */
    val headers: String? = null,
    /** Per-download User-Agent override; null uses the default. */
    val userAgent: String? = null,
    /** Auto-retry attempts so far. */
    val retryCount: Int = 0,
    /** Whether the last failure is retryable (network/5xx, not 4xx). */
    val canRetry: Boolean = true,
)
