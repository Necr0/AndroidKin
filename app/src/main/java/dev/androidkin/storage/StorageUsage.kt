package dev.androidkin.storage

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class Capacity(val total: Long, val available: Long) {
    val used: Long get() = total - available
}

internal data class StorageUsage(val name: String, val capacity: Capacity?)

internal enum class RomDeletion { DELETED, CHANGED, FAILED, PARTIAL }

internal class StorageUsageReader(private val context: Context) {
    suspend fun volumes(): List<StorageUsage> = withContext(Dispatchers.IO) {
        val manager = context.getSystemService(StorageManager::class.java)
        val internalStorage = StorageUsage("Internal storage", capacity(Environment.getDataDirectory()))
        if (manager == null) return@withContext listOf(internalStorage)

        val mounted = manager.storageVolumes.filter {
            (it.state == Environment.MEDIA_MOUNTED || it.state == Environment.MEDIA_MOUNTED_READ_ONLY) &&
                (!it.isEmulated || it.isRemovable)
        }
        val appDirectories by lazy {
            context.getExternalFilesDirs(null)
                .filterNotNull()
                .associateBy { manager.getStorageVolume(it) }
        }
        listOf(internalStorage) + mounted.map { volume ->
            val root = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) volume.directory else null
            StorageUsage(
                volume.getDescription(context),
                capacity(root) ?: capacity(appDirectories[volume]),
            )
        }
    }

    suspend fun folder(tree: Uri): FolderUsage? = withContext(Dispatchers.IO) {
        try {
            readTree(tree) { ensureActive() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IllegalStateException) {
            null
        }
    }

    suspend fun deleteRom(tree: Uri, confirmed: RomEntry): RomDeletion {
        if (confirmed.deleteFiles.isEmpty()) return RomDeletion.FAILED
        val current = folder(tree) ?: return RomDeletion.FAILED
        val entry = current.roms.firstOrNull { it.file.id == confirmed.file.id }
        if (entry?.deleteFiles != confirmed.deleteFiles) return RomDeletion.CHANGED

        return withContext(Dispatchers.IO + NonCancellable) {
            for ((index, file) in confirmed.deleteFiles.withIndex()) {
                val uri = DocumentsContract.buildDocumentUriUsingTree(tree, file.id)
                val deleted = runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
                    .getOrDefault(false)
                if (!deleted) {
                    return@withContext if (index == 0) RomDeletion.FAILED else RomDeletion.PARTIAL
                }
            }
            RomDeletion.DELETED
        }
    }

    private fun readTree(tree: Uri, checkpoint: () -> Unit): FolderUsage? {
        val resolver = context.contentResolver
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        val root = DocumentsContract.buildDocumentUriUsingTree(tree, rootId)
        val isDirectory = resolver.query(root, arrayOf(Document.COLUMN_MIME_TYPE), null, null, null)
            ?.use { it.moveToFirst() && it.getString(0) == Document.MIME_TYPE_DIR }
        if (isDirectory != true) return null

        val inventory = RomInventory()
        val pending = ArrayDeque<Pair<String, String>>()
        pending.add(rootId to "")
        val visited = mutableSetOf(rootId)
        while (pending.isNotEmpty()) {
            checkpoint()
            val (id, prefix) = pending.removeLast()
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
            val cursor = resolver.query(children, childColumns, null, null, null)
                ?: return null
            cursor.use {
                if (it.extras.getBoolean(DocumentsContract.EXTRA_LOADING) ||
                    it.extras.getString(DocumentsContract.EXTRA_ERROR) != null
                ) return null

                val idColumn = it.getColumnIndexOrThrow(Document.COLUMN_DOCUMENT_ID)
                val typeColumn = it.getColumnIndexOrThrow(Document.COLUMN_MIME_TYPE)
                val nameColumn = it.getColumnIndex(Document.COLUMN_DISPLAY_NAME)
                val sizeColumn = it.getColumnIndex(Document.COLUMN_SIZE)
                val flagsColumn = it.getColumnIndex(Document.COLUMN_FLAGS)
                val modifiedColumn = it.getColumnIndex(Document.COLUMN_LAST_MODIFIED)
                while (it.moveToNext()) {
                    checkpoint()
                    val childId = it.getString(idColumn)
                    if (!visited.add(childId)) continue
                    val name = if (nameColumn >= 0) it.getString(nameColumn) else null
                    val path = name?.let { prefix + it }
                    if (it.getString(typeColumn) == Document.MIME_TYPE_DIR) {
                        if (path == null) return null
                        pending.add(childId to "$path/")
                    } else {
                        val size = if (sizeColumn >= 0 && !it.isNull(sizeColumn)) it.getLong(sizeColumn) else null
                        val modified = if (modifiedColumn >= 0 && !it.isNull(modifiedColumn)) {
                            it.getLong(modifiedColumn)
                        } else null
                        val canDelete = flagsColumn >= 0 &&
                            (it.getInt(flagsColumn) and Document.FLAG_SUPPORTS_DELETE) != 0
                        val descriptor = when (name?.substringAfterLast('.', "")?.lowercase()) {
                            "cue", "gdi" -> readDescriptor(DocumentsContract.buildDocumentUriUsingTree(tree, childId))
                            else -> null
                        }
                        inventory.add(RomFile(childId, path, size, modified, canDelete), descriptor?.lineSequence())
                    }
                }
            }
        }
        return inventory.usage()
    }

    private fun readDescriptor(uri: Uri): String? =
        try {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                val buffer = CharArray(128 * 1024)
                var length = 0
                while (length < buffer.size) {
                    val read = reader.read(buffer, length, buffer.size - length)
                    if (read < 0) return@use String(buffer, 0, length)
                    length += read
                }
                null
            }
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }

    private fun capacity(path: File?): Capacity? {
        if (path == null) return null
        return try {
            val stat = StatFs(path.path)
            val total = stat.totalBytes
            if (total > 0) Capacity(total, stat.availableBytes.coerceIn(0, total)) else null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    private companion object {
        val childColumns = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_SIZE,
            Document.COLUMN_FLAGS,
            Document.COLUMN_LAST_MODIFIED,
        )
    }
}
