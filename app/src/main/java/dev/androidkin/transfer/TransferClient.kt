package dev.androidkin.transfer

import java.io.File
import java.io.IOException
import java.net.URLDecoder
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

sealed interface Fetch {
    data class Saved(val name: String) : Fetch

    data class Browser(val url: String) : Fetch

    data object Gone : Fetch
}

class TransferClient(http: OkHttpClient, private val allowHttp: Boolean = false) {
    private val client = http.newBuilder().followRedirects(false).followSslRedirects(false).build()

    fun fetch(
        url: String,
        file: File,
        validator: String = "",
        userAgent: String = "",
        cookie: (String) -> String? = { null },
        referer: String = "",
        suggestedName: String = "",
        onHeaders: (String, String) -> Unit = { _, _ -> },
        progress: (Long, Long) -> Unit = { _, _ -> },
    ): Fetch {
        var current = url.toHttpUrl()
        val savedUrl = validator.substringBefore('\n', "")
        val savedTag = validator.substringAfter('\n', "")
        var resume = file.length().takeIf { savedTag.isNotBlank() } ?: 0L
        repeat(15) {
            require(current.isHttps || allowHttp) { "Unsupported redirect protocol." }
            val request = Request.Builder().url(current).header("Accept-Encoding", "identity")
            cookie(current.toString())
                ?.takeIf { it.isNotBlank() }
                ?.let { request.header("Cookie", it) }
            if (userAgent.isNotBlank()) request.header("User-Agent", userAgent)
            val ref = runCatching { referer.toHttpUrl() }.getOrNull()
            if (ref != null && sameOrigin(ref, current)) request.header("Referer", referer)
            val wantsRange = resume > 0 && current.toString() == savedUrl
            if (wantsRange) request.header("Range", "bytes=$resume-").header("If-Range", savedTag)
            client.newCall(request.build()).execute().use { r ->
                if (r.code in listOf(301, 302, 303, 307, 308)) {
                    current =
                        r.header("Location")?.let { current.resolve(it) }
                            ?: error("Invalid host redirect.")
                    return@repeat
                }
                if (r.code == 404 || r.code == 410) return Fetch.Gone
                if (r.code == 403 || r.code == 401) return Fetch.Browser(current.toString())
                if (r.code == 416 && resume > 0) {
                    resume = 0
                    return@repeat
                }
                if (!r.isSuccessful) throw IOException("Host returned HTTP ${r.code}.")
                val body = r.body ?: error("Host sent an empty response.")
                val tag = r.header("ETag").orEmpty().takeUnless { it.startsWith("W/") }.orEmpty()
                val range =
                    Regex("""bytes (\d+)-(\d+)/(\d+)""")
                        .matchEntire(r.header("Content-Range").orEmpty())
                if (
                    r.code == 206 &&
                        (!wantsRange ||
                            range?.groupValues?.get(1)?.toLongOrNull() != resume ||
                            tag != savedTag)
                ) {
                    check(resume > 0) { "Host returned an unexpected partial file." }
                    resume = 0
                    return@repeat
                }
                val mime = r.header("Content-Type").orEmpty().substringBefore(';').lowercase()
                val probe = r.peekBody(1024).string().trimStart('\uFEFF', ' ', '\r', '\n', '\t')
                val disposition = r.header("Content-Disposition")
                val name = filename(disposition, suggestedName, current.pathSegments.last())
                val pageType =
                    mime.startsWith("text/") ||
                        mime.startsWith("image/") ||
                        "json" in mime ||
                        "xml" in mime
                val pageBody =
                    probe.startsWith("<") || probe.startsWith("{") || probe.startsWith("[")
                val plausibleName = name.substringAfterLast('.', "").lowercase() in fileExtensions
                val hasAttachment = disposition?.startsWith("attachment", ignoreCase = true) == true
                if (pageType || (r.code != 206 && pageBody) || (!hasAttachment && !plausibleName))
                    return Fetch.Browser(current.toString())
                val offset = if (r.code == 206) resume else 0
                val size = body.contentLength()
                val total = if (r.code == 206) range!!.groupValues[3].toLong() else size
                java.io.FileOutputStream(file, offset > 0).use { output ->
                    onHeaders(if (tag.isEmpty()) "" else current.toString() + "\n" + tag, name)
                    var count = offset
                    progress(count, total)
                    val input = body.byteStream()
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        count += n
                        progress(count, total)
                    }
                    check(count > 0 && (total < 0 || count == total)) {
                        "Incomplete transfer. Retry to continue."
                    }
                    output.fd.sync()
                }
                return Fetch.Saved(name)
            }
        }
        throw IOException("The host redirected too many times.")
    }

    private fun sameOrigin(a: HttpUrl, b: HttpUrl) =
        a.scheme == b.scheme && a.host == b.host && a.port == b.port

    companion object {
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
