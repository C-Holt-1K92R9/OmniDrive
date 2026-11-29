package com.example.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLink
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import com.example.data.local.LinkedAccountEntity
import com.example.domain.ByteFormatters
import com.example.domain.IndexReserveHealth
import com.example.domain.StoragePoolAllocator
import com.example.ui.OmniDriveUiState
import com.example.ui.components.AccountLinkingStatusBanner
import com.example.ui.theme.LocalOmniDriveColors
import com.example.ui.theme.MonoMetricStyle

@Composable
fun DrivesScreen(
    state: OmniDriveUiState,
    onLinkNewAccountClick: () -> Unit,
    onRefreshQuotasClick: () -> Unit,
    onReauthorizeAccount: (String) -> Unit,
    onDisconnectAccount: (String) -> Unit,
    onOpenCustomSetupClick: () -> Unit,
    onCancelLinking: () -> Unit,
    onDismissLinkError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extendedColors = LocalOmniDriveColors.current
    val reserveBytes = state.customConfig.effectiveReserveBytes
    val reserveLabel = ByteFormatters.formatBytes(reserveBytes)
    var accountToDisconnect by remember { mutableStateOf<LinkedAccountEntity?>(null) }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Connected Gmail Drives",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Unlimited accounts • Combined into one encrypted pool",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onOpenCustomSetupClick,
                            modifier = Modifier.testTag("drives_custom_setup_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Tune,
                                contentDescription = "Custom Firebase & OAuth Setup",
                            )
                        }
                        IconButton(
                            onClick = onRefreshQuotasClick,
                            enabled = !state.isSyncing && state.accounts.isNotEmpty(),
                            modifier = Modifier.testTag("drives_refresh_button"),
                        ) {
                            if (state.isSyncing) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = stringResource(R.string.action_refresh),
                                )
                            }
                        }
                    }
                }
            }

            item {
                Button(
                    onClick = onLinkNewAccountClick,
                    enabled = !state.isLinkingAccount,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("drives_link_new_account_button"),
                ) {
                    if (state.isLinkingAccount) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Connecting Google Drive…")
                    } else {
                        Icon(Icons.Default.AddLink, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            if (state.accounts.isEmpty()) "Link Primary Gmail Drive (#1)" else "Link Another Gmail Drive",
                        )
                    }
                }
            }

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

            // Smart-Fit & Reserve Policy Explanation Banner
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        Text(
                            text = "Smart-Fit Allocation: Secondary Drives fill first so Drive #1 keeps generous room. At least $reserveLabel is strictly kept free on every linked Drive so each Gmail account stays functional (plus Drive #1's encrypted CSV index). Oversized files automatically split across Drives.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }

            if (state.accounts.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.CloudDone,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(40.dp),
                            )
                            Text(
                                text = "Ready to link your Gmail accounts",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Tap the button above to authorize your first Gmail account via Google OAuth 2.0, then add as many additional accounts as you need.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(state.accounts, key = { _, acc -> acc.email }) { index, account ->
                    val sliceColor = extendedColors.driveSlices[index % extendedColors.driveSlices.size]
                    val snapshot = account.toCapacitySnapshot(reserveBytes)
                    val chunksHosted = state.allChunks.count { it.accountEmail.equals(account.email, ignoreCase = true) }
                    val usedFraction = if (account.totalQuotaBytes > 0L) {
                        (account.usedQuotaBytes.toFloat() / account.totalQuotaBytes.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }

                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        tonalElevation = if (account.isPrimaryIndexHost) 3.dp else 1.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("drive_card_${account.email}"),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(sliceColor.copy(alpha = 0.18f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clip(CircleShape)
                                            .background(sliceColor),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = account.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (account.isPrimaryIndexHost) {
                                            Surface(
                                                color = MaterialTheme.colorScheme.primaryContainer,
                                                shape = RoundedCornerShape(8.dp),
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.Star,
                                                        contentDescription = stringResource(R.string.cd_primary_drive),
                                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                        modifier = Modifier.size(11.dp),
                                                    )
                                                    Text(
                                                        text = "Drive #1 • Index",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    Text(
                                        text = account.email,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(
                                    onClick = { onReauthorizeAccount(account.email) },
                                    modifier = Modifier.testTag("reauth_drive_${account.email}"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Refresh,
                                        contentDescription = "Re-authorize ${account.email}",
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                IconButton(
                                    onClick = { accountToDisconnect = account },
                                    modifier = Modifier.testTag("disconnect_drive_${account.email}"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteOutline,
                                        contentDescription = "Disconnect ${account.email}",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            LinearProgressIndicator(
                                progress = { usedFraction },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = sliceColor,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            )

                            val isBreached = snapshot.reserveHealth == IndexReserveHealth.BREACHED
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "${ByteFormatters.formatBytes(account.usedQuotaBytes)} / ${ByteFormatters.formatBytes(account.totalQuotaBytes)}",
                                    style = MonoMetricStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "${ByteFormatters.formatBytes(snapshot.usableFreeBytes)} usable",
                                    style = MonoMetricStyle,
                                    color = if (isBreached) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "$chunksHosted encrypted chunk(s) stored",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = when {
                                        isBreached -> "Below $reserveLabel floor • Paused"
                                        account.isPrimaryIndexHost -> "Reserve: $reserveLabel (Index + Gmail)"
                                        else -> "Reserve: $reserveLabel (Gmail safe)"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isBreached) MaterialTheme.colorScheme.error else extendedColors.indexReserve,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    accountToDisconnect?.let { account ->
        AlertDialog(
            onDismissRequest = { accountToDisconnect = null },
            title = { Text("Disconnect ${account.email}?") },
            text = {
                Text(
                    if (account.isPrimaryIndexHost) {
                        "This is Drive #1 (Primary CSV Index Host). You can only disconnect it after removing all secondary drives and ensuring no active chunks remain."
                    } else {
                        "OmniDrive will revoke local OAuth tokens for this account. Disconnect is safely blocked if active encrypted chunks are still hosted here."
                    },
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDisconnectAccount(account.email)
                        accountToDisconnect = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_disconnect_drive_button"),
                ) {
                    Text("Disconnect")
                }
            },
            dismissButton = {
                TextButton(onClick = { accountToDisconnect = null }) { Text("Cancel") }
            },
        )
    }
}
