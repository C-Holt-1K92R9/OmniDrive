package com.example.crypto

import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class EncryptedPayload(
    val ivBase64: String,
    val cipherBytes: ByteArray,
)

data class VaultMetadata(
    val version: Int = CURRENT_VERSION,
    val kdf: String = KDF_ALGORITHM,
    val iterations: Int = DEFAULT_ITERATIONS,
    val saltBase64: String,
    val sentinelIvBase64: String,
    val sentinelCipherBase64: String,
) {
    fun toJson(): String = JSONObject().apply {
        put("version", version)
        put("kdf", kdf)
        put("iterations", iterations)
        put("saltBase64", saltBase64)
        put("sentinelIvBase64", sentinelIvBase64)
        put("sentinelCipherBase64", sentinelCipherBase64)
    }.toString(2)

    companion object {
        const val CURRENT_VERSION = 1
        const val KDF_ALGORITHM = "PBKDF2WithHmacSHA256"
        const val DEFAULT_ITERATIONS = 600_000

        fun fromJson(json: String): VaultMetadata {
            val obj = JSONObject(json)
            return VaultMetadata(
                version = obj.optInt("version", CURRENT_VERSION),
                kdf = obj.optString("kdf", KDF_ALGORITHM),
                iterations = obj.optInt("iterations", DEFAULT_ITERATIONS),
                saltBase64 = obj.getString("saltBase64"),
                sentinelIvBase64 = obj.getString("sentinelIvBase64"),
                sentinelCipherBase64 = obj.getString("sentinelCipherBase64"),
            )
        }
    }
}

object VaultCryptoEngine {
    private const val AES_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_IV_LENGTH_BYTES = 12
    private const val GCM_TAG_BITS = 128
    const val GCM_TAG_OVERHEAD_BYTES = 16L
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 32
    private const val SENTINEL_PLAINTEXT = "OMNIDRIVE_VAULT_V1_VERIFIED"
    private const val SENTINEL_AAD = "OMNIDRIVE_VAULT_SENTINEL_V1"
    const val CSV_INDEX_AAD = "OMNIDRIVE_INDEX_CSV_V1"

    private val secureRandom = SecureRandom()

    fun createNewVault(passphrase: CharArray): Pair<SecretKey, VaultMetadata> {
        require(passphrase.size >= 8) { "Master passphrase must be at least 8 characters." }
        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val key = deriveMasterKey(passphrase, salt, VaultMetadata.DEFAULT_ITERATIONS)
        val encryptedSentinel = encryptBytes(
            plainBytes = SENTINEL_PLAINTEXT.toByteArray(Charsets.UTF_8),
            key = key,
            aad = SENTINEL_AAD.toByteArray(Charsets.UTF_8),
        )
        val metadata = VaultMetadata(
            saltBase64 = Base64Codec.encode(salt),
            sentinelIvBase64 = encryptedSentinel.ivBase64,
            sentinelCipherBase64 = Base64Codec.encode(encryptedSentinel.cipherBytes),
        )
        return key to metadata
    }

    fun unlockVault(passphrase: CharArray, metadata: VaultMetadata): SecretKey {
        val salt = Base64Codec.decode(metadata.saltBase64)
        val key = deriveMasterKey(passphrase, salt, metadata.iterations)
        val sentinelCipher = Base64Codec.decode(metadata.sentinelCipherBase64)
        val decrypted = try {
            decryptBytes(
                cipherBytes = sentinelCipher,
                ivBase64 = metadata.sentinelIvBase64,
                key = key,
                aad = SENTINEL_AAD.toByteArray(Charsets.UTF_8),
            )
        } catch (e: AEADBadTagException) {
            throw IllegalArgumentException("Incorrect master passphrase. Unable to unlock vault.", e)
        }
        val text = decrypted.toString(Charsets.UTF_8)
        if (text != SENTINEL_PLAINTEXT) {
            throw IllegalArgumentException("Vault verification sentinel mismatch.")
        }
        return key
    }

    fun deriveMasterKey(passphrase: CharArray, salt: ByteArray, iterations: Int): SecretKey {
        val factory = SecretKeyFactory.getInstance(VaultMetadata.KDF_ALGORITHM)
        val spec = PBEKeySpec(passphrase, salt, iterations, KEY_BITS)
        val encoded = try {
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return SecretKeySpec(encoded, "AES")
    }

    fun encryptBytes(plainBytes: ByteArray, key: SecretKey, aad: ByteArray): EncryptedPayload {
        val iv = ByteArray(GCM_IV_LENGTH_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance(AES_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(aad)
        val cipherBytes = cipher.doFinal(plainBytes)
        return EncryptedPayload(
            ivBase64 = Base64Codec.encode(iv),
            cipherBytes = cipherBytes,
        )
    }

    fun decryptBytes(cipherBytes: ByteArray, ivBase64: String, key: SecretKey, aad: ByteArray): ByteArray {
        val iv = Base64Codec.decode(ivBase64)
        val cipher = Cipher.getInstance(AES_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(aad)
        return cipher.doFinal(cipherBytes)
    }

    /**
     * Streams up to [plainByteCount] bytes from [input], encrypting with AES-256-GCM into [destFile].
     * Also updates [fullFileDigest] with plaintext bytes and returns IV + chunk plaintext SHA-256 + exact bytes written.
     */
    fun encryptStreamSliceToFile(
        input: InputStream,
        plainByteCount: Long,
        destFile: File,
        key: SecretKey,
        aad: ByteArray,
        fullFileDigest: MessageDigest,
        onBytesRead: (Long) -> Unit = {},
    ): StreamEncryptResult {
        val iv = ByteArray(GCM_IV_LENGTH_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance(AES_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(aad)

        val chunkDigest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var remaining = plainByteCount
        var totalPlainRead = 0L
        var totalCipherWritten = 0L

        destFile.outputStream().buffered().use { out ->
            while (remaining > 0L) {
                val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                val read = input.read(buffer, 0, toRead)
                if (read == -1) break
                fullFileDigest.update(buffer, 0, read)
                chunkDigest.update(buffer, 0, read)
                val encryptedBlock = cipher.update(buffer, 0, read)
                if (encryptedBlock != null && encryptedBlock.isNotEmpty()) {
                    out.write(encryptedBlock)
                    totalCipherWritten += encryptedBlock.size
                }
                remaining -= read
                totalPlainRead += read
                onBytesRead(read.toLong())
            }
            val finalBlock = cipher.doFinal()
            if (finalBlock.isNotEmpty()) {
                out.write(finalBlock)
                totalCipherWritten += finalBlock.size
            }
            out.flush()
        }

        return StreamEncryptResult(
            ivBase64 = Base64Codec.encode(iv),
            plainBytesRead = totalPlainRead,
            encryptedBytesWritten = totalCipherWritten,
            chunkPlainSha256 = chunkDigest.digest().toHexString(),
        )
    }

    /**
     * Streams encrypted bytes from [encryptedFile], authenticates AES-256-GCM tag + AAD,
     * and appends verified plaintext bytes to [output]. Throws [AEADBadTagException] if tampered.
     */
    fun decryptFileToStream(
        encryptedFile: File,
        ivBase64: String,
        key: SecretKey,
        aad: ByteArray,
        output: OutputStream,
        fullFileDigest: MessageDigest,
    ): String {
        val iv = Base64Codec.decode(ivBase64)
        val cipher = Cipher.getInstance(AES_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(aad)

        val chunkDigest = MessageDigest.getInstance("SHA-256")
        val tempVerifiedPlain = File.createTempFile("omnidrive_dec_", ".tmp", encryptedFile.parentFile)
        try {
            val buffer = ByteArray(64 * 1024)
            tempVerifiedPlain.outputStream().buffered().use { plainOut ->
                encryptedFile.inputStream().buffered().use { encIn ->
                    while (true) {
                        val read = encIn.read(buffer)
                        if (read == -1) break
                        val dec = cipher.update(buffer, 0, read)
                        if (dec != null && dec.isNotEmpty()) {
                            plainOut.write(dec)
                            chunkDigest.update(dec)
                        }
                    }
                }
                val finalPlain = cipher.doFinal()
                if (finalPlain.isNotEmpty()) {
                    plainOut.write(finalPlain)
                    chunkDigest.update(finalPlain)
                }
                plainOut.flush()
            }

            // Copy only AFTER GCM authentication tag has succeeded
            tempVerifiedPlain.inputStream().buffered().use { verifiedIn ->
                while (true) {
                    val read = verifiedIn.read(buffer)
                    if (read == -1) break
                    output.write(buffer, 0, read)
                    fullFileDigest.update(buffer, 0, read)
                }
            }
            return chunkDigest.digest().toHexString()
        } finally {
            tempVerifiedPlain.delete()
        }
    }

    fun chunkAad(nodeId: String, chunkIndex: Int): ByteArray =
        "OMNIDRIVE_CHUNK_V1|$nodeId|$chunkIndex".toByteArray(Charsets.UTF_8)

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()

    fun ByteArray.toHexString(): String = joinToString("") { "%02x".format(it) }
}

private object Base64Codec {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private val DECODE_TABLE = IntArray(128) { -1 }.apply {
        ALPHABET.forEachIndexed { idx, ch -> this[ch.code] = idx }
    }

    fun encode(data: ByteArray): String {
        val sb = StringBuilder((data.size + 2) / 3 * 4)
        var i = 0
        while (i < data.size) {
            val b0 = data[i].toInt() and 0xFF
            val hasB1 = i + 1 < data.size
            val hasB2 = i + 2 < data.size
            val b1 = if (hasB1) data[i + 1].toInt() and 0xFF else 0
            val b2 = if (hasB2) data[i + 2].toInt() and 0xFF else 0
            sb.append(ALPHABET[b0 shr 2])
            sb.append(ALPHABET[((b0 and 0x03) shl 4) or (b1 shr 4)])
            sb.append(if (hasB1) ALPHABET[((b1 and 0x0F) shl 2) or (b2 shr 6)] else '=')
            sb.append(if (hasB2) ALPHABET[b2 and 0x3F] else '=')
            i += 3
        }
        return sb.toString()
    }

    fun decode(encoded: String): ByteArray {
        val cleaned = encoded.trim()
        val out = ByteArray((cleaned.length * 3) / 4)
        var outIdx = 0
        var buf = 0
        var bits = 0
        for (ch in cleaned) {
            if (ch == '=') break
            val code = ch.code
            if (code >= 128) continue
            val value = DECODE_TABLE[code]
            if (value < 0) continue
            buf = (buf shl 6) or value
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out[outIdx++] = ((buf shr bits) and 0xFF).toByte()
            }
        }
        return out.copyOf(outIdx)
    }
}

data class StreamEncryptResult(
    val ivBase64: String,
    val plainBytesRead: Long,
    val encryptedBytesWritten: Long,
    val chunkPlainSha256: String,
)
