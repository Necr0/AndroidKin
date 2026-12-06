package dev.androidkin

import android.app.Application
import android.content.Intent
import android.webkit.CookieManager
import android.webkit.WebSettings
import androidx.room.Room
import coil.ImageLoader
import coil.ImageLoaderFactory
import dev.androidkin.catalog.AxeKinCatalog
import dev.androidkin.queue.QueueDatabase
import dev.androidkin.transfer.TransferClient
import dev.androidkin.transfer.TransferService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

open class KinApp : Application(), ImageLoaderFactory {
    open val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .build()
    }
    private val catalogHttp by lazy {
        val origin = AxeKinCatalog.SITE_URL.toHttpUrl()
        val cookies = CookieManager.getInstance()
        val agent = WebSettings.getDefaultUserAgent(this)
        http
            .newBuilder()
            .addNetworkInterceptor { chain ->
                val request = chain.request()
                val url = request.url
                // Share only the existing first-party WebView session with catalog and artwork
                // requests.
                val cookie =
                    if (
                        url.scheme == origin.scheme &&
                            url.host == origin.host &&
                            url.port == origin.port
                    )
                        cookies.getCookie(url.toString())
                    else null
                val authenticated =
                    if (cookie.isNullOrBlank()) request
                    else
                        request
                            .newBuilder()
                            .header("Cookie", cookie)
                            .header("User-Agent", agent)
                            .build()
                chain.proceed(authenticated)
            }
            .build()
    }

    open val catalog by lazy { AxeKinCatalog(catalogHttp) }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this).okHttpClient { catalogHttp }.build()

    val db by lazy {
        Room.databaseBuilder(this, QueueDatabase::class.java, "androidkin.db").build()
    }
    val jobs
        get() = db.jobs()

    internal val activeTransfer = AtomicReference<Pair<Long, TransferClient>?>()

    fun kick() {
        startForegroundService(Intent(this, TransferService::class.java))
    }
}
