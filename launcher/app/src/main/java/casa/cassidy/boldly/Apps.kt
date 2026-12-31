package casa.cassidy.boldly

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.provider.MediaStore
import android.provider.Settings
import java.io.File
import java.text.Collator
import java.util.concurrent.Executors

// One launchable activity. key is stable across starts and is what icons
// are cached under.
class App(val pkg: String, val cls: String, val label: String, val user: UserHandle, val version: Long, val glyph: String = "") {
    val component get() = ComponentName(pkg, cls)
    // An app made from files (apps/<cls>/), not an installed package.
    val made get() = pkg == MADE || pkg == YOURS || pkg == TOOL
    // One of Boldly's own places shown as an app (the Playground).
    val tool get() = pkg == TOOL
    // One of yours the person showed in All apps (home.json "allApps").
    val routine get() = pkg == YOURS
    val key = if (user == Process.myUserHandle()) "$pkg/$cls" else "$pkg/$cls#${user.hashCode()}"
}

// The apps on the phone. The list from the last start is read from disk
// first, so home and All apps can draw at once; the real list follows a
// moment later and replaces it only if something changed.
const val MADE = "boldly.view"
const val YOURS = "boldly.routine"
const val TOOL = "boldly.tool"

class AppStore(private val context: Context) {
    private val launcher = context.getSystemService(LauncherApps::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "boldly-apps").apply { priority = Thread.NORM_PRIORITY - 1 } }
    private val cache = File(context.filesDir, "apps.cache")
    private val listeners = mutableListOf<(List<App>) -> Unit>()

    var apps: List<App> = emptyList()
        private set

    // Apps made from files (apps/<name>/), shown in All apps beside
    // installed ones; on home and the dock they are {"view": name}.
    @Volatile var made: List<App> = emptyList()
        private set

    // Yours shown in All apps, from HomeActivity (it knows the engine).
    var yours: () -> List<App> = { emptyList() }

    fun refreshMade() {
        made = listOf(App(TOOL, "playground", "Playground", Process.myUserHandle(), 1L, "playground")) + runCatching { yours() }.getOrDefault(emptyList()) + runCatching { casa.cassidy.boldly.kit.AppView.list(context) }.getOrDefault(emptyList()).map { o ->
            val n = o.optString("name")
            val v = casa.cassidy.boldly.kit.AppView.part(File(context.getExternalFilesDir(null) ?: context.filesDir, "boldly/apps/$n"), "app")?.lastModified() ?: 0L
            App(MADE, n, o.optString("title", n), Process.myUserHandle(), v, o.optString("glyph", "routine"))
        }
    }

    fun made(name: String) = made.firstOrNull { it.cls == name && !it.routine && !it.tool }

    // A home.json or dock.json item as an app: a package name, a role, or {"view": name}.
    fun of(item: Any?): App? = when (item) {
        is String -> resolve(item)
        is org.json.JSONObject -> item.optString("view").takeIf { it.isNotEmpty() && item.length() <= 2 }?.let(::made)
            ?: item.optString("routine").takeIf { it.isNotEmpty() }?.let { n -> made.firstOrNull { it.routine && it.cls == n } }
            ?: item.optString("tool").takeIf { it.isNotEmpty() }?.let { n -> made.firstOrNull { it.tool && it.cls == n } }
        else -> null
    }

    // What goes in home.json or dock.json for an app.
    fun raw(app: App): Any = when {
        app.routine -> org.json.JSONObject().put("routine", app.cls)
        app.tool -> org.json.JSONObject().put("tool", app.cls)
        app.made -> org.json.JSONObject().put("view", app.cls)
        else -> app.pkg
    }

    fun listen(l: (List<App>) -> Unit) { listeners += l }

    // Reads the cached list on the calling thread (a few kB) and starts the
    // real query in the background.
    // Only the cached list, for a quick look from another screen.
    fun peek() { apps = readCache() }

    fun start() {
        apps = readCache()
        refresh()
        launcher.registerCallback(object : LauncherApps.Callback() {
            override fun onPackageRemoved(p: String, u: UserHandle) = refresh()
            override fun onPackageAdded(p: String, u: UserHandle) = refresh()
            override fun onPackageChanged(p: String, u: UserHandle) = refresh()
            override fun onPackagesAvailable(p: Array<out String>, u: UserHandle, r: Boolean) = refresh()
            override fun onPackagesUnavailable(p: Array<out String>, u: UserHandle, r: Boolean) = refresh()
        }, main)
    }

    fun refresh() = worker.execute {
        val fresh = query()
        if (fresh.map { it.key + it.label + it.version } == apps.map { it.key + it.label + it.version }) return@execute
        writeCache(fresh)
        main.post {
            roleCache.clear()
            apps = fresh
            listeners.forEach { it(fresh) }
        }
    }

    private fun query(): List<App> {
        val users = context.getSystemService(UserManager::class.java).userProfiles
        val collator = Collator.getInstance().apply { strength = Collator.PRIMARY }
        return users.flatMap { user ->
            launcher.getActivityList(null, user).filter { it.componentName.packageName != context.packageName }.map {
                App(it.componentName.packageName, it.componentName.className, it.label.toString().trim(), user,
                    runCatching { context.packageManager.getPackageInfo(it.componentName.packageName, 0).longVersionCode }.getOrDefault(0))
            }
        }.sortedWith { a, b -> collator.compare(a.label, b.label) }
    }

    private fun readCache(): List<App> {
        val me = Process.myUserHandle()
        return runCatching {
            cache.readLines().mapNotNull { line ->
                val f = line.split('\t')
                if (f.size != 4) null else App(f[0], f[1], f[2], me, f[3].toLong())
            }
        }.getOrDefault(emptyList())
    }

    // Only the phone's own profile is cached; work apps arrive with the query.
    private fun writeCache(list: List<App>) {
        val me = Process.myUserHandle()
        val tmp = File(cache.path + ".tmp")
        tmp.writeText(list.filter { it.user == me }.joinToString("\n") { "${it.pkg}\t${it.cls}\t${it.label.replace('\t', ' ')}\t${it.version}" })
        tmp.renameTo(cache)
    }

    fun find(pkg: String) = apps.firstOrNull { it.pkg == pkg && it.user == Process.myUserHandle() }

    // "@phone" and the other roles: whichever app the phone uses for it.
    private val roleCache = HashMap<String, App?>()

    fun resolve(name: String): App? {
        if (!name.startsWith("@")) return find(name)
        // The agent follows agents.json's default, read fresh each time.
        if (name == "@agent") Agents(context).default()?.let { find(it.app) }?.let { return it }
        // Maps follows maps.cue's default the same way.
        if (name == "@maps") Maps(context).default()?.let { find(it.pkg) }?.let { return it }
        return roleCache.getOrPut(name) { role(name) }
    }

    private fun role(name: String): App? {
        KNOWN[name.drop(1)]?.let { known -> return known.firstNotNullOfOrNull(::find) }
        val intent = ROLES[name.drop(1)] ?: return null
        val pm = context.packageManager
        val pkg = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
            ?.takeIf { it != "android" && find(it) != null }
            ?: pm.queryIntentActivities(intent, 0).map { it.activityInfo.packageName }.firstOrNull { find(it) != null }
        return pkg?.let(::find)
    }

    fun roles() = (ROLES.keys + KNOWN.keys).associateWith { resolve("@$it")?.pkg }

    companion object {
        // Roles Android has no intent for: the first of these that's installed.
        val KNOWN = mapOf(
            "agent" to listOf("com.anthropic.claude", "com.openai.chatgpt", "com.google.android.apps.bard", "ai.perplexity.app.android", "com.microsoft.copilot"),
            "terminal" to listOf("casa.cassidy.boldly.term", "com.termux", "org.connectbot", "com.offsec.nhterm", "jackpal.androidterm"),
            "editor" to listOf("com.foxdebug.acode", "com.foxdebug.acodefree", "com.rhmsoft.edit", "com.termux"),
            "notes" to listOf("md.obsidian", "net.cozic.joplin", "org.qosp.notes", "com.orgzly", "com.google.android.keep", "com.samsung.android.app.notes"),
        )

        val ROLES = mapOf(
            "phone" to Intent(Intent.ACTION_DIAL),
            "messages" to Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")),
            "camera" to Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
            "browser" to Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")),
            "email" to Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")),
            "maps" to Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0")),
            "music" to Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC),
            "calendar" to Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR),
            "settings" to Intent(Settings.ACTION_SETTINGS),
        )
    }
}
