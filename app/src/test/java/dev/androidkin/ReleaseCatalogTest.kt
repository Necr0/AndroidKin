package dev.androidkin

import dev.androidkin.update.ReleaseCatalog
import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class ReleaseCatalogTest {
    private val download =
        "https://github.com/Necr0/AndroidKin/releases/download/v0.10.0/AndroidKin-0.10.0.apk"
    private val digest = "2a94b2aa25c1e6dcb26fa5acc32a4afcff3e8b635fb08433d96353ba3d99b6fd"

    private fun catalog(downloadUrl: String = download, code: Int = 200): ReleaseCatalog =
        ReleaseCatalog(
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val request = chain.request()
                    assertEquals(
                        "https://api.github.com/repos/Necr0/AndroidKin/releases/latest",
                        request.url.toString(),
                    )
                    Response.Builder()
                        .request(request)
                        .protocol(Protocol.HTTP_1_1)
                        .code(code)
                        .message("Test response")
                        .body(
                            """{"tag_name":"v0.10.0","body":"## Changes\n\n- Added updates.",
                            "assets":[{"name":"AndroidKin-0.10.0.apk","state":"uploaded","browser_download_url":"$downloadUrl",
                            "size":24630359,"digest":"sha256:$digest"}]}"""
                                .toResponseBody()
                        )
                        .build()
                }
                .build()
        )

    @Test
    fun readsReleaseNotesAndTheOfficialApk() = runBlocking {
        val release = catalog().latest()
        assertEquals("0.10.0", release.version)
        assertTrue(release.notes.contains("Added updates."))
        assertEquals(download, release.apkUrl)
        assertEquals(digest, release.apkSha256)
        assertEquals(24630359L, release.apkSize)
        assertEquals("https://github.com/Necr0/AndroidKin/releases/tag/v0.10.0", release.pageUrl)
    }

    @Test
    fun comparesVersionsNumericallyAndNeverOffersAnOlderRelease() = runBlocking {
        val release = catalog().latest()
        assertTrue(release.isNewerThan("0.2.1"))
        assertFalse(release.isNewerThan("0.10.0"))
        assertFalse(release.isNewerThan("1.0.0"))
    }

    @Test
    fun onlyOffersAnApkFromTheExpectedGitHubRelease() = runBlocking {
        assertNull(catalog("https://example.org/update.apk").latest().apkUrl)
    }

    @Test
    fun reportsAFailedReleaseCheck() {
        assertThrows(IOException::class.java) { runBlocking { catalog(code = 403).latest() } }
    }
}
