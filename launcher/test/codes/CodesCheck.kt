package casa.cassidy.boldly.codes

private var failed = 0
private fun check(what: String, ok: Boolean, got: Any? = null) {
    if (!ok) { failed++; println("FAIL $what${if (got != null) ": got $got" else ""}") }
}

// A drawn code as a picture: each module 4 pixels, a white margin around.
private fun picture(m: IntArray, rowsTall: Int): Triple<ByteArray, Int, Int> {
    val w = m[0]; val h = m[1]; val u = 4; val q = 12
    val oneRow = h == 1
    val ph = if (oneRow) rowsTall else h
    val pw = (w + q * 2) * u; val pht = (ph + q * 2) * u
    val px = ByteArray(pw * pht) { 0xFF.toByte() }
    for (y in 0 until ph) for (x in 0 until w) if (m[2 + (if (oneRow) 0 else y) * w + x] == 1)
        for (dy in 0 until u) for (dx in 0 until u) px[((y + q) * u + dy) * pw + (x + q) * u + dx] = 0
    return Triple(px, pw, pht)
}

private fun roundTrip(text: String, format: String, expect: String = format, reads: String = text) {
    val m = Native.draw(text.toByteArray(), format)
    check("$format draws", m != null && m[0] > 0)
    if (m == null) return
    val (px, w, h) = picture(m, 40)
    val got = Native.read(px, w, h, w, false)
    check("$format reads back", got.size >= 2 && got[0] == reads && got[1] == expect, got.toList())
}

fun main() {
    // Every kind Boldly offers to save, drawn and read back the same.
    roundTrip("https://example.com/card/12345", "QRCode")
    roundTrip("WIFI:T:WPA;S:Home;P:secret;;", "QRCode")
    roundTrip("Café ☕ grüße", "QRCode")
    roundTrip("M1DOE/JANE EABC123 SOFLHRBA 0123 365Y012A0001 100", "Aztec")
    roundTrip("TICKET-2026-0042", "DataMatrix")
    roundTrip("PASS 0042 ROW 7 SEAT 12", "PDF417")
    roundTrip("4006381333931", "EAN13")
    roundTrip("96385074", "EAN8")
    // A UPC-A is an EAN-13 starting with 0, and reads back as one: the same bars.
    roundTrip("036000291452", "UPCA", expect = "EAN13", reads = "0036000291452")
    roundTrip("CARD-778812", "Code128")
    roundTrip("CODE39", "Code39")
    roundTrip("12345678", "ITF")
    roundTrip("A40156B", "Codabar")
    // Names other tools use for the same kinds.
    check("QR_CODE is QR", Native.draw("x".toByteArray(), "QR_CODE") != null)
    check("ean-13 is EAN-13", Native.draw("4006381333931".toByteArray(), "ean-13") != null)
    check("unknown kind draws nothing", Native.draw("x".toByteArray(), "Nonsense") == null)
    check("a bad EAN draws nothing", Native.draw("12".toByteArray(), "EAN13") == null)

    // A card with a QR code and a barcode beside it: both found, so the QR code can win.
    val qr = Native.draw("https://example.com/member/9".toByteArray(), "QRCode")!!
    val bar = Native.draw("4006381333931".toByteArray(), "EAN13")!!
    val (a, aw, ah) = picture(qr, 0); val (b, bw, bh) = picture(bar, 40)
    val w = aw + bw; val h = maxOf(ah, bh)
    val card = ByteArray(w * h) { 0xFF.toByte() }
    for (y in 0 until ah) System.arraycopy(a, y * aw, card, y * w, aw)
    for (y in 0 until bh) System.arraycopy(b, y * bw, card, y * w + aw, bw)
    val both = Native.read(card, w, h, w, false).toList().chunked(2).map { it[1] }
    check("card: both codes found", "QRCode" in both && "EAN13" in both, both)
    val squares = Native.read(card, w, h, w, true).toList().chunked(2).map { it[1] }
    check("card: squares only finds the QR code", squares == listOf("QRCode"), squares)
    check("blank picture finds nothing", Native.read(ByteArray(100 * 100) { -1 }, 100, 100, 100, false).isEmpty())

    // What a code says, in a line.
    check("link", What.of("https://www.example.com/a?b").line == "Link · example.com", What.of("https://www.example.com/a?b").line)
    val wifi = What.of("WIFI:T:WPA;S:My\\;Home;P:pa\\:ss;H:true;;")
    check("wifi line hides password", wifi.line == "Wi-Fi · My;Home", wifi.line)
    check("wifi parsed", wifi.wifi?.password == "pa:ss" && wifi.wifi?.security == "WPA" && wifi.wifi?.hidden == true)
    check("open wifi", What.of("WIFI:S:Cafe;;").wifi?.security == "nopass")
    check("number", What.of("4006 3813 3393 1").line == "Number ending 3931", What.of("4006 3813 3393 1").line)
    check("contact", What.of("BEGIN:VCARD\nFN:Ana Petrova\nEND:VCARD").line == "Contact · Ana Petrova")
    check("long text", What.of("x".repeat(60)).line.length == 40)
    check("names tidy", Names.tidy("  World  Coffee. ") == "World Coffee")

    if (failed > 0) { println("$failed failed"); kotlin.system.exitProcess(1) }
    println("codes: all passed")
}
