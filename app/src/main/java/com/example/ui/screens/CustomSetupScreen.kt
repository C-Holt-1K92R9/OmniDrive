package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.ByteFormatters
import com.example.domain.CustomCloudConfig
import com.example.domain.CustomConfigParser
import com.example.domain.OAuthBackendMode
import com.example.ui.OmniDriveUiState
import com.example.ui.theme.LocalOmniDriveColors
import com.example.ui.theme.MonoMetricStyle

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CustomSetupScreen(
    state: OmniDriveUiState,
    onClose: () -> Unit,
    onSaveConfig: (CustomCloudConfig, Boolean) -> Unit,
    onImportJsonClick: () -> Unit,
    onExportProfileClick: () -> Unit,
    onResetDefaults: () -> Unit,
    onAddTestEmail: (String) -> Unit,
    onRemoveTestEmail: (String) -> Unit,
    onLinkSpecificEmail: (String) -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onShowCopiedToast: (String) -> Unit,
) {
    BackHandler(onBack = onClose)

    val context = LocalContext.current
    val extendedColors = LocalOmniDriveColors.current
    val cfg = state.customConfig
    val isGuided = state.isGuidedOnboardingSetup

    var oauthMode by remember { mutableStateOf(cfg.oauthMode) }
    var firebaseProjectId by remember { mutableStateOf(cfg.firebaseProjectId) }
    var firebaseProjectNumber by remember { mutableStateOf(cfg.firebaseProjectNumber) }
    var firebaseAppId by remember { mutableStateOf(cfg.firebaseAppId) }
    var firebaseApiKey by remember { mutableStateOf(cfg.firebaseApiKey) }
    var clientId by remember { mutableStateOf(cfg.customOAuthClientId) }
    var clientSecret by remember { mutableStateOf(cfg.customOAuthClientSecret) }
    var reserveBytes by remember { mutableLongStateOf(cfg.effectiveReserveBytes) }
    var poolFolderName by remember { mutableStateOf(cfg.effectivePoolFolderName) }
    var indexFolderName by remember { mutableStateOf(cfg.effectiveIndexFolderName) }

    var showSecret by remember { mutableStateOf(false) }
    var showAdvancedOptions by remember { mutableStateOf(false) }
    var newTestEmail by remember { mutableStateOf("") }

    LaunchedEffect(cfg) {
        oauthMode = cfg.oauthMode
        firebaseProjectId = cfg.firebaseProjectId
        firebaseProjectNumber = cfg.firebaseProjectNumber
        firebaseAppId = cfg.firebaseAppId
        firebaseApiKey = cfg.firebaseApiKey
        clientId = cfg.customOAuthClientId
        clientSecret = cfg.customOAuthClientSecret
        reserveBytes = cfg.effectiveReserveBytes
        poolFolderName = cfg.effectivePoolFolderName
        indexFolderName = cfg.effectiveIndexFolderName
    }

    val copyToClipboard: (String, String) -> Unit = { label, value ->
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, value))
        onShowCopiedToast("Copied $label to clipboard.")
    }

    val buildDraftConfig = {
        CustomCloudConfig(
            oauthMode = oauthMode,
            firebaseProjectId = firebaseProjectId,
            firebaseProjectNumber = firebaseProjectNumber,
            firebaseAppId = firebaseAppId,
            firebaseApiKey = firebaseApiKey,
            customOAuthClientId = clientId,
            customOAuthClientSecret = clientSecret,
            testEmails = cfg.testEmails,
            perDriveReserveBytes = reserveBytes,
            poolFolderName = poolFolderName,
            indexFolderName = indexFolderName,
        )
    }

    val credentialsReady = CustomConfigParser.isValidOAuthClientId(clientId) ||
        oauthMode == OAuthBackendMode.BUILTIN_GMS

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = if (isGuided) "Guided Cloud Setup" else "Cloud & Pool Setup",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = if (isGuided) {
                                "Step 2 of 2 • Connect your own Google Cloud credentials"
                            } else {
                                "Self-hosted Google Cloud OAuth & pool preferences"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    if (!isGuided) {
                        IconButton(
                            onClick = onClose,
                            modifier = Modifier.testTag("custom_setup_back_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                            )
                        }
                    }
                },
                actions = {
                    if (isGuided) {
                        TextButton(
                            onClick = onClose,
                            modifier = Modifier.testTag("custom_setup_skip_button"),
                        ) {
                            Text("Skip for Now")
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Checklist Banner
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "Bring Your Own Google Cloud Setup",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Text(
                                text = "OmniDrive ships with zero developer credentials so your Gmail Drives, API quota, and encrypted files stay 100% under your own Google Cloud project.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.88f),
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                SetupStatusChip(label = "Vault Passphrase", done = state.vaultInitialized)
                                SetupStatusChip(label = "OAuth Credentials", done = credentialsReady)
                                SetupStatusChip(label = "Test Emails (${cfg.testEmails.size})", done = cfg.testEmails.isNotEmpty())
                            }
                        }
                    }
                }

                // STEP 1: Create Google Cloud Project & Enable Google Drive API
                item {
                    StepCard(
                        stepNumber = 1,
                        title = "Create Project & Enable Drive API",
                        subtitle = "Create a free Google Cloud (or Firebase) project, then turn on the Google Drive API.",
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    onOpenExternalUrl("https://console.cloud.google.com/projectcreate")
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("step1_create_project_button"),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Create Project")
                            }
                            FilledTonalButton(
                                onClick = {
                                    onOpenExternalUrl("https://console.cloud.google.com/apis/library/drive.googleapis.com")
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("step1_enable_drive_api_button"),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Enable Drive API")
                            }
                        }
                    }
                }

                // STEP 2: OAuth Consent Screen & Test Gmail Accounts
                item {
                    StepCard(
                        stepNumber = 2,
                        title = "Add Test Users in OAuth Consent Screen",
                        subtitle = "Choose External (Testing mode), add scopes drive.file + userinfo.email + userinfo.profile, and add every Gmail address you want to pool under Test Users.",
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = newTestEmail,
                                onValueChange = { newTestEmail = it },
                                label = { Text("Add Gmail / Test Email") },
                                placeholder = { Text("account@gmail.com") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Email,
                                    imeAction = ImeAction.Done,
                                ),
                                keyboardActions = KeyboardActions(
                                    onDone = {
                                        if (newTestEmail.isNotBlank()) {
                                            onAddTestEmail(newTestEmail)
                                            newTestEmail = ""
                                        }
                                    },
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("add_test_email_input"),
                            )
                            FilledTonalButton(
                                onClick = {
                                    onAddTestEmail(newTestEmail)
                                    newTestEmail = ""
                                },
                                enabled = newTestEmail.isNotBlank(),
                                modifier = Modifier
                                    .height(54.dp)
                                    .testTag("add_test_email_button"),
                            ) {
                                Icon(Icons.Default.Add, contentDescription = "Add test email")
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    copyToClipboard("Test Emails", cfg.testEmails.joinToString("\n"))
                                },
                                enabled = cfg.testEmails.isNotEmpty(),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("copy_all_test_emails_button"),
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Copy All (${cfg.testEmails.size})")
                            }
                            FilledTonalButton(
                                onClick = {
                                    onOpenExternalUrl("https://console.cloud.google.com/apis/credentials/consent")
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("open_consent_console_button"),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Consent Screen")
                            }
                        }

                        if (cfg.testEmails.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                cfg.testEmails.forEach { email ->
                                    val isLinked = state.accounts.any { it.email.equals(email, ignoreCase = true) }
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Text(
                                                text = email,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            if (isLinked) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.CheckCircle,
                                                        contentDescription = "Linked",
                                                        tint = extendedColors.healthyStatus,
                                                        modifier = Modifier.size(16.dp),
                                                    )
                                                    Text(
                                                        text = "Linked",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = extendedColors.healthyStatus,
                                                    )
                                                }
                                            } else {
                                                FilledTonalButton(
                                                    onClick = {
                                                        onSaveConfig(buildDraftConfig(), false)
                                                        onLinkSpecificEmail(email)
                                                    },
                                                    enabled = !state.isLinkingAccount && credentialsReady,
                                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                                    modifier = Modifier.testTag("link_test_email_$email"),
                                                ) {
                                                    Text("Link", style = MaterialTheme.typography.labelMedium)
                                                }
                                            }
                                            IconButton(
                                                onClick = { onRemoveTestEmail(email) },
                                                modifier = Modifier.testTag("remove_test_email_$email"),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.DeleteOutline,
                                                    contentDescription = "Remove $email",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // STEP 3: Create Desktop OAuth Client & Import/Enter Credentials
                item {
                    StepCard(
                        stepNumber = 3,
                        title = "Create Desktop OAuth Client & Enter Credentials",
                        subtitle = "In Google Cloud Credentials, tap Create Credentials → OAuth client ID → Application type: Desktop app. Download the JSON and import it below (or paste your Client ID & Secret).",
                    ) {
                        OutlinedButton(
                            onClick = {
                                onOpenExternalUrl("https://console.cloud.google.com/apis/credentials")
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("open_gcp_credentials_button"),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Open Google Cloud Credentials Console")
                        }

                        FilledTonalButton(
                            onClick = onImportJsonClick,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("import_cloud_json_button"),
                        ) {
                            Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Import client_secret_*.json or google-services.json")
                        }

                        OutlinedTextField(
                            value = firebaseProjectId,
                            onValueChange = { firebaseProjectId = it },
                            label = { Text("Google Cloud / Firebase Project ID") },
                            placeholder = { Text("e.g. my-omnidrive-vault") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("custom_project_id_input"),
                        )

                        OutlinedTextField(
                            value = clientId,
                            onValueChange = { clientId = it },
                            label = { Text("OAuth 2.0 Client ID (Desktop App)") },
                            placeholder = { Text("123456-abc.apps.googleusercontent.com") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("custom_client_id_input"),
                        )

                        OutlinedTextField(
                            value = clientSecret,
                            onValueChange = { clientSecret = it },
                            label = { Text("OAuth 2.0 Client Secret (Keystore encrypted)") },
                            placeholder = { Text("Included in Desktop OAuth JSON") },
                            singleLine = true,
                            visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showSecret = !showSecret }) {
                                    Icon(
                                        imageVector = if (showSecret) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = "Toggle client secret visibility",
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("custom_client_secret_input"),
                        )

                        TextButton(
                            onClick = { showAdvancedOptions = !showAdvancedOptions },
                            modifier = Modifier.testTag("toggle_firebase_extras_button"),
                        ) {
                            Icon(
                                imageVector = if (showAdvancedOptions) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                if (showAdvancedOptions) "Hide Optional Firebase & Advanced Auth" else "Optional Firebase Metadata & Advanced Auth",
                            )
                        }

                        AnimatedVisibility(visible = showAdvancedOptions) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    FilterChip(
                                        selected = oauthMode == OAuthBackendMode.CUSTOM_OAUTH_PKCE,
                                        onClick = { oauthMode = OAuthBackendMode.CUSTOM_OAUTH_PKCE },
                                        label = { Text("Desktop OAuth PKCE") },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("mode_custom_oauth_chip"),
                                    )
                                    FilterChip(
                                        selected = oauthMode == OAuthBackendMode.BUILTIN_GMS,
                                        onClick = { oauthMode = OAuthBackendMode.BUILTIN_GMS },
                                        label = { Text("Play Services (Self-Build)") },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("mode_builtin_gms_chip"),
                                    )
                                }
                                OutlinedTextField(
                                    value = firebaseProjectNumber,
                                    onValueChange = { firebaseProjectNumber = it },
                                    label = { Text("Firebase Project Number (Optional)") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = firebaseAppId,
                                    onValueChange = { firebaseAppId = it },
                                    label = { Text("Firebase Mobile App ID (Optional)") },
                                    placeholder = { Text("1:123456:android:abcdef") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = firebaseApiKey,
                                    onValueChange = { firebaseApiKey = it },
                                    label = { Text("Firebase API Key (Optional • Keystore encrypted)") },
                                    singleLine = true,
                                    visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }

                // STEP 4: Storage Reserve & Drive Folder Names
                item {
                    StepCard(
                        stepNumber = 4,
                        title = "Per-Drive Free Reserve & Cloud Folders",
                        subtitle = "Keep at least ${ByteFormatters.formatBytes(reserveBytes)} free on every Gmail Drive so every Google account stays functional (plus Drive #1's CSV index).",
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            CustomCloudConfig.RESERVE_PRESET_OPTIONS_BYTES.forEach { (label, bytes) ->
                                FilterChip(
                                    selected = reserveBytes == bytes,
                                    onClick = { reserveBytes = bytes },
                                    label = { Text(label) },
                                    modifier = Modifier.testTag("reserve_preset_$label"),
                                )
                            }
                        }

                        OutlinedTextField(
                            value = poolFolderName,
                            onValueChange = { poolFolderName = it },
                            label = { Text("Encrypted Chunks Folder Name (each Drive)") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pool_folder_name_input"),
                        )

                        OutlinedTextField(
                            value = indexFolderName,
                            onValueChange = { indexFolderName = it },
                            label = { Text("CSV Master Index Folder Name (Drive #1)") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("index_folder_name_input"),
                        )
                    }
                }

                // Primary Save & Continue CTA
                item {
                    Button(
                        onClick = { onSaveConfig(buildDraftConfig(), true) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("save_custom_setup_button"),
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            if (isGuided) "Save Credentials & Enter OmniDrive" else "Save Configuration",
                        )
                    }
                }

                // App Identity & Profile Utilities Card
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
                                    imageVector = Icons.Default.Key,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = "APK Identity & Profile Backup",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }

                            IdentityCopyRow(
                                label = "Package Name",
                                value = state.appIdentity.packageName,
                                onCopy = { copyToClipboard("Package Name", state.appIdentity.packageName) },
                            )
                            IdentityCopyRow(
                                label = "APK SHA-1",
                                value = state.appIdentity.signingSha1,
                                onCopy = { copyToClipboard("APK SHA-1", state.appIdentity.signingSha1) },
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = onExportProfileClick,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("export_custom_profile_button"),
                                ) {
                                    Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Export Profile")
                                }
                                OutlinedButton(
                                    onClick = onResetDefaults,
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("reset_custom_setup_button"),
                                ) {
                                    Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Reset")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StepCard(
    stepNumber: Int,
    title: String,
    subtitle: String,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stepNumber.toString(),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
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
            content()
        }
    }
}

@Composable
private fun SetupStatusChip(
    label: String,
    done: Boolean,
) {
    val extendedColors = LocalOmniDriveColors.current
    Surface(
        shape = RoundedCornerShape(100.dp),
        color = if (done) {
            extendedColors.healthyStatus.copy(alpha = 0.16f)
        } else {
            MaterialTheme.colorScheme.surface.copy(alpha = 0.8f)
        },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (done) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = extendedColors.healthyStatus,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (done) extendedColors.healthyStatus else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun IdentityCopyRow(
    label: String,
    value: String,
    onCopy: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = value,
                    style = MonoMetricStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onCopy) {
                Icon(
                    imageVector = Icons.Default.ContentCopy,
                    contentDescription = "Copy $label",
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
