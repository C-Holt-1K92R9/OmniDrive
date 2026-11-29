package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.FileChunkEntity
import com.example.data.local.VirtualNodeEntity
import com.example.domain.ByteFormatters
import com.example.ui.FileSortMode
import com.example.ui.OmniDriveUiState
import com.example.ui.components.ChunkEncryptionPill
import com.example.ui.components.FileTypeBadge
import com.example.ui.theme.MonoMetricStyle

@Composable
fun FilesScreen(
    state: OmniDriveUiState,
    onOpenFolder: (String?) -> Unit,
    onNavigateUp: () -> Boolean,
    onSearchQueryChange: (String) -> Unit,
    onSortModeChange: (FileSortMode) -> Unit,
    onToggleViewMode: () -> Unit,
    onInspectNode: (String?) -> Unit,
    onRequestDownload: (VirtualNodeEntity) -> Unit,
    onRenameNode: (String, String) -> Unit,
    onMoveNode: (String, String?) -> Unit,
    onDeleteNode: (String) -> Unit,
    onUploadAnyFileClick: () -> Unit,
    onUploadMediaClick: () -> Unit,
    onNewFolderClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Handle Android Back button inside nested folders seamlessly
    BackHandler(enabled = state.currentFolderId != null) {
        onNavigateUp()
    }

    var sortMenuExpanded by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<VirtualNodeEntity?>(null) }
    var moveTarget by remember { mutableStateOf<VirtualNodeEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<VirtualNodeEntity?>(null) }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .widthIn(max = 840.dp)
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            // Header + controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Unified File System",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box {
                        IconButton(
                            onClick = { sortMenuExpanded = true },
                            modifier = Modifier.testTag("files_sort_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Sort,
                                contentDescription = stringResource(R.string.cd_sort_files),
                            )
                        }
                        DropdownMenu(
                            expanded = sortMenuExpanded,
                            onDismissRequest = { sortMenuExpanded = false },
                        ) {
                            FileSortMode.entries.forEach { mode ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (mode == state.sortMode) "✓ ${mode.label}" else mode.label,
                                        )
                                    },
                                    onClick = {
                                        sortMenuExpanded = false
                                        onSortModeChange(mode)
                                    },
                                )
                            }
                        }
                    }
                    IconButton(
                        onClick = onToggleViewMode,
                        modifier = Modifier.testTag("files_toggle_view_button"),
                    ) {
                        Icon(
                            imageVector = if (state.isGridView) {
                                Icons.AutoMirrored.Filled.ViewList
                            } else {
                                Icons.Default.GridView
                            },
                            contentDescription = stringResource(R.string.cd_toggle_view),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Search bar
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = { Text("Search across all pooled Drives…") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                leadingIcon = {
                    Icon(Icons.Default.Search, contentDescription = stringResource(R.string.cd_search))
                },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchQueryChange("") }) {
                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cd_clear_search))
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("files_search_input"),
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Breadcrumb bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                state.breadcrumbs.forEachIndexed { idx, crumb ->
                    val isLast = idx == state.breadcrumbs.lastIndex
                    Surface(
                        color = if (isLast) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onOpenFolder(crumb.folderId) }
                            .testTag("breadcrumb_$idx"),
                    ) {
                        Text(
                            text = crumb.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isLast) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                    if (!isLast) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Inline action strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = onUploadAnyFileClick,
                    enabled = state.accounts.isNotEmpty(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("files_upload_any_button"),
                ) {
                    Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Upload File")
                }
                FilledTonalButton(
                    onClick = onUploadMediaClick,
                    enabled = state.accounts.isNotEmpty(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("files_upload_media_button"),
                ) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Media")
                }
                OutlinedButton(
                    onClick = onNewFolderClick,
                    enabled = state.accounts.isNotEmpty(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("files_new_folder_button"),
                ) {
                    Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Folder")
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (state.visibleNodes.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(24.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.FolderOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(48.dp),
                        )
                        Text(
                            text = if (state.searchQuery.isNotBlank()) {
                                "No matches for \"${state.searchQuery}\""
                            } else if (state.accounts.isEmpty()) {
                                "Link a Gmail Drive first"
                            } else {
                                "This folder is empty"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (state.accounts.isEmpty()) {
                                "Go to the Drives tab to connect your first Gmail account and initialize your pooled file system."
                            } else {
                                "Upload any file or create subfolders. Large files automatically split across connected Drives and recombine on download."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else if (state.isGridView) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 156.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 84.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    items(state.visibleNodes, key = { it.nodeId }) { node ->
                        FileGridTile(
                            node = node,
                            onClick = {
                                if (node.isFolder) onOpenFolder(node.nodeId) else onInspectNode(node.nodeId)
                            },
                            onMoreClick = { onInspectNode(node.nodeId) },
                        )
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 84.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    items(state.visibleNodes, key = { it.nodeId }) { node ->
                        FileListRow(
                            node = node,
                            onClick = {
                                if (node.isFolder) onOpenFolder(node.nodeId) else onInspectNode(node.nodeId)
                            },
                            onMoreClick = { onInspectNode(node.nodeId) },
                        )
                    }
                }
            }
        }
    }

    // File / Folder Inspector Bottom Sheet
    val inspected = state.inspectedNode
    if (inspected != null) {
        NodeInspectorSheet(
            node = inspected,
            chunks = state.inspectedChunks,
            onDismiss = { onInspectNode(null) },
            onDownload = { onRequestDownload(inspected) },
            onRename = {
                onInspectNode(null)
                renameTarget = inspected
            },
            onMove = {
                onInspectNode(null)
                moveTarget = inspected
            },
            onDelete = {
                onInspectNode(null)
                deleteTarget = inspected
            },
        )
    }

    // Rename Dialog
    renameTarget?.let { target ->
        var editedName by remember(target.nodeId) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename ${if (target.isFolder) "Folder" else "File"}") },
            text = {
                OutlinedTextField(
                    value = editedName,
                    onValueChange = { editedName = it },
                    label = { Text("New name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rename_node_input"),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRenameNode(target.nodeId, editedName)
                        renameTarget = null
                    },
                    enabled = editedName.isNotBlank(),
                    modifier = Modifier.testTag("confirm_rename_button"),
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            },
        )
    }

    // Move Dialog
    moveTarget?.let { target ->
        var selectedDestinationId by remember(target.nodeId) { mutableStateOf(target.parentId) }
        val candidateFolders = state.availableFoldersForMove.filter { folder ->
            folder.nodeId != target.nodeId &&
                (!target.isFolder || !folder.virtualPath.startsWith("${target.virtualPath}/"))
        }
        AlertDialog(
            onDismissRequest = { moveTarget = null },
            title = { Text("Move \"${target.name}\"") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { selectedDestinationId = null }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = selectedDestinationId == null,
                            onClick = { selectedDestinationId = null },
                        )
                        Text("Pool Root (/)", style = MaterialTheme.typography.bodyMedium)
                    }
                    candidateFolders.forEach { folder ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { selectedDestinationId = folder.nodeId }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = selectedDestinationId == folder.nodeId,
                                onClick = { selectedDestinationId = folder.nodeId },
                            )
                            Text(
                                text = folder.virtualPath,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onMoveNode(target.nodeId, selectedDestinationId)
                        moveTarget = null
                    },
                    modifier = Modifier.testTag("confirm_move_button"),
                ) {
                    Text("Move Here")
                }
            },
            dismissButton = {
                TextButton(onClick = { moveTarget = null }) { Text("Cancel") }
            },
        )
    }

    // Delete Confirmation Dialog
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete \"${target.name}\"?") },
            text = {
                Text(
                    if (target.isFolder) {
                        "This removes the folder and deletes all encrypted file chunks inside it across your connected Gmail Drives, then updates Drive #1's CSV index."
                    } else {
                        "This permanently deletes all ${target.chunkCount} encrypted chunk(s) from your linked Gmail Drive(s) and updates the CSV master index."
                    },
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteNode(target.nodeId)
                        deleteTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_delete_button"),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun FileListRow(
    node: VirtualNodeEntity,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("node_row_${node.nodeId}"),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FileTypeBadge(isFolder = node.isFolder, mimeType = node.mimeType)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = node.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = if (node.isFolder) {
                        "Folder • Updated ${ByteFormatters.formatRelativeTime(node.modifiedAt)}"
                    } else {
                        "${ByteFormatters.formatBytes(node.originalSizeBytes)} • ${ByteFormatters.formatRelativeTime(node.modifiedAt)}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!node.isFolder) {
                ChunkEncryptionPill(chunkCount = node.chunkCount)
            }
            IconButton(
                onClick = onMoreClick,
                modifier = Modifier.testTag("node_more_${node.nodeId}"),
            ) {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = stringResource(R.string.cd_file_options),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun FileGridTile(
    node: VirtualNodeEntity,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag("node_grid_${node.nodeId}"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                FileTypeBadge(isFolder = node.isFolder, mimeType = node.mimeType)
                IconButton(
                    onClick = onMoreClick,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = stringResource(R.string.cd_file_options),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Text(
                text = node.name,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (node.isFolder) {
                Text(
                    text = "Folder",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = ByteFormatters.formatBytes(node.originalSizeBytes),
                        style = MonoMetricStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ChunkEncryptionPill(chunkCount = node.chunkCount)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NodeInspectorSheet(
    node: VirtualNodeEntity,
    chunks: List<FileChunkEntity>,
    onDismiss: () -> Unit,
    onDownload: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FileTypeBadge(isFolder = node.isFolder, mimeType = node.mimeType)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = node.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = node.virtualPath,
                        style = MonoMetricStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (!node.isFolder) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        MetaLine("Original Size", ByteFormatters.formatBytes(node.originalSizeBytes))
                        MetaLine("Encrypted Size", ByteFormatters.formatBytes(node.encryptedTotalBytes))
                        MetaLine("Cipher", "AES-256-GCM (Verified)")
                        if (node.sha256Checksum.isNotBlank()) {
                            MetaLine("SHA-256", "${node.sha256Checksum.take(16)}…")
                        }
                    }
                }

                Text(
                    text = "Drive Chunk Map (${chunks.size} ${if (chunks.size == 1) "Whole Object" else "Chunks"})",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                chunks.forEach { chunk ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Chunk #${chunk.chunkIndex + 1} of ${chunk.totalChunks} • ${chunk.accountEmail}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "Drive ID: ${chunk.driveFileId.take(18)}…",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = ByteFormatters.formatBytes(chunk.plainSizeBytes),
                                style = MonoMetricStyle,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }

                Button(
                    onClick = onDownload,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("inspector_download_button"),
                ) {
                    Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        if (chunks.size > 1) "Download & Recombine (${chunks.size} Chunks)" else "Download & Decrypt",
                    )
                }
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onRename,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("inspector_rename_button"),
                ) {
                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Rename")
                }
                OutlinedButton(
                    onClick = onMove,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("inspector_move_button"),
                ) {
                    Icon(Icons.AutoMirrored.Filled.DriveFileMove, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Move")
                }
                OutlinedButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("inspector_delete_button"),
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Delete")
                }
            }
        }
    }
}

@Composable
private fun MetaLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MonoMetricStyle,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
