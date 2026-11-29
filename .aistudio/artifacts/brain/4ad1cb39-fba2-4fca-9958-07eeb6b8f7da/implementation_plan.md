# OmniDrive — Unified Multi-Gmail Cloud Storage Pool

OmniDrive connects multiple Gmail accounts and merges their Google Drive storage quotas into a single, encrypted virtual file system with real-time capacity monitoring, smart-fit multi-drive file chunking, and cross-platform syncing anchored by a master CSV index on your primary Drive.

---

## User Review & Critical Decisions

> [!IMPORTANT]
> Your Phase 1 choices are locked into this plan. Please review the remaining OAuth provisioning note below before approving.

- **Confirmed App Name**: **OmniDrive**
- **Confirmed Encryption Model**: **Master Passphrase with AES-256-GCM** — Portable across platforms and devices using PBKDF2-HMAC-SHA256 key derivation, with local Android Keystore wrapping so you stay unlocked between sessions without storing your passphrase in plain text.
- **Confirmed Distribution & Chunking Strategy**: **Smart Fit (Chunk Only When Needed)** — Files that fit inside a single Drive's usable free space stay whole; files larger than any single Drive's available space are automatically split into encrypted chunks distributed across connected Drives and recombined seamlessly on download.
- **Confirmed Visual Aesthetic**: **Adaptive Material You** — Dynamic color schemes derived from your device wallpaper and system Light/Dark mode (Android 12+), paired with a crisp Slate-Indigo & Teal Material 3 fallback palette for older devices.
- **OAuth & Google Drive Access (Action During Build)**: Connecting real Gmail accounts requires Google OAuth 2.0 (`drive.file`, `userinfo.email`, and `userinfo.profile` scopes). During implementation, we will set up OAuth 2.0 Authorization Code + PKCE for multi-account linking (allowing you to connect as many Gmail accounts as you like via Google's account picker) and guide you to configure your OAuth Client ID securely through AI Studio's Secrets panel if needed.

---

## 1. Overview & Core Concept

- **What It Does**: OmniDrive turns multiple individual Google Drive accounts into one cohesive cloud hard drive. You browse folders and files in a familiar file-system interface, upload any file regardless of whether a single Drive has enough remaining room, and download reassembled, verified files on demand—while every file and the master CSV directory index stay end-to-end encrypted.
- **Target Audience / Persona**: Power users, students, creators, and multi-account Gmail owners who want to pool scattered free or paid Google Drive quotas into one private, organized, cross-platform storage vault without manually tracking which file lives on which account.
- **Key Value**: Eliminates storage fragmentation across Gmail accounts, unlocks uploads larger than any individual Drive's remaining capacity via automatic chunking, guarantees index reliability through a dedicated 1 GB reserve on Drive #1, and enables cross-platform synchronization from a single encrypted CSV index file.

---

## 2. User Experience & Visual Design

### Key User Flows

1. **First-Launch Vault Setup & Primary Drive Linking**:
   - User opens OmniDrive to a clean welcome setup flow: (a) Link your **Primary Gmail Drive** via Google OAuth 2.0 (automatically designated as Drive #1, the Master Index Host, verifying at least 1 GB free space), and (b) Create or enter your **Master Passphrase** (either initializing a fresh encrypted vault + CSV index on Drive #1, or automatically detecting and syncing an existing OmniDrive CSV index from another device).
2. **Expanding the Storage Pool**:
   - From the **Dashboard** or **Drives** tab, tapping **Link Gmail Account** launches Google's account selector (`select_account`) so the user can authorize a 2nd, 3rd, or Nth Gmail account. OmniDrive immediately queries its live `storageQuota`, adds its usable capacity to the unified pool bar, and updates the local cache.
3. **Browsing & Managing the Unified File System**:
   - In the **Files** tab, users navigate folders via an interactive breadcrumb bar (`Root > Media > Projects`), switch between list and compact grid views, search across all paths, sort by name/size/date/type, create virtual folders, rename, move, or delete items.
   - Tapping any file opens a **File Inspector Bottom Sheet** revealing its original vs. encrypted size, SHA-256 integrity status, encryption badge, and exact **Chunk Distribution Map** (showing which Gmail account stores each chunk).
4. **Uploading (Smart-Fit & Automatic Chunking)**:
   - User taps the Upload FAB, picks any file via Android's zero-permission Storage Access Framework (`OpenDocument`) or Photo Picker (`PickVisualMedia`), and watches live progress in the **Transfers** tab.
   - If the file fits on a single Drive's usable space (excluding Drive #1's protected 1 GB reserve), OmniDrive encrypts and uploads it in one piece. If it exceeds every individual Drive's remaining space, OmniDrive automatically calculates a chunk plan across multiple Drives, encrypts each chunk with AES-256-GCM, uploads chunks via resumable Google Drive sessions, updates the master CSV index on Drive #1, and refreshes the Dashboard pool totals.
5. **Downloading & Recombining**:
   - User selects **Download** on any file and chooses a destination via Android's `CreateDocument` picker. OmniDrive fetches all ordered chunks from their respective Gmail Drives, decrypts and authenticates each chunk in sequence, verifies the full-file SHA-256 checksum, and writes the single restored file seamlessly.
6. **Cross-Platform Index Sync & Vault Controls**:
   - Tapping **Sync Index** (or pull-to-refresh) checks Drive #1's master encrypted CSV index revision, merges remote updates from other devices, and lets power users inspect the portable CSV schema or lock/re-authenticate their Master Passphrase vault.

### Visual Identity & Theme

- **Aesthetic Direction**: **Adaptive Material You Utility** — Calm, high-clarity cloud storage engineering with generous breathing room, crisp tonal layering, rounded 20–24dp hero containers, and unmistakable visual hierarchy between pooled capacity, individual drive slices, and the protected 1 GB index reserve.
- **Color Palette & Mood**:
  - Follows the device's system wallpaper and Light/Dark posture automatically via Material 3 Dynamic Color (`primary`, `primaryContainer`, `secondary`, `tertiary`, `surface`, `surfaceContainerLow`, `surfaceContainerHigh`, `outlineVariant`, `errorContainer`).
  - Curated fallback Material 3 palette on Android 11 and below: deep Cobalt-Indigo (`primary`), Teal-Cyan (`secondary`), and Warm Amber (`tertiary`) on crisp off-white light surfaces and deep slate-charcoal dark surfaces.
  - Distinct, harmonious tonal accents on the multi-drive segmented capacity bar so each linked Gmail account and the **1 GB Index Reserve** slice remain instantly distinguishable in both light and dark modes.
- **Typography & Hierarchy**:
  - **Display & Headings**: *Plus Jakarta Sans* (bold, geometric clarity for total pooled GB readouts and screen titles).
  - **Body & Labels**: *Inter* (clean legibility for filenames, paths, and Drive email addresses).
  - **Storage Telemetry & Paths**: *JetBrains Mono* (tabular numerals for capacity gauges, byte counts, chunk offsets, SHA-256 fingerprints, and CSV index preview).
- **Component Styling & Layout**:
  - Full edge-to-edge layout (`enableEdgeToEdge()`) with safe status bar and navigation bar insets.
  - Adaptive navigation shell: Material 3 `NavigationBar` on compact phones and `NavigationRail` on tablets/foldables, with constrained max-width cards for comfortable reading on large screens.
  - Four focused destinations: **Dashboard**, **Files**, **Drives**, and **Vault & Sync**.
- **Interactive Feedback & Motion**:
  - Spring-animated segmented storage bar updates when linking/syncing drives (`spring()`), staggered card reveals (`AnimatedVisibility`), Material ripples with minimum 48dp touch targets on all actions, clear empty states with one-tap onboarding actions, live per-chunk progress indicators, and snackbars with retry/recovery for network or token expiration errors.

---

## 3. Key Product Decisions & Trade-Offs

- **Decision 1: Master CSV Index Hosted on Drive #1 with Strict 1 GB Reserve**
  - *Chosen Approach*: Store the entire virtual file system tree and chunk-to-Drive mapping in an encrypted, RFC-4180 CSV file (`omnidrive_index.csv.enc`) inside a dedicated folder on the first connected Gmail Drive, paired with a small vault salt/verification metadata file (`omnidrive_vault.meta`). The allocation planner strictly subtracts **1 GiB (1,073,741,824 bytes)** from Drive #1's available space before placing any user file data.
  - *Why*: Matches your cross-platform requirement directly—any client (Android, desktop, web) only needs access to Drive #1 and your Master Passphrase to rebuild the entire pooled file system, with zero dependency on a third-party centralized database. Reserving 1 GB guarantees index updates and backup snapshots never fail when the pool nears capacity.
  - *Alternatives Considered*: Hosting the index in Firebase Firestore was passed over because it would require a separate non-Drive backend account and would not fulfill the self-contained Drive #1 CSV index requirement.
- **Decision 2: Smart-Fit Placement with Dynamic Resumable Chunking**
  - *Chosen Approach*: Compute usable free space on every linked Drive (`limit - usage`, minus `1 GiB` on Drive #1). Prefer placing whole files on the secondary Drive with the largest usable space; fall back to Drive #1's non-reserved space if needed; and automatically split into multi-drive chunks only when the encrypted file exceeds the largest single Drive's usable space. Upload each chunk via Google Drive API v3 resumable sessions (256 KiB aligned chunks) so large transfers survive flaky connections.
  - *Why*: Minimizes API overhead and download latency for typical files while unlocking virtually unbounded file sizes across the pooled accounts.
  - *Alternatives Considered*: Always striping small files across every Drive increases latency and failure surface without benefiting files that already fit cleanly.
- **Decision 3: Master Passphrase (PBKDF2 + AES-256-GCM) with Local Keystore Wrapping**
  - *Chosen Approach*: Derive a 256-bit Master Key from your passphrase using `PBKDF2WithHmacSHA256` (600,000 iterations + random 256-bit salt). Encrypt every chunk and the CSV index with `AES-256-GCM` using a fresh 96-bit IV and Additional Authenticated Data (binding file ID and chunk index). Wrap the derived Master Key locally with an Android Keystore key for convenient re-entry across sessions.
  - *Why*: Ensures true cross-platform decryption portability (any platform can derive the identical key from the passphrase + salt) while protecting local credentials on the device.
  - *Alternatives Considered*: Device-only Android Keystore keys cannot be exported to other platforms, breaking cross-platform syncing.
- **Decision 4: Hybrid Sync Model (Drive #1 CSV Authority + Local Room Cache)**
  - *Chosen Approach*: Use Room (SQLite) locally to cache the parsed virtual file system, linked Drive metadata/quotas, and active transfer queue states, while treating Drive #1's encrypted CSV index as the authoritative cloud sync source.
  - *Why*: Instantaneous offline folder navigation, instant search, and resilient transfer state tracking without waiting on network calls on every screen transition.

---

## 4. Technical Architecture & Data Strategy *(Technical Reference)*

### Architecture & Component Diagram

```text
┌────────────────────────────────────────────────────────────────────────────┐
│                        Jetpack Compose UI (Material 3)                     │
│  ┌──────────────┐  ┌───────────────┐  ┌──────────────┐  ┌───────────────┐  │
│  │  Dashboard   │  │  Files (VFS)  │  │    Drives    │  │ Vault & Sync  │  │
│  │ Pool Meter   │  │ Breadcrumbs   │  │ Gmail Pool   │  │ Transfers     │  │
│  │ 1GB Reserve  │  │ File/Chunks   │  │ OAuth Linker │  │ CSV & Crypto  │  │
│  └──────┬───────┘  └───────┬───────┘  └──────┬───────┘  └───────┬───────┘  │
└─────────┼──────────────────┼─────────────────┼──────────────────┼──────────┘
          └──────────────────┴────────┬────────┴──────────────────┘
                                      ▼
┌────────────────────────────────────────────────────────────────────────────┐
│                     MVVM ViewModel Layer (StateFlow)                       │
│   DashboardViewModel │ FileExplorerViewModel │ AccountsViewModel │ VaultVM │
└─────────────────────────────────────┬──────────────────────────────────────┘
                                      ▼
┌────────────────────────────────────────────────────────────────────────────┐
│                        Core Domain & Engine Layer                          │
│  ┌────────────────────┐  ┌─────────────────────┐  ┌─────────────────────┐  │
│  │ Smart-Fit Planner  │  │ AES-256-GCM Crypto  │  │  CSV Index Engine   │  │
│  │ & Chunk Assembler  │  │ PBKDF2 + Keystore   │  │ RFC-4180 + Revision │  │
│  └─────────┬──────────┘  └──────────┬──────────┘  └──────────┬──────────┘  │
└────────────┼────────────────────────┼────────────────────────┼─────────────┘
             └────────────────────────┼────────────────────────┘
                                      ▼
┌────────────────────────────────────────────────────────────────────────────┐
│                       Repository & Storage Layer                           │
│  ┌──────────────────────────────┐     ┌─────────────────────────────────┐  │
│  │     Local Cache (Room)       │     │  Multi-Account Drive API Client │  │
│  │  • LinkedAccountEntity       │     │  • OAuth 2.0 PKCE Token Manager │  │
│  │  • VirtualNodeEntity         │     │  • Drive v3 Quota (about.get)   │  │
│  │  • FileChunkEntity           │     │  • Resumable Upload & Download  │  │
│  │  • TransferJobEntity         │     │  • Index Sync (Drive #1 Host)   │  │
│  └──────────────────────────────┘     └────────────────┬────────────────┘  │
└────────────────────────────────────────────────────────┼───────────────────┘
                                                         ▼
                               ┌──────────────────────────────────────────┐
                               │     Google Drive REST API v3 (1..N)      │
                               │  Drive #1: Index (1 GB Reserve) + Chunks │
                               │  Drive #2..N: Encrypted File Chunks      │
                               └──────────────────────────────────────────┘
```

### Data Model & State

- **LinkedAccount**: `accountId`, `email`, `displayName`, `isPrimaryIndexHost` (true for Drive #1), `totalQuotaBytes`, `usedQuotaBytes`, `usableFreeBytes` (auto-subtracts 1 GiB on Drive #1), `reserveStatus` (Healthy / Warning / Critical), `poolFolderId`, `indexFolderId`, `indexFileId`, `lastSyncedAt`. OAuth tokens are stored encrypted via Android Keystore, never in plain preferences or Room plaintext.
- **VirtualNode** (Virtual File System Entry): `nodeId` (UUID), `parentId` (nullable for root), `name`, `virtualPath`, `isFolder`, `mimeType`, `originalSizeBytes`, `encryptedTotalBytes`, `sha256Checksum`, `chunkCount`, `createdAt`, `modifiedAt`.
- **FileChunk**: `chunkId`, `nodeId`, `chunkIndex`, `totalChunks`, `plainSizeBytes`, `encryptedSizeBytes`, `ivBase64`, `accountEmail`, `driveFileId`, `sha256Chunk`.
- **TransferJob**: `jobId`, `nodeId`, `fileName`, `direction` (UPLOAD / DOWNLOAD), `status` (QUEUED / ENCRYPTING / TRANSFERRING / REASSEMBLING / COMPLETED / FAILED), `completedChunks`, `totalChunks`, `bytesProcessed`, `totalBytes`, `errorMessage`.
- **CSV Master Index Schema** (stored encrypted on Drive #1 as `omnidrive_index.csv.enc`):
  - Unified flat RFC-4180 table containing both `FOLDER` and `CHUNK` rows (`record_type,node_id,parent_id,virtual_path,name,mime_type,original_size,encrypted_size,sha256,created_at,modified_at,chunk_index,total_chunks,iv_base64,account_email,drive_file_id`), enabling deterministic full-tree reconstruction across any platform.

### Interactive Component & State Mapping

- **Dashboard Screen**: Observes aggregated pool `StateFlow` (total/used/usable/reserve bytes, per-drive slices, recent files, sync timestamp). Actions trigger `syncPool()` (refreshes all account quotas + pulls latest Drive #1 CSV index), `linkNewAccount()`, or quick navigation to Upload / New Folder.
- **Files Screen**: Observes current `folderId`, breadcrumb stack, search query, sort order, and view mode (`List` / `Grid`). Folder taps push onto breadcrumb state (with `BackHandler` popping up to root); file taps open the File Inspector sheet with live Download, Rename, Move, and Delete handlers; FAB opens Upload (`OpenDocument` / `PickVisualMedia`) and Create Folder dialogs.
- **Drives Screen**: Observes ordered `LinkedAccount` list and Primary Index Reserve health. Tapping **Link Gmail Account** starts the OAuth 2.0 PKCE flow (`prompt=select_account consent`), exchanges code for tokens, fetches `about?fields=storageQuota,user`, creates the `OmniDrive_Pool` folder (and `OmniDrive_Index` on Drive #1), and updates Room + Dashboard immediately. Disconnect checks for resident chunks and prevents accidental data loss.
- **Vault & Sync Screen**: Displays active/past `TransferJob` items with per-chunk Drive badges, manual **Sync Index Now**, **Export/Inspect CSV Schema**, **Change/Verify Master Passphrase**, and **Lock Vault** controls.

### Security & Privacy Safeguards

- **End-to-End Authenticated Encryption**: Every file chunk and the master CSV index are encrypted on-device with AES-256-GCM before leaving the phone, using a PBKDF2-HMAC-SHA256 key derived from your Master Passphrase and unique random IVs per chunk so tampered or swapped chunks are rejected immediately.
- **Zero-Exposure Credential & Token Storage**: OAuth refresh/access tokens and the locally cached Master Key are wrapped using Android Keystore hardware-backed keys, OAuth uses PKCE with no hardcoded client secrets, and all file selection uses zero-permission Android system pickers (Storage Access Framework and Photo Picker).
- **Safe Path & CSV Handling**: Virtual paths are normalized to block traversal characters (`..`), CSV cells are strictly RFC-4180 escaped to prevent formula injection, and all Room queries use parameterized bindings.
