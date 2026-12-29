#!/bin/sh
# One source archive per release, for the programs Terminal ships under the
# GPL (git) and other licences that ask for source or notices (vim, ncurses,
# zlib, curl, Mbed TLS): the exact pinned upstream source (with submodules),
# our Android shim, vimrc and build script, the licences, and how to build.
# Usage: pkgs/source.sh <version> [out-dir]
set -e
cd "$(dirname "$0")"
HERE=$(pwd)
V=${1:?version}
OUT=${2:-$HERE/../out/release}
SRC=${PKG_SRC:-/tmp/boldly-pkgs}
NAME=boldly-terminal-$V-source
T=$(mktemp -d); D=$T/$NAME; mkdir -p "$D/upstream" "$D/boldly"
# Pins come from build.sh, so the archive always matches what was built.
sed -n '/^PINS="/,/^"/p' build.sh | grep -v '"' | while read -r name repo tag commit; do
  [ -n "$name" ] || continue
  got=$(git -C "$SRC/$name" rev-parse HEAD)
  [ "$got" = "$commit" ] || { echo "$name is at $got, not $commit" >&2; exit 1; }
  git -C "$SRC/$name" archive --prefix="$name/" HEAD | tar -x -C "$D/upstream"
  git -C "$SRC/$name" submodule foreach --quiet --recursive \
    "git archive --prefix=\"$name/\$sm_path/\" HEAD | tar -x -C \"$D/upstream\""
  echo "$name $repo $tag $commit" >> "$D/upstream/PINS.txt"
done
cp build.sh android-shim.h vimrc "$D/boldly/"
cp -r out/licences "$D/licences"
for p in ../packages/out/*/; do n=$(basename "$p"); mkdir -p "$D/licences/wasm-$n"; cp "$p"/LICENSE* "$p"/COPYING* "$p"/UNLICENSE* "$D/licences/wasm-$n/" 2>/dev/null || true; done
cat > "$D/README.md" <<TXT
# Boldly Terminal $V: source for bundled programs

Boldly Terminal ships git, vim and the libraries they use, built from the
official source at the commits in upstream/PINS.txt, unmodified apart from
boldly/android-shim.h (added with -include for Android's missing
pthread_setcancelstate) and the configure options in boldly/build.sh.

To build: install the Android NDK, put upstream/<name> at \$PKG_SRC/<name>
(each must be a git checkout at the pinned commit, or remove that check),
then run boldly/build.sh with ANDROID_HOME set. Outputs are lib*.so programs
for arm64-v8a and x86_64.

Licences are in licences/. The WebAssembly packages (ripgrep, jaq,
RustPython) are under permissive licences, also in licences/.
TXT
mkdir -p "$OUT"
tar -C "$T" -czf "$OUT/$NAME.tar.gz" "$NAME"
rm -rf "$T"
ls -la "$OUT/$NAME.tar.gz"
