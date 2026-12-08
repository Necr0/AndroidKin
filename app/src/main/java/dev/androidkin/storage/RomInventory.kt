package dev.androidkin.storage

import java.nio.file.InvalidPathException
import java.nio.file.Paths

internal data class FolderUsage(val romCount: Int?, val bytes: Long?, val roms: List<RomEntry>)

internal data class RomFile(
    val id: String,
    val path: String?,
    val bytes: Long?,
    val lastModified: Long?,
    val canDelete: Boolean,
) {
    val extension: String get() = path.orEmpty().substringAfterLast('.', "").lowercase()
}

internal data class RomEntry(val file: RomFile, val bytes: Long?, val deleteFiles: List<RomFile>)

internal class RomInventory {
    private val files = mutableListOf<RomFile>()
    private val trackPaths = mutableMapOf<RomFile, Set<String>>()
    private var countKnown = true

    fun add(file: RomFile, descriptor: Sequence<String>? = null) {
        files += file
        val path = file.path
        if (path == null) {
            countKnown = false
            return
        }
        val trackPattern = when (file.extension) {
            "cue" -> cueTrack
            "gdi" -> gdiTrack
            else -> return
        }
        if (descriptor == null) {
            countKnown = false
            return
        }
        trackPaths[file] = descriptor.mapNotNull { line ->
            val match = trackPattern.find(line.trimStart('\uFEFF')) ?: return@mapNotNull null
            val track = match.groups[1]?.value ?: match.groups[2]?.value ?: return@mapNotNull null
            resolveTrack(path, track)
        }.toSet()
    }

    fun usage(): FolderUsage {
        val byPath = files.groupBy { it.path?.lowercase() }
        val tracks = trackPaths.mapValues { (_, references) ->
            references.flatMap { byPath[it].orEmpty() }.filter { it.extension in trackExtensions }
        }
        val trackUses = tracks.values.flatten().groupingBy { it }.eachCount()
        val archives = files.mapNotNull { file ->
            val path = file.path?.lowercase() ?: return@mapNotNull null
            val part = rarPart.matchEntire(path) ?: numberedPart.matchEntire(path)
            part?.let { ArchivePart(file, it.groupValues[1], it.groupValues[2].toIntOrNull()) }
        }.groupBy { it.group }
        val archiveParts = archives.values.mapNotNull { group ->
            val first = group.singleOrNull { it.number == 1 } ?: return@mapNotNull null
            first.file to group.filter { it != first }.sortedBy { it.number }.map { it.file }
        }.toMap()
        val entries = files.asSequence()
            .filter { it.extension in inventoryExtensions && it !in trackUses && isFirstPart(it) }
            .map { file ->
                val discTracks = tracks[file].orEmpty()
                val otherParts = archiveParts[file].orEmpty()
                // An unreadable descriptor can reference any track in this tree.
                val ownedTracks = if (countKnown) {
                    discTracks.filter {
                        trackUses[it] == 1 && byPath[it.path?.lowercase()]?.size == 1 && it.canDelete
                    }.sortedBy { it.path }
                } else emptyList()
                val deleteFiles = if (file.canDelete && otherParts.all { it.canDelete }) {
                    listOf(file) + otherParts + ownedTracks
                } else emptyList()
                val bytes = if (file.extension in descriptorExtensions && file !in trackPaths) null
                    else totalBytes(listOf(file) + discTracks + otherParts)
                RomEntry(file, bytes, deleteFiles)
            }
            .sortedWith(compareBy({ it.file.path.orEmpty().substringAfterLast('/').lowercase() }, { it.file.path }))
            .toList()
        return FolderUsage(entries.size.takeIf { countKnown }, totalBytes(files), entries)
    }

    private fun resolveTrack(path: String, track: String): String? =
        try {
            val relative = Paths.get(track.replace('\\', '/'))
            if (relative.isAbsolute) null
            else Paths.get(path).resolveSibling(relative).normalize().toString().lowercase()
        } catch (_: InvalidPathException) {
            countKnown = false
            null
        }

    private fun isFirstPart(file: RomFile): Boolean {
        val path = file.path.orEmpty().lowercase()
        val part = rarPart.matchEntire(path) ?: numberedPart.matchEntire(path)
        return part == null || part.groupValues[2].toIntOrNull() == 1
    }

    private fun totalBytes(files: List<RomFile>): Long? {
        var total = 0L
        for (file in files) {
            val size = file.bytes ?: return null
            if (size < 0 || size > Long.MAX_VALUE - total) return null
            total += size
        }
        return total
    }

    private data class ArchivePart(val file: RomFile, val group: String, val number: Int?)

    private companion object {
        val cueTrack = Regex("""^\s*FILE\s+(?:"([^"]+)"|(.+?))\s+\S+\s*$""", RegexOption.IGNORE_CASE)
        val gdiTrack = Regex("""^\s*\d+\s+\d+\s+\d+\s+\d+\s+(?:"([^"]+)"|(.+?))\s+\d+\s*$""")
        val rarPart = Regex("""(.+\.part)(\d+)\.rar""")
        val numberedPart = Regex("""(.+\.)(\d{3})""")
        val descriptorExtensions = setOf("cue", "gdi")
        val trackExtensions = setOf("bin", "raw", "img", "iso", "wav", "aiff", "aif", "flac", "mp3", "ogg", "ape")
    }
}

internal val romFileExtensions =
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

private val inventoryExtensions = romFileExtensions + setOf("rom", "snes", "lnx", "ngp", "ngc", "ws", "wsc", "vb")
