package casa.cassidy.boldly

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Point
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.DocumentsContract
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.Executors

// Folder links: {"files": "Documents"} on home (or in the dock, or the hold
// menu) opens that folder in Boldly: recent files as cards, then every
// file. Android asks once per folder (a persisted tree grant); Downloads'
// top can't be granted on Android 11 and later, so it opens in Files.
class Files(private val act: HomeActivity) {
    private val look get() = act.setup.look
    private val prefs = act.getSharedPreferences("folders", android.content.Context.MODE_PRIVATE)
    private val work = Executors.newSingleThreadExecutor()
    private var waiting: String? = null

    class Doc(val uri: Uri, val name: String, val mime: String, val size: Long, val modified: Long)

    private fun dp(v: Float) = act.dp(v)
    private fun px(v: Float) = act.dp(v).toInt()
    private val card get() = if (look.dark) look.card else Color.WHITE

    fun label(path: String) = path.substringAfterLast('/')

    // Tapped on home: the folder, or the one-time OK first.
    fun open(path: String) {
        if (path.equals("Downloads", true) || path.equals("Download", true)) { system(path); return }
        val tree = prefs.getString(path, null)?.let(Uri::parse)
        if (tree != null && act.contentResolver.persistedUriPermissions.any { it.uri == tree && it.isReadPermission }) { show(path, tree); return }
        act.ask.confirm("Show ${label(path)} in Boldly?", "Android asks once. In the next screen, tap “Use this folder”, then Allow. Boldly only reads it to show your files.",
            "Continue", "Open in Files instead" to { system(path) }) { ask(path) }
    }

    private fun ask(path: String) {
        waiting = path
        val initial = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:$path")
        runCatching { act.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).putExtra(DocumentsContract.EXTRA_INITIAL_URI, initial), TREE) }
            .onFailure { system(path) }
    }

    // The answer from Android's folder picker.
    fun result(code: Int, ok: Boolean, data: Intent?): Boolean {
        if (code != TREE && code != CHOOSE) return false
        val uri = data?.data
        if (!ok || uri == null) { waiting = null; return true }
        act.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val path = if (code == CHOOSE) DocumentsContract.getTreeDocumentId(uri).substringAfter(':').ifEmpty { "Phone" } else waiting ?: return true
        prefs.edit().putString(path, uri.toString()).apply()
        waiting = null
        if (code == CHOOSE) act.addFolderLink(path) else show(path, uri)
        return true
    }

    // Add a folder (hold menu): the usual ones, or any folder.
    fun add() {
        val names = listOf("Documents", "Downloads", "Pictures", "Choose a folder…")
        act.ask.pick("Add a folder to home", names) { i ->
            if (i < 3) act.addFolderLink(names[i])
            else runCatching { act.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), CHOOSE) }
        }
    }

    private fun system(path: String) {
        val doc = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:$path")
        runCatching { act.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(doc, DocumentsContract.Document.MIME_TYPE_DIR).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
            .onFailure { runCatching { act.startActivity(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE).putExtra(DocumentsContract.EXTRA_INITIAL_URI, doc)) } }
    }

    private fun list(tree: Uri): List<Doc> {
        val kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val cols = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED)
        val out = ArrayList<Doc>()
        act.contentResolver.query(kids, cols, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val mime = c.getString(2) ?: ""
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                out += Doc(DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)), c.getString(1) ?: "", mime, c.getLong(3), c.getLong(4))
            }
        }
        return out.sortedByDescending { it.modified }
    }

    // ---- The folder screen ------------------------------------------------

    private fun show(path: String, tree: Uri) {
        val root = SwipeScrim(act) { act.arrange.closeFolder() }
        val page = FrameLayout(act).apply { isClickable = true; setBackgroundColor(look.paper) }
        act.wall?.let { w -> page.addView(ImageView(act).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setImageBitmap(w); alpha = 0.35f }, FrameLayout.LayoutParams(-1, -1)) }
        page.addView(View(act).apply { background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Wash.alpha(look.paper, 0.97f), Wash.alpha(look.paper, 0.93f), Wash.alpha(look.paper, 0.7f))) }, FrameLayout.LayoutParams(-1, -1))
        val column = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(px(20f), px(40f), px(20f), px(90f)) }
        column.addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(act).apply {
                setImageDrawable(act.getDrawable(R.drawable.g_left)?.mutate()?.apply { setTint(look.ink) }); contentDescription = "Back"
                setPadding(px(10f), px(11f), px(10f), px(11f)); setOnClickListener { act.arrange.closeFolder() }
            }, LinearLayout.LayoutParams(px(44f), px(44f)).apply { marginStart = -px(10f) })
            addView(text(label(path), 26f, look.ink, medium = true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(text("Open in Files", 14f, look.accent, medium = true).apply { setPadding(px(8f), px(10f), 0, px(10f)); setOnClickListener { system(path) } })
        })
        val body = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        column.addView(body)
        body.addView(text("Reading…", 14f, look.soft).apply { setPadding(0, px(20f), 0, 0) })
        page.addView(ScrollView(act).apply { isVerticalScrollBarEnabled = false; addView(column) }, FrameLayout.LayoutParams(-1, -1))
        page.addView(TextView(act).apply {
            text = "{ \"files\": \"$path\" }  in home.cue"; textSize = 12f; setTextColor(look.soft); typeface = Typeface.MONOSPACE
            setPadding(px(14f), px(10f), px(14f), px(10f))
            background = GradientDrawable().apply { cornerRadius = dp(16f); setColor(card) }; elevation = dp(4f)
        }, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { val m = px(20f); setMargins(m, 0, m, px(22f)) })
        root.addView(page, FrameLayout.LayoutParams(-1, -1))
        act.arrange.openSheet(root)
        work.execute {
            val docs = runCatching { list(tree) }.getOrNull()
            act.main.post { fill(body, path, docs) }
        }
    }

    private fun fill(body: LinearLayout, path: String, docs: List<Doc>?) {
        body.removeAllViews()
        if (docs == null) { body.addView(text("Boldly can't read ${label(path)} any more. Tap Open in Files, or add the folder again.", 15f, look.soft).apply { setPadding(0, px(20f), 0, 0) }); prefs.edit().remove(path).apply(); return }
        if (docs.isEmpty()) { body.addView(text("Nothing in ${label(path)} yet.", 15f, look.soft).apply { setPadding(0, px(20f), 0, 0) }); return }
        body.addView(heading("RECENT"))
        body.addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            docs.take(3).forEach { d -> addView(recentCard(d), LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = px(10f) }) }
            repeat(3 - minOf(3, docs.size)) { addView(View(act), LinearLayout.LayoutParams(0, 1, 1f)) }
        })
        body.addView(heading("ALL FILES · ${docs.size}"))
        docs.forEach { body.addView(row(it)) }
    }

    private fun recentCard(d: Doc) = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        val thumb = FrameLayout(act).apply {
            background = GradientDrawable().apply { cornerRadius = dp(16f); setColor(Wash.blend(card, look.ink, 0.04f)); setStroke(px(1f), Wash.alpha(look.ink, 0.1f)) }
            clipToOutline = true
            addView(badge(d, 44f), FrameLayout.LayoutParams(px(44f), px(44f), Gravity.CENTER))
        }
        addView(thumb, LinearLayout.LayoutParams(-1, px(118f)))
        addView(text(d.name, 13f, look.ink, medium = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, px(6f), 0, 0) })
        addView(text(DateUtils.getRelativeTimeSpanString(d.modified).toString(), 11f, look.soft))
        setOnClickListener { view(d) }
        setOnLongClickListener { hold(d, it); true }
        if (d.mime.startsWith("image/") || d.mime == "application/pdf") work.execute {
            val bmp: Bitmap? = runCatching { DocumentsContract.getDocumentThumbnail(act.contentResolver, d.uri, Point(px(200f), px(236f)), null) }.getOrNull()
            if (bmp != null) act.main.post { thumb.removeAllViews(); thumb.addView(ImageView(act).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setImageBitmap(bmp) }, FrameLayout.LayoutParams(-1, -1)) }
        }
    }

    private fun row(d: Doc) = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        minimumHeight = px(56f)
        addView(badge(d, 38f))
        addView(LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; setPadding(px(12f), 0, 0, 0)
            addView(text(d.name, 15f, look.ink, medium = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            addView(text(listOf(kind(d).first, Formatter.formatShortFileSize(act, d.size), DateUtils.getRelativeTimeSpanString(d.modified).toString()).joinToString(" · "), 12f, look.soft))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        setOnClickListener { view(d) }
        setOnLongClickListener { hold(d, it); true }
    }

    // A file's kind in words and colour, from its type.
    private fun kind(d: Doc): Pair<String, Int> = when {
        d.mime == "application/pdf" -> "PDF" to 0xFFE87968.toInt()
        d.mime.startsWith("image/") -> "Image" to 0xFFE36C8B.toInt()
        d.mime.startsWith("video/") -> "Video" to 0xFF7B5CE6.toInt()
        d.mime.startsWith("audio/") -> "Audio" to 0xFFE0A100.toInt()
        d.name.endsWith(".md") || d.mime.startsWith("text/") -> "Note" to 0xFF9560F0.toInt()
        d.mime.contains("sheet") || d.mime.contains("excel") || d.name.endsWith(".csv") -> "Sheet" to 0xFF1E9F6F.toInt()
        d.mime.contains("zip") || d.mime.contains("compressed") -> "Archive" to 0xFF6A7590.toInt()
        else -> "File" to 0xFF3D6BE0.toInt()
    }

    private fun badge(d: Doc, size: Float) = ImageView(act).apply {
        val col = kind(d).second
        setImageDrawable(act.getDrawable(R.drawable.g_file)?.mutate()?.apply { setTint(col) })
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Wash.blend(card, col, if (look.dark) 0.2f else 0.11f)); setStroke(px(1.5f), col) }
        val p = (dp(size) * 0.24f).toInt(); setPadding(p, p, p, p)
        layoutParams = LinearLayout.LayoutParams(px(size), px(size))
    }

    private fun view(d: Doc) {
        runCatching { act.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(d.uri, d.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
            .onFailure { act.notice("Nothing on this phone opens ${d.name}", null) }
    }

    private fun hold(d: Doc, v: View) {
        val loc = IntArray(2).also { v.getLocationOnScreen(it) }
        val r = Rect(loc[0] + v.width / 2, loc[1], loc[0] + v.width / 2, loc[1] + v.height)
        val agent = act.engine.store.resolve("@agent")
        val send = Intent(Intent.ACTION_SEND).setType(d.mime.ifEmpty { "*/*" }).putExtra(Intent.EXTRA_STREAM, d.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        act.menu.show(act.stage, r, d.name, listOfNotNull(
            // The default agent first, then the others that take this kind of file.
            *act.agents.taking(d.mime.ifEmpty { "*/*" }).mapIndexed { i, a -> MenuItem(if (i == 0) "Give to ${a.name}" else "or ${a.name}", act.menu.mark(R.drawable.g_spark)) { runCatching { act.startActivity(Intent(send).setPackage(a.app)) } } }.toTypedArray(),
            MenuItem("Share", act.menu.mark(R.drawable.g_share)) { runCatching { act.startActivity(Intent.createChooser(send, d.name)) } },
            MenuItem("Open with…", act.menu.mark(R.drawable.g_app)) { runCatching { act.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(d.uri, d.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), d.name)) } },
        ))
    }

    private fun text(t: String, size: Float, colour: Int, medium: Boolean = false) = TextView(act).apply {
        text = t; textSize = size; setTextColor(colour)
        if (medium) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun heading(t: String) = text(t, 11f, look.soft, medium = true).apply { letterSpacing = 0.14f; setPadding(0, px(18f), 0, px(8f)) }

    private fun theme() = if (look.dark) android.R.style.Theme_DeviceDefault_Dialog_Alert else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert

    companion object { const val TREE = 41; const val CHOOSE = 42 }
}
