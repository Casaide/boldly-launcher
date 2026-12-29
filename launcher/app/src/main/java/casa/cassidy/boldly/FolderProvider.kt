package casa.cassidy.boldly

import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import android.webkit.MimeTypeMap
import org.json.JSONObject
import java.io.File

// The Boldly folder in the system Files app, and in any app that opens
// files from there: "Boldly", with home, dock, theme, menu, agents, widgets,
// routines and apps. Opening one gives the file as it is. A save is checked
// like anything else that changes the folder (Folder.applyAll): one that
// reads is written, with Undo; one that doesn't is refused, the file stays
// as it was, and a notice says why. What Boldly writes for programs
// (status, apps, capabilities) and the guides are read only.
class FolderProvider : DocumentsProvider() {
    private val folder by lazy { Folder(context!!) }
    private val root get() = folder.dir.canonicalFile
    private val saves by lazy { Handler(HandlerThread("boldly-saves").apply { start() }.looper) }

    override fun onCreate() = true

    override fun queryRoots(projection: Array<String>?): Cursor = MatrixCursor(projection ?: ROOT).apply {
        newRow().add(Root.COLUMN_ROOT_ID, "boldly").add(Root.COLUMN_DOCUMENT_ID, ".")
            .add(Root.COLUMN_TITLE, "Boldly").add(Root.COLUMN_SUMMARY, "Your home, as plain files")
            .add(Root.COLUMN_FLAGS, Root.FLAG_LOCAL_ONLY or Root.FLAG_SUPPORTS_CREATE or Root.FLAG_SUPPORTS_IS_CHILD)
            .add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
    }

    override fun queryDocument(documentId: String, projection: Array<String>?): Cursor =
        MatrixCursor(projection ?: DOC).apply { row(this, documentId) }

    override fun queryChildDocuments(parentId: String, projection: Array<String>?, sortOrder: String?): Cursor =
        MatrixCursor(projection ?: DOC).apply {
            file(parentId).listFiles().orEmpty().filter { !it.name.startsWith(".") }.sortedBy { it.name }.forEach { row(this, id(it)) }
        }

    override fun isChildDocument(parentId: String, documentId: String) =
        documentId.startsWith(if (parentId == ".") "" else "$parentId/")

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        val f = file(documentId)
        if (!mode.contains('w')) return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
        if (!writable(documentId)) throw SecurityException("Boldly writes $documentId itself")
        // Written to a copy first; checked and applied when the app closes it.
        val tmp = File(context!!.cacheDir, "save-" + documentId.replace('/', '_'))
        if (mode.contains('r') && !mode.contains('t') && f.exists()) f.copyTo(tmp, true) else tmp.writeText("")
        return ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.parseMode(mode), saves) { e ->
            if (e == null) save(documentId, tmp.readText())
            tmp.delete()
        }
    }

    override fun createDocument(parentId: String, mimeType: String, displayName: String): String {
        val rel = (if (parentId == ".") "" else "$parentId/") + displayName.replace('/', '-')
        if (mimeType == Document.MIME_TYPE_DIR) {
            if (!(rel.startsWith("apps/") || rel.startsWith("widgets") || rel.startsWith("routines"))) throw SecurityException("New folders go in apps/")
            File(root, rel).mkdirs(); return rel
        }
        if (!writable(rel)) throw SecurityException("Boldly doesn't use a file called $rel")
        // Nothing is written until the app saves something that reads.
        return rel
    }

    private fun save(id: String, text: String) {
        val problem = folder.applyAll(mapOf(id to text), "Changed $id in another app")[id]
        val c = context ?: return
        val n = JSONObject().put("title", if (problem == null) "$id changed" else "$id wasn't saved")
            .put("text", problem ?: "Changed in another app. Undo is in the hold menu.").put("open", "")
        runCatching { casa.cassidy.boldly.kit.Notices.tell(c, n) }
    }

    private fun writable(id: String) = Folder.writable(id)

    private fun id(f: File): String = f.canonicalFile.relativeTo(root).path.ifEmpty { "." }

    private fun file(id: String): File {
        val f = (if (id == ".") root else File(root, id)).canonicalFile
        if (!f.path.startsWith(root.path)) throw SecurityException("Outside the Boldly folder")
        return f
    }

    private fun row(c: MatrixCursor, id: String) {
        val f = file(id)
        val dir = f.isDirectory
        val mime = if (dir) Document.MIME_TYPE_DIR else when (f.extension) {
            "cue" -> "text/plain"
            "json" -> "application/json"
            "md" -> "text/markdown"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension) ?: "application/octet-stream"
        }
        var flags = 0
        if (dir) flags = flags or Document.FLAG_DIR_SUPPORTS_CREATE
        else if (writable(id)) flags = flags or Document.FLAG_SUPPORTS_WRITE
        c.newRow().add(Document.COLUMN_DOCUMENT_ID, id).add(Document.COLUMN_DISPLAY_NAME, if (id == ".") "Boldly" else f.name)
            .add(Document.COLUMN_MIME_TYPE, mime).add(Document.COLUMN_FLAGS, flags)
            .add(Document.COLUMN_SIZE, if (dir) null else f.length()).add(Document.COLUMN_LAST_MODIFIED, f.lastModified())
    }

    companion object {
        private val ROOT = arrayOf(Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE, Root.COLUMN_SUMMARY, Root.COLUMN_FLAGS, Root.COLUMN_ICON)
        private val DOC = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_FLAGS, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)
    }
}
