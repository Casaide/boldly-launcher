// Release notes from pull requests' "What's new" sections, run by CI on Node.
//
//   node .github/notes.mjs check
//     Fails unless PR_BODY has a "What's new" section with something in it.
//
//   node .github/notes.mjs release <prs.json> <notes.md>
//     prs.json is [{ number, body }] for each pull request the release ships.
//     Fails when none has the section, so a release never goes out saying nothing.

import fs from 'node:fs'

const QUIET = /^nothing you'll notice\.?$/i

export function whatsNew (body) {
  const lines = (body || '').replace(/<!--[\s\S]*?-->/g, '').split(/\r?\n/)
  const start = lines.findIndex(l => /^##\s+What's new\s*$/i.test(l))
  if (start === -1) return ''
  const end = lines.findIndex((l, i) => i > start && /^##\s/.test(l))
  return lines.slice(start + 1, end === -1 ? lines.length : end).join('\n').trim()
}

const placeholder = s => s.includes('**A few words.**')

export function notes (sections) {
  const said = sections.filter(s => s !== '' && !QUIET.test(s))
  const fixed = []
  const news = []
  for (const s of said) {
    const [main, fix] = s.split(/^###\s+Fixed\s*$/im)
    if (main.trim()) news.push(main.trim())
    if (fix && fix.trim()) fixed.push(fix.trim())
  }
  const parts = []
  if (news.length) parts.push(news.join('\n'))
  if (fixed.length) parts.push('### Fixed\n\n' + fixed.join('\n'))
  return parts.join('\n\n') || "Nothing you'll notice."
}

const [command, ...args] = process.argv.slice(2)

if (command === 'check') {
  const section = whatsNew(process.env.PR_BODY)
  if (section === '') { console.error('Add a "## What\'s new" section in plain words.'); process.exit(1) }
  if (placeholder(section)) { console.error('"What\'s new" still has the template\'s example lines.'); process.exit(1) }
  console.log("What's new: fine.")
} else if (command === 'release') {
  const [prs, out] = args
  const sections = JSON.parse(fs.readFileSync(prs, 'utf8')).map(pr => whatsNew(pr.body))
  const real = sections.filter(s => s !== '' && !placeholder(s))
  if (real.length === 0) { console.error('Nothing to tell testers: no merged PR here has a "What\'s new" section.'); process.exit(1) }
  fs.writeFileSync(out, notes(real) + '\n')
  console.log(fs.readFileSync(out, 'utf8'))
}
