# Boldly Terminal

A mobile-first terminal in Boldly's look, released as its own app
(`casa.cassidy.boldly.term`).

- Android framework only, no libraries. Kotlin UI, hand-drawn grid.
- The terminal core is Go, in `core/`: a pseudo terminal and SSH
  sessions over one screen engine interface (Charm's cvt today, Ghostty's
  libghostty-vt next), plus a WebAssembly runner for packages and the
  `boldly` command. `build.sh` builds it into `app/src/main/jniLibs`.
- Ships git, vim and curl (see `pkgs/`) and WebAssembly packages (see `packages/`).

Build: `./build.sh` (needs the Android SDK and NDK, and Go). `BOLDLY_KEYS` points at signing properties for a signed build,
`BOLDLY_VERSION` sets the version, `BOLDLY_ABIS` adds x86_64 for emulators.
`pkgs/source.sh <version>` makes the source archive that goes with a release.

Licence: Apache-2.0. See NOTICE for what's included.
