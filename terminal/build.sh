#!/bin/sh
# Builds a signed Boldly Terminal APK in a cloud container (or anywhere with
# an Android SDK + NDK and Go). The terminal core is the Go module in core/
# (BOLDLY_SRC overrides it). Signing: BOLDLY_KEYS names the signing properties.
set -e
cd "$(dirname "$0")"
SDK=${ANDROID_HOME:-$HOME/android-sdk}
NDK=${ANDROID_NDK:-$(ls -d "$SDK"/ndk/* | sort -V | tail -1)}
TC=$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin
SRC=${BOLDLY_SRC:-$(pwd)/core}
# Phones only by default (about 10 MB smaller); BOLDLY_ABIS="arm64-v8a x86_64" adds the emulator.
ABIS=${BOLDLY_ABIS:-arm64-v8a}
rm -rf app/src/main/jniLibs
for abi in arm64-v8a:arm64:aarch64 x86_64:amd64:x86_64; do
  a=${abi%%:*}; rest=${abi#*:}; goarch=${rest%%:*}; cc=${rest#*:}
  case " $ABIS " in *" $a "*) ;; *) continue ;; esac
  mkdir -p app/src/main/jniLibs/$a
  (cd "$SRC" && CGO_ENABLED=1 GOOS=android GOARCH=$goarch CC=$TC/$cc-linux-android29-clang \
    go build -trimpath -ldflags='-s -w -extldflags=-Wl,-soname,libboldlyterm.so' -buildmode=c-shared -o "$OLDPWD/app/src/main/jniLibs/$a/libboldlyterm.so" ./android)
  rm -f app/src/main/jniLibs/$a/libboldlyterm.h
  # The boldly command: a program, named lib*.so so Android installs it where apps may run it.
  (cd "$SRC" && CGO_ENABLED=1 GOOS=android GOARCH=$goarch CC=$TC/$cc-linux-android29-clang \
    go build -trimpath -ldflags='-s -w' -buildmode=pie -o "$OLDPWD/app/src/main/jniLibs/$a/libboldlycli.so" ./android/cli)
  (cd "$SRC" && CGO_ENABLED=1 GOOS=android GOARCH=$goarch CC=$TC/$cc-linux-android29-clang \
    go build -trimpath -ldflags='-s -w' -buildmode=pie -o "$OLDPWD/app/src/main/jniLibs/$a/libboldlypkg.so" ./android/pkg)
done
# git, vim and what they need (pkgs/build.sh: pinned official source, cached in pkgs/out).
./pkgs/build.sh
for a in $ABIS; do cp pkgs/out/$a/*.so app/src/main/jniLibs/$a/; done
rm -rf app/src/main/assets/pkgs && mkdir -p app/src/main/assets/pkgs && cp -r pkgs/out/vim pkgs/out/licences pkgs/vimrc app/src/main/assets/pkgs/
# WebAssembly packages (packages/build.sh: pinned crates, into assets/packages) and the one
# program that runs them all.
BOLDLY_SRC="$SRC" ./packages/build.sh
# play.sh builds the same parts into a Play bundle.
[ -z "$BOLDLY_PARTS_ONLY" ] || exit 0
KEYS=${BOLDLY_KEYS:-}
if [ -f "$KEYS" ] && ! grep -q '^boldly.store=' "$HOME/.gradle/gradle.properties" 2>/dev/null; then
  mkdir -p "$HOME/.gradle" && cat "$KEYS" >> "$HOME/.gradle/gradle.properties"
fi
[ -f local.properties ] || echo "sdk.dir=$SDK" > local.properties
SHA=$(git rev-parse --short HEAD)
./gradlew --no-daemon -q assembleRelease -Pboldly.versionCode=$(( $(date +%s) / 60 )) -Pboldly.versionName="${BOLDLY_VERSION:-0.1-$SHA}" -Pboldly.abis="$(echo $ABIS | tr ' ' ,)"
OUT=${BOLDLY_OUT:-$(pwd)/out}
if [ -d "$(dirname "$OUT")" ]; then
  mkdir -p "$OUT"
  cp app/build/outputs/apk/release/app-release.apk "$OUT/boldly-terminal-$SHA.apk"
  echo "$OUT/boldly-terminal-$SHA.apk"
fi
