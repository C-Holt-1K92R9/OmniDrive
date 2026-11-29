package com.example.crypto

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class OAuthTokenBundle(
    val accessToken: String,
    val refreshToken: String?,
    val expiresAtEpochMs: Long,
    val authMode: String = AUTH_MODE_PKCE,
) {
    fun isExpired(skewMs: Long = 120_000L): Boolean =
        System.currentTimeMillis() + skewMs >= expiresAtEpochMs

    companion object {
        const val AUTH_MODE_PKCE = "PKCE"
        const val AUTH_MODE_GMS = "GMS_ACCOUNT"
    }
}

/**
 * Hardware-backed Android Keystore wrapper that encrypts OAuth tokens and the cached
 * derived Master Key before writing to private app storage. Raw passphrases are never persisted.
 */
class KeystoreCredentialVault(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    private var inMemoryMasterKey: SecretKey? = null

    private fun getOrCreateKeystoreKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun wrapBytes(plain: ByteArray): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKeystoreKey())
        val encrypted = cipher.doFinal(plain)
        val combined = JSONObject().apply {
            put("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            put("ct", Base64.encodeToString(encrypted, Base64.NO_WRAP))
        }
        return combined.toString()
    }

    private fun unwrapBytes(wrappedJson: String): ByteArray {
        val obj = JSONObject(wrappedJson)
        val iv = Base64.decode(obj.getString("iv"), Base64.NO_WRAP)
        val ct = Base64.decode(obj.getString("ct"), Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKeystoreKey(), GCMParameterSpec(128, iv))
        return cipher.doFinal(ct)
    }

    fun storeMasterKey(key: SecretKey, metadata: VaultMetadata) {
        inMemoryMasterKey = key
        val wrapped = wrapBytes(key.encoded)
        prefs.edit()
            .putString(KEY_WRAPPED_MASTER, wrapped)
            .putString(KEY_VAULT_META, metadata.toJson())
            .apply()
    }

    fun getMasterKey(): SecretKey? {
        inMemoryMasterKey?.let { return it }
        val wrapped = prefs.getString(KEY_WRAPPED_MASTER, null) ?: return null
        return runCatching {
            val raw = unwrapBytes(wrapped)
            SecretKeySpec(raw, "AES").also { inMemoryMasterKey = it }
        }.getOrNull()
    }

    fun getVaultMetadata(): VaultMetadata? {
        val json = prefs.getString(KEY_VAULT_META, null) ?: return null
        return runCatching { VaultMetadata.fromJson(json) }.getOrNull()
    }

    fun saveVaultMetadataOnly(metadata: VaultMetadata) {
        prefs.edit().putString(KEY_VAULT_META, metadata.toJson()).apply()
    }

    fun isVaultInitialized(): Boolean = prefs.contains(KEY_VAULT_META)

    fun isVaultUnlocked(): Boolean = getMasterKey() != null

    fun lockVault() {
        inMemoryMasterKey = null
        prefs.edit().remove(KEY_WRAPPED_MASTER).apply()
    }

    fun saveOAuthTokens(email: String, bundle: OAuthTokenBundle) {
        val json = JSONObject().apply {
            put("accessToken", bundle.accessToken)
            put("refreshToken", bundle.refreshToken ?: JSONObject.NULL)
            put("expiresAtEpochMs", bundle.expiresAtEpochMs)
            put("authMode", bundle.authMode)
        }.toString()
        val wrapped = wrapBytes(json.toByteArray(Charsets.UTF_8))
        prefs.edit().putString(tokenPrefKey(email), wrapped).apply()
    }

    fun getOAuthTokens(email: String): OAuthTokenBundle? {
        val wrapped = prefs.getString(tokenPrefKey(email), null) ?: return null
        return runCatching {
            val raw = unwrapBytes(wrapped).toString(Charsets.UTF_8)
            val obj = JSONObject(raw)
            OAuthTokenBundle(
                accessToken = obj.getString("accessToken"),
                refreshToken = if (obj.isNull("refreshToken")) null else obj.getString("refreshToken"),
                expiresAtEpochMs = obj.getLong("expiresAtEpochMs"),
                authMode = obj.optString("authMode", OAuthTokenBundle.AUTH_MODE_PKCE),
            )
        }.getOrNull()
    }

    fun removeOAuthTokens(email: String) {
        prefs.edit().remove(tokenPrefKey(email)).apply()
    }

    fun saveCustomCloudConfig(config: com.example.domain.CustomCloudConfig) {
        val wrapped = wrapBytes(config.toEncryptedJson().toByteArray(Charsets.UTF_8))
        prefs.edit().putString(KEY_CUSTOM_CLOUD_CONFIG, wrapped).apply()
    }

    fun getCustomCloudConfig(): com.example.domain.CustomCloudConfig {
        val wrapped = prefs.getString(KEY_CUSTOM_CLOUD_CONFIG, null)
            ?: return com.example.domain.CustomCloudConfig()
        return runCatching {
            val raw = unwrapBytes(wrapped).toString(Charsets.UTF_8)
            com.example.domain.CustomCloudConfig.fromEncryptedJson(raw)
        }.getOrElse { com.example.domain.CustomCloudConfig() }
    }

    fun resetCustomCloudConfig() {
        prefs.edit().remove(KEY_CUSTOM_CLOUD_CONFIG).apply()
    }

    private fun tokenPrefKey(email: String): String =
        "oauth_${VaultCryptoEngine.sha256Hex(email.lowercase().toByteArray(Charsets.UTF_8))}"

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "omnidrive_keystore_wrapper_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val PREFS_NAME = "omnidrive_secure_vault"
        private const val KEY_WRAPPED_MASTER = "wrapped_master_key"
        private const val KEY_VAULT_META = "vault_metadata_json"
        private const val KEY_CUSTOM_CLOUD_CONFIG = "wrapped_custom_cloud_config_v1"
    }
}
