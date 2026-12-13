package dev.androidkin

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.runner.AndroidJUnitRunner
import coil.ImageLoader
import dev.androidkin.catalog.AxeKinCatalog
import java.io.ByteArrayOutputStream
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody

class JourneyRunner : AndroidJUnitRunner() {
    override fun newApplication(cl: ClassLoader, name: String, context: Context): Application =
        super.newApplication(cl, JourneyApp::class.java.name, context)
}

// Substitute catalog and release records while retaining real Android download handoff.
class JourneyApp : KinApp() {
    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .okHttpClient {
                OkHttpClient.Builder()
                    .addInterceptor { chain ->
                        val request = chain.request()
                        if (request.url.host != "example.org")
                            return@addInterceptor chain.proceed(request)
                        val color =
                            if (request.url.encodedPath == "/screen-1.png") Color.rgb(38, 104, 87)
                            else Color.rgb(67, 87, 136)
                        val image = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888)
                        image.eraseColor(color)
                        val bytes = ByteArrayOutputStream()
                        image.compress(Bitmap.CompressFormat.PNG, 100, bytes)
                        image.recycle()
                        Response.Builder()
                            .request(request)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(bytes.toByteArray().toResponseBody("image/png".toMediaType()))
                            .build()
                    }
                    .build()
            }
            .build()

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
                if (chain.request().url.host == "vikingfile.com") {
                    return@addInterceptor Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Missing")
                        .body("".toResponseBody())
                        .build()
                }
                if (chain.request().url.host == "hostb.org") {
                    val payload =
                        when (chain.request().url.encodedPath) {
                            "/UPDATE/download" -> "update"
                            "/DLC/download" -> "dlc"
                            else -> error("Unexpected HostB path: ${chain.request().url.encodedPath}")
                        }
                    return@addInterceptor Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Disposition", "attachment; filename*=UTF=8''$payload.nsp")
                        .body(payload.toResponseBody("application/octet-stream".toMediaType()))
                        .build()
                }
                if (
                    chain.request().url.host == "github.com" &&
                        chain
                            .request()
                            .url
                            .encodedPath
                            .startsWith("/Necr0/AndroidKin/releases/download/")
                ) {
                    return@addInterceptor Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(
                            "Invalid APK test payload"
                                .toResponseBody(
                                    "application/vnd.android.package-archive".toMediaType()
                                )
                        )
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
            "screenshots":[{"url":"https://example.org/screen-1.png","sortOrder":0},{"url":"https://example.org/screen-2.png","sortOrder":1}],
            "downloadLinks":[{"url":"https://vikingfile.com/f/missing","type":"base"},{"url":"https://codeload.github.com/octocat/Hello-World/zip/refs/heads/master","type":"base"}]}"""
        val switch = """{"name":"Nintendo Switch","slug":"switch"}"""
        val addOns =
            """{"title":"AndroidKin add-on sample","slug":"addons","platforms":[$switch],
            "downloadLinks":[{"url":"https://vikingfile.com/f/missing","type":"base","name":"Sample"},
            {"url":"https://vikingfile.com/f/missing-update","type":"update","name":"Sample"},
            {"url":"https://hostb.org/UPDATE","type":"update","name":"Sample"},
            {"url":"https://hostb.org/DLC","type":"dlc","name":"Sample"}]}"""
        val fixture =
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val req = chain.request()
                    val props =
                        when (req.url.encodedPath) {
                            "/games" ->
                                """{"platforms":[$console,$switch],"games":{"meta":{"currentPage":1,"lastPage":1},"data":[$game,$addOns]}}"""
                            "/games/addons" -> """{"game":$addOns}"""
                            else -> """{"game":$game}"""
                        }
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
