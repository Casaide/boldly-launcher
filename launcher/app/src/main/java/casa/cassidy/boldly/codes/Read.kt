package casa.cassidy.boldly.codes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri

// Finding a code on a picture or a camera frame. A card often has a QR code
// and a small barcode: the QR code is the one meant, so square codes win
// over barcodes found beside them.
object Read {
    class Found(val text: String, val format: String)

    private fun all(lum: ByteArray, w: Int, h: Int, stride: Int, squares: Boolean): List<Found> = runCatching {
        val a = Native.read(lum, w, h, stride, squares)
        (0 until a.size / 2).map { Found(a[it * 2], a[it * 2 + 1]) }
    }.getOrDefault(emptyList())

    // Square codes only: quick, for every camera frame.
    fun square(lum: ByteArray, w: Int, h: Int, stride: Int) = all(lum, w, h, stride, true).firstOrNull()

    // Any kind, square ones first. Bars on their side are read too.
    fun any(lum: ByteArray, w: Int, h: Int, stride: Int): Found? = all(lum, w, h, stride, false).let { f -> f.firstOrNull { Art.square(it.format) } ?: f.firstOrNull() }

    class Picture(val found: Found?, val colour: String)

    // A screenshot or photo: the code on it, and the card's own colour.
    fun picture(context: Context, uri: Uri): Picture {
        val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = 2000f / maxOf(info.size.width, info.size.height)
            if (scale < 1) d.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
        }.copy(Bitmap.Config.ARGB_8888, false)
        val px = IntArray(bmp.width * bmp.height).also { bmp.getPixels(it, 0, bmp.width, 0, 0, bmp.width, bmp.height) }
        val lum = ByteArray(px.size) { i -> val c = px[i]; ((Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000).toByte() }
        return Picture(any(lum, bmp.width, bmp.height, bmp.width), tint(px))
    }

    // The commonest strong colour: a card's brand colour, not the white
    // around the code or the grey of the phone's bars.
    fun tint(px: IntArray): String {
        val buckets = HashMap<Int, IntArray>()
        val hsv = FloatArray(3)
        val step = maxOf(1, px.size / 40_000)
        for (i in px.indices step step) {
            val c = px[i]
            Color.colorToHSV(c, hsv)
            if (hsv[1] < .35f || hsv[2] < .35f) continue
            val b = buckets.getOrPut((hsv[0] / 15).toInt()) { IntArray(4) }
            b[0]++; b[1] += Color.red(c); b[2] += Color.green(c); b[3] += Color.blue(c)
        }
        val best = buckets.values.maxByOrNull { it[0] } ?: return ""
        if (best[0] < 200 / step) return ""
        return String.format("#%02x%02x%02x", best[1] / best[0], best[2] / best[0], best[3] / best[0])
    }
}
