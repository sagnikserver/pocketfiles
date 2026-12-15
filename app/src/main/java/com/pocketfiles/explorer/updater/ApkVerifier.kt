package com.pocketfiles.explorer.updater

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.Locale

sealed class ApkVerificationResult {
    data class Valid(
        val packageName: String,
        val versionCode: Long,
        val versionName: String,
        val signerSha256: String
    ) : ApkVerificationResult()

    data class Invalid(val reason: String) : ApkVerificationResult()
}

object ApkVerifier {

    fun getInstalledSigningCertSha256(context: Context): List<String> {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, flags)
        }
        return extractSigningSha256s(pkgInfo)
    }

    fun verifyDownloadedApk(
        context: Context,
        apkFile: File,
        expectedPackageName: String,
        installedVersionCode: Long,
        expectedApkSha256: String?
    ): ApkVerificationResult {
        if (!apkFile.exists() || apkFile.length() == 0L) {
            return ApkVerificationResult.Invalid("Downloaded APK file is missing or empty.")
        }

        if (!expectedApkSha256.isNullOrBlank()) {
            val actualFileHash = sha256Hex(apkFile)
            if (!actualFileHash.equals(expectedApkSha256.trim(), ignoreCase = true)) {
                return ApkVerificationResult.Invalid(
                    "Downloaded APK checksum mismatch (expected $expectedApkSha256, got $actualFileHash)."
                )
            }
        }

        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }

        val archiveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(
                apkFile.absolutePath,
                PackageManager.PackageInfoFlags.of(flags.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
        } ?: return ApkVerificationResult.Invalid("Downloaded file is not a valid Android APK.")

        if (archiveInfo.packageName != expectedPackageName) {
            return ApkVerificationResult.Invalid(
                "Package name mismatch: expected \"$expectedPackageName\", got \"${archiveInfo.packageName}\"."
            )
        }

        val apkVersionCode = PackageInfoCompat.getLongVersionCode(archiveInfo)
        if (apkVersionCode <= installedVersionCode) {
            return ApkVerificationResult.Invalid(
                "Downloaded APK versionCode ($apkVersionCode) is not newer than installed ($installedVersionCode)."
            )
        }

        val installedCerts = getInstalledSigningCertSha256(context)
        val archiveCerts = extractSigningSha256s(archiveInfo)
        if (installedCerts.isEmpty() || archiveCerts.isEmpty()) {
            return ApkVerificationResult.Invalid("Could not verify APK signing certificate.")
        }

        val matchedCert = archiveCerts.firstOrNull { it in installedCerts }
            ?: return ApkVerificationResult.Invalid(
                "Signing certificate mismatch! This APK was not signed with the same key as the installed app."
            )

        return ApkVerificationResult.Valid(
            packageName = archiveInfo.packageName,
            versionCode = apkVersionCode,
            versionName = archiveInfo.versionName ?: "?",
            signerSha256 = matchedCert
        )
    }

    private fun extractSigningSha256s(pkgInfo: PackageInfo): List<String> {
        val signatures: Array<Signature> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = pkgInfo.signingInfo ?: return emptyList()
            if (info.hasMultipleSigners()) {
                info.apkContentsSigners
            } else {
                info.signingCertificateHistory
            }
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.signatures ?: emptyArray()
        }

        return signatures.map { sig ->
            val digest = MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
            digest.joinToString("") { b -> String.format(Locale.US, "%02x", b) }
        }
    }

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { b -> String.format(Locale.US, "%02x", b) }
    }
}
