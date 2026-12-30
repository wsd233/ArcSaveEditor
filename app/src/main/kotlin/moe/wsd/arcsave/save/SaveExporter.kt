package moe.wsd.arcsave.save

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.OpenableColumns
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.UUID

internal fun ContentResolver.displayName(uri: Uri): String? =
    runCatching {
            query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }
        .getOrNull()
        ?.takeIf { it.isNotBlank() && it.none { c -> c.isISOControl() || c == '/' } }

internal class SaveExporter(context: Context) {
    private val resolver = context.contentResolver
    private val cache = context.cacheDir
    private val prefs = context.getSharedPreferences("save_export", Context.MODE_PRIVATE)
    private val access =
        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    private val saved
        get() = prefs.getString("tree", null)?.let(Uri::parse)

    private fun authorized(tree: Uri) =
        try {
            resolver.persistedUriPermissions.any {
                it.uri == tree && it.isReadPermission && it.isWritePermission
            }
        } catch (_: SecurityException) {
            false
        }

    fun directory(): Uri? = saved?.takeIf(::authorized)

    fun picker() =
        Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                access or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            )
            directory()?.let {
                putExtra(
                    DocumentsContract.EXTRA_INITIAL_URI,
                    DocumentsContract.buildDocumentUriUsingTree(
                        it,
                        DocumentsContract.getTreeDocumentId(it),
                    ),
                )
            }
        }

    fun remember(result: Intent): Uri {
        val tree = result.data ?: throw IOException()
        if (!DocumentsContract.isTreeUri(tree) || result.flags and access != access)
            throw SecurityException()
        val previous = saved
        resolver.takePersistableUriPermission(tree, access)
        if (!authorized(tree)) throw SecurityException()
        prefs.edit().putString("tree", tree.toString()).apply()
        if (previous != null && previous != tree) release(previous)
        return tree
    }

    private fun release(tree: Uri) {
        runCatching { resolver.releasePersistableUriPermission(tree, access) }
    }

    fun forget() {
        val previous = saved
        prefs.edit().remove("tree").apply()
        previous?.let(::release)
    }

    fun location(tree: Uri): String {
        val id = DocumentsContract.getTreeDocumentId(tree)
        return if (tree.authority == LOCAL_FILES) id.replaceFirst(":", "/")
        else "${tree.authority}/$id"
    }

    fun export(tree: Uri, data: SaveDb.Data): ExportReceipt {
        if (directory() != tree) throw SecurityException()
        val staged = File(cache, "export-${UUID.randomUUID()}.tmp")
        try {
            SaveDb.portable(staged, data)
            return ExportReceipt.publish(
                staged,
                SafDirectory(resolver, tree),
                java.time.LocalDateTime.now(),
            )
        } finally {
            SaveFiles.discardTemp(staged)
        }
    }
}

private const val LOCAL_FILES = "com.android.externalstorage.documents"

private class SafDirectory(private val resolver: ContentResolver, private val tree: Uri) :
    ExportReceipt.Directory {
    private val parent = DocumentsContract.getTreeDocumentId(tree)
    private val local = tree.authority == LOCAL_FILES
    private val ids = mutableSetOf<String>()

    override fun names(): Set<String> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME)
        val names = mutableSetOf<String>()
        ids.clear()
        resolver.query(children, columns, null, null, null)?.use { cursor ->
            if (
                cursor.extras.getBoolean(DocumentsContract.EXTRA_LOADING) ||
                    cursor.extras.containsKey(DocumentsContract.EXTRA_ERROR)
            )
                throw IOException()
            while (cursor.moveToNext()) {
                ids.add(cursor.getString(0) ?: throw IOException())
                names.add((cursor.getString(1) ?: throw IOException()).lowercase(Locale.ROOT))
            }
        } ?: throw IOException()
        return names
    }

    override fun create(name: String): ExportReceipt.Output {
        val folder = DocumentsContract.buildDocumentUriUsingTree(tree, parent)
        // 本地文件提供器按 MIME 类型追加扩展名，先用临时名创建再重命名
        val requested = if (local) "ArcSaveEditor-${UUID.randomUUID()}" else name
        val uri =
            DocumentsContract.createDocument(resolver, folder, SaveFiles.SAVE_MIME, requested)
                ?: throw IOException()
        val id = checkedId(uri)
        if (id in ids) throw SaveFiles.Occupied()
        val actual = resolver.displayName(uri) ?: throw IOException()
        if (local && actual != requested && !actual.startsWith("$requested.")) throw IOException()
        return Created(uri, actual, local)
    }

    private fun checkedId(uri: Uri): String {
        if (
            uri.authority != tree.authority ||
                !DocumentsContract.isTreeUri(uri) ||
                DocumentsContract.getTreeDocumentId(uri) != parent
        )
            throw IOException()
        return DocumentsContract.getDocumentId(uri)
    }

    private inner class Created(val uri: Uri, val initial: String, val temporary: Boolean) :
        ExportReceipt.Output {
        override fun name() = resolver.displayName(uri) ?: throw IOException()

        override fun read() = resolver.openInputStream(uri) ?: throw IOException()

        override fun write() = resolver.openOutputStream(uri, "w") ?: throw IOException()

        override fun supportsRename() =
            temporary &&
                resolver.query(uri, arrayOf(Document.COLUMN_FLAGS), null, null, null)?.use {
                    it.moveToFirst() && it.getInt(0) and Document.FLAG_SUPPORTS_RENAME != 0
                } == true

        override fun rename(name: String): ExportReceipt.Output {
            // 仅本地文件提供器的重命名行为已确认会保留同名文件
            val oldId = checkedId(uri)
            if (!temporary || oldId !in ids || name() != initial || !supportsRename())
                throw IOException()
            val next = DocumentsContract.renameDocument(resolver, uri, name) ?: throw IOException()
            val newId = checkedId(next)
            if (newId != oldId && newId in ids) throw SaveFiles.Occupied()
            return Created(next, name, false)
        }

        override fun discard() {
            if (resolver.displayName(uri) != initial) return
            runCatching {
                if (temporary || (!local && read().use { it.read() == -1 })) {
                    DocumentsContract.deleteDocument(resolver, uri)
                }
            }
        }
    }
}
