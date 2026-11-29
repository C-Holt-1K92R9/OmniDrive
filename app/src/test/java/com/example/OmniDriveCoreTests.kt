package com.example

import com.example.crypto.VaultCryptoEngine
import com.example.data.local.FileChunkEntity
import com.example.data.local.VirtualNodeEntity
import com.example.domain.AllocationPlanResult
import com.example.domain.CsvIndexCodec
import com.example.domain.DriveCapacitySnapshot
import com.example.domain.IndexReserveHealth
import com.example.domain.StoragePoolAllocator
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import javax.crypto.AEADBadTagException

class OmniDriveCoreTests {
    private val oneGiB = StoragePoolAllocator.PER_DRIVE_RESERVE_BYTES

    @Test
    fun primaryDriveStrictlyProtectsOneGiBIndexReserve() {
        val drive1 = DriveCapacitySnapshot(
            email = "primary@gmail.com",
            displayName = "Primary",
            isPrimaryIndexHost = true,
            totalQuotaBytes = 15L * oneGiB,
            usedQuotaBytes = 14L * oneGiB,
            poolFolderId = "pool_1",
        )

        assertEquals(oneGiB, drive1.rawFreeBytes)
        assertEquals(0L, drive1.usableFreeBytes)
        assertEquals(IndexReserveHealth.TIGHT, drive1.reserveHealth)

        val result = StoragePoolAllocator.planAllocation(1024L, listOf(drive1))
        assertTrue(result is AllocationPlanResult.InsufficientSpace)
        val insufficient = result as AllocationPlanResult.InsufficientSpace
        assertEquals(0L, insufficient.availableUsablePoolBytes)
        assertEquals(oneGiB, insufficient.totalReserveProtectedBytes)
        assertEquals(1, insufficient.driveCount)
    }

    @Test
    fun everySecondaryDriveStrictlyProtectsOneGiBForGmailFunctionality() {
        val drive1 = DriveCapacitySnapshot(
            email = "primary@gmail.com",
            displayName = "Primary",
            isPrimaryIndexHost = true,
            totalQuotaBytes = 15L * oneGiB,
            usedQuotaBytes = 14L * oneGiB,
            poolFolderId = "pool_1",
        )
        val drive2 = DriveCapacitySnapshot(
            email = "secondary@gmail.com",
            displayName = "Secondary",
            isPrimaryIndexHost = false,
            totalQuotaBytes = 15L * oneGiB,
            usedQuotaBytes = 14L * oneGiB,
            poolFolderId = "pool_2",
        )
        val drive3Breached = DriveCapacitySnapshot(
            email = "full@gmail.com",
            displayName = "Full",
            isPrimaryIndexHost = false,
            totalQuotaBytes = 15L * oneGiB,
            usedQuotaBytes = (14.5 * oneGiB).toLong(),
            poolFolderId = "pool_3",
        )

        assertEquals(oneGiB, drive2.reservedBytes)
        assertEquals(0L, drive2.usableFreeBytes)
        assertEquals(IndexReserveHealth.TIGHT, drive2.reserveHealth)

        assertEquals(oneGiB, drive3Breached.reservedBytes)
        assertEquals(0L, drive3Breached.usableFreeBytes)
        assertEquals(IndexReserveHealth.BREACHED, drive3Breached.reserveHealth)

        val result = StoragePoolAllocator.planAllocation(4096L, listOf(drive1, drive2, drive3Breached))
        assertTrue(result is AllocationPlanResult.InsufficientSpace)
        val insufficient = result as AllocationPlanResult.InsufficientSpace
        assertEquals(0L, insufficient.availableUsablePoolBytes)
        assertEquals(3L * oneGiB, insufficient.totalReserveProtectedBytes)
        assertEquals(3, insufficient.driveCount)
    }

    @Test
    fun smartFitKeepsFileWholeOnSingleSecondaryDriveWhenItFits() {
        val drive1 = DriveCapacitySnapshot(
            email = "primary@gmail.com",
            displayName = "Primary",
            isPrimaryIndexHost = true,
            totalQuotaBytes = 15L * oneGiB,
            usedQuotaBytes = 2L * oneGiB,
            poolFolderId = "pool_1",
        )
        val drive2 = DriveCapacitySnapshot(
            email = "secondary@gmail.com",
            displayName = "Secondary",
            isPrimaryIndexHost = false,
            totalQuotaBytes = 15L * oneGiB,
            usedQuotaBytes = 10L * oneGiB,
            poolFolderId = "pool_2",
        )

        val fileSize = 500L * 1024L * 1024L
        val result = StoragePoolAllocator.planAllocation(fileSize, listOf(drive1, drive2))
        assertTrue(result is AllocationPlanResult.Ready)
        val ready = result as AllocationPlanResult.Ready
        assertFalse(ready.isSplitAcrossDrives)
        assertEquals(1, ready.slices.size)
        assertEquals("secondary@gmail.com", ready.slices[0].targetAccountEmail)
        assertEquals(fileSize, ready.slices[0].plainLengthBytes)
    }

    @Test
    fun oversizedFileAutomaticallyChunksAcrossMultipleDrives() {
        // Each drive keeps 1 GiB free:
        // drive1: 3 GiB raw -> 2 GiB usable
        // drive2: 4 GiB raw -> 3 GiB usable
        // drive3: 3 GiB raw -> 2 GiB usable
        // Total usable pool = 7 GiB; file = 5.5 GiB (exceeds any single drive's usable free)
        val drive1 = DriveCapacitySnapshot(
            email = "primary@gmail.com",
            displayName = "Primary",
            isPrimaryIndexHost = true,
            totalQuotaBytes = 15L * oneGiB,
            usedQuotaBytes = 12L * oneGiB,
            poolFolderId = "pool_1",
        )
        val drive2 = DriveCapacitySnapshot(
            email = "second@gmail.com",
            displayName = "Second",
            isPrimaryIndexHost = false,
            totalQuotaBytes = 15L * oneGiB,
            usedQuotaBytes = 11L * oneGiB,
            poolFolderId = "pool_2",
        )
        val drive3 = DriveCapacitySnapshot(
            email = "third@gmail.com",
            displayName = "Third",
            isPrimaryIndexHost = false,
            totalQuotaBytes = 15L * oneGiB,
            usedQuotaBytes = 12L * oneGiB,
            poolFolderId = "pool_3",
        )
        val drivesByEmail = mapOf(
            drive1.email to drive1,
            drive2.email to drive2,
            drive3.email to drive3,
        )

        val fileSize = (5.5 * oneGiB).toLong()
        val result = StoragePoolAllocator.planAllocation(fileSize, listOf(drive1, drive2, drive3))
        assertTrue(result is AllocationPlanResult.Ready)
        val ready = result as AllocationPlanResult.Ready
        assertTrue(ready.isSplitAcrossDrives)
        assertEquals(3, ready.slices.size)
        assertEquals(fileSize, ready.slices.sumOf { it.plainLengthBytes })
        var expectedOffset = 0L
        ready.slices.forEachIndexed { idx, slice ->
            assertEquals(idx, slice.chunkIndex)
            assertEquals(3, slice.totalChunks)
            assertEquals(expectedOffset, slice.plainOffsetBytes)
            expectedOffset += slice.plainLengthBytes
            val targetDrive = drivesByEmail.getValue(slice.targetAccountEmail)
            assertTrue(
                "Slice on ${targetDrive.email} must preserve 1 GiB free reserve",
                slice.estimatedEncryptedBytes <= targetDrive.usableFreeBytes,
            )
            assertTrue(
                "Remaining raw free space on ${targetDrive.email} must remain >= 1 GiB",
                targetDrive.rawFreeBytes - slice.estimatedEncryptedBytes >= oneGiB,
            )
        }
    }

    @Test
    fun csvIndexRoundTripsFoldersAndMultiChunkFilesWithPathNormalization() {
        val folder = VirtualNodeEntity(
            nodeId = "folder-1",
            parentId = null,
            name = "Work, 2026",
            virtualPath = "/Work, 2026",
            isFolder = true,
            mimeType = "inode/directory",
            originalSizeBytes = 0L,
            encryptedTotalBytes = 0L,
            sha256Checksum = "",
            chunkCount = 0,
            createdAt = 1000L,
            modifiedAt = 2000L,
        )
        val file = VirtualNodeEntity(
            nodeId = "file-1",
            parentId = "folder-1",
            name = "backup \"archive\".tar",
            virtualPath = "/Work, 2026/backup \"archive\".tar",
            isFolder = false,
            mimeType = "application/x-tar",
            originalSizeBytes = 6000L,
            encryptedTotalBytes = 6032L,
            sha256Checksum = "abcdef123456",
            chunkCount = 2,
            createdAt = 3000L,
            modifiedAt = 4000L,
        )
        val chunks = listOf(
            FileChunkEntity("file-1_0", "file-1", 0, 2, 3000L, 3016L, "iv0==", "a@gmail.com", "drv_0", "sha0"),
            FileChunkEntity("file-1_1", "file-1", 1, 2, 3000L, 3016L, "iv1==", "b@gmail.com", "drv_1", "sha1"),
        )

        val csv = CsvIndexCodec.serialize(listOf(folder, file), chunks)
        val parsed = CsvIndexCodec.deserialize(csv)

        assertEquals(2, parsed.nodes.size)
        assertEquals(2, parsed.chunks.size)
        assertEquals("Work, 2026", parsed.nodes.first { it.nodeId == "folder-1" }.name)
        assertEquals("backup \"archive\".tar", parsed.nodes.first { it.nodeId == "file-1" }.name)
        assertEquals("b@gmail.com", parsed.chunks[1].accountEmail)
        assertEquals("/safe/path", CsvIndexCodec.normalizeVirtualPath("/../../safe/./path/"))
    }

    @Test
    fun vaultCryptoEngineEncryptsDecryptsAndRejectsTampering() {
        val (key, meta) = VaultCryptoEngine.createNewVault("StrongVaultPass#2026".toCharArray())
        val unlockedKey = VaultCryptoEngine.unlockVault("StrongVaultPass#2026".toCharArray(), meta)
        assertArrayEquals(key.encoded, unlockedKey.encoded)

        assertThrows(IllegalArgumentException::class.java) {
            VaultCryptoEngine.unlockVault("WrongPassphrase123".toCharArray(), meta)
        }

        val tempEnc = File.createTempFile("omnidrive_test_chunk_", ".enc")
        try {
            val plaintext = "OmniDrive multi-Gmail chunked encrypted payload!".repeat(250).toByteArray()
            val aad = VaultCryptoEngine.chunkAad("node-42", 0)
            val encDigest = MessageDigest.getInstance("SHA-256")

            val encRes = VaultCryptoEngine.encryptStreamSliceToFile(
                input = ByteArrayInputStream(plaintext),
                plainByteCount = plaintext.size.toLong(),
                destFile = tempEnc,
                key = unlockedKey,
                aad = aad,
                fullFileDigest = encDigest,
            )
            assertEquals(plaintext.size.toLong(), encRes.plainBytesRead)

            val out = ByteArrayOutputStream()
            val decDigest = MessageDigest.getInstance("SHA-256")
            val decChunkSha = VaultCryptoEngine.decryptFileToStream(
                encryptedFile = tempEnc,
                ivBase64 = encRes.ivBase64,
                key = unlockedKey,
                aad = aad,
                output = out,
                fullFileDigest = decDigest,
            )
            assertEquals(encRes.chunkPlainSha256, decChunkSha)
            assertArrayEquals(plaintext, out.toByteArray())

            assertThrows(AEADBadTagException::class.java) {
                VaultCryptoEngine.decryptFileToStream(
                    encryptedFile = tempEnc,
                    ivBase64 = encRes.ivBase64,
                    key = unlockedKey,
                    aad = VaultCryptoEngine.chunkAad("node-42", 1),
                    output = ByteArrayOutputStream(),
                    fullFileDigest = MessageDigest.getInstance("SHA-256"),
                )
            }
        } finally {
            tempEnc.delete()
        }
    }

    @Test
    fun customConfigParserImportsDesktopOAuthJsonAndFirebaseGoogleServicesJson() {
        val desktopJson = """
            {
              "installed": {
                "client_id": "1234567890-customdesktop.apps.googleusercontent.com",
                "project_id": "my-custom-omnidrive",
                "client_secret": "UNIT-TEST-OAUTH-SECRET-VALUE"
              }
            }
        """.trimIndent()

        val parsedDesktop = com.example.domain.CustomConfigParser.parseImportedJson(
            rawJson = desktopJson,
            existing = com.example.domain.CustomCloudConfig(),
        )
        assertEquals(com.example.domain.OAuthBackendMode.CUSTOM_OAUTH_PKCE, parsedDesktop.config.oauthMode)
        assertEquals("my-custom-omnidrive", parsedDesktop.config.firebaseProjectId)
        assertEquals("1234567890-customdesktop.apps.googleusercontent.com", parsedDesktop.config.customOAuthClientId)
        assertEquals("UNIT-TEST-OAUTH-SECRET-VALUE", parsedDesktop.config.customOAuthClientSecret)
        assertTrue(parsedDesktop.config.isCustomOAuthReady)

        val firebaseJson = """
            {
              "project_info": {
                "project_number": "9988776655",
                "project_id": "user-own-firebase"
              },
              "client": [
                {
                  "client_info": { "mobilesdk_app_id": "1:9988776655:android:abcd1234" },
                  "oauth_client": [
                    { "client_id": "9988776655-webclient.apps.googleusercontent.com", "client_type": 3 }
                  ],
                  "api_key": [ { "current_key": "UNIT-TEST-FIREBASE-KEY-12345" } ]
                }
              ]
            }
        """.trimIndent()

        val parsedFirebase = com.example.domain.CustomConfigParser.parseImportedJson(
            rawJson = firebaseJson,
            existing = com.example.domain.CustomCloudConfig(),
        )
        assertEquals("user-own-firebase", parsedFirebase.config.firebaseProjectId)
        assertEquals("9988776655", parsedFirebase.config.firebaseProjectNumber)
        assertEquals("1:9988776655:android:abcd1234", parsedFirebase.config.firebaseAppId)
        assertEquals("9988776655-webclient.apps.googleusercontent.com", parsedFirebase.config.customOAuthClientId)

        // Safe profile export must NEVER leak secrets
        val profileJson = com.example.domain.CustomConfigParser.exportSafeProfileJson(
            parsedDesktop.config.copy(
                firebaseApiKey = "secret-api-key",
                testEmails = listOf("alice@gmail.com", "bob@gmail.com"),
                perDriveReserveBytes = 2L * oneGiB,
                poolFolderName = "../Unsafe/Pool",
            ),
        )
        assertFalse(profileJson.contains("UNIT-TEST-OAUTH-SECRET-VALUE"))
        assertFalse(profileJson.contains("secret-api-key"))

        val reimported = com.example.domain.CustomConfigParser.parseImportedJson(
            rawJson = profileJson,
            existing = parsedDesktop.config,
        )
        assertEquals(listOf("alice@gmail.com", "bob@gmail.com"), reimported.config.testEmails)
        assertEquals(2L * oneGiB, reimported.config.effectiveReserveBytes)
        assertFalse(reimported.config.effectivePoolFolderName.contains(".."))
        assertFalse(reimported.config.effectivePoolFolderName.contains("/"))
    }

    @Test
    fun customPerDriveReserveFloorIsEnforcedDynamically() {
        val customReserve = 2L * oneGiB
        val drive = DriveCapacitySnapshot(
            email = "custom@gmail.com",
            displayName = "Custom",
            isPrimaryIndexHost = false,
            totalQuotaBytes = 15L * oneGiB,
            usedQuotaBytes = 13L * oneGiB,
            poolFolderId = "pool_custom",
            reserveBytes = customReserve,
        )
        assertEquals(customReserve, drive.reservedBytes)
        assertEquals(0L, drive.usableFreeBytes)
        assertEquals(IndexReserveHealth.TIGHT, drive.reserveHealth)
    }
}
