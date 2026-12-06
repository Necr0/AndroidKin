package dev.androidkin.update

import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

internal data class GitHubRelease(
    val version: String,
    val notes: String,
    val publishedOn: LocalDate?,
    val pageUrl: String,
    val apkUrl: String?,
    val apkSha256: String? = null,
    val apkSize: Long? = null,
) {
    fun isNewerThan(installed: String): Boolean {
        val latest = StableVersion.parse(version) ?: return false
        val current = StableVersion.parse(installed) ?: return false
        return latest > current
    }
}

private data class StableVersion(val major: Int, val minor: Int, val patch: Int) :
    Comparable<StableVersion> {
    override fun compareTo(other: StableVersion): Int =
        compareValuesBy(
            this,
            other,
            StableVersion::major,
            StableVersion::minor,
            StableVersion::patch,
        )

    companion object {
        private val pattern = Regex("""v?([0-9]+)\.([0-9]+)\.([0-9]+)""")

        fun parse(text: String): StableVersion? {
            val parts = pattern.matchEntire(text)?.groupValues ?: return null
            return StableVersion(
                parts[1].toIntOrNull() ?: return null,
                parts[2].toIntOrNull() ?: return null,
                parts[3].toIntOrNull() ?: return null,
            )
        }
    }
}

internal class ReleaseCatalog(http: OkHttpClient) {
    private val client =
        http.newBuilder().callTimeout(10, TimeUnit.SECONDS).followRedirects(false).build()

    suspend fun latest(): GitHubRelease =
        withContext(Dispatchers.IO) {
            val request =
                Request.Builder()
                    .url("https://api.github.com/repos/Necr0/AndroidKin/releases/latest")
                    .header("Accept", "application/vnd.github+json")
                    .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful)
                    throw IOException("GitHub returned HTTP ${response.code}.")
                val body =
                    response.body?.string()
                        ?: throw IOException("GitHub returned an empty release.")
                parseRelease(JSONObject(body))
            }
        }

    private fun parseRelease(json: JSONObject): GitHubRelease {
        val tag = json.optString("tag_name")
        val version = tag.removePrefix("v")
        if (
            StableVersion.parse(tag) == null ||
                json.optBoolean("draft") ||
                json.optBoolean("prerelease")
        ) {
            throw IOException("GitHub did not return a stable AndroidKin version.")
        }
        val name = "AndroidKin-$version.apk"
        val expectedUrl = "$PROJECT_URL/releases/download/$tag/$name"
        val assets = json.optJSONArray("assets")
        val officialApk =
            (0 until (assets?.length() ?: 0)).firstNotNullOfOrNull { index ->
                val asset = assets?.optJSONObject(index) ?: return@firstNotNullOfOrNull null
                asset.takeIf {
                    asset.optString("name") == name &&
                        asset.optString("state") == "uploaded" &&
                        asset.optString("browser_download_url") == expectedUrl
                }
            }
        val notes = json.optString("body", "").takeUnless { json.isNull("body") }.orEmpty()
        return GitHubRelease(
            version = version,
            notes =
                notes
                    .replace(Regex("""(?m)^#{1,6}[ \t]+"""), "")
                    .replace(Regex("""(?m)^[-*][ \t]+"""), "• ")
                    .replace("**", "")
                    .trim(),
            publishedOn =
                runCatching { LocalDate.parse(json.optString("published_at").take(10)) }
                    .getOrNull(),
            pageUrl = "$PROJECT_URL/releases/tag/$tag",
            apkUrl = expectedUrl.takeIf { officialApk != null },
            apkSha256 =
                officialApk
                    ?.optString("digest")
                    ?.takeIf { it.matches(Regex("sha256:[a-fA-F0-9]{64}")) }
                    ?.removePrefix("sha256:"),
            apkSize = officialApk?.optLong("size")?.takeIf { it > 0 },
        )
    }

    companion object {
        const val PROJECT_URL = "https://github.com/Necr0/AndroidKin"
        const val DEVELOPER_URL = "https://github.com/Necr0"
    }
}
