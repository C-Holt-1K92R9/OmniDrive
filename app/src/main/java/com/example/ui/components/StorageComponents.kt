package com.example.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Splitscreen
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.LinkedAccountEntity
import com.example.domain.ByteFormatters
import com.example.domain.CustomCloudConfig
import com.example.domain.IndexReserveHealth
import com.example.domain.OAuthBackendMode
import com.example.domain.StoragePoolAllocator
import com.example.ui.theme.LocalOmniDriveColors
import com.example.ui.theme.MonoMetricStyle

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SegmentedPoolCapacityBar(
    accounts: List<LinkedAccountEntity>,
    totalQuotaBytes: Long,
    perDriveReserveBytes: Long = StoragePoolAllocator.PER_DRIVE_RESERVE_BYTES,
    modifier: Modifier = Modifier,
) {
    val extendedColors = LocalOmniDriveColors.current
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val safeTotal = maxOf(1L, totalQuotaBytes)

    val animatedFractions = accounts.map { account ->
        val target = (account.usedQuotaBytes.toFloat() / safeTotal.toFloat()).coerceIn(0f, 1f)
        val animated by animateFloatAsState(
            targetValue = target,
            animationSpec = spring(stiffness = Spring.StiffnessLow),
            label = "drive_slice_${account.email}",
        )
        animated
    }

    val totalReserveBytes = accounts.size.toLong() * perDriveReserveBytes
    val targetReserve = if (accounts.isNotEmpty()) {
        (totalReserveBytes.toFloat() / safeTotal.toFloat()).coerceIn(0.03f, 0.45f)
    } else {
        0f
    }
    val reserveFraction by animateFloatAsState(
        targetValue = targetReserve,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "per_drive_reserve_slice",
    )

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(16.dp)
                .clip(RoundedCornerShape(8.dp)),
        ) {
            drawRoundRect(
                color = trackColor,
                size = size,
                cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
            )
            var currentX = 0f
            val gapPx = 2.dp.toPx()

            animatedFractions.forEachIndexed { idx, fraction ->
                val sliceWidth = (size.width * fraction).coerceAtMost(size.width - currentX)
                if (sliceWidth > 1f) {
                    val color = extendedColors.driveSlices[idx % extendedColors.driveSlices.size]
                    drawRect(
                        color = color,
                        topLeft = Offset(currentX, 0f),
                        size = Size((sliceWidth - gapPx).coerceAtLeast(2f), size.height),
                    )
                    currentX += sliceWidth
                }
            }

            if (reserveFraction > 0f) {
                val reserveWidth = (size.width * reserveFraction).coerceAtLeast(8.dp.toPx())
                val startX = (size.width - reserveWidth).coerceAtLeast(currentX)
                drawRect(
                    color = extendedColors.indexReserve,
                    topLeft = Offset(startX, 0f),
                    size = Size(size.width - startX, size.height),
                )
            }
        }

        if (accounts.isNotEmpty()) {
            Spacer(modifier = Modifier.height(12.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                accounts.forEachIndexed { idx, account ->
                    val dotColor = extendedColors.driveSlices[idx % extendedColors.driveSlices.size]
                    LegendDot(
                        color = dotColor,
                        label = account.email.substringBefore("@"),
                        value = ByteFormatters.formatBytes(account.usedQuotaBytes),
                    )
                }
                if (accounts.isNotEmpty()) {
                    LegendDot(
                        color = extendedColors.indexReserve,
                        label = "Safe Reserve (${ByteFormatters.formatBytes(perDriveReserveBytes)} × ${accounts.size})",
                        value = ByteFormatters.formatBytes(totalReserveBytes),
                    )
                }
            }
        }
    }
}

@Composable
private fun LegendDot(
    color: Color,
    label: String,
    value: String,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = value,
            style = MonoMetricStyle,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
fun ReserveHealthPill(
    health: IndexReserveHealth,
    perDriveReserveBytes: Long = StoragePoolAllocator.PER_DRIVE_RESERVE_BYTES,
    modifier: Modifier = Modifier,
) {
    val extendedColors = LocalOmniDriveColors.current
    val reserveStr = ByteFormatters.formatBytes(perDriveReserveBytes)
    val (bg, fg, icon, text) = when (health) {
        IndexReserveHealth.HEALTHY -> Quad(
            extendedColors.healthyStatus.copy(alpha = 0.14f),
            extendedColors.healthyStatus,
            Icons.Default.Shield,
            "$reserveStr/Drive Protected",
        )
        IndexReserveHealth.TIGHT -> Quad(
            extendedColors.indexReserve.copy(alpha = 0.16f),
            extendedColors.indexReserve,
            Icons.Default.Warning,
            "Drive Headroom Tight",
        )
        IndexReserveHealth.BREACHED -> Quad(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            Icons.Default.Warning,
            "Drive Below $reserveStr Floor",
        )
    }

    Surface(
        color = bg,
        shape = RoundedCornerShape(100.dp),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                color = fg,
            )
        }
    }
}

@Composable
fun FileTypeBadge(
    isFolder: Boolean,
    mimeType: String,
    modifier: Modifier = Modifier,
) {
    val (icon, containerColor, contentColor) = when {
        isFolder -> Triple(
            Icons.Default.Folder,
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
        )
        mimeType.startsWith("image/") -> Triple(
            Icons.Default.Image,
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
        )
        mimeType.startsWith("video/") -> Triple(
            Icons.Default.Movie,
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
        )
        mimeType.startsWith("audio/") -> Triple(
            Icons.Default.AudioFile,
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
        )
        mimeType.contains("pdf") || mimeType.contains("document") || mimeType.startsWith("text/") -> Triple(
            Icons.Default.Description,
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
        )
        mimeType.contains("zip") || mimeType.contains("tar") || mimeType.contains("compressed") -> Triple(
            Icons.Default.FolderZip,
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
        )
        else -> Triple(
            Icons.Default.InsertDriveFile,
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    Box(
        modifier = modifier
            .size(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
fun ChunkEncryptionPill(
    chunkCount: Int,
    modifier: Modifier = Modifier,
) {
    val isSplit = chunkCount > 1
    Surface(
        color = if (isSplit) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        shape = RoundedCornerShape(8.dp),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = if (isSplit) Icons.Default.Splitscreen else Icons.Default.Lock,
                contentDescription = stringResource(R.string.cd_encrypted_badge),
                tint = if (isSplit) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(12.dp),
            )
            Text(
                text = if (isSplit) "$chunkCount Chunks" else "AES-256",
                style = MaterialTheme.typography.labelSmall,
                color = if (isSplit) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LinkAccountMethodSheet(
    customConfig: CustomCloudConfig,
    linkedEmails: Set<String>,
    onDismiss: () -> Unit,
    onChooseOrAddAccountClick: () -> Unit,
    onQuickAuthorizeClick: () -> Unit,
    onCustomPkceSignInClick: (String?) -> Unit,
    onOpenCustomSetupClick: () -> Unit,
) {
    val isCustomMode = customConfig.oauthMode == OAuthBackendMode.CUSTOM_OAUTH_PKCE
    val reserveStr = ByteFormatters.formatBytes(customConfig.effectiveReserveBytes)
    val unlinkedTestEmails = customConfig.testEmails.filterNot { email ->
        linkedEmails.any { it.equals(email, ignoreCase = true) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Link a Gmail Drive Account",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = if (isCustomMode) {
                    val proj = customConfig.firebaseProjectId.ifBlank { "Your Custom Project" }
                    "Using Custom OAuth PKCE ($proj). Every linked Drive automatically keeps $reserveStr free so Gmail stays functional."
                } else {
                    "Connect as many Gmail accounts as you like. Every linked Drive keeps at least $reserveStr free so Gmail stays functional, and Drive #1 hosts the encrypted CSV index."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (unlinkedTestEmails.isNotEmpty()) {
                Text(
                    text = "Quick-Link Saved Test Emails",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    unlinkedTestEmails.forEach { email ->
                        AssistChip(
                            onClick = {
                                onDismiss()
                                onCustomPkceSignInClick(email)
                            },
                            label = { Text(email, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            if (isCustomMode) {
                if (customConfig.isCustomOAuthReady) {
                    LinkOptionCard(
                        icon = Icons.Default.Language,
                        title = "Sign In with Your Google Cloud OAuth (Recommended)",
                        subtitle = "Opens Google sign-in using your own Desktop OAuth Client ID with PKCE & automatic token refresh.",
                        testTag = "oauth_custom_pkce_option",
                        onClick = {
                            onDismiss()
                            onCustomPkceSignInClick(null)
                        },
                    )
                } else {
                    LinkOptionCard(
                        icon = Icons.Default.Tune,
                        title = "Complete Google Cloud Credentials Setup First",
                        subtitle = "No OAuth credentials configured yet. Follow the 4-step guide to add your own Desktop OAuth Client ID.",
                        testTag = "oauth_custom_pkce_option",
                        onClick = {
                            onDismiss()
                            onOpenCustomSetupClick()
                        },
                    )
                }
            } else {
                LinkOptionCard(
                    icon = Icons.Default.AccountCircle,
                    title = "Choose or Add Gmail Account (Self-Build Play Services)",
                    subtitle = "Requires compiling OmniDrive from source with your own google-services.json.",
                    testTag = "oauth_device_account_option",
                    onClick = {
                        onDismiss()
                        onChooseOrAddAccountClick()
                    },
                )
                LinkOptionCard(
                    icon = Icons.Default.Shield,
                    title = "Quick Google Drive Authorization",
                    subtitle = "Authorize directly via Google Play Services.",
                    testTag = "oauth_quick_gms_option",
                    onClick = {
                        onDismiss()
                        onQuickAuthorizeClick()
                    },
                )
            }

            LinkOptionCard(
                icon = Icons.Default.Tune,
                title = "Open Guided Cloud, OAuth & Test Emails Setup",
                subtitle = "Import client_secret_*.json or google-services.json, manage test users, or adjust per-drive reserve.",
                testTag = "oauth_open_custom_setup_option",
                onClick = {
                    onDismiss()
                    onOpenCustomSetupClick()
                },
            )
        }
    }
}

@Composable
private fun LinkOptionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    testTag: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
