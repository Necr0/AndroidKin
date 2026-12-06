package dev.androidkin

import dev.androidkin.catalog.*
import org.junit.Assert.*
import org.junit.Test

class CatalogTest {
    private val source = "https://upload.axekin.com/games/test"

    private fun page(props: String) =
        """<script type="application/json" data-page="app">{"props":$props}</script>"""

    @Test
    fun releaseBoundaries() {
        val html =
            page(
                """{"game":{"title":"Demo","slug":"demo","platforms":[{"name":"PSP","slug":"psp"}],"downloadLinks":[
          {"type":"base","name":"USA","url":"https://vikingfile.com/f/a"},
          {"type":"update","name":"USA","url":"https://example.org/update"},
          {"type":"dlc","url":"https://example.org/dlc"},
          {"type":"base","name":"EU","url":"https://example.org/eu"}]}}"""
            )
        val releases = AxeKinCatalog.parseDetail(html, source).releases
        assertEquals(listOf("USA", "EU"), releases.map { it.label })
        assertEquals(1, releases.first().parts.single().mirrors.size)
        assertTrue(releases.first().parts.single().mirrors.single().viking)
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
