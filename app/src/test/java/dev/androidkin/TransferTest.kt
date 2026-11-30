package dev.androidkin

import dev.androidkin.transfer.*
import java.io.File
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.*
import org.junit.Assert.*
import org.junit.Test

class TransferTest {
    private fun runTransfer(
        vararg responses: MockResponse,
        check: (TransferClient, String, File) -> Unit,
    ) {
        MockWebServer().use { server ->
            responses.forEach(server::enqueue)
            server.start()
            val file = File.createTempFile("kin", ".part")
            try {
                check(
                    TransferClient(OkHttpClient(), allowHttp = true),
                    server.url("/start").toString(),
                    file,
                )
            } finally {
                file.delete()
            }
        }
    }

    @Test
    fun followsRedirectToFile() =
        runTransfer(
            MockResponse().setResponseCode(302).addHeader("Location", "/file"),
            MockResponse()
                .addHeader("Content-Disposition", "attachment; filename=demo.iso")
                .setBody("sample"),
        ) { client, url, file ->
            val result = client.fetch(url, file)
            assertEquals("demo.iso", (result as Fetch.Saved).name)
            assertEquals("sample", file.readText())
        }

    @Test
    fun htmlIsHostInteraction() =
        runTransfer(
            MockResponse().addHeader("Content-Type", "text/html").setBody("<form>wait</form>")
        ) { c, u, f ->
            assertTrue(c.fetch(u, f) is Fetch.Browser)
            assertEquals(0L, f.length())
        }

    @Test
    fun expiredPageIsNotRom() =
        runTransfer(MockResponse().setBody("<!DOCTYPE html><html>expired</html>")) { c, u, f ->
            assertTrue(c.fetch(u, f) is Fetch.Browser)
        }

    @Test
    fun ambiguousResponsesNeedBrowser() {
        for (body in listOf("File not found", "{  \"code\": 401}", "temporary error")) {
            runTransfer(
                MockResponse().addHeader("Content-Type", "application/octet-stream").setBody(body)
            ) { c, u, f ->
                assertTrue(c.fetch(u, f) is Fetch.Browser)
                assertEquals(0L, f.length())
            }
        }
    }

    @Test
    fun goneDiffersFromTransient() =
        runTransfer(MockResponse().setResponseCode(410)) { c, u, f ->
            assertTrue(c.fetch(u, f) is Fetch.Gone)
        }

    @Test
    fun confirmedRangeResumesOnlyAtSameUrl() =
        runTransfer(
            MockResponse()
                .setResponseCode(206)
                .addHeader("ETag", "\"same\"")
                .addHeader("Content-Range", "bytes 3-5/6")
                .addHeader("Content-Disposition", "attachment; filename=d.iso")
                .setBody("def")
        ) { c, u, f ->
            f.writeText("abc")
            assertTrue(c.fetch(u, f, validator = u + "\n\"same\"") is Fetch.Saved)
            assertEquals("abcdef", f.readText())
        }

    @Test
    fun changedUrlCannotAppendUnderMatchingTag() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/new"))
            server.enqueue(
                MockResponse()
                    .addHeader("ETag", "\"same\"")
                    .addHeader("Content-Disposition", "attachment; filename=d.iso")
                    .setBody("new")
            )
            server.start()
            val u = server.url("/old").toString()
            val f = File.createTempFile("kin", ".partial")
            try {
                f.writeText("old")
                TransferClient(OkHttpClient(), allowHttp = true)
                    .fetch(u, f, validator = u + "\n\"same\"")
                assertEquals("bytes=3-", server.takeRequest().getHeader("Range"))
                assertNull(server.takeRequest().getHeader("Range"))
                assertEquals("new", f.readText())
            } finally {
                f.delete()
            }
        }
    }

    @Test
    fun temporaryFailureIsRetryable() =
        runTransfer(MockResponse().setResponseCode(503)) { c, u, f ->
            assertThrows(java.io.IOException::class.java) { c.fetch(u, f) }
        }

    @Test
    fun ignoredRangeRestarts() =
        runTransfer(
            MockResponse()
                .addHeader("Content-Disposition", "attachment; filename=d.iso")
                .setBody("new")
        ) { c, u, f ->
            f.writeText("old")
            assertTrue(c.fetch(u, f, validator = "\"old\"") is Fetch.Saved)
            assertEquals("new", f.readText())
        }
}
