package casa.cassidy.boldly.term

import android.app.Application
import java.io.File

/** Holds the running sessions for as long as the app's process lives. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        // A crash is kept, so the start page can say so next time and offer the details.
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { java.io.File(filesDir, "crash.txt").writeText("Terminal ${packageManager.getPackageInfo(packageName, 0).versionName}, Android ${android.os.Build.VERSION.RELEASE}, ${android.os.Build.MODEL}\n\n" + e.stackTraceToString()) }
            prev?.uncaughtException(t, e)
        }
        Engine.init(this)
        Bridge.start()
        History.init(this)
        Sessions.init(this)
        Sessions.prepareInBackground(this)
        Tail.writeCommands(this)
    }
}

class Session(val id: Int, val handle: Int, val place: String, val started: Long = System.currentTimeMillis(), val remote: Place? = null, val command: String = "") {
    fun send(s: String) = Native.input(handle, s.toByteArray())
    fun send(b: ByteArray) = Native.input(handle, b)
    val done get() = Native.gen(handle) < 0
    /** True once anything has been typed, so the starters can go. */
    var used = false
    /** Commands sent from the box, newest last, for up and down: kept per computer, across shells and restarts. */
    val history get() = History.of(place)
    /** Lines typed into programs that read whole lines (python's >>>), per program. */
    fun lineHistory(program: String) = History.of("$place $program")
    /** The prompt's title when a command was sent; the shell is busy until it changes. */
    var sentAt: String? = null
    val title get() = Native.title(handle)
    /** The shell is running something, so keys go straight to it. */
    val busy get() = remote != null || (sentAt != null && title.let { it == sentAt || !it.startsWith("bt ") })
    /** True while the screen is a full-screen program's own (vim, less, htop). */
    val alt get() = IntArray(7).also { Native.state(handle, it) }[6] == 1
    private var lastPrompt = ""
    /** The shell's folder, from the prompt's title (the last one, while a program sets its own). */
    val cwd: String get() {
        val t = title; if (t.startsWith("bt ")) lastPrompt = t
        return lastPrompt.split(' ', limit = 3).let { if (it.size == 3) it[2] else Sessions.home.path }
    }
    /** The folder as people say it: home, or the folder's name. */
    val where: String get() = cwd.let { if (it == Sessions.home.path) "home" else if (it.startsWith(Sessions.home.path + "/")) it.substringAfterLast('/') else it.substringAfterLast('/').ifEmpty { "/" } }
    /** The visible screen as plain text, for Share and Copy. */
    fun screenText(): String {
        val st = IntArray(7); Native.state(handle, st)
        val cols = st[1]; val buf = IntArray(cols * 4); val lines = mutableListOf<String>()
        for (y in maxOf(0, st[0] - st[2]) until st[0]) {
            val n = Native.rows(handle, y, 1, buf)
            val sb = StringBuilder()
            for (i in 0 until n) { val cp = buf[i * 4]; if (cp > 0) sb.appendCodePoint(cp) else if (cp < 0) sb.append(Native.extra(-cp - 1)) else sb.append(' ') }
            lines.add(sb.toString().trimEnd())
        }
        return lines.joinToString("\n").trim('\n')
    }
    /** The last line with text on it, for the Carry on cards. */
    fun lastLine(): String {
        val st = IntArray(7); Native.state(handle, st)
        val cols = st[1]; val buf = IntArray(cols * 4)
        for (y in st[0] - 1 downTo maxOf(0, st[0] - 200)) {
            val n = Native.rows(handle, y, 1, buf)
            val sb = StringBuilder()
            for (i in 0 until n) { val cp = buf[i * 4]; if (cp > 0) sb.appendCodePoint(cp) else if (cp < 0) sb.append(Native.extra(-cp - 1)) else sb.append(' ') }
            val t = sb.toString().trim()
            if (t.isNotEmpty()) return t
        }
        return ""
    }
}

/** Typed lines, one file each in the app's own files, newest last. */
object History {
    private const val MAX = 1000
    private lateinit var dir: File
    private val lists = mutableMapOf<String, MutableList<String>>()
    private val files = java.util.IdentityHashMap<MutableList<String>, File>()

    fun init(app: Application) { dir = File(app.filesDir, "history").apply { mkdirs() } }

    fun of(name: String) = lists.getOrPut(name) {
        val f = File(dir, name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "shell" })
        (if (f.exists()) f.readLines().takeLast(MAX).toMutableList() else mutableListOf()).also { files[it] = f }
    }

    fun add(list: MutableList<String>, line: String) {
        if (list.lastOrNull() == line || '\n' in line) return
        list.add(line)
        if (list.size > MAX) list.subList(0, list.size - MAX).clear()
        files[list]?.writeText(list.joinToString("\n", postfix = "\n"))
    }
}

object Sessions {
    lateinit var home: File
    private lateinit var tmp: File
    private lateinit var bin: File
    val all = mutableListOf<Session>()
    private var next = 0

    /** Dark look when the shell started: programs read it from COLORFGBG. */
    var dark = false
    fun init(app: Application) {
        dark = Look.of(app).dark
        home = File(File(app.filesDir, "home").apply { mkdirs() }.canonicalPath)
        tmp = app.cacheDir
        // The boldly command lives in the APK's native libs (the only place Android lets an
        // app run its own programs from); a link in ~/.bin puts it on PATH.
        bin = File(home, ".bin").apply { mkdirs() }
        val libs = app.applicationInfo.nativeLibraryDir
        fun link(at: File, lib: String) {
            at.parentFile?.mkdirs(); at.delete()
            runCatching { java.nio.file.Files.createSymbolicLink(at.toPath(), File(libs, lib).toPath()) }
        }
        link(File(bin, "boldly"), "libboldlycli.so")
        // git and vim, built in (pkgs/build.sh). git finds its helpers in its own exec path.
        link(File(bin, "git"), "libgit.so"); link(File(bin, "vim"), "libvim.so"); link(File(bin, "vi"), "libvim.so")
        link(File(bin, "curl"), "libcurl.so")
        // curl finds this phone's certificates (they moved in Android 14); a .curlrc someone writes wins.
        File(home, ".curlrc").takeUnless { it.exists() }?.writeText("capath = \"$certs\"\n")
        gitExec = File(home, ".local/libexec/git-core")
        link(File(gitExec, "git"), "libgit.so")
        link(File(gitExec, "git-remote-http"), "libgitremotehttp.so"); link(File(gitExec, "git-remote-https"), "libgitremotehttp.so")
        // vim's runtime and the licences come as assets; copied once per app version.
        vimRuntime = File(home, ".local/share/vim")
        val stamp = File(home, ".local/share/.pkgs-" + app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime)
        if (!stamp.exists()) {
            vimRuntime.deleteRecursively()
            copyAssets(app, "pkgs/vim", vimRuntime)
            copyAssets(app, "pkgs/licences", File(home, ".licences").apply { deleteRecursively() })
            File(home, ".local/share").listFiles()?.filter { it.name.startsWith(".pkgs-") }?.forEach { it.delete() }
            stamp.parentFile?.mkdirs(); stamp.createNewFile()
        }
        // vim's defaults for a phone, read before ~/.vimrc, so his own settings win.
        vimSys = File(home, ".local/share/vimsys").apply { mkdirs() }
        app.assets.open("pkgs/vimrc").use { i -> File(vimSys, "vimrc").outputStream().use { i.copyTo(it) } }
        File(home, ".vimrc").let { f ->
            val old = "\" Your vim settings. Change them here; Terminal shows the keys for each mode above the keyboard.\nsource \$VIMRUNTIME/defaults.vim\n"
            if (!f.exists() || f.readText() == old) f.writeText("\" Your own vim settings: they win over Terminal's (in ~/.local/share/vimsys/vimrc).\n")
        }
        // WebAssembly packages (packages/build.sh): copied once per app version; each
        // command is a link to the one pkg program, which runs it in wazero with only
        // what its manifest allows.
        packages = File(home, ".local/packages")
        wasmCache = File(app.noBackupFilesDir, "wasm")
        val pstamp = File(packages, ".v" + app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime)
        if (!pstamp.exists()) {
            packages.deleteRecursively()
            copyAssets(app, "packages", packages)
            packages.mkdirs(); pstamp.createNewFile()
            prepareLater = true
        }
        link(File(bin, "pkg"), "libboldlypkg.so")
        packages.listFiles()?.forEach { dir ->
            runCatching {
                val cmds = org.json.JSONObject(File(dir, "package.json").readText()).getJSONObject("commands")
                cmds.keys().forEach { link(File(bin, it), "libboldlypkg.so") }
            }
        }
        // The prompt is just a green $. The title carries a fresh number at every prompt,
        // so the app knows the shell is waiting, and the folder, which the header shows.
        File(home, ".mkshrc").writeText(
            """
            |bt_p() {
            |  printf '\001\033]0;bt %s %s\007\001\033[32m\001$\001\033[0m\001 ' "${'$'}RANDOM" "${'$'}PWD"
            |}
            |PS1=${'$'}'\1\r''${'$'}(bt_p)'
            |set -o emacs
            |HISTFILE="${'$'}HOME/.mksh_history"; HISTSIZE=2000
            |alias ls='ls --color=auto'
            |. "${'$'}HOME/.places.sh" 2>/dev/null
            |what() { fold -s -w "${'$'}{COLUMNS:-40}" "${'$'}HOME/.what${'$'}{1:+-${'$'}1}"; }
            |case ${'$'}- in *i*)
            |  printf '\033[2mYour phone\047s shell.\033[0m\n'
            |;; esac
            |""".trimMargin()
        )
        val b = "\u001b[1m"; val g = "\u001b[32m"; val d = "\u001b[2m"; val o = "\u001b[0m"
        File(home, ".what").writeText("""
            |${b}Your phone's shell.$o Some things to try:
            |${g}boldly$o what this phone can do
            |${g}vim notes.md$o write something
            |${g}git clone <url>$o get a project
            |${g}boldly plugin new hello$o add a capability
            |${g}cd phone$o your phone's files
            |${g}rg, jq, python$o search, JSON, Python
            |${g}mac claude$o Claude on your computer
            |${d}More: the grid button by send.$o
            |""".trimMargin())
        File(home, ".what-claude").writeText("""
            |Claude Code runs on your computer; this shell opens it there.
            |${d}Tap Claude Code above the keyboard to set it up.$o
            |""".trimMargin())
    }

    private lateinit var gitExec: File
    private lateinit var packages: File
    private lateinit var wasmCache: File
    private var prepareLater = false

    /** After an update, compile the packages in the background (pkg prepare, on low priority),
     *  so even Python's first start is quick. A command started meanwhile waits for it. */
    fun prepareInBackground(app: Application) {
        if (!prepareLater) return
        prepareLater = false
        Thread {
            runCatching {
                val pb = ProcessBuilder(File(app.applicationInfo.nativeLibraryDir, "libboldlypkg.so").path, "prepare")
                env().forEach { kv -> kv.split("=", limit = 2).let { if (it.size == 2) pb.environment()[it[0]] = it[1] } }
                pb.directory(home).redirectErrorStream(true).start().apply { inputStream.readBytes(); waitFor() }
            }
        }.apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }
    private lateinit var vimRuntime: File
    private lateinit var vimSys: File

    private fun copyAssets(app: Application, from: String, to: File) {
        val names = app.assets.list(from).orEmpty()
        if (names.isEmpty()) { to.parentFile?.mkdirs(); app.assets.open(from).use { i -> to.outputStream().use { i.copyTo(it) } }; return }
        to.mkdirs()
        names.forEach { copyAssets(app, "$from/$it", File(to, it)) }
    }

    /** Android 14+ keeps its certificates in the Conscrypt module; older versions in /system. */
    private val certs get() = File("/apex/com.android.conscrypt/cacerts").takeIf { it.isDirectory }?.path ?: "/system/etc/security/cacerts"

    fun get(id: Int) = all.firstOrNull { it.id == id }

    /** Starts the phone's own shell. */
    /** The phone shell's environment, for the shell and for plugin scripts. */
    fun env() = listOf(
        "HOME=${home.path}", "TMPDIR=${tmp.path}", "TERM=xterm-256color", "COLORTERM=truecolor", "COLORFGBG=${if (dark) "15;0" else "0;15"}",
        "LANG=en_US.UTF-8", "ENV=${home.path}/.mkshrc", "BOLDLY_SOCK=${Bridge.name}",
        "PATH=${bin.path}:/product/bin:/apex/com.android.runtime/bin:/apex/com.android.art/bin:/system_ext/bin:/system/bin:/system/xbin:/odm/bin:/vendor/bin:/vendor/xbin",
        "ANDROID_DATA=/data", "ANDROID_ROOT=/system",
        "EDITOR=vim", "VISUAL=vim", "VIMRUNTIME=${vimRuntime.path}", "VIM=${vimSys.path}", "GIT_EXEC_PATH=${gitExec.path}",
        "BOLDLY_PACKAGES=${packages.path}", "BOLDLY_WASM_CACHE=${wasmCache.path}",
        "GIT_SSL_CAPATH=$certs", "GIT_CONFIG_NOSYSTEM=1", "GIT_PAGER=cat",
        // No templates ship with git here; an empty folder keeps git init from warning.
        "GIT_TEMPLATE_DIR=${File(home, ".local/share/git-core/templates").apply { mkdirs() }.path}",
    )

    fun openPhone(cols: Int = 80, rows: Int = 24): Session? {
        val env = env().joinToString("\n")
        val h = Native.open(cols, rows, "/system/bin/sh\n-i", env, home.path)
        if (h < 0) return null
        return Session(++next, h, "This phone").also { all.add(0, it) }
    }

    /**
     * A shell on another computer. Blocks while connecting, so call it off the main
     * thread. Returns the session, or the reason it failed.
     */
    fun openPlace(p: Place, command: String = "", cols: Int = 80, rows: Int = 24): Pair<Session?, String> {
        val h = Tail.watching { Native.openSSH(cols, rows, p.host, p.port, p.user, Ident.line(), p.hostKey, command) }
        if (h < 0) return null to Native.error()
        return Session(++next, h, p.name, remote = p, command = command).also { all.add(0, it) } to ""
    }

    /** One command on a computer, no terminal: exit code and output, or null (see Native.error). */
    fun run(p: Place, command: String): Pair<Int, String>? {
        val b = Tail.watching { Native.runSSH(p.host, p.port, p.user, Ident.line(), p.hostKey, command) } ?: return null
        val s = String(b, Charsets.UTF_8)
        return s.substringBefore('\n').toInt() to s.substringAfter('\n')
    }

    /**
     * Reaches a computer the way every screen should: on the tailnet the
     * first key is trusted (Tailscale already proved which machine it is) and
     * kept. Returns the place as saved and the session, or the error.
     */
    fun reach(c: android.content.Context, p: Place, command: String = "", cols: Int = 80, rows: Int = 24): Triple<Place, Session?, String> {
        val (s, err) = openPlace(p, command, cols, rows)
        if (s != null || !err.startsWith("unknown ") || p.hostKey.isNotEmpty() || !Tail.tailnet(p.host)) return Triple(p, s, err)
        val trusted = p.copy(hostKey = err.removePrefix("unknown "))
        if (Places.get(c, p.id) != null) Places.put(c, trusted)
        val (s2, err2) = openPlace(trusted, command, cols, rows)
        return Triple(trusted, s2, err2)
    }

    fun close(s: Session) { Native.close(s.handle); all.remove(s) }

    fun prune() { all.filter { it.done }.forEach { close(it) } }
}
