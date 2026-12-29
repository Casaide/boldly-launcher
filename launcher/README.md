# Boldly launcher for Android

Boldly's home screen as a native Android app (`casa.cassidy.boldly`). Android framework
only, no libraries: Gradle and the Android Gradle plugin are the whole toolchain.

- Build: `BOLDLY_KEYS=/path/to/keys.properties ./build.sh` writes a signed release APK
  to `./out` (or `BOLDLY_OUT`). The properties file names the keystore and its passwords
  (`boldly.store`, `boldly.storePassword`, `boldly.alias`, `boldly.keyPassword`) and is
  never committed. Without it the APK is unsigned.
- The Boldly folder on the phone: `Android/data/casa.cassidy.boldly/files/boldly/`.
  `GUIDE.md` describes its files; the seeds are in `app/src/main/assets/boldly`.
- Tests run on a desktop JVM: `sh test/<name>/check.sh` (needs `kotlinc` and a JDK).

## Why it is smooth

- All apps is one hand-drawn view inside a framework `ScrollView`. Every row is recorded
  once; scrolling moves the recorded list on the render thread and the main thread does
  no work per frame.
- Icons are drawn once per app version, cached as PNGs, and decoded at start on
  background threads straight into GPU memory (hardware bitmaps).
- The app list from the last start is read from disk first, so home and All apps draw at
  once; the sheet waits just below the screen, already drawn.
- Hold empty home space → Show frame times: Android's own per-frame timings (FrameMetrics),
  frames missed against the screen's budget, and the time from start to first frame.
  Run scroll test flings All apps and prints one summary line.

## Linked with a computer (Nostr)

An agent on a computer can change the home screen through the `anypath` command (sealed
Nostr messages). Code in `link/`, no libraries: the Nostr parts (`Nip44`, `Schnorr`,
`Event`, `Gift`, `WebSocket`) are ported from Ekho's framework-only Java and checked
against the NIP-44 and BIP-340 test vectors and nostr-tools:
`NODE_PATH=<dir with nostr-tools> sh test/link/check.sh`.

- Link: on the computer `anypath link` shows an `anypath://add?…` link or code. Open
  it on the phone (or copy it and hold home → Link with Claude). Boldly shows both
  keys; Link sends the sealed hello. The computer confirms Boldly's key.
- Keys: Boldly's secret is made on the phone, kept in `noBackupFilesDir/link.key`
  sealed by an Android Keystore key, never sent or logged. The computer's key stays
  on the computer.
- Only the linked key is taken; every message once; nothing more than three days old;
  per file never one older than the one in use. Files come as the same
  `<!-- boldly:file home.json -->` blocks as Share my setup, go through
  `Folder.applyAll` (one Undo), show on home with Undo, and the answer carries
  status.json. `setup` / `status` send those back.
- Listening: no service, no socket while Boldly is off screen. On resume one socket
  per relay (two at most) catches up and stays until pause.
- Up to three computers, each linked on its own and shown by name in the hold menu
  ("Linked with … · Stop"); stopping the last one deletes Boldly's key.
- `tools/claude-link.mjs` is a computer's end without the `anypath` CLI (Node, anypath's
  own NostrCarrier): `invite` → open the link on the phone → `wait` → compare keys →
  `confirm`; then `send <file>` and `ask status`. Key and links in `~/.config/boldly-link`
  (or `BOLDLY_LINK`). Run with `ANYPATH=<anypath clone>`, plus `NODE_USE_ENV_PROXY=1`
  behind a proxy.

## Credits

The Nostr link is ported from [Ekho](https://github.com/Casaide/ekho), and routines
follow [Subroutine](https://github.com/Casaide/subroutine). See `NOTICE`.
