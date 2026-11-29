package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface OmniDriveDao {
    // Accounts
    @Query("SELECT * FROM linked_accounts ORDER BY isPrimaryIndexHost DESC, addedOrder ASC")
    fun observeAccounts(): Flow<List<LinkedAccountEntity>>

    @Query("SELECT * FROM linked_accounts ORDER BY isPrimaryIndexHost DESC, addedOrder ASC")
    suspend fun getAllAccounts(): List<LinkedAccountEntity>

    @Query("SELECT * FROM linked_accounts WHERE email = :email LIMIT 1")
    suspend fun getAccountByEmail(email: String): LinkedAccountEntity?

    @Query("SELECT * FROM linked_accounts WHERE isPrimaryIndexHost = 1 LIMIT 1")
    suspend fun getPrimaryAccount(): LinkedAccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAccount(account: LinkedAccountEntity)

    @Query("DELETE FROM linked_accounts WHERE email = :email")
    suspend fun deleteAccount(email: String)

    // Virtual filesystem nodes
    @Query("SELECT * FROM virtual_nodes ORDER BY isFolder DESC, name COLLATE NOCASE ASC")
    fun observeAllNodes(): Flow<List<VirtualNodeEntity>>

    @Query("SELECT * FROM virtual_nodes WHERE isFolder = 0 ORDER BY modifiedAt DESC LIMIT :limit")
    fun observeRecentFiles(limit: Int = 8): Flow<List<VirtualNodeEntity>>

    @Query("SELECT * FROM virtual_nodes ORDER BY isFolder DESC, virtualPath ASC")
    suspend fun getAllNodes(): List<VirtualNodeEntity>

    @Query("SELECT * FROM virtual_nodes WHERE nodeId = :nodeId LIMIT 1")
    suspend fun getNodeById(nodeId: String): VirtualNodeEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNode(node: VirtualNodeEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNodes(nodes: List<VirtualNodeEntity>)

    @Update
    suspend fun updateNode(node: VirtualNodeEntity)

    @Query("DELETE FROM virtual_nodes WHERE nodeId IN (:nodeIds)")
    suspend fun deleteNodesByIds(nodeIds: List<String>)

    @Query("DELETE FROM virtual_nodes")
    suspend fun clearAllNodes()

    // File chunks
    @Query("SELECT * FROM file_chunks ORDER BY nodeId ASC, chunkIndex ASC")
    fun observeAllChunks(): Flow<List<FileChunkEntity>>

    @Query("SELECT * FROM file_chunks ORDER BY nodeId ASC, chunkIndex ASC")
    suspend fun getAllChunks(): List<FileChunkEntity>

    @Query("SELECT * FROM file_chunks WHERE nodeId = :nodeId ORDER BY chunkIndex ASC")
    suspend fun getChunksForNode(nodeId: String): List<FileChunkEntity>

    @Query("SELECT COUNT(*) FROM file_chunks WHERE accountEmail = :email")
    suspend fun countChunksOnAccount(email: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChunks(chunks: List<FileChunkEntity>)

    @Query("DELETE FROM file_chunks")
    suspend fun clearAllChunks()

    @Transaction
    suspend fun replaceEntireIndex(nodes: List<VirtualNodeEntity>, chunks: List<FileChunkEntity>) {
        clearAllChunks()
        clearAllNodes()
        if (nodes.isNotEmpty()) upsertNodes(nodes)
        if (chunks.isNotEmpty()) upsertChunks(chunks)
    }

    // Transfer jobs
    @Query("SELECT * FROM transfer_jobs ORDER BY updatedAt DESC LIMIT 30")
    fun observeTransferJobs(): Flow<List<TransferJobEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTransferJob(job: TransferJobEntity)

    @Query("DELETE FROM transfer_jobs WHERE status IN ('COMPLETED', 'FAILED')")
    suspend fun clearFinishedTransferJobs()
}
