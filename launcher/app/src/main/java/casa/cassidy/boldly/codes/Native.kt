package casa.cassidy.boldly.codes

// zxing-cpp, built from pinned source with Boldly's own bridge (src/main/cpp).
internal object Native {
    init { System.loadLibrary("boldlycodes") }

    // [text, format, text, format, ...] for every code on a brightness image.
    @JvmStatic external fun read(lum: ByteArray, width: Int, height: Int, stride: Int, squares: Boolean): Array<String>

    // [width, height, modules...] with 1 for dark, or null if it can't be drawn.
    @JvmStatic external fun draw(utf8: ByteArray, format: String): IntArray?
}
