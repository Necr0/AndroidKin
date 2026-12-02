package dev.androidkin.transfer

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.logging.Logger
import javax.net.ssl.SSLException
import kotlin.system.measureNanoTime
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

sealed interface Fetch {
    data class Saved(val name: String) : Fetch

    data class Browser(val url: String) : Fetch

    data object Gone : Fetch
}

class TransferClient(http: OkHttpClient, private val allowHttp: Boolean = false) {
    private val client = http.newBuilder().followRedirects(false).followSslRedirects(false).build()

    private val canceled = AtomicBoolean()
    private val activeCalls = ConcurrentHashMap.newKeySet<Call>()

    fun cancel() {
        canceled.set(true)
        activeCalls.forEach(Call::cancel)
    }

    fun fetch(
        url: String,
        file: File,
        validator: String = "",
        userAgent: String = "",
        cookie: (String) -> String? = { null },
        referer: String = "",
        suggestedName: String = "",
        expectedTotal: Long = -1,
        refreshFrom: String = "",
        onHeaders: (String, String) -> Unit = { _, _ -> },
        progress: (Long, Long) -> Unit = { _, _ -> },
    ): Fetch {
        var current = url.toHttpUrl()
        val renewal = refreshFrom.toHttpUrlOrNull()?.takeIf { it.isHttps }
        var savedUrl = validator.substringBefore('\n', "").toHttpUrlOrNull()
        var savedTag = validator.substringAfter('\n', "")
        var offset = file.length().takeIf { savedUrl != null && savedTag.isNotBlank() } ?: 0L
        var knownTotal = if (offset > 0) expectedTotal else -1L
        var lastRenewalOffset = -1L
        var name = suggestedName
        var split = true
        var parallel = true
        var redirects = 0
        var retries = 0
        val buffer = ByteArray(128 * 1024)
        val staging = File(file.absoluteFile.parentFile, "${file.name}.ranges")
        staging.deleteRecursively()
        while (true) {
            checkCanceled()
            require(current.isHttps || allowHttp) { "Unsupported redirect protocol." }
            val request = Request.Builder().url(current).header("Accept-Encoding", "identity")
            cookie(current.toString())
                ?.takeIf { it.isNotBlank() }
                ?.let { request.header("Cookie", it) }
            if (userAgent.isNotBlank()) request.header("User-Agent", userAgent)
            val ref = runCatching { referer.toHttpUrl() }.getOrNull()
            if (ref != null && sameOrigin(ref, current)) request.header("Referer", referer)
            val wantsRange =
                offset > 0 &&
                    savedUrl?.let {
                        current == it || (isStrongTag(savedTag) && sameSignedObject(it, current))
                    } == true
            val availableEnd = if (knownTotal > offset) knownTotal - 1 else Long.MAX_VALUE
            val lastByte = offset + minOf(CHUNK_BYTES - 1, availableEnd - offset)
            if (wantsRange) {
                setRange(request, current, offset, lastByte, savedTag)
            }
            val outgoing = request.build()
            val call = client.newCall(outgoing)
            track(call)
            var startParallel = false
            try {
                val response = readFromHost { call.execute() }
                response.use {
                    if (response.code in listOf(301, 302, 303, 307, 308)) {
                        if (++redirects >= 15)
                            throw IOException("The host redirected too many times.")
                        if (wantsRange) split = false
                        current =
                            response.header("Location")?.let { current.resolve(it) }
                                ?: error("Invalid host redirect.")
                        return@use
                    }
                    when (response.code) {
                        401,
                        403,
                        404,
                        410 -> {
                            if (
                                renewal != null &&
                                    current != renewal &&
                                    isSignedObject(current) &&
                                    offset > lastRenewalOffset
                            ) {
                                lastRenewalOffset = offset
                                current = renewal
                                redirects = 0
                                return@use
                            }
                            if (response.code == 404 || response.code == 410) return Fetch.Gone
                            return Fetch.Browser(current.toString())
                        }
                    }
                    val partial = response.code == 206
                    val range =
                        if (partial) contentRange(response.header("Content-Range")) else null
                    val tag = responseValidator(response, savedTag.takeIf { wantsRange && partial })
                    if (partial && !wantsRange)
                        throw IOException("Host returned an unexpected partial file.")
                    if (
                        wantsRange &&
                            (response.code == 412 ||
                                response.code == 416 ||
                                (partial &&
                                    (range == null ||
                                        range.first != offset ||
                                        range.last > lastByte ||
                                        tag != savedTag ||
                                        (knownTotal > 0 && knownTotal != range.total))))
                    ) {
                        offset = 0
                        knownTotal = -1
                        split = false
                        return@use
                    }
                    if (!response.isSuccessful)
                        throw IOException("Host returned HTTP ${response.code}.")
                    val body = response.body ?: error("Host sent an empty response.")
                    val size = body.contentLength()
                    if (!hasIdentityEncoding(response)) {
                        throw IOException("Host returned an unsupported content encoding.")
                    }
                    val disposition = response.header("Content-Disposition")
                    name = filename(disposition, name, current.pathSegments.last())
                    if (isHostPage(response, disposition, name, partial)) {
                        return Fetch.Browser(current.toString())
                    }
                    if (!partial) offset = 0
                    val total = range?.total ?: size
                    val slice =
                        !partial &&
                            !wantsRange &&
                            split &&
                            tag.isNotEmpty() &&
                            size > CHUNK_BYTES &&
                            response.header("Accept-Ranges")?.equals("bytes", ignoreCase = true) ==
                                true
                    // Keep a small prefix from the original stream before starting parallel
                    // requests.
                    val end =
                        when {
                            range != null -> range.last + 1
                            slice && parallel && size - CHUNK_BYTES > PARALLEL_START_BYTES ->
                                PARALLEL_START_BYTES
                            slice -> CHUNK_BYTES
                            else -> size
                        }
                    if (range != null && size >= 0 && size != end - offset) {
                        offset = 0
                        knownTotal = -1
                        split = false
                        return@use
                    }
                    FileOutputStream(file, partial).use { output ->
                        savedUrl = current
                        savedTag = tag
                        knownTotal = total
                        onHeaders(if (tag.isEmpty()) "" else "$savedUrl\n$tag", name)
                        progress(offset, total)
                        val input = body.byteStream()
                        while (end < 0 || offset < end) {
                            checkCanceled()
                            val limit =
                                if (end < 0) buffer.size
                                else minOf(buffer.size.toLong(), end - offset).toInt()
                            val count = readFromHost { input.read(buffer, 0, limit) }
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            offset += count
                            progress(offset, total)
                        }
                        if (offset == 0L || (end >= 0 && offset != end)) {
                            throw ReadFailure(
                                IOException("Incomplete transfer. Retry to continue.")
                            )
                        }
                        if (partial && size < 0 && readFromHost { input.read() } != -1) {
                            output.channel.truncate(range!!.first)
                            throw IOException("Host sent more bytes than its range declared.")
                        }
                        output.fd.sync()
                    }
                    if (total < 0 || offset == total) return Fetch.Saved(name)
                    retries = 0
                    startParallel =
                        parallel && split && (slice || partial) && total - offset > CHUNK_BYTES
                }
            } catch (failure: ReadFailure) {
                checkCanceled()
                if (offset == 0L || savedTag.isEmpty() || ++retries > 2) throw failure.cause!!
            } finally {
                activeCalls.remove(call)
            }
            if (startParallel) {
                offset =
                    downloadParallel(
                        outgoing,
                        file,
                        staging,
                        offset,
                        knownTotal,
                        savedTag,
                        progress,
                    )
                checkCanceled()
                if (offset == knownTotal) return Fetch.Saved(name)
                // Retry from the last committed byte using the existing single-stream path.
                parallel = false
            }
        }
    }

    private class PendingRange(val bounds: ContentRange, val staged: File, val request: Request) {
        var complete = false
        @Volatile var call: Call? = null
        // Read after the workers have stopped, when pausing may keep an incomplete range.
        @Volatile var reusable = false
    }

    private enum class RangeResult {
        COMPLETE,
        RETRY,
        FALLBACK,
    }

    private fun downloadParallel(
        request: Request,
        file: File,
        staging: File,
        start: Long,
        total: Long,
        validator: String,
        progress: (Long, Long) -> Unit,
    ): Long {
        if (!staging.mkdir()) return start
        val workers = Executors.newFixedThreadPool(PARALLEL_RANGES)
        val completed = ExecutorCompletionService<PendingRange?>(workers)
        val pending = ArrayDeque<PendingRange>()
        val stopped = AtomicBoolean()
        var offset = start
        var next = start
        var inFlight = 0
        var interrupted = false
        var syncedOffset = start
        var appendNanos = 0L
        var syncNanos = 0L
        fun append(range: PendingRange) {
            appendNanos += measureNanoTime { appendRange(file, range) }
        }
        fun syncIfNeeded() {
            val length = file.length()
            if (length > syncedOffset) {
                syncNanos += measureNanoTime { FileOutputStream(file, true).use { it.fd.sync() } }
                syncedOffset = length
            }
        }
        try {
            while (offset < total) {
                checkCanceled()
                while (
                    inFlight < PARALLEL_RANGES && pending.size < BUFFERED_RANGES && next < total
                ) {
                    val end = next + minOf(CHUNK_BYTES, total - next)
                    val bounds = ContentRange(next, end - 1, total)
                    val rangeRequest = request.newBuilder()
                    setRange(rangeRequest, request.url, bounds.first, bounds.last, validator)
                    val range =
                        PendingRange(bounds, File(staging, next.toString()), rangeRequest.build())
                    pending.addLast(range)
                    completed.submit { downloadRange(range, validator, stopped) }
                    inFlight++
                    next = end
                }

                val ready = pending.firstOrNull()
                if (ready?.complete == true) {
                    // Out-of-order bytes stay separate so the main file is always a resumable
                    // prefix.
                    append(ready)
                    pending.removeFirst()
                    offset = ready.bounds.last + 1
                    if (offset - syncedOffset >= SYNC_INTERVAL_BYTES) syncIfNeeded()
                } else {
                    val finished = completed.poll(250, TimeUnit.MILLISECONDS)
                    checkCanceled()
                    if (finished != null) {
                        val range = finished.get() ?: break
                        inFlight--
                        range.complete = true
                    }
                }
                progress(offset + pending.sumOf { it.staged.length() }, total)
            }
            return offset
        } catch (e: InterruptedException) {
            interrupted = true
            throw e
        } finally {
            stopped.set(true)
            pending.forEach { it.call?.cancel() }
            workers.shutdown()
            try {
                var cleanupInterruption: InterruptedException? = null
                while (!workers.isTerminated) {
                    try {
                        workers.awaitTermination(1, TimeUnit.SECONDS)
                    } catch (e: InterruptedException) {
                        cleanupInterruption = e
                    }
                }
                if (interrupted || cleanupInterruption != null || canceled.get()) {
                    // Keep the received prefix up to the first gap, even in an unfinished chunk.
                    try {
                        for (range in pending) {
                            if (
                                !range.reusable ||
                                    range.bounds.first != file.length() ||
                                    range.staged.length() == 0L
                            )
                                break
                            append(range)
                        }
                    } catch (_: IOException) {
                        // The file still contains the bytes that were successfully appended.
                    }
                    try {
                        syncIfNeeded()
                    } catch (_: IOException) {
                        // Pause can still resume from the available prefix.
                    }
                } else {
                    syncIfNeeded()
                }
                cleanupInterruption?.let { throw it }
            } finally {
                staging.deleteRecursively()
                transferLog.info(
                    "parallel workers=$PARALLEL_RANGES chunkBytes=$CHUNK_BYTES " +
                        "appendMs=${TimeUnit.NANOSECONDS.toMillis(appendNanos)} " +
                        "syncMs=${TimeUnit.NANOSECONDS.toMillis(syncNanos)}"
                )
            }
        }
    }

    private fun appendRange(file: File, range: PendingRange) {
        FileOutputStream(file, true).use { output ->
            range.staged.inputStream().use { it.copyTo(output, 128 * 1024) }
        }
        range.staged.delete()
    }

    private fun downloadRange(
        range: PendingRange,
        validator: String,
        stopped: AtomicBoolean,
    ): PendingRange? {
        repeat(RANGE_ATTEMPTS) {
            val call = client.newCall(range.request)
            range.call = call
            // Publish the call before checking the batch flag so cleanup can cancel a retry.
            if (stopped.get() || canceled.get()) return null
            when (stageRange(range, validator, call)) {
                RangeResult.COMPLETE -> return range
                RangeResult.RETRY -> Unit
                RangeResult.FALLBACK -> return null
            }
        }
        return null
    }

    private fun stageRange(range: PendingRange, validator: String, call: Call): RangeResult {
        track(call)
        try {
            val response = readFromHost { call.execute() }
            response.use {
                val bounds = range.bounds
                if (
                    response.code != 206 ||
                        contentRange(response.header("Content-Range")) != bounds ||
                        responseValidator(response, validator) != validator ||
                        !hasIdentityEncoding(response) ||
                        isHostPage(response, null, "", partial = true)
                )
                    return RangeResult.FALLBACK
                val body = response.body ?: return RangeResult.FALLBACK
                val length = bounds.last - bounds.first + 1
                val advertised = body.contentLength()
                if (advertised >= 0 && advertised != length) return RangeResult.FALLBACK
                val buffer = ByteArray(128 * 1024)
                var remaining = length
                val input = body.byteStream()
                range.staged.outputStream().use { output ->
                    range.reusable = advertised == length
                    while (remaining > 0) {
                        if (call.isCanceled()) return RangeResult.FALLBACK
                        val count = readFromHost {
                            input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                        }
                        if (count < 0) return RangeResult.RETRY
                        output.write(buffer, 0, count)
                        remaining -= count
                    }
                    val complete = readFromHost { input.read() } == -1
                    range.reusable = complete
                    return if (complete) RangeResult.COMPLETE else RangeResult.FALLBACK
                }
            }
        } catch (failure: ReadFailure) {
            return if (call.isCanceled() || failure.cause is SSLException) RangeResult.FALLBACK
            else RangeResult.RETRY
        } catch (_: IOException) {
            return RangeResult.FALLBACK
        } finally {
            activeCalls.remove(call)
            range.call = null
        }
    }

    private fun track(call: Call) {
        activeCalls.add(call)
        if (canceled.get()) call.cancel()
    }

    private fun checkCanceled() {
        if (canceled.get()) throw InterruptedException()
    }

    private fun hasIdentityEncoding(response: Response) =
        response.header("Content-Encoding", "identity")?.equals("identity", true) == true

    private class ReadFailure(cause: IOException) : IOException(cause.message, cause)

    private inline fun <T> readFromHost(read: () -> T): T =
        try {
            read()
        } catch (e: IOException) {
            throw ReadFailure(e)
        }

    private data class ContentRange(val first: Long, val last: Long, val total: Long)

    private fun contentRange(value: String?): ContentRange? {
        val fields = contentRangePattern.matchEntire(value.orEmpty())?.groupValues ?: return null
        val first = fields[1].toLongOrNull() ?: return null
        val last = fields[2].toLongOrNull() ?: return null
        val total = fields[3].toLongOrNull() ?: return null
        return ContentRange(first, last, total).takeIf { first <= last && last < total }
    }

    private fun sameOrigin(a: HttpUrl, b: HttpUrl) =
        a.scheme == b.scheme && a.host == b.host && a.port == b.port

    private fun isSignedObject(url: HttpUrl) =
        url.isHttps &&
            ovhStorageHost.matches(url.host) &&
            url.queryParameter("X-Amz-Algorithm") == "AWS4-HMAC-SHA256" &&
            url.queryParameter("X-Amz-Credential")?.endsWith("/s3/aws4_request") == true &&
            !url.queryParameter("X-Amz-Signature").isNullOrEmpty()

    private fun sameSignedObject(previous: HttpUrl, current: HttpUrl): Boolean {
        if (!isSignedObject(previous) || !isSignedObject(current)) return false
        // Keep the bucket, object path and all query parameters that can select a representation.
        fun objectUrl(url: HttpUrl) =
            url.newBuilder()
                .apply {
                    signingParameters.forEach(::removeAllQueryParameters)
                    fragment(null)
                }
                .build()
        return objectUrl(previous) == objectUrl(current)
    }

    private fun setRange(
        request: Request.Builder,
        url: HttpUrl,
        first: Long,
        last: Long,
        validator: String,
    ) {
        val condition =
            if (isSignedObject(url) && isStrongTag(validator)) "If-Match" else "If-Range"
        request.header("Range", "bytes=$first-$last").header(condition, validator)
    }

    private fun isHostPage(
        response: Response,
        disposition: String?,
        name: String,
        partial: Boolean,
    ): Boolean {
        val mime = response.header("Content-Type").orEmpty().substringBefore(';').lowercase()
        if (
            mime.startsWith("text/") || mime.startsWith("image/") || "json" in mime || "xml" in mime
        ) {
            return true
        }
        // A verified range belongs to a file already inspected at byte zero.
        if (partial) return false
        val probe =
            readFromHost { response.peekBody(1024).string() }
                .trimStart('\uFEFF', ' ', '\r', '\n', '\t')
        val looksLikePage = probe.startsWith("<") || probe.startsWith("{") || probe.startsWith("[")
        val hasAttachment = disposition?.startsWith("attachment", ignoreCase = true) == true
        return looksLikePage ||
            (!hasAttachment && name.substringAfterLast('.', "").lowercase() !in fileExtensions)
    }

    private fun responseValidator(response: Response, previous: String?): String {
        val etag = response.header("ETag").orEmpty()
        val strongTag = isStrongTag(etag)
        if (previous?.startsWith('"') == true || (previous == null && strongTag)) {
            return etag.takeIf { strongTag }.orEmpty()
        }
        val modified = response.headers.getDate("Last-Modified") ?: return ""
        val date = response.headers.getDate("Date")
        // A Last-Modified date is strong when it predates the response Date by at least 60 seconds.
        return response
            .header("Last-Modified")
            .orEmpty()
            .takeIf { previous != null || (date != null && date.time - modified.time >= 60_000) }
            .orEmpty()
    }

    private fun isStrongTag(tag: String) =
        tag.length >= 2 && tag.startsWith('"') && tag.endsWith('"')

    companion object {
        private const val CHUNK_BYTES = 8L * 1024 * 1024
        private const val SYNC_INTERVAL_BYTES = 32L * 1024 * 1024
        private const val PARALLEL_START_BYTES = 128L * 1024
        private const val PARALLEL_RANGES = 6
        private const val BUFFERED_RANGES = PARALLEL_RANGES * 2
        private const val RANGE_ATTEMPTS = 3
        private val transferLog = Logger.getLogger("AndroidKinTransfer")
        private val ovhStorageHost =
            Regex("""(?:[a-z0-9.-]+\.)?s3\.[a-z0-9-]+\.io\.cloud\.ovh\.net""")
        private val signingParameters =
            setOf(
                "X-Amz-Algorithm",
                "X-Amz-Credential",
                "X-Amz-Date",
                "X-Amz-Expires",
                "X-Amz-SignedHeaders",
                "X-Amz-Signature",
                "X-Amz-Security-Token",
                "X-Amz-Content-Sha256",
            )
        private val contentRangePattern = Regex("""bytes (\d+)-(\d+)/(\d+)""")
        private val fileExtensions =
            setOf(
                "zip",
                "7z",
                "rar",
                "iso",
                "chd",
                "cue",
                "bin",
                "img",
                "pbp",
                "cso",
                "rvz",
                "gcz",
                "wbfs",
                "wad",
                "wua",
                "wux",
                "wud",
                "nsp",
                "nsz",
                "xci",
                "xcz",
                "pkg",
                "vpk",
                "3ds",
                "cia",
                "nds",
                "gba",
                "gb",
                "gbc",
                "nes",
                "fds",
                "sfc",
                "smc",
                "z64",
                "n64",
                "v64",
                "md",
                "gen",
                "smd",
                "sms",
                "gg",
                "32x",
                "a26",
                "a78",
                "pce",
                "gdi",
                "cdi",
                "nkit",
                "001",
                "002",
            )

        fun filename(disposition: String?, suggested: String, path: String): String {
            val value = disposition.orEmpty()
            val utf =
                Regex("""filename\*\s*=\s*UTF-8''([^;]+)""", RegexOption.IGNORE_CASE)
                    .find(value)
                    ?.groupValues
                    ?.get(1)
            val normal =
                Regex("""filename\s*=\s*(?:"([^"]+)"|([^;]+))""", RegexOption.IGNORE_CASE)
                    .find(value)
            val raw =
                utf?.let {
                    runCatching { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }.getOrNull()
                }
                    ?: normal?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }
                    ?: suggested.ifBlank { path }
            return raw.substringAfterLast('/')
                .substringAfterLast('\\')
                .replace(Regex("""[\p{Cntrl}:*?"<>|]"""), "_")
                .trim()
                .trim('.')
                .take(180)
                .ifBlank { "download.bin" }
        }
    }
}
