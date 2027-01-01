// Builds the Boldly website into dist/: plain HTML, CSS and a little script,
// no dependencies. The docs pages come from ../docs, so they change with the
// code. `node build.mjs --preview` links to index.html files, for hosts that
// don't serve a folder's index.
import { cpSync, existsSync, mkdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { esc, render } from './md.mjs'
import { asAnswer, builtIn, tryThese } from './gallery.mjs'
import { DESCRIPTION, ISSUES, ORIGIN, RELEASES, REPO, SHARE, TAGLINE, TITLE } from './site.mjs'

const here = dirname(fileURLToPath(import.meta.url))
const root = join(here, '..')
const out = join(here, 'dist')
const preview = process.argv.includes('--preview')

rmSync(out, { recursive: true, force: true })
mkdirSync(out, { recursive: true })
cpSync(join(here, 'public'), out, { recursive: true })


// The Obtainium links live in the README; take them from there.
const readme = readFileSync(join(root, 'README.md'), 'utf8')
const obtainium = (name) => readme.match(new RegExp(`\\[(?:\\*\\*)?\\[?Add ${name} to Obtainium\\]\\((https://apps\\.obtainium[^)]+)\\)`))?.[1]
const getBoldly = obtainium('Boldly')
const getTerminal = obtainium('Boldly Terminal')
if (!getBoldly || !getTerminal) throw new Error('README: Obtainium links not found')

// A page at `path` ('' for home, 'docs/folder/' …) links to others relatively,
// so the site works from any folder.
// The not-found page shows at any address, so it links from the root.
// to('#get-it') means that part of the home page.
function linker(path) {
  const up = path === '404/' ? '/' : '../'.repeat(path.split('/').filter(Boolean).length)
  return (to) => {
    if (/^(https?:|mailto:)/.test(to)) return to
    const [p, hash] = to.split('#')
    let url = up + p
    if (preview && (p === '' || p.endsWith('/'))) url += 'index.html'
    if (url === '') url = './'
    return hash ? `${url}#${hash}` : url
  }
}

const pages = []
function page(path, { title, description = DESCRIPTION, body, nav = '', wide = false }) {
  const to = linker(path)
  const full = title ? `${title} · ${TITLE}` : `${TITLE}: ${TAGLINE}`
  const here = (p) => (path.startsWith(p) ? ' aria-current="page"' : '')
  const html = `<!doctype html>
<html lang="en-GB">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<title>${esc(full)}</title>
${preview && path === '' ? '<meta name="claude:search" content="A preview of the Boldly website: a home page for an Android launcher made of plain files, with moving coloured lines, short recordings of the app, a gallery of things to try, docs and a BoldlyOS coming soon page.">\n' : ''}<meta name="description" content="${esc(description)}">
${path === '404/' ? '' : `<link rel="canonical" href="${ORIGIN}/${path}">`}
<meta property="og:title" content="${esc(full)}">
<meta property="og:description" content="${esc(description)}">
<meta property="og:type" content="website">
<meta property="og:url" content="${ORIGIN}/${path}">
<meta property="og:image" content="${ORIGIN}/og.jpg">
<meta name="twitter:card" content="summary_large_image">
<meta name="theme-color" content="#F7F5F0" media="(prefers-color-scheme: light)">
<meta name="theme-color" content="#121A33" media="(prefers-color-scheme: dark)">
<link rel="icon" href="${to('icon.png')}" type="image/png">
<link rel="apple-touch-icon" href="${to('icon.png')}">
<link rel="stylesheet" href="${to('style.css')}">
<script src="${to('site.js')}" defer></script>
</head>
<body>
<a class="skip" href="#main">Skip to the page</a>
<header class="top">
  <a class="brand" href="${to('')}"><img src="${to('icon.png')}" alt="" width="32" height="32"><span>Boldly</span></a>
  <nav aria-label="Site">
    <a href="${to('gallery/')}"${here('gallery')}>Try</a>
    <a href="${to('docs/')}"${here('docs')}>Docs</a>
    <a href="${to('os/')}"${here('os')}>BoldlyOS</a>
    <a class="gh" href="${REPO}" rel="noopener">GitHub</a>
  </nav>
</header>
${nav}<main id="main"${wide ? ' class="wide"' : ''}>
${body(to)}
</main>
<footer class="foot">
  <div>
    <p><strong>Boldly</strong> is free and open source (Apache 2.0). Made by Casaide.</p>
    <p>No cookies, no tracking.</p>
  </div>
  <nav aria-label="More">
    <a href="${to('#get-it')}">Get it</a>
    <a href="${to('docs/faq/')}">Questions and privacy</a>
    <a href="${ISSUES}" rel="noopener">Issues</a>
    <a href="${RELEASES}" rel="noopener">Releases</a>
    <a href="${REPO}" rel="noopener">Source</a>
  </nav>
</footer>
</body>
</html>
`
  const file = join(out, path, 'index.html')
  mkdirSync(dirname(file), { recursive: true })
  writeFileSync(file, html)
  pages.push(path)
}

const code = (lang, text) => `<pre data-lang="${lang}"><code>${esc(text)}</code></pre>`
const clip = (to, name, alt) =>
  `<figure class="clip"><img src="${to(name.includes('.jpg') ? name : 'media/' + name)}" alt="${esc(alt)}" loading="lazy" width="360" height="800"></figure>`

// ---- Home ----

const show = (to, media, alt, title, words, flip) => `<section class="row${flip ? ' flip' : ''}">
  ${clip(to, media, alt)}
  <div class="say">
    <h2>${title}</h2>
    ${words}
  </div>
</section>`

// Claude Code on a computer, opened from Boldly Terminal, sending a change to the phone.
const claudeRow = (to) => `<section class="row flip">
  <figure class="clip term" role="img" aria-label="Boldly Terminal on a phone showing Claude Code running on a Mac: asked for a train widget on home, it writes the widget and a routine and sends them to the phone, where Boldly asks to try them">
    <div class="term-screen" aria-hidden="true">
      <p class="term-head"><span>CLAUDE CODE</span>mac</p>
      <pre class="vim chat"><span class="you">&gt; put my next trains home on my home screen, and a button that tells me when to leave</span>

<span class="k">I’ll add a widget and a routine.</span>

<span class="c">  wrote  widgets/trains.cue</span>
<span class="c">  wrote  routines/leave.cue</span>

<span class="k">Sent to your phone.</span> Boldly will show you the change first.

<span class="you">&gt; </span><span class="cursor"> </span></pre>
      <div class="term-notice"><strong>Try this?</strong><span>Adds the widget Trains home and one of yours, “When to leave”</span><p><span>Not now</span><span class="yes">Try it</span></p></div>
    </div>
  </figure>
  <div class="say">
    <h2>Claude Code, changing your phone</h2>
    <p>Open Claude Code on your computer right from Boldly Terminal. Ask it for a widget, an app or a whole new home, and it lands on your phone seconds later.</p>
    <p>Link the computer once and it sends changes straight to your home screen, end-to-end encrypted, with no server of ours in between. You see each one first, tap <strong>Try it</strong>, and Undo puts it back. It runs in tmux, so a lost signal or a locked phone doesn’t end the session.</p>
    <p class="small">Works the same with any agent on your computer, or on a machine in the cloud. <a href="${to('docs/changes/')}#from-a-computer">How linking works</a></p>
  </div>
</section>`

// Boldly Terminal with a plugin open in vim: drawn in the page, from the real starter plugin.
const vimLines = [
  ['c', '#!/system/bin/sh'],
  ['c', '# uptime: a Boldly plugin.'],
  ['', 'if [ "$1" = manifest ]; then'],
  ['', '  cat <<\'CUE\''],
  ['k', 'name: "uptime", version: "0.1.0"'],
  ['k', 'summary: "How long this phone has been on"'],
  ['k', 'verbs: {'],
  ['k', '  "phone.uptime": {'],
  ['k', '    title: "How long it’s been on"'],
  ['k', '    tier: "read"'],
  ['k', '  }'],
  ['k', '}'],
  ['', 'CUE'],
  ['', '  exit 0'],
  ['', 'fi'],
  ['', ''],
  ['', 'up=$(cut -d. -f1 /proc/uptime)'],
  ['', 'echo "{\\"hours\\": $((up / 3600))}"'],
]
const terminalRow = (to) => `<section class="row">
  <figure class="clip term" role="img" aria-label="Boldly Terminal on a phone with a plugin open in vim: a short shell script that tells Boldly how long the phone has been on">
    <div class="term-screen" aria-hidden="true">
      <p class="term-head"><span>SHELL</span>This phone</p>
      <pre class="vim">${vimLines.map(([k, t], i) => `<span class="n">${String(i + 1).padStart(2)}</span> <span class="${k}">${esc(t)}</span>`).join('\n')}\n<span class="tilde">~</span>\n<span class="tilde">~</span></pre>
      <p class="vim-bar"><span>-- INSERT --</span><span>~/boldly/plugins/uptime</span></p>
      <p class="term-keys"><span class="w">Write</span><span>esc</span><span>⌫</span><span>←</span><span>→</span><span>⌨</span></p>
    </div>
  </figure>
  <div class="say">
    <h2>A real terminal in your pocket</h2>
    <p>Boldly Terminal is a proper shell made for a phone screen, with git and vim built in. And the whole phone answers to it.</p>
    <p>Write a plugin in vim, turn it on, and it works in routines, widgets and apps like the phone’s own.</p>
  </div>
</section>
<section class="moves">
  <h3>Power moves</h3>
  <ul>
    <li><code>boldly</code><span>Everything the phone can do, from Wi-Fi and Bluetooth scans to NFC tags, satellites and the torch. One command each.</span></li>
    <li><code>boldly watch sensors</code><span>Live readings from every sensor, right in the shell.</span></li>
    <li><code>boldly plugin new</code><span>A small working plugin to start from. <code>edit</code> opens it in vim, <code>on</code> hands it to Boldly.</span></li>
    <li><code>pkg install python</code><span>Python, jq and ripgrep so far. Each package is checked against a pinned hash and lists what it may touch.</span></li>
    <li><code>boldly edit menu</code><span>Change your home from the shell. Boldly checks it and asks first, and <code>boldly undo</code> puts it back.</span></li>
    <li><code>mac claude</code><span>Add your computers over Tailscale and each is one word away: a shell, one command, or Claude Code.</span></li>
  </ul>
  <p><a href="${to('docs/terminal/')}">All of Boldly Terminal</a></p>
</section>`

page('', {
  wide: true,
  body: (to) => `
<section class="hero">
  <div class="strands" data-strands>
    <img class="picture day" src="${to('strands/flight.jpg')}" alt="" width="780" height="1688">
    <img class="picture night" src="${to('strands/flight-night.jpg')}" alt="" width="780" height="1688">
  </div>
  <div class="hero-text">
    <h1>${TAGLINE}</h1>
    <p class="lede"><strong>A desktop made for your phone.</strong> Ask your agent for a widget, a new look, a routine or a whole app, and it’s on your home screen in seconds.</p>
    <p class="actions"><a class="button main" href="#get-it">Get it</a><a class="button" href="${to('gallery/')}">Things to try</a></p>
    <p class="small">Free and open source. Works with Claude, ChatGPT and QVAC. No account, no Google.</p>
  </div>
</section>

${show(to, 'agent.webp', 'A recording: one answer from an agent sets up a dark work home with a row of apps and a Focus routine, shown first as a picture of what would change', 'Ask for anything', '<p class="ask">“Set me up for work: dark, focused, my work apps together and a Focus button.”</p><p>One answer, and your whole home changes. You see it before it happens.</p>')}

${claudeRow(to)}

${terminalRow(to)}

${show(to, 'plugin.webp', 'A recording: Boldly asks to turn on a Space pictures plugin, then a list of NASA pictures of the day opens from home', 'Any website, part of your phone', '<p>Ask your agent to turn a site into a plugin and its news, pictures or timetables live on your home screen, in widgets, routines and apps. It reads only the site you named.</p>', true)}

${show(to, 'playground.webp', 'A recording: Playground shows a battery automation as live blocks, tries it, then keeps it', 'Your phone, automated', '<p>Build automations from live blocks in Playground: every 30 minutes, if the battery is under 20%, tell me. Or have routines start by themselves when you get home, plug in or the car comes in range.</p>')}

${show(to, 'page.webp', 'A recording: swiping right from home opens a page with live trains, the calendar and web search', 'A desktop beside your home screen', '<p>Swipe right for a page of live widgets: your trains, your day, the web. As many pages as you like, each one yours to arrange.</p>', true)}

${show(to, 'videos.webp', 'A recording: the Videos app with shelves of film posters from a Jellyfin server', 'Real apps, built in minutes', '<p>A films app for your Jellyfin server. A wallet for your loyalty cards. A torch that turns on in the dark. Each one is a few files your agent can rewrite.</p>')}

${show(to, 'files.webp', 'A recording: one file is saved and home gains a card, a widget and a routine; another is saved and home turns dark', 'Power you can see', '<p>Your whole home is plain text in one folder. Edit it on the phone, from your laptop or from Boldly Terminal, and home updates in a second.</p>', true)}

${show(to, 'wake.webp', 'A recording: the phone unlocks with a burst of coloured lines that settle into Boldly’s home', 'Feels like home on day one', '<p>Your wallpaper, your apps and your dock, as they were. The power is there when you want it.</p>')}

<section class="looks">
  <h2>Light, dark, or whatever you ask for</h2>
  <p>A few of the looks Boldly comes with, each in light and dark. Ask your agent for your own colours and lines and they’re on your phone in seconds.</p>
  <div class="strip">
    <figure><img src="${to('media/looks/strands-flight-light.webp')}" alt="Boldly’s home in the Strands look, light" loading="lazy" width="540" height="1200"><figcaption>Strands, light</figcaption></figure>
    <figure><img src="${to('media/looks/strands-flight-dark.webp')}" alt="Boldly’s home in the Strands look, dark" loading="lazy" width="540" height="1200"><figcaption>Strands, dark</figcaption></figure>
    <figure><img src="${to('media/looks/strands-warp-dark.webp')}" alt="Boldly’s home in the Warp look, dark" loading="lazy" width="540" height="1200"><figcaption>Warp, dark</figcaption></figure>
    <figure><img src="${to('media/looks/lines-horizon-sea-dark.webp')}" alt="Boldly’s home in the Horizon look, dark" loading="lazy" width="540" height="1200"><figcaption>Horizon, dark</figcaption></figure>
    <figure><img src="${to('media/looks/lines-wave-dusk-light.webp')}" alt="Boldly’s home in the Wave look, light" loading="lazy" width="540" height="1200"><figcaption>Wave, light</figcaption></figure>
    <figure><img src="${to('media/looks/lines-fan-sky-light.webp')}" alt="Boldly’s home in the Fan look, light" loading="lazy" width="540" height="1200"><figcaption>Fan, light</figcaption></figure>
  </div>
</section>

<section class="band">
  <h2>Share your setup</h2>
  <p>Your whole home is one file. Send it to a friend, post it, or start from someone else’s.</p>
  <p class="actions"><a class="button main" href="${to('gallery/')}">Things to try</a><a class="button" href="${SHARE}" rel="noopener">Share yours</a></p>
</section>

<section class="get" id="get-it">
  <h2>Get it</h2>
  <p>Install it with <a href="https://github.com/ImranR98/Obtainium" rel="noopener">Obtainium</a> to get updates.</p>
  <p class="actions"><a class="button main" href="${esc(getBoldly)}" rel="noopener">Add Boldly to Obtainium</a><a class="button" href="${esc(getTerminal)}" rel="noopener">Add Boldly Terminal</a></p>
  <p>Or download the APK from <a href="${RELEASES}" rel="noopener">GitHub</a>. Then <a href="${to('docs/start-here/')}">start here</a>.</p>
</section>

<section class="row os-teaser">
  <div class="say">
    <p class="soon">Coming soon</p>
    <h2>BoldlyOS: Boldly for the whole phone</h2>
    <p>Boldly changes your home screen. BoldlyOS goes further: your agent runs on the phone itself, with no computer to link, and the lock screen, notifications and settings change by asking too. <a href="${to('os/')}">Why a whole OS</a></p>
  </div>
</section>
`,
})

// ---- Gallery ----

const tryCard = (to, it) => {
  const answer = asAnswer(it)
  const files = Object.entries(it.files)
  writeFileSync(join(out, 'try', `${it.id}.md`), answer)
  return `<article class="card" id="${it.id}" style="--hue: ${it.hue}">
  <h3>${esc(it.title)}</h3>
  <p class="ask">“${esc(it.ask)}”</p>
  ${files.map(([path, [lang, text]]) => `<p class="path">${esc(path)}</p>${code(lang, text)}`).join('\n  ')}
  <p class="where">${esc(it.where)}</p>
  <p class="actions"><button class="button main" type="button" data-share="${to('try/' + it.id + '.md')}" data-title="${esc(it.title)}">Try on my phone</button><button class="button" type="button" data-copy="${to('try/' + it.id + '.md')}">Copy</button></p>
</article>`
}

mkdirSync(join(out, 'try'), { recursive: true })
page('gallery/', {
  title: 'Things to try',
  description: 'Routines, widgets and looks to try in Boldly, with the files behind them.',
  body: (to) => `
<div class="intro">
  <h1>Things to try</h1>
  <p>On your phone, tap <strong>Try on my phone</strong> and choose Boldly. Nothing changes until you tap <strong>Try it</strong>.</p>
  <p class="small">Or tap <strong>Copy</strong>, then <strong>Use what you copied</strong> in Boldly.</p>
</div>
<section class="cards" aria-label="Small things to try">
${tryThese.map((it) => tryCard(to, it)).join('\n')}
</section>
<div class="intro">
  <h2>Already in Boldly</h2>
  <p>You can change any of these by asking.</p>
</div>
<section class="built">
${builtIn
  .map(
    (it) => `<article class="row" id="${it.id}">
  ${clip(to, it.media, it.alt)}
  <div class="say">
    <h3>${esc(it.title)}</h3>
    <p class="ask">“${esc(it.ask)}”</p>
    <p>${esc(it.text)}</p>
    <p><a href="${to('docs/' + it.doc)}">The files</a></p>
  </div>
</article>`,
  )
  .join('\n')}
</section>
<section class="band">
  <h2>Made something?</h2>
  <p class="actions"><a class="button main" href="${SHARE}" rel="noopener">Share yours</a></p>
</section>
`,
})

// ---- Docs ----

const docOrder = ['start-here', 'cookbook', 'folder', 'changes', 'capabilities', 'routines', 'apps', 'terminal', 'agents', 'faq']
const docTitles = {}
for (const name of docOrder) docTitles[name] = readFileSync(join(root, 'docs', `${name}.md`), 'utf8').match(/^#\s+(.*)$/m)[1]

// A link in a doc, made into one for the site: other docs stay here, the
// rest of the repo goes to GitHub.
function docLink(to) {
  return (href, kind) => {
    if (/^(https?:|mailto:|#)/.test(href)) return href
    const [p, hash] = href.split('#')
    const h = hash ? `#${hash}` : ''
    if (kind === 'img' || p.startsWith('media/')) return to(p) + h
    const doc = p.match(/^(?:\.\/)?([\w-]+)\.md$/)
    if (doc) return doc[1] === 'README' ? to('docs/') + h : to(`docs/${doc[1]}/`) + h
    if (p === '../README.md' && hash === 'get-it') return to('#get-it')
    const path = p.replace(/^\.\.\//, '')
    const isFile = /\.[a-z]+$/i.test(path)
    return `${REPO}/${isFile ? 'blob' : 'tree'}/main/${path}${h}`
  }
}

const docNav = (to, current) => `<nav class="docnav" aria-label="Docs">
  <a href="${to('docs/')}"${current === '' ? ' aria-current="page"' : ''}>All docs</a>
  ${docOrder.map((n) => `<a href="${to(`docs/${n}/`)}"${n === current ? ' aria-current="page"' : ''}>${esc(docTitles[n].replace(/`/g, ''))}</a>`).join('\n  ')}
</nav>`

function docPage(name, file) {
  const path = name ? `docs/${name}/` : 'docs/'
  const src = readFileSync(join(root, 'docs', file), 'utf8')
  const title = src.match(/^#\s+(.*)$/m)[1].replace(/`/g, '')
  const to = linker(path)
  const { html, toc } = render(src, docLink(to))
  const first = src.replace(/^#.*$/m, '').trim().split(/\n\s*\n/)[0].replace(/[*`[\]]|\(.*?\)/g, '')
  const i = docOrder.indexOf(name)
  const next = name === '' ? docOrder[0] : docOrder[i + 1]
  page(path, {
    title: name ? title : 'Docs',
    description: first.length > 40 ? first.slice(0, 200) : DESCRIPTION,
    body: () => `<div class="docs">
${docNav(to, name)}
<article class="doc">
${html}
${next ? `<p class="next"><a href="${to(`docs/${next}/`)}">Next: ${esc(docTitles[next])}</a></p>` : ''}
<p class="edit"><a href="${REPO}/blob/main/docs/${file}" rel="noopener">Change this page on GitHub</a></p>
</article>
</div>`,
  })
}

docPage('', 'README.md')
for (const name of docOrder) docPage(name, `${name}.md`)

// ---- BoldlyOS ----

page('os/', {
  title: 'BoldlyOS',
  description: 'BoldlyOS: Boldly for the whole phone, with the agent on the phone itself. Coming soon.',
  body: (to) => `
<section class="hero os">
  <div class="strands" data-strands>
    <img class="picture day" src="${to('strands/warp.jpg')}" alt="" width="780" height="1688">
    <img class="picture night" src="${to('strands/flight-night.jpg')}" alt="" width="780" height="1688">
  </div>
  <div class="hero-text">
    <p class="soon">Coming soon</p>
    <h1>BoldlyOS</h1>
    <p class="lede">Boldly for the whole phone.</p>
  </div>
</section>
<section class="prose">
  <h2>Why a whole OS?</h2>
  <p>An app, even a home screen, only reaches so far. Boldly can change your home screen, but the rest of the phone still belongs to Android, and your agent has to work from a computer. BoldlyOS removes both limits.</p>
  <ul>
    <li><strong>Your agent runs on the phone.</strong> Ask, and it changes the phone in seconds. There’s no computer to link.</li>
    <li><strong>The whole phone is yours to reshape.</strong> The lock screen, notifications, recents and settings change by asking, the same way your home screen does, with Try it and Undo.</li>
    <li><strong>No Google.</strong> Built on /e/OS, for the Fairphone 6 first.</li>
    <li><strong>Nothing to redo.</strong> Everything you make in Boldly works there.</li>
  </ul>
  <h2>When?</h2>
  <p>It isn’t ready yet. Watch Boldly on GitHub to hear first, and get Boldly today to start building your phone.</p>
  <p class="actions"><a class="button main" href="${to('#get-it')}">Get Boldly</a><a class="button" href="${REPO}" rel="noopener">Watch on GitHub</a></p>
</section>
`,
})

// ---- The recordings and pictures the pages use, straight from docs/media ----

mkdirSync(join(out, 'media'))
const used = new Set()
for (const p of pages) for (const m of readFileSync(join(out, p, 'index.html'), 'utf8').matchAll(/media\/([\w\/-]+\.(?:webp|png))/g)) used.add(m[1])
for (const f of used) { mkdirSync(dirname(join(out, 'media', f)), { recursive: true }); cpSync(join(root, 'docs/media', f), join(out, 'media', f)) }

// ---- Not found, sitemap ----

page('404/', {
  title: 'Not here',
  body: (to) => `<section class="prose"><h1>Nothing here</h1><p>Try <a href="${to('')}">the start</a>, <a href="${to('gallery/')}">things to try</a> or <a href="${to('docs/')}">the docs</a>.</p></section>`,
})
cpSync(join(out, '404/index.html'), join(out, '404.html'))
rmSync(join(out, '404'), { recursive: true })
pages.splice(pages.indexOf('404/'), 1)

writeFileSync(
  join(out, 'sitemap.xml'),
  `<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">\n${pages.map((p) => `  <url><loc>${ORIGIN}/${p}</loc></url>`).join('\n')}\n</urlset>\n`,
)
writeFileSync(join(out, 'robots.txt'), `User-agent: *\nAllow: /\nSitemap: ${ORIGIN}/sitemap.xml\n`)
if (!existsSync(join(out, 'og.jpg'))) console.warn('No og.jpg in public/')
console.log(`Built ${pages.length} pages into ${out}${preview ? ' (preview links)' : ''}`)
