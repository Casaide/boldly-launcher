// Both ways against nostr-tools, the library anypath (so ekho and the
// `anypath` command) uses. With no argument: wraps it made for Check.java to
// open. With a file of wraps Check.java made: opens each and prints it.
const fs = require('fs')
const { nip44, nip59, generateSecretKey, getPublicKey, verifyEvent } = require('nostr-tools')

const hex = (b) => Buffer.from(b).toString('hex')

if (process.argv[2]) {
  const { secret, wraps } = JSON.parse(fs.readFileSync(process.argv[2], 'utf8'))
  const me = Buffer.from(secret, 'hex')
  const out = wraps.map((wrap) => {
    if (!verifyEvent(wrap)) return { error: 'wrap signature' }
    const seal = JSON.parse(nip44.decrypt(wrap.content, nip44.getConversationKey(me, wrap.pubkey)))
    if (!verifyEvent(seal)) return { error: 'seal signature' }
    const rumor = nip59.unwrapEvent(wrap, me)
    return { from: rumor.pubkey, kind: rumor.kind, content: rumor.content, tags: rumor.tags, sameAuthor: rumor.pubkey === seal.pubkey }
  })
  console.log(JSON.stringify(out))
} else {
  const me = generateSecretKey()
  const friend = generateSecretKey()
  const other = generateSecretKey()
  const to = getPublicKey(me)
  const wrapOf = (rumor, sender, reader) => nip59.createWrap(nip59.createSeal(nip59.createRumor(rumor, sender), sender, reader), reader)
  const text = '<!-- boldly:file dock.json -->\n```json\n{ "labels": false, "a/b": "\\u00e9 👋" }\n```\n'
  const cases = [
    { name: 'a chat message', wrap: wrapOf({ kind: 14, content: text, tags: [['p', to]] }, friend, to), want: { from: getPublicKey(friend), kind: 14, content: text } },
    { name: 'app data', wrap: wrapOf({ kind: 30078, content: '{"x":1}', tags: [['d', 'boldly/file']] }, friend, to), want: { from: getPublicKey(friend), kind: 30078, content: '{"x":1}' } },
    { name: 'one for someone else', wrap: wrapOf({ kind: 14, content: 'not yours', tags: [] }, friend, getPublicKey(other)), want: null }
  ]
  const tampered = JSON.parse(JSON.stringify(cases[0].wrap))
  tampered.content = tampered.content.slice(0, -4) + 'AAAA'
  cases.push({ name: 'a tampered wrap', wrap: tampered, want: null })
  console.log(JSON.stringify({ secret: hex(me), friend: hex(friend), cases }))
}
