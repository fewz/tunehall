package app.musicplayer.fs

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import app.musicplayer.core.fs.FileEntry
import app.musicplayer.core.fs.FsPaths
import app.musicplayer.core.fs.MusicFileSystem
import app.musicplayer.core.fs.RandomAccessReader
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap

/**
 * A folder on the phone that the user picked with the system folder picker (Storage Access Framework).
 * The app holds a persistent read/write grant, so it can edit tags and write `.lrc` files in place.
 */
class SafFileSystem(context: Context, val treeUri: Uri) : MusicFileSystem {
    private val resolver = context.contentResolver
    private val rootDocId: String = DocumentsContract.getTreeDocumentId(treeUri)

    /** path -> document id, filled while listing (for providers whose ids aren't "root/relative/path"). */
    private val ids = ConcurrentHashMap<String, String>()

    private fun docId(path: String): String {
        if (path.isEmpty()) return rootDocId
        ids[path]?.let { return it }
        // ExternalStorageProvider (internal storage, SD cards) uses "<volume>:<relative path>" ids.
        return if (rootDocId.endsWith(":")) rootDocId + path else "$rootDocId/$path"
    }

    fun documentUri(path: String): Uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId(path))

    override fun list(dir: String): List<FileEntry> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId(dir))
        val projection = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED,
        )
        val out = ArrayList<FileEntry>()
        resolver.query(childrenUri, projection, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                val name = c.getString(1) ?: continue
                val path = FsPaths.join(dir, name)
                ids[path] = id
                out.add(
                    FileEntry(
                        path = path,
                        name = name,
                        isDirectory = c.getString(2) == Document.MIME_TYPE_DIR,
                        size = if (c.isNull(3)) 0 else c.getLong(3),
                        modified = if (c.isNull(4)) 0 else c.getLong(4),
                    )
                )
            }
        } ?: throw FileNotFoundException("Cannot list $dir (folder permission lost?)")
        return out
    }

    fun openFileDescriptor(path: String, mode: String): ParcelFileDescriptor =
        resolver.openFileDescriptor(documentUri(path), mode) ?: throw FileNotFoundException(path)

    override fun openReader(path: String): RandomAccessReader {
        val pfd = openFileDescriptor(path, "r")
        val channel = FileInputStream(pfd.fileDescriptor).channel
        return object : RandomAccessReader {
            override val size: Long = pfd.statSize
            override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int =
                channel.read(ByteBuffer.wrap(buffer, offset, length), position)

            override fun close() {
                runCatching { channel.close() }
                pfd.close()
            }
        }
    }

    override fun exists(path: String): Boolean = try {
        resolver.query(documentUri(path), arrayOf(Document.COLUMN_DOCUMENT_ID), null, null, null)?.use { it.count > 0 } ?: false
    } catch (_: Exception) {
        false
    }

    override fun writeBytes(path: String, data: ByteArray) {
        val uri = if (exists(path)) documentUri(path) else createFile(path)
        resolver.openOutputStream(uri, "wt")?.use { it.write(data) } ?: throw FileNotFoundException(path)
    }

    /** Streams a local file over [path] (songs can be large, so not through a byte array). */
    override fun uploadFile(path: String, local: java.io.File) {
        val uri = if (exists(path)) documentUri(path) else createFile(path)
        resolver.openOutputStream(uri, "wt")?.use { out -> local.inputStream().use { it.copyTo(out, 1 shl 20) } }
            ?: throw FileNotFoundException(path)
    }

    private fun createFile(path: String): Uri {
        val parent = FsPaths.parent(path)
        ensureDir(parent)
        val created = DocumentsContract.createDocument(resolver, documentUri(parent), "application/octet-stream", FsPaths.name(path))
            ?: throw FileNotFoundException("Cannot create $path")
        ids[path] = DocumentsContract.getDocumentId(created)
        return created
    }

    private fun ensureDir(dir: String) {
        if (dir.isEmpty() || exists(dir)) return
        ensureDir(FsPaths.parent(dir))
        val created = DocumentsContract.createDocument(resolver, documentUri(FsPaths.parent(dir)), Document.MIME_TYPE_DIR, FsPaths.name(dir))
            ?: throw FileNotFoundException("Cannot create folder $dir")
        ids[dir] = DocumentsContract.getDocumentId(created)
    }

    override fun delete(path: String) {
        DocumentsContract.deleteDocument(resolver, documentUri(path))
        ids.remove(path)
    }
}
