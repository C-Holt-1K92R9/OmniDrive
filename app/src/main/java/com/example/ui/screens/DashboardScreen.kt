package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Splitscreen
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.VirtualNodeEntity
import com.example.domain.ByteFormatters
import com.example.domain.IndexReserveHealth
import com.example.domain.StoragePoolAllocator
import com.example.ui.OmniDriveUiState
import com.example.ui.components.AccountLinkingStatusBanner
import com.example.ui.components.ChunkEncryptionPill
import com.example.ui.components.FileTypeBadge
import com.example.ui.components.ReserveHealthPill
import com.example.ui.components.SegmentedPoolCapacityBar
import com.example.ui.theme.MonoHeroMetricStyle
import com.example.ui.theme.MonoMetricStyle

@Composable
fun DashboardScreen(
    state: OmniDriveUiState,
    onLinkAccountClick: () -> Unit,
    onUploadClick: () -> Unit,
    onNewFolderClick: () -> Unit,
    onSyncNowClick: () -> Unit,
    onOpenFilesClick: () -> Unit,
    onOpenDrivesClick: () -> Unit,
    onInspectFileClick: (VirtualNodeEntity) -> Unit,
    onCancelLinking: () -> Unit,
    onDismissLinkError: () -> Unit,
    onOpenCustomSetupClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val summary = state.poolSummary
    val reserveBytes = state.customConfig.effectiveReserveBytes
    val reserveLabel = ByteFormatters.formatBytes(reserveBytes)
    val lowestHeadroomAccount = state.accounts.minByOrNull { maxOf(0L, it.totalQuotaBytes - it.usedQuotaBytes) }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Top bar header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text(
                            text = "OmniDrive Pool",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (summary.driveCount == 0) {
                                "Link your first Gmail Drive to begin pooling"
                            } else {
                                "${summary.driveCount} Gmail Drive(s) unified • Last sync ${ByteFormatters.formatRelativeTime(summary.lastSyncedAt)}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = onSyncNowClick,
                        enabled = !state.isSyncing && summary.driveCount > 0,
                        modifier = Modifier.testTag("dashboard_sync_button"),
                    ) {
                        if (state.isSyncing) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = stringResource(R.string.action_sync_index),
                            )
                        }
                    }
                }
            }

            // Live linking progress or persistent linking error banner
            if (state.isLinkingAccount || !state.lastLinkError.isNullOrBlank()) {
                item {
                    AccountLinkingStatusBanner(
                        isLinkingAccount = state.isLinkingAccount,
                        linkingStatusText = state.linkingStatusText,
                        lastLinkError = state.lastLinkError,
                        onCancelLinking = onCancelLinking,
                        onDismissLinkError = onDismissLinkError,
                        onOpenSetup = onOpenCustomSetupClick,
                    )
                }
            }

            // Hero Storage Pool Card
            item {
                val heroBrush = Brush.linearGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                        MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                )
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    tonalElevation = 3.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .background(heroBrush)
                            .padding(20.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top,
                        ) {
                            Column {
                                Text(
                                    text = "AVAILABLE USABLE POOL",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = ByteFormatters.formatBytes(summary.totalUsableFreeBytes),
                                    style = MonoHeroMetricStyle,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.testTag("dashboard_usable_free_text"),
                                )
                            }
                            Surface(
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalAlignment = Alignment.End,
                                ) {
                                    Text(
                                        text = "Total Capacity",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = ByteFormatters.formatBytes(summary.totalQuotaBytes),
                                        style = MonoMetricStyle,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(18.dp))

                        if (state.accounts.isEmpty()) {
                            Surface(
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.75f),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CloudQueue,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(34.dp),
                                    )
                                    Text(
                                        text = "No Gmail Drives linked yet",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = "Connect your first Gmail account to host the encrypted CSV index, then add more Gmail accounts to expand your single storage pool. At least 1 GB is kept free on every linked Drive so Gmail always stays functional.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Button(
                                        onClick = onLinkAccountClick,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("dashboard_empty_link_button"),
                                    ) {
                                        Icon(Icons.Default.AddLink, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Link Primary Gmail Drive")
                                    }
                                }
                            }
                        } else {
                            SegmentedPoolCapacityBar(
                                accounts = state.accounts,
                                totalQuotaBytes = summary.totalQuotaBytes,
                                perDriveReserveBytes = reserveBytes,
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Used: ${ByteFormatters.formatBytes(summary.totalUsedBytes)} (${ByteFormatters.formatPercent(summary.totalUsedBytes, summary.totalQuotaBytes)}%)",
                                    style = MonoMetricStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                ReserveHealthPill(
                                    health = summary.poolReserveHealth,
                                    perDriveReserveBytes = reserveBytes,
                                )
                            }
                        }
                    }
                }
            }

            // Quick Actions Grid
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    QuickActionTile(
                        icon = Icons.Default.CloudUpload,
                        label = "Upload",
                        enabled = state.accounts.isNotEmpty(),
                        testTag = "quick_action_upload",
                        onClick = onUploadClick,
                        modifier = Modifier.weight(1f),
                    )
                    QuickActionTile(
                        icon = Icons.Default.CreateNewFolder,
                        label = "Folder",
                        enabled = state.accounts.isNotEmpty(),
                        testTag = "quick_action_folder",
                        onClick = onNewFolderClick,
                        modifier = Modifier.weight(1f),
                    )
                    QuickActionTile(
                        icon = Icons.Default.AddLink,
                        label = "Add Drive",
                        enabled = !state.isLinkingAccount,
                        testTag = "quick_action_link_drive",
                        onClick = onLinkAccountClick,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Per-Drive Safe Reserve Protection Card
            if (state.accounts.isNotEmpty()) {
                item {
                    val minActualFree = lowestHeadroomAccount?.let {
                        maxOf(0L, it.totalQuotaBytes - it.usedQuotaBytes)
                    } ?: 0L
                    val reserveRatio = (minActualFree.toFloat() / reserveBytes.toFloat())
                        .coerceIn(0f, 1f)
                    val isBreached = summary.poolReserveHealth == IndexReserveHealth.BREACHED

                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = if (isBreached) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        tonalElevation = 1.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .clickable(onClick = onOpenDrivesClick),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Shield,
                                    contentDescription = null,
                                    tint = if (isBreached) {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    },
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "$reserveLabel Per-Drive Safe Reserve",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (isBreached) {
                                            MaterialTheme.colorScheme.onErrorContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    )
                                    Text(
                                        text = if (isBreached && summary.breachedDriveEmails.isNotEmpty()) {
                                            "Below $reserveLabel: ${summary.breachedDriveEmails.joinToString(", ")}"
                                        } else {
                                            "${ByteFormatters.formatBytes(summary.totalReserveProtectedBytes)} locked across ${summary.driveCount} Drive(s)"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (isBreached) {
                                            MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    text = "${ByteFormatters.formatBytes(minActualFree)} min free",
                                    style = MonoMetricStyle,
                                    color = if (isBreached) {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                )
                            }
                            LinearProgressIndicator(
                                progress = { reserveRatio },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp)),
                                color = if (isBreached) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            )
                            Text(
                                text = if (isBreached) {
                                    "One or more Drives fell below the $reserveLabel safe floor. Regular uploads to affected Drives are paused until space is freed so Gmail stays functional."
                                } else {
                                    "At least $reserveLabel is strictly kept free on every linked Gmail Drive so each Google account stays functional—plus Drive #1's encrypted CSV index."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isBreached) {
                                    MaterialTheme.colorScheme.onErrorContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
            }

            // Pool Metrics Strip
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MetricMiniCard(
                        icon = Icons.Default.Storage,
                        value = summary.totalFilesCount.toString(),
                        label = "Encrypted Files",
                        modifier = Modifier.weight(1f),
                    )
                    MetricMiniCard(
                        icon = Icons.Default.FolderCopy,
                        value = summary.totalFoldersCount.toString(),
                        label = "Folders",
                        modifier = Modifier.weight(1f),
                    )
                    MetricMiniCard(
                        icon = Icons.Default.Splitscreen,
                        value = summary.multiDriveChunkedFilesCount.toString(),
                        label = "Multi-Drive Split",
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Recent Files Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Recent Files",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (state.recentFiles.isNotEmpty()) {
                        FilledTonalButton(
                            onClick = onOpenFilesClick,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("dashboard_browse_all_button"),
                        ) {
                            Text("Browse Pool")
                        }
                    }
                }
            }

            if (state.recentFiles.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "Your unified pool is ready",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Uploaded files are AES-256-GCM encrypted and placed using Smart Fit—or automatically chunked across linked Drives if larger than any single Drive.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(state.recentFiles, key = { it.nodeId }) { file ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onInspectFileClick(file) }
                            .testTag("recent_file_${file.nodeId}"),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            FileTypeBadge(isFolder = false, mimeType = file.mimeType)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = file.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "${ByteFormatters.formatBytes(file.originalSizeBytes)} • ${file.virtualPath}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            ChunkEncryptionPill(chunkCount = file.chunkCount)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickActionTile(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (enabled) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f)
        },
        modifier = modifier
            .height(78.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (enabled) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                },
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                },
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun MetricMiniCard(
    icon: ImageVector,
    value: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = value,
                style = MonoHeroMetricStyle.copy(fontSize = MaterialTheme.typography.titleLarge.fontSize),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
