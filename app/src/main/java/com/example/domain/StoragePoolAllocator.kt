package com.example.domain

import com.example.crypto.VaultCryptoEngine

enum class IndexReserveHealth {
    HEALTHY,
    TIGHT,
    BREACHED,
}

data class DriveCapacitySnapshot(
    val email: String,
    val displayName: String,
    val isPrimaryIndexHost: Boolean,
    val totalQuotaBytes: Long,
    val usedQuotaBytes: Long,
    val poolFolderId: String,
    val reserveBytes: Long = StoragePoolAllocator.PER_DRIVE_RESERVE_BYTES,
) {
    val rawFreeBytes: Long
        get() = maxOf(0L, totalQuotaBytes - usedQuotaBytes)

    /**
     * Strictly reserved headroom on EVERY linked Gmail Drive so every Google account remains
     * functional (receiving Gmail, preventing quota lockout) and Drive #1 keeps space for the CSV index.
     */
    val reservedBytes: Long
        get() = reserveBytes

    /**
     * Exact usable free space for regular file uploads after subtracting the per-drive safety floor.
     */
    val usableFreeBytes: Long
        get() = maxOf(0L, rawFreeBytes - reservedBytes)

    val reserveHealth: IndexReserveHealth
        get() {
            val warningFloor = reservedBytes + StoragePoolAllocator.RESERVE_WARNING_BUFFER_BYTES
            return when {
                rawFreeBytes < reservedBytes -> IndexReserveHealth.BREACHED
                rawFreeBytes < warningFloor -> IndexReserveHealth.TIGHT
                else -> IndexReserveHealth.HEALTHY
            }
        }
}

data class ChunkAllocationSlice(
    val chunkIndex: Int,
    val totalChunks: Int,
    val plainOffsetBytes: Long,
    val plainLengthBytes: Long,
    val estimatedEncryptedBytes: Long,
    val targetAccountEmail: String,
    val targetPoolFolderId: String,
)

sealed class AllocationPlanResult {
    data class Ready(
        val slices: List<ChunkAllocationSlice>,
        val isSplitAcrossDrives: Boolean,
    ) : AllocationPlanResult()

    data class InsufficientSpace(
        val requiredBytes: Long,
        val availableUsablePoolBytes: Long,
        val totalReserveProtectedBytes: Long,
        val driveCount: Int,
    ) : AllocationPlanResult()

    data object NoDrivesConnected : AllocationPlanResult()
}

object StoragePoolAllocator {
    // Strictly keep at least 1 GiB (1,073,741,824 bytes) free on EVERY Drive (Gmail functionality + Drive #1 CSV index)
    const val PER_DRIVE_RESERVE_BYTES: Long = 1_073_741_824L
    const val PRIMARY_INDEX_RESERVE_BYTES: Long = PER_DRIVE_RESERVE_BYTES
    const val RESERVE_WARNING_BUFFER_BYTES: Long = 268_435_456L // 256 MiB soft warning buffer above reserve floor
    const val PER_DRIVE_RESERVE_WARNING_BYTES: Long = PER_DRIVE_RESERVE_BYTES + RESERVE_WARNING_BUFFER_BYTES
    // Leave a 4 MiB safety margin per drive when computing split chunks to account for Drive metadata overhead
    private const val PER_CHUNK_SAFETY_MARGIN_BYTES: Long = 4L * 1024L * 1024L

    /**
     * Smart-Fit Placement & Auto-Chunking Engine:
     * 1. Strictly subtracts 1 GiB from EVERY linked Gmail Drive so every account stays functional
     *    and Drive #1 retains dedicated room for the CSV master index.
     * 2. If a single drive has enough usable free space, place the whole encrypted file on that
     *    single drive (preferring secondary drives first, largest free space).
     * 3. If the file is too large to fit in any single drive, split it across multiple drives dynamically
     *    without ever breaching any drive's 1 GiB safety floor.
     */
    fun planAllocation(
        plainFileSizeBytes: Long,
        drives: List<DriveCapacitySnapshot>,
    ): AllocationPlanResult {
        if (drives.isEmpty()) return AllocationPlanResult.NoDrivesConnected

        val singleEncryptedSize = plainFileSizeBytes + VaultCryptoEngine.GCM_TAG_OVERHEAD_BYTES
        val secondaryFirstSorted = drives
            .filter { it.usableFreeBytes > 0L }
            .sortedWith(
                compareBy<DriveCapacitySnapshot> { it.isPrimaryIndexHost }
                    .thenByDescending { it.usableFreeBytes },
            )

        // Step 1: Smart Fit — keep the entire file whole on a single drive when possible
        val bestSingleDrive = secondaryFirstSorted.firstOrNull { drive ->
            drive.usableFreeBytes >= singleEncryptedSize
        }
        if (bestSingleDrive != null) {
            return AllocationPlanResult.Ready(
                slices = listOf(
                    ChunkAllocationSlice(
                        chunkIndex = 0,
                        totalChunks = 1,
                        plainOffsetBytes = 0L,
                        plainLengthBytes = plainFileSizeBytes,
                        estimatedEncryptedBytes = singleEncryptedSize,
                        targetAccountEmail = bestSingleDrive.email,
                        targetPoolFolderId = bestSingleDrive.poolFolderId,
                    ),
                ),
                isSplitAcrossDrives = false,
            )
        }

        // Step 2: File exceeds every individual drive's usable space -> auto-chunk across multiple drives
        val candidates = secondaryFirstSorted.filter {
            it.usableFreeBytes > VaultCryptoEngine.GCM_TAG_OVERHEAD_BYTES + 65_536L
        }
        val totalUsablePool = drives.sumOf { it.usableFreeBytes }
        val totalProtectedReserve = drives.sumOf { it.reservedBytes }

        if (candidates.isEmpty() || totalUsablePool < singleEncryptedSize) {
            return AllocationPlanResult.InsufficientSpace(
                requiredBytes = singleEncryptedSize,
                availableUsablePoolBytes = totalUsablePool,
                totalReserveProtectedBytes = totalProtectedReserve,
                driveCount = drives.size,
            )
        }

        val rawSlices = mutableListOf<Triple<DriveCapacitySnapshot, Long, Long>>()
        var offset = 0L
        var remaining = plainFileSizeBytes

        for (drive in candidates) {
            if (remaining <= 0L) break
            val safeAllowance = if (drive.usableFreeBytes > PER_CHUNK_SAFETY_MARGIN_BYTES * 2) {
                drive.usableFreeBytes - PER_CHUNK_SAFETY_MARGIN_BYTES - VaultCryptoEngine.GCM_TAG_OVERHEAD_BYTES
            } else {
                drive.usableFreeBytes - VaultCryptoEngine.GCM_TAG_OVERHEAD_BYTES
            }
            if (safeAllowance <= 0L) continue
            val chunkPlainLen = minOf(remaining, safeAllowance)
            rawSlices.add(Triple(drive, offset, chunkPlainLen))
            offset += chunkPlainLen
            remaining -= chunkPlainLen
        }

        if (remaining > 0L) {
            return AllocationPlanResult.InsufficientSpace(
                requiredBytes = singleEncryptedSize,
                availableUsablePoolBytes = totalUsablePool,
                totalReserveProtectedBytes = totalProtectedReserve,
                driveCount = drives.size,
            )
        }

        val totalChunks = rawSlices.size
        val finalized = rawSlices.mapIndexed { idx, (drive, startOffset, plainLen) ->
            ChunkAllocationSlice(
                chunkIndex = idx,
                totalChunks = totalChunks,
                plainOffsetBytes = startOffset,
                plainLengthBytes = plainLen,
                estimatedEncryptedBytes = plainLen + VaultCryptoEngine.GCM_TAG_OVERHEAD_BYTES,
                targetAccountEmail = drive.email,
                targetPoolFolderId = drive.poolFolderId,
            )
        }

        return AllocationPlanResult.Ready(
            slices = finalized,
            isSplitAcrossDrives = finalized.map { it.targetAccountEmail }.distinct().size > 1 || finalized.size > 1,
        )
    }
}
