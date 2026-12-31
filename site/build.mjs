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
    <p><strong>Boldly</strong> is free and open source under the Apache License 2.0, made by Casaide.</p>
    <p>This site keeps no cookies, runs no analytics and loads nothing from anywhere else.</p>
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
  `<figure class="clip"><img src="${to('media/' + name)}" alt="${esc(alt)}" loading="lazy" width="360" height="800"></figure>`

// ---- Home ----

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
    <p class="lede">Boldly is a home screen for Android. Your home, dock, look, menu and routines are small text files in one folder, so you, your agent or a script can change any of it, and one tap puts it back.</p>
    <p class="actions"><a class="button main" href="#get-it">Get it</a><a class="button" href="${to('gallery/')}">Things to try</a></p>
    <p class="small">Free and open source. Android 10 or newer, no account, no Google services needed.</p>
  </div>
</section>

<section class="row">
  ${clip(to, 'wake.webp', 'A recording: the phone unlocks with a burst of coloured lines that settle into Boldly’s home, the lines still moving gently')}
  <div class="say">
    <h2>It feels like a normal launcher</h2>
    <p>Wallpaper, a clock, your apps in the dock, smooth native scrolling, and every app works the way it did. There’s nothing to learn on day one. The lines behind home move gently, and slip a little where you touch them (like the ones at the top of this page).</p>
  </div>
</section>

<section class="row flip">
  ${clip(to, 'agent.webp', 'A recording: an agent’s answer is shared to Boldly, which lists what would change; Try it puts a time and battery strip and a coin toss on home')}
  <div class="say">
    <h2>Ask, then Try it, or Undo</h2>
    <p>Hold empty space, tap <strong>Make something with your agent</strong>, and say what you want. Claude, ChatGPT, QVAC or whichever agent app you use answers with whole files, and you share the answer back.</p>
    <p>Boldly checks each file and lists what would change. Nothing happens until you tap <strong>Try it</strong>, and <strong>Undo</strong> puts it all back. Nothing an agent sends runs by itself.</p>
    <p><a href="${to('docs/changes/')}">How Try and Undo work</a></p>
  </div>
</section>

<section class="row">
  ${clip(to, 'files.webp', 'A recording: home.cue is saved and a card, a battery widget and a routine appear on home; theme.cue is saved and home turns dark')}
  <div class="say">
    <h2>Save a file, home changes</h2>
    <p>The folder is in Android’s Files app too. Edit a file on the phone, from Boldly Terminal or from a computer, and home redraws within a second.</p>
    ${code('cue', '// home.cue\ncards: [{title: "From a file", text: "home.cue put this card here."}]\nitems: [\n\t{widget: "battery", size: [2, 1]},\n\t{routine: "battery-check"},\n]')}
    <p>If a file has a typo, Boldly keeps the last copy that worked and writes down why, so a bad edit never leaves you with a broken phone. <a href="${to('docs/folder/')}">The folder</a></p>
  </div>
</section>

<section class="row flip">
  ${clip(to, 'routine.webp', 'A recording: Battery check on home is tapped and says 100% left; holding it offers Run, Change it and See the code')}
  <div class="say">
    <h2>Everything is a capability</h2>
    <p>The phone’s sensors, radios and settings, other apps, and Boldly itself are about a hundred named capabilities. Routines, widgets and small apps made of files put them together, one step a line.</p>
    ${code('subroutine', 'title "Battery low"\ntime.every 15m\nb = battery.get\nflow.if $b.level < 20 once {\n  phone.notify title: "Battery low" text: "${b.level}% left"\n}')}
    <p>You decide what runs: reads ask once, acts ask every time unless you choose Always, and sending, paying, deleting and installing always ask. <a href="${to('docs/routines/')}">Routines</a></p>
  </div>
</section>

<section class="band">
  <h2>Make something, pass it on</h2>
  <p>Everything you make in Boldly is a file, so it travels. <strong>Share my setup</strong> puts your whole home, with its widgets, routines and apps, in one file anyone can open with Boldly, see what it would change, and try. A routine or an app goes the same way: send the files, or paste them into a chat.</p>
  <p class="actions"><a class="button main" href="${to('gallery/')}">Things to try</a><a class="button" href="${SHARE}" rel="noopener">Share yours</a></p>
</section>

<section class="get" id="get-it">
  <h2>Get it</h2>
  <p>Boldly is new and still being tested. It runs on Android 10 or newer (the moving lines need Android 13), with no account and no Google services.</p>
  <p>The easiest way to install it and get updates is <a href="https://github.com/ImranR98/Obtainium" rel="noopener">Obtainium</a>. With Obtainium on your phone, tap:</p>
  <p class="actions"><a class="button main" href="${esc(getBoldly)}" rel="noopener">Add Boldly to Obtainium</a><a class="button" href="${esc(getTerminal)}" rel="noopener">Add Boldly Terminal</a></p>
  <p>Or take the APK straight from the <a href="${RELEASES}" rel="noopener">releases page</a>. Then <a href="${to('docs/start-here/')}">start here</a>: pick your agent and make your first change in a couple of minutes.</p>
</section>

<section class="row os-teaser">
  <div class="say">
    <h2>BoldlyOS, coming</h2>
    <p>The launcher is the first half. BoldlyOS is the same idea as a whole phone, with your agent running on the phone itself and editing the same folder. Everything you make in Boldly carries straight over.</p>
    <p><a href="${to('os/')}">More about BoldlyOS</a></p>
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
  description: 'Routines, widgets, looks and whole apps to try in Boldly, each with what you would ask your agent and the files behind it.',
  body: (to) => `
<div class="intro">
  <h1>Things to try</h1>
  <p>Each of these is what you’d ask your agent, and the file it would send back. On your phone, tap <strong>Try on my phone</strong> and pick <strong>Open with Boldly</strong>: Boldly lists what would change, and nothing happens until you tap <strong>Try it</strong>. Or tap <strong>Copy</strong>, open Boldly and tap <strong>Use what you copied</strong>.</p>
  <p class="small">You need <a href="${to('#get-it')}">Boldly</a> on the phone. Change any of them as much as you like, or ask your agent to.</p>
</div>
<section class="cards" aria-label="Small things to try">
${tryThese.map((it) => tryCard(to, it)).join('\n')}
</section>
<div class="intro">
  <h2>Already in Boldly</h2>
  <p>Bigger things that come with Boldly. They’re made of the same files, so you or your agent can change any part of them.</p>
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
    <p><a href="${to('docs/' + it.doc)}">The files behind it</a></p>
  </div>
</article>`,
  )
  .join('\n')}
</section>
<section class="band">
  <h2>Made one you like?</h2>
  <p>Share it with its files and a screenshot, and it might end up here.</p>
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
  title: 'BoldlyOS, coming',
  description: 'BoldlyOS is Boldly as a whole phone: calls, messages, notifications and settings as capabilities, with your agent running on the phone itself.',
  body: (to) => `
<section class="hero os">
  <div class="strands" data-strands>
    <img class="picture day" src="${to('strands/warp.jpg')}" alt="" width="780" height="1688">
    <img class="picture night" src="${to('strands/flight-night.jpg')}" alt="" width="780" height="1688">
  </div>
  <div class="hero-text">
    <p class="kicker">Coming</p>
    <h1>BoldlyOS</h1>
    <p class="lede">The launcher is the first half. BoldlyOS is the same idea as a whole phone.</p>
  </div>
</section>
<section class="prose">
  <p>Calls, messages, notifications and settings become capabilities too, so routines, widgets and your agent can use them the same way they use the torch or the battery today. Your agent runs on the phone itself and edits the same folder, with the same Try it and Undo.</p>
  <p>It’s built on /e/OS, with no Google services, on the Fairphone 6 first. Everything you make in Boldly carries straight over, because it’s the same files.</p>
  <h2>Hear when it’s ready</h2>
  <p>Watch the releases on GitHub (<strong>Watch</strong>, then <strong>Custom</strong>, then <strong>Releases</strong>) and you’ll hear when there’s something to install. In the meantime, <a href="${to('#get-it')}">Boldly</a> runs on the phone you have now.</p>
  <p class="actions"><a class="button main" href="${REPO}" rel="noopener">Watch on GitHub</a><a class="button" href="${to('#get-it')}">Get Boldly now</a></p>
</section>
`,
})

// ---- The recordings and pictures the pages use, straight from docs/media ----

mkdirSync(join(out, 'media'))
const used = new Set()
for (const p of pages) for (const m of readFileSync(join(out, p, 'index.html'), 'utf8').matchAll(/media\/([\w-]+\.(?:webp|png))/g)) used.add(m[1])
for (const f of used) cpSync(join(root, 'docs/media', f), join(out, 'media', f))

// ---- Not found, sitemap ----

page('404/', {
  title: 'Not here',
  body: (to) => `<section class="prose"><h1>Nothing here</h1><p>That page doesn’t exist, or it moved. Try <a href="${to('')}">the start</a>, <a href="${to('gallery/')}">things to try</a> or <a href="${to('docs/')}">the docs</a>.</p></section>`,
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
