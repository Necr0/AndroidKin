package dev.androidkin

import dev.androidkin.storage.RomFile
import dev.androidkin.storage.RomInventory
import org.junit.Assert.assertEquals
import org.junit.Test

class RomInventoryTest {
    @Test
    fun countsDiscsAndStandaloneRomsAndIncludesEveryFileInSize() {
        val inventory = RomInventory()
        inventory.addFile("Game/Disc 1.cue", 100, sequenceOf("\uFEFFFILE \"tracks/Disc 1.bin\" BINARY"))
        inventory.addFile("Game/tracks/Disc 1.bin", 2_000)
        inventory.addFile("Game/Disc 2.CHD", 3_000)
        inventory.addFile("Game/game.m3u", 50)
        inventory.addFile("Other/standalone.bin", 500)
        inventory.addFile("Another/standalone.bin", 500)
        inventory.addFile("cover.png", 40)

        assertEquals(4, inventory.usage().romCount)
        assertEquals(6_190L, inventory.usage().bytes)
    }

    @Test
    fun countsGdiAndTheFirstPartOfASplitArchiveOnceEach() {
        val inventory = RomInventory()
        inventory.addFile("dc/Game.gdi", 12, sequenceOf("1", "1 0 4 2352 \"track 01.BIN\" 0"))
        inventory.addFile("dc/track 01.bin", 10)
        inventory.addFile("Game.7z.001", 20)
        inventory.addFile("Game.7z.002", 30)
        inventory.addFile("Other.part01.rar", 40)
        inventory.addFile("Other.part02.rar", 50)

        assertEquals(3, inventory.usage().romCount)
        assertEquals(162L, inventory.usage().bytes)
        val entries = inventory.usage().roms.associateBy { it.file.path }
        assertEquals(22L, entries.getValue("dc/Game.gdi").bytes)
        assertEquals(50L, entries.getValue("Game.7z.001").bytes)
        assertEquals(90L, entries.getValue("Other.part01.rar").bytes)
        assertEquals(
            listOf("Game.7z.001", "Game.7z.002"),
            entries.getValue("Game.7z.001").deleteFiles.map { it.path },
        )
    }

    @Test
    fun distinguishesEmptyFoldersFromMissingMetadata() {
        val inventory = RomInventory()
        assertEquals(0, inventory.usage().romCount)
        assertEquals(0L, inventory.usage().bytes)

        inventory.addFile("game.rom", null)
        assertEquals(1, inventory.usage().romCount)
        assertEquals(null, inventory.usage().bytes)

        inventory.addFile("game.cue", 100)
        assertEquals(null, inventory.usage().romCount)
    }

    @Test
    fun includesSharedTrackInBothDiscSizesAndKeepsItWhenDeletingEitherDisc() {
        val inventory = RomInventory()
        inventory.addFile("Discs/one.cue", 10, sequenceOf("FILE \"shared.bin\" BINARY", "FILE \"one.wav\" WAVE"))
        inventory.addFile("Discs/two.cue", 12, sequenceOf("FILE \"shared.bin\" BINARY"))
        inventory.addFile("Discs/shared.bin", 1_000)
        inventory.addFile("Discs/one.wav", 400)
        inventory.addFile("Discs/cover.png", 50)

        val entries = inventory.usage().roms.associateBy { it.file.path }
        val first = entries.getValue("Discs/one.cue")
        val second = entries.getValue("Discs/two.cue")
        assertEquals(1_410L, first.bytes)
        assertEquals(1_012L, second.bytes)
        assertEquals(listOf("Discs/one.cue", "Discs/one.wav"), first.deleteFiles.map { it.path })
        assertEquals(listOf("Discs/two.cue"), second.deleteFiles.map { it.path })
    }

    @Test
    fun keepsTracksWhenAnotherDescriptorCannotBeReadAndHonorsProviderDeleteFlags() {
        val inventory = RomInventory()
        inventory.addFile("one.cue", 10, sequenceOf("FILE \"one.bin\" BINARY"))
        inventory.addFile("one.bin", 100)
        inventory.addFile("unreadable.cue", 12)
        inventory.addFile("read-only.gba", 64, canDelete = false)

        val entries = inventory.usage().roms.associateBy { it.file.path }
        assertEquals(listOf("one.cue"), entries.getValue("one.cue").deleteFiles.map { it.path })
        assertEquals(emptyList<RomFile>(), entries.getValue("read-only.gba").deleteFiles)
    }

    private fun RomInventory.addFile(
        path: String,
        size: Long?,
        descriptor: Sequence<String>? = null,
        canDelete: Boolean = true,
    ) {
        add(RomFile(path, path, size, null, canDelete), descriptor)
    }
}
