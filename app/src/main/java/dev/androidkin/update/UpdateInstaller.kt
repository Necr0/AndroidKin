package dev.androidkin.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

class UpdateFileProvider : FileProvider()

internal class UpdateInstaller(private val context: Context, http: OkHttpClient) {
    private val client = http.newBuilder().followRedirects(true).followSslRedirects(false).build()

    suspend fun download(
        release: GitHubRelease,
        progress: (bytes: Long, total: Long?) -> Unit,
    ): File = suspendCancellableCoroutine { continuation ->
        val url = requireNotNull(release.apkUrl)
        val call = client.newCall(Request.Builder().url(url).build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resumeWithException(
                        IOException("Couldn’t download the update. Try again.", e)
                    )
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching { response.use { save(it, release, progress) } }
                    continuation.resumeWith(result)
                }
            }
        )
    }

    private fun save(
        response: Response,
        release: GitHubRelease,
        progress: (Long, Long?) -> Unit,
    ): File {
        if (!response.isSuccessful) throw IOException("GitHub returned HTTP ${response.code}.")
        val body = response.body ?: throw IOException("GitHub returned an empty update.")
        val directory = File(context.cacheDir, "updates")
        val ready = File(directory, "ready")
        ready.mkdirs()
        val partial = File.createTempFile("update-", ".apk", directory)
        try {
            val total = release.apkSize ?: body.contentLength().takeIf { it > 0 }
            val digest = release.apkSha256?.let { MessageDigest.getInstance("SHA-256") }
            var bytes = 0L
            var nextProgress = 0L
            body.byteStream().use { input ->
                partial.outputStream().buffered().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        bytes += count
                        if (total != null && bytes > total)
                            throw IOException("The update size doesn’t match GitHub’s release.")
                        output.write(buffer, 0, count)
                        digest?.update(buffer, 0, count)
                        val now = SystemClock.elapsedRealtime()
                        if (now >= nextProgress) {
                            progress(bytes, total)
                            nextProgress = now + 250
                        }
                    }
                }
            }
            if (bytes == 0L || (total != null && bytes != total))
                throw IOException("The update download is incomplete. Try again.")
            if (digest != null) {
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actual.equals(release.apkSha256, ignoreCase = true))
                    throw IOException("The update checksum doesn’t match GitHub’s release.")
            }

            verifyApk(partial, release.version)
            val apk = File(ready, "AndroidKin-update.apk")
            if (!partial.renameTo(apk))
                throw IOException("Couldn’t prepare the APK for installation.")
            return apk
        } finally {
            partial.delete()
        }
    }

    @Suppress("DEPRECATION")
    private fun verifyApk(apk: File, version: String) {
        val packages = context.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val installed = packages.getPackageInfo(context.packageName, flags)
        val update =
            packages.getPackageArchiveInfo(apk.absolutePath, flags)
                ?: throw IOException("The downloaded file isn’t a readable APK.")
        if (
            update.packageName != installed.packageName ||
                update.versionName != version ||
                update.longVersionCode <= installed.longVersionCode
        ) {
            throw IOException("The APK doesn’t match the expected AndroidKin update.")
        }
        val installedSigners = installed.signingInfo?.apkContentsSigners.orEmpty().toSet()
        val updateSigners = update.signingInfo?.apkContentsSigners.orEmpty().toSet()
        if (installedSigners.isEmpty() || updateSigners != installedSigners)
            throw IOException("The update was signed with a different key from this installation.")
    }

    companion object {
        fun installIntent(context: Context, apk: File): Intent {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
            return Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
