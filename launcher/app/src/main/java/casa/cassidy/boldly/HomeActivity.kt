package casa.cassidy.boldly

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ScrollView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import org.json.JSONArray
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs

// Boldly's one screen. Layers, bottom to top: the Strands background, home,
// the All apps sheet (one solid colour, waiting just below the screen with
// its rows already recorded), and the frame-time readout.
class HomeActivity : Activity() {
    lateinit var store: AppStore
    lateinit var icons: IconStore
    lateinit var folder: Folder
    lateinit var setup: Setup
    lateinit var stage: Stage
    private lateinit var background: StrandsView
    private lateinit var home: HomeView
    private lateinit var sheet: FrameLayout
    private lateinit var scroll: ScrollView
    private lateinit var allApps: AllApps
    private lateinit var all: AppGridView
    private lateinit var rail: LetterRail
    private lateinit var usage: Usage
    private lateinit var moment: Moment
    private lateinit var widgets: Widgets
    private lateinit var render: WidgetRender
    lateinit var pages: Pages
    var wall: Bitmap? = null
        private set
    private var resumed = false
    private var unlocked = 0L
    private lateinit var meter: FrameMeter
    lateinit var menu: HoldMenu
    lateinit var arrange: Arrange
    val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val prefs by lazy { getSharedPreferences("boldly", MODE_PRIVATE) }
    private val ease = PathInterpolator(0.2f, 0f, 0f, 1f)
    private var open = false
    // True while the sheet animates to open or closed.
    private var sheetMoving = false
    private var back: Any? = null

    // Safe start: if home closed unexpectedly twice soon after opening, it
    // opens plain (clock, dock, All apps) and offers to undo the last change.
    var safe = false
        private set

    private fun safeStart() {
        val p = getSharedPreferences("start", MODE_PRIVATE)
        val crashed = if (p.getBoolean("opening", false)) p.getInt("crashed", 0) + 1 else 0
        safe = crashed >= 2
        p.edit().putBoolean("opening", true).putInt("crashed", crashed).commit()
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { java.io.File(filesDir, "crash.txt").writeText(android.util.Log.getStackTraceString(e)) }
            before?.uncaughtException(t, e)
        }
        android.os.Handler(mainLooper).postDelayed({ p.edit().putBoolean("opening", false).putInt("crashed", 0).apply() }, 10_000)
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        safeStart()
        if (safe) android.os.Handler(mainLooper).postDelayed({ notice("Home opened plain after a problem", (if (folder.canUndo) "Undo last change" else "Fix with ${agents.name}") to { if (folder.canUndo) { undo(); safe = false; reload() } else askAgent("Boldly closed unexpectedly when it opened. Please look at status.json in my Boldly folder and help me fix home.json.", "Fix with ${agents.name}") }) }, 1500)
        window.setDecorFitsSystemWindows(false)
        if (Build.VERSION.SDK_INT >= 35) window.setFrameRateBoostOnTouchEnabled(true)

        folder = openFolder()
        if (!folder.early) settleFolder()
        setup = folder.read(night())
        store = AppStore(this)
        icons = IconStore(this, dp(58f).toInt()).apply { begin(setup.dark) }
        menu = HoldMenu(this, setup.look)
        store.start()
        store.yours = ::yoursInAll
        store.listen { io.execute { engine.refreshOffers(); main.post { offerNews() } } }
        if (!folder.early) store.refreshMade()
        icons.warm(store.apps + store.made)

        stage = Stage()
        arrange = Arrange(this, icons, store, folder, stage, setup.look).apply { setup = this@HomeActivity.setup }
        home = HomeView(this, setup.look, arrange.home, arrange.dock)
        home.slot.addView(catchup.line)
        home.date.setOnClickListener { catchup.tap() }
        Inbox.listen { refreshWidgets() }
        widgets = Widgets(this, icons, store, folder, Live(this, store))
        render = WidgetRender(this, icons, store, setup.look, ::widgetAction).also { it.strands = Wash.colours(setup) }
        arrange.widgets = ::widgetView
        arrange.onWidgetRemoved = { item -> widgets.delete(item.optInt("id", -1)) }
        arrange.bindAndInsert = { info, item, pos -> widgets.bind(info) { id -> if (id != null) arrange.insert(item.put("id", id), pos) } }
        widgets.live.onChange { main.post { refreshWidgets() } }
        pages = Pages(this, folder, widgets) { name ->
            widgets.spec(name)?.let { spec -> madeWidget(name, spec).apply { setOnClickListener { tapWidget(name, spec, this) } } }
        }
        pages.home = home
        pages.onSettled = { on -> backCallback(on || open) }
        pages.onMove = { at, l, r -> background.pan(at, l, r); home.hint.pages = l to r }
        // Still while anything covers home: All apps, a menu, a drag, a sheet.
        background = StrandsView(this) { !resumed || sheet.translationY < stage.height || arrange.busy || menu.showing || moment.playing }.apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0f }
        usage = Usage(this)
        allApps = AllApps(this, icons, setup.look)
        all = allApps.grid
        rail = LetterRail(this, { c -> allApps.centreOf(c)?.let { scroll.scrollTo(0, it - scroll.height / 2) } }, { all.release() })
        scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            // A scroll by hand ends the rail's highlight (the rail's own jumps don't come through here).
            setOnTouchListener { _, e -> if (e.actionMasked == android.view.MotionEvent.ACTION_MOVE) all.unlight(); false }
            addView(allApps, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
            if (Build.VERSION.SDK_INT >= 35) setRequestedFrameRate(View.REQUESTED_FRAME_RATE_CATEGORY_HIGH)
        }
        sheet = FrameLayout(this).apply {
            setBackgroundColor(setup.look.paper)
            addView(scroll, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(rail, FrameLayout.LayoutParams(-2, -2, android.view.Gravity.END or android.view.Gravity.CENTER_VERTICAL).apply { marginEnd = dp(4f).toInt() })
        }
        meter = FrameMeter(this, window).apply { extra = { icons.stats } }
        stage.addView(background, 0, FrameLayout.LayoutParams(-1, -1))
        stage.addView(home, 1, FrameLayout.LayoutParams(-1, -1))
        stage.addView(pages.pager, 2, FrameLayout.LayoutParams(-1, -1))
        stage.addView(sheet, 3, FrameLayout.LayoutParams(-1, -1))
        stage.addView(meter, FrameLayout.LayoutParams(-1, -2))
        setContentView(stage)

        stage.setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            home.setPadding(home.paddingLeft, bars.top, home.paddingRight, bars.bottom)
            allApps.setPadding(dp(12f).toInt(), bars.top + dp(16f).toInt(), dp(12f).toInt(), bars.bottom + dp(24f).toInt())
            pages.insets(bars.top, bars.bottom)
            meter.translationY = bars.top.toFloat()
            insets
        }
        // The sheet waits just below the screen, still drawn, so its first
        // open has nothing left to prepare.
        stage.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) stage.post { restSheet() }
            if (bottom - top != oldBottom - oldTop) paintSheet()
        }

        listOf(all, allApps.now, allApps.fresh).forEach { g ->
            g.onTap = { app, r -> launch(app, r) }
            g.onHold = { app, r -> holdApp(app, r, Source.All) }
            g.onLift = { app, r, x, y -> arrange.liftFromAll(app, r, x, y) }
            g.onMove = arrange::dragMove
            g.onDrop = arrange::dragDrop
            g.onCancel = arrange::dragCancel
        }
        home.hint.setOnClickListener { opened(); settle(true) }
        hintFade()
        home.onCardGone = { id -> prefs.edit().putStringSet("hidden", hidden() + id).apply() }

        fillAll()
        apply()
        store.listen { apps ->
            icons.warm(apps)
            fillAll()
            apply()
            io.execute { folder.writeApps(apps, store.roles()) }
        }
        if (!folder.early) folder.watch { reload() }
        paintWindow()
        meter.show(prefs.getBoolean("meter", false))
        applied(intent)

        // The moments: the burst once after install, a gentle rise on the
        // first unlock of the morning, nothing on other unlocks.
        moment = Moment(this, stage)
        val first = moment.next(setup)
        // Right after a restart a picture from the folder would wait for
        // storage: then the moment plays once it's there.
        if (!folder.early || Backgrounds.builtIn(if (first == "burst") "strands/warp" else setup.morning)) stage.post { moment.play(first, setup, folder.dir) }
        else waitingMoment = first
        if (!agents.asked && !safe) main.postDelayed({ firstRun.maybe() }, if (first == "burst") 2600 else 800)
        registerReceiver(object : android.content.BroadcastReceiver() {
            override fun onReceive(c: android.content.Context, i: Intent) {
                if (resumed) moment.play(moment.next(setup), setup, folder.dir) else unlocked = android.os.SystemClock.uptimeMillis()
            }
        }, android.content.IntentFilter(Intent.ACTION_USER_PRESENT))
        registerReceiver(noticeReceiver, android.content.IntentFilter(casa.cassidy.boldly.kit.Notices.CHANGED), android.content.Context.RECEIVER_NOT_EXPORTED)
        if (folder.early) Thread({ runCatching { folder.open(); settleFolder() }; main.post { folderReady() } }, "boldly-folder").start()
        else afterFolder()
    }

    private var waitingMoment: String? = null

    // The folder lives on shared storage, which Android starts a few seconds
    // after the first unlock following a restart; anything touching it
    // waits until then. Home doesn't: if the folder isn't there within a
    // moment, home opens from the copies kept in app storage (see Folder),
    // and folderReady() catches up once it is.
    private fun openFolder(): Folder {
        val probe = java.util.concurrent.FutureTask { Folder(this) }
        Thread(probe, "boldly-folder-probe").start()
        if (!Folder.known(this)) return probe.get()
        return runCatching { probe.get(150, java.util.concurrent.TimeUnit.MILLISECONDS) }.getOrNull() ?: Folder(this, early = true)
    }

    // Once per start, with the folder there (off the main thread when it was late).
    private fun settleFolder() {
        Packs(this).settle(hadBoldly = java.io.File(folder.dir, "home.cue").exists() || java.io.File(folder.dir, "home.json").exists())
        folder.seed()
    }

    private fun afterFolder() {
        main.post { runCatching { engine.onTorch { main.post { if (!safe) arrange.show(setup); if (store.made.any { it.routine }) { store.refreshMade(); icons.warm(store.made); fillAll() } } } } }
        // Routines that start by themselves listen from here (Events.kt).
        runCatching { Events.start(this) }
    }

    // Storage is up: read the folder itself and show what it holds that the copies didn't.
    private fun folderReady() {
        if (isDestroyed) return
        reload()
        folder.watch { reload() }
        afterFolder()
        waitingMoment?.let { m -> waitingMoment = null; if (resumed) moment.play(m, setup, folder.dir) }
    }

    override fun onPause() {
        super.onPause()
        resumed = false
        stage.endDrag()
        main.removeCallbacks(tick)
        background.pause()
        casa.cassidy.boldly.link.Link.pause()
    }

    private fun hidden(): Set<String> = prefs.getStringSet("hidden", emptySet())!!.toSet()

    // All apps' contents; refilled while it's out of sight, so it never changes under the finger.
    private fun fillAll() {
        val everything = store.apps + store.made
        allApps.show(everything.sortedWith(compareBy(java.text.Collator.getInstance()) { it.label }), usage.top(everything, 4).also { mostUsed = it }, usage.newest(everything, 4))
        rail.show(store.apps, setup.look)
    }

    private fun night() = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES

    // Re-reads the folder. A change between light and dark waits until every
    // icon is ready in the new style, then everything switches in one frame.
    fun reload() {
        val next = folder.read(night())
        store.refreshMade(); icons.warm(store.made); fillAll()
        if (next.dark != icons.dark) icons.prepare(next.dark, store.apps + store.made) { setup = folder.read(night()); apply() }
        else { setup = next; apply() }
    }

    override fun onConfigurationChanged(c: android.content.res.Configuration) {
        super.onConfigurationChanged(c)
        reload()
    }

    private var lookFor: String? = null

    // Status bar, window and background for the current look.
    private fun paintWindow() {
        val look = setup.look
        val light = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (look.dark) 0 else light, light)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(look.paper))
        val key = setup.background + if (setup.background.startsWith("lines/") && setup.dark) " dark" else ""
        if (key != lookFor) { lookFor = key; loadBackground(setup.background) }
    }

    // Closes menus, folders and All apps, as a drag starts.
    fun closeAll(keepPage: Boolean = false) {
        // A question sheet left open must not stay dimmed over home.
        if (ask.showing) ask.close(now = true)
        catchup.close(now = true)
        if (abilities.card.showing) abilities.card.close(now = true)
        // Unsaved code stays open: Home never throws away someone's typing.
        if (code.showing && !code.unsaved()) code.close(now = true)
        menu.dismiss()
        arrange.closeFolder()
        stage.endDrag()
        if (open || sheet.translationY != stage.height.toFloat()) settle(false)
        if (!keepPage) pages.home()
    }

    private var washFor = ""

    // All apps' still background, drawn off the main thread once per theme and size.
    private fun paintSheet() {
        val w = stage.width
        val h = stage.height
        if (w == 0 || h == 0) return
        val look = setup.look
        val strands = Wash.colours(setup)
        val key = "$w×$h ${look.paper} ${strands.joinToString()} ${setup.background}"
        if (key == washFor) return
        washFor = key
        val name = setup.background
        io.execute {
            val art = Backgrounds.load(this, name, folder.dir, look.dark)
            val bmp = Wash.sheet(this, w, h, look, strands, art)
            main.post { if (washFor == key) sheet.background = android.graphics.drawable.BitmapDrawable(resources, bmp) }
        }
    }

    private var renderLook: Look? = null

    private fun apply() {
        if (renderLook?.let { it.paper != setup.look.paper || it.ink != setup.look.ink || it.accent != setup.look.accent || it.card != setup.look.card || it.dark != setup.look.dark } != false) {
            renderLook = setup.look
            render = WidgetRender(this, icons, store, setup.look, ::widgetAction).also { it.strands = Wash.colours(setup) }
            arrange.home.forget { it is WidgetFrame }
        }
        paintWindow()
        paintSheet()
        background.look = setup.look
        background.configure(setup.theme.opt("drift"))
        background.focus = setup.focus
        background.spread = setup.spread
        menu.look = setup.look
        menu.strands = Wash.colours(setup)
        home.apply(setup, hidden())
        catchup.on = setup.catchup
        catchup.refresh()
        arrange.look = setup.look
        arrange.show(setup)
        // Pages beside home are out of sight: built once the folder is there.
        if (!folder.early) pages.show(setup, arrange.cell, icons, store)
        allApps.paint(setup.look, Wash.colours(setup))
        rail.show(store.apps, setup.look)
        // Notes and status wait for the folder itself (folderReady() applies again).
        if (folder.early) return
        val notes = buildList {
            setup.items.filterIsInstance<org.json.JSONObject>().filter { it.has("android") && widgets.manager.getAppWidgetInfo(it.optInt("id", -1)) == null }
                .forEach { add("Android widget ${it.optString("android")} (id ${it.optInt("id")}) isn't set up on this phone, so it isn't shown. The person adds Android widgets from the hold menu.") }
            setup.items.filterIsInstance<org.json.JSONObject>().filter { it.has("widget") && widgets.spec(it.optString("widget")) == null }
                .forEach { add("widgets/${it.optString("widget")}.json is missing or isn't valid JSON.") }
            setup.items.filterIsInstance<String>().filter { store.apps.isNotEmpty() && store.resolve(it) == null }.forEach { add("$it isn't on the phone.") }
            (folder.menu().optJSONArray("items") ?: org.json.JSONArray()).list().filterIsInstance<org.json.JSONObject>()
                .filter { it.has("view") && menuView(it.optString("view")) == null }
                .forEach { add("menu.cue: there's no app called ${it.optString("view")} in apps/, so it isn't in the hold menu.") }
            (folder.menu().optJSONArray("items") ?: org.json.JSONArray()).list().filterIsInstance<org.json.JSONObject>()
                .filter { it.has("read") && engine.verb(it.optString("read")) == null }
                .forEach { add("menu.cue: there's no capability called ${it.optString("read")}, so its list isn't in the hold menu.") }
            addAll(arrange.skipped.values)
            addAll(pages.notes)
            if (safe) add("Boldly closed unexpectedly twice right after opening, so it opened plain (no home items). " +
                (runCatching { java.io.File(filesDir, "crash.txt").readText().lines().take(6).joinToString(" | ") }.getOrNull() ?: ""))
        }
        io.execute { runCatching { folder.writeCapabilities(engine.list()) }; folder.status(notes); runCatching { lock.follow(setup.background, folder.dir, setup.dark) } }
    }

    private fun loadBackground(name: String) = io.execute {
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.HARDWARE }
        val dark = setup.dark
        // One decode: the sheets that show home's picture behind them use the same one.
        val early = folder.early
        val bmp = (if (early) Backgrounds.kept(this, name, opts) else null)
            ?: Backgrounds.loadOr(this, name, folder.dir, dark, opts).also { if (!early) Backgrounds.keep(this, name, folder.dir) }
        wall = bmp
        main.post {
            background.flows = Backgrounds.flows(name)
            // The new picture fades in over the old one, never through blank.
            val old = background.drawable
            val now = android.graphics.drawable.BitmapDrawable(resources, bmp)
            if (old == null || background.alpha == 0f) { background.setImageDrawable(now); background.animate().alpha(1f).setDuration(220).start() }
            else android.graphics.drawable.TransitionDrawable(arrayOf(old, now)).also {
                it.isCrossFadeEnabled = true; background.setImageDrawable(it); it.startTransition(260)
                main.postDelayed({ if (background.drawable === it) background.setImageDrawable(now) }, 300)
            }
        }
    }

    private var mostUsed: List<App> = emptyList()

    fun launch(app: App, r: Rect) {
        usage.opened(app)
        if (app.routine) { runAbility(app.cls, org.json.JSONObject(), "home"); return }
        if (app.tool) { abilities.play(); return }
        if (app.made) { casa.cassidy.boldly.kit.AppView.open(this, app.cls); return }
        val launcher = getSystemService(LauncherApps::class.java)
        val opts = android.app.ActivityOptions.makeClipRevealAnimation(stage, r.left, r.top, r.width(), r.height()).toBundle()
        runCatching { launcher.startMainActivity(app.component, app.user, r, opts) }
    }

    // Hold an app: its shortcuts, lines menu.json adds for it, then small
    // buttons to place it, see its info and remove it.
    fun holdApp(app: App, r: Rect, from: Source, more: List<MenuItem> = emptyList()) {
        if (app.made) return holdMade(app, r, from)
        val agentList = agents.here()
        val isAgent = agentList.any { it.app == app.pkg }
        val launcher = getSystemService(LauncherApps::class.java)
        val shortcuts: List<ShortcutInfo> = runCatching {
            launcher.getShortcuts(LauncherApps.ShortcutQuery().setPackage(app.pkg).setActivity(app.component)
                .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED), app.user)
        }.getOrNull().orEmpty().sortedBy { it.rank }.take(4)
        val system = runCatching { packageManager.getApplicationInfo(app.pkg, 0).flags and ApplicationInfo.FLAG_SYSTEM != 0 }.getOrDefault(true)
        val extra = folder.menu().optJSONObject("apps")?.optJSONArray(app.pkg)?.list()?.filterIsInstance<org.json.JSONObject>().orEmpty()
        val parts = buildList {
            add(Part.Heading(app.label.uppercase()))
            // An agent: the others to ask instead, and changing the default.
            if (isAgent) {
                val d = agents.default()
                add(Part.Heading("ASK WITH"))
                agentList.forEach { a -> store.resolve(a.app)?.let { x -> add(Part.Row(MenuItem(a.name, icons[x]?.let { menu.small(it) }, if (a.id == d?.id) "Default ✓" else null) { launch(x, r) })) } }
                add(Part.Row(MenuItem("Change default…", menu.mark(R.drawable.g_edit)) { firstRun.show() }))
                add(Part.Line)
            }
            shortcuts.forEach { s ->
                add(Part.Row(MenuItem(s.shortLabel?.toString() ?: "", runCatching { launcher.getShortcutIconDrawable(s, resources.displayMetrics.densityDpi) }.getOrNull()) {
                    runCatching { launcher.startShortcut(s, r, null) }
                }))
            }
            extra.forEach { o ->
                val label = o.optString("label").ifEmpty { o.optString("link") }
                when {
                    o.has("link") -> add(Part.Row(MenuItem(label, menu.mark(R.drawable.g_link)) { openLink(o.optString("link")) }))
                    o.has("app") -> store.resolve(o.optString("app"))?.let { a -> add(Part.Row(MenuItem(o.optString("label").ifEmpty { a.label }, icons[a]?.let { menu.small(it) }) { launch(a, r) })) }
                }
            }
            // Moving its row on a page beside home.
            more.forEach { add(Part.Row(it)) }
            if (size > 1) add(Part.Line)
            add(Part.Buttons(buildList {
                if (from is Source.All && !arrange.has(app, false)) add(MenuItem("To home", context().getDrawable(R.drawable.g_home)) { arrange.toggle(app, false) })
                if (from !is Source.Dock && !arrange.has(app, true)) add(MenuItem("To dock", context().getDrawable(R.drawable.g_dock)) { arrange.toggle(app, true) })
                if (from is Source.All && mostUsed.any { it.key == app.key }) add(MenuItem("Not in Most used", context().getDrawable(R.drawable.g_remove)) { usage.hide(app); notice("${app.label} won't show in Most used", null) })
                add(MenuItem("App info", context().getDrawable(R.drawable.g_info)) { launcher.startAppDetailsActivity(app.component, app.user, r, null) })
                if (from !is Source.All) add(MenuItem("Remove", context().getDrawable(R.drawable.g_remove)) { arrange.remove(from) })
                else if (!system) add(MenuItem("Uninstall", context().getDrawable(R.drawable.g_remove)) { startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.pkg}"))) })
            }))
        }
        menu.show(stage, r, parts, under = false)
    }

    private fun context() = this

    // Notices routines told (kit Notices): the newest one not yet seen, as
    // a note on home. "/routines/<name>" opens that routine's run, so its
    // approval card can say Always and fix it.
    private val noticeReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, i: Intent) { if (resumed) main.post { showNotice() } }
    }

    private fun showNotice() {
        val all = casa.cassidy.boldly.kit.Notices.list(this)
        val n = all.optJSONObject(0) ?: return
        val id = n.optString("id")
        if (prefs.getString("notice-seen", "") == id) return
        prefs.edit().putString("notice-seen", id).apply()
        val open = n.optString("open")
        // One of yours that started by itself did something: a card, not a note.
        if (open.startsWith("/ran/")) { RanCard(this).show(n, open.removePrefix("/ran/")); return }
        val title = n.optString("title").ifEmpty { n.optString("text") }
        notice(title, when {
            open.startsWith("/routines/") -> "Fix it" to { val name = open.removePrefix("/routines/"); casa.cassidy.boldly.kit.Notices.clear(this, id); runAbility(name, org.json.JSONObject(), "notice") }
            open.startsWith("http") -> "Open" to { openLink(open) }
            else -> null
        })
    }

    // Hold an app made from files: open it, see the files it's made of,
    // copy it to change freely, or hand it to your agent.
    // home.json "allApps": names of yours shown in All apps as apps.
    private fun allAppsList(): List<String> = (setup.home.optJSONArray("allApps") ?: org.json.JSONArray()).list().filterIsInstance<String>()

    private fun yoursInAll(): List<App> = allAppsList().mapNotNull { n ->
        engine.routine(n)?.let { r -> App(YOURS, n, r.optString("title", n), android.os.Process.myUserHandle(), when (engine.lit(r)) { true -> 2L; false -> 1L; null -> 0L }, engine.glyphOf(r)) }
    }

    fun showInAllApps(name: String, on: Boolean) {
        val now = allAppsList().filter { it != name } + if (on) listOf(name) else emptyList()
        setup.home.put("allApps", org.json.JSONArray(now))
        folder.write("home.json", setup.home)
        reload()
    }

    fun inAllApps(name: String) = name in allAppsList()

    private fun holdMade(app: App, r: Rect, from: Source) {
        if (app.tool) {
            menu.show(stage, r, listOf(Part.Heading(app.label.uppercase()),
                Part.Row(MenuItem("Open", menu.mark(R.drawable.g_playground), "Join what Boldly can do, live") { abilities.play() }),
                Part.Line,
                Part.Buttons(buildList {
                    if (from is Source.All && !arrange.has(app, false)) add(MenuItem("To home", context().getDrawable(R.drawable.g_home)) { arrange.toggle(app, false) })
                    if (from !is Source.Dock && !arrange.has(app, true)) add(MenuItem("To dock", context().getDrawable(R.drawable.g_dock)) { arrange.toggle(app, true) })
                    if (from !is Source.All) add(MenuItem("Remove", context().getDrawable(R.drawable.g_remove)) { arrange.remove(from) })
                })), under = false)
            return
        }
        if (app.routine) {
            menu.show(stage, r, app.label, listOf(
                MenuItem("Run", menu.mark(R.drawable.g_play), engine.routine(app.cls)?.let(engine::says)) { runAbility(app.cls, org.json.JSONObject(), "home") },
                MenuItem("Change it", menu.mark(R.drawable.g_edit), "In the Playground") { abilities.edit(app.cls) },
                MenuItem("See the code", menu.mark(R.drawable.g_code)) { code.open(app.label, "routine", app.cls) },
                if (arrange.has(app, false)) MenuItem("Remove from home", menu.mark(R.drawable.g_remove)) { arrange.toggle(app, false) } else MenuItem("Put on home", menu.mark(R.drawable.g_home)) { abilities.place(app.cls) },
                MenuItem("Hide from All apps", menu.mark(R.drawable.g_remove)) { showInAllApps(app.cls, false) },
            ))
            return
        }
        val parts = buildList {
            add(Part.Heading(app.label.uppercase()))
            add(Part.Row(MenuItem("See the code", menu.mark(R.drawable.g_code), "The files it's made of") { code.open(app.label, "app", app.cls) }))
            add(Part.Row(MenuItem("Make a copy", menu.mark(R.drawable.g_edit), "Yours to change") { copyMade(app) }))
            add(Part.Row(MenuItem("Give to ${agentName()}", menu.mark(R.drawable.g_spark), "To change it with you") { giveMade(app) }))
            add(Part.Row(MenuItem("Delete", menu.mark(R.drawable.g_remove), "From All apps, home and the dock") { deleteMade(app) }))
            add(Part.Line)
            add(Part.Buttons(buildList {
                if (from is Source.All && !arrange.has(app, false)) add(MenuItem("To home", context().getDrawable(R.drawable.g_home)) { arrange.toggle(app, false) })
                if (from !is Source.Dock && !arrange.has(app, true)) add(MenuItem("To dock", context().getDrawable(R.drawable.g_dock)) { arrange.toggle(app, true) })
                if (from !is Source.All) add(MenuItem("Remove", context().getDrawable(R.drawable.g_remove)) { arrange.remove(from) })
            }))
        }
        menu.show(stage, r, parts, under = false)
    }

    fun agentName() = agents.name
    val agents by lazy { Agents(this) }
    val firstRun by lazy { FirstRun(this) }
    val maker by lazy { Maker(this) }
    val code by lazy { Code(this) }
    fun undoLast() = undo()

    // Make a copy, from the code view: an app (folder copy) or one of yours.
    fun copyOf(kind: String, name: String, title: String) {
        if (kind == "app") store.made(name)?.let { copyMade(it) }
        else io.execute {
            val r = engine.routine(name) ?: return@execute
            val made = engine.save("$title (copy)", r.optJSONArray("steps") ?: org.json.JSONArray())
            main.post { reload(); notice("“$title (copy)” is under Yours", "Change it" to { abilities.edit(made) }) }
        }
    }
    val ask by lazy { AskSheet(this) }
    val catchup by lazy { CatchupPanel(this) }
    fun abilitiesTheme() = abilities.dialogTheme()

    private val made by lazy { MadeApps(this) }

    // Each file of the app, tap one to read it. Changing happens in a copy,
    // from Terminal (boldly edit) or by your agent.
    private fun madeFiles(app: App) = io.execute {
        val files = runCatching { made.files(app.cls) }.getOrNull() ?: return@execute
        main.post {
            val look = setup.look
            val box = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL }
            val text = android.widget.TextView(this).apply { textSize = 12f; typeface = android.graphics.Typeface.MONOSPACE; setTextColor(look.ink); setTextIsSelectable(true) }
            val chips = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.HORIZONTAL }
            fun pick(path: String) = io.execute { val t = runCatching { made.read(app.cls, path) }.getOrElse { it.message ?: "" }; main.post { text.text = t } }
            (0 until files.length()).map { files.getJSONObject(it).optString("path") }.forEach { p ->
                chips.addView(android.widget.TextView(this).apply {
                    this.text = p; textSize = 13f; setTextColor(look.accent); val q = dp(12f).toInt(); setPadding(q, dp(7f).toInt(), q, dp(7f).toInt())
                    background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(16f); setColor(Wash.alpha(look.accent, 0.12f)) }
                    layoutParams = android.widget.LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8f).toInt() }
                    setOnClickListener { pick(p) }
                })
            }
            box.addView(android.widget.TextView(this).apply { this.text = "${app.label} is made of these files. Copy it to change it, or open it in Terminal with  boldly show ${app.cls}"; textSize = 14f; setTextColor(look.soft) })
            box.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) }, android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12f).toInt() })
            box.addView(android.widget.ScrollView(this).apply { addView(text) }, android.widget.LinearLayout.LayoutParams(-1, dp(360f).toInt()).apply { topMargin = dp(12f).toInt() })
            ask.form(app.label, box, "Make a copy") { copyMade(app) }
            files.optJSONObject(0)?.optString("path")?.let { first -> pick(files.list().filterIsInstance<org.json.JSONObject>().firstOrNull { it.optString("path") == "app.cue" || it.optString("path") == "app.json" }?.optString("path") ?: first) }
        }
    }

    private fun copyMade(app: App) = io.execute {
        val name = runCatching { made.copy(app.cls, "${app.cls}-mine", null, "hold menu") }.getOrNull()
        store.refreshMade()
        main.post { if (name != null) { reload(); notice("“${app.label} (mine)” is in All apps", "Put on home" to { arrange.insert(org.json.JSONObject().put("view", name), arrange.homeSize()) }) } else notice("Couldn't copy it", null) }
    }

    // Gone from All apps, home and the dock at once; Undo brings it back
    // (to the end of home or the dock if it was there).
    private fun deleteMade(app: App) {
        ask.confirm("Delete ${app.label}?", "Its files go too. You can undo this right after.", "Delete") {
            val onHome = arrange.has(app, false); val onDock = arrange.has(app, true)
            if (onHome) arrange.toggle(app, false)
            if (onDock) arrange.toggle(app, true)
            io.execute {
                val ok = runCatching { made.delete(app.cls, "hold menu") }
                store.refreshMade()
                main.post {
                    reload()
                    ok.onSuccess {
                        notice("${app.label} deleted", "Undo" to {
                            io.execute {
                                val back = runCatching { made.undelete(app.cls, "undo") }
                                store.refreshMade()
                                main.post {
                                    back.onSuccess { store.made(app.cls)?.let { a -> if (onHome) arrange.toggle(a, false); if (onDock) arrange.toggle(a, true) }; reload() }
                                        .onFailure { notice("Couldn't bring it back: ${it.message}", null) }
                                }
                            }
                        })
                    }.onFailure { notice("Couldn't delete it: ${it.message}", null) }
                }
            }
        }
    }

    private fun giveMade(app: App) = io.execute {
        val files = runCatching { made.files(app.cls) }.getOrNull() ?: return@execute
        val body = files.list().filterIsInstance<org.json.JSONObject>().map { it.optString("path") }.joinToString("\n\n") { p -> "<!-- boldly:file apps/${app.cls}/$p -->\n```json\n" + runCatching { made.read(app.cls, p) }.getOrDefault("") + "\n```" }
        main.post { askAgent("This is ${app.label}, a full-screen app in my Boldly launcher, made of these files (format in GUIDE.md, section Full-screen apps). Help me change it. Send changed files back in the same blocks.\n\n$body", "Give to ${agentName()}") }
    }

    // Widgets on home ------------------------------------------------------

    private fun widgetView(t: Tile.WidgetTile): View? {
        val item = t.item
        val content: View = when {
            item.has("widget") -> {
                val name = item.optString("widget")
                val spec = widgets.spec(name) ?: return null
                madeWidget(name, spec).apply {
                    setOnClickListener { tapWidget(name, spec, this) }
                }
            }
            item.has("android") -> widgets.hostView(item) ?: return null
            else -> return null
        }
        return WidgetFrame(this, t, content).also { f ->
            f.onHold = { r -> holdWidget(f.tile, r) }
            f.onLift = { x, y -> arrange.liftWidget(f.tile, f, x, y) }
            f.onMove = arrange::dragMove
            f.onDrop = arrange::dragDrop
            f.onCancel = arrange::dragCancel
            f.onSized = { w, h -> (content as? android.appwidget.AppWidgetHostView)?.let { widgets.sized(it, w, h) } }
        }
    }

    // A widget file drawn: a reading (Readings.kt) or a made view.
    private fun madeWidget(name: String, spec: org.json.JSONObject): View =
        if (spec.has("reading")) ReadingWidget(this, name, spec, render) else MadeWidget(this, name, spec, render, widgets.live, ::askFor)

    // A reading opened whole in the result card, in the view it was picked
    // in; on home (widget set) picking another view changes the widget too.
    fun openReading(call: String, with: org.json.JSONObject, view: String, title: String, widget: String?) =
        abilities.card.run(call, with, "widget", view = view, title = title, widget = widget)

    // A capability's answer put on home as a widget, in the view picked.
    fun addReading(call: String, with: org.json.JSONObject, view: String, title: String, value: Any? = null) = io.execute {
        val item = Readings.add(this, call, with, view, title, value)
        main.post { arrange.insert(item, arrange.homeSize()); notice("On your home screen", null) }
    }

    // A reading on home shown another way: its file changes, then home.
    fun setReadingView(name: String, view: String) = io.execute {
        Readings.setView(this, name, view)
        main.post { reload() }
    }

    // A Claude-made widget made for this screen: its full view, or an app.
    private fun tapWidget(name: String, spec: org.json.JSONObject, v: View? = null) {
        if (v is ReadingWidget) { v.open(); return }
        val tap = spec.optString("tap", if (spec.has("full")) "full" else "")
        when {
            tap == "full" && spec.has("full") -> openFull(spec)
            tap == "catchup" -> catchup.open()
            tap.isNotEmpty() -> store.resolve(tap)?.let { launch(it, Rect()) }
        }
    }

    private fun openFull(spec: org.json.JSONObject) {
        val look = setup.look
        val names = (spec.optJSONArray("live") ?: org.json.JSONArray()).list().map { it.toString() }
        val box = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            background = Wash.panel(this@HomeActivity, look, Wash.colours(setup), dp(28f))
            elevation = dp(12f)
            val p = dp(20f).toInt()
            setPadding(p, p, p, p)
            isClickable = true
            addView(android.widget.TextView(context).apply {
                text = spec.optString("title"); textSize = 20f; setTextColor(look.ink)
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                setPadding(0, 0, 0, dp(10f).toInt())
            })
            addView(android.widget.ScrollView(context).apply { addView(render.build(spec.getJSONObject("full"), widgets.live.read(names))) })
        }
        val scrim = SwipeScrim(this) { arrange.closeFolder() }.apply {
            setBackgroundColor(0x40101626)
            addView(box, FrameLayout.LayoutParams(-1, -2, android.view.Gravity.BOTTOM).apply { val m = dp(12f).toInt(); setMargins(m, dp(80f).toInt(), m, m + home.paddingBottom) })
        }
        arrange.openSheet(scrim)
    }

    private fun widgetAction(e: org.json.JSONObject) {
        val c = e.optJSONObject("context") ?: org.json.JSONObject()
        when (e.optString("name")) {
            "open" -> store.resolve(c.optString("app"))?.let { launch(it, Rect()) }
            "media" -> { widgets.live.media(c.optString("do", "toggle")); main.postDelayed({ refreshWidgets() }, 400) }
            "run" -> runAbility(c.optString("name"), c.optJSONObject("with") ?: org.json.JSONObject(), "widget")
            // An event's or a place's where, handed to the map app: {"to", "name", "lat", "lon", "by"}.
            "directions", "map" -> MapChips.whereOf(org.json.JSONObject().put("where", c.optString("to")).put("title", c.optString("name"))
                .apply { if (c.has("lat")) put("lat", c.opt("lat")).put("lon", c.opt("lon")) })?.let { w ->
                MapChips.hand(this, if (e.optString("name") == "map") "maps.show" else "maps.directions", w, c.optString("by"), "widget") { notice(it, null) }
            }
            "full" -> {}
            "catchup" -> catchup.open()
        }
    }

    private fun askFor(what: String) {
        if (what == "calendar") requestPermissions(arrayOf(android.Manifest.permission.READ_CALENDAR), 21)
        // Said first, in a line, before Android's own screen.
        else ask.confirm("Let Boldly see your notifications?", "Android calls this notification access. Boldly uses it to show what's playing, and to read or clear your notifications when you ask (you, one of yours, or Terminal). Nothing is sent off your phone unless you choose to share it. You can turn it off in Android's settings.", "Open settings") { openListenerSettings() }
    }

    private fun openListenerSettings() {
        runCatching {
            startActivity(if (Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, widgets.live.listener.flattenToString())
                else Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
        }
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        refreshWidgets()
    }

    private val tick = object : Runnable {
        override fun run() { refreshWidgets(); main.postDelayed(this, 60_000) }
    }

    private fun refreshWidgets() {
        for (i in 0 until arrange.home.childCount) ((arrange.home.getChildAt(i) as? WidgetFrame)?.content)?.let { (it as? MadeWidget)?.refresh(); (it as? ReadingWidget)?.refresh() }
        pages.refresh()
    }

    private fun holdWidget(t: Tile.WidgetTile, r: Rect) {
        val items = buildList {
            if (t.h < 4) add(MenuItem("Taller") { arrange.resize(t.index, t.w, t.h + 1) })
            if (t.h > 1) add(MenuItem("Shorter") { arrange.resize(t.index, t.w, t.h - 1) })
            if (t.w < 4) add(MenuItem("Wider") { arrange.resize(t.index, t.w + 1, t.h) })
            if (t.w > 1) add(MenuItem("Narrower") { arrange.resize(t.index, t.w - 1, t.h) })
            // A reading: the other views its answer fits, and reading it now.
            (widgetContent(t) as? ReadingWidget)?.let { r ->
                val kept = Readings.kept(this@HomeActivity, r.name)
                if (!r.custom) kept?.value?.let { v -> casa.cassidy.boldly.kit.Picture.of(r.call, v).views.filter { it != "raw" && it != r.view }.forEach { k ->
                    add(MenuItem("Show as ${casa.cassidy.boldly.kit.ResultView.viewName(k).lowercase()}") { setReadingView(r.name, k) })
                } }
                add(MenuItem("Read it now") { Readings.read(this@HomeActivity, r.name, r.call, r.with, "widget") { refreshWidgets() } })
            }
            if (t.item.has("widget")) add(MenuItem("See the code") { code.open(widgets.spec(t.item.optString("widget"))?.optString("title") ?: t.item.optString("widget"), "widget", t.item.optString("widget")) })
            add(MenuItem("Remove") { arrange.remove(Source.Home(t.index)) })
        }
        val title = if (t.item.has("widget")) widgets.spec(t.item.optString("widget"))?.optString("title") else
            widgets.manager.getAppWidgetInfo(t.item.optInt("id", -1))?.loadLabel(packageManager)
        menu.show(stage, Rect(r.centerX(), r.top, r.centerX(), r.top), title, items)
    }

    private fun widgetContent(t: Tile.WidgetTile): View? = (0 until arrange.home.childCount).map { arrange.home.getChildAt(it) }
        .filterIsInstance<WidgetFrame>().firstOrNull { it.tile.key == t.key }?.content

    // The Add widget picker.
    private fun openPicker() {
        val onHome = arrange.homeTiles().filterIsInstance<Tile.WidgetTile>().map { it.key.removePrefix("widget:") }.toSet()
        lateinit var picker: Picker
        picker = Picker(this, widgets, icons, store, setup.look, Wash.colours(setup), wall, arrange.home.cellWidth(), arrange.home.cellHeight,
            made = { name -> widgets.spec(name)?.let { madeWidget(name, it) } ?: View(this) },
            add = { item, info ->
                arrange.closeFolder()
                if (info == null) arrange.insert(item, arrange.homeSize())
                else widgets.bind(info) { id -> if (id != null) arrange.insert(item.put("id", id), arrange.homeSize()) }
            },
            lift = { item, info, v, x, y -> arrange.liftNew(item, info, v, picker.root, x, y) },
            move = arrange::dragMove, drop = arrange::dragDrop, cancel = arrange::dragCancel)
        arrange.openSheet(picker.build(onHome) { arrange.closeFolder() })
    }

    // The same picker, for a page beside home: a tap adds the widget there.
    fun openWidgetPicker(title: String, on: Set<String>, add: (org.json.JSONObject, android.appwidget.AppWidgetProviderInfo?) -> Unit) {
        val picker = Picker(this, widgets, icons, store, setup.look, Wash.colours(setup), wall, arrange.home.cellWidth(), arrange.home.cellHeight,
            made = { name -> widgets.spec(name)?.let { MadeWidget(this, name, it, render, widgets.live, ::askFor) } ?: View(this) },
            add = { item, info -> arrange.closeFolder(); add(item, info) },
            lift = { _, _, _, _, _ -> false }, move = { _, _ -> }, drop = { _, _ -> }, cancel = {})
        arrange.openSheet(picker.build(on, title) { arrange.closeFolder() })
    }

    @Deprecated("Activity result")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        waiting = false
        if (code == HOME_ROLE) { if (isHome()) notice("Boldly is your home screen", null); return }
        if (code == PICK) { data?.data?.takeIf { result == RESULT_OK }?.let(::picked); return }
        if (code == BackgroundSheet.PHOTO) { data?.data?.takeIf { result == RESULT_OK }?.let(backgrounds::picked); return }
        if (files.result(code, result == RESULT_OK, data)) return
        if (catchup.result(code, result == RESULT_OK, data)) return
        if (!widgets.result(code, result == RESULT_OK)) super.onActivityResult(code, result, data)
    }

    override fun onStart() {
        super.onStart()
        widgets.start()
    }

    override fun onStop() {
        super.onStop()
        widgets.stop()
        // Left for another app: home is clean when you come back, with no
        // question or list still open over it. Not while Boldly itself asked
        // Android for something (a photo, a widget, a file) and waits for it.
        // The page you were on stays (the screen going off stops home too).
        if (!waiting) { ask.close(now = true); firstRun.left(); closeAll(keepPage = true) }
        homeOffered = false
    }

    // Boldly opened another screen for an answer and is waiting for it.
    private var waiting = false

    @Deprecated("Activity result")
    override fun startActivityForResult(intent: Intent, code: Int, options: android.os.Bundle?) {
        waiting = true
        super.startActivityForResult(intent, code, options)
    }

    // A widget's own setup screen opens this way.
    @Deprecated("Activity result")
    override fun startIntentSenderForResult(intent: android.content.IntentSender, code: Int, fill: Intent?, mask: Int, values: Int, extra: Int, options: android.os.Bundle?) {
        waiting = true
        super.startIntentSenderForResult(intent, code, fill, mask, values, extra, options)
    }

    // Other parts of Boldly add their own lines to the home hold menu here.
    val homeMenuExtras = mutableListOf<() -> MenuItem?>()

    private val recent by lazy { Recent(this) }
    // Capabilities: first touched on the main thread (home's tiles), as AppStore needs.
    val engine by lazy { Engine.of(this) }
    val abilities by lazy { AbilityUi(this) }

    // Opening one of yours in Put together (RanCard).
    fun editRoutine(name: String) = abilities.edit(name)
    private val lock by lazy { LockScreen(this) }
    val files by lazy { Files(this) }

    // {"files": path} onto home, from Add a folder.
    fun addFolderLink(path: String) {
        arrange.closeFolder()
        arrange.insert(org.json.JSONObject().put("files", path), arrange.homeSize())
        notice("${files.label(path)} is on your home screen", null)
    }

    // A home tile that isn't an app: one of yours, a folder link, or a full-screen view.
    fun openTile(name: String) = when {
        name.startsWith("files:") -> files.open(name.removePrefix("files:"))
        name.startsWith("view:") -> casa.cassidy.boldly.kit.AppView.open(this, name.removePrefix("view:"))
        else -> runAbility(name, org.json.JSONObject(), "home")
    }

    fun runAbility(name: String, params: org.json.JSONObject, cause: String) = abilities.run(name, params, cause)

    // For the result card: a capability's icon, the space above the dock,
    // and one verb on home as one of yours.
    fun capabilityIcon(glyph: String, colour: Int): View = abilities.icon(glyph, false, 26f, colour)
    fun aboveDock() = home.dock.height + home.paddingBottom + dp(14f).toInt()
    fun putOnHome(verb: String) = io.execute {
        // A reading goes on as a widget showing its answer, not a button.
        if (engine.verb(verb)?.reads == true) { val item = Readings.add(this, verb, org.json.JSONObject(), "", engine.title(verb)); main.post { arrange.insert(item, arrange.homeSize()); notice("On your home screen", null) }; return@execute }
        val made = engine.save(engine.title(verb), org.json.JSONArray().put(org.json.JSONObject().put("call", verb)))
        main.post { abilities.place(made) }
    }

    // Hold one of yours on home.
    fun holdRoutine(t: Tile.RoutineTile, r: Rect) {
        if (t.name.startsWith("files:") || t.name.startsWith("view:")) {
            menu.show(stage, r, t.title, listOf(
                MenuItem("Open", menu.mark(if (t.name.startsWith("files:")) R.drawable.g_folder else R.drawable.g_play)) { openTile(t.name) },
                MenuItem("Remove from home", menu.mark(R.drawable.g_remove)) { arrange.remove(Source.Home(t.index)) },
            ))
            return
        }
        val says = engine.routine(t.name)?.let(engine::says)
        menu.show(stage, r, t.title, listOfNotNull(
            MenuItem("Run", menu.mark(R.drawable.g_play), says) { runAbility(t.name, org.json.JSONObject(), "home") },
            MenuItem("Change it", menu.mark(R.drawable.g_edit), "In the Playground") { abilities.edit(t.name) },
            MenuItem("See the code", menu.mark(R.drawable.g_code)) { code.open(t.title, "routine", t.name) },
            abilities.timed(true)[t.name]?.let { e -> val on = e.optBoolean("on"); MenuItem(if (on) "Stop starting by itself" else "Start by itself again", menu.mark(R.drawable.g_timer), e.optString("says")) { Starts.setOn(this, t.name, !on) } },
            if (inAllApps(t.name)) MenuItem("Hide from All apps", menu.mark(R.drawable.g_app)) { showInAllApps(t.name, false) } else MenuItem("Show in All apps", menu.mark(R.drawable.g_app)) { showInAllApps(t.name, true) },
            MenuItem("What Boldly can do", menu.mark(R.drawable.g_spark)) { abilities.open() },
            MenuItem("Remove from home", menu.mark(R.drawable.g_remove)) { arrange.remove(Source.Home(t.index)) },
            MenuItem("Delete", menu.mark(R.drawable.g_remove), "Gone from everywhere, with Undo") { deleteRoutine(t.name, t.title) },
        ))
    }

    // Deletes one of yours: its file, its tiles on home and in the dock, its
    // place in All apps. Says first if other routines run it. Undo brings it all back.
    fun deleteRoutine(name: String, title: String) {
        arrange.closeFolder()
        val users = engine.usedBy(name)
        val note = if (users.isEmpty()) "Its tile on home goes too. You can undo this right after."
            else "${users.joinToString(", ")} ${if (users.size == 1) "runs" else "run"} it, and will stop working. You can undo this right after."
        ask.confirm("Delete $title?", note, "Delete") {
            io.execute {
                folder.deleteRoutine(name, "Deleted $title")
                engine.record("routine.delete", org.json.JSONObject().put("name", name), "hold menu", "done")
                main.post { reload(); notice("$title deleted", "Undo" to { undo() }) }
            }
        }
    }
    private val PICK = 31
    private val HOME_ROLE = 32

    // Whether Android uses Boldly as the home screen.
    fun isHome() = getSystemService(android.app.role.RoleManager::class.java).isRoleHeld(android.app.role.RoleManager.ROLE_HOME)

    // Android's own question: make Boldly the home screen.
    fun askHome() {
        val roles = getSystemService(android.app.role.RoleManager::class.java)
        runCatching { startActivityForResult(roles.createRequestRoleIntent(android.app.role.RoleManager.ROLE_HOME), HOME_ROLE) }
            .onFailure { runCatching { startActivity(Intent(android.provider.Settings.ACTION_HOME_SETTINGS)) } }
    }

    // Someone who opened Boldly from the app list is asked whether it should
    // be the home screen: right after the first choice, or on coming back if
    // they left that choice. At most once a visit and three times in all;
    // after that, the hold menu keeps the way to do it.
    private var homeOffered = false
    // The very first resume: onCreate already asks the first choice.
    private var firstResume = true
    fun offerHome() {
        val times = prefs.getInt("home-offers", 0)
        if (homeOffered || times >= 3 || firstRun.showing || ask.showing || isHome()) return
        homeOffered = true
        prefs.edit().putInt("home-offers", times + 1).apply()
        ask.confirm("Make Boldly your home screen?", "Then the Home button brings you here. Your apps stay as they are, and you can switch back in your phone's settings.", "Make it home") { askHome() }
    }

    // A menu list's rows: the read's answer at path, one row per item, each
    // filled in from the item's fields ("{name}") and running each.run with
    // each.with when tapped. Nothing there: the "empty" rows, the next step.
    private fun menuList(o: org.json.JSONObject): List<MenuItem> {
        val res = engine.run(o.optString("read"), o.optJSONObject("with") ?: org.json.JSONObject(), "menu")
        if (!res.ok) return listOf(MenuItem(res.error ?: "Couldn't read it", null, null) {})
        var at: Any? = res.value
        o.optString("path").split('/').filter { it.isNotEmpty() }.forEach { k -> at = (at as? org.json.JSONObject)?.opt(k) }
        val list = (at as? org.json.JSONArray)?.list().orEmpty().filterIsInstance<org.json.JSONObject>().take(o.optInt("max", 30).coerceIn(1, 100))
        val each = o.optJSONObject("each") ?: org.json.JSONObject()
        val rows = list.map { item ->
            val e = fill(each, item) as org.json.JSONObject
            val run = e.optString("run")
            val hue = runCatching { android.graphics.Color.parseColor(e.optString("hue")) }.getOrNull()
            val icon = if (hue != null) menu.letter(e.optString("mark").ifEmpty { e.optString("label").take(1) }, hue)
                else engine.verb(run)?.let { menu.mark(Glyphs.of(it.glyph)) }
            MenuItem(e.optString("label"), icon, e.optString("line").ifEmpty { null }) {
                if (run.isNotEmpty()) runAbility(run, e.optJSONObject("with") ?: org.json.JSONObject(), "menu")
            }
        }
        if (rows.isNotEmpty()) return rows
        val empty = o.opt("empty").let { if (it is org.json.JSONObject) listOf(it) else (it as? org.json.JSONArray)?.list().orEmpty().filterIsInstance<org.json.JSONObject>() }
        return empty.ifEmpty { listOf(org.json.JSONObject().put("label", "Nothing here yet")) }.map { x ->
            val run = x.optString("run")
            MenuItem(x.optString("label"), engine.verb(run)?.let { menu.mark(Glyphs.of(it.glyph)) }, x.optString("line").ifEmpty { null }) {
                when { run.isNotEmpty() -> runAbility(run, x.optJSONObject("with") ?: org.json.JSONObject(), "menu"); x.has("view") -> casa.cassidy.boldly.kit.AppView.open(this, x.optString("view")) }
            }
        }
    }

    // "{field}" in any text, from a list item, the way screens and widgets fill them.
    private fun fill(v: Any?, item: org.json.JSONObject): Any? = when (v) {
        is String -> Regex("\\{([A-Za-z0-9_]+)\\}").replace(v) { m -> item.opt(m.groupValues[1])?.takeIf { it != org.json.JSONObject.NULL }?.toString() ?: "" }
        is org.json.JSONObject -> org.json.JSONObject().also { out -> v.keys().forEach { k -> out.put(k, fill(v.get(k), item)) } }
        is org.json.JSONArray -> org.json.JSONArray((0 until v.length()).map { fill(v.get(it), item) })
        else -> v
    }

    // A menu item's {"view": name}: its title and icon, or null when apps/<name>/ isn't there.
    private fun menuView(name: String): Pair<String, android.graphics.drawable.Drawable?>? {
        if (name.isEmpty()) return null
        store.made(name)?.let { a -> return a.label to icons[a]?.let { menu.small(it) } }
        val meta = casa.cassidy.boldly.kit.AppView.list(this).firstOrNull { it.optString("name") == name } ?: return null
        return meta.optString("title", name) to menu.ring(Glyphs.of(meta.optString("glyph", "routine")))
    }

    // Hold on empty home: menu.cue's items under the finger. Apps and Open
    // a file as tiles first, then rows. An item with "items" is a submenu
    // that opens in place ({menu: "Add", icon: "plus", items: [...]}).
    // Testing tools only with "dev": true.
    private fun holdHome(x: Float, y: Float) {
        val spec = folder.menu()
        pageUnderWidget(spec)
        val items = menuItems(spec)
        val r = Rect(x.toInt(), y.toInt(), x.toInt(), y.toInt())
        val tiles = ArrayList<MenuItem>()
        val rows = menuRows(items, r, tiles)
        // Everything Boldly offers stays reachable: what menu.cue doesn't
        // place anywhere (submenus too) is added here.
        val placed = HashSet<String>().also { all -> fun walk(l: List<org.json.JSONObject>) { l.forEach { o -> all += o.optString("do"); walk(menuItems(o)) } }; walk(items) }
        val after = { label: String -> rows.indexOfFirst { it is Part.Row && it.item.label == label }.let { if (it < 0) rows.size else it + 1 } }
        if (placed.none { it == "capabilities" || it == "abilities" } && spec.optBoolean("capabilities", spec.optBoolean("abilities", true)))
            rows.add(after("Add widget"), menuDo("capabilities", null, r)!!)
        // The Playground sits right under What Boldly can do.
        if ("playground" !in placed) rows.add(after("What Boldly can do"), menuDo("playground", null, r)!!)
        if ("add-folder" !in placed) rows.add(after("Add widget"), menuDo("add-folder", null, r)!!)
        if ("your-files" !in placed) rows.add(after("Add a folder"), menuDo("your-files", null, r)!!)
        // The background picker is always here, also in menus made before it.
        if ("look" !in placed && "background" !in placed) rows.add(after("Your files"), backgroundRow())
        if ("make" !in placed) rows.add(0, menuDo("make", null, r)!!)
        if (maker.recent && "use-copied" !in placed) rows.add(1, Part.Row(MenuItem("Use what you copied", menu.mark(R.drawable.g_edit), "${agentName().replaceFirstChar { it.uppercase() }}'s answer") { maker.useCopied() }))
        // Extras (Link with…) go near the top, unless menu.cue places them ({do: "link"}).
        if ("link" !in placed) rows.addAll(0, homeMenuExtras.mapNotNull { it() }.map { Part.Row(it) })
        // Opened from the app list but not the home screen yet: the way to make it one comes first.
        if (!isHome()) rows.add(0, Part.Row(MenuItem("Make Boldly your home screen", menu.mark(R.drawable.g_home), "So Home brings you here") { askHome() }))
        // A menu someone changed keeps theirs; the new default is one tap away.
        if (Menus.older(spec)) rows += Part.Row(MenuItem("Try the new menu", menu.mark(R.drawable.g_spark), "Calmer, with groups. Yours is kept for Undo") { useNewMenu() })
        while (rows.lastOrNull() == Part.Line) rows.removeAt(rows.size - 1)
        val parts = buildList {
            if (tiles.isNotEmpty()) add(Part.Tiles(tiles))
            if (tiles.isNotEmpty() && rows.firstOrNull() !is Part.Line) add(Part.Line)
            addAll(rows)
            if (spec.optBoolean("dev")) {
                val meterOn = prefs.getBoolean("meter", false)
                add(Part.Heading("TESTING · BUILD ${runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull()?.substringAfter('-')?.uppercase() ?: "?"}"))
                add(Part.Chips(listOf(
                    MenuItem(if (meterOn) "Hide frame times" else "Frame times") { prefs.edit().putBoolean("meter", !meterOn).apply(); meter.show(!meterOn) },
                    MenuItem("Scroll test") { scrollTest() },
                    MenuItem("Replay welcome") { moment.play("burst", setup, folder.dir) },
                    MenuItem("First screen") { firstRun.show() },
                    MenuItem("Replay morning") { moment.play("gentle", setup, folder.dir) },
                    MenuItem("Home app") { runCatching { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) } },
                    MenuItem("Update card") { updates.bottom = home.dock.height + home.paddingBottom + dp(16f).toInt(); updates.preview() },
                )))
            }
            // Older menus without their own Share / Edit rows keep the two links.
            if ("share-setup" !in placed && "edit-menu" !in placed) add(Part.Footer(MenuItem("Share my setup") { share() }, MenuItem("Edit this menu") { editMenu() }))
        }
        menu.show(stage, r, parts, under = true)
    }

    private fun menuItems(o: org.json.JSONObject) = (o.optJSONArray("items") ?: org.json.JSONArray()).list().filterIsInstance<org.json.JSONObject>().take(8)

    // Add a page goes right under Add widget, in menus made before it too,
    // unless the menu places it already.
    private fun pageUnderWidget(spec: org.json.JSONObject) {
        fun lists(o: org.json.JSONObject): List<org.json.JSONArray> = o.optJSONArray("items")?.let { a -> listOf(a) + a.list().filterIsInstance<org.json.JSONObject>().flatMap(::lists) }.orEmpty()
        val all = lists(spec)
        if (all.any { a -> a.list().any { (it as? org.json.JSONObject)?.optString("do") == "add-page" } }) return
        for (a in all) {
            val k = a.list().indexOfFirst { (it as? org.json.JSONObject)?.optString("do") == "add-widget" }
            if (k < 0) continue
            val l = a.list().toMutableList().apply { add(k + 1, org.json.JSONObject().put("do", "add-page")) }
            while (a.length() > 0) a.remove(a.length() - 1)
            l.forEach { a.put(it) }
            return
        }
        spec.optJSONArray("items")?.put(org.json.JSONObject().put("do", "add-page"))
    }

    // One level of the menu: tiles (top level only) and rows.
    private fun menuRows(items: List<org.json.JSONObject>, r: Rect, tiles: ArrayList<MenuItem>?): ArrayList<Part> {
        val rows = ArrayList<Part>()
        for (o in items) {
            val label = o.optString("label").ifEmpty { null }
            when {
                o.has("items") -> {
                    val title = label ?: o.optString("menu").ifEmpty { "More" }
                    rows += Part.Sub(MenuItem(title, menu.mark(Glyphs.of(o.optString("icon", "list"))), o.optString("sub").ifEmpty { null }) {}) { menuRows(menuItems(o), r, null) }
                }
                o.has("app") -> store.resolve(o.optString("app"))?.let { app ->
                    val role = mapOf("@terminal" to "Terminal", "@editor" to "Editor", "@notes" to "Notes")[o.optString("app")]
                    val item = MenuItem(label ?: role ?: app.label, icons[app]?.let { menu.small(it) }) { launch(app, r) }
                    if (tiles != null && tiles.size < 4) tiles += item else rows += Part.Row(item)
                }
                o.has("link") -> rows += Part.Row(MenuItem(label ?: o.optString("link"), menu.mark(R.drawable.g_link)) { openLink(o.optString("link")) })
                // A capability's list, opened inside the menu: {label, read, with, path, each, empty}.
                o.has("read") && o.has("each") -> engine.verb(o.optString("read"))?.let { v ->
                    rows += Part.Expand(MenuItem(label ?: v.title, menu.mark(Glyphs.of(v.glyph))) {}) { menuList(o) }
                }
                // An app made of files (apps/<name>/), as a tile like an installed app.
                o.has("view") -> menuView(o.optString("view"))?.let { (title, icon) ->
                    val v = o.optString("view")
                    val item = MenuItem(label ?: title, icon) { casa.cassidy.boldly.kit.AppView.open(this, v) }
                    if (tiles != null && tiles.size < 4) tiles += item else rows += Part.Row(item)
                }
                o.has("run") -> {
                    val n = o.optString("run")
                    val g = engine.verb(n)?.glyph ?: engine.routine(n)?.let(engine::glyphOf)
                    if (g != null) rows += Part.Row(MenuItem(label ?: engine.title(n), menu.mark(Glyphs.of(g))) { runAbility(n, o.optJSONObject("with") ?: org.json.JSONObject(), "menu") })
                }
                o.has("files") -> rows += Part.Row(MenuItem(label ?: o.optString("files"), menu.mark(R.drawable.g_folder)) { files.open(o.optString("files")) })
                o.optString("do") == "open-file" -> {
                    val item = MenuItem(label ?: "Open a file", menu.ring(R.drawable.g_file)) { pickFile() }
                    if (tiles != null && tiles.size < 4) tiles += item else rows += Part.Row(MenuItem(item.label, menu.mark(R.drawable.g_file)) { pickFile() })
                }
                o.optString("do") == "recent-files" -> recent.list().take(o.optInt("max", 2).coerceIn(1, 5)).takeIf { it.isNotEmpty() }?.let { files ->
                    rows += Part.Heading("RECENT")
                    files.forEach { f ->
                        val app = recent.app(f)?.let(store::find)
                        val sub = listOfNotNull(app?.label, android.text.format.DateUtils.getRelativeTimeSpanString(f.at, System.currentTimeMillis(), 60_000).toString()).joinToString(" · ")
                        rows += Part.Row(MenuItem(f.name, app?.let { icons[it] }?.let { menu.small(it) } ?: menu.mark(R.drawable.g_file), sub) { openRecent(f) })
                    }
                    rows += Part.Line
                }
                o.optString("do") == "look" -> rows += lookRows(label)
                o.optString("do") == "link" -> rows += homeMenuExtras.mapNotNull { it() }.map { Part.Row(it) }
                else -> menuDo(o.optString("do"), label, r)?.let { rows += it }
            }
        }
        return rows
    }

    // Look, moving lines, and the phone's wallpaper (a quiet line once it matches).
    private fun lookRows(label: String?): List<Part> = buildList {
        val matches = StrandsWallpaper.isSet(this@HomeActivity)
        add(backgroundRow())
        add(Part.Row(MenuItem(label ?: "Look", menu.mark(R.drawable.g_look)) {}, Segments(listOf("Auto", "Light", "Dark"), listOf("auto", "light", "dark").indexOf(setup.mode), ::setLook)))
        add(Part.Row(MenuItem("Moving lines", menu.mark(R.drawable.g_flow), if (matches) "Also your phone's wallpaper" else null) {}, Segments(listOf("Off", "Gentle", "Lively"), listOf("off", "gentle", "lively").indexOf(background.mode), ::setDrift)))
        if (!matches) add(Part.Row(MenuItem("Use as phone wallpaper", menu.mark(R.drawable.g_screen), "Same lines behind apps and on the lock screen") { useWallpaper() }))
        // Offered with Boldly's wallpaper too: a lock screen with its own
        // picture keeps it, whatever the home-screen wallpaper is.
        add(if (lock.matching) Part.Row(MenuItem("Lock screen matches", menu.mark(R.drawable.g_lock), "Tap to put back the old one") { unmatchLock() })
            else Part.Row(MenuItem("Match lock screen", menu.mark(R.drawable.g_lock), "Same picture as home") { matchLock() }))
    }

    // A plain {do: …} row.
    private fun menuDo(what: String, label: String?, r: Rect): Part? = when (what) {
        "make" -> Part.Row(MenuItem(label ?: "Make something with ${agentName()}", menu.mark(R.drawable.g_spark)) { maker.ask() })
        "use-copied" -> Part.Row(MenuItem(label ?: "Use what you copied", menu.mark(R.drawable.g_edit)) { maker.useCopied() })
        "capabilities", "abilities" -> Part.Row(MenuItem(label ?: "What Boldly can do", menu.mark(R.drawable.g_spark), "Torch, timers, your apps and more") { abilities.open() })
        "playground" -> Part.Row(MenuItem(label ?: "Playground", menu.mark(R.drawable.g_playground), "Join what Boldly can do and watch it work") { abilities.play() })
        "add-folder" -> Part.Row(MenuItem(label ?: "Add a folder", menu.mark(R.drawable.g_folder)) { files.add() })
        "add-widget" -> Part.Row(MenuItem(label ?: "Add widget", menu.mark(R.drawable.g_widget)) { openPicker() })
        "add-page" -> Part.Row(MenuItem(label ?: "Add a page", menu.mark(R.drawable.g_screen), "Beside home, for widgets") { pages.addPage() })
        // Only while the last change is recent (a day); older ones stay in Your files' history.
        "undo" -> if (folder.canUndo && folder.undoAge < 24 * 3600_000L) Part.Row(MenuItem(label ?: "Undo last change", menu.mark(R.drawable.g_undo), folder.undoNote) { undo() }) else null
        "share-setup" -> Part.Row(MenuItem(label ?: "Share my setup", menu.mark(R.drawable.g_share)) { share() })
        "apply-setup" -> Part.Row(MenuItem(label ?: "Apply a setup file", menu.mark(R.drawable.g_file)) { startActivity(Intent(this, OpenActivity::class.java).putExtra("pick", true)) })
        "edit-menu" -> Part.Row(MenuItem(label ?: "Edit this menu", menu.mark(R.drawable.g_edit), "menu.cue") { editMenu() })
        "background" -> backgroundRow()
        "your-files" -> Part.Row(MenuItem(label ?: "Your files", menu.mark(R.drawable.g_code), "What this home is made of") { yourFiles() })
        else -> null
    }

    // Swaps in Boldly's default menu; Undo puts theirs back.
    private fun useNewMenu() {
        val dev = folder.menu().optBoolean("dev", false)
        val text = assets.open("boldly/menu.cue").bufferedReader().readText().replace(Regex("(?m)^dev: (true|false)$"), "dev: $dev")
        io.execute { folder.replaceMenu(text, "Swapped in the new menu"); main.post { reload(); notice("New menu in place. Hold home to see it", "Undo" to { undo() }) } }
    }

    private fun openLink(link: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { notice("Nothing on this phone opens that link", null) }
    }

    // Folder links come next; until then the system's Files app at that folder.
    private fun openFiles(where: String) {
        val doc = android.provider.DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:$where")
        runCatching { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(doc, android.provider.DocumentsContract.Document.MIME_TYPE_DIR).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
            .onFailure { runCatching { startActivity(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE).putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI, doc)) } }
    }

    // Open a file: any file, in the app that opens it. A Boldly setup file
    // goes to the review screen instead.
    private fun pickFile() {
        runCatching { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE), PICK) }
    }

    private fun picked(uri: Uri) = openRecent(recent.add(uri))

    private fun openRecent(f: Recent.File) {
        if (recent.ours(f)) { startActivity(Intent(this, OpenActivity::class.java).setData(f.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); return }
        recent.add(f.uri)
        runCatching { startActivity(Intent.createChooser(recent.view(f), f.name).takeIf { recent.app(f) == null } ?: recent.view(f)) }
            .onFailure { notice("Nothing on this phone opens ${f.name}", null) }
    }

    // Edit this menu: menu.json to Claude (or anywhere), with how to give it back.
    // Hands words to the person's agent app (Claude), or a chooser.
    // Hands text (and maybe one attached file) to the default agent. Every
    // tap shows something: the agent opening, or why not, with Copy instead.
    fun askAgent(text: String, title: String, attach: android.net.Uri? = null) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).putExtra(Intent.EXTRA_SUBJECT, title)
        if (attach != null) {
            send.putExtra(Intent.EXTRA_STREAM, attach).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = android.content.ClipData.newRawUri(attach.lastPathSegment, attach)
        }
        val agent = agents.default()
        val direct = agent?.let { Intent(send).setPackage(it.app) }?.takeIf { packageManager.resolveActivity(it, 0) != null }
        val opened = runCatching { startActivity(direct ?: Intent.createChooser(send, title)) }
        if (opened.isFailure) android.util.Log.w("Boldly", "agent hand-off failed", opened.exceptionOrNull())
        when {
            opened.isFailure -> notice("${agent?.name ?: "No agent"} couldn't take it", "Copy instead" to { copy(text, title) })
            direct == null && agent != null -> notice("${agent.name} doesn't take shared text, so pick an app", "Copy instead" to { copy(text, title) })
            else -> notice("Opening ${agent?.name ?: "your agent"}…", "Copy instead" to { copy(text, title) })
        }
    }

    private fun copy(text: String, title: String) {
        getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText(title, text))
        notice("Copied. Paste it into ${agents.name}", null)
    }

    // Adds one of yours to the hold menu, as menu.json's {"run": name}.
    fun addToMenu(name: String, label: String) {
        val m = folder.menu()
        val items = m.optJSONArray("items") ?: org.json.JSONArray().also { m.put("items", it) }
        items.put(org.json.JSONObject().put("run", name).put("label", label))
        folder.write("menu.json", m)
    }

    // Edit this menu: menu.cue in the code view (Edit, Try it, Undo; Give
    // to the agent is a button there).
    private fun editMenu() = code.open("Hold menu", "file", "menu.cue")

    // Your files: everything in the Boldly folder, each opening the code view.
    // Grouped by what they're for, each row a name with its file under it.
    fun yourFiles() {
        fun row(title: String, file: String, glyph: Int, kind: String, name: String) = AskSheet.Row(title, file, glyph) { code.open(title, kind, name) }
        val own = listOf(Triple("home", "Home", R.drawable.g_home), Triple("dock", "Dock", R.drawable.g_dock), Triple("theme", "Look", R.drawable.g_look),
            Triple("menu", "Hold menu", R.drawable.g_list), Triple("agents", "Agents", R.drawable.g_person))
            .filter { folder.file(it.first).exists() }.map { (s, t, g) -> row(t, "$s.cue", g, "file", "$s.cue") }
        val widgets = widgets.names().map { n -> row(widgets.spec(n)?.optString("title")?.ifEmpty { null } ?: n, "widgets/$n.cue", R.drawable.g_widget, "widget", n) }
        val routines = engine.routines().map { (n, r) -> row(r.optString("title", n), "routines/$n.cue", R.drawable.g_routine, "routine", n) }
        val apps = store.made.filter { it.made && !it.tool }.map { a -> row(a.label, "apps/${a.cls}/", R.drawable.g_app, "app", a.cls) }
        ask.groups("Your files", "What this home is made of. Tap one to see it, change it, or give it to ${agentName()}.",
            listOf("Home and look" to own, "Widgets" to widgets, "Routines" to routines, "Apps" to apps))
    }

    private fun setDrift(i: Int) {
        val mode = listOf("off", "gentle", "lively")[i]
        val had = setup.theme.optJSONObject("drift")
        // Switching keeps nothing tuned for the other feel.
        setup.theme.put("drift", if (had != null) org.json.JSONObject().put("mode", mode) else mode)
        folder.write("theme.json", setup.theme)
        reload()
        main.postDelayed({ background.wake(stage.width / 2f, stage.height / 2f) }, 350)
    }

    // Puts home's picture on the lock screen. It replaces the person's lock
    // picture, so this says so first and whether it can be put back.
    private fun matchLock() {
        val back = if (lock.canKeep) "Your current lock picture is kept, and you can put it back from this menu."
            else "Android doesn't let Boldly keep a copy of your current lock picture. Putting it back later shows your home-screen wallpaper there instead."
        ask.confirm("Match your lock screen?", "Your lock screen gets the same picture as home, light or dark with Look.\n\n$back", "Match") {
            io.execute { runCatching { lock.match(setup.background, folder.dir, setup.dark) }.onSuccess { main.post { notice("Lock screen matches home", "Undo" to { unmatchLock() }) } }.onFailure { main.post { notice("Couldn't set the lock screen: ${it.message}", null) } } }
        }
    }

    // Android's own preview sets it, home and lock screen or just one, so
    // nothing changes unless the person picks it there.
    private fun useWallpaper() {
        val pick = Intent(android.app.WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
            .putExtra(android.app.WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, StrandsWallpaper.component(this))
        ask.confirm("Use Boldly's lines as your wallpaper?", "The same moving lines show when you switch apps and on the lock screen, light or dark with Look. They move only while they're on screen, and stay still in battery saver.\n\nAndroid shows a preview first; nothing changes until you pick it there.", "Show preview") {
            runCatching { startActivity(pick) }.recoverCatching { startActivity(Intent(android.app.WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)) }
                .onFailure { notice("This phone doesn't offer moving wallpapers", null) }
        }
    }

    private fun backgroundRow() = Part.Row(MenuItem("Background", menu.mark(R.drawable.g_picture), "Boldly's lines or your photo") { backgrounds.open() })

    val backgrounds by lazy { BackgroundSheet(this) }
    val lockMatching get() = lock.matching
    val pageSides get() = pages.sides

    // The background picker's live preview; null puts back the saved one.
    fun previewBackground(name: String?, focus: Float) {
        if (name == null) { background.focus = setup.focus; lookFor = null; paintWindow(); return }
        background.focus = focus
        val shown = if (setup.dark) Backgrounds.night(name) else name
        val key = "pick $shown"
        if (lookFor != key) { lookFor = key; loadBackground(shown) }
    }

    // Keeps the picked background in theme.cue, for light and dark, like
    // Claude would write it. The phone's wallpaper and lock screen change
    // only when asked (null leaves the phone's wallpaper alone).
    fun keepBackground(name: String, focus: Float, phone: Boolean?, lockToo: Boolean) {
        val t = setup.theme
        t.put("background", name)
        t.put("focus", Math.round(focus * 1000) / 1000.0)
        (t.optJSONObject("dark") ?: org.json.JSONObject().also { t.put("dark", it) }).put("background", Backgrounds.night(name))
        folder.write("theme.json", t)
        // The preview already shows this picture: no second load and fade.
        val dark = setup.dark
        val shown = if (dark) Backgrounds.night(name) else name
        if (lookFor == "pick $shown") lookFor = shown + if (shown.startsWith("lines/") && dark) " dark" else ""
        reload()
        if (phone == true) io.execute {
            runCatching { BackgroundSheet.setPhone(this, shown, dark, focus) }
                .onFailure { main.post { notice("Couldn't set the phone's wallpaper: ${it.message}", null) } }
        }
        if (lockToo && !lock.matching) io.execute {
            runCatching { lock.match(shown, folder.dir, dark) }.onSuccess { main.post { notice("Lock screen matches home", "Undo" to { unmatchLock() }) } }.onFailure { main.post { notice("Couldn't set the lock screen: ${it.message}", null) } }
        } else if (!lockToo && lock.matching) unmatchLock()
    }

    private fun changeWallpaper() {
        runCatching { startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Wallpaper")) }
    }

    private fun unmatchLock() = io.execute { runCatching { lock.undo() }; main.post { notice("Lock screen put back", null) } }

    // The Look row: writes theme.json "look", like Claude would.
    private fun setLook(i: Int) {
        setup.theme.put("look", listOf("auto", "light", "dark")[i])
        folder.write("theme.json", setup.theme)
        reload()
    }

    // The whole Boldly folder as one Markdown file, to the Claude app or anywhere.
    private fun share() = io.execute {
        val f = File(cacheDir, "share/boldly-setup.md")
        f.parentFile?.mkdirs()
        f.writeText(Swap.setup(folder.dir))
        val send = Intent(Intent.ACTION_SEND).setType("text/markdown")
            .putExtra(Intent.EXTRA_STREAM, Shared.URI)
            .putExtra(Intent.EXTRA_SUBJECT, "My Boldly home")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = android.content.ClipData.newRawUri("boldly-setup.md", Shared.URI)
        main.post { startActivity(Intent.createChooser(send, "Share my setup")) }
    }

    private fun undo() = io.execute {
        if (folder.undo()) main.post { reload(); notice("Change undone", null) }
    }

    private var bar: View? = null

    // A small note just above the dock, with one action. Goes by itself.
    // An app that newly offers capabilities: said once on home, with Look,
    // which shows everything it offers before anything is turned on.
    // Only apps: a plugin is a script the person made in Terminal themselves.
    // All the new ones make one card, said once.
    private val offerCard by lazy { OfferCard(this) }
    // A newer Boldly: its own card, after any offer.
    private val updates by lazy { Updates(this) }
    fun onHome() = resumed
    fun busy() = offerCard.showing
    private fun updateNews() {
        if (!resumed) return
        updates.bottom = home.dock.height + home.paddingBottom + dp(16f).toInt()
        updates.resumed()
    }
    private fun offerNews() {
        if (!resumed) return
        val fresh = engine.offers.fresh()
        if (fresh.isEmpty()) return
        fresh.forEach { engine.offers.told(it) }
        val apps = fresh.filter { it.plugin.isEmpty() }
        offerCard.show(apps, setup.look, home.dock.height + home.paddingBottom + dp(16f).toInt())
    }

    // Turns one of Boldly's built-in packs on or off (What Boldly can do),
    // with its example apps, and says so with Undo.
    fun setPack(id: String, on: Boolean, cause: String, done: () -> Unit) {
        io.execute {
            engine.setPack(id, on, cause)
            store.refreshMade()
            runCatching { folder.writeCapabilities(engine.list()) }
            main.post {
                reload(); done()
                notice("${engine.packs.of(id).title} ${if (on) "is on" else "is off"}", "Undo" to { setPack(id, !on, "undo", done) })
            }
        }
    }

    // long: for an Undo of something bigger (a whole page), it stays 20 s.
    fun notice(text: String, action: Pair<String, () -> Unit>?, long: Boolean = false) {
        bar?.let { stage.removeView(it) }
        val look = setup.look
        val pill = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(26f); setColor(0xF21A2444.toInt()) }
            elevation = dp(6f)
            val p = dp(18f).toInt()
            setPadding(p, dp(12f).toInt(), p, dp(12f).toInt())
            // The words wrap; the button always keeps its room.
            addView(android.widget.TextView(context).apply { this.text = text; textSize = 15f; setTextColor(0xFFFFFFFF.toInt()); maxLines = 3 },
                android.widget.LinearLayout.LayoutParams(-2, -2, 1f))
            if (action != null) addView(android.widget.TextView(context).apply {
                isSingleLine = true
                this.text = action.first; textSize = 15f
                setTextColor(Wash.blend(look.accent, 0xFFFFFFFF.toInt(), 0.55f))
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                setPadding(dp(22f).toInt(), 0, 0, 0)
                setOnClickListener { bar?.let { stage.removeView(it) }; bar = null; action.second() }
            })
            alpha = 0f
            translationY = dp(12f)
        }
        val bottom = home.dock.height + home.paddingBottom + dp(20f).toInt()
        stage.addView(pill, FrameLayout.LayoutParams(-2, -2, android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL).apply { bottomMargin = bottom; leftMargin = dp(16f).toInt(); rightMargin = dp(16f).toInt() })
        pill.animate().alpha(1f).translationY(0f).setDuration(200).setInterpolator(ease).start()
        bar = pill
        main.postDelayed({ if (bar === pill) { pill.animate().alpha(0f).setDuration(200).withEndAction { stage.removeView(pill) }.start(); bar = null } }, if (long) 20_000L else 8000L)
    }

    private fun applied(intent: Intent) {
        // From Terminal, already approved: one of yours onto home.
        // From an app made from files (its code button): "apps/<name>".
        intent.getStringExtra("code")?.let { c -> intent.removeExtra("code"); stage.post { if (c.startsWith("apps/")) c.removePrefix("apps/").substringBefore('/').let { n -> code.open(store.made(n)?.label ?: n, "app", n) } } }
        intent.getStringExtra("allow")?.let { k -> intent.removeExtra("allow"); stage.post { engine.offers.found.firstOrNull { it.key == k }?.let { abilities.approve(it) } } }
        intent.getStringExtra("allapps")?.let { n -> val on = intent.getBooleanExtra("on", true); intent.removeExtra("allapps"); stage.post { showInAllApps(n, on) } }
        intent.getStringExtra("place")?.let { n -> intent.removeExtra("place"); stage.post { abilities.place(n) } }
        // Open Put together, optionally with one of yours (casa.cassidy.boldly.PUT_TOGETHER, extra "name").
        // Open the Playground, optionally with one of yours (casa.cassidy.boldly.PLAYGROUND, extra "name").
        if (intent.action == "casa.cassidy.boldly.PLAYGROUND") { val n = intent.getStringExtra("name"); intent.action = null; stage.post { if (n != null) abilities.playEdit(n) else abilities.play() } }
        if (intent.action == "casa.cassidy.boldly.PUT_TOGETHER") { val n = intent.getStringExtra("name"); intent.action = null; stage.post { if (n != null) abilities.edit(n) else abilities.compose(org.json.JSONArray(), "") } }
        if (!intent.hasExtra("applied")) return
        val n = intent.getIntExtra("applied", 0)
        intent.removeExtra("applied")
        reload()
        // A new app: say where it is, and open it from here.
        intent.getStringExtra("newapp")?.let { a -> intent.removeExtra("newapp"); store.made(a)?.let { app -> stage.post { notice("${app.label} is in All apps, under New", "Open" to { launch(app, Rect()) }) }; return } }
        stage.post { notice(if (n == 1) "Home changed" else "Home changed ($n files)", "Undo" to { undo() }) }
    }

    // Opens All apps and flings it down and up a few times while the
    // readout counts frames, then shows the result on the readout.
    private fun scrollTest() {
        prefs.edit().putBoolean("meter", true).apply()
        meter.show(true)
        meter.mark = "scroll test running…"
        settle(true)
        val v = dp(5000f).toInt()
        val steps = listOf(500L to v, 1700L to -v, 2900L to (v * 1.6f).toInt(), 4100L to -(v * 1.6f).toInt(), 5300L to v / 2, 6300L to -v)
        main.postDelayed({ meter.reset() }, 450)
        steps.forEach { (at, vel) -> main.postDelayed({ scroll.fling(vel) }, at) }
        main.postDelayed({
            meter.mark = "scroll test: " + meter.summary()
            settle(false)
        }, 7600)
    }

    // The hint fades a little each time All apps is opened, gone after five.
    private fun opened() {
        prefs.edit().putInt("opens", prefs.getInt("opens", 0) + 1).apply()
        hintFade()
    }

    private fun hintFade() {
        val n = prefs.getInt("opens", 0)
        val a = (1f - n / 5f).coerceIn(0f, 1f) * 0.8f
        // Only the chevron fades: the page dots stay, so a page is always findable.
        android.animation.ValueAnimator.ofFloat(home.hint.fade, a).setDuration(300).apply { addUpdateListener { home.hint.fade = it.animatedValue as Float } }.start()
        home.hint.isClickable = a > 0f
    }

    // Opens or closes the sheet from wherever it is now.
    private fun settle(toOpen: Boolean, velocity: Float = 0f) {
        open = toOpen
        sheetMoving = true
        val target = if (toOpen) 0f else stage.height.toFloat()
        val distance = abs(sheet.translationY - target)
        val time = if (abs(velocity) > 300) (distance / abs(velocity) * 1000 * 1.6f).toLong() else (distance / stage.height * 360).toLong()
        sheet.animate().translationY(target).setDuration(time.coerceIn(140, 360)).setInterpolator(ease).withEndAction {
            sheetMoving = false
            if (!toOpen) { scroll.scrollTo(0, 0); fillAll() }
            // The screen's height may have changed on the way.
            restSheet()
        }.start()
        backCallback(toOpen || pages.showing)
    }

    // Puts a sheet that nothing is moving back fully open or fully closed.
    private fun restSheet() {
        if (stage.dragging) return
        val y = SheetRest.target(sheet.translationY, stage.height.toFloat(), open, false, sheetMoving) ?: return
        sheet.translationY = y
    }

    fun backCallback(on: Boolean) {
        if (Build.VERSION.SDK_INT < 33) return
        val d = onBackInvokedDispatcher
        (back as? OnBackInvokedCallback)?.let { d.unregisterOnBackInvokedCallback(it) }
        back = null
        if (on) back = OnBackInvokedCallback { goBack() }.also { d.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, it) }
    }

    // Back goes up one level: a folder, then All apps.
    private fun goBack() {
        if (ask.showing) { ask.close(); return }
        if (catchup.back()) return
        if (code.showing) { code.back(); return }
        // Back on the first choice is "not now": it isn't asked again, and the home-screen offer comes next.
        if (firstRun.showing) { firstRun.close(); agents.asked = true; offerHome(); return }
        if (abilities.card.showing) { abilities.card.close(); return }
        if (arrange.closeFolder()) { if (!open) backCallback(pages.showing); return }
        if (open) { settle(false); return }
        pages.home()
    }

    @Deprecated("Android 12 and older")
    override fun onBackPressed() = goBack()

    // What's on screen, for the screen tests (launcher/test/screens):
    //   adb shell dumpsys activity casa.cassidy.boldly/.HomeActivity state
    // One "key value" per line: the sheet, the pages, every layer over home,
    // and where each home and dock tile is, since uiautomator can't see them.
    override fun dump(prefix: String, fd: java.io.FileDescriptor?, writer: java.io.PrintWriter, args: Array<out String>?) {
        if (args?.firstOrNull() != "state") return super.dump(prefix, fd, writer, args)
        val h = stage.height.toFloat()
        val y = sheet.translationY
        writer.println("resumed $resumed")
        writer.println("sheet " + when { y == 0f -> "open"; y >= h -> "closed"; else -> "between" } + " ${y.toInt()} ${h.toInt()} ${if (open) "opening" else "closing"}")
        writer.println("pages ${pages.position}")
        writer.println("menu ${menu.showing}")
        writer.println("waiting $waiting")
        writer.println("arrange ${arrange.sheetOpen} ${arrange.busy}")
        writer.println("touch ${stage.lastTouch}")
        (stage.indexOfChild(sheet) + 1 until stage.childCount).map { stage.getChildAt(it) }
            .filter { it !== meter && it.visibility == View.VISIBLE && it.alpha > 0f && it.width > 0 }
            .forEach { writer.println("layer ${it.javaClass.simpleName.ifEmpty { it.javaClass.name.substringAfterLast('.') }} ${it.width}x${it.height} clickable=${it.isClickable} \"${firstWords(it).take(40)}\"") }
        val at = IntArray(2)
        fun tiles(where: String, grid: HomeGrid) {
            grid.getLocationOnScreen(at)
            grid.tiles.forEach { t ->
                val s = grid.spot(t.key) ?: return@forEach
                val label = when (t) { is Tile.AppTile -> t.app.label; is Tile.FolderTile -> t.name; is Tile.RoutineTile -> t.title; is Tile.WidgetTile -> "widget"; else -> return@forEach }
                writer.println("tile $where ${at[0] + s.centerX()} ${at[1] + s.centerY()} ${label.replace('\n', ' ')}")
            }
        }
        tiles("dock", arrange.dock)
        tiles("home", arrange.home)
    }

    // The first words in a view, so a layer in the state says what it is.
    private fun firstWords(v: View): String = when (v) {
        is android.widget.TextView -> v.text?.toString().orEmpty().replace('\n', ' ')
        is android.view.ViewGroup -> (0 until v.childCount).asSequence().map { firstWords(v.getChildAt(it)) }.firstOrNull { it.isNotBlank() }.orEmpty()
        else -> ""
    }

    // Pressing Home while Boldly is showing closes whatever is open.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        closeAll()
        backCallback(false)
        applied(intent)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        // Back from elsewhere, not the home screen yet, nothing being asked: offer it.
        // The first choice left with Home comes back; after it, the offer.
        if (agents.asked) main.postDelayed({ if (resumed) offerHome() }, 1200)
        else if (!firstResume && !firstRun.showing && !safe) main.postDelayed({ if (resumed && !agents.asked) firstRun.maybe() }, 800)
        firstResume = false
        // Back on home: any answer Boldly asked for has come (it arrives
        // before this), or the screen was left another way, by Home or recent
        // apps, and won't answer. Either way, leaving cleans up again.
        waiting = false
        stage.post { restSheet() }
        main.postDelayed({ offerNews() }, 1500)
        main.postDelayed({ updateNews() }, 2500)
        main.removeCallbacks(tick)
        main.post(tick)
        background.resume()
        if (android.os.SystemClock.uptimeMillis() - unlocked < 3000) { unlocked = 0L; moment.play(moment.next(setup), setup, folder.dir); background.wake(stage.width / 2f, stage.height * 0.8f, unlock = true) }
        store.refresh()
        casa.cassidy.boldly.link.Link.resume(this)
        main.postDelayed({ showNotice() }, 600)
        main.postDelayed({ maker.resumed() }, 400)
        catchup.resumed()
        firstRun.back()
    }

    // A change that came over the link with Claude: home reloads by itself
    // (the folder is watched), this says so and offers Undo.
    fun changed(n: Int, by: String) {
        reload()
        stage.post { notice(if (n == 1) "$by changed your home" else "$by changed your home ($n files)", "Undo" to { undo() }) }
    }

    @SuppressLint("WrongConstant")
    private fun pullDownShade() = runCatching {
        val sb = getSystemService("statusbar")
        sb.javaClass.getMethod("expandNotificationsPanel").invoke(sb)
    }

    // The root: decides whether a drag belongs to the sheet (up from home,
    // down from the top of All apps), the notification shade (down on home)
    // or the view under the finger, and notices a hold on empty home space.
    @SuppressLint("ViewConstructor", "ClickableViewAccessibility")
    inner class Stage : FrameLayout(this@HomeActivity) {
        // background, home, the pages beside it, the All apps sheet: everything after them is a layer.
        private val BASE = 4
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var originY = 0f
        private var start = 0f
        private var atTop = true
        var dragging = false
            private set
        // A sideways drag between home and its pages.
        private var paging = false
        private var startAt = 0f
        private var tracker: VelocityTracker? = null
        // True for a gesture that started on something open over home: home sits it out.
        private var layer = false
        private val holdEmpty = Runnable { if (!dragging && !open) { performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); holdHome(downX, downY) } }

        // The last touch, for the screen tests: how it went and who took it.
        var lastTouch = "none"
            private set
        private var moves = 0

        override fun dispatchTouchEvent(e: MotionEvent): Boolean {
            if (tracker == null) tracker = VelocityTracker.obtain()
            tracker!!.addMovement(e)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> moves = 0
                MotionEvent.ACTION_MOVE -> moves++
            }
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL)
                lastTouch = "${if (e.actionMasked == MotionEvent.ACTION_UP) "up" else "cancel"} moves=$moves dy=${(e.y - downY).toInt()} layer=$layer paging=$paging dragging=$dragging"
            return super.dispatchTouchEvent(e)
        }

        // A drag that won't get its finger lift (home left, menus closed for
        // it): the sheet goes to whichever end it was nearer.
        fun endDrag() {
            if (!dragging) return
            dragging = false
            settle(SheetRest.dropped(sheet.translationY, height.toFloat()))
        }

        override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
            // A sheet left part way, with nothing moving it, goes back to rest
            // first, whatever the touch lands on: it must never sit over the dock.
            if (e.actionMasked == MotionEvent.ACTION_DOWN && !dragging) restSheet()
            if (e.actionMasked == MotionEvent.ACTION_DOWN) layer = LayersView.owned(this, BASE, e.x, e.y) || arrange.sheetOpen || menu.showing
            if (layer) return false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    down(e)
                    if (pages.catch()) { paging = true; startAt = pages.position; return true }
                    // Catching the sheet mid-animation takes it over.
                    if (sheet.translationY != 0f && sheet.translationY != height.toFloat()) {
                        // Nearly open: it finishes at once and the touch scrolls the list,
                        // rather than catching a sheet that can't go any higher.
                        if (open && sheet.translationY < height * 0.2f) { sheet.animate().cancel(); sheetMoving = false; sheet.translationY = 0f; return false }
                        sheet.animate().cancel(); sheetMoving = false; begin(e); return true
                    }
                }
                MotionEvent.ACTION_MOVE -> return decide(e)
            }
            return false
        }

        private fun down(e: MotionEvent) {
            downX = e.x; downY = e.y; dragging = false; paging = false
            if (!open) this@HomeActivity.background.wake(e.x, e.y)
            atTop = scroll.scrollY == 0
            tracker?.clear()
            tracker?.addMovement(e)
        }

        private fun decide(e: MotionEvent): Boolean {
            if (dragging || paging) return true
            // A sheet over home (Capabilities, Put together, a folder) keeps its own drags.
            if (arrange.sheetOpen || menu.showing) return false
            val dx = e.x - downX
            val dy = e.y - downY
            // Sideways: to a page beside home and back. A card on home keeps
            // its own sideways swipe (it's put away that way).
            if (!open && !arrange.busy && abs(dx) > slop && abs(dx) > abs(dy) * 1.2f &&
                (pages.showing || (pages.can(if (dx > 0) -1 else 1) && !home.onCard(downX, downY)))) {
                removeCallbacks(holdEmpty)
                menu.dismiss()
                pages.grab()
                paging = true
                startAt = pages.position
                return true
            }
            // Up and down on a page scroll it.
            if (pages.showing) return false
            if (abs(dy) < slop || abs(dy) < abs(dx) * 1.2f) {
                if (abs(dx) > slop) removeCallbacks(holdEmpty)
                return false
            }
            removeCallbacks(holdEmpty)
            if (!open && dy < 0) { begin(e); return true }
            if (!open && dy > 0) { pullDownShade(); return false }
            if (open && dy > 0 && atTop) { begin(e); return true }
            return false
        }

        private fun begin(e: MotionEvent) {
            dragging = true
            menu.dismiss()
            // From where the finger went down, not where the drag was noticed:
            // a quick flick can arrive as a few big moves, and none of that
            // travel may be lost.
            originY = downY
            sheet.animate().cancel()
            start = sheet.translationY
            sheetMoving = false
            // The move that started it counts too.
            sheet.translationY = (start + e.y - originY).coerceIn(0f, height.toFloat())
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (layer) return true
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    // Caught here already (the sheet or the pages mid-move): keep that.
                    if (dragging || paging) return true
                    // Nothing under the finger wanted it: empty space.
                    down(e)
                    if (!open) postDelayed(holdEmpty, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging && !paging) decide(e)
                    if (paging) pages.drag(startAt - (e.x - downX) / width.coerceAtLeast(1))
                    else if (dragging) sheet.translationY = (start + e.y - originY).coerceIn(0f, height.toFloat())
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    removeCallbacks(holdEmpty)
                    if (paging) {
                        tracker!!.computeCurrentVelocity(1000)
                        pages.settle(if (e.actionMasked == MotionEvent.ACTION_UP) tracker!!.xVelocity else 0f)
                        paging = false
                    }
                    // A flick whose moves never arrived (the window was still
                    // settling after coming back): only the finger's lift says
                    // it travelled, so decide on that.
                    val unseen = !dragging && !paging && moves == 0 && e.actionMasked == MotionEvent.ACTION_UP &&
                        abs(e.y - downY) > abs(e.x - downX) * 1.2f &&
                        (if (open) e.y > downY && atTop else e.y < downY) && decide(e)
                    if (dragging) {
                        // Where the finger let go, even if no move came after the last.
                        if (e.actionMasked == MotionEvent.ACTION_UP) sheet.translationY = (start + e.y - originY).coerceIn(0f, height.toFloat())
                        tracker!!.computeCurrentVelocity(1000)
                        val v = if (unseen) (e.y - downY) / (e.eventTime - e.downTime).coerceAtLeast(1) * 1000 else tracker!!.yVelocity
                        val toOpen = when {
                            v < -800 -> true
                            v > 800 -> false
                            else -> sheet.translationY < height / 2f
                        }
                        if (toOpen && !open) main.postDelayed({ opened() }, 400)
                        settle(toOpen, v)
                    }
                    // A touch that never became a drag leaves nothing part way.
                    if (!dragging) restSheet() else dragging = false
                }
            }
            return true
        }
    }
}
