package dev.androidkin.ui

import org.junit.Assert.*
import org.junit.Test

class CoverWallTest {
    @Test
    fun responsiveColumnsAndGutters() {
        assertEquals(listOf(3, 4, 5, 6, 6), listOf(600f, 640f, 800f, 960f, 1280f).map { coverWallColumns(it) })
        assertTrue(coverWallColumns(960f, 1.3f) < coverWallColumns(960f))
        assertEquals(20, coverWallGutter(640f))
        assertEquals(40, coverWallGutter(1280f))
        assertEquals(16, coverWallGutter(300f))
    }

    @Test
    fun paginationRequiresResultsAndAnAvailableDirection() {
        assertFalse(coverWallCanPrevious(1, 3))
        assertFalse(coverWallCanNext(false, 3))
        assertFalse(coverWallCanPrevious(2, 0))
        assertFalse(coverWallCanNext(true, 0))
        assertTrue(coverWallCanPrevious(2, 1))
        assertTrue(coverWallCanNext(true, 1))
    }

    @Test
    fun restoreUsesUrlAndHandlesMissingOrBlankValues() {
        val urls = listOf("first", "second", "")
        assertEquals(1, coverWallRestoreIndex(urls, "second"))
        assertNull(coverWallRestoreIndex(urls, "missing"))
        assertNull(coverWallRestoreIndex(urls, ""))
        assertNull(coverWallRestoreIndex(emptyList(), "first"))
        assertNull(coverWallRestoreIndex(urls, null))
    }
}