package dev.androidkin

import android.app.Application
import android.content.Context
import androidx.test.runner.AndroidJUnitRunner
import dev.androidkin.catalog.AxeKinCatalog
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody

class JourneyRunner : AndroidJUnitRunner() {
    override fun newApplication(cl: ClassLoader, name: String, context: Context): Application =
        super.newApplication(cl, JourneyApp::class.java.name, context)
}

// Substitute catalog and release records while retaining real Android download handoff.
class JourneyApp : KinApp() {
    @Volatile var latestReleaseVersion = BuildConfig.VERSION_NAME
    val transferStarted = java.util.concurrent.CountDownLatch(1)
    val allowTransfer = java.util.concurrent.CountDownLatch(1)
    val resumedTransferStarted = java.util.concurrent.CountDownLatch(1)
    val allowResumedTransfer = java.util.concurrent.CountDownLatch(1)
    override val http by lazy {
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                if (chain.request().url.host == "api.github.com") {
                    val version = latestReleaseVersion
                    val fixture =
                        """{"tag_name":"v$version","published_at":"2026-12-02T10:00:00Z",
                        "body":"Updater test notes","assets":[{"name":"AndroidKin-$version.apk","state":"uploaded",
                        "browser_download_url":"https://github.com/Necr0/AndroidKin/releases/download/v$version/AndroidKin-$version.apk"}]}"""
                    return@addInterceptor Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(fixture.toResponseBody("application/json".toMediaType()))
                        .build()
                }
                if (chain.request().url.host == "codeload.github.com") {
                    if (transferStarted.count > 0) {
                        transferStarted.countDown()
                        check(allowTransfer.await(30, java.util.concurrent.TimeUnit.SECONDS))
                    } else {
                        resumedTransferStarted.countDown()
                        check(allowResumedTransfer.await(30, java.util.concurrent.TimeUnit.SECONDS))
                    }
                }
                chain.proceed(chain.request())
            }
            .build()
    }
    override val catalog by lazy {
        val console = """{"name":"PlayStation Portable","slug":"psp"}"""
        val game =
            """{"title":"AndroidKin transfer sample","description":"An openly accessible test archive.","slug":"demo","fileSize":"1 KB","platforms":[$console],
            "downloadLinks":[{"url":"https://codeload.github.com/octocat/Hello-World/zip/refs/heads/master","type":"base"}]}"""
        val fixture =
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val req = chain.request()
                    val props =
                        if (req.url.encodedPath == "/games")
                            """{"platforms":[$console],"games":{"meta":{"currentPage":1,"lastPage":1},"data":[$game]}}"""
                        else """{"game":$game}"""
                    val html =
                        """<script data-page="app" type="application/json">{"props":$props}</script>"""
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(html.toResponseBody("text/html".toMediaType()))
                        .build()
                }
                .build()
        AxeKinCatalog(fixture)
    }
}
