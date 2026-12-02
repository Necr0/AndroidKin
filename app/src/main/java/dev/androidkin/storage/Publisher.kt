package dev.androidkin.storage

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.AtomicFile
import androidx.documentfile.provider.DocumentFile
import java.io.File
import org.json.JSONArray

class FolderUnavailable : Exception("Choose a writable destination folder.")

class NameConflict(val name: String) :
    Exception("$name already exists. Save in a new game folder.")

class Publisher(private val context: Context, private val work: File) {
    private val log = AtomicFile(File(work, "created.json"))

    private fun recorded(): MutableList<String> {
        val text =
            try {
                log.openRead().bufferedReader().use { it.readText() }
            } catch (_: java.io.FileNotFoundException) {
                return mutableListOf()
            }
        val a = JSONArray(text)
        return (0 until a.length()).map { a.getString(it) }.toMutableList()
    }

    private fun save(items: List<String>) {
        val out = log.startWrite()
        try {
            out.write(JSONArray(items).toString().toByteArray())
            log.finishWrite(out)
        } catch (e: Exception) {
            log.failWrite(out)
            throw e
        }
    }

    fun rollback() {
        val items = recorded()
        for (u in items.toList().asReversed()) {
            val uri = Uri.parse(u)
            val resolver = context.contentResolver
            val docId = DocumentsContract.Document.COLUMN_DOCUMENT_ID
            val typeColumn = DocumentsContract.Document.COLUMN_MIME_TYPE
            val treeRoot =
                DocumentsContract.buildDocumentUriUsingTree(
                    uri,
                    DocumentsContract.getTreeDocumentId(uri),
                )
            val mounted =
                resolver.query(treeRoot, arrayOf(docId), null, null, null)?.use { it.moveToFirst() }
            if (mounted != true) throw FolderUnavailable()
            val cursor =
                resolver.query(uri, arrayOf(typeColumn), null, null, null)
                    ?: throw FolderUnavailable()
            val type = cursor.use { if (it.moveToFirst()) it.getString(0) else null }
            val containsOtherFiles =
                if (type == DocumentsContract.Document.MIME_TYPE_DIR) {
                    val children =
                        DocumentsContract.buildChildDocumentsUriUsingTree(
                            uri,
                            DocumentsContract.getDocumentId(uri),
                        )
                    resolver.query(children, arrayOf(docId), null, null, null)?.use {
                        it.moveToFirst()
                    } ?: throw FolderUnavailable()
                } else false
            if (type != null && !containsOtherFiles)
                check(DocumentsContract.deleteDocument(resolver, uri)) {
                    "Could not remove partial output."
                }
            items.remove(u)
            save(items)
        }
    }

    fun publish(
        tree: String,
        entries: List<Pair<File, String>>,
        container: String,
        checkpoint: () -> Unit,
    ) {
        val root =
            DocumentFile.fromTreeUri(context, Uri.parse(tree))?.takeIf {
                it.isDirectory && it.canWrite()
            } ?: throw FolderUnavailable()
        rollback()
        val items = mutableListOf<String>()
        fun remember(doc: DocumentFile?, name: String): DocumentFile {
            val d = doc ?: throw FolderUnavailable()
            items.add(d.uri.toString())
            save(items)
            check(d.name == name) { "The storage provider changed the requested filename." }
            return d
        }
        fun fresh(parent: DocumentFile, name: String): DocumentFile {
            if (parent.findFile(name) != null) throw NameConflict(name)
            return remember(parent.createDirectory(name), name)
        }
        val base = if (container.isBlank()) root else fresh(root, container)
        val dirs = mutableMapOf("" to base)
        val buffer = ByteArray(1024 * 1024)
        for ((file, rel) in entries) {
            checkpoint()
            val segments = rel.split('/')
            require(segments.all { it.isNotBlank() && it != "." && it != ".." && '\\' !in it })
            var prefix = ""
            var parent = base
            for (s in segments.dropLast(1)) {
                prefix += "/$s"
                parent = dirs[prefix] ?: fresh(parent, s).also { dirs[prefix] = it }
            }
            val name = segments.last()
            if (parent.findFile(name) != null) throw NameConflict(name)
            val d = remember(parent.createFile("application/octet-stream", name), name)
            context.contentResolver.openOutputStream(d.uri, "w")?.use { out ->
                file.inputStream().use { input ->
                    while (true) {
                        checkpoint()
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                    }
                }
            } ?: throw FolderUnavailable()
            check(d.exists() && d.length() == file.length()) {
                "Destination file could not be verified."
            }
        }
    }
}
