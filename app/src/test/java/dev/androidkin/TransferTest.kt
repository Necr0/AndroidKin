package dev.androidkin

import dev.androidkin.catalog.Mirror
import dev.androidkin.transfer.*
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.*
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class TransferTest {
    private val vikingLanding = "https://vikingfile.com/f/sample"

    private fun signedObject(signature: String, version: String = "one") =
        "https://bucket.s3.bhs.io.cloud.ovh.net/file.iso?versionId=$version" +
            "&X-Amz-Algorithm=AWS4-HMAC-SHA256&X-Amz-Credential=demo/20261202/bhs/s3/aws4_request" +
            "&X-Amz-Signature=$signature"

    private fun reply(
        request: Request,
        code: Int,
        body: String = "",
        vararg headers: Pair<String, String>,
    ): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("Test response")
            .body(body.toResponseBody())
            .apply { headers.forEach { (key, value) -> header(key, value) } }
            .build()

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
    fun savesHostBAttachmentWithItsOriginalFilename() {
        val http =
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val request = chain.request()
                    assertEquals("https://hostb.org/2DTP/download", request.url.toString())
                    reply(
                        request,
                        200,
                        "sample",
                        "Content-Type" to "application/octet-stream",
                        "Content-Disposition" to "attachment; filename*=UTF=8''Update%20v1.2.nsp",
                    )
                }
                .build()
        val file = File.createTempFile("kin-hostb", ".part")
        try {
            val result = TransferClient(http).fetch(Mirror("https://hostb.org/2DTP").downloadUrl, file)
            assertEquals("Update v1.2.nsp", (result as Fetch.Saved).name)
            assertEquals("sample", file.readText())
        } finally {
            file.delete()
        }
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
    fun renewedVikingSignatureResumesTheSameObject() {
        val old = signedObject("old")
        val refreshed = signedObject("fresh")
        val requests = mutableListOf<Request>()
        val http =
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val request = chain.request()
                    requests += request
                    when (request.url.toString()) {
                        vikingLanding -> reply(request, 302, "", "Location" to refreshed)
                        refreshed ->
                            if (request.header("Range") == null)
                                reply(request, 200, "abcdef", "ETag" to "\"same\"")
                            else
                                reply(
                                    request,
                                    206,
                                    "def",
                                    "ETag" to "\"same\"",
                                    "Content-Range" to "bytes 3-5/6",
                                )
                        else -> reply(request, 404)
                    }
                }
                .build()
        val file = File.createTempFile("kin", ".partial")
        try {
            file.writeText("abc")
            assertEquals(
                Fetch.Saved("file.iso"),
                TransferClient(http).fetch(vikingLanding, file, validator = "$old\n\"same\""),
            )
            assertNull(requests.first().header("Range"))
            assertTrue(requests.last().header("Range").orEmpty().startsWith("bytes=3-"))
            assertEquals("\"same\"", requests.last().header("If-Match"))
            assertEquals("abcdef", file.readText())
        } finally {
            file.delete()
        }
    }

    @Test
    fun expiredVikingUrlRenewsThroughItsPublicPage() {
        val old = signedObject("old")
        val refreshed = signedObject("fresh")
        val requests = mutableListOf<Request>()
        val http =
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val request = chain.request()
                    requests += request
                    when (request.url.toString()) {
                        old -> reply(request, 403)
                        vikingLanding -> reply(request, 302, "", "Location" to refreshed)
                        refreshed ->
                            reply(
                                request,
                                206,
                                "def",
                                "ETag" to "\"same\"",
                                "Content-Range" to "bytes 3-5/6",
                            )
                        else -> reply(request, 404)
                    }
                }
                .build()
        val file = File.createTempFile("kin", ".partial")
        try {
            file.writeText("abc")
            assertEquals(
                Fetch.Saved("file.iso"),
                TransferClient(http)
                    .fetch(
                        old,
                        file,
                        validator = "$old\n\"same\"",
                        expectedTotal = 6,
                        refreshFrom = vikingLanding,
                    ),
            )
            assertEquals(listOf(old, vikingLanding, refreshed), requests.map { it.url.toString() })
            assertEquals("bytes=3-5", requests.last().header("Range"))
            assertEquals("abcdef", file.readText())
        } finally {
            file.delete()
        }
    }

    @Test
    fun renewedVikingUrlWithDifferentVersionRestartsSafely() {
        val old = signedObject("old")
        val differentVersion = signedObject("fresh", version = "two")
        val http =
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val request = chain.request()
                    check(request.header("Range") == null)
                    when (request.url.toString()) {
                        vikingLanding -> reply(request, 302, "", "Location" to differentVersion)
                        differentVersion -> reply(request, 200, "new", "ETag" to "\"same\"")
                        else -> reply(request, 404)
                    }
                }
                .build()
        val file = File.createTempFile("kin", ".partial")
        try {
            file.writeText("old")
            assertEquals(
                Fetch.Saved("file.iso"),
                TransferClient(http).fetch(vikingLanding, file, validator = "$old\n\"same\""),
            )
            assertEquals("new", file.readText())
        } finally {
            file.delete()
        }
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
    fun continuesAcrossMultipleValidatedRanges() =
        runTransfer(
            MockResponse()
                .setResponseCode(206)
                .addHeader("ETag", "\"same\"")
                .addHeader("Content-Range", "bytes 3-5/9")
                .addHeader("Content-Disposition", "attachment; filename=d.iso")
                .setBody("def"),
            MockResponse()
                .setResponseCode(206)
                .addHeader("ETag", "\"same\"")
                .addHeader("Content-Range", "bytes 6-8/9")
                .addHeader("Content-Disposition", "attachment; filename=d.iso")
                .setBody("ghi"),
        ) { c, u, f ->
            f.writeText("abc")
            assertTrue(c.fetch(u, f, validator = u + "\n\"same\"") is Fetch.Saved)
            assertEquals("abcdefghi", f.readText())
        }

    @Test
    fun largeDownloadRequestsTheRemainingChunk() {
        val chunk = 8 * 1024 * 1024
        val total = chunk + 4
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse()
                    .addHeader("ETag", "\"same\"")
                    .addHeader("Accept-Ranges", "bytes")
                    .setBody(Buffer().write(ByteArray(total)))
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(206)
                    .addHeader("ETag", "\"same\"")
                    .addHeader("Content-Range", "bytes $chunk-${total - 1}/$total")
                    .setBody("tail")
            )
            server.start()
            val file = File.createTempFile("kin", ".partial")
            try {
                val url = server.url("/file.iso").toString()
                assertEquals(
                    Fetch.Saved("file.iso"),
                    TransferClient(OkHttpClient(), allowHttp = true).fetch(url, file),
                )
                assertEquals(total.toLong(), file.length())
                RandomAccessFile(file, "r").use {
                    it.seek(chunk.toLong() - 1)
                    assertEquals(0, it.read())
                    val tail = ByteArray(4)
                    it.readFully(tail)
                    assertEquals("tail", tail.decodeToString())
                }
                assertNull(server.takeRequest().getHeader("Range"))
                assertEquals("bytes=$chunk-${total - 1}", server.takeRequest().getHeader("Range"))
            } finally {
                file.delete()
            }
        }
    }

    @Test
    fun largeRangesOverlapAndAreAppendedInByteOrder() {
        val chunk = 8 * 1024 * 1024
        val prefixSize = 128 * 1024
        val tailStart = prefixSize + chunk
        val total = tailStart + 3
        val lastRangeStarted = CountDownLatch(1)
        MockWebServer().use { server ->
            server.dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        val response = MockResponse().addHeader("ETag", "\"same\"")
                        val range = request.getHeader("Range")
                        if (range == null) {
                            // The initial response supplies the prefix before parallel requests
                            // start.
                            return response
                                .addHeader("Accept-Ranges", "bytes")
                                .setBody(
                                    Buffer().writeUtf8("start!").write(ByteArray(prefixSize - 6))
                                )
                                .setHeader("Content-Length", total)
                        }
                        if (request.getHeader("If-Range") != "\"same\"")
                            return MockResponse().setResponseCode(400)
                        response.setResponseCode(206)
                        return when (range) {
                            "bytes=$prefixSize-${tailStart - 1}" -> {
                                if (!lastRangeStarted.await(5, TimeUnit.SECONDS))
                                    return MockResponse().setResponseCode(503)
                                response
                                    .addHeader(
                                        "Content-Range",
                                        "bytes $prefixSize-${tailStart - 1}/$total",
                                    )
                                    .setBody(
                                        Buffer().writeUtf8("middle").write(ByteArray(chunk - 6))
                                    )
                            }
                            "bytes=$tailStart-${total - 1}" -> {
                                lastRangeStarted.countDown()
                                response
                                    .addHeader(
                                        "Content-Range",
                                        "bytes $tailStart-${total - 1}/$total",
                                    )
                                    .setBody("end")
                            }
                            else -> MockResponse().setResponseCode(400)
                        }
                    }
                }
            server.start()
            val file = File.createTempFile("kin", ".partial")
            try {
                val url = server.url("/file.iso").toString()
                assertEquals(
                    Fetch.Saved("file.iso"),
                    TransferClient(OkHttpClient(), allowHttp = true).fetch(url, file),
                )
                assertEquals(0L, lastRangeStarted.count)
                assertEquals(total.toLong(), file.length())
                RandomAccessFile(file, "r").use {
                    val prefix = ByteArray(6)
                    it.readFully(prefix)
                    assertEquals("start!", prefix.decodeToString())
                    val middle = ByteArray(6)
                    it.seek(prefixSize.toLong())
                    it.readFully(middle)
                    assertEquals("middle", middle.decodeToString())
                    it.seek(tailStart.toLong() - 1)
                    assertEquals(0, it.read())
                    val tail = ByteArray(3)
                    it.readFully(tail)
                    assertEquals("end", tail.decodeToString())
                }
            } finally {
                file.delete()
            }
        }
    }

    @Test
    fun droppedParallelRangeRetriesWithoutDownloadingItsSiblingAgain() {
        val chunk = 8 * 1024 * 1024
        val total = chunk + 9
        val tailStarted = CountDownLatch(1)
        val firstAttempts = AtomicInteger()
        val tailAttempts = AtomicInteger()
        val http =
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val request = chain.request()
                    val response =
                        when (request.header("Range")) {
                            "bytes=3-${chunk + 2}" ->
                                reply(request, 206, "def", "Content-Range" to "bytes 3-5/$total")
                            "bytes=6-${chunk + 5}" -> {
                                if (firstAttempts.incrementAndGet() == 1) {
                                    assertTrue(tailStarted.await(5, TimeUnit.SECONDS))
                                    throw java.net.SocketTimeoutException(
                                        "Range connection dropped"
                                    )
                                }
                                reply(
                                        request,
                                        206,
                                        "",
                                        "Content-Range" to "bytes 6-${chunk + 5}/$total",
                                    )
                                    .newBuilder()
                                    .body(ByteArray(chunk) { 'x'.code.toByte() }.toResponseBody())
                                    .build()
                            }
                            "bytes=${chunk + 6}-${total - 1}" -> {
                                tailAttempts.incrementAndGet()
                                tailStarted.countDown()
                                reply(
                                    request,
                                    206,
                                    "end",
                                    "Content-Range" to "bytes ${chunk + 6}-${total - 1}/$total",
                                )
                            }
                            else -> error("Unexpected range")
                        }
                    response.newBuilder().header("ETag", "\"same\"").build()
                }
                .build()
        val file = File.createTempFile("kin", ".partial")
        try {
            file.writeText("abc")
            val url = "https://example.test/file.iso"
            assertEquals(
                Fetch.Saved("file.iso"),
                TransferClient(http).fetch(url, file, validator = "$url\n\"same\""),
            )
            assertEquals(2, firstAttempts.get())
            assertEquals(1, tailAttempts.get())
            assertEquals(total.toLong(), file.length())
            RandomAccessFile(file, "r").use {
                it.seek(chunk.toLong() + 5)
                assertEquals('x'.code, it.read())
                assertEquals("end", ByteArray(3).also(it::readFully).decodeToString())
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun rejectedParallelRangeRetriesThroughTheSingleStreamPath() {
        val chunk = 8 * 1024 * 1024
        val total = chunk + 9
        val firstRangeRequests = AtomicInteger()
        MockWebServer().use { server ->
            server.dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        val response =
                            MockResponse().setResponseCode(206).addHeader("ETag", "\"same\"")
                        return when (request.getHeader("Range")) {
                            "bytes=3-${chunk + 2}" ->
                                response
                                    .addHeader("Content-Range", "bytes 3-5/$total")
                                    .setBody("def")
                            "bytes=6-${chunk + 5}" ->
                                if (firstRangeRequests.incrementAndGet() == 1) {
                                    // The host refuses this request while the parallel window is
                                    // open.
                                    MockResponse().setResponseCode(429)
                                } else {
                                    response
                                        .addHeader("Content-Range", "bytes 6-${chunk + 5}/$total")
                                        .setBody(Buffer().write(ByteArray(chunk)))
                                }
                            "bytes=${chunk + 6}-${total - 1}" ->
                                response
                                    .addHeader(
                                        "Content-Range",
                                        "bytes ${chunk + 6}-${total - 1}/$total",
                                    )
                                    .setBody("end")
                            else -> MockResponse().setResponseCode(400)
                        }
                    }
                }
            server.start()
            val file = File.createTempFile("kin", ".partial")
            try {
                file.writeText("abc")
                val url = server.url("/file.iso").toString()
                assertEquals(
                    Fetch.Saved("file.iso"),
                    TransferClient(OkHttpClient(), allowHttp = true)
                        .fetch(url, file, validator = "$url\n\"same\""),
                )
                assertEquals(2, firstRangeRequests.get())
                assertEquals(total.toLong(), file.length())
                assertFalse(File(file.parentFile, "${file.name}.ranges").exists())
            } finally {
                file.delete()
            }
        }
    }

    @Test
    fun cancelKeepsBytesAlreadyReceivedFromTheFirstParallelRange() {
        val chunk = 8 * 1024 * 1024
        val total = chunk + 9
        val rangesStarted = CountDownLatch(2)
        val resume = Executors.newSingleThreadExecutor()
        MockWebServer().use { server ->
            server.dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse =
                        when (request.getHeader("Range")) {
                            "bytes=3-${chunk + 2}" ->
                                MockResponse()
                                    .setResponseCode(206)
                                    .addHeader("ETag", "\"same\"")
                                    .addHeader("Content-Range", "bytes 3-5/$total")
                                    .setBody("def")
                            "bytes=6-${chunk + 5}" -> {
                                rangesStarted.countDown()
                                MockResponse()
                                    .setResponseCode(206)
                                    .addHeader("ETag", "\"same\"")
                                    .addHeader("Content-Range", "bytes 6-${chunk + 5}/$total")
                                    .setBody(Buffer().write(ByteArray(chunk)))
                                    .throttleBody(64 * 1024, 1, TimeUnit.SECONDS)
                            }
                            "bytes=${chunk + 6}-${total - 1}" -> {
                                rangesStarted.countDown()
                                MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
                            }
                            else -> MockResponse().setResponseCode(400)
                        }
                }
            server.start()
            val file = File.createTempFile("kin", ".partial")
            val client = TransferClient(OkHttpClient(), allowHttp = true)
            try {
                file.writeText("abc")
                val url = server.url("/file.iso").toString()
                val transfer =
                    resume.submit {
                        assertThrows(InterruptedException::class.java) {
                            client.fetch(url, file, validator = "$url\n\"same\"") { bytes, _ ->
                                if (bytes > 6 && rangesStarted.count == 0L) client.cancel()
                            }
                        }
                    }
                assertTrue(rangesStarted.await(5, TimeUnit.SECONDS))
                transfer.get(5, TimeUnit.SECONDS)
                assertTrue(
                    "The partial range should survive pause",
                    file.length() in 7 until (6L + chunk),
                )
                assertEquals("abcdef", file.inputStream().use { it.readNBytes(6).decodeToString() })
                assertFalse(File(file.parentFile, "${file.name}.ranges").exists())
            } finally {
                client.cancel()
                resume.shutdownNow()
                file.delete()
            }
        }
    }

    @Test
    fun parallelSlotIsReusedWhileAnEarlierRangeIsStillWaiting() {
        val chunk = 8 * 1024 * 1024
        val total = 6 * chunk + 9
        val seventhStarted = CountDownLatch(1)
        val blockedRanges =
            (0 until 6)
                .filter { it != 1 }
                .map { index -> "bytes=${index * chunk + 6}-${(index + 1) * chunk + 5}" }
                .toSet()
        val transferWorker = Executors.newSingleThreadExecutor()
        MockWebServer().use { server ->
            server.dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        val response =
                            MockResponse().setResponseCode(206).addHeader("ETag", "\"same\"")
                        return when (request.getHeader("Range")) {
                            "bytes=3-${chunk + 2}" ->
                                response
                                    .addHeader("Content-Range", "bytes 3-5/$total")
                                    .setBody("def")
                            in blockedRanges ->
                                MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
                            "bytes=${chunk + 6}-${2 * chunk + 5}" ->
                                response
                                    .addHeader(
                                        "Content-Range",
                                        "bytes ${chunk + 6}-${2 * chunk + 5}/$total",
                                    )
                                    .setBody(Buffer().write(ByteArray(chunk)))
                            "bytes=${6 * chunk + 6}-${total - 1}" -> {
                                seventhStarted.countDown()
                                MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
                            }
                            else -> MockResponse().setResponseCode(400)
                        }
                    }
                }
            server.start()
            val file = File.createTempFile("kin", ".partial")
            val client = TransferClient(OkHttpClient(), allowHttp = true)
            try {
                file.writeText("abc")
                val url = server.url("/file.iso").toString()
                val transfer =
                    transferWorker.submit {
                        assertThrows(InterruptedException::class.java) {
                            client.fetch(url, file, validator = "$url\n\"same\"")
                        }
                    }
                assertTrue(
                    "A finished connection must be reused before the earliest range finishes",
                    seventhStarted.await(5, TimeUnit.SECONDS),
                )
                client.cancel()
                transfer.get(5, TimeUnit.SECONDS)
                assertEquals("abcdef", file.readText())
            } finally {
                client.cancel()
                transferWorker.shutdownNow()
                file.delete()
            }
        }
    }

    @Test
    fun droppedConnectionRetriesFromTheBytesAlreadyWritten() {
        val contents = "a".repeat(256 * 1024)
        MockWebServer().use { server ->
            server.dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        val start =
                            request
                                .getHeader("Range")
                                ?.substringAfter("bytes=")
                                ?.substringBefore("-")
                                ?.toInt()
                        val response = MockResponse().addHeader("ETag", "\"same\"")
                        return if (start == null) {
                            response
                                .setBody(contents)
                                .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
                        } else {
                            response
                                .setResponseCode(206)
                                .addHeader(
                                    "Content-Range",
                                    "bytes $start-${contents.lastIndex}/${contents.length}",
                                )
                                .setBody(contents.substring(start))
                        }
                    }
                }
            server.start()
            val file = File.createTempFile("kin", ".partial")
            try {
                val url = server.url("/file.iso").toString()
                assertEquals(
                    Fetch.Saved("file.iso"),
                    TransferClient(OkHttpClient(), allowHttp = true).fetch(url, file),
                )
                assertEquals(contents, file.readText())
                assertEquals(2, server.requestCount)
            } finally {
                file.delete()
            }
        }
    }

    @Test
    fun canceledTransferKeepsPrefixForAResumedDownload() {
        val contents = "a".repeat(256 * 1024)
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse()
                    .addHeader("ETag", "\"same\"")
                    .addHeader("Content-Disposition", "attachment; filename=d.iso")
                    .setBody(contents)
            )
            server.start()
            val url = server.url("/file").toString()
            val file = File.createTempFile("kin", ".partial")
            try {
                val client = TransferClient(OkHttpClient(), allowHttp = true)
                var validator = ""
                assertThrows(InterruptedException::class.java) {
                    client.fetch(url, file, onHeaders = { tag, _ -> validator = tag }) { bytes, _ ->
                        if (bytes > 0) client.cancel()
                    }
                }
                val offset = file.length().toInt()
                assertTrue(offset in 1 until contents.length)
                server.enqueue(
                    MockResponse()
                        .setResponseCode(206)
                        .addHeader("ETag", "\"same\"")
                        .addHeader(
                            "Content-Range",
                            "bytes $offset-${contents.lastIndex}/${contents.length}",
                        )
                        .setBody(contents.substring(offset))
                )
                val resumed =
                    TransferClient(OkHttpClient(), allowHttp = true)
                        .fetch(url, file, validator, suggestedName = "d.iso")
                assertEquals(Fetch.Saved("d.iso"), resumed)
                assertEquals(contents, file.readText())
                server.takeRequest()
                assertTrue(server.takeRequest().getHeader("Range")!!.startsWith("bytes=$offset-"))
            } finally {
                file.delete()
            }
        }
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
                assertEquals("bytes=3-8388610", server.takeRequest().getHeader("Range"))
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
            assertTrue(c.fetch(u, f, validator = u + "\n\"old\"") is Fetch.Saved)
            assertEquals("new", f.readText())
        }
}
