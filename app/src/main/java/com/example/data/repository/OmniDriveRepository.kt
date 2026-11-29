package com.example.data.repository

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import com.example.crypto.KeystoreCredentialVault
import com.example.crypto.OAuthTokenBundle
import com.example.crypto.VaultCryptoEngine
import com.example.crypto.VaultMetadata
import com.example.data.local.FileChunkEntity
import com.example.data.local.LinkedAccountEntity
import com.example.data.local.OmniDriveDao
import com.example.data.local.TransferJobEntity
import com.example.data.local.VirtualNodeEntity
import com.example.data.remote.DriveApiException
import com.example.data.remote.GoogleDriveClient
import com.example.data.remote.GoogleOAuthManager
import com.example.domain.AllocationPlanResult
import com.example.domain.ByteFormatters
import com.example.domain.CsvIndexCodec
import com.example.domain.CustomCloudConfig
import com.example.domain.CustomConfigParser
import com.example.domain.ImportedConfigResult
import com.example.domain.StoragePoolAllocator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.SecretKey

data class LinkAccountOutcome(
    val account: LinkedAccountEntity,
    val discoveredRemoteVault: Boolean,
    val syncedExistingIndex: Boolean,
)

data class SyncOutcome(
    val accountsRefreshed: Int,
    val indexAction: String,
    val primaryFreeBytes: Long,
)

class OmniDriveRepository(
    private val context: Context,
    private val dao: OmniDriveDao,
    private val driveClient: GoogleDriveClient,
    val oauthManager: GoogleOAuthManager,
    val credentialVault: KeystoreCredentialVault,
) {
    val accountsFlow: Flow<List<LinkedAccountEntity>> = dao.observeAccounts()
    val nodesFlow: Flow<List<VirtualNodeEntity>> = dao.observeAllNodes()
    val chunksFlow: Flow<List<FileChunkEntity>> = dao.observeAllChunks()
    val recentFilesFlow: Flow<List<VirtualNodeEntity>> = dao.observeRecentFiles(8)
    val transferJobsFlow: Flow<List<TransferJobEntity>> = dao.observeTransferJobs()

    fun isVaultInitialized(): Boolean = credentialVault.isVaultInitialized()
    fun isVaultUnlocked(): Boolean = credentialVault.isVaultUnlocked()

    fun getCustomCloudConfig(): CustomCloudConfig = credentialVault.getCustomCloudConfig()

    fun saveCustomCloudConfig(config: CustomCloudConfig): CustomCloudConfig {
        val sanitized = config.copy(
            firebaseProjectId = config.firebaseProjectId.trim(),
            firebaseProjectNumber = config.firebaseProjectNumber.trim(),
            firebaseAppId = config.firebaseAppId.trim(),
            firebaseApiKey = config.firebaseApiKey.trim(),
            customOAuthClientId = config.customOAuthClientId.trim(),
            customOAuthClientSecret = config.customOAuthClientSecret.trim(),
            testEmails = config.testEmails.map { it.trim().lowercase() }
                .filter { CustomConfigParser.isValidEmail(it) }
                .distinct(),
            perDriveReserveBytes = config.effectiveReserveBytes,
            poolFolderName = config.effectivePoolFolderName,
            indexFolderName = config.effectiveIndexFolderName,
        )
        credentialVault.saveCustomCloudConfig(sanitized)
        return sanitized
    }

    fun resetCustomCloudConfig(): CustomCloudConfig {
        credentialVault.resetCustomCloudConfig()
        return CustomCloudConfig()
    }

    suspend fun importCustomConfigFromUri(sourceUri: Uri): Result<ImportedConfigResult> = withContext(Dispatchers.IO) {
        runCatching {
            val rawBytes = context.contentResolver.openInputStream(sourceUri)?.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = input.read(buf)
                    if (read == -1) break
                    total += read
                    if (total > 262_144) {
                        throw IllegalArgumentException("JSON file exceeds 256 KB safety limit.")
                    }
                    out.write(buf, 0, read)
                }
                out.toByteArray()
            } ?: throw IllegalStateException("Cannot read selected JSON file.")

            val parsed = CustomConfigParser.parseImportedJson(
                rawJson = rawBytes.toString(Charsets.UTF_8),
                existing = credentialVault.getCustomCloudConfig(),
            )
            val saved = saveCustomCloudConfig(parsed.config)
            parsed.copy(config = saved)
        }
    }

    suspend fun exportSafeCustomProfileToUri(destinationUri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val json = CustomConfigParser.exportSafeProfileJson(credentialVault.getCustomCloudConfig())
            val out = context.contentResolver.openOutputStream(destinationUri)
                ?: throw IllegalStateException("Cannot write to selected destination.")
            out.use { it.write(json.toByteArray(Charsets.UTF_8)) }
        }
    }

    suspend fun initializeNewVault(passphrase: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val chars = passphrase.toCharArray()
            val (key, metadata) = try {
                VaultCryptoEngine.createNewVault(chars)
            } finally {
                chars.fill('\u0000')
            }
            credentialVault.storeMasterKey(key, metadata)
            // If Drive #1 is already connected, push vault metadata & initial CSV index immediately
            val primary = dao.getPrimaryAccount()
            if (primary != null) {
                pushVaultMetaToPrimary(primary, metadata)
                pushCsvIndexToPrimary(key)
            }
        }
    }

    suspend fun unlockExistingVault(passphrase: String): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            val metadata = credentialVault.getVaultMetadata()
                ?: throw IllegalStateException("No vault metadata found yet. Initialize a new vault or link your primary Drive.")
            val chars = passphrase.toCharArray()
            val key = try {
                VaultCryptoEngine.unlockVault(chars, metadata)
            } finally {
                chars.fill('\u0000')
            }
            credentialVault.storeMasterKey(key, metadata)
            val primary = dao.getPrimaryAccount()
            if (primary != null) {
                pullOrPushIndex(primary, key)
            } else {
                false
            }
        }
    }

    fun lockVault() {
        credentialVault.lockVault()
    }

    suspend fun completeAccountLinking(tokenBundle: OAuthTokenBundle): Result<LinkAccountOutcome> =
        withContext(Dispatchers.IO) {
            runCatching {
                val about = driveClient.fetchAbout(tokenBundle.accessToken)
                credentialVault.saveOAuthTokens(about.email, tokenBundle)

                val existingAccounts = dao.getAllAccounts()
                val existingSame = existingAccounts.firstOrNull { it.email.equals(about.email, ignoreCase = true) }
                val shouldBePrimary = existingSame?.isPrimaryIndexHost
                    ?: existingAccounts.none { it.isPrimaryIndexHost }

                val activeConfig = credentialVault.getCustomCloudConfig()
                val poolFolderId = existingSame?.poolFolderId
                    ?: driveClient.findOrCreateFolder(tokenBundle.accessToken, activeConfig.effectivePoolFolderName)

                var indexFolderId = existingSame?.indexFolderId
                var indexFileId = existingSame?.indexFileId
                var vaultMetaFileId = existingSame?.vaultMetaFileId
                var indexRevision = existingSame?.indexRevision ?: 0L
                var discoveredRemoteVault = false
                var syncedExistingIndex = false

                if (shouldBePrimary) {
                    indexFolderId = indexFolderId
                        ?: driveClient.findOrCreateFolder(tokenBundle.accessToken, activeConfig.effectiveIndexFolderName)

                    val remoteVaultMetaRef = driveClient.findFileInFolder(
                        tokenBundle.accessToken,
                        VAULT_META_FILE_NAME,
                        indexFolderId,
                    )
                    if (remoteVaultMetaRef != null) {
                        vaultMetaFileId = remoteVaultMetaRef.id
                        val metaBytes = driveClient.downloadFileBytes(tokenBundle.accessToken, remoteVaultMetaRef.id)
                        val remoteMeta = VaultMetadata.fromJson(metaBytes.toString(Charsets.UTF_8))
                        if (!credentialVault.isVaultInitialized()) {
                            credentialVault.saveVaultMetadataOnly(remoteMeta)
                            discoveredRemoteVault = true
                        }
                    }

                    val remoteIndexRef = driveClient.findFileInFolder(
                        tokenBundle.accessToken,
                        INDEX_CSV_ENC_FILE_NAME,
                        indexFolderId,
                    )
                    if (remoteIndexRef != null) {
                        indexFileId = remoteIndexRef.id
                        indexRevision = remoteIndexRef.version
                    }
                }

                val accountEntity = LinkedAccountEntity(
                    email = about.email,
                    displayName = about.displayName,
                    photoUrl = about.photoUrl,
                    isPrimaryIndexHost = shouldBePrimary,
                    totalQuotaBytes = about.limitBytes,
                    usedQuotaBytes = about.usageBytes,
                    usedInDriveBytes = about.usageInDriveBytes,
                    poolFolderId = poolFolderId,
                    indexFolderId = indexFolderId,
                    indexFileId = indexFileId,
                    vaultMetaFileId = vaultMetaFileId,
                    indexRevision = indexRevision,
                    addedOrder = existingSame?.addedOrder ?: existingAccounts.size,
                    lastSyncedAt = System.currentTimeMillis(),
                )
                dao.upsertAccount(accountEntity)

                val unlockedKey = credentialVault.getMasterKey()
                if (shouldBePrimary && unlockedKey != null) {
                    val localMeta = credentialVault.getVaultMetadata()
                    if (vaultMetaFileId == null && localMeta != null) {
                        pushVaultMetaToPrimary(accountEntity, localMeta)
                    }
                    syncedExistingIndex = pullOrPushIndex(
                        dao.getAccountByEmail(accountEntity.email) ?: accountEntity,
                        unlockedKey,
                    )
                }

                LinkAccountOutcome(
                    account = dao.getAccountByEmail(accountEntity.email) ?: accountEntity,
                    discoveredRemoteVault = discoveredRemoteVault,
                    syncedExistingIndex = syncedExistingIndex,
                )
            }
        }

    suspend fun syncPoolAndIndex(): Result<SyncOutcome> = withContext(Dispatchers.IO) {
        runCatching {
            val accounts = dao.getAllAccounts()
            if (accounts.isEmpty()) {
                return@runCatching SyncOutcome(0, "No Drive accounts linked yet", 0L)
            }

            var refreshed = 0
            for (account in accounts) {
                runCatching {
                    val about = withFreshToken(account.email) { token ->
                        driveClient.fetchAbout(token)
                    }
                    dao.upsertAccount(
                        account.copy(
                            displayName = about.displayName,
                            photoUrl = about.photoUrl,
                            totalQuotaBytes = about.limitBytes,
                            usedQuotaBytes = about.usageBytes,
                            usedInDriveBytes = about.usageInDriveBytes,
                            lastSyncedAt = System.currentTimeMillis(),
                        ),
                    )
                    refreshed++
                }
            }

            val primary = dao.getPrimaryAccount()
            val key = credentialVault.getMasterKey()
            val action = if (primary != null && key != null) {
                val pulled = pullOrPushIndex(primary, key)
                if (pulled) "Pulled latest CSV index from Drive #1" else "CSV index synced with Drive #1"
            } else if (primary == null) {
                "Connect a Primary Gmail Drive to enable CSV sync"
            } else {
                "Unlock vault to sync encrypted CSV index"
            }

            val updatedPrimary = dao.getPrimaryAccount()
            val primaryFree = updatedPrimary?.let { maxOf(0L, it.totalQuotaBytes - it.usedQuotaBytes) } ?: 0L
            SyncOutcome(refreshed, action, primaryFree)
        }
    }

    suspend fun createFolder(parentId: String?, rawName: String): Result<VirtualNodeEntity> =
        withContext(Dispatchers.IO) {
            runCatching {
                val key = requireMasterKey()
                val cleanName = CsvIndexCodec.sanitizeFileName(rawName)
                val parentPath = if (parentId != null) {
                    dao.getNodeById(parentId)?.virtualPath ?: "/"
                } else {
                    "/"
                }
                val virtualPath = CsvIndexCodec.normalizeVirtualPath("$parentPath/$cleanName")
                val now = System.currentTimeMillis()
                val folder = VirtualNodeEntity(
                    nodeId = UUID.randomUUID().toString(),
                    parentId = parentId,
                    name = cleanName,
                    virtualPath = virtualPath,
                    isFolder = true,
                    mimeType = "inode/directory",
                    originalSizeBytes = 0L,
                    encryptedTotalBytes = 0L,
                    sha256Checksum = "",
                    chunkCount = 0,
                    createdAt = now,
                    modifiedAt = now,
                )
                dao.upsertNode(folder)
                pushCsvIndexToPrimary(key)
                folder
            }
        }

    suspend fun renameNode(nodeId: String, rawNewName: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val key = requireMasterKey()
            val node = dao.getNodeById(nodeId) ?: throw IllegalArgumentException("Item not found.")
            val cleanName = CsvIndexCodec.sanitizeFileName(rawNewName)
            val parentPath = node.parentId?.let { dao.getNodeById(it)?.virtualPath } ?: "/"
            val oldPath = node.virtualPath
            val newPath = CsvIndexCodec.normalizeVirtualPath("$parentPath/$cleanName")
            val now = System.currentTimeMillis()

            dao.updateNode(node.copy(name = cleanName, virtualPath = newPath, modifiedAt = now))
            if (node.isFolder) {
                updateDescendantPaths(oldPath, newPath)
            }
            pushCsvIndexToPrimary(key)
        }
    }

    suspend fun moveNode(nodeId: String, targetParentId: String?): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val key = requireMasterKey()
            val node = dao.getNodeById(nodeId) ?: throw IllegalArgumentException("Item not found.")
            if (node.nodeId == targetParentId) {
                throw IllegalArgumentException("Cannot move a folder into itself.")
            }
            val targetParent = targetParentId?.let { dao.getNodeById(it) }
            if (targetParent != null && node.isFolder &&
                (targetParent.virtualPath == node.virtualPath || targetParent.virtualPath.startsWith("${node.virtualPath}/"))
            ) {
                throw IllegalArgumentException("Cannot move a folder into its own subfolder.")
            }
            val targetBase = targetParent?.virtualPath ?: "/"
            val oldPath = node.virtualPath
            val newPath = CsvIndexCodec.normalizeVirtualPath("$targetBase/${node.name}")
            dao.updateNode(
                node.copy(
                    parentId = targetParentId,
                    virtualPath = newPath,
                    modifiedAt = System.currentTimeMillis(),
                ),
            )
            if (node.isFolder) {
                updateDescendantPaths(oldPath, newPath)
            }
            pushCsvIndexToPrimary(key)
        }
    }

    suspend fun deleteNode(nodeId: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val key = requireMasterKey()
            val target = dao.getNodeById(nodeId) ?: return@runCatching 0
            val allNodes = dao.getAllNodes()
            val toDelete = if (target.isFolder) {
                allNodes.filter {
                    it.nodeId == target.nodeId || it.virtualPath.startsWith("${target.virtualPath}/")
                }
            } else {
                listOf(target)
            }

            val allChunks = toDelete.flatMap { dao.getChunksForNode(it.nodeId) }
            for (chunk in allChunks) {
                runCatching {
                    withFreshToken(chunk.accountEmail) { token ->
                        driveClient.deleteFile(token, chunk.driveFileId)
                    }
                }
            }

            dao.deleteNodesByIds(toDelete.map { it.nodeId })
            pushCsvIndexToPrimary(key)
            refreshQuotasQuietly()
            allChunks.size
        }
    }

    /**
     * Encrypts and uploads any file picked via Android SAF / Photo Picker.
     * Uses Smart-Fit placement (single Drive when it fits) and automatically splits into
     * multi-drive encrypted chunks whenever a file exceeds every individual Drive's usable space,
     * strictly protecting Drive #1's 1 GiB CSV index reserve.
     */
    suspend fun uploadFile(sourceUri: Uri, parentId: String?): Result<VirtualNodeEntity> =
        withContext(Dispatchers.IO) {
            val key = try {
                requireMasterKey()
            } catch (e: Exception) {
                return@withContext Result.failure(e)
            }

            val fileInfo = resolveContentMeta(sourceUri)
                ?: return@withContext Result.failure(IllegalArgumentException("Unable to read selected file."))

            refreshQuotasQuietly()
            val accounts = dao.getAllAccounts()
            val activeConfig = credentialVault.getCustomCloudConfig()
            val reserveBytes = activeConfig.effectiveReserveBytes
            val planResult = StoragePoolAllocator.planAllocation(
                plainFileSizeBytes = fileInfo.sizeBytes,
                drives = accounts.map { it.toCapacitySnapshot(reserveBytes) },
            )

            val readyPlan = when (planResult) {
                is AllocationPlanResult.NoDrivesConnected -> {
                    return@withContext Result.failure(
                        IllegalStateException("Link at least one Gmail Drive before uploading files."),
                    )
                }
                is AllocationPlanResult.InsufficientSpace -> {
                    val reqStr = ByteFormatters.formatBytes(planResult.requiredBytes)
                    val availStr = ByteFormatters.formatBytes(planResult.availableUsablePoolBytes)
                    val reserveStr = ByteFormatters.formatBytes(planResult.totalReserveProtectedBytes)
                    val perDriveStr = ByteFormatters.formatBytes(reserveBytes)
                    return@withContext Result.failure(
                        IllegalStateException(
                            "Not enough pooled space ($reqStr needed, $availStr usable free; $reserveStr reserved across ${planResult.driveCount} Drive(s) at $perDriveStr each to keep Gmail & CSV index functional). Link another Gmail Drive to expand the pool.",
                        ),
                    )
                }
                is AllocationPlanResult.Ready -> planResult
            }

            val nodeId = UUID.randomUUID().toString()
            val jobId = UUID.randomUUID().toString()
            val parentPath = parentId?.let { dao.getNodeById(it)?.virtualPath } ?: "/"
            val cleanName = CsvIndexCodec.sanitizeFileName(fileInfo.displayName)
            val virtualPath = CsvIndexCodec.normalizeVirtualPath("$parentPath/$cleanName")

            var currentJob = TransferJobEntity(
                jobId = jobId,
                nodeId = nodeId,
                fileName = cleanName,
                direction = TransferJobEntity.DIR_UPLOAD,
                status = TransferJobEntity.STATUS_ENCRYPTING,
                completedChunks = 0,
                totalChunks = readyPlan.slices.size,
                bytesProcessed = 0L,
                totalBytes = maxOf(1L, fileInfo.sizeBytes),
                activeDriveEmail = readyPlan.slices.first().targetAccountEmail,
            )
            dao.upsertTransferJob(currentJob)

            val uploadedRefs = mutableListOf<Pair<String, String>>() // email to driveFileId
            val chunkEntities = mutableListOf<FileChunkEntity>()
            val fullFileDigest = MessageDigest.getInstance("SHA-256")
            var totalEncryptedBytes = 0L
            var cumulativePlainUploaded = 0L

            try {
                val inputStream = context.contentResolver.openInputStream(sourceUri)
                    ?: throw IllegalStateException("Unable to open selected file stream.")

                inputStream.use { stream ->
                    for (slice in readyPlan.slices) {
                        currentJob = currentJob.copy(
                            status = TransferJobEntity.STATUS_ENCRYPTING,
                            activeDriveEmail = slice.targetAccountEmail,
                            updatedAt = System.currentTimeMillis(),
                        )
                        dao.upsertTransferJob(currentJob)

                        val tempChunkFile = File.createTempFile("omnidrive_up_", ".enc", context.cacheDir)
                        try {
                            val aad = VaultCryptoEngine.chunkAad(nodeId, slice.chunkIndex)
                            val encResult = VaultCryptoEngine.encryptStreamSliceToFile(
                                input = stream,
                                plainByteCount = slice.plainLengthBytes,
                                destFile = tempChunkFile,
                                key = key,
                                aad = aad,
                                fullFileDigest = fullFileDigest,
                            )

                            currentJob = currentJob.copy(
                                status = TransferJobEntity.STATUS_TRANSFERRING,
                                activeDriveEmail = slice.targetAccountEmail,
                                updatedAt = System.currentTimeMillis(),
                            )
                            dao.upsertTransferJob(currentJob)

                            val remoteChunkName = "${nodeId}_p${slice.chunkIndex}_of_${slice.totalChunks}.omnic"
                            val baseCompleted = cumulativePlainUploaded
                            val uploadedRef = withFreshToken(slice.targetAccountEmail) { token ->
                                driveClient.uploadFileResumable(
                                    accessToken = token,
                                    fileName = remoteChunkName,
                                    mimeType = "application/octet-stream",
                                    parentFolderId = slice.targetPoolFolderId,
                                    sourceFile = tempChunkFile,
                                    onBytesUploaded = { chunkBytes ->
                                        val approxPlain = minOf(slice.plainLengthBytes, chunkBytes)
                                        currentJob = currentJob.copy(
                                            bytesProcessed = minOf(currentJob.totalBytes, baseCompleted + approxPlain),
                                            updatedAt = System.currentTimeMillis(),
                                        )
                                        // Non-blocking best-effort update handled after chunk
                                    },
                                )
                            }

                            uploadedRefs.add(slice.targetAccountEmail to uploadedRef.id)
                            totalEncryptedBytes += encResult.encryptedBytesWritten
                            cumulativePlainUploaded += encResult.plainBytesRead

                            chunkEntities.add(
                                FileChunkEntity(
                                    chunkId = "${nodeId}_${slice.chunkIndex}",
                                    nodeId = nodeId,
                                    chunkIndex = slice.chunkIndex,
                                    totalChunks = slice.totalChunks,
                                    plainSizeBytes = encResult.plainBytesRead,
                                    encryptedSizeBytes = encResult.encryptedBytesWritten,
                                    ivBase64 = encResult.ivBase64,
                                    accountEmail = slice.targetAccountEmail,
                                    driveFileId = uploadedRef.id,
                                    sha256Chunk = encResult.chunkPlainSha256,
                                ),
                            )

                            currentJob = currentJob.copy(
                                completedChunks = slice.chunkIndex + 1,
                                bytesProcessed = minOf(currentJob.totalBytes, cumulativePlainUploaded),
                                updatedAt = System.currentTimeMillis(),
                            )
                            dao.upsertTransferJob(currentJob)
                        } finally {
                            tempChunkFile.delete()
                        }
                    }
                }

                val now = System.currentTimeMillis()
                val fullSha256 = with(VaultCryptoEngine) { fullFileDigest.digest().toHexString() }
                val nodeEntity = VirtualNodeEntity(
                    nodeId = nodeId,
                    parentId = parentId,
                    name = cleanName,
                    virtualPath = virtualPath,
                    isFolder = false,
                    mimeType = fileInfo.mimeType,
                    originalSizeBytes = fileInfo.sizeBytes,
                    encryptedTotalBytes = totalEncryptedBytes,
                    sha256Checksum = fullSha256,
                    chunkCount = chunkEntities.size,
                    createdAt = now,
                    modifiedAt = now,
                )

                dao.upsertNode(nodeEntity)
                dao.upsertChunks(chunkEntities)
                pushCsvIndexToPrimary(key)
                refreshQuotasQuietly()

                dao.upsertTransferJob(
                    currentJob.copy(
                        status = TransferJobEntity.STATUS_COMPLETED,
                        completedChunks = readyPlan.slices.size,
                        bytesProcessed = currentJob.totalBytes,
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
                Result.success(nodeEntity)
            } catch (e: Exception) {
                // Roll back partially uploaded chunks so no orphaned storage leaks
                for ((email, fileId) in uploadedRefs) {
                    runCatching {
                        withFreshToken(email) { token -> driveClient.deleteFile(token, fileId) }
                    }
                }
                dao.upsertTransferJob(
                    currentJob.copy(
                        status = TransferJobEntity.STATUS_FAILED,
                        errorMessage = e.message ?: "Upload failed",
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
                Result.failure(e)
            }
        }

    /**
     * Downloads all ordered chunks across their respective Gmail Drives, verifies AES-256-GCM tags
     * and per-chunk + full-file SHA-256 integrity, and seamlessly reassembles into [destinationUri].
     */
    suspend fun downloadAndReassembleFile(nodeId: String, destinationUri: Uri): Result<VirtualNodeEntity> =
        withContext(Dispatchers.IO) {
            val key = try {
                requireMasterKey()
            } catch (e: Exception) {
                return@withContext Result.failure(e)
            }

            val node = dao.getNodeById(nodeId)
                ?: return@withContext Result.failure(IllegalArgumentException("File not found in index."))
            val chunks = dao.getChunksForNode(nodeId).sortedBy { it.chunkIndex }
            if (chunks.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("File has no indexed Drive chunks."))
            }

            val jobId = UUID.randomUUID().toString()
            var currentJob = TransferJobEntity(
                jobId = jobId,
                nodeId = node.nodeId,
                fileName = node.name,
                direction = TransferJobEntity.DIR_DOWNLOAD,
                status = TransferJobEntity.STATUS_TRANSFERRING,
                completedChunks = 0,
                totalChunks = chunks.size,
                bytesProcessed = 0L,
                totalBytes = maxOf(1L, node.originalSizeBytes),
                activeDriveEmail = chunks.first().accountEmail,
            )
            dao.upsertTransferJob(currentJob)

            val tempReassembled = File.createTempFile("omnidrive_reasm_", ".bin", context.cacheDir)
            val fullFileDigest = MessageDigest.getInstance("SHA-256")
            var cumulativePlainBytes = 0L

            try {
                tempReassembled.outputStream().buffered().use { assembledOut ->
                    for (chunk in chunks) {
                        currentJob = currentJob.copy(
                            status = TransferJobEntity.STATUS_TRANSFERRING,
                            activeDriveEmail = chunk.accountEmail,
                            updatedAt = System.currentTimeMillis(),
                        )
                        dao.upsertTransferJob(currentJob)

                        val tempEncChunk = File.createTempFile("omnidrive_dl_", ".enc", context.cacheDir)
                        try {
                            withFreshToken(chunk.accountEmail) { token ->
                                driveClient.downloadFileToFile(
                                    accessToken = token,
                                    fileId = chunk.driveFileId,
                                    destFile = tempEncChunk,
                                )
                            }

                            currentJob = currentJob.copy(
                                status = TransferJobEntity.STATUS_REASSEMBLING,
                                activeDriveEmail = chunk.accountEmail,
                                updatedAt = System.currentTimeMillis(),
                            )
                            dao.upsertTransferJob(currentJob)

                            val aad = VaultCryptoEngine.chunkAad(node.nodeId, chunk.chunkIndex)
                            val verifiedChunkSha = VaultCryptoEngine.decryptFileToStream(
                                encryptedFile = tempEncChunk,
                                ivBase64 = chunk.ivBase64,
                                key = key,
                                aad = aad,
                                output = assembledOut,
                                fullFileDigest = fullFileDigest,
                            )
                            if (chunk.sha256Chunk.isNotBlank() && verifiedChunkSha != chunk.sha256Chunk) {
                                throw SecurityException("Integrity check failed on chunk #${chunk.chunkIndex + 1}.")
                            }

                            cumulativePlainBytes += chunk.plainSizeBytes
                            currentJob = currentJob.copy(
                                completedChunks = chunk.chunkIndex + 1,
                                bytesProcessed = minOf(currentJob.totalBytes, cumulativePlainBytes),
                                updatedAt = System.currentTimeMillis(),
                            )
                            dao.upsertTransferJob(currentJob)
                        } finally {
                            tempEncChunk.delete()
                        }
                    }
                    assembledOut.flush()
                }

                val reassembledSha = with(VaultCryptoEngine) { fullFileDigest.digest().toHexString() }
                if (node.sha256Checksum.isNotBlank() && reassembledSha != node.sha256Checksum) {
                    throw SecurityException("Reassembled file SHA-256 verification failed.")
                }

                val outStream = context.contentResolver.openOutputStream(destinationUri)
                    ?: throw IllegalStateException("Unable to open destination file for saving.")
                outStream.use { dest ->
                    tempReassembled.inputStream().buffered().use { src ->
                        src.copyTo(dest)
                    }
                }

                dao.upsertTransferJob(
                    currentJob.copy(
                        status = TransferJobEntity.STATUS_COMPLETED,
                        completedChunks = chunks.size,
                        bytesProcessed = currentJob.totalBytes,
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
                Result.success(node)
            } catch (e: Exception) {
                dao.upsertTransferJob(
                    currentJob.copy(
                        status = TransferJobEntity.STATUS_FAILED,
                        errorMessage = e.message ?: "Download failed",
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
                Result.failure(e)
            } finally {
                tempReassembled.delete()
            }
        }

    suspend fun disconnectAccount(email: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val account = dao.getAccountByEmail(email)
                ?: throw IllegalArgumentException("Account not found.")
            val allAccounts = dao.getAllAccounts()
            if (account.isPrimaryIndexHost && allAccounts.size > 1) {
                throw IllegalStateException(
                    "Drive #1 hosts the Master CSV Index. Disconnect secondary drives first before removing Drive #1.",
                )
            }
            val chunkCount = dao.countChunksOnAccount(email)
            if (chunkCount > 0) {
                throw IllegalStateException(
                    "$email still stores $chunkCount encrypted file chunk(s). Delete those files first to prevent data loss.",
                )
            }
            credentialVault.removeOAuthTokens(email)
            dao.deleteAccount(email)
        }
    }

    suspend fun clearFinishedTransferJobs() = withContext(Dispatchers.IO) {
        dao.clearFinishedTransferJobs()
    }

    suspend fun exportPlaintextCsv(): String = withContext(Dispatchers.IO) {
        CsvIndexCodec.serialize(dao.getAllNodes(), dao.getAllChunks())
    }

    suspend fun savePlaintextCsvToUri(destinationUri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val csv = exportPlaintextCsv()
            val out = context.contentResolver.openOutputStream(destinationUri)
                ?: throw IllegalStateException("Cannot write to selected export destination.")
            out.use { it.write(csv.toByteArray(Charsets.UTF_8)) }
        }
    }

    private suspend fun pullOrPushIndex(primary: LinkedAccountEntity, key: SecretKey): Boolean {
        val indexFolderName = credentialVault.getCustomCloudConfig().effectiveIndexFolderName
        val indexFolderId = primary.indexFolderId ?: withFreshToken(primary.email) { token ->
            driveClient.findOrCreateFolder(token, indexFolderName)
        }
        val remoteRef = withFreshToken(primary.email) { token ->
            driveClient.findFileInFolder(token, INDEX_CSV_ENC_FILE_NAME, indexFolderId)
        }

        if (remoteRef != null && (remoteRef.version > primary.indexRevision || dao.getAllNodes().isEmpty())) {
            val encryptedBlob = withFreshToken(primary.email) { token ->
                driveClient.downloadFileBytes(token, remoteRef.id)
            }
            if (encryptedBlob.size > 12) {
                val iv = encryptedBlob.copyOfRange(0, 12)
                val cipherBytes = encryptedBlob.copyOfRange(12, encryptedBlob.size)
                val plainCsvBytes = VaultCryptoEngine.decryptBytes(
                    cipherBytes = cipherBytes,
                    ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP),
                    key = key,
                    aad = VaultCryptoEngine.CSV_INDEX_AAD.toByteArray(Charsets.UTF_8),
                )
                val parsed = CsvIndexCodec.deserialize(plainCsvBytes.toString(Charsets.UTF_8))
                dao.replaceEntireIndex(parsed.nodes, parsed.chunks)
                dao.upsertAccount(
                    primary.copy(
                        indexFolderId = indexFolderId,
                        indexFileId = remoteRef.id,
                        indexRevision = remoteRef.version,
                        lastSyncedAt = System.currentTimeMillis(),
                    ),
                )
                return true
            }
        }

        pushCsvIndexToPrimary(key)
        return false
    }

    private suspend fun pushVaultMetaToPrimary(primary: LinkedAccountEntity, metadata: VaultMetadata) {
        val indexFolderName = credentialVault.getCustomCloudConfig().effectiveIndexFolderName
        val indexFolderId = primary.indexFolderId ?: withFreshToken(primary.email) { token ->
            driveClient.findOrCreateFolder(token, indexFolderName)
        }
        val ref = withFreshToken(primary.email) { token ->
            driveClient.uploadBytes(
                accessToken = token,
                fileName = VAULT_META_FILE_NAME,
                mimeType = "application/json",
                parentFolderId = indexFolderId,
                existingFileId = primary.vaultMetaFileId,
                bytes = metadata.toJson().toByteArray(Charsets.UTF_8),
            )
        }
        dao.upsertAccount(primary.copy(indexFolderId = indexFolderId, vaultMetaFileId = ref.id))
    }

    private suspend fun pushCsvIndexToPrimary(key: SecretKey) {
        val primary = dao.getPrimaryAccount() ?: return
        val indexFolderName = credentialVault.getCustomCloudConfig().effectiveIndexFolderName
        val indexFolderId = primary.indexFolderId ?: withFreshToken(primary.email) { token ->
            driveClient.findOrCreateFolder(token, indexFolderName)
        }
        val csvText = CsvIndexCodec.serialize(dao.getAllNodes(), dao.getAllChunks())
        val encrypted = VaultCryptoEngine.encryptBytes(
            plainBytes = csvText.toByteArray(Charsets.UTF_8),
            key = key,
            aad = VaultCryptoEngine.CSV_INDEX_AAD.toByteArray(Charsets.UTF_8),
        )
        val ivBytes = Base64.decode(encrypted.ivBase64, Base64.NO_WRAP)
        val combined = ByteArray(ivBytes.size + encrypted.cipherBytes.size)
        System.arraycopy(ivBytes, 0, combined, 0, ivBytes.size)
        System.arraycopy(encrypted.cipherBytes, 0, combined, ivBytes.size, encrypted.cipherBytes.size)

        val ref = withFreshToken(primary.email) { token ->
            driveClient.uploadBytes(
                accessToken = token,
                fileName = INDEX_CSV_ENC_FILE_NAME,
                mimeType = "application/octet-stream",
                parentFolderId = indexFolderId,
                existingFileId = primary.indexFileId,
                bytes = combined,
            )
        }
        dao.upsertAccount(
            primary.copy(
                indexFolderId = indexFolderId,
                indexFileId = ref.id,
                indexRevision = ref.version,
                lastSyncedAt = System.currentTimeMillis(),
            ),
        )
    }

    private suspend fun updateDescendantPaths(oldPrefix: String, newPrefix: String) {
        val allNodes = dao.getAllNodes()
        val prefixWithSlash = "$oldPrefix/"
        for (item in allNodes) {
            if (item.virtualPath.startsWith(prefixWithSlash)) {
                val suffix = item.virtualPath.removePrefix(oldPrefix)
                dao.updateNode(
                    item.copy(
                        virtualPath = CsvIndexCodec.normalizeVirtualPath("$newPrefix$suffix"),
                        modifiedAt = System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    private suspend fun refreshQuotasQuietly() {
        val accounts = dao.getAllAccounts()
        for (account in accounts) {
            runCatching {
                val about = withFreshToken(account.email) { token -> driveClient.fetchAbout(token) }
                dao.upsertAccount(
                    account.copy(
                        totalQuotaBytes = about.limitBytes,
                        usedQuotaBytes = about.usageBytes,
                        usedInDriveBytes = about.usageInDriveBytes,
                        lastSyncedAt = System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    private suspend fun <T> withFreshToken(email: String, block: suspend (String) -> T): T {
        val token = oauthManager.getValidAccessToken(email, forceRefresh = false)
        return try {
            block(token)
        } catch (e: DriveApiException) {
            if (e.statusCode == 401) {
                val refreshed = oauthManager.getValidAccessToken(email, forceRefresh = true)
                block(refreshed)
            } else {
                throw e
            }
        }
    }

    private fun requireMasterKey(): SecretKey =
        credentialVault.getMasterKey()
            ?: throw IllegalStateException("Vault is locked. Unlock with your Master Passphrase first.")

    private data class ContentMeta(
        val displayName: String,
        val mimeType: String,
        val sizeBytes: Long,
    )

    private fun resolveContentMeta(uri: Uri): ContentMeta? {
        val cr = context.contentResolver
        var name = "upload_${System.currentTimeMillis()}"
        var size = -1L
        cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0 && !cursor.isNull(nameIdx)) name = cursor.getString(nameIdx)
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
            }
        }
        if (size < 0L) {
            size = runCatching {
                cr.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
            }.getOrDefault(-1L)
        }
        if (size < 0L) {
            // Stream-count fallback if provider omits size
            size = runCatching {
                cr.openInputStream(uri)?.use { input ->
                    val buf = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val r = input.read(buf)
                        if (r == -1) break
                        total += r
                    }
                    total
                } ?: 0L
            }.getOrDefault(0L)
        }
        val mime = cr.getType(uri) ?: "application/octet-stream"
        return ContentMeta(name, mime, maxOf(0L, size))
    }

    companion object {
        const val POOL_FOLDER_NAME = "OmniDrive_Pool"
        const val INDEX_FOLDER_NAME = "OmniDrive_Index"
        const val INDEX_CSV_ENC_FILE_NAME = "omnidrive_index.csv.enc"
        const val VAULT_META_FILE_NAME = "omnidrive_vault.meta"
    }
}
