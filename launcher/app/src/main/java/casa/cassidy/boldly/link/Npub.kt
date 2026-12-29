package casa.cassidy.boldly.link

// A key as Nostr apps show it (NIP-19 npub, bech32), and the short form
// anypath and ekho show beside it, so both screens can be compared by eye.
object Npub {
    private const val CHARS = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"
    private val GEN = intArrayOf(0x3b6a57b2, 0x26508e6d, 0x1ea119fa, 0x3d4233dd, 0x2a1462b3)

    fun of(hex: String): String {
        val data = convert(Hex.bytes(hex))
        val hrp = "npub"
        val values = expand(hrp) + data + IntArray(6)
        val mod = polymod(values) xor 1
        val sum = IntArray(6) { (mod shr (5 * (5 - it))) and 31 }
        return hrp + "1" + (data + sum).joinToString("") { CHARS[it].toString() }
    }

    // anypath's shortKey: the first 12 letters, an ellipsis, the last 6.
    fun short(hex: String): String = of(hex).let { it.take(12) + "…" + it.takeLast(6) }

    private fun convert(bytes: ByteArray): IntArray {
        val out = ArrayList<Int>()
        var acc = 0
        var bits = 0
        for (b in bytes) {
            acc = (acc shl 8) or (b.toInt() and 0xff)
            bits += 8
            while (bits >= 5) { bits -= 5; out += (acc shr bits) and 31 }
        }
        if (bits > 0) out += (acc shl (5 - bits)) and 31
        return out.toIntArray()
    }

    private fun expand(hrp: String) = hrp.map { it.code shr 5 }.toIntArray() + 0 + hrp.map { it.code and 31 }.toIntArray()

    private fun polymod(values: IntArray): Int {
        var chk = 1
        for (v in values) {
            val top = chk ushr 25
            chk = ((chk and 0x1ffffff) shl 5) xor v
            for (i in 0 until 5) if ((top shr i) and 1 == 1) chk = chk xor GEN[i]
        }
        return chk
    }
}
