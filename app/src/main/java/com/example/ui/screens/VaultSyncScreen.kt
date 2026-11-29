package com.example.ui.screens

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.TransferJobEntity
import com.example.domain.ByteFormatters
import com.example.domain.OAuthBackendMode
import com.example.ui.OmniDriveUiState
import com.example.ui.theme.LocalOmniDriveColors
import com.example.ui.theme.MonoMetricStyle

@Composable
fun VaultSyncScreen(
    state: OmniDriveUiState,
    onSyncIndexNow: () -> Unit,
    onInspectCsvClick: () -> Unit,
    onDismissCsvPreview: () -> Unit,
    onExportCsvClick: () -> Unit,
    onLockVaultClick: () -> Unit,
    onClearFinishedTransfers: () -> Unit,
    onOpenCustomSetupClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val primary = state.accounts.firstOrNull { it.isPrimaryIndexHost }
    val extendedColors = LocalOmniDriveColors.current

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Column {
                    Text(
                        text = "Vault, Transfers & Sync",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Cross-platform CSV index & end-to-end AES-256-GCM encryption",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Custom Cloud / Firebase / Test Emails Setup Card
            item {
                val cfg = state.customConfig
                val isCustom = cfg.oauthMode == OAuthBackendMode.CUSTOM_OAUTH_PKCE
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Tune,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Custom Cloud, Firebase & Pool Setup",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "Configure your own Firebase / Google Cloud OAuth, test Gmail list, reserve floor & Drive folders.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                SyncStatRow(
                                    "OAuth Backend",
                                    when {
                                        isCustom && cfg.isCustomOAuthReady -> "Custom OAuth (PKCE Ready)"
                                        isCustom -> "Custom OAuth (Setup Needed)"
                                        else -> "Play Services (Self-Build)"
                                    },
                                )
                                SyncStatRow(
                                    "Project ID",
                                    cfg.firebaseProjectId.ifBlank { "Not configured yet" },
                                )
                                SyncStatRow(
                                    "Saved Test Emails",
                                    "${cfg.testEmails.size} account(s)",
                                )
                                SyncStatRow(
                                    "Per-Drive Reserve",
                                    ByteFormatters.formatBytes(cfg.effectiveReserveBytes),
                                )
                            }
                        }

                        FilledTonalButton(
                            onClick = onOpenCustomSetupClick,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("vault_open_custom_setup_button"),
                        ) {
                            Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Configure Custom Firebase, OAuth & Emails")
                        }
                    }
                }
            }

            // Cross-Platform CSV Master Index Card
            item {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.CloudSync,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Master CSV Index (Cross-Platform Sync)",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = primary?.let { "Hosted on Drive #1: ${it.email}" }
                                        ?: "Link Drive #1 to enable cloud CSV indexing",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                SyncStatRow("Drive File", "OmniDrive_Index/omnidrive_index.csv.enc")
                                SyncStatRow("Revision", primary?.indexRevision?.takeIf { it > 0L }?.let { "v$it" } ?: "Local only")
                                SyncStatRow("Indexed Entries", "${state.allNodes.size} nodes • ${state.allChunks.size} chunks")
                                SyncStatRow("Last Synced", ByteFormatters.formatRelativeTime(state.poolSummary.lastSyncedAt))
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = onSyncIndexNow,
                                enabled = !state.isSyncing && primary != null,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("vault_sync_now_button"),
                            ) {
                                if (state.isSyncing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                }
                                Text("Sync Now")
                            }
                            FilledTonalButton(
                                onClick = onInspectCsvClick,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("vault_inspect_csv_button"),
                            ) {
                                Icon(Icons.Default.TableChart, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Inspect CSV")
                            }
                        }

                        OutlinedButton(
                            onClick = onExportCsvClick,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("vault_export_csv_button"),
                        ) {
                            Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Export Portable RFC-4180 CSV Snapshot")
                        }
                    }
                }
            }

            // Vault Encryption Card
            item {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    tonalElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Security,
                                contentDescription = null,
                                tint = extendedColors.healthyStatus,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Encryption Vault Active",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "AES-256-GCM • PBKDF2-HMAC-SHA256 (600,000 iterations) • Android Keystore wrapped",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = onLockVaultClick,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("vault_lock_button"),
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Lock Vault & Clear Cached Key")
                        }
                    }
                }
            }

            // Transfers Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Chunked Transfers",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (state.transferJobs.any {
                            it.status == TransferJobEntity.STATUS_COMPLETED || it.status == TransferJobEntity.STATUS_FAILED
                        }
                    ) {
                        TextButton(
                            onClick = onClearFinishedTransfers,
                            modifier = Modifier.testTag("transfers_clear_finished_button"),
                        ) {
                            Text("Clear Finished")
                        }
                    }
                }
            }

            if (state.transferJobs.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "No transfers yet. Uploads and multi-drive chunk reassembly downloads appear here with live Drive progress.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(18.dp),
                        )
                    }
                }
            } else {
                items(state.transferJobs, key = { it.jobId }) { job ->
                    TransferJobCard(job = job)
                }
            }
        }
    }

    // CSV Preview Dialog
    state.csvPreviewText?.let { csv ->
        AlertDialog(
            onDismissRequest = onDismissCsvPreview,
            title = { Text("Master CSV Index Preview") },
            text = {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                ) {
                    Text(
                        text = csv,
                        style = MonoMetricStyle,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState())
                            .padding(12.dp),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissCsvPreview) { Text("Close") }
            },
        )
    }
}

@Composable
private fun TransferJobCard(job: TransferJobEntity) {
    val extendedColors = LocalOmniDriveColors.current
    val isUpload = job.direction == TransferJobEntity.DIR_UPLOAD
    val isCompleted = job.status == TransferJobEntity.STATUS_COMPLETED
    val isFailed = job.status == TransferJobEntity.STATUS_FAILED
    val progress = if (job.totalBytes > 0L) {
        (job.bytesProcessed.toFloat() / job.totalBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("transfer_job_${job.jobId}"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = when {
                        isCompleted -> Icons.Default.CheckCircle
                        isFailed -> Icons.Default.ErrorOutline
                        isUpload -> Icons.Default.CloudUpload
                        else -> Icons.Default.CloudDownload
                    },
                    contentDescription = null,
                    tint = when {
                        isCompleted -> extendedColors.healthyStatus
                        isFailed -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.primary
                    },
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = job.fileName,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${job.status} • Chunk ${job.completedChunks}/${job.totalChunks} • ${job.activeDriveEmail}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = ByteFormatters.formatBytes(job.totalBytes),
                    style = MonoMetricStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (!isCompleted && !isFailed) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                )
            }

            if (!job.errorMessage.isNullOrBlank()) {
                Text(
                    text = job.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun SyncStatRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            style = MonoMetricStyle,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
