// Checks the built site in dist/: every link and picture inside the site
// leads somewhere, every #anchor exists, nothing loads from another site,
// and no page has Markdown left in it. Run after build.mjs; exits 1 on a fault.
import { existsSync, readdirSync, readFileSync, statSync } from 'node:fs'
import { dirname, join, relative, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const dist = join(dirname(fileURLToPath(import.meta.url)), 'dist')
const faults = []
const html = []
const walk = (d) => readdirSync(d).forEach((f) => (statSync(join(d, f)).isDirectory() ? walk(join(d, f)) : f.endsWith('.html') && html.push(join(d, f))))
walk(dist)

const ids = (file) => new Set([...readFileSync(file, 'utf8').matchAll(/\sid="([^"]+)"/g)].map((m) => m[1]))
const target = (from, url) => {
  let p = resolve(dirname(from), url || '.')
  if (existsSync(p) && statSync(p).isDirectory()) p = join(p, 'index.html')
  return p
}

for (const file of html) {
  if (file.endsWith('404.html')) continue
  const page = relative(dist, file)
  const text = readFileSync(file, 'utf8')
  const body = text.replace(/<pre[\s\S]*?<\/pre>|<code>[\s\S]*?<\/code>/g, '')
  if (/\]\(|\*\*\w|^#{1,6}\s/m.test(body)) faults.push(`${page}: Markdown left in the page`)
  if (!/<title>[^<]+<\/title>/.test(text) || !/name="description" content="[^"]{20,}"/.test(text)) faults.push(`${page}: no title or description`)
  if ((text.match(/<h1[\s>]/g) || []).length !== 1) faults.push(`${page}: needs exactly one h1`)
  for (const m of text.matchAll(/<img\b[^>]*>/g)) if (!/\salt="/.test(m[0])) faults.push(`${page}: picture without alt: ${m[0]}`)
  // Anything the browser loads by itself must come from this site.
  for (const m of text.matchAll(/<(?:img|script|link|source|video|iframe)\b[^>]*\s(?:src|href)="([^"]+)"/g)) {
    if (/^(https?:)?\/\//.test(m[1]) && !m[0].includes('rel="canonical"')) faults.push(`${page}: loads from elsewhere: ${m[1]}`)
  }
  for (const m of text.matchAll(/\s(?:href|src|data-share|data-copy)="([^"]+)"/g)) {
    const url = m[1].replace(/&amp;/g, '&')
    if (/^(https?:|mailto:)/.test(url)) continue
    const [p, hash] = url.split('#')
    const to = p ? target(file, p) : file
    if (!existsSync(to)) {
      faults.push(`${page}: broken link ${url}`)
      continue
    }
    if (hash && to.endsWith('.html') && !ids(to).has(hash)) faults.push(`${page}: no #${hash} in ${relative(dist, to)}`)
  }
}

if (faults.length) {
  console.error(faults.join('\n'))
  process.exit(1)
}
console.log(`${html.length} pages checked`)
