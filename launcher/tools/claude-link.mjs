// A computer's end of the link with Boldly (Node 22.18+, which runs
// anypath's TypeScript as it is). The same sealed Nostr messages as the
// `anypath` command, through anypath's own NostrCarrier, but over Node's
// WebSocket so it works behind an HTTP proxy (run with NODE_USE_ENV_PROXY=1).
//
//   node claude-link.mjs invite            the anypath://add link to open on the phone
//   node claude-link.mjs wait [seconds]    waits for Boldly's hello, prints its key
//   node claude-link.mjs confirm           links the phone that said hello
//   node claude-link.mjs send <file|->     sends text (boldly:file blocks) and prints the answer
//   node claude-link.mjs ask setup|status  prints Boldly's whole folder, or status.json
//   node claude-link.mjs who               who is linked
//
// ANYPATH: a clone of github.com/Drache93/anypath with its packages installed.
// BOLDLY_LINK: where the key and links are kept (default
// ~/.config/boldly-link). The key never goes in git, a message
// or a log: only its public half leaves.
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import { pathToFileURL } from 'node:url'
import EventEmitter from 'node:events'

const lib = (name) => pathToFileURL(path.join(process.env.ANYPATH ?? '../anypath', 'lib', name)).href
const { default: NostrCarrier } = await import(lib('nostr.ts'))
const { keys, shortKey } = await import(lib('keys.ts'))
const { invite, parseHello } = await import(lib('ways.ts'))

const HOME = process.env.BOLDLY_LINK ?? path.join(os.homedir(), '.config', 'boldly-link')
const RELAYS = ['wss://nos.lol', 'wss://relay.primal.net']
const NAME = process.env.BOLDLY_LINK_NAME ?? 'Claude (cloud)'
const DAY = 86_400

const file = (name) => path.join(HOME, name)
const read = (name, fallback) => (fs.existsSync(file(name)) ? JSON.parse(fs.readFileSync(file(name), 'utf8')) : fallback)
const write = (name, value) => {
  fs.mkdirSync(HOME, { recursive: true, mode: 0o700 })
  fs.writeFileSync(file(name) + '.tmp', JSON.stringify(value, null, 2), { mode: 0o600 })
  fs.renameSync(file(name) + '.tmp', file(name))
}

function secret() {
  if (!fs.existsSync(file('key'))) {
    fs.mkdirSync(HOME, { recursive: true, mode: 0o700 })
    fs.writeFileSync(file('key'), Buffer.from(keys().secret).toString('hex'), { mode: 0o600 })
  }
  return Uint8Array.from(Buffer.from(fs.readFileSync(file('key'), 'utf8').trim(), 'hex'))
}

class Wire extends EventEmitter {
  constructor(url) {
    super()
    this._early = []
    this._ws = new WebSocket(url)
    this._ws.onopen = () => {
      for (const frame of this._early) this._ws.send(frame)
      this._early = null
    }
    this._ws.onmessage = ({ data }) => this.emit('data', data)
    this._ws.onerror = () => {}
    this._ws.onclose = () => this.emit('close')
  }
  write(frame) {
    if (this._early !== null) this._early.push(frame)
    else this._ws.send(frame)
  }
  end() {
    this._ws.close()
  }
}

// A carrier on our relays, taking what's new from `known` keys (or anyone, while waiting for a hello).
function carrier(known) {
  const seen = new Set(read('seen.json', []))
  const c = new NostrCarrier(secret(), { since: Math.floor(Date.now() / 1000) - 2 * DAY - 3600, known })
  for (const url of RELAYS) c.attach(url, new Wire(url))
  const fresh = (m) => {
    if (m.id === undefined || seen.has(m.id)) return false
    seen.add(m.id)
    write('seen.json', [...seen].slice(-500))
    return true
  }
  return { c, fresh, close: () => RELAYS.forEach((url) => c.detach(url)) }
}

const people = () => read('people.json', [])
const phone = () => {
  const all = people()
  if (all.length === 0) throw new Error('No phone linked: run invite, wait and confirm first.')
  return all[all.length - 1]
}

// Once a relay is up, or after 10 seconds.
function up(c) {
  return new Promise((resolve) => {
    const look = () => {
      if (!RELAYS.some((url) => c.up(url))) return
      c.off('update', look)
      resolve()
    }
    c.on('update', look)
    setTimeout(resolve, 10_000)
    look()
  })
}

async function sendText(c, to, text) {
  await up(c)
  return new Promise((resolve) => {
    const sent = c.send({ channel: false, addresses: { nostr: [to] } }, { text }, { relays: RELAYS })
    if (sent.state === 'failed') return resolve(sent.reason)
    const on = (s) => {
      if (s !== sent || s.state === 'sending') return
      c.off('sent', on)
      resolve(s.state === 'failed' ? s.reason : null)
    }
    c.on('sent', on)
    setTimeout(() => resolve(sent.state === 'sending' ? 'NO_ANSWER' : null), 20_000)
  })
}

// Waits for the phone's answers: all its parts, or until `ms` without one.
function answers(c, fresh, from, ms) {
  return new Promise((resolve) => {
    const got = []
    let timer = setTimeout(() => resolve(got), ms)
    c.on('message', (m) => {
      if (m.from !== from || m.data !== undefined || !fresh(m)) return
      got.push(m.text)
      clearTimeout(timer)
      const part = /^\((\d+)\/(\d+)\)\n/.exec(m.text)
      if (part === null || part[1] === part[2]) return resolve(got)
      timer = setTimeout(() => resolve(got), ms)
    })
  })
}

const [command, arg] = process.argv.slice(2)

if (command === 'invite') {
  const key = keys(secret()).key
  console.log(invite({ key, relays: RELAYS, name: NAME }))
  console.log('This end: ' + shortKey(key))
} else if (command === 'wait') {
  const linked = new Set(people().map((p) => p.key))
  const { c, fresh, close } = carrier((pub, beside) => beside.data !== undefined && !linked.has(pub))
  const hello = await new Promise((resolve) => {
    setTimeout(() => resolve(null), Number(arg ?? 300) * 1000)
    c.on('message', (m) => {
      if (m.data === undefined || linked.has(m.from) || !fresh(m)) return
      const h = parseHello(m.data)
      if (h !== null && 'relays' in h.way && h.way.relays.some((r) => RELAYS.includes(r))) resolve({ key: m.from, name: h.name })
    })
  })
  close()
  if (hello === null) {
    console.log('No hello came.')
    process.exit(1)
  }
  write('pending.json', hello)
  console.log(hello.name + ' said hello with key ' + shortKey(hello.key) + '. If the phone shows the same, run confirm.')
} else if (command === 'confirm') {
  const pending = read('pending.json', null)
  if (pending === null) throw new Error('Nobody waiting: run wait first.')
  write('people.json', [...people().filter((p) => p.key !== pending.key), pending])
  fs.rmSync(file('pending.json'))
  console.log('Linked with ' + pending.name + ' (' + shortKey(pending.key) + ').')
} else if (command === 'send' || command === 'ask') {
  const to = phone()
  const text = command === 'ask' ? arg : arg === '-' ? fs.readFileSync(0, 'utf8') : fs.readFileSync(arg, 'utf8')
  const { c, fresh, close } = carrier((pub) => pub === to.key)
  const failed = await sendText(c, to.key, text)
  if (failed !== null) {
    close()
    console.error('Not sent: ' + failed)
    process.exit(2)
  }
  const got = await answers(c, fresh, to.key, 60_000)
  close()
  if (got.length === 0) {
    console.error('Sent. No answer yet: Boldly reads only while it is on screen.')
    process.exit(3)
  }
  console.log(got.join('\n'))
} else if (command === 'who') {
  for (const p of people()) console.log(p.name + '  ' + shortKey(p.key))
} else {
  console.log('Commands: invite, wait [seconds], confirm, send <file|->, ask setup|status, who')
}
process.exit(0)
