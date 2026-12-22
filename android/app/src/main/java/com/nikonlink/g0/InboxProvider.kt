package com.nikonlink.g0

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/**
 * Read-only content provider for share/open URIs.
 *
 *  - content://com.nikonlink.g0.inbox/nef/<filename>       legacy NEF direct URI
 *  - content://com.nikonlink.g0.inbox/item/<ts>/<filename>  any history entry
 *
 * The item URI is resolved through files/g1_history.tsv (our own receipt
 * history), which gives a proper display name/size for the system share sheet
 * instead of the numeric MediaStore id. openFile() opens the original MediaStore
 * URI (owned by this app) or the inbox file directly.
 */
class InboxProvider : ContentProvider() {

    companion object {
        const val AUTHORITY = "com.nikonlink.g0.inbox"
    }

    private data class HistItem(val ts: Long, val kind: String, val filename: String, val size: Long, val uri: String)

    override fun onCreate(): Boolean = true

    private fun kindOf(filename: String): String = when (filename.substringAfterLast('.', "").uppercase()) {
        "NEF" -> "NEF"
        "MOV", "MP4" -> "VIDEO"
        else -> "JPEG"
    }

    private fun mimeOf(kind: String, filename: String): String = when (kind) {
        "JPEG" -> "image/jpeg"
        "NEF" -> "image/x-nikon-nef"
        "VIDEO" -> if (filename.substringAfterLast('.', "").equals("mp4", ignoreCase = true)) "video/mp4" else "video/quicktime"
        else -> "*/*"
    }

    private fun fileForNef(uri: Uri): File? {
        val segments = uri.pathSegments
        if (segments.size != 2 || segments[0] != "nef") return null
        val name = segments[1]
        if (name.isBlank() || name.contains('/') || name.contains('\\') || name == "..") return null
        val ctx = context ?: return null
        val dir = File(ctx.filesDir, "inbox").canonicalFile
        val file = File(dir, name).canonicalFile
        return if (file.parentFile == dir) file else null
    }

    private fun historyItem(ts: Long, filename: String): HistItem? {
        val ctx = context ?: return null
        val f = File(ctx.filesDir, "g1_history.tsv")
        if (!f.exists()) return null
        return try {
            for (line in f.readLines()) {
                if (line.isBlank()) continue
                val p = line.split('\t')
                if (p.size < 5) continue
                if (p[2] != filename) continue
                if ((p[0].toLongOrNull() ?: 0L) != ts) continue
                return HistItem(ts, p[1], p[2], p[3].toLongOrNull() ?: 0L, p[4])
            }
            null
        } catch (_: Throwable) {
            null
        }
    }

    private fun itemFromUri(uri: Uri): HistItem? {
        val segments = uri.pathSegments
        if (segments.size != 3 || segments[0] != "item") return null
        val ts = segments[1].toLongOrNull() ?: return null
        return historyItem(ts, segments[2])
    }

    override fun getType(uri: Uri): String {
        val item = itemFromUri(uri)
        if (item != null) return mimeOf(item.kind, item.filename)
        return "image/x-nikon-nef"
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? {
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val item = itemFromUri(uri)
        if (item != null) {
            val cursor = MatrixCursor(cols)
            cursor.addRow(cols.map { col ->
                when (col) {
                    OpenableColumns.DISPLAY_NAME -> item.filename
                    OpenableColumns.SIZE -> item.size
                    else -> null
                }
            }.toTypedArray())
            return cursor
        }
        val file = fileForNef(uri) ?: return null
        val cursor = MatrixCursor(cols)
        cursor.addRow(cols.map { col ->
            when (col) {
                OpenableColumns.DISPLAY_NAME -> file.name
                OpenableColumns.SIZE -> file.length()
                else -> null
            }
        }.toTypedArray())
        return cursor
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val item = itemFromUri(uri)
        if (item != null) {
            val ctx = context ?: throw FileNotFoundException("No context")
            if (item.uri.startsWith("content://")) {
                val pfd = ctx.contentResolver.openFileDescriptor(Uri.parse(item.uri), "r")
                if (pfd != null) return pfd
                throw FileNotFoundException("Cannot open original URI for ${item.filename}")
            }
            val path = Uri.parse(item.uri).path ?: throw FileNotFoundException("Bad original URI for ${item.filename}")
            val file = File(path)
            if (!file.exists() || !file.isFile) throw FileNotFoundException("Missing file: ${item.filename}")
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        val file = fileForNef(uri) ?: throw FileNotFoundException("No such inbox file: $uri")
        if (!file.exists() || !file.isFile) throw FileNotFoundException("No such inbox file: $uri")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? =
        throw UnsupportedOperationException("InboxProvider is read-only")

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("InboxProvider is read-only")

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("InboxProvider is read-only")
}
