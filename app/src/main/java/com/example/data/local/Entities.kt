package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.domain.DriveCapacitySnapshot

@Entity(tableName = "linked_accounts")
data class LinkedAccountEntity(
    @PrimaryKey val email: String,
    val displayName: String,
    val photoUrl: String? = null,
    val isPrimaryIndexHost: Boolean = false,
    val totalQuotaBytes: Long,
    val usedQuotaBytes: Long,
    val usedInDriveBytes: Long,
    val poolFolderId: String,
    val indexFolderId: String? = null,
    val indexFileId: String? = null,
    val vaultMetaFileId: String? = null,
    val indexRevision: Long = 0L,
    val addedOrder: Int = 0,
    val lastSyncedAt: Long = System.currentTimeMillis(),
) {
    fun toCapacitySnapshot(
        reserveBytes: Long = com.example.domain.StoragePoolAllocator.PER_DRIVE_RESERVE_BYTES,
    ): DriveCapacitySnapshot = DriveCapacitySnapshot(
        email = email,
        displayName = displayName,
        isPrimaryIndexHost = isPrimaryIndexHost,
        totalQuotaBytes = totalQuotaBytes,
        usedQuotaBytes = usedQuotaBytes,
        poolFolderId = poolFolderId,
        reserveBytes = reserveBytes,
    )
}

@Entity(
    tableName = "virtual_nodes",
    indices = [
        Index(value = ["parentId"]),
        Index(value = ["virtualPath"]),
    ],
)
data class VirtualNodeEntity(
    @PrimaryKey val nodeId: String,
    val parentId: String?,
    val name: String,
    val virtualPath: String,
    val isFolder: Boolean,
    val mimeType: String,
    val originalSizeBytes: Long,
    val encryptedTotalBytes: Long,
    val sha256Checksum: String,
    val chunkCount: Int,
    val createdAt: Long,
    val modifiedAt: Long,
)

@Entity(
    tableName = "file_chunks",
    foreignKeys = [
        ForeignKey(
            entity = VirtualNodeEntity::class,
            parentColumns = ["nodeId"],
            childColumns = ["nodeId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["nodeId"]),
        Index(value = ["accountEmail"]),
    ],
)
data class FileChunkEntity(
    @PrimaryKey val chunkId: String,
    val nodeId: String,
    val chunkIndex: Int,
    val totalChunks: Int,
    val plainSizeBytes: Long,
    val encryptedSizeBytes: Long,
    val ivBase64: String,
    val accountEmail: String,
    val driveFileId: String,
    val sha256Chunk: String,
)

@Entity(tableName = "transfer_jobs")
data class TransferJobEntity(
    @PrimaryKey val jobId: String,
    val nodeId: String,
    val fileName: String,
    val direction: String, // UPLOAD | DOWNLOAD
    val status: String, // QUEUED | ENCRYPTING | TRANSFERRING | REASSEMBLING | COMPLETED | FAILED
    val completedChunks: Int,
    val totalChunks: Int,
    val bytesProcessed: Long,
    val totalBytes: Long,
    val activeDriveEmail: String,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
) {
    companion object {
        const val DIR_UPLOAD = "UPLOAD"
        const val DIR_DOWNLOAD = "DOWNLOAD"

        const val STATUS_QUEUED = "QUEUED"
        const val STATUS_ENCRYPTING = "ENCRYPTING"
        const val STATUS_TRANSFERRING = "TRANSFERRING"
        const val STATUS_REASSEMBLING = "REASSEMBLING"
        const val STATUS_COMPLETED = "COMPLETED"
        const val STATUS_FAILED = "FAILED"
    }
}
