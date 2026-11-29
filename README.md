# OmniDrive

**Unified, End-to-End Encrypted Multi-Gmail Cloud Storage Pool for Android**

OmniDrive connects as many Google (Gmail) accounts as you own and combines all of their Google Drive storage quotas into **one seamless, encrypted virtual file system**—with automatic multi-drive chunking for oversized files, cross-platform encrypted CSV indexing, strict per-drive free-space reserves so every Gmail account remains functional, and zero hardcoded developer credentials.

---

## Table of Contents

- [Motive — Why OmniDrive Exists](#motive--why-omnidrive-exists)
- [What OmniDrive Does](#what-omnidrive-does)
- [Architecture & Security Overview](#architecture--security-overview)
- [Quick Install (Prebuilt APK)](#quick-install-prebuilt-apk)
- [Detailed Step-by-Step Setup Guide (With Direct Links)](#detailed-step-by-step-setup-guide-with-direct-links)
  - [First Launch: Create Your Master Passphrase](#first-launch-create-your-master-passphrase)
  - [Step 1 — Create Your Free Google Cloud (or Firebase) Project](#step-1--create-your-free-google-cloud-or-firebase-project)
  - [Step 2 — Enable the Google Drive API](#step-2--enable-the-google-drive-api)
  - [Step 3 — Configure the OAuth Consent Screen & Add Your Test Gmail Accounts](#step-3--configure-the-oauth-consent-screen--add-your-test-gmail-accounts)
  - [Step 4 — Create a Desktop OAuth 2.0 Client ID & Download JSON](#step-4--create-a-desktop-oauth-20-client-id--download-json)
  - [Step 5 — Import Credentials Into OmniDrive & Link Your Drives](#step-5--import-credentials-into-omnidrive--link-your-drives)
- [Building From Source](#building-from-source)
- [Troubleshooting](#troubleshooting)

---

## Motive — Why OmniDrive Exists

1. **Fragmented Free Cloud Storage:** Every standard Gmail account comes with 15 GB of Google storage, but managing files manually across 3, 5, or 10 separate accounts is painful—and a single large video or backup archive often does not fit inside any one Drive.
2. **Gmail Lockout Risk:** Filling a Google account to 100% breaks incoming and outgoing Gmail. A safe storage pool must automatically keep free breathing room on **every** connected Drive.
3. **Zero-Knowledge Privacy:** Cloud drives store unencrypted files by default. OmniDrive encrypts every file chunk and its master directory index locally on your device using a **Master Passphrase** before a single byte leaves your phone.
4. **100% Self-Hosted Ownership (No Shared Developer Keys):** Shipping an app with a single developer's OAuth credentials runs into Google's 100-tester cap, verification bottlenecks, and shared API quotas. OmniDrive ships with **zero baked-in developer credentials**—every user creates their own free Google Cloud OAuth client in minutes and owns their own quota, test users, and privacy completely.

---

## What OmniDrive Does

- **Unlimited Gmail Drive Pooling:** Connect as many Gmail accounts as you like and monitor combined Total Capacity, Used Storage, Usable Free Space, and per-Drive Reserve Health from a live Material You dashboard.
- **Smart-Fit Allocation & Automatic Multi-Drive Chunking:**
  - When a file fits inside a single Drive's usable free space (preferring secondary Drives first to keep Drive #1 spacious), OmniDrive stores it as one encrypted object.
  - When a file is larger than any single Drive's available space, OmniDrive **automatically splits the encrypted stream across multiple Drives** and seamlessly **decrypts, verifies SHA-256 integrity, and reassembles it into one file** on download.
- **Strict Per-Drive Safe Free Reserve (Default 1.00 GB, Customizable):**
  - Keeps at least **1.00 GB free on every linked Drive** (configurable from `0.5 GB` to `5.0 GB`) so every Gmail account stays functional and never hits quota lockout.
  - On Drive #1, the protected reserve also guarantees permanent space for the encrypted CSV master index.
- **Virtual File System UI:** Browse your unified pool like a native file manager with breadcrumbs, virtual folders, search, sorting, list/grid views, rename/move/delete, and a File Inspector showing the exact chunk-to-Drive map.
- **Cross-Platform Encrypted CSV Master Index:** Stores an encrypted RFC-4180 CSV directory & chunk manifest (`OmniDrive_Index/omnidrive_index.csv.enc`) plus vault parameters (`omnidrive_vault.meta`) on Drive #1, cached locally in Room for instant browsing and portable CSV inspection/export.
- **Zero-Permission Media & Document Handling:** Uses Android's native Storage Access Framework (`OpenDocument` / `CreateDocument`) and Photo Picker (`PickVisualMedia`)—never requests broad external storage permissions.
- **Guided In-App Self-Hosting Setup:** On first launch, right after creating your Master Passphrase, OmniDrive opens a step-by-step Setup Wizard with direct links to Google Cloud Console, a built-in Test Gmail manager (with one-tap Copy All), and one-tap JSON import (`client_secret_*.json` or `google-services.json`).

---

## Architecture & Security Overview

| Layer | Implementation |
|---|---|
| **Encryption** | `AES-256-GCM` with unique 96-bit random IV per file/chunk + AAD binding (`nodeId:chunkIndex`) |
| **Key Derivation** | `PBKDF2WithHmacSHA256` (600,000 iterations, random 256-bit salt); raw passphrase is never stored |
| **Local Secret Storage** | Hardware-backed **Android Keystore** (`AES/GCM/NoPadding`) wraps the cached derived master key, OAuth tokens, and custom OAuth client secrets |
| **OAuth 2.0 Flow** | RFC 8252 Loopback (`127.0.0.1` ephemeral port) with **PKCE (`S256`)**, cryptographic `state` verification, static callback HTML, and automatic `refresh_token` renewal |
| **Local Cache** | Room SQLite (`linked_accounts`, `virtual_nodes`, `file_chunks`, `transfer_jobs`) |
| **Google Drive API** | Direct REST API v3 over HTTPS (`drive.file` least-privilege scope, 256 KiB-aligned resumable uploads) |
| **UI** | Jetpack Compose + Material Design 3 (Dynamic Material You colors + adaptive `NavigationBar` / `NavigationRail`) |

---

## Quick Install (Prebuilt APK)

1. Download **`Compiled APK/OmniDrive.apk`** from this repository.
2. Transfer it to your Android device (Android 7.0 / API 24 or higher) and tap to install (allow installing unknown apps from your file manager/browser if prompted).
3. Open **OmniDrive** and follow the guided in-app setup below.

---

## Detailed Step-by-Step Setup Guide (With Direct Links)

Because OmniDrive contains **no hardcoded developer credentials**, you connect it to your own free Google Cloud project in ~3 minutes. You only need to do this once!

### First Launch: Create Your Master Passphrase

1. Open **OmniDrive**.
2. Create and confirm a strong **Master Passphrase** (at least 8 characters).
   - *Important:* Remember or store this passphrase safely in a password manager. It derives the AES-256-GCM key used to encrypt and decrypt all your files and the CSV index across devices.
3. Tap **Create Passphrase & Continue to Setup**. OmniDrive will immediately open the **Guided Cloud Setup** screen.

---

### Step 1 — Create Your Free Google Cloud (or Firebase) Project

1. Open the Google Cloud Create Project page:
   - **Direct Link:** [https://console.cloud.google.com/projectcreate](https://console.cloud.google.com/projectcreate)
   - *(Optional Firebase alternative: [https://console.firebase.google.com/](https://console.firebase.google.com/) — every Firebase project automatically creates a backing Google Cloud project.)*
2. Enter a project name (for example, `OmniDrive-Personal`) and click **Create**.
3. Make sure your newly created project is selected in the top project switcher dropdown.

---

### Step 2 — Enable the Google Drive API

1. Open the Google Drive API page in Google Cloud Console:
   - **Direct Link:** [https://console.cloud.google.com/apis/library/drive.googleapis.com](https://console.cloud.google.com/apis/library/drive.googleapis.com)
2. Confirm your new project is selected at the top, then click **Enable**.

---

### Step 3 — Configure the OAuth Consent Screen & Add Your Test Gmail Accounts

1. Open the Google Cloud OAuth Consent Screen (Google Auth Platform):
   - **Direct Link:** [https://console.cloud.google.com/apis/credentials/consent](https://console.cloud.google.com/apis/credentials/consent)
   - *(If prompted with the newer Google Auth Platform UI, click **Get Started**, fill in App name `OmniDrive`, User support email = your email, Audience = **External**, Contact email = your email, and click **Create**.)*
2. **Add Required Scopes** (under *Data Access / Scopes*):
   - `https://www.googleapis.com/auth/drive.file` *(access only files/folders created by OmniDrive)*
   - `https://www.googleapis.com/auth/userinfo.email`
   - `https://www.googleapis.com/auth/userinfo.profile`
3. **Add Your Test Gmail Accounts** (under *Audience → Test users*):
   - Keep the Publishing status in **Testing** mode (free, no Google verification required, supports up to 100 Gmail accounts!).
   - In OmniDrive's **Step 2** card, add every Gmail address you want to combine into your storage pool, tap **Copy All**, then paste them into **Test users → + Add users** in Google Cloud Console and click **Save**.

---

### Step 4 — Create a Desktop OAuth 2.0 Client ID & Download JSON

1. Open the Google Cloud Credentials page:
   - **Direct Link:** [https://console.cloud.google.com/apis/credentials](https://console.cloud.google.com/apis/credentials)
2. Click **+ Create Credentials** → **OAuth client ID**.
3. For **Application type**, select **Desktop app**.
   - *Why Desktop app?* Google officially permits loopback `http://127.0.0.1:<port>` OAuth 2.0 + PKCE callbacks automatically for Desktop/Installed app clients—so you never hit `redirect_uri_mismatch` errors and never need to recompile the APK.
4. Name it `OmniDrive Android` and click **Create**.
5. In the confirmation popup (or credentials table), click **Download JSON** to save your `client_secret_*.json` file to your phone/computer.

---

### Step 5 — Import Credentials Into OmniDrive & Link Your Drives

1. Return to OmniDrive's **Guided Cloud Setup** screen (Step 3).
2. Tap **Import `client_secret_*.json` or `google-services.json`** and pick the JSON file you just downloaded.
   - *(Alternatively, paste your **Project ID**, **OAuth 2.0 Client ID**, and **OAuth 2.0 Client Secret** manually.)*
3. *(Optional)* In Step 4, adjust the **Per-Drive Safe Free Reserve** (default `1.0 GB` recommended) and Drive folder names (`OmniDrive_Pool` / `OmniDrive_Index`).
4. Tap **Save Credentials & Enter OmniDrive**.
5. On the **Dashboard** or **Drives** tab, tap **Link Primary Gmail Drive (#1)** to connect your first Gmail account (which hosts `OmniDrive_Index/omnidrive_index.csv.enc`), then tap **Link Another Gmail Drive** as many times as you like to expand your unified storage pool!

> **Multi-Device Sync Tip:** On a second phone, install OmniDrive, import the same OAuth credentials (or exported safe profile JSON), link **Drive #1** first, and enter the **same Master Passphrase** to automatically decrypt and sync your entire file tree and chunk map.

---

## Building From Source

### Prerequisites

- **JDK 11+** (recommended JDK 17)
- **Android SDK** (Compile SDK 36, Min SDK 24)
- **Gradle** (or Android Studio Ladybug / Meerkat+)

### Build Commands

```bash
# Clone the repository
git clone <your-repo-url>
cd OmniDrive

# Run unit tests (crypto, Smart-Fit allocator, CSV codec, JSON config importer)
gradle :app:testDebugUnitTest --tests com.example.OmniDriveCoreTests

# Assemble Debug APK
gradle :app:assembleDebug
```

The built APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.
*(Note: `app/google-services.json`, `firebase-applet-config.json`, and `client_secret*.json` are intentionally excluded via `.gitignore` so personal credentials are never committed to GitHub.)*

---

## Troubleshooting

| Issue | Cause & Fix |
|---|---|
| **`Error 403: access_denied` ("has not completed the Google verification process")** | Your Google Cloud project is in **Testing** mode and that specific Gmail address isn't listed yet. Open [OAuth Consent Screen → Audience → Test users](https://console.cloud.google.com/apis/credentials/consent), add the Gmail address, save, and retry. |
| **`Error 400: redirect_uri_mismatch`** | You created a *Web application* OAuth client instead of a **Desktop app** client. Open [Credentials Console](https://console.cloud.google.com/apis/credentials), create a **Desktop app** OAuth 2.0 Client ID, download its JSON, and re-import it in OmniDrive Setup. |
| **`403: Google Drive API has not been used in project ...`** | Enable the Drive API for your project at [Google Drive API Library](https://console.cloud.google.com/apis/library/drive.googleapis.com), wait ~60 seconds, and retry. |
| **Uploads paused on a Drive ("Below 1.00 GB floor")** | That Drive has less free space left than your configured safe reserve. Free space on that Google account, link another Gmail Drive, or adjust the reserve in **Vault → Configure Custom Setup**. |
