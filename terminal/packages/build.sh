#!/bin/sh
# Builds Terminal's WebAssembly packages (ripgrep, jq; Python is fetched, see below) from pinned
# crates.io sources with their published Cargo.lock, for wasm32-wasip1, and
# puts each package folder in app/src/main/assets/packages. Cached in
# packages/out; delete it to rebuild. package.cue in each folder is the source
# of truth; pkgjson (core/wasm) checks it and records the hashes
# the phone checks before running anything. jq's crate has no licence file,
# so packages/jq/LICENSE-MIT is upstream's, from tag v3.2.0.
set -e
cd "$(dirname "$0")"
SRC=${BOLDLY_SRC:-$(cd .. && pwd)/core}
RUST=1.100.1
rustup toolchain install $RUST --profile minimal --target wasm32-wasip1 >/dev/null 2>&1 || rustup target add --toolchain $RUST wasm32-wasip1
# crate name, version, cargo flags, wasm file, package folder, small (built for size)
build() {
  crate=$1 ver=$2 flags=$3 file=$4 pkg=$5 small=$6
  out=out/$pkg
  how="$crate $ver $flags $small $RUST"
  if [ ! -f "$out/$file" ] || [ "$(cat "$out/.how" 2>/dev/null)" != "$how" ]; then
    rm -rf "$out" && mkdir -p "$out"
    # Small: less code to compile on the phone and to keep in memory (Python: 29 -> 22 MB,
    # 185 -> 137 MB while running, same speed).
    opt=3; lto=false; [ "$small" = small ] && opt=s && lto=true
    CARGO_PROFILE_RELEASE_STRIP=true CARGO_PROFILE_RELEASE_OPT_LEVEL=$opt CARGO_PROFILE_RELEASE_LTO=$lto \
    CARGO_PROFILE_RELEASE_CODEGEN_UNITS=$([ "$small" = small ] && echo 1 || echo 16) cargo +$RUST install --quiet --locked --target wasm32-wasip1 \
      --root "$out/root" $flags --version "=$ver" "$crate"
    mv "$out/root/bin/$file" "$out/$file" && rm -rf "$out/root"
    echo "$how" > "$out/.how"
    src=$(ls -d "$HOME"/.cargo/registry/src/*/"$crate-$ver" | head -1)
    for l in "$src"/LICENSE* "$src"/COPYING "$src"/UNLICENSE; do [ -f "$l" ] && cp "$l" "$out/"; done; true
  fi
  cp "$pkg"/package.cue "$out/"; for l in "$pkg"/LICENSE*; do [ -f "$l" ] && cp "$l" "$out/"; done; true
}
build ripgrep 16.0.0 "" rg.wasm rg
build jaq 3.2.0 "--no-default-features" jaq.wasm jq
# Python is too big for the APK: phones fetch the one file published on the files
# branch, so this takes that very file (a fresh build differs byte for byte, and
# its hash would never match). It was built with:
#   build rustpython 0.6.0 "--no-default-features --features stdlib,stdio,freeze-stdlib,importlib,host_env,encodings" rustpython.wasm python small
# fetch <package folder> <file> <sha256>: the published file, checked.
fetch() {
  pkg=$1 file=$2 sum=$3 out=out/$1
  url=https://raw.githubusercontent.com/Casaide/boldly-launcher/files/$pkg/$(sed -n 's/^version: *"\(.*\)"/\1/p' $pkg/package.cue)
  if [ "$(sha256sum "$out/$file" 2>/dev/null | cut -d' ' -f1)" != "$sum" ]; then
    rm -rf "$out" && mkdir -p "$out"
    curl -fsSL -o "$out/$file" "$url/$file"
    curl -fsSL -o "$out/LICENSE" "$url/LICENSE"
    echo "$sum  $out/$file" | sha256sum -c --quiet
  fi
  cp "$pkg"/package.cue "$out/"
}
fetch python rustpython.wasm 8a86229cc5e4caf1418e03969aed238e88c1c2957beec7583186d8602151b426
(cd "$SRC" && go run ./wasm/cmd/pkgjson "$OLDPWD/out/rg" "$OLDPWD/out/jq" "$OLDPWD/out/python")
# A package whose package.cue has `download` doesn't ship its .wasm: the phone fetches it
# with `pkg install` and checks it against the hash recorded here. Its files go to
# $RELEASE, to be uploaded to that address.
A=../app/src/main/assets/packages
RELEASE=${BOLDLY_PACKAGES_RELEASE:-$(pwd)/out/release}
rm -rf $A && mkdir -p $A
for p in rg jq python; do
  cp -r out/$p $A/ && rm -f $A/$p/.how
  if grep -q '^download' $p/package.cue; then
    for f in out/$p/*.wasm; do rm $A/$p/$(basename $f); mkdir -p "$RELEASE" && cp $f "$RELEASE/"; done
  fi
done
du -sh $A
