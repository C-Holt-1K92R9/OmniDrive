package com.example.domain

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

data class AppIdentityInfo(
    val packageName: String,
    val signingSha1: String,
)

/**
 * Reads the running APK's exact package name and signing certificate SHA-1 fingerprint so
 * self-hosting users can inspect or register them in their own Firebase / Google Cloud console.
 */
object AppIdentityHelper {
    @Suppress("DEPRECATION")
    fun readAppIdentity(context: Context): AppIdentityInfo {
        val pkg = context.packageName
        val sha1 = runCatching {
            val pm = context.packageManager
            val certBytes: ByteArray? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val pkgInfo = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
                val signingInfo = pkgInfo.signingInfo
                val sigs = if (signingInfo?.hasMultipleSigners() == true) {
                    signingInfo.apkContentsSigners
                } else {
                    signingInfo?.signingCertificateHistory
                }
                sigs?.firstOrNull()?.toByteArray()
            } else {
                val pkgInfo = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES)
                pkgInfo.signatures?.firstOrNull()?.toByteArray()
            }
            if (certBytes == null) {
                "Unavailable"
            } else {
                val digest = MessageDigest.getInstance("SHA-1").digest(certBytes)
                digest.joinToString(":") { b -> "%02X".format(b) }
            }
        }.getOrElse { "Unavailable" }

        return AppIdentityInfo(packageName = pkg, signingSha1 = sha1)
    }
}
