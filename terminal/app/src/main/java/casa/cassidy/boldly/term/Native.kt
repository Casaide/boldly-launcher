package casa.cassidy.boldly.term

/** The Go terminal core (core/), over JNI. */
object Native {
    init { System.loadLibrary("boldlyterm") }

    /** argv and env are newline-separated. Returns a handle, or -1. */
    @JvmStatic external fun open(cols: Int, rows: Int, argv: String, env: String, dir: String): Int
    @JvmStatic external fun input(h: Int, bytes: ByteArray)
    @JvmStatic external fun resize(h: Int, cols: Int, rows: Int)
    /** Change counter; negative (-g-1) once the program has exited. */
    @JvmStatic external fun gen(h: Int): Long
    /** lines, cols, rows, cursor x, cursor y (in lines), cursor visible, alt screen. */
    @JvmStatic external fun state(h: Int, out: IntArray)
    /** 4 ints a cell: code point (or -1-i, see extra), fg, bg, attrs | width shl 8. */
    @JvmStatic external fun rows(h: Int, from: Int, count: Int, out: IntArray): Int
    @JvmStatic external fun extra(i: Int): String
    @JvmStatic external fun title(h: Int): String
    @JvmStatic external fun close(h: Int)
    /** A shell (or command, if not empty) on another computer. -1 on failure; see error(). */
    @JvmStatic external fun openSSH(cols: Int, rows: Int, host: String, port: Int, user: String, pub: String, hostKey: String, command: String): Int
    /** Why the last openSSH failed; "unknown <fingerprint>" for a computer not yet trusted. */
    @JvmStatic external fun error(): String
    /** What a computer said before letting the phone in (taken once), such as a Tailscale check link. */
    @JvmStatic external fun banner(): String
    /** One command with no terminal: "code\noutput", or null (see error()). */
    @JvmStatic external fun runSSH(host: String, port: Int, user: String, pub: String, hostKey: String, command: String): ByteArray?
    /** Called by the Go core to sign with the phone's key. */
    @JvmStatic fun sign(data: ByteArray): ByteArray = Ident.sign(data)
}
