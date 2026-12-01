package dev.androidkin.storage

import com.github.junrar.Archive
import com.github.junrar.ArchiveOptions
import java.io.*
import java.util.zip.CRC32
import java.util.zip.CheckedInputStream
import org.apache.commons.compress.archivers.sevenz.SevenZFile

enum class Decision {
    KEEP,
    UNPACK,
    ASK,
}

object ExtractionPolicy {
    val choices = listOf("Automatic", "Keep archive", "Extract supported archives")

    fun decide(console: String, name: String, mode: String): Decision {
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext !in setOf("zip", "7z", "rar", "001") || mode == choices[1]) return Decision.KEEP
        if (mode == choices[2]) return Decision.UNPACK
        return when {
            ext == "zip" &&
                console in
                    setOf(
                        "nes",
                        "snes",
                        "gba",
                        "gb",
                        "gbc",
                        "game-boy",
                        "game-boy-color",
                        "game-boy-advance",
                        "n64",
                        "genesis",
                        "game-gear",
                    ) -> Decision.KEEP
            console in
                setOf(
                    "psp",
                    "ps1",
                    "ps2",
                    "psx",
                    "playstation",
                    "playstation-2",
                    "playstation-portable",
                    "gamecube",
                    "wii",
                    "switch",
                    "dreamcast",
                    "saturn",
                    "nds",
                    "3ds",
                    "nintendo-ds",
                    "nintendo-3ds",
                    "game-boy",
                    "game-boy-color",
                    "game-boy-advance",
                    "gba",
                    "gb",
                    "gbc",
                    "nes",
                    "snes",
                ) -> Decision.UNPACK
            else -> Decision.ASK
        }
    }
}

object ArchiveReader {
    fun unpack(
        file: File,
        root: File,
        maxBytes: Long = 64L * 1024 * 1024 * 1024,
        checkpoint: () -> Unit = {},
    ) {
        check(root.mkdirs() || root.isDirectory)
        var entries = 0
        var written = 0L
        fun entry(name: String, dir: Boolean, size: Long, write: (OutputStream) -> Unit) {
            checkpoint()
            require(++entries <= 20000) { "Too many archive entries." }
            val path = name.replace('\\', '/').trimEnd('/')
            val segments = path.split('/')
            require(
                path.length <= 2048 &&
                    segments.all {
                        it.isNotBlank() &&
                            it !in listOf(".", "..") &&
                            ':' !in it &&
                            it.none(Char::isISOControl)
                    }
            ) {
                "Unsafe archive path."
            }
            val target = File(root, path)
            if (dir) {
                check(target.mkdirs() || target.isDirectory)
                return
            }
            require(size <= maxBytes - written) { "Archive exceeds extraction limit." }
            target.parentFile!!.mkdirs()
            check(target.createNewFile()) { "Duplicate archive entry." }
            var count = 0L
            target.outputStream().buffered().use { out ->
                val bounded =
                    object : OutputStream() {
                        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

                        override fun write(b: ByteArray, off: Int, len: Int) {
                            checkpoint()
                            require(len <= maxBytes - written) {
                                "Insufficient space or extraction limit reached."
                            }
                            out.write(b, off, len)
                            written += len
                            count += len
                        }
                    }
                write(bounded)
                check(size < 0 || count == size) { "Incomplete archive entry." }
            }
        }
        try {
            when (file.extension.lowercase()) {
                "zip" -> {
                    // Reading the central directory first detects truncated archives with intact
                    // local entries.
                    java.util.zip.ZipFile(file).use { zip ->
                        val iter = zip.entries()
                        while (iter.hasMoreElements()) {
                            val e = iter.nextElement()
                            entry(e.name, e.isDirectory, e.size) { out ->
                                CheckedInputStream(zip.getInputStream(e), CRC32()).use { input ->
                                    input.copyTo(out, 65536)
                                    check(input.checksum.value == e.crc) {
                                        "ZIP checksum mismatch."
                                    }
                                }
                            }
                        }
                    }
                }
                "7z" ->
                    SevenZFile.builder().setFile(file).setMaxMemoryLimitKb(131072).get().use {
                        archive ->
                        while (true) {
                            val e = archive.nextEntry ?: break
                            require(!e.isAntiItem) { "Unsupported archive entry." }
                            entry(e.name, e.isDirectory, e.size) { out ->
                                archive.getInputStream(e).copyTo(out, 65536)
                            }
                        }
                    }
                "rar" ->
                    Archive(
                            file,
                            ArchiveOptions.builder().maxDictionarySize(128L * 1024 * 1024).build(),
                        )
                        .use { archive ->
                            require(!archive.isEncrypted) { "Encrypted RAR archive." }
                            require(!archive.hasBrokenHeaders()) { "Damaged RAR archive." }
                            for (e in archive.fileHeaders) {
                                require(!e.isEncrypted) { "Encrypted RAR entry." }
                                require(e.redirection == null) { "Unsupported RAR link entry." }
                                require(!e.isSplitBefore && !e.isSplitAfter) {
                                    "Save the multipart RAR set to open it together."
                                }
                                entry(e.fileName, e.isDirectory, e.fullUnpackSize) {
                                    archive.extractFile(e, it)
                                }
                            }
                        }
                else -> error("Unsupported archive format.")
            }
            check(root.walkTopDown().any { it.isFile }) { "The archive contains no files." }
        } catch (e: Exception) {
            root.deleteRecursively()
            throw e
        }
    }
}
