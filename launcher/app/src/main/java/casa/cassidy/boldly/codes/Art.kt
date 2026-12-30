package casa.cassidy.boldly.codes

import android.graphics.Bitmap
import android.graphics.Color

// A saved code drawn back sharp for a scanner: black on white, every module
// a whole number of pixels, with a quiet margin. Formats are zxing-cpp's
// names ("QRCode", "EAN13", "Aztec"); "QR_CODE" or "ean-13" are read too.
object Art {
    private val SQUARE = setOf("QRCode", "QRCodeModel2", "MicroQRCode", "RMQRCode", "Aztec", "AztecCode", "DataMatrix", "MaxiCode")
    private val STACKED = setOf("PDF417", "CompactPDF417", "MicroPDF417", "DataBarStk", "DataBarStkOmni", "DataBarExpStk")

    fun square(format: String) = format in SQUARE

    // The names a code's kind may be given by ("QR_CODE", "ean-13", "code 128"), as the reader names them.
    private val NAMES = listOf("QRCode", "QRCodeModel2", "MicroQRCode", "RMQRCode", "Aztec", "DataMatrix", "PDF417", "MaxiCode", "EAN13", "EAN8",
        "UPCA", "UPCE", "ISBN", "Code128", "Code39", "Code93", "Codabar", "ITF", "ITF14", "DataBar", "DataBarExp", "DataBarLtd")
    private val ALIASES = mapOf("qr" to "QRCode", "ean" to "EAN13", "upc" to "UPCA", "barcode" to "Code128", "pdf" to "PDF417")
    fun name(format: String): String {
        val k = format.lowercase().filter { it.isLetterOrDigit() }
        return NAMES.firstOrNull { it.lowercase() == k } ?: ALIASES[k] ?: format
    }

    class Modules(val width: Int, val height: Int, private val bits: IntArray) {
        fun dark(x: Int, y: Int) = bits[2 + y * width + x] == 1
    }

    fun modules(text: String, format: String): Modules? = runCatching {
        Native.draw(text.toByteArray(Charsets.UTF_8), format)?.let { Modules(it[0], it[1], it) }
    }.getOrNull()?.takeIf { it.width > 0 && it.height > 0 }

    fun drawable(text: String, format: String) = modules(text, format) != null

    fun kind(format: String) = when {
        format.startsWith("QRCode") || format == "MicroQRCode" || format == "RMQRCode" -> "QR code"
        format.startsWith("Aztec") -> "Aztec code"
        format == "DataMatrix" -> "Data Matrix"
        format.contains("PDF417") -> "PDF417"
        else -> "Barcode"
    }

    // A colour for a code with none of its own, the same for the same name.
    private val HUES = listOf("#E0603A", "#1F8FC4", "#1E9F6F", "#7B5CE6", "#C2408E", "#E0A100", "#3D6BE0", "#0E9AA7")
    fun hue(name: String) = HUES[Math.floorMod(name.lowercase().hashCode(), HUES.size)]

    // At most w by h pixels. Null when the text can't be this kind of code.
    fun draw(text: String, format: String, w: Int, h: Int): Bitmap? {
        val m = modules(text, format) ?: return null
        // A barcode comes back as one row; draw it tall.
        val oneRow = m.height == 1
        val quiet = if (square(format) || format in STACKED) 4 else 10
        val cols = m.width + quiet * 2
        val unit = maxOf(1, w / cols)
        if (oneRow) {
            val barH = minOf(h, maxOf(unit * 40, w / 3))
            val bmp = Bitmap.createBitmap(cols * unit, barH, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
            val px = IntArray(unit * barH) { Color.BLACK }
            for (x in 0 until m.width) if (m.dark(x, 0)) bmp.setPixels(px, 0, unit, (x + quiet) * unit, 0, unit, barH)
            return bmp
        }
        // Stacked codes have wide, flat modules; PDF417 rows are three modules tall.
        val rowsQuiet = if (square(format)) quiet else 2
        val rows = m.height + rowsQuiet * 2
        val u = maxOf(1, minOf(unit, h / rows))
        val bmp = Bitmap.createBitmap(cols * u, rows * u, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val px = IntArray(u * u) { Color.BLACK }
        for (y in 0 until m.height) for (x in 0 until m.width) if (m.dark(x, y)) bmp.setPixels(px, 0, u, (x + quiet) * u, (y + rowsQuiet) * u, u, u)
        return bmp
    }
}
