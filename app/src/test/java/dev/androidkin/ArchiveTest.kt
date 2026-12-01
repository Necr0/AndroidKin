package dev.androidkin

import dev.androidkin.storage.*
import java.io.File
import java.util.zip.*
import org.junit.Assert.*
import org.junit.Test

class ArchiveTest {
    private fun withArchive(entries: List<Pair<String, String>>, block: (File, File) -> Unit) {
        val dir = java.nio.file.Files.createTempDirectory("archive-test").toFile()
        try {
            val archive = File(dir, "game.zip")
            ZipOutputStream(archive.outputStream()).use { z ->
                entries.forEach { (name, value) ->
                    z.putNextEntry(ZipEntry(name))
                    z.write(value.toByteArray())
                    z.closeEntry()
                }
            }
            block(archive, File(dir, "out"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun preservesTracks() =
        withArchive(listOf("disc/demo.cue" to "sheet", "disc/demo.bin" to "track")) { f, out ->
            ArchiveReader.unpack(f, out)
            assertEquals("track", File(out, "disc/demo.bin").readText())
        }

    @Test
    fun unsafePathFails() =
        withArchive(listOf("../escape" to "bad")) { f, out ->
            assertThrows(Exception::class.java) { ArchiveReader.unpack(f, out) }
            assertFalse(File(out.parent, "escape").exists())
        }

    @Test
    fun expansionBound() =
        withArchive(listOf("a" to "12345")) { f, out ->
            assertThrows(Exception::class.java) { ArchiveReader.unpack(f, out, maxBytes = 3) }
        }

    @Test
    fun readsRealSevenZipAndRar() {
        for (type in listOf("7z", "rar")) {
            val root = java.nio.file.Files.createTempDirectory("decoder").toFile()
            try {
                val archive = File(root, "sample." + type)
                javaClass.getResourceAsStream("/archives/" + archive.name)!!.use { input ->
                    archive.outputStream().use { input.copyTo(it) }
                }
                val out = File(root, "out")
                ArchiveReader.unpack(archive, out)
                assertEquals("AndroidKin fixture\n", File(out, "sample.txt").readText())
            } finally {
                root.deleteRecursively()
            }
        }
    }

    @Test
    fun readsRar5() {
        val root = java.nio.file.Files.createTempDirectory("rar5").toFile()
        try {
            val archive = File(root, "sample.rar")
            // Junrar v8.1.2 test fixture: src/test/resources/com/github/junrar/rar5.rar
            javaClass.getResourceAsStream("/archives/sample-rar5.rar")!!.use { input ->
                archive.outputStream().use { input.copyTo(it) }
            }
            val out = File(root, "out")
            ArchiveReader.unpack(archive, out)
            assertEquals("file1\r\n", File(out, "FILE1.TXT").readText())
            assertEquals("file2\r\n", File(out, "FILE2.TXT").readText())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun consolePolicy() {
        assertEquals(Decision.UNPACK, ExtractionPolicy.decide("psp", "game.zip", "Automatic"))
        assertEquals(Decision.KEEP, ExtractionPolicy.decide("psp", "game.iso", "Automatic"))
        assertEquals(Decision.ASK, ExtractionPolicy.decide("unknown", "game.zip", "Automatic"))
        assertEquals(Decision.KEEP, ExtractionPolicy.decide("nes", "game.zip", "Automatic"))
    }
}
