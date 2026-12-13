package dev.androidkin

import dev.androidkin.catalog.*
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class CatalogTest {
    private val source = "https://www.axekin.com/games/test"

    private fun page(props: String) =
        """<script type="application/json" data-page="app">{"props":$props}</script>"""

    @Test
    fun usesTheCurrentCatalogAndPreservesLegacyQueueIdentity() {
        val catalog = AxeKinCatalog(OkHttpClient())
        assertEquals(
            "https://www.axekin.com/games?page=2&search=Demo&platform=psp",
            catalog.listingUrl("Demo", "psp", 2),
        )
        val legacy = "https://upload.axekin.com/games/test"
        assertEquals(legacy, AxeKinCatalog.queueIdentity(source))
        assertEquals(legacy, AxeKinCatalog.queueIdentity(legacy))
    }

    @Test
    fun recognizesTheBrowserChallengeInBothSuccessfulAndForbiddenResponses() {
        for (code in listOf(200, 403)) {
            val client =
                OkHttpClient.Builder()
                    .addInterceptor { chain ->
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(code)
                            .message("Test")
                            .body(
                                """<script type="application/json" id="anubis_challenge">{}</script>"""
                                    .toResponseBody()
                            )
                            .build()
                    }
                    .build()
            assertThrows(CatalogVerificationRequired::class.java) {
                runBlocking { AxeKinCatalog(client).load(source) }
            }
        }
    }

    @Test
    fun usesCurrentArtworkHostForLegacyCoverAndScreenshotPaths() {
        val metadata = """"uploadBaseUrl":"https://upload.axekin.com""""
        val game =
            """{"title":"Demo","slug":"demo","platforms":[],
            "coverImage":"/uploads/games/cover.webp", "downloadLinks":[],
            "screenshots":[{"url":"https://upload.axekin.com/uploads/games/shot.webp"},
                           {"url":"https://images.example.com/shot.webp"}]}"""
        val listing =
            AxeKinCatalog.parsePage(
                page(
                    """{$metadata,"platforms":[],"games":{"data":[$game],
                "meta":{"currentPage":1,"lastPage":1}}}"""
                ),
                "https://www.axekin.com/games?page=1",
            )
        val detail = AxeKinCatalog.parseDetail(page("""{$metadata,"game":$game}"""), source)
        val cover = "https://www.axekin.com/uploads/games/cover.webp"
        assertEquals(cover, listing.games.single().cover)
        assertEquals(cover, detail.game.cover)
        assertEquals(
            listOf(
                "https://www.axekin.com/uploads/games/shot.webp",
                "https://images.example.com/shot.webp",
            ),
            detail.screenshots,
        )
    }

    @Test
    fun releaseBoundaries() {
        val html =
            page(
                """{"game":{"title":"Demo","slug":"demo","platforms":[{"name":"PSP","slug":"psp"}],"downloadLinks":[
          {"type":"base","name":"USA","url":"https://vikingfile.com/f/a"},
          {"type":"update","name":"USA","url":"https://example.org/update"},
          {"type":"dlc","name":"USA","url":"https://hostb.org/DLC"},
          {"type":"base","name":"EU","url":"https://example.org/eu"},
          {"type":"dlc","url":"https://hostb.org/PACK"},
          {"type":"update","name":"Insecure","url":"http://example.org/insecure"},
          {"type":"other","name":"USA","url":"https://example.org/other"}]}}"""
            )
        val releases = AxeKinCatalog.parseDetail(html, source).releases
        assertEquals(5, releases.size)
        val base = releases.filter { it.kind == DownloadKind.BASE }
        val updates = releases.filter { it.kind == DownloadKind.UPDATE }
        val dlc = releases.filter { it.kind == DownloadKind.DLC }
        assertEquals(listOf("USA", "EU"), base.map { it.label })
        assertEquals(listOf("USA"), updates.map { it.label })
        assertEquals(listOf("USA", "DLC"), dlc.map { it.label })
        assertEquals(1, releases.first().parts.single().mirrors.size)
        assertTrue(releases.first().parts.single().mirrors.single().viking)
        assertEquals(listOf("HostB"), dlc.first().sources)
        val sameLabel = listOf(base.first(), updates.single(), dlc.first())
        assertEquals(3, sameLabel.map { it.queueKey(source, "psp") }.toSet().size)
        assertEquals(
            "https://upload.axekin.com/games/test|psp|USA",
            base.first().queueKey(source, "psp"),
        )
        assertEquals("Update · USA", updates.single().queueLabel)
        assertEquals("DLC · USA", dlc.first().queueLabel)
        for (release in sameLabel) {
            val selected = release.copy(preferredSource = release.sources.single())
            assertEquals(selected, Release.decode(selected.label, selected.encode()))
        }
        assertEquals(DownloadKind.BASE, Release.decode("USA", """[{"label":"","urls":[]}]""").kind)
    }

    @Test
    fun hostBNamesLandingPagesAndKeepsDirectLinksAndLegacySelections() {
        val page = Mirror("https://hostb.org/2DTP/")
        assertEquals("HostB", page.sourceName)
        assertEquals("https://hostb.org/2DTP/download", page.downloadUrl)
        assertTrue(page.matchesSource("hostb.org"))
        assertTrue(page.matchesSource("HostB"))
        val direct = Mirror("https://www.hostb.org/2DTP/game%20update.zip")
        assertEquals("HostB", direct.sourceName)
        assertEquals(direct.url, direct.downloadUrl)
        val unrelated = Mirror("https://hostb.org.example/2DTP")
        assertEquals("hostb.org.example", unrelated.sourceName)
        assertEquals(unrelated.url, unrelated.downloadUrl)
    }

    private fun withLinks(vararg links: String): GameDetails {
        val linkJson =
            links.joinToString {
                """{"type":"base","name":"$it","url":"https://example.org/file"}"""
            }
        return AxeKinCatalog.parseDetail(
            page(
                """{"game":{"title":"Demo","slug":"demo","platforms":[],"downloadLinks":[$linkJson]}}"""
            ),
            source,
        )
    }

    @Test
    fun completePartsAreOrderedAndIncompletePartsStaySeparate() {
        assertEquals(
            listOf("1", "2"),
            withLinks("US Part 2/2", "US Part 1/2").releases.single().parts.map { it.label },
        )
        assertTrue(withLinks("US Part 2").releases.single().label.endsWith("(incomplete set)"))
        assertTrue(
            withLinks("US Part 1 of 3", "US Part 3 of 3").releases.all {
                it.label.endsWith("(incomplete set)")
            }
        )
    }

    @Test
    fun brokenLinkSchemaIsNotAnEmptyRelease() {
        val data =
            page(
                """{"game":{"downloadLinks":[{"type":"base","href":"https://example.org/file"}]}}"""
            )
        assertThrows(IllegalStateException::class.java) { AxeKinCatalog.parseDetail(data, source) }
    }

    @Test
    fun detailReadsScreenshotsAndReleaseKeepsChosenHostAndFallbacks() {
        val details =
            AxeKinCatalog.parseDetail(
                page(
                    """{"uploadBaseUrl":"https://assets.example.org/", "game":{
                "title":"Demo","slug":"demo","platforms":[],
                "screenshots":[{"url":"/uploads/second.webp","sortOrder":1},
                               {"url":"/uploads/first.webp","sortOrder":0},
                               {"url":"/uploads/second.webp","sortOrder":2},{}],
                "downloadLinks":[{"type":"base","url":"https://example.org/download"},
                                 {"type":"base","url":"https://vikingfile.com/f/default"}]}}"""
                ),
                source,
            )
        assertEquals(
            listOf(
                "https://assets.example.org/uploads/first.webp",
                "https://assets.example.org/uploads/second.webp",
            ),
            details.screenshots,
        )
        val release = details.releases.single()
        assertEquals(listOf("VikingFile", "example.org"), release.sources)
        assertEquals(release, Release.decode(release.label, release.encode()))
        val selected = release.copy(preferredSource = "example.org")
        assertEquals(selected, Release.decode(selected.label, selected.encode()))
    }

    @Test
    fun changedMarkupIsAnError() {
        assertThrows(IllegalArgumentException::class.java) {
            AxeKinCatalog.parsePage("<p>Verification</p>", source)
        }
    }

    @Test
    fun listingReadsTheAdvertisedSizeWhenAvailable() {
        val data =
            page(
                """{"games":{"data":[
                {"title":"Demo","slug":"demo","platforms":[],"fileSize":" 5.5 GB "},
                {"title":"Other","slug":"other","platforms":[],"fileSize":null}
            ],"meta":{"currentPage":1,"lastPage":1}},"platforms":[]}"""
            )
        val games = AxeKinCatalog.parsePage(data, source).games
        assertEquals("5.5 GB", games.first().size)
        assertNull(games.last().size)
    }

    @Test
    fun knownEmptyCatalogIsValid() {
        val p =
            AxeKinCatalog.parsePage(
                page(
                    """{"games":{"data":[],"meta":{"currentPage":1,"lastPage":1}},"platforms":[]}"""
                ),
                source,
            )
        assertTrue(p.games.isEmpty())
        assertFalse(p.hasNext)
    }
}
