package com.example.data.remote

import android.accounts.Account
import android.app.Activity
import android.content.Context
import android.net.Uri
import android.util.Base64
import com.example.crypto.KeystoreCredentialVault
import com.example.crypto.OAuthTokenBundle
import com.example.domain.CustomCloudConfig
import com.example.domain.CustomConfigParser
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Multi-Account Google Drive OAuth Manager supporting both:
 * 1. Native Google Play Services Identity.getAuthorizationClient (self-build mode).
 * 2. Bring-Your-Own (BYO) Google Cloud OAuth 2.0 + PKCE (S256) RFC 8252 loopback flow
 *    inside an in-app Chrome Custom Tab with automatic `omnidrive://oauth-callback` return
 *    so any user who installs the APK can authenticate against their own Google Cloud project
 *    and their own External Test Gmail accounts without rebuilding the app.
 */
class GoogleOAuthManager(
    private val context: Context,
    private val credentialVault: KeystoreCredentialVault,
) {
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    /**
     * Authorizes a specific Gmail account (or prompts the default/account chooser when [accountEmail] is null)
     * for Google Drive (`drive.file`) and profile scopes via Play Services AuthorizationClient.
     */
    suspend fun requestGmsDriveAuthorization(
        accountEmail: String?,
        activity: Activity? = null,
    ): AuthorizationResult = suspendCancellableCoroutine { cont ->
        val builder = AuthorizationRequest.builder()
            .setRequestedScopes(OAUTH_SCOPES.map { Scope(it) })
        if (!accountEmail.isNullOrBlank()) {
            builder.setAccount(Account(accountEmail, GOOGLE_ACCOUNT_TYPE))
        }
        val client = if (activity != null) {
            Identity.getAuthorizationClient(activity)
        } else {
            Identity.getAuthorizationClient(context)
        }
        client.authorize(builder.build())
            .addOnSuccessListener { result ->
                if (cont.isActive) cont.resume(result)
            }
            .addOnFailureListener { exc ->
                if (cont.isActive) cont.resumeWithException(exc)
            }
    }

    /**
     * Executes a secure RFC 8252 OAuth 2.0 + PKCE (S256) loopback authorization against the user's
     * custom Google Cloud OAuth Client ID (Desktop app client).
     *
     * Security properties:
     * - Ephemeral ServerSocket strictly bound to 127.0.0.1 loopback only and closed on coroutine cancellation.
     * - Cryptographically random PKCE S256 verifier/challenge + 256-bit state verified in constant time.
     * - Bounded HTTP request line & header drain, plus static 302 return to `omnidrive://oauth-callback`
     *   (zero reflected input and zero tokens/codes in the custom URI scheme).
     * - Direct HTTPS POST token exchange to Google's official token endpoint after returning to foreground.
     */
    suspend fun authorizeWithCustomPkce(
        config: CustomCloudConfig,
        loginHintEmail: String? = null,
        onStatusUpdate: suspend (String) -> Unit = {},
        onOpenAuthUrl: suspend (String) -> Unit,
    ): OAuthTokenBundle = withContext(Dispatchers.IO) {
        val clientId = config.customOAuthClientId.trim()
        val clientSecret = config.customOAuthClientSecret.trim()
        if (!CustomConfigParser.isValidOAuthClientId(clientId)) {
            throw IllegalArgumentException(
                "Custom OAuth Client ID is missing or invalid. Open Guided Setup (Step 2) to import your client_secret_*.json or paste your Client ID & Secret.",
            )
        }

        val secureRandom = SecureRandom()
        val verifierBytes = ByteArray(48).also { secureRandom.nextBytes(it) }
        val codeVerifier = base64UrlNoPadding(verifierBytes)
        val challengeDigest = MessageDigest.getInstance("SHA-256")
            .digest(codeVerifier.toByteArray(Charsets.US_ASCII))
        val codeChallenge = base64UrlNoPadding(challengeDigest)
        val expectedState = base64UrlNoPadding(ByteArray(32).also { secureRandom.nextBytes(it) })

        val loopbackAddress = InetAddress.getByName("127.0.0.1")
        val serverSocket = ServerSocket(0, 1, loopbackAddress)
        val cancellationHandle = currentCoroutineContext().job.invokeOnCompletion {
            runCatching { serverSocket.close() }
        }

        val (authCode, redirectUri) = try {
            serverSocket.use { socket ->
                socket.soTimeout = LOOPBACK_TIMEOUT_MS
                val callbackUri = "http://127.0.0.1:${socket.localPort}/oauth2callback"

                val authUriBuilder = Uri.parse(GOOGLE_AUTH_ENDPOINT).buildUpon()
                    .appendQueryParameter("client_id", clientId)
                    .appendQueryParameter("redirect_uri", callbackUri)
                    .appendQueryParameter("response_type", "code")
                    .appendQueryParameter("scope", OAUTH_SCOPES.joinToString(" "))
                    .appendQueryParameter("access_type", "offline")
                    .appendQueryParameter("prompt", "consent select_account")
                    .appendQueryParameter("code_challenge", codeChallenge)
                    .appendQueryParameter("code_challenge_method", "S256")
                    .appendQueryParameter("state", expectedState)
                if (!loginHintEmail.isNullOrBlank() && CustomConfigParser.isValidEmail(loginHintEmail)) {
                    authUriBuilder.appendQueryParameter("login_hint", loginHintEmail.trim())
                }

                withContext(Dispatchers.Main) {
                    onStatusUpdate("Waiting for Google sign-in confirmation…")
                    onOpenAuthUrl(authUriBuilder.build().toString())
                }

                val code = awaitLoopbackAuthCode(socket, expectedState)
                code to callbackUri
            }
        } finally {
            cancellationHandle.dispose()
        }

        // Allow Android a brief moment to close the Custom Tab and restore foreground network focus
        withContext(Dispatchers.Main) {
            onStatusUpdate("Returning to OmniDrive & exchanging OAuth token…")
        }
        delay(250L)

        exchangeCodeForTokensWithRetry(
            code = authCode,
            clientId = clientId,
            clientSecret = clientSecret,
            codeVerifier = codeVerifier,
            redirectUri = redirectUri,
        )
    }

    private fun awaitLoopbackAuthCode(
        serverSocket: ServerSocket,
        expectedState: String,
    ): String {
        val deadline = System.currentTimeMillis() + LOOPBACK_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            val socket = try {
                serverSocket.accept()
            } catch (_: SocketTimeoutException) {
                throw IllegalStateException("Google sign-in timed out. Tap Link Account to try again.")
            } catch (e: SocketException) {
                if (serverSocket.isClosed) {
                    throw CancellationException("Google sign-in was cancelled.")
                }
                throw e
            }

            socket.use { client ->
                client.soTimeout = 10_000
                val reader = BufferedReader(InputStreamReader(client.getInputStream(), Charsets.US_ASCII))
                val requestLine = readBoundedLine(reader, MAX_REQUEST_LINE_CHARS)
                    ?: return@use
                drainBoundedHeaders(reader)

                // Ignore browser favicon probes without consuming the real OAuth callback
                val parts = requestLine.split(" ")
                val target = parts.getOrNull(1).orEmpty()
                if (target.startsWith("/favicon.ico")) {
                    writeStaticHttpResponse(client, 404, "Not Found", "Not found")
                    return@use
                }

                if (!target.startsWith("/oauth2callback")) {
                    writeRedirectToAppResponse(client, STATIC_ERROR_HTML)
                    return@use
                }

                val queryParams = parseQueryParams(target.substringAfter("?", ""))
                val returnedState = queryParams["state"].orEmpty()
                val returnedError = queryParams["error"].orEmpty()
                val returnedCode = queryParams["code"].orEmpty()

                val stateMatches = MessageDigest.isEqual(
                    expectedState.toByteArray(Charsets.UTF_8),
                    returnedState.toByteArray(Charsets.UTF_8),
                )

                if (!stateMatches) {
                    writeRedirectToAppResponse(client, STATIC_ERROR_HTML)
                    throw SecurityException("OAuth state verification failed. Please retry sign-in.")
                }

                if (returnedError.isNotBlank()) {
                    writeRedirectToAppResponse(client, STATIC_CANCELLED_HTML)
                    val safeHint = if (returnedError == "access_denied") {
                        "Access denied. Open Setup Step 3 and add this Gmail address under External Test users in Google Auth Platform → Audience."
                    } else {
                        "Google authorization was cancelled or declined ($returnedError)."
                    }
                    throw IllegalStateException(safeHint)
                }

                if (returnedCode.isBlank()) {
                    writeRedirectToAppResponse(client, STATIC_ERROR_HTML)
                    throw IllegalStateException("Google did not return an authorization code.")
                }

                writeRedirectToAppResponse(client, STATIC_SUCCESS_HTML)
                return returnedCode
            }
        }
        throw IllegalStateException("Google sign-in timed out. Please try again.")
    }

    private suspend fun exchangeCodeForTokensWithRetry(
        code: String,
        clientId: String,
        clientSecret: String,
        codeVerifier: String,
        redirectUri: String,
    ): OAuthTokenBundle {
        var lastIoError: IOException? = null
        repeat(2) { attempt ->
            try {
                return exchangeCodeForTokens(
                    code = code,
                    clientId = clientId,
                    clientSecret = clientSecret,
                    codeVerifier = codeVerifier,
                    redirectUri = redirectUri,
                )
            } catch (io: IOException) {
                lastIoError = io
                if (attempt == 0) {
                    delay(500L)
                }
            }
        }
        throw DriveApiException(
            0,
            "Network error completing Google sign-in (${lastIoError?.message ?: "connection interrupted"}). Check your internet connection and retry.",
        )
    }

    private fun exchangeCodeForTokens(
        code: String,
        clientId: String,
        clientSecret: String,
        codeVerifier: String,
        redirectUri: String,
    ): OAuthTokenBundle {
        val formBuilder = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("code", code)
            .add("client_id", clientId)
            .add("code_verifier", codeVerifier)
            .add("redirect_uri", redirectUri)
        if (clientSecret.isNotBlank()) {
            formBuilder.add("client_secret", clientSecret)
        }

        val request = Request.Builder()
            .url(GOOGLE_TOKEN_ENDPOINT)
            .post(formBuilder.build())
            .build()

        httpClient.newCall(request).execute().use { response ->
            val rawBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val errObj = runCatching { JSONObject(rawBody) }.getOrNull()
                val errCode = errObj?.optString("error").orEmpty()
                val errDesc = errObj?.optString("error_description")
                    ?.ifBlank { errCode }
                    ?: "HTTP ${response.code}"
                val friendlyMessage = if (
                    errDesc.contains("client_secret", ignoreCase = true) ||
                    (clientSecret.isBlank() && errCode.equals("invalid_request", ignoreCase = true))
                ) {
                    "Google requires your OAuth Client Secret for Desktop app clients. Open Setup (Step 2) and import client_secret_*.json or enter your Client Secret."
                } else {
                    "Token exchange failed: $errDesc. Check your OAuth Client ID & Secret in Setup (Step 2)."
                }
                throw DriveApiException(response.code, friendlyMessage)
            }
            val json = JSONObject(rawBody)
            val accessToken = json.optString("access_token", "")
            if (accessToken.isBlank()) {
                throw DriveApiException(500, "Google token endpoint did not return an access token.")
            }
            val refreshToken = json.optString("refresh_token", "").ifBlank { null }
            val expiresInSec = json.optLong("expires_in", 3600L).coerceAtLeast(300L)
            return OAuthTokenBundle(
                accessToken = accessToken,
                refreshToken = refreshToken,
                expiresAtEpochMs = System.currentTimeMillis() + (expiresInSec - 60L) * 1000L,
                authMode = OAuthTokenBundle.AUTH_MODE_PKCE,
            )
        }
    }

    private suspend fun refreshCustomPkceToken(
        email: String,
        refreshToken: String,
    ): String = withContext(Dispatchers.IO) {
        val config = credentialVault.getCustomCloudConfig()
        val clientId = config.customOAuthClientId.trim()
        val clientSecret = config.customOAuthClientSecret.trim()
        if (!CustomConfigParser.isValidOAuthClientId(clientId)) {
            throw DriveApiException(
                401,
                "Custom OAuth Client ID is missing for $email. Update Custom Cloud Setup or tap Re-authorize.",
            )
        }

        val formBuilder = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken)
            .add("client_id", clientId)
        if (clientSecret.isNotBlank()) {
            formBuilder.add("client_secret", clientSecret)
        }

        val request = Request.Builder()
            .url(GOOGLE_TOKEN_ENDPOINT)
            .post(formBuilder.build())
            .build()

        httpClient.newCall(request).execute().use { response ->
            val rawBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw DriveApiException(
                    401,
                    "Session expired for $email. Tap Re-authorize on the Drives tab.",
                )
            }
            val json = JSONObject(rawBody)
            val newAccessToken = json.optString("access_token", "")
            if (newAccessToken.isBlank()) {
                throw DriveApiException(401, "Could not refresh access token for $email.")
            }
            val newRefreshToken = json.optString("refresh_token", "").ifBlank { refreshToken }
            val expiresInSec = json.optLong("expires_in", 3600L).coerceAtLeast(300L)
            val updated = OAuthTokenBundle(
                accessToken = newAccessToken,
                refreshToken = newRefreshToken,
                expiresAtEpochMs = System.currentTimeMillis() + (expiresInSec - 60L) * 1000L,
                authMode = OAuthTokenBundle.AUTH_MODE_PKCE,
            )
            credentialVault.saveOAuthTokens(email, updated)
            newAccessToken
        }
    }

    /**
     * Returns a valid non-expired Google Drive access token for [email].
     * Automatically routes silent refresh through either Custom OAuth PKCE (`refresh_token`)
     * or Google Play Services AuthorizationClient depending on how the account was linked.
     */
    suspend fun getValidAccessToken(email: String, forceRefresh: Boolean = false): String {
        val existing = credentialVault.getOAuthTokens(email)
        if (!forceRefresh && existing != null && !existing.isExpired()) {
            return existing.accessToken
        }

        // 1. If account was linked via Custom BYO OAuth PKCE and has a refresh token, refresh silently
        if (existing != null &&
            existing.authMode == OAuthTokenBundle.AUTH_MODE_PKCE &&
            !existing.refreshToken.isNullOrBlank()
        ) {
            return refreshCustomPkceToken(email, existing.refreshToken)
        }

        // 2. Otherwise use native Play Services silent refresh
        val gmsResult = try {
            requestGmsDriveAuthorization(accountEmail = email)
        } catch (e: Exception) {
            throw DriveApiException(
                401,
                "Could not refresh session for $email (${e.message}). Tap Re-authorize on the Drives tab.",
            )
        }

        val freshToken = gmsResult.accessToken
        if (!freshToken.isNullOrBlank() && !gmsResult.hasResolution()) {
            val updated = OAuthTokenBundle(
                accessToken = freshToken,
                refreshToken = null,
                expiresAtEpochMs = System.currentTimeMillis() + TOKEN_TTL_MS,
                authMode = OAuthTokenBundle.AUTH_MODE_GMS,
            )
            credentialVault.saveOAuthTokens(email, updated)
            return freshToken
        }

        throw DriveApiException(
            401,
            "Google Drive consent required for $email. Tap Re-authorize on the Drives tab.",
        )
    }

    private fun base64UrlNoPadding(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    private fun readBoundedLine(reader: BufferedReader, maxChars: Int): String? {
        val sb = StringBuilder()
        while (sb.length < maxChars) {
            val ch = reader.read()
            if (ch == -1) return if (sb.isEmpty()) null else sb.toString()
            if (ch == '\n'.code) break
            if (ch != '\r'.code) sb.append(ch.toChar())
        }
        return sb.toString()
    }

    private fun drainBoundedHeaders(reader: BufferedReader) {
        var lines = 0
        while (lines < MAX_HEADER_LINES) {
            val line = readBoundedLine(reader, MAX_REQUEST_LINE_CHARS) ?: break
            if (line.isEmpty()) break
            lines++
        }
    }

    private fun parseQueryParams(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        query.split("&").forEach { pair ->
            if (pair.isBlank()) return@forEach
            val idx = pair.indexOf('=')
            if (idx > 0) {
                val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                result[k] = v
            }
        }
        return result
    }

    private fun writeRedirectToAppResponse(
        socket: java.net.Socket,
        fallbackHtmlBody: String,
    ) {
        val bodyBytes = fallbackHtmlBody.toByteArray(Charsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 302 Found\r\n")
            append("Location: $APP_RETURN_URI\r\n")
            append("Content-Type: text/html; charset=utf-8\r\n")
            append("Content-Length: ${bodyBytes.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        val out = socket.getOutputStream()
        out.write(headers.toByteArray(Charsets.US_ASCII))
        out.write(bodyBytes)
        out.flush()
    }

    private fun writeStaticHttpResponse(
        socket: java.net.Socket,
        statusCode: Int,
        reason: String,
        htmlBody: String,
    ) {
        val bodyBytes = htmlBody.toByteArray(Charsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 $statusCode $reason\r\n")
            append("Content-Type: text/html; charset=utf-8\r\n")
            append("Content-Length: ${bodyBytes.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        val out = socket.getOutputStream()
        out.write(headers.toByteArray(Charsets.US_ASCII))
        out.write(bodyBytes)
        out.flush()
    }

    companion object {
        const val GOOGLE_ACCOUNT_TYPE = "com.google"
        private const val GOOGLE_AUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
        private const val GOOGLE_TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"
        private const val APP_RETURN_URI = "omnidrive://oauth-callback"
        private const val TOKEN_TTL_MS = 50L * 60L * 1000L
        private const val LOOPBACK_TIMEOUT_MS = 180_000
        private const val MAX_REQUEST_LINE_CHARS = 4096
        private const val MAX_HEADER_LINES = 64

        val OAUTH_SCOPES = listOf(
            "https://www.googleapis.com/auth/drive.file",
            "https://www.googleapis.com/auth/userinfo.email",
            "https://www.googleapis.com/auth/userinfo.profile",
        )

        private const val STATIC_SUCCESS_HTML = """<!DOCTYPE html>
<html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<meta http-equiv="refresh" content="0;url=omnidrive://oauth-callback">
<title>Returning to OmniDrive</title>
<style>body{font-family:system-ui,sans-serif;background:#0f172a;color:#f8fafc;display:flex;align-items:center;justify-content:center;min-height:100vh;margin:0;padding:24px;text-align:center}.card{max-width:380px;background:#1e293b;border-radius:20px;padding:28px;box-shadow:0 12px 32px rgba(0,0,0,.35)}h2{margin:0 0 10px;color:#38bdf8}p{margin:0 0 18px;color:#cbd5e1;line-height:1.5}a.btn{display:inline-block;background:#38bdf8;color:#0f172a;text-decoration:none;font-weight:600;padding:12px 22px;border-radius:12px}</style>
</head><body><div class="card"><h2>Google Drive Authorized</h2><p>Returning to OmniDrive automatically…</p><a class="btn" href="omnidrive://oauth-callback">Return to OmniDrive</a></div></body></html>"""

        private const val STATIC_CANCELLED_HTML = """<!DOCTYPE html>
<html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<meta http-equiv="refresh" content="0;url=omnidrive://oauth-callback">
<title>OmniDrive Authorization</title>
<style>body{font-family:system-ui,sans-serif;background:#0f172a;color:#f8fafc;display:flex;align-items:center;justify-content:center;min-height:100vh;margin:0;padding:24px;text-align:center}.card{max-width:380px;background:#1e293b;border-radius:20px;padding:28px}h2{margin:0 0 10px;color:#f87171}p{margin:0 0 18px;color:#cbd5e1;line-height:1.5}a.btn{display:inline-block;background:#38bdf8;color:#0f172a;text-decoration:none;font-weight:600;padding:12px 22px;border-radius:12px}</style>
</head><body><div class="card"><h2>Authorization Not Completed</h2><p>Returning to OmniDrive to view details…</p><a class="btn" href="omnidrive://oauth-callback">Return to OmniDrive</a></div></body></html>"""

        private const val STATIC_ERROR_HTML = """<!DOCTYPE html>
<html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<meta http-equiv="refresh" content="0;url=omnidrive://oauth-callback">
<title>OmniDrive Error</title>
<style>body{font-family:system-ui,sans-serif;background:#0f172a;color:#f8fafc;display:flex;align-items:center;justify-content:center;min-height:100vh;margin:0;padding:24px;text-align:center}.card{max-width:380px;background:#1e293b;border-radius:20px;padding:28px}h2{margin:0 0 10px;color:#fbbf24}p{margin:0 0 18px;color:#cbd5e1;line-height:1.5}a.btn{display:inline-block;background:#38bdf8;color:#0f172a;text-decoration:none;font-weight:600;padding:12px 22px;border-radius:12px}</style>
</head><body><div class="card"><h2>Invalid OAuth Callback</h2><p>Returning to OmniDrive…</p><a class="btn" href="omnidrive://oauth-callback">Return to OmniDrive</a></div></body></html>"""
    }
}
