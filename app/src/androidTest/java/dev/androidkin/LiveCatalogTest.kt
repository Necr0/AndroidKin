package dev.androidkin

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.androidkin.catalog.AxeKinCatalog
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LiveCatalogTest {
    @Test
    fun liveDetailOffersVikingFileAttachment() = runBlocking {
        val detail = InstrumentationRegistry.getArguments().getString("liveDetail").orEmpty()
        assumeTrue(
            "Supply a current AxeKin detail URL for the optional live smoke test",
            detail.isNotEmpty(),
        )
        val http = OkHttpClient()
        val catalog = AxeKinCatalog(http)
        val info = AxeKinCatalog.parseDetail(catalog.load(detail), detail)
        val mirror = info.releases.flatMap { it.parts }.flatMap { it.mirrors }.first { it.viking }
        val request = Request.Builder().url(mirror.url).header("Range", "bytes=0-15").build()
        http.newCall(request).execute().use { r ->
            assertTrue("Host returned HTTP " + r.code, r.isSuccessful)
            assertTrue(r.header("Content-Disposition").orEmpty().contains("attachment", true))
            val prefix = r.peekBody(16).bytes()
            assertTrue(
                "ZIP header",
                prefix.size >= 4 && prefix[0] == 0x50.toByte() && prefix[1] == 0x4b.toByte(),
            )
        }
    }
}
