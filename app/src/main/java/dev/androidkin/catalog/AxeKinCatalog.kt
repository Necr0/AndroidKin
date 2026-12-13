package dev.androidkin.catalog

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup

data class Console(val slug: String, val name: String)

data class Game(
    val title: String,
    val url: String,
    val cover: String?,
    val consoles: List<Console>,
    val size: String? = null,
)

data class CatalogPage(val games: List<Game>, val consoles: List<Console>, val hasNext: Boolean)

data class Mirror(val url: String) {
    val host
        get() = url.toHttpUrl().host.removePrefix("www.")

    val viking
        get() = host in setOf("vikingfile.com", "vik1ngfile.site", "vik1ngf1le.online")

    val hostB
        get() = host == "hostb.org"

    val sourceName
        get() =
            when {
                viking -> "VikingFile"
                hostB -> "HostB"
                else -> host
            }

    fun matchesSource(source: String): Boolean = source == sourceName || (hostB && source == host)

    val downloadUrl: String
        get() {
            if (!hostB) return url
            val page = url.toHttpUrl()
            val slug = page.encodedPath.trim('/')
            // HostB serves a landing page at /<slug> and an attachment at /<slug>/download.
            if (!page.isHttps || !hostBSlug.matches(slug)) return url
            return page.newBuilder().encodedPath("/$slug/download").build().toString()
        }

    private companion object {
        val hostBSlug = Regex("[A-Z0-9][A-Za-z0-9_-]*")
    }
}

data class Part(val label: String, val mirrors: List<Mirror>)

enum class DownloadKind(val id: String, val label: String) {
    BASE("base", "Base game"),
    UPDATE("update", "Update"),
    DLC("dlc", "DLC"),
}

data class Release(
    val label: String,
    val parts: List<Part>,
    val preferredSource: String = "",
    val kind: DownloadKind = DownloadKind.BASE,
) {
    val sources: List<String>
        get() =
            parts
                .flatMap { it.mirrors }
                .map { it.sourceName }
                .distinct()
                .sortedWith(compareBy({ it != "VikingFile" }, { it }))

    val queueLabel: String
        get() =
            if (kind == DownloadKind.BASE || label == kind.label) label else "${kind.label} · $label"

    internal fun queueKey(gameUrl: String, console: String): String {
        val key = "${AxeKinCatalog.queueIdentity(gameUrl)}|$console|$label"
        return if (kind == DownloadKind.BASE) key else "${kind.id}|$key"
    }

    fun encode(): String =
        JSONArray(
                parts.map { p ->
                    JSONObject()
                        .put("label", p.label)
                        .put("urls", JSONArray(p.mirrors.map { it.url }))
                        .apply {
                            if (kind != DownloadKind.BASE) put("kind", kind.id)
                            if (preferredSource.isNotBlank())
                                put("preferredSource", preferredSource)
                        }
                }
            )
            .toString()

    companion object {
        fun decode(label: String, json: String): Release {
            val parts = JSONArray(json).objects()
            val first = parts.firstOrNull()
            return Release(
                label,
                parts.map { obj ->
                    val urls = obj.getJSONArray("urls")
                    Part(
                        obj.getString("label"),
                        (0 until urls.length()).map { Mirror(urls.getString(it)) },
                    )
                },
                first?.optString("preferredSource").orEmpty(),
                DownloadKind.entries.firstOrNull { it.id == first?.optString("kind") }
                    ?: DownloadKind.BASE,
            )
        }
    }
}

data class GameDetails(
    val game: Game,
    val description: String,
    val releases: List<Release>,
    val screenshots: List<String> = emptyList(),
)

internal fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

private fun JSONObject.string(key: String) = if (isNull(key)) "" else optString(key).trim()

internal class CatalogVerificationRequired :
    IOException("AxeKin needs browser verification. Open the catalog session to continue.")

class AxeKinCatalog(private val http: OkHttpClient, val base: String = SITE_URL) {
    fun listingUrl(query: String, console: String?, page: Int) =
        base
            .toHttpUrl()
            .newBuilder()
            .addPathSegment("games")
            .addQueryParameter("page", page.toString())
            .apply {
                if (query.isNotBlank()) addQueryParameter("search", query.trim())
                if (console != null) addQueryParameter("platform", console)
            }
            .build()
            .toString()

    suspend fun load(url: String): String =
        withContext(Dispatchers.IO) {
            http
                .newCall(Request.Builder().url(url).header("Accept", "text/html").build())
                .execute()
                .use {
                    val html = it.body?.string().orEmpty()
                    if (
                        html.contains("anubis_challenge") &&
                            Jsoup.parse(html).selectFirst("script#anubis_challenge") != null
                    ) {
                        throw CatalogVerificationRequired()
                    }
                    check(it.isSuccessful) { "AxeKin returned HTTP ${it.code}." }
                    check(html.isNotBlank()) { "AxeKin returned an empty page." }
                    html
                }
        }

    companion object {
        private const val SITE_HOST = "www.axekin.com"
        private const val OLD_SITE_HOST = "upload.axekin.com"
        internal const val SITE_URL = "https://$SITE_HOST"
        private const val OLD_SITE_URL = "https://$OLD_SITE_HOST"

        // Existing queue rows use the original catalog URL as part of their stored identity.
        internal fun queueIdentity(url: String): String =
            if (url.startsWith("$SITE_URL/games/")) OLD_SITE_URL + url.removePrefix(SITE_URL)
            else url

        private fun props(html: String): JSONObject {
            val payload = Jsoup.parse(html).selectFirst("script[data-page=app]")?.data()
            require(!payload.isNullOrBlank()) { "AxeKin’s catalog data could not be read." }
            return JSONObject(payload).getJSONObject("props")
        }

        private fun consoles(array: JSONArray) =
            array.objects().map { Console(it.getString("slug"), it.getString("name")) }

        private fun artworkUrl(path: String, assets: HttpUrl): String? {
            val image =
                path
                    .trim()
                    .takeIf(String::isNotEmpty)
                    ?.let { assets.resolve(it) }
                    ?.takeIf { it.isHttps } ?: return null
            // AxeKin's payload still advertises this old host for its /uploads/ images.
            return if (
                image.host == OLD_SITE_HOST &&
                    image.port == 443 &&
                    image.encodedPath.startsWith("/uploads/")
            ) {
                image.newBuilder().host(SITE_HOST).build().toString()
            } else image.toString()
        }

        private fun game(obj: JSONObject, base: String, assets: HttpUrl): Game {
            val id = obj.string("titleId").ifBlank { obj.getString("slug") }
            val url =
                base
                    .toHttpUrl()
                    .newBuilder()
                    .encodedPath("/games/")
                    .query(null)
                    .addPathSegment(id)
                    .build()
                    .toString()
            val cover = artworkUrl(obj.string("coverImage"), assets)
            return Game(
                obj.getString("title"),
                url,
                cover,
                consoles(obj.getJSONArray("platforms")),
                obj.string("fileSize").takeIf(String::isNotBlank),
            )
        }

        fun parsePage(html: String, url: String): CatalogPage {
            val p = props(html)
            val listing = p.getJSONObject("games")
            val meta = listing.getJSONObject("meta")
            val assets = p.string("uploadBaseUrl").toHttpUrlOrNull() ?: url.toHttpUrl()
            return CatalogPage(
                listing.getJSONArray("data").objects().map { game(it, url, assets) },
                consoles(p.getJSONArray("platforms")),
                meta.getInt("currentPage") < meta.getInt("lastPage"),
            )
        }

        fun parseDetail(html: String, url: String): GameDetails {
            val p = props(html)
            val obj = p.getJSONObject("game")
            val releases = parseReleases(obj.getJSONArray("downloadLinks"))
            val assets = p.string("uploadBaseUrl").toHttpUrlOrNull() ?: url.toHttpUrl()
            val shots =
                obj.optJSONArray("screenshots") ?: p.optJSONArray("screenshots") ?: JSONArray()
            val screenshots =
                (0 until shots.length())
                    .sortedBy { index ->
                        shots.optJSONObject(index)?.optInt("sortOrder", index) ?: index
                    }
                    .mapNotNull { index ->
                        val path =
                            when (val shot = shots.opt(index)) {
                                is String -> shot
                                is JSONObject ->
                                    shot
                                        .string("url")
                                        .ifBlank { shot.string("imageUrl") }
                                        .ifBlank { shot.string("path") }
                                else -> ""
                            }
                        artworkUrl(path, assets)
                    }
                    .distinct()
            return GameDetails(
                game(obj, url, assets),
                Jsoup.parse(obj.string("description")).text(),
                releases,
                screenshots,
            )
        }

        private fun parseReleases(links: JSONArray): List<Release> {
            val groups =
                linkedMapOf<Pair<DownloadKind, String>, LinkedHashMap<String, MutableList<Mirror>>>()
            val numbered =
                Regex(
                    """^(.*?)\s*[\[( -]*part\s+(\d+)\s*(?:of|/)\s*(\d+)[\])]?$""",
                    RegexOption.IGNORE_CASE,
                )
            val expectedParts = mutableMapOf<Pair<DownloadKind, String>, Int>()
            for (link in links.objects()) {
                val type = link.string("type")
                require(type.isNotBlank()) { "AxeKin returned an unrecognized download entry." }
                val kind = DownloadKind.entries.firstOrNull { it.id == type } ?: continue
                val target = link.string("url").toHttpUrlOrNull()?.takeIf { it.isHttps }
                if (target == null) {
                    check(kind != DownloadKind.BASE) { "AxeKin returned an unreadable base-game link." }
                    continue
                }
                val name = link.string("name").ifBlank { kind.label }
                val match = numbered.matchEntire(name)
                val label = match?.groupValues?.get(1)?.trim()?.ifBlank { kind.label } ?: name
                val key = kind to label
                val part = match?.groupValues?.get(2) ?: ""
                if (match != null) expectedParts[key] = match.groupValues[3].toInt()
                val mirrors =
                    groups.getOrPut(key) { linkedMapOf() }.getOrPut(part) { mutableListOf() }
                mirrors.add(Mirror(target.toString()))
            }
            return groups.flatMap { (key, parts) ->
                val (kind, label) = key
                val expected = expectedParts[key]
                val ambiguous =
                    expected == null && Regex("""(?i)\bpart\s*\d+""").containsMatchIn(label)
                val order = parts.entries.sortedBy { it.key.toIntOrNull() ?: 0 }
                if (
                    expected != null &&
                        (order.size != expected ||
                            order.withIndex().any { (index, entry) ->
                                entry.key.toIntOrNull() != index + 1
                            })
                ) {
                    order.map {
                        Release(
                            "$label · part ${it.key} (incomplete set)",
                            listOf(Part(it.key, it.value.distinct())),
                            kind = kind,
                        )
                    }
                } else
                    listOf(
                        Release(
                            if (ambiguous) "$label (incomplete set)" else label,
                            order.map { Part(it.key, it.value.distinct()) },
                            kind = kind,
                        )
                    )
            }
        }
    }
}
