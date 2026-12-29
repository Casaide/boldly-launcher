// Plays the `anypath` machine (Claude's end) against Boldly's link code, with
// nostr-tools as anypath uses it and made-up keys on a test relay: shows an
// invite, waits for Boldly's hello, sends files (one good, one bad), the same
// message again, one from a stranger, then "status", and prints what came back.
const { nip59, generateSecretKey, getPublicKey } = require('nostr-tools')

const url = process.argv[2]
const me = generateSecretKey()
const key = getPublicKey(me)
const stranger = generateSecretKey()
console.log('anypath://add?key=' + key + '&relay=' + encodeURIComponent(url) + '&name=Claude')

const ws = new WebSocket(url)
const replies = []
let phone = null
const wrapOf = (kind, content, tags, from, to) =>
  nip59.createWrap(nip59.createSeal(nip59.createRumor({ kind, content, tags }, from), from, to), to)
const publish = (e) => ws.send(JSON.stringify(['EVENT', e]))
const files = '<!-- boldly:file dock.json -->\n````json\n{ "labels": false }\n````\n\n<!-- boldly:file theme.json -->\n````json\n{ "paper": "pink" }\n````\n'

ws.onopen = () => ws.send(JSON.stringify(['REQ', 'm', { kinds: [1059], '#p': [key] }]))
ws.onmessage = (m) => {
  const [type, , e] = JSON.parse(m.data)
  if (type !== 'EVENT') return
  const rumor = nip59.unwrapEvent(e, me)
  if (rumor.kind === 30078 && rumor.tags.some((t) => t[0] === 'd' && t[1] === 'anypath/hello') && phone === null) {
    phone = rumor.pubkey
    const hello = JSON.parse(rumor.content)
    const good = wrapOf(14, files, [['p', phone]], me, phone)
    publish(good)
    setTimeout(() => publish(good), 300)
    setTimeout(() => publish(wrapOf(14, files.replace('false', 'true'), [['p', phone]], stranger, phone)), 500)
    setTimeout(() => publish(wrapOf(14, 'status', [['p', phone]], me, phone)), 800)
    replies.push({ hello })
  } else if (rumor.kind === 14) replies.push({ from: rumor.pubkey === phone ? 'phone' : rumor.pubkey, text: rumor.content })
}
setTimeout(() => { console.log(JSON.stringify({ phone, replies })); process.exit(0) }, Number(process.argv[3] || 6000))
