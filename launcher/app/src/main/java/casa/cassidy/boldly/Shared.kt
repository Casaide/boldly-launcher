package casa.cassidy.boldly

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File

// Hands "Share my setup" to another app: one read-only file, boldly-setup.md,
// lent for the share only (the share grants read access to its Uri).
class Shared : ContentProvider() {
    private fun file(name: String = "boldly-setup.md") = File(context!!.cacheDir, "share/$name")
    private val NAMES = setOf("boldly-setup.md", "boldly-guide.md")

    override fun onCreate() = true
    override fun getType(uri: Uri) = "text/markdown"

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val n = uri.lastPathSegment ?: ""
        if (n !in NAMES || mode != "r") throw SecurityException("read only")
        return ParcelFileDescriptor.open(file(n), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, projection: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor {
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(cols).apply {
            val n = uri.lastPathSegment?.takeIf { it in NAMES } ?: "boldly-setup.md"
            addRow(cols.map { if (it == OpenableColumns.SIZE) file(n).length() else n })
        }
    }

    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0

    companion object {
        val URI: Uri = Uri.parse("content://casa.cassidy.boldly.shared/boldly-setup.md")
        val GUIDE: Uri = Uri.parse("content://casa.cassidy.boldly.shared/boldly-guide.md")
    }
}
