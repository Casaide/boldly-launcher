# The Boldly folder

This folder is the Boldly home screen. Each file below sets one part of it.
The launcher watches the folder: save a file and the home screen changes
within about a second. Edit the files in place; nothing else is needed.

- `home.cue`: the clock, the date, cards, and the apps and folders above
  the dock.
- `dock.cue`: the apps along the bottom.
- `theme.cue`: the background, colours and motion.
- `menu.cue`: what holding empty home (and holding an app) offers. See
  "menu.cue" below.
- `widgets/<name>.cue`: one file per widget, a small live window on the
  home screen that can open a full view. See "Widgets" below.
- `pages/<name>.cue`: one file per page beside home (swipe right on home
  for the page on the left). See "Pages" below.
- `plugins/<name>/plugin.cue`: an app or website turned into capabilities
  (a news feed cut down, or a site the person is signed in to). See
  "Plugins" below.
- `apps.json`: written by the launcher. Every app on the phone (`label`,
  `pkg`) and which app fills each role. Read it; don't edit it.
- `status.json`: written by the launcher after every change. For each file,
  whether it was used and any problems. Read it after an edit.

Files are plain CUE: `key: value`, one a line, no outer braces, quotes only
for text, `//` comments (kept when Boldly saves). JSON is CUE too, so JSON
works as well, and an older `home.json` is still read (it becomes `home.cue`
the first time it's saved; when both are there, the `.cue` is used).
`apps.json`, `status.json` and `capabilities.json` are written by Boldly for
programs and stay JSON. A key you leave out keeps its default. If a file can't be
read (a typo, a wrong type, too many items), the launcher keeps the last
copy that worked and says why in `status.json`. A key it doesn't know is
skipped and noted, and the rest is used.

## Apps

An app is its package name, like `"org.mozilla.firefox"`, or a role:
`"@phone"`, `"@messages"`, `"@camera"`, `"@browser"`, `"@email"`, `"@maps"`,
`"@music"`, `"@calendar"`, `"@settings"`, `"@agent"` (Claude or another
assistant app), `"@terminal"`, `"@editor"`, `"@notes"`. A role means whichever app the phone uses for it.
Take package names from `apps.json`. Apps that aren't on the phone are left
out and noted in `status.json`.

## home.cue

```cue
clock: {show: true, hours: 24}
date: true
items: [
	"org.mozilla.firefox",
	"@maps",
	{
		folder: "Social"
		apps: ["org.thoughtcrime.securesms", "com.whatsapp"]
	},
]
cards: [{title: "Gym door", text: "4821#"}]
```

- `clock.show`: true or false. `clock.hours`: 12 or 24.
- `date`: show the date under the clock.
- `catchup`: the catch-up line under the date (who wrote, missed calls; a
  tap opens catch-up from the top). True unless set to false. The
  `catchup` widget shows the same on the grid.
- `items`: up to 24 things, in order, flowing into rows of four just above
  the dock. Each is an app, a folder `{ "folder": "Name", "apps": [ …up to 12 ] }`,
  or a widget `{ "widget": "today", "size": [4, 2] }` (see Widgets).
  Any item may take `"size": [columns, rows]` (each 1 to 4, default [1, 1]).
  Kinds the launcher doesn't know yet are skipped and noted. (`apps` is an
  older name for a list of app items and still works.)
- The person also arranges home by hand: dragging apps from All apps to home
  or the dock, moving them, dropping one on another to make a folder, and
  removing them. Those changes are written into `items` here and `apps` in
  dock.cue, keeping your other keys. Read the file again before editing it.
- `cards`: up to 4 cards above the apps. `text` is needed (at most 280
  characters, new lines allowed); `title` is optional.
  The person can swipe a card away. That hides it on the phone and leaves
  this file alone; changing a card's title or text shows it again. Remove
  cards that are no longer needed.

- `pages`: which pages sit beside home, nearest first:
  `pages: {left: ["glance"], right: []}`. Up to 3 a side, each a file in
  `pages/`. Without this key there's one page on the left, `glance`;
  `pages: {left: []}` turns it off. See "Pages".

Yours (routines) can also show in All apps as apps: home.cue
`"allApps": ["torch-switch"]` lists them by routine name. Each shows with the
"yours" icon and glows while it's on (torch). Off unless listed.

## agents.cue

The person's AI apps and which one helps by default. Every place Boldly
offers help (hold home, Give to, Ask in Put together, `"@agent"`) goes to the
default; holding the agent's icon offers the others.

```cue
default: "claude"
agents: [
	{id: "claude", name: "Claude", app: "com.anthropic.claude"},
	{id: "chatgpt", name: "ChatGPT", app: "com.openai.chatgpt"},
	{id: "qvac", name: "QV.AC", app: "io.tether.qvac.workbench"},
]
```

Agents are plain apps: Boldly shares text or files to them, and they answer
by sharing a reply back (Open with Boldly). status.json lists which are
installed and what each takes.

## maps.cue

Which map app Boldly hands places and directions to, until Boldly has a map
of its own. `"@maps"` follows it too.

```cue
default: "app.organicmaps"
```

Left out, Boldly uses the app Android opens map links with, or asks once
which one when there are several. Organic Maps, OsmAnd, Magic Earth, Google
Maps and Waze get their own directions links; any other map app gets the
place. The capabilities are `maps.show` (`to` or `lat`/`lon`, `name`),
`maps.search` (`what`, near where the phone is), `maps.directions` (the
same as show, plus `by`: drive, walk, cycle or transit), `maps.apps` and
`maps.use` (`app`). Use these names in routines, not an app's own links:
Boldly's own map will answer the same ones later. Every place in an answer,
and every calendar event with a where, offers Directions and Open in maps.

## Saved codes

Loyalty cards, tickets, boarding passes, Wi-Fi and any QR code or barcode,
kept to show at a till or a gate. They are not files in this folder: a code
can be a Wi-Fi password or a boarding pass, so Boldly keeps them in its own
storage on the phone and they are never synced or shared with the setup.
Use the capabilities: `code.list` (names, kinds and a line such as "Link ·
example.com", never what a code says), `code.get` (`code`: an id or a name;
gives `text`, and asks the person every time), `code.show` (`code`; full screen and bright for two minutes),
`code.scan` (the camera), `code.pick` (a picture), `code.save` (`text`,
`name`, `format` such as "QRCode", "EAN13", "Code128", "Aztec", "PDF417";
QR code when left out), `code.rename` (`code`, `name`) and `code.remove`
(`code`, always asks). The person can also share a screenshot to Boldly
("Save code"). The Codes app (`apps/codes`) is made only of these.

## catchup.cue

How catch-up sorts what's waiting. Catch-up reads the phone's notifications
on the phone only (once the person allows notification access) and never
sends them anywhere. It keeps the last three days in Boldly's own private
storage, not in this folder, so the person can look back after clearing;
older than three days goes by itself.

An app that offers `message.since` and `message.read` (Ekho does, for saved
contacts, machines and ntfy topics) can hand its messages to catch-up
directly. They show as their own cards, with a title, a picture from the
topic's own server, how urgent they are, a link, and Mark read, which marks
them read in the app and clears its notification. Catch-up asks once per app,
and runs `message.since` only after the person picks Always. While the app
answers, its own notifications are left out of catch-up.

```cue
hide: ["com.strava", "com.android.vending"]
```

- `hide`: apps catch-up leaves out, by package name. Nothing from them is
  shown or kept, and what was kept is forgotten when an app is added.

A message in another language gets Translate, which hands just that
message to a translator app on the phone; where the app sends text back,
the translation shows under the message. Ask (your agent) shows exactly
what goes before it's shared.
- `names`: the names you go by, such as `["Sam", "Sammy"]`. A group
  message that names one of them (whole word, `@` or not), or that its app
  says mentions or replies to you, comes up with the people instead of
  under Can wait. Empty: groups wait.
- `quiet`: quiet times that hold things back from catch-up for a while.
  Each rule has `from` and `until` ("22:00", "07:00"; past midnight is
  fine), `what` ("mail", "groups", "people", "apps" or "all") or `apps`
  (package names), and optional `days` (["mon", "tue"], the day it
  starts). Held things show as held, with when they come, and Show now
  brings them in. A call, a one-time code, a priority conversation or
  someone in `starred` is never held. Android's own notifications are
  untouched.
- `starred`: names never held by quiet times, such as `["Mum"]`.

```cue
quiet: [
	{what: "mail", from: "18:00", until: "09:00", days: ["mon", "tue", "wed", "thu", "fri"]},
	{what: "groups", from: "22:00", until: "07:00"},
]
starred: ["Mum"]
```

Mornings (5:00 to 10:59) and evenings (18:00 to 23:59), the line under the
clock is a short brief once a day: the first event and who wrote or called
overnight in the morning; what's still waiting and how tomorrow starts in
the evening. Opening catch-up puts it away until the next one. The
`catchup.brief` capability gives the same brief to a routine.

## Memory

Off until the person turns it on. With `remember: 365` in catchup.cue
(days; 0 is off), Boldly keeps the messages catch-up sees that hold a price,
a day or time, a promise, a phone number or an address, whole, so a question
months later ("what did the plumber say about the boiler?") gets their own
words back. Only on this phone, in Boldly's private storage; never codes,
newsletters or apps in `hide`. Turning it off forgets everything kept.

Capabilities: `memory.find` (`words`: the question; asks every time; gives `found`, each with
`who`, `app`, `day`, `text` and `facts`), `memory.list` (`who` to narrow it; no message text;
`on`, `days`, `kept`, `people`), `memory.ask` (opens Remember, `words` fill
the question), `memory.keep` (`days`, 0 turns it off and forgets) and
`memory.forget` (`id`, or `who` for everything from one person). The
Remember app (apps/remember) is made only of these.

## dock.cue

```cue
apps: ["@phone", "@messages", "@camera", "@browser"]
labels: true
```

- `apps`: up to 5 apps.
- `labels`: show app names under the dock icons.

## theme.cue

```cue
background: "strands/flight"
morning: "strands/calm"
paper: "#F7F5F0"
ink: "#1A2444"
accent: "#1F6CC4"
drift: "gentle"
motion: {install: "burst", morning: "gentle", unlock: "none"}
```

- `background`: `strands/flight`, `strands/calm`, `strands/warp`, lines
  Boldly draws itself (`lines/<shape>-<colours>`: shape `rise`, `wave`,
  `fan` or `horizon`, colours `sky`, `dusk`, `sea`, `ember` or `ink`; light
  or dark with the look), or the file name of a .jpg, .png or .webp in
  this folder (photos picked with Background in the hold menu go in
  `backgrounds/`). The hold menu's Background writes this, `focus` and
  `dark.background` for you.
- `focus`: where home sits in a picture wider than the screen, 0 (left
  edge) to 1 (right edge). Default 0.5.
- `spread`: the picture slides across the pages beside home as you swipe,
  each page showing the next part of it (default `true`). A picture as
  narrow as the screen grows a little to have room. `false` keeps it still.
- `morning`: the background the first unlock of the morning rises into.
- `paper`, `ink`, `accent`: colours as `#RRGGBB`. Paper is behind
  everything, ink is text, accent is card titles and buttons.
- `drift`: how the strands move on home: `"off"`, `"gentle"` (default:
  the lines keep sliding slowly along themselves while home is on screen,
  and a touch sends a little extra slip from the finger) or `"lively"`
  (more and quicker). `true` means gentle. To fine-tune, give an object:
  `{"mode": "gentle", "always": true, "flow": 5, "pace": 10, "slide": 8,
  "speed": 140, "width": 110, "reach": 120, "settle": 2.5}`: always keeps
  it flowing (false: only after a touch), flow is how far the lines slide
  (dp), pace the seconds for one wave to pass, slide the extra slip from a
  touch (dp), speed how fast that slip travels (dp a second), width its
  length (dp), reach how far to each side of the finger (dp), settle the
  seconds until it has faded. Keys left out keep the mode's values. It
  stops behind All apps, menus and other apps, with the screen off, in
  battery saver, when the phone's animations are off, and before Android 13.
- `motion`: what plays on the first start after install, on the first
  unlock of each morning (4 am to noon) and on every other unlock. Each is
  `burst`, `gentle` or `none`.

## menu.cue

```cue
items: [
	{app: "@agent"},
	{do: "open-file"},
	{app: "@terminal"},
	{do: "capabilities"},
	{do: "playground"},
	{menu: "Add", icon: "plus", items: [{do: "add-widget"}, {do: "add-page"}, {do: "add-folder"}, {do: "make"}]},
	{menu: "Background and look", icon: "look", items: [{do: "look"}]},
	{menu: "Your home", icon: "home", items: [
		{do: "your-files"}, {do: "link"}, {do: "share-setup"}, {do: "edit-menu"},
	]},
	{do: "undo"},
]
apps: {
	"com.anthropic.claude": [{label: "Continue on my Mac", link: "https://..."}]
}
dev: false
```

- `items`: up to 8, in order. Each is one of:
  - A group: `{menu: "Add", icon: "plus", items: [...]}`. A row with › that
    opens its own items in place of the menu, with a way back at the top;
    nothing moves under the finger. Its items are the same kinds as here
    (tiles show as rows inside a group). `icon` is a glyph name (plus, look,
    home, widget, code, list, folder...); `sub` adds a quieter line.
  - `{"app": ...}`: an app or role. Shown as a big round tile at the top (up
    to 4 tiles). Apps that aren't on the phone are left out.
  - `{"view": "codes"}`: an app made of files (`apps/<name>/`, such as
    Codes or Videos), the same way home.cue names one. A tile like an app
    (a row once there are 4 tiles). A name with no folder in `apps/` is left
    out, with a note in status.json.
  - A list from a capability, opened inside the menu: a row that, tapped,
    shows a read's answer under it (the menu grows downwards and scrolls when
    long; nothing above moves). Tapping one of its rows runs `each.run` with
    `each.with`. `{field}` fills in from each item, as in screens. `path` is
    where the list is in the answer; `max` (default 30) caps it; `empty` is
    the next step when there's nothing yet (`run` or `view`). Your codes:

        {label: "Codes", read: "code.list", path: "codes",
         each: {label: "{name}", line: "{line}", mark: "{mark}", hue: "{colour}",
                run: "code.show", with: {code: "{id}"}},
         empty: {label: "Scan a code", run: "code.scan"}}

    `mark` and `hue` draw a letter in a ring of that colour; without them the
    row shows `each.run`'s glyph. An unknown `read` is left out, noted in
    status.json.
  - `{"do": ...}`: `open-file` (a tile: open any file in the app that opens
    it), `recent-files` (files opened from this menu, `max` 1 to 5),
    `look` (Background, Auto, Light, Dark, moving lines and the phone's wallpaper), `background` (just the picker),
    `add-widget`, `add-page` (a new page beside home), `add-folder`, `make` (make something with your agent),
    `your-files`, `link` (Link with Claude Code on a computer, while not
    linked), `undo` (only for a change in the last day), `share-setup`,
    `apply-setup` (review and apply a Boldly setup file), `edit-menu`.
  - `{"label": ..., "link": ...}`: opens the link.
  - `{"files": "Documents"}`: a folder on the phone.
  - `{"run": "torch.set", "with": {"on": true}, "label": "Torch"}`: an
    capability or routine (see "Capabilities").
  - `{"do": "capabilities"}`: the capabilities sheet, called "What Boldly
    can do" on screen. Keep it near the top. It is added anyway unless
    menu.cue says `"capabilities": false`.
  - `{"do": "playground"}`: the Playground, where capabilities join as live
    blocks into a routine. It sits right under What Boldly can do; it is
    added there anyway unless menu.cue places it. The Playground is also in
    All apps, and home.cue or dock.cue can name it as `{tool: "playground"}`.
  Any item can have a `label`. Whatever Boldly offers that the menu doesn't
  place anywhere (Make something, Add a folder, Your files, What Boldly can do,
  Link) is added at the top level, so nothing is lost. A menu with no
  `share-setup` or `edit-menu` keeps "Share my setup" and "Edit this menu" as
  links at the bottom. A menu someone changed is never replaced; while it has
  no groups it shows "Try the new menu", which swaps in this default (Undo
  puts theirs back). An older default nobody changed is replaced on start.
- `apps`: extra lines in an app's own hold menu, by package name, after its
  shortcuts. Each is `{"label", "link"}` or `{"app"}`.
- `dev`: `true` adds testing tools (frame times, replays).

## Capabilities

What the phone can do, as Subroutine verbs (the same format as the Boldly
engine, github.com/casaide/boldly), each a read (only looks) or an act
(changes something). The whole list is `capabilities.json` in this folder,
which Boldly writes on every start: each entry's `name`, `title`, `tier`,
`params` (CUE constraints), `summary` and, for reads, `fields` (what each
result field means: `kind` bool/percent/number/text, `yes`/`no` words). The
hold menu, Put together and Terminal all show that same list.

Some built-in sets can be turned off in What Boldly can do: Videos
(`media.*` from Jellyfin, off until the person turns it on or links a
server), Maps and directions (`maps.*`) and Saved codes (`code.*`). One
that is off is left out of `capabilities.json` and can't run, and its
example apps (Videos; Codes and Scanner) are hidden. Ask the person to
turn it on there rather than working around it.

When an installed app starts offering capabilities, Boldly tells the
person once and shows what it offers. Nothing from it runs until they
turn it on.

Routines (the person's own, shown as "Yours") are files in `routines/`,
`<name>.cue`. People and agents write them in Subroutine's one syntax, one
step a line, and Boldly keeps them in the stored CUE form:

    title "Torch off when it's on"
    t = torch.get
    flow.if $t.on == true {
      torch.off
    } else {
      notice.tell title: "It was off"
    }

A step is `[name =] verb label: value ...`; `$t.on` reads an earlier result
and `${t.on}` puts it into text. Flow: `flow.if … { } else { }`,
`flow.each $list as x { }`, `flow.repeat { } until …`, `flow.try { } catch { }`,
`var.set n = 0`, `flow.give $x`, `flow.stop`, `my.<routine>` runs one of
yours. It starts by hand, with `time.every 15m`, or `when <event> as x` (runs
on each reading). On an if, `for 3` or `for 2s` waits until it has held that
long, and `once` (or `once $x.id`) fires once until it stops holding.
The stored form (`steps: [{call: "torch.get", as: "t"}, …]`) and JSON are
read too. On home a
routine is the item `{"routine": "<name>"}`, a folder link
`{"files": "Documents"}` (or "Pictures", "Documents/Trips"; optional
"label"; Downloads opens in the phone's Files app), and a full-screen app
from `apps/<name>/app.cue` is `{"view": "<name>"}`, on home or in
dock.cue's "apps" (it shows as an app, listed in All apps too). The person
adds folders from the hold menu (Add a folder), which writes the same line.

The person decides what runs: a read asks once, an act asks each time
unless they chose Always, and sending, paying, deleting or installing
always asks. Every run is logged with what started it.

## Plugins

A plugin turns a website or a feed into capabilities, `<name>.<read>` and
`<name>.<act>`, usable everywhere the phone's own are. One folder,
`plugins/<name>/`, with `plugin.cue` and, for a site, a script. It's off
until the person turns it on after seeing what it reads, does and reaches;
changing its files turns it off again. Boldly's examples (`bbc`, `asana`)
show in the list too; copy one here to change it.

A feed (RSS or Atom), cut down to what's wanted:

    name:  "bbc"          // lower case, the folder's name
    title: "BBC News"
    reads: tech: {
    	title: "BBC tech and science"
    	feed: ["https://feeds.bbci.co.uk/news/technology/rss.xml"]
    	only: []                  // keep stories naming one of these (any if empty)
    	skip: ["/live/", "Quiz"]  // drop stories naming one of these
    	max: 15
    }

The answer is `{items: [{title, link, summary, when, source, image}]}`, newest
first, shown as story cards (the first picture big). `image` is the story's
picture when the feed names one and its host is one the plugin reaches: add
picture hosts to `hosts: ["ichef.bbci.co.uk"]`. `pictures: swap: [from, to]`
changes part of each picture's address, for a bigger size than the feed's.
Any capability's list of items with https `link` or `image` shows the same way.

A website, used signed in as the person (no API key): Boldly keeps a hidden
page on `site`, puts `script` in before the site's own code, and asks it.
The person signs in once when they turn it on (or from the capability's
hold menu, Open <title>).

    name:    "asana"
    title:   "Asana"
    site:    "https://app.asana.com"     // https; the script runs only here
    open:    "https://app.asana.com/0/home"
    desktop: true                        // the full site, not the mobile one
    script:  "asana.js"
    hosts:   []                          // other sites the page may go to
    reads: mine: title: "My tasks in Asana"
    acts:  done: { title: "Tick off a task", params: task: string, confirm: false }

In the script, `boldly.read(name, fn)` and `boldly.act(name, fn)` answer
each one: `fn(params)` returns the answer (a promise is fine) or throws;
throw `new Error('signin')` when the site wants the person to sign in. The
script can use the page (`document`, `fetch` with the site's own sign-in),
nothing on the phone. `confirm: true` makes an act ask every time.

## Answering from an agent app

When the person asks you (in Claude, ChatGPT, QV.AC or another agent app)
to make or change something, answer with whole files, each in its own
fenced block with its path on the line before it:

    <!-- boldly:file routines/torch-switch.cue -->
    ```subroutine
    title "Torch switch"
    torch.toggle
    ```

Paths: home.cue, dock.cue, theme.cue, menu.cue, agents.cue, maps.cue,
widgets/<name>.cue, routines/<name>.cue, apps/<name>/<file>.cue (send every
file of a new app). Words around the blocks are fine. The person shares your
answer to Boldly (or copies it and taps Use what you copied); Boldly checks
each file, says what would change, and only Try it changes anything. Undo
puts it all back. Nothing you send runs by itself.

## Shared as one file

"Share my setup" on the phone puts this whole folder in one Markdown file,
`boldly-setup.md`, each file under a `<!-- boldly:file NAME -->` line in a
fenced block. To change the home from there, give back that file with the
blocks edited, or only the changed files: a file named `home.cue`,
`dock.cue` or `theme.cue` (or the old `.json` names), or Markdown with each
file's name just above its block. The person opens it with Boldly, sees what will change,
and taps Apply (and can undo it).

Keep it calm: the home screen should feel bright, friendly and quiet.

## Pages

A page sits beside home: swipe right on home for the page on the left,
swipe back (or Back, or Home) to return. Most launchers have one there with
search, the weather and news; Boldly's is a file you shape. Each page is
`pages/<name>.cue`, and home.cue `pages` says where it sits.

```cue
items: [
	{search: "web"},
	{android: "@weather"},
	{android: "com.checkitt"},
	{widget: "today", rows: 2},
	"@maps",
	"org.mozilla.firefox",
	{title: "Bins", text: "Blue bin out on Thursday night"},
]
```

- The top shows the day and date, and a line with a greeting, the next
  alarm (within a day) and the battery. `title` puts words in place of
  the date; `header: false` leaves the top out.
- `items`: up to 24, top to bottom, each the full width of the page:
  - `{search: "web"}`: a search bar. A search goes to the phone's search
    app (Google's when it's installed), or with `engine` to a named one
    (`"duckduckgo"`, `"google"`, `"startpage"`, `"brave"`, `"ecosia"`,
    `"kagi"`, `"bing"`) or any `"https://…%s"` address, opened in the
    browser. A web address typed in opens as it is. `hint` changes the
    words in the empty bar; `voice: false` hides the microphone (voice
    search). Boldly itself sends nothing anywhere.
  - `{android: "<package>"}` or `{android: "<package>/<class>"}`:
    another app's widget, such as a weather or news app's. Take the
    package from `apps.json`. The page shows a card with Add widget (or
    the app's widgets to pick from), because Android asks the person once;
    then Boldly writes the `id` here. An app without widgets shows as its
    icon instead. Don't invent an `id`.
  - `{android: "@weather"}`, `{android: "@news"}`: whichever weather or
    news app is on the phone (by its name, or a list of well-known ones),
    offered the same way. When there's none, the spot says so and offers
    Choose, which puts any widget picked in its place, and (with an app
    store on the phone) Find a weather app, which opens the store's search.
  - `{widget: "<name>"}`: one of yours from `widgets/`.
  - `rows`: how tall a widget is, 1 to 6 (each about an app's height).
    Your widgets are as tall as they need without it; another app's
    widget takes the height it asks for. Holding one with `rows` gives
    Taller and Shorter.
  - An app (package or role) shows as an icon; apps in a row of items
    share rows of four. `{apps: [...]}` is a row too.
  - `{title, text}`: a card (text up to 280 characters).
- At the bottom of every page, Add a widget lists your widgets and every
  app with widgets; what's picked is added to the end of `items`. Under
  it, Remove this page takes the page off home.cue `pages` (its file stays).
- Add a page in the home hold menu (Add) makes `pages/page-2.cue` (the
  next free number) on the side picked and lists it in home.cue `pages`.
- Small dots by the swipe-up mark on home show how many pages sit on each
  side.
- Holding a widget on a page gives Taller, Shorter and Remove from this
  page. Those, Add widget and Add a widget all write into the page's file,
  keeping your other keys and comments. Read it again before editing it.

## Widgets

A widget is a small window on the home screen: the next meeting, the
battery, what's playing, a list you keep. Each one is a file in the
`widgets` folder, and home.cue puts it on the grid as an item:

```cue
widget: "today"
size: [4, 2]
```

`"today"` means `widgets/today.cue`. `size` is `[columns, rows]` on the
four-column grid, each 1 to 4; `[4, 1]` is a strip across the screen.

Android widgets from other apps (the Claude app's included) are items too:
`{ "android": "<package>/<class>", "id": 42, "size": [4, 2] }`. The person
adds those from the hold menu (hold empty space, Add widget), because
Android asks them to allow it; the launcher writes the item with its `id`.
Move or resize them, but don't invent one. Holding any widget gives its
sizes and Remove.

### A widget file

```cue
title: "Battery"
live: ["battery"]
tap: "@settings"
view: {
	root: "b"
	components: [
		{id: "b", component: "Column", children: ["pc", "bar"]},
		{
			id: "pc"
			component: "Text"
			style: "big"
			text: "{/battery/percent}%"
		},
		{
			id: "bar"
			component: "Bar"
			value: {path: "/battery/level"}
		},
	]
	data: {}
}
```

- `view`: what shows on home. Needed, unless it is a reading (below).
- `full`: a bigger view, opened by a tap on the widget as one solid sheet.
  Optional; written the same way as `view`.
- `tap`: `"full"` (the default when there is a `full` view), or an app to
  open, like `"@calendar"`.
- `title`: shown at the top of the full view and in the Add widget list.
- `size`: the size it gets when the person adds it from the Add widget
  list, `[columns, rows]`; `[4, 1]` when left out. home.cue's item size wins.
- `live`: phone values the widget reads (below). They refresh every minute
  and whenever home comes back.

A view is a `root` id, a flat list of `components`, and `data`. Each
component has an `id`, a `component` (a part, below) and its props. A prop
is a value, or `{ "path": "/battery/level" }` to read it from the data.
Text can fill itself: `"{/time/day}, {/battery/text}"`. Children are
`"children": ["id", …]`, or `"child": "id"`, or a template that repeats for
each item of a list in the data:
`"children": { "componentId": "row", "path": "/calendar/events" }`, where
paths inside the template without a leading `/` read the item (`{ "path": "title" }`).
Any part takes `"show"` or `"hide"` with a path, to appear only when the
value is true (or false).

### A reading

A widget can be one capability's answer instead of a `view`: Boldly reads
it and draws the answer the way the person picked. **Add to home** on an
answer writes one of these.

```cue
title: "Radio status"
reading: {
	call: "ekho.lora.status"
	with: {}
	view: "fields"
	every: "15m"
}
```

- `call`: a capability that only reads (not one of the person's routines,
  and not a `.watch` stream). `with`: what it's given.
- `view`: how the answer looks. Leave it `""` to let the answer's shape
  decide. One that doesn't fit the answer falls back the same way.
  - `table`: a list.
  - `chart`: a line over time, for items that each have a time and a number.
  - `plot`: signal strength as bars.
  - `rings`: dots on rings round a centre (the Rings part below). Lists
    with steps away (`hops`) or a `here` get it first. `nearby` is rings
    by signal strength.
  - `bars`, `meters`, `board`: numbers, percents, states.
  - `readout`: one number. On home it also draws how the number has moved
    since it was put there.
  - `place`, `fields`: where something is, or one thing's details.
  `view` can also be a view of its own, written like a widget's `view`,
  with the answer at `/reading`, so any part below can draw it.
- `every`: how old the answer may get, as `"30s"`, `"15m"` or `"2h"`.
  Scans default to `"30m"`, anything else to `"15m"`, and it's never under
  a minute. Boldly reads again only while home is on screen, one reading
  at a time. It never asks the person when it reads by itself. A reading
  that needs their OK says so, and a tap asks.

The widget shows how old its answer is, and a tap opens the whole answer.
Holding it offers the other views that fit and **Read it now**. Sizes:
`[2, 2]` for a number, `[4, 3]` for `nearby`, `[4, 2]` for the rest.

### Parts

- `Text`: `text`, `style` one of `title`, `big`, `body` (default), `small`,
  `label`.
- `Row`, `Column`: hold children. `align`: `start`, `center`, `end`,
  `between`.
- `Spacer`: empty space that pushes things apart.
- `Bar`: `value` from 0 to 1, drawn as a filled bar.
- `App`: `app` (a package or role), shown as its logo; a tap opens it.
  `label` replaces its name, or `false` hides it.
- `Button`: `label` and `action`.
- `List`: holds a template of children.
- `Rings`: a list drawn as dots on rings round a centre. `items` is the
  list (a path). Every other prop is optional, and what's left out comes
  from the data's shape:
  - `ring`: the field that places each dot: a number (signal, minutes,
    metres) or whole steps away.
  - `near` and `far`: the values at the middle and at the edge. They
    default to the lowest and the highest.
  - `steps: true`: each whole value gets its own ring (0 hops, 1 hop…).
  - `centre`: a yes/no field. Items where it's yes sit on the middle ring.
  - `colour`: a field holding a word, or a list of words, with a few kinds
    (how each was reached, a line, a type). The first word colours the dot,
    a second puts a ring round it, and a key is shown under the picture.
  - `label`: the field that names each dot.
  - `caption`: the line under it. `""` shows none.
  - `empty`: what it says when the list is empty.
  A dot with no ring value sits on the outer ring, hollow, under "not
  known". Angles only spread the dots out, so never use Rings to suggest
  where something is.

  ```cue
  {id: "trains", component: "Rings", items: {path: "/trains"}, ring: "minutes", near: 0, far: 30, colour: "line", caption: "Nearer the middle: leaving sooner"}
  ```
- `Picture`: any value drawn the way answers are. `value` is a path, and
  `as` picks the view (`chart`, `bars`, `table`, `meters`, `board`,
  `readout`, `rings`, `place`, `fields`), else the value's shape decides.
  Also optional: `items` (the field holding the list), `field` (the number
  to draw), `time` (each item's time, for `chart`), `unit`, `rows` (most
  rows shown, 6 by default) and `rings` (Rings' props).

  ```cue
  {id: "power", component: "Picture", value: {path: "/reading"}, as: "chart", field: "watts", unit: "W"}
  ```

### Actions

A Button (or an App) takes
`"action": { "event": { "name": "open", "context": { "app": "@maps" } } }`.

- `open`: opens `app`.
- `catchup`: opens catch-up (also as `"tap": "catchup"`).
- `full`: opens the widget's full view.
- `media`: controls what's playing; `do` is `toggle`, `next` or
  `previous`.
- `run`: runs a capability or one of the person's routines:
  `{"name": "run", "context": {"name": "torch.set", "with": {"on": true}}}`.
  Boldly asks the person first where it must (see "Capabilities").
- `directions` and `map`: hands a place to the map app (see maps.json):
  `{"name": "directions", "context": {"to": {"path": "where"}, "name": {"path": "title"}}}`.
  `to` is an address or "lat,lon"; `by` is drive (the default), walk, cycle or transit.

Nothing else can be done from a widget.

### Live values

- `time`: `hm` ("14:05"), `day` ("Tuesday"), `date` ("29 December").
- `battery`: `percent`, `level` (0 to 1), `charging`, `text` ("82%, charging"), `says` ("Battery, charging").
- `calendar`: the next 24 hours. `events` (each `title`, `when`, `where`), `next`
  (the first one), `soon` (the first two), `empty`.
- `music`: `playing`, `title`, `artist`, `app`, `none` (nothing playing).
- `catchup`: who wrote, from the phone's notifications (read on the phone
  only). `says` ("Maria and Teo wrote. Mum called twice."), `count`, `empty`,
  `access` (false until notification access is allowed), and `people`, the
  first three, each `who`, `app`, `last`.

`widgets/` starts with three examples: `today`, `battery` and `music`.
A widget file that can't be used keeps its last good copy, like the other
files, and `status.json` says why. Keep widgets small and calm: a few words,
one number, one or two buttons.

Never let a widget just report that there's nothing there. An empty state
offers the next thing to do: no music playing shows what was last played
with a button to resume it (or the music apps to start one), no meetings
shows a button to open the calendar, an empty list offers to add to it.

## Full-screen apps

An app made of files fills the screen, the way a widget fills a tile. Each
one is a folder `apps/<name>/`. Boldly ships two examples, **the scanner**
(`apps/scanner/`), a toy that reads the phone's sensors, and **Torch by
light** (`apps/torch/`), which turns the torch on in the dark.
Read them to see how everything fits. To make your own, copy the folder to a new name and
change it; the copy appears on its own. Updates to Boldly never overwrite
an example file someone changed, and never bring back a deleted one.
The files are CUE: plain values, bare keys, `//` comments. Older apps' `.json`
files (JSON with `//` comment lines) still work; where both are there, the
`.cue` one is read. Anything that acts is a Subroutine routine in `routines/`.

- `app.cue`: `title`, `glyph`, `start` (first screen), `state` (switches
  and picks the screens change). Small apps can keep everything here.
- `live.cue`: live sources, by name. `{watch: "sensors", with: {...}}`
  starts `sensors.watch` and keeps taking new samples; `{read:
  "wifi.link", every: 500}` asks again every 500 ms. Only the open
  screen's sources run, and all stop when you leave. The first use asks.
- `values.cue`: values made from sources, `{from: "mag", do:
  "magnitude", of: "magnet"}`. `from: "a|b"` takes the first running
  source. Kinds: last, magnitude, heading, tilt, shake, rate, hz, loud,
  pitch, note, bands, devices, device, field, stir, sky, echo, count, scale.
- `screens/<name>.cue`: a screen. `title`, `uses` (live sources), and a
  `view` like a widget's, or `tabs` `[{label, view}]`, and `effects`
  `[{if: "/state/buzz", buzz: 25, rate: {path: "/v/field"}, min: 70, max: 250}]`
  (buzz or `click: true`, faster as the value nears max). Effects are the
  phone's own feedback, not acts.
- `routines`: in `app.cue`, the routines this app runs while it is open:
  `routines: {"by-light": {while: "auto", with: {dark: "/state/dark", bright: "/state/bright"}}}`
  runs `apps/<app>/routines/by-light.cue` while the switch `auto` is on,
  with its params read from state. That routine is ordinary Subroutine:
  `title "Torch by light" › takes dark, bright › when sensors.light as light
  › flow.if $light.lux < $dark for 2s once { torch.on }
  › flow.if $light.lux > $bright for 2s once { torch.off }`.
  `when sensors.<kind> as <name>` runs it on each new reading of a sensor a
  running source watches (`{lux}` for light, `{field}` for magnet, `{value}`
  for the rest). `for 2s` waits until it has held that long (checked on a
  clock, so a steady light still counts); `once` acts when it turns true,
  not again until it clears. Leave a gap between the two levels so it never
  flickers. The switch asks once, when it's turned on, for what the routine
  acts on; off, or leaving the app, ends that. Nothing keeps running with the
  app closed. Old JSON `rules` still run in apps that have them.

Text reads `{/v/<value>}`, `{/state/<key>}` and `{/live/<source>/...}`.
Parts: the widget parts, plus `Card` (`warm`: strands colours), `Grid`
(`columns`), `Tile` (`title`, `mark`, `hue`, `reading`, `spark`; in a Shelf each may be an item's `{field}`), `Dial`
(`value`, `min`, `max`, `mark`, `unit`, `compass`; `"scale": "sqrt"` spreads out the low end; `"range": {"low": {"path": "/state/dark"}, "high": {"path": "/state/bright"}, "labels": ["On", "Off"], "drag": true}` marks and labels two levels, shades the zone between and, with `drag`, lets them be moved on the dial, saving the state keys), `Chart` (`value`,
`seconds`), `Bars` (`values`), `Radar` (`items`, `target`, `range`, `sky`),
`Meter` (`value` 0..1), `Spark`, `Shelf` (a row you swipe sideways, or a grid
with `columns`, of one part per item: `"children": {"path": "/v/films",
"componentId": "film"}`), `Poster` (`image` such as `"{poster}"`, `title`,
`line`, `progress` 0..1, `"shape": "poster" | "wide"`, `fill: true` inside a
grid), and `Result` (`run`, `with`: any
capability's answer drawn as a list, table, number or place). In a live
source's `with`, `"/state/<key>"` is that key's value when the screen opens
(the series picked on the screen before). Actions:
`go {screen, tab}`, `back`, `toggle {key, on?, off?}` (`on`/`off`: `{name, with}` run when it turns on or off), `set {key, to, then}`,
`run {name, with}` (asks like any capability). Opening an app asks once for
every capability its files name (sources, `run` actions, its player).

An app that plays videos can have `player.cue`: parts the player shows around
the picture, each `{read, with, show, label}` with `"{field}"` in `with` filled
from the playing item (`{id}`, `{seriesId}`). `show: "list"` is a button that
opens a row to pick from (episodes); `show: "end"` is a button by the times, offered again when the video
ends, and plays by itself after `countdown` seconds (0 waits). Delete a part
to turn it off; a part with nothing to show stays hidden. `offline: {keep, mobile,
space}` keeps a copy on the phone as it plays (whole video on Wi-Fi, a little
ahead on mobile data unless `mobile: true`, at most `space` GB, oldest first),
so it plays on with no connection; a watched video's copy goes. Without that
line videos only stream.
