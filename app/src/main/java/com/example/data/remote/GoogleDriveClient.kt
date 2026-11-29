package com.example.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit

data class DriveAboutInfo(
    val email: String,
    val displayName: String,
    val photoUrl: String?,
    val limitBytes: Long,
    val usageBytes: Long,
    val usageInDriveBytes: Long,
)

data class DriveFileRef(
    val id: String,
    val name: String,
    val sizeBytes: Long,
    val version: Long,
    val modifiedTime: String?,
)

class DriveApiException(
    val statusCode: Int,
    override val message: String,
) : Exception(message) {
    val isAuthError: Boolean get() = statusCode == 401 || statusCode == 403
}

/**
 * Real Google Drive REST API v3 client supporting quota queries, app folder discovery,
 * 256 KiB-aligned resumable uploads, streaming downloads, and chunk deletions.
 */
class GoogleDriveClient {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .build()

    suspend fun fetchAbout(accessToken: String): DriveAboutInfo = withContext(Dispatchers.IO) {
        val url = "$DRIVE_API_BASE/about".toHttpUrl().newBuilder()
            .addQueryParameter("fields", "user(displayName,emailAddress,photoLink),storageQuota(limit,usage,usageInDrive)")
            .build()

        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        httpClient.newCall(request).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw DriveApiException(response.code, parseErrorMessage(bodyStr, response.code))
            }
            val json = JSONObject(bodyStr)
            val user = json.optJSONObject("user")
            val quota = json.optJSONObject("storageQuota")
            val usage = quota?.optString("usage", "0")?.toLongOrNull() ?: 0L
            val usageInDrive = quota?.optString("usageInDrive", "0")?.toLongOrNull() ?: 0L
            // Workspace unlimited accounts omit `limit`; fall back to standard 15 GiB baseline or usage + 100 GiB
            val limit = quota?.optString("limit", "")?.toLongOrNull()
                ?: maxOf(15L * 1024L * 1024L * 1024L, usage + 100L * 1024L * 1024L * 1024L)

            var email = user?.optString("emailAddress", "").orEmpty().trim()
            var displayName = user?.optString("displayName", "").orEmpty().trim()
            var photoUrl = user?.optString("photoLink", "").orEmpty().ifBlank { null }

            if (email.isBlank()) {
                val userInfo = fetchUserInfoFallback(accessToken)
                email = userInfo.first
                if (displayName.isBlank()) displayName = userInfo.second
                if (photoUrl == null) photoUrl = userInfo.third
            }

            if (email.isBlank()) {
                throw DriveApiException(500, "Could not determine Gmail address for authorized account.")
            }

            DriveAboutInfo(
                email = email,
                displayName = displayName.ifBlank { email },
                photoUrl = photoUrl,
                limitBytes = limit,
                usageBytes = usage,
                usageInDriveBytes = usageInDrive,
            )
        }
    }

    private fun fetchUserInfoFallback(accessToken: String): Triple<String, String, String?> {
        val req = Request.Builder()
            .url(GOOGLE_USERINFO_ENDPOINT)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use Triple("", "", null)
                val obj = JSONObject(resp.body?.string().orEmpty())
                val email = obj.optString("email", "").trim()
                val name = obj.optString("name", "").trim()
                val picture = obj.optString("picture", "").ifBlank { null }
                Triple(email, name, picture)
            }
        }.getOrDefault(Triple("", "", null))
    }

    suspend fun findOrCreateFolder(
        accessToken: String,
        folderName: String,
        parentFolderId: String? = null,
    ): String = withContext(Dispatchers.IO) {
        val escapedName = folderName.replace("'", "\\'")
        val query = buildString {
            append("name = '$escapedName' and mimeType = 'application/vnd.google-apps.folder' and trashed = false")
            if (parentFolderId != null) {
                append(" and '$parentFolderId' in parents")
            }
        }
        val listUrl = "$DRIVE_API_BASE/files".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("fields", "files(id,name)")
            .addQueryParameter("pageSize", "1")
            .build()

        val listReq = Request.Builder()
            .url(listUrl)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        httpClient.newCall(listReq).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw DriveApiException(response.code, parseErrorMessage(bodyStr, response.code))
            }
            val files = JSONObject(bodyStr).optJSONArray("files")
            if (files != null && files.length() > 0) {
                return@withContext files.getJSONObject(0).getString("id")
            }
        }

        val metadata = JSONObject().apply {
            put("name", folderName)
            put("mimeType", "application/vnd.google-apps.folder")
            if (parentFolderId != null) {
                put("parents", JSONArray().put(parentFolderId))
            }
        }
        val createReq = Request.Builder()
            .url("$DRIVE_API_BASE/files?fields=id")
            .header("Authorization", "Bearer $accessToken")
            .post(metadata.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        httpClient.newCall(createReq).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw DriveApiException(response.code, parseErrorMessage(bodyStr, response.code))
            }
            JSONObject(bodyStr).getString("id")
        }
    }

    suspend fun findFileInFolder(
        accessToken: String,
        fileName: String,
        parentFolderId: String,
    ): DriveFileRef? = withContext(Dispatchers.IO) {
        val escapedName = fileName.replace("'", "\\'")
        val query = "name = '$escapedName' and '$parentFolderId' in parents and trashed = false"
        val url = "$DRIVE_API_BASE/files".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("fields", "files(id,name,size,version,modifiedTime)")
            .addQueryParameter("pageSize", "1")
            .build()

        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        httpClient.newCall(req).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw DriveApiException(response.code, parseErrorMessage(bodyStr, response.code))
            }
            val files = JSONObject(bodyStr).optJSONArray("files")
            if (files == null || files.length() == 0) return@withContext null
            parseFileRef(files.getJSONObject(0))
        }
    }

    /**
     * Uploads [sourceFile] to Google Drive using a Drive v3 Resumable Upload session
     * with exact 256 KiB-aligned streaming slices (2 MiB per PUT) and progress reporting.
     */
    suspend fun uploadFileResumable(
        accessToken: String,
        fileName: String,
        mimeType: String,
        parentFolderId: String,
        existingFileId: String? = null,
        sourceFile: File,
        onBytesUploaded: (Long) -> Unit = {},
    ): DriveFileRef = withContext(Dispatchers.IO) {
        val totalSize = sourceFile.length()
        if (totalSize == 0L) {
            return@withContext uploadBytes(
                accessToken = accessToken,
                fileName = fileName,
                mimeType = mimeType,
                parentFolderId = parentFolderId,
                existingFileId = existingFileId,
                bytes = ByteArray(0),
            )
        }

        val metadata = JSONObject().apply {
            put("name", fileName)
            if (existingFileId == null) {
                put("parents", JSONArray().put(parentFolderId))
            }
        }

        val initUrl = if (existingFileId != null) {
            "$DRIVE_UPLOAD_BASE/files/$existingFileId?uploadType=resumable&fields=id,name,size,version,modifiedTime"
        } else {
            "$DRIVE_UPLOAD_BASE/files?uploadType=resumable&fields=id,name,size,version,modifiedTime"
        }

        val initBuilder = Request.Builder()
            .url(initUrl)
            .header("Authorization", "Bearer $accessToken")
            .header("X-Upload-Content-Type", mimeType)
            .header("X-Upload-Content-Length", totalSize.toString())

        val metadataBody = metadata.toString().toRequestBody(JSON_MEDIA_TYPE)
        val initReq = if (existingFileId != null) {
            initBuilder.patch(metadataBody).build()
        } else {
            initBuilder.post(metadataBody).build()
        }

        val sessionUri = httpClient.newCall(initReq).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw DriveApiException(response.code, parseErrorMessage(bodyStr, response.code))
            }
            response.header("Location")
                ?: throw DriveApiException(500, "Drive resumable session missing Location header")
        }

        val sliceSize = RESUMABLE_SLICE_BYTES
        val buffer = ByteArray(sliceSize)
        var offset = 0L
        var finalRef: DriveFileRef? = null

        RandomAccessFile(sourceFile, "r").use { raf ->
            while (offset < totalSize) {
                val toSend = minOf(sliceSize.toLong(), totalSize - offset).toInt()
                raf.seek(offset)
                raf.readFully(buffer, 0, toSend)
                val endByte = offset + toSend - 1

                val putReq = Request.Builder()
                    .url(sessionUri)
                    .header("Content-Type", mimeType)
                    .header("Content-Range", "bytes $offset-$endByte/$totalSize")
                    .put(buffer.toRequestBody(mimeType.toMediaType(), 0, toSend))
                    .build()

                httpClient.newCall(putReq).execute().use { resp ->
                    val respBody = resp.body?.string().orEmpty()
                    when (resp.code) {
                        308 -> {
                            offset += toSend
                            onBytesUploaded(offset)
                        }
                        200, 201 -> {
                            offset = totalSize
                            onBytesUploaded(totalSize)
                            finalRef = parseFileRef(JSONObject(respBody))
                        }
                        else -> {
                            throw DriveApiException(resp.code, parseErrorMessage(respBody, resp.code))
                        }
                    }
                }
            }
        }

        finalRef ?: throw DriveApiException(500, "Resumable upload completed without file metadata")
    }

    suspend fun uploadBytes(
        accessToken: String,
        fileName: String,
        mimeType: String,
        parentFolderId: String,
        existingFileId: String? = null,
        bytes: ByteArray,
    ): DriveFileRef = withContext(Dispatchers.IO) {
        val boundary = "omnidrive_boundary_${System.nanoTime()}"
        val metadata = JSONObject().apply {
            put("name", fileName)
            put("mimeType", mimeType)
            if (existingFileId == null) {
                put("parents", JSONArray().put(parentFolderId))
            }
        }.toString()

        val prefix = buildString {
            append("--$boundary\r\n")
            append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
            append(metadata)
            append("\r\n--$boundary\r\n")
            append("Content-Type: $mimeType\r\n\r\n")
        }.toByteArray(Charsets.UTF_8)
        val suffix = "\r\n--$boundary--".toByteArray(Charsets.UTF_8)
        val payload = ByteArray(prefix.size + bytes.size + suffix.size)
        System.arraycopy(prefix, 0, payload, 0, prefix.size)
        System.arraycopy(bytes, 0, payload, prefix.size, bytes.size)
        System.arraycopy(suffix, 0, payload, prefix.size + bytes.size, suffix.size)

        val url = if (existingFileId != null) {
            "$DRIVE_UPLOAD_BASE/files/$existingFileId?uploadType=multipart&fields=id,name,size,version,modifiedTime"
        } else {
            "$DRIVE_UPLOAD_BASE/files?uploadType=multipart&fields=id,name,size,version,modifiedTime"
        }
        val mediaType = "multipart/related; boundary=$boundary".toMediaType()
        val builder = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
        val req = if (existingFileId != null) {
            builder.patch(payload.toRequestBody(mediaType)).build()
        } else {
            builder.post(payload.toRequestBody(mediaType)).build()
        }

        httpClient.newCall(req).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw DriveApiException(response.code, parseErrorMessage(bodyStr, response.code))
            }
            parseFileRef(JSONObject(bodyStr))
        }
    }

    suspend fun downloadFileToFile(
        accessToken: String,
        fileId: String,
        destFile: File,
        onBytesDownloaded: (Long) -> Unit = {},
    ) = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$DRIVE_API_BASE/files/$fileId?alt=media")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        httpClient.newCall(req).execute().use { response ->
            if (!response.isSuccessful) {
                val err = response.body?.string().orEmpty()
                throw DriveApiException(response.code, parseErrorMessage(err, response.code))
            }
            val bodyStream = response.body?.byteStream()
                ?: throw DriveApiException(500, "Empty response body downloading Drive file $fileId")
            val buffer = ByteArray(64 * 1024)
            var totalRead = 0L
            destFile.outputStream().buffered().use { out ->
                bodyStream.use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        out.write(buffer, 0, read)
                        totalRead += read
                        onBytesDownloaded(totalRead)
                    }
                }
                out.flush()
            }
        }
    }

    suspend fun downloadFileBytes(accessToken: String, fileId: String): ByteArray = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$DRIVE_API_BASE/files/$fileId?alt=media")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        httpClient.newCall(req).execute().use { response ->
            if (!response.isSuccessful) {
                val err = response.body?.string().orEmpty()
                throw DriveApiException(response.code, parseErrorMessage(err, response.code))
            }
            response.body?.bytes() ?: ByteArray(0)
        }
    }

    suspend fun deleteFile(accessToken: String, fileId: String) = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$DRIVE_API_BASE/files/$fileId")
            .header("Authorization", "Bearer $accessToken")
            .delete()
            .build()

        httpClient.newCall(req).execute().use { response ->
            if (!response.isSuccessful && response.code != 404) {
                val err = response.body?.string().orEmpty()
                throw DriveApiException(response.code, parseErrorMessage(err, response.code))
            }
        }
    }

    private fun parseFileRef(obj: JSONObject): DriveFileRef = DriveFileRef(
        id = obj.getString("id"),
        name = obj.optString("name", ""),
        sizeBytes = obj.optString("size", "0").toLongOrNull() ?: 0L,
        version = obj.optString("version", "0").toLongOrNull() ?: 0L,
        modifiedTime = obj.optString("modifiedTime", "").ifBlank { null },
    )

    private fun parseErrorMessage(body: String, code: Int): String {
        return runCatching {
            val errObj = JSONObject(body).optJSONObject("error")
            errObj?.optString("message")?.takeIf { it.isNotBlank() }
        }.getOrNull() ?: "Google Drive API request failed (HTTP $code)"
    }

    companion object {
        private const val DRIVE_API_BASE = "https://www.googleapis.com/drive/v3"
        private const val DRIVE_UPLOAD_BASE = "https://www.googleapis.com/upload/drive/v3"
        private const val GOOGLE_USERINFO_ENDPOINT = "https://www.googleapis.com/oauth2/v2/userinfo"
        // Exact multiple of 256 KiB (2 MiB) required by Google Drive Resumable Uploads
        private const val RESUMABLE_SLICE_BYTES = 8 * 256 * 1024
        private val JSON_MEDIA_TYPE = "application/json; charset=UTF-8".toMediaType()
    }
}
