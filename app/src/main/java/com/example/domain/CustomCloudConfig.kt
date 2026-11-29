package com.example.domain

import com.squareup.moshi.Moshi
import com.squareup.moshi.Types

enum class OAuthBackendMode(val wireValue: String) {
    BUILTIN_GMS("BUILTIN_GMS"),
    CUSTOM_OAUTH_PKCE("CUSTOM_OAUTH_PKCE"),
    ;

    companion object {
        fun fromWire(raw: String?): OAuthBackendMode =
            entries.firstOrNull { it.wireValue.equals(raw, ignoreCase = true) } ?: CUSTOM_OAUTH_PKCE
    }
}

/**
 * User-customizable Bring-Your-Own (BYO) Google Cloud / Firebase, OAuth, test-email,
 * and storage-pool configuration persisted securely via Android Keystore.
 */
data class CustomCloudConfig(
    val oauthMode: OAuthBackendMode = OAuthBackendMode.CUSTOM_OAUTH_PKCE,
    val firebaseProjectId: String = "",
    val firebaseProjectNumber: String = "",
    val firebaseAppId: String = "",
    val firebaseApiKey: String = "",
    val customOAuthClientId: String = "",
    val customOAuthClientSecret: String = "",
    val testEmails: List<String> = emptyList(),
    val perDriveReserveBytes: Long = StoragePoolAllocator.PER_DRIVE_RESERVE_BYTES,
    val poolFolderName: String = DEFAULT_POOL_FOLDER_NAME,
    val indexFolderName: String = DEFAULT_INDEX_FOLDER_NAME,
) {
    val isCustomOAuthReady: Boolean
        get() = oauthMode == OAuthBackendMode.CUSTOM_OAUTH_PKCE &&
            CustomConfigParser.isValidOAuthClientId(customOAuthClientId)

    val effectivePoolFolderName: String
        get() = CustomConfigParser.sanitizeFolderName(poolFolderName, DEFAULT_POOL_FOLDER_NAME)

    val effectiveIndexFolderName: String
        get() = CustomConfigParser.sanitizeFolderName(indexFolderName, DEFAULT_INDEX_FOLDER_NAME)

    val effectiveReserveBytes: Long
        get() = perDriveReserveBytes.coerceIn(MIN_RESERVE_BYTES, MAX_RESERVE_BYTES)

    fun toEncryptedJson(): String {
        val map = linkedMapOf<String, Any?>(
            "schemaVersion" to 1,
            "oauthMode" to oauthMode.wireValue,
            "firebaseProjectId" to firebaseProjectId.trim(),
            "firebaseProjectNumber" to firebaseProjectNumber.trim(),
            "firebaseAppId" to firebaseAppId.trim(),
            "firebaseApiKey" to firebaseApiKey.trim(),
            "customOAuthClientId" to customOAuthClientId.trim(),
            "customOAuthClientSecret" to customOAuthClientSecret.trim(),
            "testEmails" to testEmails,
            "perDriveReserveBytes" to effectiveReserveBytes,
            "poolFolderName" to effectivePoolFolderName,
            "indexFolderName" to effectiveIndexFolderName,
        )
        return CustomConfigParser.mapAdapter.toJson(map)
    }

    companion object {
        const val DEFAULT_POOL_FOLDER_NAME = "OmniDrive_Pool"
        const val DEFAULT_INDEX_FOLDER_NAME = "OmniDrive_Index"
        const val MIN_RESERVE_BYTES = 536_870_912L // 0.5 GiB
        const val MAX_RESERVE_BYTES = 5L * 1_073_741_824L // 5.0 GiB

        val RESERVE_PRESET_OPTIONS_BYTES: List<Pair<String, Long>> = listOf(
            "0.5 GB" to 536_870_912L,
            "1.0 GB" to 1_073_741_824L,
            "1.5 GB" to 1_610_612_736L,
            "2.0 GB" to 2L * 1_073_741_824L,
            "3.0 GB" to 3L * 1_073_741_824L,
            "5.0 GB" to 5L * 1_073_741_824L,
        )

        fun fromEncryptedJson(raw: String): CustomCloudConfig {
            val map = CustomConfigParser.parseJsonObjectMap(raw)
                ?: throw IllegalArgumentException("Invalid configuration JSON.")
            val emails = (map["testEmails"] as? List<*>)
                .orEmpty()
                .mapNotNull { (it as? String)?.trim()?.lowercase() }
                .filter { CustomConfigParser.isValidEmail(it) }
                .distinct()
            val reserve = (map["perDriveReserveBytes"] as? Number)?.toLong()
                ?: StoragePoolAllocator.PER_DRIVE_RESERVE_BYTES
            return CustomCloudConfig(
                oauthMode = OAuthBackendMode.fromWire(map.stringField("oauthMode")),
                firebaseProjectId = map.stringField("firebaseProjectId"),
                firebaseProjectNumber = map.stringField("firebaseProjectNumber"),
                firebaseAppId = map.stringField("firebaseAppId"),
                firebaseApiKey = map.stringField("firebaseApiKey"),
                customOAuthClientId = map.stringField("customOAuthClientId"),
                customOAuthClientSecret = map.stringField("customOAuthClientSecret"),
                testEmails = emails,
                perDriveReserveBytes = reserve.coerceIn(MIN_RESERVE_BYTES, MAX_RESERVE_BYTES),
                poolFolderName = CustomConfigParser.sanitizeFolderName(
                    map.stringField("poolFolderName").ifBlank { DEFAULT_POOL_FOLDER_NAME },
                    DEFAULT_POOL_FOLDER_NAME,
                ),
                indexFolderName = CustomConfigParser.sanitizeFolderName(
                    map.stringField("indexFolderName").ifBlank { DEFAULT_INDEX_FOLDER_NAME },
                    DEFAULT_INDEX_FOLDER_NAME,
                ),
            )
        }
    }
}

data class ImportedConfigResult(
    val config: CustomCloudConfig,
    val sourceLabel: String,
    val summaryNote: String,
)

private fun Map<*, *>.stringField(key: String): String =
    (this[key] as? String)?.trim().orEmpty()

private fun Map<*, *>.mapField(key: String): Map<*, *>? =
    this[key] as? Map<*, *>

private fun Map<*, *>.listField(key: String): List<*>? =
    this[key] as? List<*>

/**
 * Parses imported Google Cloud OAuth credentials (`client_secret_*.json`),
 * Firebase `google-services.json`, or OmniDrive shareable profile JSON files.
 * Uses Moshi for strict, portable JSON parsing across both Android and JVM unit tests.
 */
object CustomConfigParser {
    private const val MAX_IMPORT_CHARS = 262_144
    private val EMAIL_REGEX = Regex("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$")
    private val CLIENT_ID_REGEX = Regex("^[A-Za-z0-9._\\-]{8,160}$")
    private val FOLDER_SAFE_REGEX = Regex("[^A-Za-z0-9._ \\-]")

    private val moshi: Moshi = Moshi.Builder().build()
    internal val mapAdapter = moshi.adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java),
    )

    internal fun parseJsonObjectMap(rawJson: String): Map<String, Any?>? =
        mapAdapter.fromJson(rawJson.trim())

    fun isValidEmail(email: String): Boolean {
        val trimmed = email.trim()
        return trimmed.length in 5..254 && EMAIL_REGEX.matches(trimmed)
    }

    fun isValidOAuthClientId(clientId: String): Boolean {
        val trimmed = clientId.trim()
        return trimmed.isNotEmpty() && CLIENT_ID_REGEX.matches(trimmed) && trimmed.contains(".")
    }

    fun sanitizeFolderName(raw: String, fallback: String): String {
        val cleaned = raw.trim()
            .replace("..", "")
            .replace(FOLDER_SAFE_REGEX, "_")
            .trim()
            .take(48)
        return if (cleaned.isEmpty() || cleaned == ".") fallback else cleaned
    }

    /**
     * Exports a shareable JSON profile for syncing non-secret setup across devices.
     * Deliberately excludes OAuth Client Secret and Firebase API Key so secrets are never exported in plaintext.
     */
    fun exportSafeProfileJson(config: CustomCloudConfig): String {
        val map = linkedMapOf<String, Any?>(
            "format" to "omnidrive_custom_config",
            "schemaVersion" to 1,
            "oauthMode" to config.oauthMode.wireValue,
            "firebaseProjectId" to config.firebaseProjectId.trim(),
            "firebaseProjectNumber" to config.firebaseProjectNumber.trim(),
            "firebaseAppId" to config.firebaseAppId.trim(),
            "customOAuthClientId" to config.customOAuthClientId.trim(),
            "testEmails" to config.testEmails,
            "perDriveReserveBytes" to config.effectiveReserveBytes,
            "poolFolderName" to config.effectivePoolFolderName,
            "indexFolderName" to config.effectiveIndexFolderName,
        )
        return mapAdapter.indent("  ").toJson(map)
    }

    fun parseImportedJson(
        rawJson: String,
        existing: CustomCloudConfig,
    ): ImportedConfigResult {
        if (rawJson.length > MAX_IMPORT_CHARS) {
            throw IllegalArgumentException("JSON file is too large (max 256 KB).")
        }
        val root = parseJsonObjectMap(rawJson)
            ?: throw IllegalArgumentException("Selected file is not a valid JSON object.")

        // 1. Google Cloud OAuth Desktop / Installed or Web credentials JSON (`client_secret_*.json`)
        val installedObj = root.mapField("installed")
        val webObj = root.mapField("web")
        val oauthSection = installedObj ?: webObj
        if (oauthSection != null && oauthSection.containsKey("client_id")) {
            val clientId = oauthSection.stringField("client_id")
            val clientSecret = oauthSection.stringField("client_secret")
            val projectId = oauthSection.stringField("project_id")
                .ifBlank { existing.firebaseProjectId }
            if (!isValidOAuthClientId(clientId)) {
                throw IllegalArgumentException("Invalid OAuth client_id inside imported credentials JSON.")
            }
            val updated = existing.copy(
                oauthMode = OAuthBackendMode.CUSTOM_OAUTH_PKCE,
                firebaseProjectId = projectId,
                customOAuthClientId = clientId,
                customOAuthClientSecret = clientSecret.ifBlank { existing.customOAuthClientSecret },
            )
            val kind = if (installedObj != null) "Desktop/Installed OAuth JSON" else "Web OAuth JSON"
            return ImportedConfigResult(
                config = updated,
                sourceLabel = kind,
                summaryNote = if (installedObj != null) {
                    "Loaded project '$projectId' & Desktop OAuth Client ID. Custom PKCE mode enabled."
                } else {
                    "Loaded Web OAuth Client ID from '$projectId'. Tip: Google Desktop App clients work best for loopback OAuth."
                },
            )
        }

        // 2. Firebase `google-services.json`
        val projectInfo = root.mapField("project_info")
        val clientsArray = root.listField("client")
        if (projectInfo != null && !clientsArray.isNullOrEmpty()) {
            val projectId = projectInfo.stringField("project_id")
                .ifBlank { existing.firebaseProjectId }
            val projectNumber = projectInfo.stringField("project_number")
                .ifBlank { existing.firebaseProjectNumber }
            val firstClient = clientsArray.firstOrNull() as? Map<*, *>
            val appId = firstClient?.mapField("client_info")
                ?.stringField("mobilesdk_app_id")
                .orEmpty()
                .ifBlank { existing.firebaseAppId }
            val apiKey = (firstClient?.listField("api_key")?.firstOrNull() as? Map<*, *>)
                ?.stringField("current_key")
                .orEmpty()
                .ifBlank { existing.firebaseApiKey }

            // Prefer client_type 3 (Web/Desktop OAuth client) if present; fall back to client_type 1
            var discoveredClientId = ""
            val oauthClients = firstClient?.listField("oauth_client").orEmpty()
            for (entry in oauthClients) {
                val oc = entry as? Map<*, *> ?: continue
                val cid = oc.stringField("client_id")
                val ctype = (oc["client_type"] as? Number)?.toInt() ?: 0
                if (ctype == 3 && isValidOAuthClientId(cid)) {
                    discoveredClientId = cid
                    break
                }
                if (discoveredClientId.isEmpty() && isValidOAuthClientId(cid)) {
                    discoveredClientId = cid
                }
            }

            val updated = existing.copy(
                firebaseProjectId = projectId,
                firebaseProjectNumber = projectNumber,
                firebaseAppId = appId,
                firebaseApiKey = apiKey,
                customOAuthClientId = discoveredClientId.ifBlank { existing.customOAuthClientId },
            )
            return ImportedConfigResult(
                config = updated,
                sourceLabel = "Firebase google-services.json",
                summaryNote = "Imported Firebase project '$projectId' (#$projectNumber). To authenticate with your own project on this APK, paste/import a Desktop OAuth Client ID & Secret from Google Cloud Console.",
            )
        }

        // 3. OmniDrive exported custom profile JSON
        if (root.stringField("format") == "omnidrive_custom_config") {
            val imported = CustomCloudConfig.fromEncryptedJson(rawJson)
            val merged = imported.copy(
                customOAuthClientSecret = imported.customOAuthClientSecret.ifBlank { existing.customOAuthClientSecret },
                firebaseApiKey = imported.firebaseApiKey.ifBlank { existing.firebaseApiKey },
            )
            return ImportedConfigResult(
                config = merged,
                sourceLabel = "OmniDrive Profile JSON",
                summaryNote = "Imported profile (${merged.testEmails.size} test email(s), reserve ${ByteFormatters.formatBytes(merged.effectiveReserveBytes)}/Drive).",
            )
        }

        throw IllegalArgumentException(
            "Unrecognized JSON format. Select a Google Cloud client_secret_*.json, Firebase google-services.json, or OmniDrive profile JSON.",
        )
    }
}
