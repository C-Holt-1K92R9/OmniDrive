package com.example.ui

import android.accounts.AccountManager
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.components.LinkAccountMethodSheet
import com.example.ui.screens.CustomSetupScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.DrivesScreen
import com.example.ui.screens.FilesScreen
import com.example.ui.screens.VaultGateScreen
import com.example.ui.screens.VaultSyncScreen
import kotlinx.coroutines.launch

private data class NavItemSpec(
    val destination: OmniDestination,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
)

private val TopNavItems = listOf(
    NavItemSpec(
        destination = OmniDestination.DASHBOARD,
        labelRes = R.string.nav_dashboard,
        selectedIcon = Icons.Filled.Dashboard,
        unselectedIcon = Icons.Outlined.Dashboard,
        testTag = "nav_tab_dashboard",
    ),
    NavItemSpec(
        destination = OmniDestination.FILES,
        labelRes = R.string.nav_files,
        selectedIcon = Icons.Filled.Folder,
        unselectedIcon = Icons.Outlined.Folder,
        testTag = "nav_tab_files",
    ),
    NavItemSpec(
        destination = OmniDestination.DRIVES,
        labelRes = R.string.nav_drives,
        selectedIcon = Icons.Filled.Cloud,
        unselectedIcon = Icons.Filled.CloudQueue,
        testTag = "nav_tab_drives",
    ),
    NavItemSpec(
        destination = OmniDestination.VAULT,
        labelRes = R.string.nav_vault,
        selectedIcon = Icons.Filled.Shield,
        unselectedIcon = Icons.Outlined.Shield,
        testTag = "nav_tab_vault",
    ),
)

@Composable
fun OmniDriveApp(viewModel: OmniDriveViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val uiScope = androidx.compose.runtime.rememberCoroutineScope()

    var showLinkMethodSheet by remember { mutableStateOf(false) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }

    // Zero-permission Android Storage Access Framework & Photo Picker launchers
    val pickAnyFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.uploadFileFromUri(uri)
        }
    }

    val pickVisualMediaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            viewModel.uploadFileFromUri(uri)
        }
    }

    val createDownloadDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*"),
    ) { uri ->
        viewModel.executePendingDownloadToUri(uri)
    }

    val exportCsvDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        if (uri != null) {
            viewModel.exportCsvToUri(uri)
        }
    }

    val importCustomJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.importCustomConfigFromUri(uri)
        }
    }

    val exportCustomProfileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            viewModel.exportSafeCustomProfileToUri(uri)
        }
    }

    // Native Android Google Account picker + Play Services Drive authorization resolution
    val gmsAuthResolutionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { activityResult ->
        viewModel.onGmsAuthorizationActivityResult(activityResult.data)
    }

    val activity = context as? android.app.Activity

    val accountPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { activityResult ->
        val selectedEmail = activityResult.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
        if (!selectedEmail.isNullOrBlank()) {
            viewModel.authorizeDriveSmart(selectedEmail, activity)
        }
    }

    val openInAppAuthTab: (String) -> Unit = { url ->
        val parsed = runCatching { Uri.parse(url) }.getOrNull()
        val host = parsed?.host?.lowercase().orEmpty()
        if (parsed != null && parsed.scheme == "https" && host == "accounts.google.com") {
            val launchedCustomTab = if (activity != null) {
                runCatching {
                    CustomTabsIntent.Builder()
                        .setShowTitle(true)
                        .build()
                        .launchUrl(activity, parsed)
                    true
                }.getOrDefault(false)
            } else {
                false
            }
            if (!launchedCustomTab) {
                runCatching {
                    val intent = Intent(Intent.ACTION_VIEW, parsed).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                }.onFailure {
                    uiScope.launch {
                        snackbarHostState.showSnackbar("No browser found to open Google sign-in.")
                    }
                }
            }
        }
    }

    val openSafeHttpsUrl: (String) -> Unit = { url ->
        val parsed = runCatching { Uri.parse(url) }.getOrNull()
        val host = parsed?.host?.lowercase().orEmpty()
        val isTrustedGoogleHost = parsed?.scheme == "https" && (
            host == "accounts.google.com" ||
                host == "console.cloud.google.com" ||
                host == "console.firebase.google.com"
            )
        if (isTrustedGoogleHost && parsed != null) {
            runCatching {
                val intent = Intent(Intent.ACTION_VIEW, parsed).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }.onFailure {
                uiScope.launch {
                    snackbarHostState.showSnackbar("No browser found to open Google Cloud Console.")
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is UiEvent.Snackbar -> {
                    snackbarHostState.showSnackbar(event.message)
                }
                is UiEvent.LaunchGmsResolution -> {
                    gmsAuthResolutionLauncher.launch(
                        IntentSenderRequest.Builder(event.intentSender).build(),
                    )
                }
                is UiEvent.LaunchCreateDocumentForDownload -> {
                    createDownloadDocLauncher.launch(event.fileName)
                }
                is UiEvent.OpenInAppAuthUrl -> {
                    openInAppAuthTab(event.url)
                }
                is UiEvent.OpenExternalUrl -> {
                    openSafeHttpsUrl(event.url)
                }
            }
        }
    }

    val launchDeviceAccountPicker = {
        val intent = AccountManager.newChooseAccountIntent(
            null,
            null,
            arrayOf("com.google"),
            null,
            null,
            null,
            null,
        )
        accountPickerLauncher.launch(intent)
    }

    if (state.showCustomSetup) {
        Box(modifier = Modifier.fillMaxSize()) {
            CustomSetupScreen(
                state = state,
                onClose = viewModel::closeCustomSetup,
                onSaveConfig = { cfg, closeAfterSave ->
                    viewModel.saveCustomConfig(cfg, closeAfterSave)
                },
                onImportJsonClick = {
                    importCustomJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                },
                onExportProfileClick = {
                    exportCustomProfileLauncher.launch("omnidrive_custom_profile.json")
                },
                onResetDefaults = viewModel::resetCustomConfig,
                onOpenExternalUrl = openSafeHttpsUrl,
                onShowCopiedToast = { msg ->
                    uiScope.launch { snackbarHostState.showSnackbar(msg) }
                },
            )
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(androidx.compose.ui.Alignment.BottomCenter)
                    .padding(bottom = 16.dp),
            )
        }
    } else if (!state.vaultUnlocked) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
        ) { innerPadding ->
            Box(modifier = Modifier.padding(innerPadding)) {
                VaultGateScreen(
                    state = state,
                    onInitializeVault = viewModel::initializeVault,
                    onUnlockVault = viewModel::unlockVault,
                    onLinkPrimaryDriveClick = { showLinkMethodSheet = true },
                    onOpenCustomSetupClick = { viewModel.openCustomSetup(guided = false) },
                )
            }
        }
    } else {
        // Return to Dashboard from secondary tabs on system Back
        BackHandler(enabled = state.selectedDestination != OmniDestination.DASHBOARD && state.currentFolderId == null) {
            viewModel.selectDestination(OmniDestination.DASHBOARD)
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavigationRail = maxWidth >= 600.dp

            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = {
                    SnackbarHost(snackbarHostState) { data ->
                        Snackbar(
                            snackbarData = data,
                            containerColor = MaterialTheme.colorScheme.inverseSurface,
                            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                        )
                    }
                },
                bottomBar = {
                    if (!useNavigationRail) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ) {
                            TopNavItems.forEach { item ->
                                val selected = state.selectedDestination == item.destination
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { viewModel.selectDestination(item.destination) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                            contentDescription = stringResource(item.labelRes),
                                        )
                                    },
                                    label = { Text(stringResource(item.labelRes)) },
                                    modifier = Modifier.testTag(item.testTag),
                                )
                            }
                        }
                    }
                },
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    if (useNavigationRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxHeight(),
                        ) {
                            TopNavItems.forEach { item ->
                                val selected = state.selectedDestination == item.destination
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { viewModel.selectDestination(item.destination) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                            contentDescription = stringResource(item.labelRes),
                                        )
                                    },
                                    label = { Text(stringResource(item.labelRes)) },
                                    modifier = Modifier.testTag(item.testTag),
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        when (state.selectedDestination) {
                            OmniDestination.DASHBOARD -> DashboardScreen(
                                state = state,
                                onLinkAccountClick = { showLinkMethodSheet = true },
                                onUploadClick = { pickAnyFileLauncher.launch(arrayOf("*/*")) },
                                onNewFolderClick = {
                                    newFolderName = ""
                                    showNewFolderDialog = true
                                },
                                onSyncNowClick = viewModel::syncPoolAndIndex,
                                onOpenFilesClick = { viewModel.selectDestination(OmniDestination.FILES) },
                                onOpenDrivesClick = { viewModel.selectDestination(OmniDestination.DRIVES) },
                                onInspectFileClick = { file ->
                                    viewModel.selectDestination(OmniDestination.FILES)
                                    viewModel.inspectNode(file.nodeId)
                                },
                                onCancelLinking = viewModel::cancelAccountLinking,
                                onDismissLinkError = viewModel::dismissLinkError,
                                onOpenCustomSetupClick = { viewModel.openCustomSetup(guided = false) },
                            )

                            OmniDestination.FILES -> FilesScreen(
                                state = state,
                                onOpenFolder = viewModel::openFolder,
                                onNavigateUp = viewModel::navigateUpDirectory,
                                onSearchQueryChange = viewModel::setSearchQuery,
                                onSortModeChange = viewModel::setSortMode,
                                onToggleViewMode = viewModel::toggleViewMode,
                                onInspectNode = viewModel::inspectNode,
                                onRequestDownload = viewModel::requestDownloadNode,
                                onRenameNode = viewModel::renameNode,
                                onMoveNode = viewModel::moveNode,
                                onDeleteNode = viewModel::deleteNode,
                                onUploadAnyFileClick = { pickAnyFileLauncher.launch(arrayOf("*/*")) },
                                onUploadMediaClick = {
                                    pickVisualMediaLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
                                    )
                                },
                                onNewFolderClick = {
                                    newFolderName = ""
                                    showNewFolderDialog = true
                                },
                            )

                            OmniDestination.DRIVES -> DrivesScreen(
                                state = state,
                                onLinkNewAccountClick = { showLinkMethodSheet = true },
                                onRefreshQuotasClick = viewModel::syncPoolAndIndex,
                                onReauthorizeAccount = { email ->
                                    viewModel.authorizeDriveSmart(email, activity)
                                },
                                onDisconnectAccount = viewModel::disconnectAccount,
                                onOpenCustomSetupClick = { viewModel.openCustomSetup(guided = false) },
                                onCancelLinking = viewModel::cancelAccountLinking,
                                onDismissLinkError = viewModel::dismissLinkError,
                            )

                            OmniDestination.VAULT -> VaultSyncScreen(
                                state = state,
                                onSyncIndexNow = viewModel::syncPoolAndIndex,
                                onInspectCsvClick = viewModel::loadCsvIndexPreview,
                                onDismissCsvPreview = viewModel::dismissCsvIndexPreview,
                                onExportCsvClick = { exportCsvDocLauncher.launch("omnidrive_index.csv") },
                                onLockVaultClick = viewModel::lockVault,
                                onClearFinishedTransfers = viewModel::clearFinishedTransfers,
                                onOpenCustomSetupClick = { viewModel.openCustomSetup(guided = false) },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showLinkMethodSheet) {
        LinkAccountMethodSheet(
            customConfig = state.customConfig,
            onDismiss = { showLinkMethodSheet = false },
            onChooseOrAddAccountClick = launchDeviceAccountPicker,
            onQuickAuthorizeClick = { viewModel.authorizeDeviceGoogleAccount(null, activity) },
            onCustomPkceSignInClick = { hintEmail ->
                viewModel.authorizeDriveSmart(hintEmail, activity)
            },
            onOpenCustomSetupClick = { viewModel.openCustomSetup(guided = false) },
        )
    }

    if (showNewFolderDialog) {
        AlertDialog(
            onDismissRequest = { showNewFolderDialog = false },
            title = { Text("Create Virtual Folder") },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it },
                    label = { Text("Folder name") },
                    placeholder = { Text("e.g. Backups, Media, Projects") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("new_folder_name_input"),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.createFolder(newFolderName)
                        showNewFolderDialog = false
                    },
                    enabled = newFolderName.isNotBlank(),
                    modifier = Modifier.testTag("confirm_new_folder_button"),
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewFolderDialog = false }) { Text("Cancel") }
            },
        )
    }
}
