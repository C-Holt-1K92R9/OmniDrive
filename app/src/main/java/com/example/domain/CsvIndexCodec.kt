package com.example.domain

import com.example.data.local.FileChunkEntity
import com.example.data.local.VirtualNodeEntity

data class ParsedIndexSnapshot(
    val nodes: List<VirtualNodeEntity>,
    val chunks: List<FileChunkEntity>,
)

/**
 * RFC-4180 CSV encoder/decoder for OmniDrive's portable cross-platform master index
 * stored encrypted on Drive #1 (OmniDrive_Index/omnidrive_index.csv.enc).
 */
object CsvIndexCodec {
    private val HEADER = listOf(
        "record_type",
        "node_id",
        "parent_id",
        "virtual_path",
        "name",
        "mime_type",
        "original_size",
        "encrypted_size",
        "sha256",
        "created_at",
        "modified_at",
        "chunk_index",
        "total_chunks",
        "chunk_plain_size",
        "chunk_encrypted_size",
        "chunk_sha256",
        "iv_base64",
        "account_email",
        "drive_file_id",
    )

    fun serialize(nodes: List<VirtualNodeEntity>, chunks: List<FileChunkEntity>): String {
        val sb = StringBuilder()
        sb.append(HEADER.joinToString(",")).append("\n")

        val chunksByNode = chunks.groupBy { it.nodeId }
        val sortedNodes = nodes.sortedWith(compareBy<VirtualNodeEntity> { !it.isFolder }.thenBy { it.virtualPath })

        for (node in sortedNodes) {
            if (node.isFolder) {
                val row = listOf(
                    "FOLDER",
                    node.nodeId,
                    node.parentId.orEmpty(),
                    normalizeVirtualPath(node.virtualPath),
                    node.name,
                    "inode/directory",
                    "0",
                    "0",
                    "",
                    node.createdAt.toString(),
                    node.modifiedAt.toString(),
                    "0",
                    "0",
                    "0",
                    "0",
                    "",
                    "",
                    "",
                    "",
                )
                sb.append(row.joinToString(",") { escapeCsvCell(it) }).append("\n")
            } else {
                val nodeChunks = chunksByNode[node.nodeId].orEmpty().sortedBy { it.chunkIndex }
                for (chunk in nodeChunks) {
                    val row = listOf(
                        "CHUNK",
                        node.nodeId,
                        node.parentId.orEmpty(),
                        normalizeVirtualPath(node.virtualPath),
                        node.name,
                        node.mimeType,
                        node.originalSizeBytes.toString(),
                        node.encryptedTotalBytes.toString(),
                        node.sha256Checksum,
                        node.createdAt.toString(),
                        node.modifiedAt.toString(),
                        chunk.chunkIndex.toString(),
                        chunk.totalChunks.toString(),
                        chunk.plainSizeBytes.toString(),
                        chunk.encryptedSizeBytes.toString(),
                        chunk.sha256Chunk,
                        chunk.ivBase64,
                        chunk.accountEmail,
                        chunk.driveFileId,
                    )
                    sb.append(row.joinToString(",") { escapeCsvCell(it) }).append("\n")
                }
            }
        }
        return sb.toString()
    }

    fun deserialize(csvText: String): ParsedIndexSnapshot {
        val lines = parseCsvRecords(csvText)
        if (lines.isEmpty()) return ParsedIndexSnapshot(emptyList(), emptyList())

        val nodesMap = LinkedHashMap<String, VirtualNodeEntity>()
        val chunksList = mutableListOf<FileChunkEntity>()

        for (i in 1 until lines.size) {
            val cols = lines[i]
            if (cols.size < 19) continue
            val recordType = cols[0].trim()
            val nodeId = cols[1].trim()
            if (nodeId.isEmpty()) continue
            val parentId = cols[2].trim().ifEmpty { null }
            val virtualPath = normalizeVirtualPath(cols[3])
            val name = sanitizeFileName(cols[4])
            val mimeType = cols[5].ifEmpty { "application/octet-stream" }
            val originalSize = cols[6].toLongOrNull() ?: 0L
            val encryptedTotalSize = cols[7].toLongOrNull() ?: 0L
            val sha256 = cols[8]
            val createdAt = cols[9].toLongOrNull() ?: System.currentTimeMillis()
            val modifiedAt = cols[10].toLongOrNull() ?: createdAt

            when (recordType) {
                "FOLDER" -> {
                    nodesMap[nodeId] = VirtualNodeEntity(
                        nodeId = nodeId,
                        parentId = parentId,
                        name = name,
                        virtualPath = virtualPath,
                        isFolder = true,
                        mimeType = "inode/directory",
                        originalSizeBytes = 0L,
                        encryptedTotalBytes = 0L,
                        sha256Checksum = "",
                        chunkCount = 0,
                        createdAt = createdAt,
                        modifiedAt = modifiedAt,
                    )
                }
                "CHUNK" -> {
                    val chunkIndex = cols[11].toIntOrNull() ?: 0
                    val totalChunks = cols[12].toIntOrNull() ?: 1
                    val chunkPlainSize = cols[13].toLongOrNull() ?: 0L
                    val chunkEncryptedSize = cols[14].toLongOrNull() ?: 0L
                    val chunkSha256 = cols[15]
                    val ivBase64 = cols[16]
                    val accountEmail = cols[17].trim()
                    val driveFileId = cols[18].trim()

                    if (!nodesMap.containsKey(nodeId)) {
                        nodesMap[nodeId] = VirtualNodeEntity(
                            nodeId = nodeId,
                            parentId = parentId,
                            name = name,
                            virtualPath = virtualPath,
                            isFolder = false,
                            mimeType = mimeType,
                            originalSizeBytes = originalSize,
                            encryptedTotalBytes = encryptedTotalSize,
                            sha256Checksum = sha256,
                            chunkCount = totalChunks,
                            createdAt = createdAt,
                            modifiedAt = modifiedAt,
                        )
                    }
                    chunksList.add(
                        FileChunkEntity(
                            chunkId = "${nodeId}_$chunkIndex",
                            nodeId = nodeId,
                            chunkIndex = chunkIndex,
                            totalChunks = totalChunks,
                            plainSizeBytes = chunkPlainSize,
                            encryptedSizeBytes = chunkEncryptedSize,
                            ivBase64 = ivBase64,
                            accountEmail = accountEmail,
                            driveFileId = driveFileId,
                            sha256Chunk = chunkSha256,
                        ),
                    )
                }
            }
        }

        return ParsedIndexSnapshot(
            nodes = nodesMap.values.toList(),
            chunks = chunksList,
        )
    }

    fun normalizeVirtualPath(rawPath: String): String {
        val segments = rawPath.replace('\\', '/')
            .split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "." && it != ".." && !it.contains('\u0000') }
        return if (segments.isEmpty()) "/" else "/" + segments.joinToString("/")
    }

    fun sanitizeFileName(rawName: String): String {
        val cleaned = rawName.replace('/', '_')
            .replace('\\', '_')
            .replace('\u0000', '_')
            .trim()
        return if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") "untitled" else cleaned
    }

    private fun escapeCsvCell(value: String): String {
        val safeValue = value.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ')
        val needsQuoting = safeValue.contains(',') || safeValue.contains('"') || safeValue.startsWith(" ") || safeValue.endsWith(" ")
        return if (needsQuoting) {
            "\"${safeValue.replace("\"", "\"\"")}\""
        } else {
            safeValue
        }
    }

    private fun parseCsvRecords(input: String): List<List<String>> {
        val records = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0

        while (i < input.length) {
            val c = input[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < input.length && input[i + 1] == '"') {
                        field.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(c)
                }
            } else {
                when (c) {
                    '"' -> inQuotes = true
                    ',' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                    }
                    '\n' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                        if (currentRow.any { it.isNotEmpty() }) {
                            records.add(currentRow.toList())
                        }
                        currentRow.clear()
                    }
                    '\r' -> Unit
                    else -> field.append(c)
                }
            }
            i++
        }

        if (field.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(field.toString())
            if (currentRow.any { it.isNotEmpty() }) {
                records.add(currentRow.toList())
            }
        }
        return records
    }
}
