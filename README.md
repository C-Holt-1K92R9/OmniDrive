# OmniDrive

**Unified, End-to-End Encrypted Multi-Gmail Cloud Storage Pool for Android**

OmniDrive connects as many Google (Gmail) accounts as you own and combines all of their Google Drive storage quotas into **one seamless, encrypted virtual file system**—with automatic multi-drive chunking for oversized files, cross-platform encrypted CSV indexing, strict per-drive free-space reserves so every Gmail account remains functional, and zero hardcoded developer credentials.

---

## Table of Contents

- [Motive — Why OmniDrive Exists](#motive--why-omnidrive-exists)
- [What OmniDrive Does](#what-omnidrive-does)
- [Architecture & Security Overview](#architecture--security-overview)
- [Quick Install (Prebuilt APK)](#quick-install-prebuilt-apk)
- [Detailed Step-by-Step Setup Guide (Matches In-App Setup)](#detailed-step-by-step-setup-guide-matches-in-app-setup)
  - [First Launch — Create Your Master Passphrase](#first-launch--create-your-master-passphrase)
  - [Step 1 — Create Google Cloud Project & Enable Google Drive API](#step-1--create-google-cloud-project--enable-google-drive-api)
  - [Step 2 — Create Desktop OAuth Client, Download JSON & Import (or Enter Manually)](#step-2--create-desktop-oauth-client-download-json--import-or-enter-manually)
  - [Step 3 — Add Your Gmail Accounts in the External Test Users Field](#step-3--add-your-gmail-accounts-in-the-external-test-users-field)
  - [Step 4 — Configure Per-Drive Reserve & Link Your Gmail Drives In-App](#step-4--configure-per-drive-reserve--link-your-gmail-drives-in-app)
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

- **Unlimited Gmail Drive Pooling:** Connect as many Gmail accounts as you like right inside the app (via the native in-app account picker and in-app Google sign-in sheet) and monitor combined Total Capacity, Used Storage, Usable Free Space, and per-Drive Reserve Health from a live Material You dashboard.
- **Smart-Fit Allocation & Automatic Multi-Drive Chunking:**
  - When a file fits inside a single Drive's usable free space (preferring secondary Drives first to keep Drive #1 spacious), OmniDrive stores it as one encrypted object.
  - When a file is larger than any single Drive's available space, OmniDrive **automatically splits the encrypted stream across multiple Drives** and seamlessly **decrypts, verifies SHA-256 integrity, and reassembles it into one file** on download.
- **Strict Per-Drive Safe Free Reserve (Default 1.00 GB, Customizable):**
  - Keeps at least **1.00 GB free on every linked Drive** (configurable from `0.5 GB` to `5.0 GB`) so every Gmail account stays functional and never hits quota lockout.
  - On Drive #1, the protected reserve also guarantees permanent space for the encrypted CSV master index.
- **Virtual File System UI:** Browse your unified pool like a native file manager with breadcrumbs, virtual folders, search, sorting, list/grid views, rename/move/delete, and a File Inspector showing the exact chunk-to-Drive map.
- **Cross-Platform Encrypted CSV Master Index:** Stores an encrypted RFC-4180 CSV directory & chunk manifest (`OmniDrive_Index/omnidrive_index.csv.enc`) plus vault parameters (`omnidrive_vault.meta`) on Drive #1, cached locally in Room for instant browsing and portable CSV inspection/export.
- **Zero-Permission Media & Document Handling:** Uses Android's native Storage Access Framework (`OpenDocument` / `CreateDocument`) and Photo Picker (`PickVisualMedia`)—never requests broad external storage permissions.
- **Guided In-App Self-Hosting Setup:** On first launch, right after creating your Master Passphrase, OmniDrive opens a 4-step Setup Wizard with exact direct links to Google Cloud Console & Google Auth Platform plus one-tap `client_secret_*.json` import or manual credential entry.

---

## Architecture & Security Overview

| Layer | Implementation |
|---|---|
| **Encryption** | `AES-256-GCM` with unique 96-bit random IV per file/chunk + AAD binding (`nodeId:chunkIndex`) |
| **Key Derivation** | `PBKDF2WithHmacSHA256` (600,000 iterations, random 256-bit salt); raw passphrase is never stored |
| **Local Secret Storage** | Hardware-backed **Android Keystore** (`AES/GCM/NoPadding`) wraps the cached derived master key, OAuth tokens, and custom OAuth client secrets |
| **In-App OAuth 2.0 Flow** | Native Android Account Picker + in-app **Chrome Custom Tabs** with RFC 8252 loopback (`127.0.0.1` ephemeral port), **PKCE (`S256`)**, constant-time `state` verification, automatic return to OmniDrive (`omnidrive://oauth-callback` signal without exposing tokens), and silent `refresh_token` renewal |
| **Local Cache** | Room SQLite (`linked_accounts`, `virtual_nodes`, `file_chunks`, `transfer_jobs`) |
| **Google Drive API** | Direct REST API v3 over HTTPS (`drive.file` least-privilege scope, 256 KiB-aligned resumable uploads) |
| **UI** | Jetpack Compose + Material Design 3 (Dynamic Material You colors + adaptive `NavigationBar` / `NavigationRail`) |

---

## Quick Install (Prebuilt APK)

1. Download **`Compiled APK/OmniDrive.apk`** from this repository.
2. Transfer it to your Android device (Android 7.0 / API 24 or higher) and tap to install (allow installing unknown apps from your file manager/browser if prompted).
3. Open **OmniDrive** and follow the exact 4-step setup below (the same 4 steps are built directly into the app!).

---

## Detailed Step-by-Step Setup Guide (Matches In-App Setup)

Because OmniDrive contains **no hardcoded developer credentials**, you connect it to your own free Google Cloud project in ~3 minutes. You only need to do this once!

### First Launch — Create Your Master Passphrase

1. Open **OmniDrive**.
2. Create and confirm a strong **Master Passphrase** (at least 8 characters).
   - *Important:* Save this passphrase safely in a password manager. It derives the AES-256-GCM key used to encrypt and decrypt all your files and the CSV master index across devices.
3. Tap **Create Passphrase & Continue to Setup**. OmniDrive immediately opens the **Guided Cloud Setup** screen.

---

### Step 1 — Create Google Cloud Project & Enable Google Drive API

1. **Create your free Google Cloud project:**
   - **Direct Link:** [https://console.cloud.google.com/projectcreate](https://console.cloud.google.com/projectcreate)
   - *(Optional Firebase alternative: [https://console.firebase.google.com/](https://console.firebase.google.com/) — every Firebase project automatically creates a backing Google Cloud project.)*
   - Enter a project name (e.g., `OmniDrive-Personal`) and click **Create**, then make sure your new project is selected in the top project switcher dropdown.
2. **Enable the Google Drive API:**
   - **Direct Link:** [https://console.cloud.google.com/apis/library/drive.googleapis.com](https://console.cloud.google.com/apis/library/drive.googleapis.com)
   - Confirm your new project is selected at the top and click **Enable**.

---

### Step 2 — Create Desktop OAuth Client, Download JSON & Import (or Enter Manually)

1. **Open Google Auth Platform → Clients:**
   - **Direct Link:** [https://console.cloud.google.com/auth/clients](https://console.cloud.google.com/auth/clients)
   - *(Classic Credentials Console fallback: [https://console.cloud.google.com/apis/credentials](https://console.cloud.google.com/apis/credentials))*
2. If Google prompts you to configure OAuth Branding / Consent first:
   - Click **Get Started**.
   - **App name:** `OmniDrive`
   - **User support email:** select your Gmail address.
   - **Audience:** select **External**.
   - **Contact information:** enter your Gmail address, accept the policy, and click **Create**.
3. On the **Clients** page, click **+ Create client**:
   - **Application type:** select **Desktop app** *(important—Desktop app automatically supports loopback `127.0.0.1` PKCE sign-in with zero `redirect_uri_mismatch` errors and no APK rebuilds!)*.
   - **Name:** `OmniDrive Android`
   - Click **Create**.
4. Click **Download JSON** to save `client_secret_*.json` to your device.
5. In OmniDrive **Step 2**:
   - Tap **Import Downloaded `client_secret_*.json`** and pick the file you just downloaded, **or**
   - Paste your **OAuth 2.0 Client ID** and **OAuth 2.0 Client Secret** manually (both are required for Desktop OAuth clients; your secret is encrypted locally via Android Keystore).

---

### Step 3 — Add Your Gmail Accounts in the External Test Users Field

Because your private Google Cloud project stays in **Testing** mode (100% free, no Google app verification needed), Google only allows Gmail addresses listed as **External Test users** (up to 100 accounts) to sign in.

1. **Open Google Auth Platform → Audience (Test users):**
   - **Direct Link:** [https://console.cloud.google.com/auth/audience](https://console.cloud.google.com/auth/audience)
   - *(Or open [Google Auth Platform → Clients](https://console.cloud.google.com/auth/clients) and select **Audience** from the left navigation menu.)*
2. Verify **User type** is **External** and **Publishing status** is **Testing**.
3. Scroll down to **Test users**, click **+ Add users**, and **add every Gmail address you want to connect in the External test users field**, then click **Save**.
4. *(Optional check)* Under **Data Access**, verify that `drive.file`, `userinfo.email`, and `userinfo.profile` scopes are allowed (Google grants them automatically during sign-in).

---

### Step 4 — Configure Per-Drive Reserve & Link Your Gmail Drives In-App

1. In OmniDrive **Step 4**, choose your **Per-Drive Safe Free Reserve** (default **`1.0 GB`** recommended—guarantees at least 1 GB remains free on every linked Drive so every Gmail account stays functional) and optionally customize the Drive folder names (`OmniDrive_Pool` and `OmniDrive_Index`).
2. Tap **Save Credentials & Enter OmniDrive**.
3. On the **Dashboard** or **Drives** tab, tap **Link Primary Gmail Drive (#1)**:
   - Tap **Choose or Add Gmail Account (In-App Picker)** to pick an account right inside the app (or tap **Direct Google Sign-In (In-App Sheet)**).
   - Confirm Google Drive permission in the in-app Google sign-in sheet—OmniDrive automatically returns to the app and adds the Drive to your unified pool!
4. Repeat **Add Drive / Link Another Gmail Drive** for every additional Gmail account you added in Step 3.

> **Multi-Device Sync Tip:** On a second phone, install OmniDrive, import the same `client_secret_*.json` (or enter the same Client ID & Secret), link **Drive #1** first, and enter the **same Master Passphrase** to automatically decrypt and sync your entire file tree and chunk map.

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
| **`Error 403: access_denied` ("has not completed the Google verification process")** | Your Google Cloud project is in **Testing** mode and that Gmail address isn't listed yet. Open [Google Auth Platform → Audience (Test users)](https://console.cloud.google.com/auth/audience), add the Gmail address in the **External test users** field, click **Save**, and retry. |
| **`Error 400: redirect_uri_mismatch`** | You created a *Web application* OAuth client instead of a **Desktop app** client. Open [Google Auth Platform → Clients](https://console.cloud.google.com/auth/clients), create a **Desktop app** OAuth client, download its JSON, and re-import it in OmniDrive Setup Step 2. |
| **`Google requires your OAuth Client Secret`** | Desktop app OAuth clients require both **Client ID** and **Client Secret** during token exchange. Open OmniDrive Setup **Step 2** and import `client_secret_*.json` (or paste your Client Secret manually), then save and retry. |
| **`403: Google Drive API has not been used in project ...`** | Enable the Drive API for your project at [Google Drive API Library](https://console.cloud.google.com/apis/library/drive.googleapis.com), wait ~60 seconds, and retry. |
| **Uploads paused on a Drive ("Below 1.00 GB floor")** | That Drive has less free space left than your configured safe reserve. Free space on that Google account, link another Gmail Drive, or adjust the reserve in **Vault → Open Guided Cloud & OAuth Setup**. |
