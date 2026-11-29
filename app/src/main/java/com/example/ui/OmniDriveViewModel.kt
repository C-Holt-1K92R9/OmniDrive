package com.example.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.crypto.KeystoreCredentialVault
import com.example.crypto.OAuthTokenBundle
import com.example.data.local.FileChunkEntity
import com.example.data.local.LinkedAccountEntity
import com.example.data.local.OmniDriveDatabase
import com.example.data.local.TransferJobEntity
import com.example.data.local.VirtualNodeEntity
import com.example.data.remote.GoogleDriveClient
import com.example.data.remote.GoogleOAuthManager
import com.example.data.repository.OmniDriveRepository
import com.example.domain.AppIdentityHelper
import com.example.domain.AppIdentityInfo
import com.example.domain.ByteFormatters
import com.example.domain.CustomCloudConfig
import com.example.domain.CustomConfigParser
import com.example.domain.IndexReserveHealth
import com.example.domain.OAuthBackendMode
import com.example.domain.StoragePoolAllocator
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class OmniDestination {
    DASHBOARD,
    FILES,
    DRIVES,
    VAULT,
}

enum class FileSortMode(val label: String) {
    NAME_ASC("Name (A-Z)"),
    DATE_DESC("Newest"),
    SIZE_DESC("Largest"),
    TYPE("Type"),
}

data class PoolSummary(
    val totalQuotaBytes: Long = 0L,
    val totalUsedBytes: Long = 0L,
    val totalUsableFreeBytes: Long = 0L,
    val totalReserveProtectedBytes: Long = 0L,
    val primaryActualFreeBytes: Long = 0L,
    val poolReserveHealth: IndexReserveHealth = IndexReserveHealth.HEALTHY,
    val breachedDriveEmails: List<String> = emptyList(),
    val driveCount: Int = 0,
    val totalFilesCount: Int = 0,
    val totalFoldersCount: Int = 0,
    val multiDriveChunkedFilesCount: Int = 0,
    val lastSyncedAt: Long = 0L,
)

data class BreadcrumbItem(
    val folderId: String?,
    val label: String,
)

data class OmniDriveUiState(
    val vaultInitialized: Boolean = false,
    val vaultUnlocked: Boolean = false,
    val vaultBusy: Boolean = false,
    val vaultError: String? = null,
    val selectedDestination: OmniDestination = OmniDestination.DASHBOARD,
    val accounts: List<LinkedAccountEntity> = emptyList(),
    val allNodes: List<VirtualNodeEntity> = emptyList(),
    val allChunks: List<FileChunkEntity> = emptyList(),
    val recentFiles: List<VirtualNodeEntity> = emptyList(),
    val transferJobs: List<TransferJobEntity> = emptyList(),
    val poolSummary: PoolSummary = PoolSummary(),
    val currentFolderId: String? = null,
    val breadcrumbs: List<BreadcrumbItem> = listOf(BreadcrumbItem(null, "Pool Root")),
    val visibleNodes: List<VirtualNodeEntity> = emptyList(),
    val searchQuery: String = "",
    val sortMode: FileSortMode = FileSortMode.NAME_ASC,
    val isGridView: Boolean = false,
    val inspectedNodeId: String? = null,
    val isSyncing: Boolean = false,
    val isLinkingAccount: Boolean = false,
    val linkingStatusText: String? = null,
    val lastLinkError: String? = null,
    val csvPreviewText: String? = null,
    val pendingDownloadNode: VirtualNodeEntity? = null,
    val customConfig: CustomCloudConfig = CustomCloudConfig(),
    val appIdentity: AppIdentityInfo = AppIdentityInfo("com.aistudio.omnidrive.vkmzqp", ""),
    val showCustomSetup: Boolean = false,
    val isGuidedOnboardingSetup: Boolean = false,
) {
    val inspectedNode: VirtualNodeEntity?
        get() = inspectedNodeId?.let { id -> allNodes.firstOrNull { it.nodeId == id } }

    val inspectedChunks: List<FileChunkEntity>
        get() = inspectedNodeId?.let { id ->
            allChunks.filter { it.nodeId == id }.sortedBy { it.chunkIndex }
        }.orEmpty()

    val availableFoldersForMove: List<VirtualNodeEntity>
        get() = allNodes.filter { it.isFolder }
}

sealed class UiEvent {
    data class Snackbar(val message: String, val isError: Boolean = false) : UiEvent()
    data class LaunchGmsResolution(val intentSender: android.content.IntentSender) : UiEvent()
    data class LaunchCreateDocumentForDownload(val fileName: String, val mimeType: String) : UiEvent()
    data class OpenInAppAuthUrl(val url: String) : UiEvent()
    data class OpenExternalUrl(val url: String) : UiEvent()
}

private data class LocalNavState(
    val vaultInitialized: Boolean = false,
    val vaultUnlocked: Boolean = false,
    val vaultBusy: Boolean = false,
    val vaultError: String? = null,
    val selectedDestination: OmniDestination = OmniDestination.DASHBOARD,
    val currentFolderId: String? = null,
    val searchQuery: String = "",
    val sortMode: FileSortMode = FileSortMode.NAME_ASC,
    val isGridView: Boolean = false,
    val inspectedNodeId: String? = null,
    val isSyncing: Boolean = false,
    val isLinkingAccount: Boolean = false,
    val linkingStatusText: String? = null,
    val lastLinkError: String? = null,
    val csvPreviewText: String? = null,
    val pendingDownloadNode: VirtualNodeEntity? = null,
    val customConfig: CustomCloudConfig = CustomCloudConfig(),
    val showCustomSetup: Boolean = false,
    val isGuidedOnboardingSetup: Boolean = false,
)

class OmniDriveViewModel(application: Application) : AndroidViewModel(application) {
    private val credentialVault = KeystoreCredentialVault(application)
    private val driveClient = GoogleDriveClient()
    private val oauthManager = GoogleOAuthManager(application, credentialVault)
    private val database = OmniDriveDatabase.getInstance(application)
    val repository = OmniDriveRepository(
        context = application,
        dao = database.dao(),
        driveClient = driveClient,
        oauthManager = oauthManager,
        credentialVault = credentialVault,
    )

    private val appIdentityInfo: AppIdentityInfo = AppIdentityHelper.readAppIdentity(application)

    private val localState = MutableStateFlow(
        LocalNavState(
            vaultInitialized = repository.isVaultInitialized(),
            vaultUnlocked = repository.isVaultUnlocked(),
            customConfig = repository.getCustomCloudConfig(),
        ),
    )

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 16)
    val events = _events.asSharedFlow()

    private var activeLinkJob: Job? = null

    private val dbCombineFlow = combine(
        repository.accountsFlow,
        repository.nodesFlow,
        repository.chunksFlow,
        repository.recentFilesFlow,
        repository.transferJobsFlow,
    ) { accounts, nodes, chunks, recent, transfers ->
        DbSnapshot(accounts, nodes, chunks, recent, transfers)
    }

    val uiState: StateFlow<OmniDriveUiState> = combine(localState, dbCombineFlow) { nav, db ->
        val summary = buildPoolSummary(
            accounts = db.accounts,
            nodes = db.nodes,
            chunks = db.chunks,
            perDriveReserveBytes = nav.customConfig.effectiveReserveBytes,
        )
        val breadcrumbs = buildBreadcrumbs(nav.currentFolderId, db.nodes)
        val visible = filterAndSortNodes(
            allNodes = db.nodes,
            currentFolderId = nav.currentFolderId,
            searchQuery = nav.searchQuery,
            sortMode = nav.sortMode,
        )
        OmniDriveUiState(
            vaultInitialized = nav.vaultInitialized,
            vaultUnlocked = nav.vaultUnlocked,
            vaultBusy = nav.vaultBusy,
            vaultError = nav.vaultError,
            selectedDestination = nav.selectedDestination,
            accounts = db.accounts,
            allNodes = db.nodes,
            allChunks = db.chunks,
            recentFiles = db.recent,
            transferJobs = db.transfers,
            poolSummary = summary,
            currentFolderId = nav.currentFolderId,
            breadcrumbs = breadcrumbs,
            visibleNodes = visible,
            searchQuery = nav.searchQuery,
            sortMode = nav.sortMode,
            isGridView = nav.isGridView,
            inspectedNodeId = nav.inspectedNodeId,
            isSyncing = nav.isSyncing,
            isLinkingAccount = nav.isLinkingAccount,
            linkingStatusText = nav.linkingStatusText,
            lastLinkError = nav.lastLinkError,
            csvPreviewText = nav.csvPreviewText,
            pendingDownloadNode = nav.pendingDownloadNode,
            customConfig = nav.customConfig,
            appIdentity = appIdentityInfo,
            showCustomSetup = nav.showCustomSetup,
            isGuidedOnboardingSetup = nav.isGuidedOnboardingSetup,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = OmniDriveUiState(
            vaultInitialized = repository.isVaultInitialized(),
            vaultUnlocked = repository.isVaultUnlocked(),
            customConfig = repository.getCustomCloudConfig(),
            appIdentity = appIdentityInfo,
        ),
    )

    private data class DbSnapshot(
        val accounts: List<LinkedAccountEntity>,
        val nodes: List<VirtualNodeEntity>,
        val chunks: List<FileChunkEntity>,
        val recent: List<VirtualNodeEntity>,
        val transfers: List<TransferJobEntity>,
    )

    fun selectDestination(destination: OmniDestination) {
        localState.update { it.copy(selectedDestination = destination) }
    }

    fun initializeVault(passphrase: String, confirmPassphrase: String) {
        if (passphrase.length < 8) {
            localState.update { it.copy(vaultError = "Master passphrase must be at least 8 characters.") }
            return
        }
        if (passphrase != confirmPassphrase) {
            localState.update { it.copy(vaultError = "Passphrases do not match.") }
            return
        }
        viewModelScope.launch {
            localState.update { it.copy(vaultBusy = true, vaultError = null) }
            repository.initializeNewVault(passphrase)
                .onSuccess {
                    val needsSetup = !localState.value.customConfig.isCustomOAuthReady
                    localState.update {
                        it.copy(
                            vaultBusy = false,
                            vaultInitialized = true,
                            vaultUnlocked = true,
                            vaultError = null,
                            showCustomSetup = needsSetup,
                            isGuidedOnboardingSetup = needsSetup,
                        )
                    }
                    val message = if (needsSetup) {
                        "Master passphrase created! Complete the guided setup below to add your Google Cloud credentials."
                    } else {
                        "AES-256-GCM Master Vault initialized."
                    }
                    _events.emit(UiEvent.Snackbar(message))
                }
                .onFailure { err ->
                    localState.update { it.copy(vaultBusy = false, vaultError = err.message ?: "Failed to create vault.") }
                }
        }
    }

    fun unlockVault(passphrase: String) {
        if (passphrase.isBlank()) {
            localState.update { it.copy(vaultError = "Enter your Master Passphrase.") }
            return
        }
        viewModelScope.launch {
            localState.update { it.copy(vaultBusy = true, vaultError = null) }
            repository.unlockExistingVault(passphrase)
                .onSuccess { synced ->
                    val needsSetup = !localState.value.customConfig.isCustomOAuthReady &&
                        uiState.value.accounts.isEmpty()
                    localState.update {
                        it.copy(
                            vaultBusy = false,
                            vaultInitialized = true,
                            vaultUnlocked = true,
                            vaultError = null,
                            showCustomSetup = needsSetup,
                            isGuidedOnboardingSetup = needsSetup,
                        )
                    }
                    val msg = when {
                        needsSetup -> "Vault unlocked! Finish your Google Cloud credential setup to start linking Drives."
                        synced -> "Vault unlocked & synced from Drive #1 CSV index."
                        else -> "Vault unlocked."
                    }
                    _events.emit(UiEvent.Snackbar(msg))
                }
                .onFailure { err ->
                    localState.update { it.copy(vaultBusy = false, vaultError = err.message ?: "Incorrect passphrase.") }
                }
        }
    }

    fun lockVault() {
        repository.lockVault()
        localState.update {
            it.copy(
                vaultUnlocked = false,
                vaultError = null,
                inspectedNodeId = null,
                csvPreviewText = null,
                showCustomSetup = false,
                isGuidedOnboardingSetup = false,
            )
        }
    }

    fun openCustomSetup(guided: Boolean = false) {
        localState.update { it.copy(showCustomSetup = true, isGuidedOnboardingSetup = guided) }
    }

    fun closeCustomSetup() {
        localState.update { it.copy(showCustomSetup = false, isGuidedOnboardingSetup = false) }
    }

    fun saveCustomConfig(updated: CustomCloudConfig, closeAfterSave: Boolean = false) {
        viewModelScope.launch {
            if (updated.oauthMode == OAuthBackendMode.CUSTOM_OAUTH_PKCE &&
                !CustomConfigParser.isValidOAuthClientId(updated.customOAuthClientId)
            ) {
                _events.emit(
                    UiEvent.Snackbar(
                        "Enter a valid Google OAuth Client ID (or import client_secret_*.json) in Step 2.",
                        isError = true,
                    ),
                )
                return@launch
            }
            val saved = repository.saveCustomCloudConfig(updated)
            localState.update {
                it.copy(
                    customConfig = saved,
                    lastLinkError = null,
                    showCustomSetup = if (closeAfterSave) false else it.showCustomSetup,
                    isGuidedOnboardingSetup = if (closeAfterSave) false else it.isGuidedOnboardingSetup,
                )
            }
            val modeLabel = if (saved.oauthMode == OAuthBackendMode.CUSTOM_OAUTH_PKCE) {
                "Custom OAuth PKCE"
            } else {
                "Play Services OAuth"
            }
            _events.emit(
                UiEvent.Snackbar("Saved setup ($modeLabel • ${ByteFormatters.formatBytes(saved.effectiveReserveBytes)}/Drive reserve)."),
            )
        }
    }

    fun addTestEmail(rawEmail: String) {
        viewModelScope.launch {
            val cleaned = rawEmail.trim().lowercase()
            if (!CustomConfigParser.isValidEmail(cleaned)) {
                _events.emit(UiEvent.Snackbar("Enter a valid Gmail / Google email address.", isError = true))
                return@launch
            }
            val current = localState.value.customConfig
            if (cleaned in current.testEmails) {
                _events.emit(UiEvent.Snackbar("$cleaned is already in your test emails list."))
                return@launch
            }
            val saved = repository.saveCustomCloudConfig(
                current.copy(testEmails = current.testEmails + cleaned),
            )
            localState.update { it.copy(customConfig = saved) }
            _events.emit(UiEvent.Snackbar("Added $cleaned to your test emails list."))
        }
    }

    fun removeTestEmail(email: String) {
        viewModelScope.launch {
            val current = localState.value.customConfig
            val saved = repository.saveCustomCloudConfig(
                current.copy(testEmails = current.testEmails.filterNot { it.equals(email, ignoreCase = true) }),
            )
            localState.update { it.copy(customConfig = saved) }
        }
    }

    fun resetCustomConfig() {
        viewModelScope.launch {
            val defaults = repository.resetCustomCloudConfig()
            localState.update { it.copy(customConfig = defaults) }
            _events.emit(UiEvent.Snackbar("Reset custom cloud & pool settings to defaults."))
        }
    }

    fun importCustomConfigFromUri(uri: Uri) {
        viewModelScope.launch {
            repository.importCustomConfigFromUri(uri)
                .onSuccess { result ->
                    localState.update { it.copy(customConfig = result.config) }
                    _events.emit(UiEvent.Snackbar("${result.sourceLabel}: ${result.summaryNote}"))
                }
                .onFailure { err ->
                    _events.emit(UiEvent.Snackbar(err.message ?: "Failed to import JSON config.", isError = true))
                }
        }
    }

    fun exportSafeCustomProfileToUri(uri: Uri) {
        viewModelScope.launch {
            repository.exportSafeCustomProfileToUri(uri)
                .onSuccess {
                    _events.emit(UiEvent.Snackbar("Exported shareable OmniDrive setup profile (secrets excluded)."))
                }
                .onFailure { err ->
                    _events.emit(UiEvent.Snackbar(err.message ?: "Export failed.", isError = true))
                }
        }
    }

    fun dismissLinkError() {
        localState.update { it.copy(lastLinkError = null) }
    }

    fun cancelAccountLinking() {
        activeLinkJob?.cancel()
        activeLinkJob = null
        localState.update {
            it.copy(
                isLinkingAccount = false,
                linkingStatusText = null,
            )
        }
    }

    fun authorizeDriveSmart(accountEmail: String?, activity: android.app.Activity? = null) {
        val cfg = localState.value.customConfig
        if (cfg.oauthMode == OAuthBackendMode.CUSTOM_OAUTH_PKCE) {
            authorizeWithCustomPkce(accountEmail)
        } else {
            authorizeDeviceGoogleAccount(accountEmail, activity)
        }
    }

    fun authorizeWithCustomPkce(loginHintEmail: String? = null) {
        activeLinkJob?.cancel()
        activeLinkJob = viewModelScope.launch {
            val cfg = localState.value.customConfig
            if (!CustomConfigParser.isValidOAuthClientId(cfg.customOAuthClientId)) {
                localState.update { it.copy(showCustomSetup = true) }
                _events.emit(
                    UiEvent.Snackbar(
                        "Import client_secret_*.json or paste your Client ID & Secret in Step 2 first.",
                        isError = true,
                    ),
                )
                return@launch
            }
            localState.update {
                it.copy(
                    isLinkingAccount = true,
                    linkingStatusText = "Opening in-app Google sign-in…",
                    lastLinkError = null,
                )
            }
            try {
                val bundle = oauthManager.authorizeWithCustomPkce(
                    config = cfg,
                    loginHintEmail = loginHintEmail,
                    onStatusUpdate = { status ->
                        localState.update { it.copy(linkingStatusText = status) }
                    },
                    onOpenAuthUrl = { authUrl ->
                        _events.emit(UiEvent.OpenInAppAuthUrl(authUrl))
                    },
                )
                finishLinking(bundle)
            } catch (_: CancellationException) {
                localState.update {
                    it.copy(
                        isLinkingAccount = false,
                        linkingStatusText = null,
                    )
                }
            } catch (err: Throwable) {
                val message = err.message ?: "Custom Google OAuth failed."
                localState.update {
                    it.copy(
                        isLinkingAccount = false,
                        linkingStatusText = null,
                        lastLinkError = message,
                    )
                }
                _events.emit(UiEvent.Snackbar(message, isError = true))
            }
        }
    }

    fun authorizeDeviceGoogleAccount(accountEmail: String?, activity: android.app.Activity? = null) {
        activeLinkJob?.cancel()
        activeLinkJob = viewModelScope.launch {
            localState.update {
                it.copy(
                    isLinkingAccount = true,
                    linkingStatusText = "Requesting Google Play Services authorization…",
                    lastLinkError = null,
                )
            }
            runCatching {
                oauthManager.requestGmsDriveAuthorization(accountEmail = accountEmail, activity = activity)
            }.onSuccess { result ->
                handleGmsAuthorizationResult(result)
            }.onFailure { err ->
                val message = "Google Drive sign-in failed: ${err.message ?: "Check that Google Play Services is signed in."}"
                localState.update {
                    it.copy(
                        isLinkingAccount = false,
                        linkingStatusText = null,
                        lastLinkError = message,
                    )
                }
                _events.emit(UiEvent.Snackbar(message, isError = true))
            }
        }
    }

    fun onGmsAuthorizationActivityResult(data: Intent?) {
        viewModelScope.launch {
            if (data == null) {
                localState.update { it.copy(isLinkingAccount = false, linkingStatusText = null) }
                _events.emit(UiEvent.Snackbar("Google Drive authorization cancelled."))
                return@launch
            }
            runCatching {
                Identity.getAuthorizationClient(getApplication<Application>())
                    .getAuthorizationResultFromIntent(data)
            }.onSuccess { result ->
                handleGmsAuthorizationResult(result)
            }.onFailure { err ->
                val msg = "Authorization failed: ${err.message}"
                localState.update {
                    it.copy(isLinkingAccount = false, linkingStatusText = null, lastLinkError = msg)
                }
                _events.emit(UiEvent.Snackbar(msg, isError = true))
            }
        }
    }

    private suspend fun handleGmsAuthorizationResult(result: AuthorizationResult) {
        if (result.hasResolution()) {
            val sender = result.pendingIntent?.intentSender
            if (sender != null) {
                _events.emit(UiEvent.LaunchGmsResolution(sender))
                return
            }
        }
        val token = result.accessToken
        if (token.isNullOrBlank()) {
            val msg = "Google Drive access token was not returned."
            localState.update {
                it.copy(isLinkingAccount = false, linkingStatusText = null, lastLinkError = msg)
            }
            _events.emit(UiEvent.Snackbar(msg, isError = true))
            return
        }
        val bundle = OAuthTokenBundle(
            accessToken = token,
            refreshToken = null,
            expiresAtEpochMs = System.currentTimeMillis() + 50L * 60L * 1000L,
            authMode = OAuthTokenBundle.AUTH_MODE_GMS,
        )
        finishLinking(bundle)
    }

    private suspend fun finishLinking(bundle: OAuthTokenBundle) {
        localState.update {
            it.copy(linkingStatusText = "Reading Google Drive quota & setting up folders…")
        }
        repository.completeAccountLinking(bundle)
            .onSuccess { outcome ->
                localState.update {
                    it.copy(
                        isLinkingAccount = false,
                        linkingStatusText = null,
                        lastLinkError = null,
                        vaultInitialized = repository.isVaultInitialized(),
                        vaultUnlocked = repository.isVaultUnlocked(),
                    )
                }
                val primaryTag = if (outcome.account.isPrimaryIndexHost) " as Primary Index Drive #1" else ""
                val extra = when {
                    outcome.discoveredRemoteVault -> " Existing encrypted vault detected — enter your Master Passphrase to sync!"
                    outcome.syncedExistingIndex -> " Master CSV index synced!"
                    else -> ""
                }
                _events.emit(UiEvent.Snackbar("Linked ${outcome.account.email}$primaryTag.$extra"))
            }
            .onFailure { err ->
                val message = err.message ?: "Could not link Drive account."
                localState.update {
                    it.copy(
                        isLinkingAccount = false,
                        linkingStatusText = null,
                        lastLinkError = message,
                    )
                }
                _events.emit(UiEvent.Snackbar(message, isError = true))
            }
    }

    fun syncPoolAndIndex() {
        viewModelScope.launch {
            localState.update { it.copy(isSyncing = true) }
            repository.syncPoolAndIndex()
                .onSuccess { outcome ->
                    localState.update { it.copy(isSyncing = false) }
                    _events.emit(
                        UiEvent.Snackbar("Refreshed ${outcome.accountsRefreshed} Drive(s) • ${outcome.indexAction}"),
                    )
                }
                .onFailure { err ->
                    localState.update { it.copy(isSyncing = false) }
                    _events.emit(UiEvent.Snackbar(err.message ?: "Sync failed.", isError = true))
                }
        }
    }

    fun disconnectAccount(email: String) {
        viewModelScope.launch {
            repository.disconnectAccount(email)
                .onSuccess {
                    _events.emit(UiEvent.Snackbar("Disconnected $email from pool."))
                }
                .onFailure { err ->
                    _events.emit(UiEvent.Snackbar(err.message ?: "Cannot disconnect account.", isError = true))
                }
        }
    }

    // Virtual file system navigation & mutations
    fun openFolder(folderId: String?) {
        localState.update { it.copy(currentFolderId = folderId, inspectedNodeId = null) }
    }

    fun navigateUpDirectory(): Boolean {
        val current = localState.value.currentFolderId ?: return false
        val node = uiState.value.allNodes.firstOrNull { it.nodeId == current }
        localState.update { it.copy(currentFolderId = node?.parentId) }
        return true
    }

    fun setSearchQuery(query: String) {
        localState.update { it.copy(searchQuery = query) }
    }

    fun setSortMode(mode: FileSortMode) {
        localState.update { it.copy(sortMode = mode) }
    }

    fun toggleViewMode() {
        localState.update { it.copy(isGridView = !it.isGridView) }
    }

    fun inspectNode(nodeId: String?) {
        localState.update { it.copy(inspectedNodeId = nodeId) }
    }

    fun createFolder(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            repository.createFolder(localState.value.currentFolderId, name)
                .onSuccess { folder ->
                    _events.emit(UiEvent.Snackbar("Created folder \"${folder.name}\" & updated CSV index."))
                }
                .onFailure { err ->
                    _events.emit(UiEvent.Snackbar(err.message ?: "Could not create folder.", isError = true))
                }
        }
    }

    fun renameNode(nodeId: String, newName: String) {
        if (newName.isBlank()) return
        viewModelScope.launch {
            repository.renameNode(nodeId, newName)
                .onSuccess {
                    _events.emit(UiEvent.Snackbar("Renamed & synced CSV index."))
                }
                .onFailure { err ->
                    _events.emit(UiEvent.Snackbar(err.message ?: "Rename failed.", isError = true))
                }
        }
    }

    fun moveNode(nodeId: String, targetParentId: String?) {
        viewModelScope.launch {
            repository.moveNode(nodeId, targetParentId)
                .onSuccess {
                    localState.update { it.copy(inspectedNodeId = null) }
                    _events.emit(UiEvent.Snackbar("Moved item & updated CSV index."))
                }
                .onFailure { err ->
                    _events.emit(UiEvent.Snackbar(err.message ?: "Move failed.", isError = true))
                }
        }
    }

    fun deleteNode(nodeId: String) {
        viewModelScope.launch {
            repository.deleteNode(nodeId)
                .onSuccess { removedChunks ->
                    localState.update { it.copy(inspectedNodeId = null) }
                    _events.emit(UiEvent.Snackbar("Deleted item ($removedChunks Drive chunk(s) freed)."))
                }
                .onFailure { err ->
                    _events.emit(UiEvent.Snackbar(err.message ?: "Delete failed.", isError = true))
                }
        }
    }

    fun uploadFileFromUri(uri: Uri) {
        viewModelScope.launch {
            _events.emit(UiEvent.Snackbar("Encrypting & planning smart-fit upload…"))
            repository.uploadFile(uri, localState.value.currentFolderId)
                .onSuccess { node ->
                    val chunkNote = if (node.chunkCount > 1) {
                        "split across ${node.chunkCount} encrypted Drive chunks"
                    } else {
                        "stored whole (smart-fit)"
                    }
                    _events.emit(
                        UiEvent.Snackbar("Uploaded \"${node.name}\" (${ByteFormatters.formatBytes(node.originalSizeBytes)}, $chunkNote)."),
                    )
                }
                .onFailure { err ->
                    _events.emit(UiEvent.Snackbar(err.message ?: "Upload failed.", isError = true))
                }
        }
    }

    fun requestDownloadNode(node: VirtualNodeEntity) {
        localState.update { it.copy(pendingDownloadNode = node, inspectedNodeId = null) }
        viewModelScope.launch {
            _events.emit(UiEvent.LaunchCreateDocumentForDownload(node.name, node.mimeType))
        }
    }

    fun executePendingDownloadToUri(destinationUri: Uri?) {
        val node = localState.value.pendingDownloadNode
        localState.update { it.copy(pendingDownloadNode = null) }
        if (node == null || destinationUri == null) return
        viewModelScope.launch {
            _events.emit(UiEvent.Snackbar("Downloading & reassembling \"${node.name}\"…"))
            repository.downloadAndReassembleFile(node.nodeId, destinationUri)
                .onSuccess {
                    _events.emit(UiEvent.Snackbar("Verified SHA-256 & saved \"${node.name}\"."))
                }
                .onFailure { err ->
                    _events.emit(UiEvent.Snackbar(err.message ?: "Download failed.", isError = true))
                }
        }
    }

    fun loadCsvIndexPreview() {
        viewModelScope.launch {
            val csv = repository.exportPlaintextCsv()
            localState.update { it.copy(csvPreviewText = csv) }
        }
    }

    fun dismissCsvIndexPreview() {
        localState.update { it.copy(csvPreviewText = null) }
    }

    fun exportCsvToUri(destinationUri: Uri) {
        viewModelScope.launch {
            repository.savePlaintextCsvToUri(destinationUri)
                .onSuccess {
                    _events.emit(UiEvent.Snackbar("Exported portable RFC-4180 CSV index."))
                }
                .onFailure { err ->
                    _events.emit(UiEvent.Snackbar(err.message ?: "Export failed.", isError = true))
                }
        }
    }

    fun clearFinishedTransfers() {
        viewModelScope.launch {
            repository.clearFinishedTransferJobs()
        }
    }

    private fun buildPoolSummary(
        accounts: List<LinkedAccountEntity>,
        nodes: List<VirtualNodeEntity>,
        chunks: List<FileChunkEntity>,
        perDriveReserveBytes: Long,
    ): PoolSummary {
        val snapshots = accounts.map { it.toCapacitySnapshot(perDriveReserveBytes) }
        val primary = snapshots.firstOrNull { it.isPrimaryIndexHost }
        val breached = snapshots.filter { it.reserveHealth == IndexReserveHealth.BREACHED }.map { it.email }
        val aggregateHealth = when {
            breached.isNotEmpty() -> IndexReserveHealth.BREACHED
            snapshots.any { it.reserveHealth == IndexReserveHealth.TIGHT } -> IndexReserveHealth.TIGHT
            else -> IndexReserveHealth.HEALTHY
        }
        val files = nodes.filter { !it.isFolder }
        val folders = nodes.filter { it.isFolder }
        val multiDriveFiles = chunks.groupBy { it.nodeId }
            .count { (_, nodeChunks) -> nodeChunks.size > 1 }
        return PoolSummary(
            totalQuotaBytes = snapshots.sumOf { it.totalQuotaBytes },
            totalUsedBytes = snapshots.sumOf { it.usedQuotaBytes },
            totalUsableFreeBytes = snapshots.sumOf { it.usableFreeBytes },
            totalReserveProtectedBytes = snapshots.sumOf { it.reservedBytes },
            primaryActualFreeBytes = primary?.rawFreeBytes ?: 0L,
            poolReserveHealth = aggregateHealth,
            breachedDriveEmails = breached,
            driveCount = accounts.size,
            totalFilesCount = files.size,
            totalFoldersCount = folders.size,
            multiDriveChunkedFilesCount = multiDriveFiles,
            lastSyncedAt = accounts.maxOfOrNull { it.lastSyncedAt } ?: 0L,
        )
    }

    private fun buildBreadcrumbs(currentFolderId: String?, nodes: List<VirtualNodeEntity>): List<BreadcrumbItem> {
        val crumbs = mutableListOf<BreadcrumbItem>()
        val byId = nodes.associateBy { it.nodeId }
        var cursor = currentFolderId
        val visited = HashSet<String>()
        while (cursor != null && visited.add(cursor)) {
            val folder = byId[cursor] ?: break
            crumbs.add(BreadcrumbItem(folder.nodeId, folder.name))
            cursor = folder.parentId
        }
        crumbs.reverse()
        return listOf(BreadcrumbItem(null, "Pool Root")) + crumbs
    }

    private fun filterAndSortNodes(
        allNodes: List<VirtualNodeEntity>,
        currentFolderId: String?,
        searchQuery: String,
        sortMode: FileSortMode,
    ): List<VirtualNodeEntity> {
        val trimmed = searchQuery.trim()
        val filtered = if (trimmed.isNotEmpty()) {
            allNodes.filter {
                it.name.contains(trimmed, ignoreCase = true) ||
                    it.virtualPath.contains(trimmed, ignoreCase = true)
            }
        } else {
            allNodes.filter { it.parentId == currentFolderId }
        }

        val comparator = when (sortMode) {
            FileSortMode.NAME_ASC -> compareBy<VirtualNodeEntity> { !it.isFolder }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            FileSortMode.DATE_DESC -> compareBy<VirtualNodeEntity> { !it.isFolder }
                .thenByDescending { it.modifiedAt }
            FileSortMode.SIZE_DESC -> compareBy<VirtualNodeEntity> { !it.isFolder }
                .thenByDescending { it.originalSizeBytes }
            FileSortMode.TYPE -> compareBy<VirtualNodeEntity> { !it.isFolder }
                .thenBy { it.mimeType }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        }
        return filtered.sortedWith(comparator)
    }
}
