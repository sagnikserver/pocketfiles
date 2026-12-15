package com.pocketfiles.explorer.updater

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

class GitHubUpdater(private val context: Context) {

    fun installedVersionInfo(): Pair<Long, String> {
        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(
                context.packageName,
                android.content.pm.PackageManager.PackageInfoFlags.of(0L)
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }
        return PackageInfoCompat.getLongVersionCode(pkgInfo) to (pkgInfo.versionName ?: "1.0.0")
    }

    suspend fun checkForUpdates(rawRepoSlug: String): UpdateCheckResult = withContext(Dispatchers.IO) {
        val repoSlug = RepoSlugValidator.normalize(rawRepoSlug)
            ?: return@withContext UpdateCheckResult.Error(
                "Enter a valid GitHub repository as owner/repo (for example: myname/pocketfiles-releases)."
            )

        val (installedCode, installedName) = installedVersionInfo()

        try {
            val manifest = fetchLatestManifest(repoSlug)
            if (manifest.packageName != context.packageName) {
                return@withContext UpdateCheckResult.Error(
                    "Release version.json targets \"${manifest.packageName}\" instead of \"${context.packageName}\"."
                )
            }

            if (manifest.versionCode > installedCode) {
                UpdateCheckResult.UpdateAvailable(
                    manifest = manifest,
                    installedVersionCode = installedCode,
                    installedVersionName = installedName
                )
            } else {
                UpdateCheckResult.UpToDate(
                    installedVersionCode = installedCode,
                    installedVersionName = installedName,
                    latestVersionName = manifest.versionName,
                    latestVersionCode = manifest.versionCode
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            UpdateCheckResult.Error(e.message ?: "Could not check GitHub Releases.")
        }
    }

    suspend fun downloadAndVerifyUpdate(
        manifest: UpdateManifest,
        onProgress: (DownloadProgress) -> Unit,
        isCancelled: () -> Boolean
    ): UpdateDownloadResult = withContext(Dispatchers.IO) {
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        // Clean old cached APKs first
        updatesDir.listFiles()?.forEach { old -> old.delete() }

        val targetApk = File(updatesDir, "pending-update.apk")

        try {
            downloadFileWithRedirects(
                urlString = manifest.apkUrl,
                destFile = targetApk,
                expectedSize = manifest.apkSizeBytes,
                onProgress = onProgress,
                isCancelled = isCancelled
            )

            val (installedCode, _) = installedVersionInfo()
            when (val verification = ApkVerifier.verifyDownloadedApk(
                context = context,
                apkFile = targetApk,
                expectedPackageName = context.packageName,
                installedVersionCode = installedCode,
                expectedApkSha256 = manifest.apkSha256
            )) {
                is ApkVerificationResult.Valid -> {
                    UpdateDownloadResult.ReadyToInstall(
                        apkFilePath = targetApk.absolutePath,
                        manifest = manifest,
                        signerSha256 = verification.signerSha256
                    )
                }
                is ApkVerificationResult.Invalid -> {
                    targetApk.delete()
                    UpdateDownloadResult.Error(verification.reason)
                }
            }
        } catch (_: CancelledException) {
            targetApk.delete()
            UpdateDownloadResult.Cancelled
        } catch (ce: CancellationException) {
            targetApk.delete()
            throw ce
        } catch (e: Exception) {
            targetApk.delete()
            UpdateDownloadResult.Error(e.message ?: "Download failed.")
        }
    }

    fun canRequestPackageInstalls(): Boolean {
        return context.packageManager.canRequestPackageInstalls()
    }

    fun buildInstallUnknownAppsSettingsIntent(): Intent {
        return Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun buildSystemInstallerIntent(apkFilePath: String): Intent {
        val apkFile = File(apkFilePath)
        val contentUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun fetchLatestManifest(repoSlug: String): UpdateManifest {
        // Primary path: direct release download URL (avoids GitHub REST API rate limits)
        val directUrl = "https://github.com/$repoSlug/releases/latest/download/version.json"
        val directAttempt = runCatching { fetchTextWithRedirects(directUrl) }.getOrNull()
        if (!directAttempt.isNullOrBlank()) {
            return UpdateManifestParser.parseVersionJson(directAttempt)
        }

        // Fallback: GitHub Releases API
        val apiUrl = "https://api.github.com/repos/$repoSlug/releases/latest"
        val releaseJson = fetchTextWithRedirects(
            apiUrl,
            extraHeaders = mapOf("Accept" to "application/vnd.github+json")
        )
        val releaseObj = JSONObject(releaseJson)
        val body = releaseObj.optString("body")
        val assets = releaseObj.optJSONArray("assets")
            ?: throw IOException("No assets found on the latest GitHub release.")

        var versionJsonAssetUrl: String? = null
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            if (asset.optString("name").equals("version.json", ignoreCase = true)) {
                versionJsonAssetUrl = asset.optString("browser_download_url")
                break
            }
        }

        val resolvedUrl = versionJsonAssetUrl?.takeIf { it.startsWith("https://") }
            ?: throw IOException("Latest release does not contain a version.json file.")
        val versionJsonRaw = fetchTextWithRedirects(resolvedUrl)
        return UpdateManifestParser.parseVersionJson(versionJsonRaw, fallbackReleaseNotes = body)
    }

    private fun openFollowingRedirects(
        startUrl: String,
        extraHeaders: Map<String, String> = emptyMap()
    ): HttpURLConnection {
        var currentUrl = startUrl
        var redirects = 0
        while (redirects <= MAX_REDIRECTS) {
            require(currentUrl.startsWith("https://", ignoreCase = true)) {
                "Refusing non-HTTPS URL: $currentUrl"
            }
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "PocketFiles-Android-Updater")
                extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IOException("Redirect without Location header (HTTP $code)")
                }
                currentUrl = URL(URL(currentUrl), location).toString()
                redirects++
                continue
            }
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.use { it.readText() }
                conn.disconnect()
                val detail = when (code) {
                    404 -> "Release or version.json not found (HTTP 404). Make sure the repository is public and has a published release."
                    403 -> "GitHub rejected or rate-limited the request (HTTP 403)."
                    else -> "HTTP $code${if (!err.isNullOrBlank()) ": ${err.take(120)}" else ""}"
                }
                throw IOException(detail)
            }
            return conn
        }
        throw IOException("Too many redirects while contacting GitHub.")
    }

    private fun fetchTextWithRedirects(
        urlString: String,
        extraHeaders: Map<String, String> = emptyMap()
    ): String {
        val conn = openFollowingRedirects(urlString, extraHeaders)
        return try {
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun downloadFileWithRedirects(
        urlString: String,
        destFile: File,
        expectedSize: Long,
        onProgress: (DownloadProgress) -> Unit,
        isCancelled: () -> Boolean
    ) {
        val conn = openFollowingRedirects(urlString)
        try {
            val contentLength = conn.contentLengthLong.takeIf { it > 0L }
                ?: expectedSize.coerceAtLeast(0L)
            val buffer = ByteArray(64 * 1024)
            var downloaded = 0L

            BufferedInputStream(conn.inputStream, 64 * 1024).use { input ->
                FileOutputStream(destFile).use { output ->
                    while (true) {
                        coroutineContext.ensureActive()
                        if (isCancelled()) throw CancelledException()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        onProgress(
                            DownloadProgress(
                                bytesDownloaded = downloaded,
                                totalBytes = contentLength.coerceAtLeast(downloaded)
                            )
                        )
                    }
                    output.flush()
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private class CancelledException : RuntimeException()

    companion object {
        private const val MAX_REDIRECTS = 6
    }
}
