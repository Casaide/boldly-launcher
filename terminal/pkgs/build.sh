#!/bin/sh
# Builds the programs Terminal ships (git, vim, curl) and what they need, from
# official source at pinned commits, for each phone type. Each is a program
# named lib*.so, so Android installs it where an app may run it, like boldly.
# The set: git, vim, ncurses, zlib, curl, Mbed TLS.
# Output: out/<abi>/{libgit.so,libgitremotehttp.so,libvim.so,libcurl.so}, out/vim (runtime),
# out/licences. Cached: delete out/ to rebuild.
set -e
cd "$(dirname "$0")"
HERE=$(pwd)
SDK=${ANDROID_HOME:-$HOME/android-sdk}
NDK=${ANDROID_NDK:-$(ls -d "$SDK"/ndk/* | sort -V | tail -1)}
TC=$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin
SRC=${PKG_SRC:-/tmp/boldly-pkgs}
mkdir -p "$SRC" out/licences

# name repo tag commit
PINS="
zlib     https://github.com/madler/zlib                  v1.4          99623ef7097352da7993ba614161fd6a311e046e
ncurses  https://github.com/ThomasDickey/ncurses-snapshots v6_6        0096bd402c4a9c8f39bd7ed266e1b8920327e4d8
mbedtls  https://github.com/Mbed-TLS/mbedtls             v3.6.8        82e69999f91126589a28b70dd75b69fbcabe2711
curl     https://github.com/curl/curl                    curl-8_24_0   e84766b621302deca6061aa5687a24e73bfaabbe
git      https://github.com/git/git                      v2.56.1       03b41523c576f26ad34085378717a0c1b287470f
vim      https://github.com/vim/vim                      v9.2.1560     ab82f53d785bbb107968ea6de556b8cde5eaaad9
"
echo "$PINS" | while read -r name repo tag commit; do
  [ -n "$name" ] || continue
  d=$SRC/$name
  [ -d "$d" ] || git clone -q --depth 1 -b "$tag" --recurse-submodules --shallow-submodules "$repo" "$d"
  got=$(git -C "$d" rev-parse HEAD)
  [ "$got" = "$commit" ] || { echo "$name: $tag is $got, not the pinned $commit" >&2; exit 1; }
done

# Android's /system/bin/sh is the shell git bakes in; the build runs it too.
[ -x /system/bin/sh ] || { mkdir -p /system/bin && ln -sf /bin/sh /system/bin/sh; }

for abi in arm64-v8a:aarch64 x86_64:x86_64; do
  a=${abi%%:*}; cpu=${abi#*:}
  [ -f out/$a/libvim.so ] && [ -f out/$a/libgit.so ] && [ -f out/$a/libcurl.so ] && continue
  P=$SRC/prefix-$a; rm -rf "$P"; mkdir -p "$P" out/$a
  export CC=$TC/$cpu-linux-android29-clang AR=$TC/llvm-ar RANLIB=$TC/llvm-ranlib
  export CFLAGS="-Os -fPIE -ffunction-sections -fdata-sections" LDFLAGS="-pie -Wl,--gc-sections"
  host=$cpu-linux-android

  (cd $SRC/zlib && make distclean >/dev/null 2>&1 || true; CHOST=$host ./configure --static --prefix=$P >/dev/null && make -s -j8 libz.a && make -s install >/dev/null)

  (cd $SRC/ncurses && make distclean >/dev/null 2>&1 || true
   ./configure -q --host=$host --prefix=$P --without-shared --with-normal --without-debug --without-cxx --without-cxx-binding \
     --without-ada --without-progs --without-tests --without-manpages --disable-db-install --with-default-terminfo-dir=/nonexistent \
     --with-fallbacks=xterm-256color,xterm,vt100,screen-256color,tmux-256color,linux --disable-home-terminfo --without-gpm --enable-widec
   make -s -j8 libs >/dev/null && make -s install.libs install.includes >/dev/null)

  (cd $SRC/mbedtls && make -s clean >/dev/null 2>&1 || true; make -s -j8 lib CC=$CC AR=$AR CFLAGS="$CFLAGS" >/dev/null
   mkdir -p $P/include $P/lib && cp -r include/mbedtls include/psa $P/include/ && cp library/*.a $P/lib/)

  # Android keeps its certificates in a folder; Mbed TLS reads it (GIT_SSL_CAPATH picks the right one per version).
  (cd $SRC/curl && make distclean >/dev/null 2>&1 || true; [ -x configure ] || autoreconf -fi >/dev/null 2>&1
   ./configure -q --host=$host --prefix=$P --disable-shared --enable-static --with-mbedtls=$P --with-zlib=$P \
     --without-libpsl --without-brotli --without-zstd --without-nghttp2 --without-libidn2 --disable-ldap --disable-rtsp \
     --disable-dict --disable-telnet --disable-tftp --disable-pop3 --disable-imap --disable-smtp --disable-gopher --disable-mqtt \
     --disable-manual --disable-docs --without-ca-bundle --with-ca-path=/system/etc/security/cacerts --enable-symbol-hiding --disable-ntlm --disable-ws
   make -s -j8 -C lib >/dev/null && make -s -C lib install >/dev/null && make -s -C include install >/dev/null
   # The curl command too, for fetching files from the shell.
   make -s -j8 -C src >/dev/null)
  $TC/llvm-strip -o out/$a/libcurl.so $SRC/curl/src/curl

  (cd $SRC/git && make -s clean >/dev/null 2>&1 || true
   cat > config.mak <<MAK
uname_S = Linux
uname_M = $cpu
CC = $CC
AR = $AR
CFLAGS = $CFLAGS -I$P/include -include $HERE/android-shim.h
LDFLAGS = $LDFLAGS -L$P/lib
prefix = /git
SHELL_PATH = /system/bin/sh
NO_GETTEXT = YesPlease
NO_PERL = YesPlease
NO_PYTHON = YesPlease
NO_TCLTK = YesPlease
NO_EXPAT = YesPlease
NO_OPENSSL = YesPlease
NO_REGEX = YesPlease
NO_ICONV = YesPlease
NO_RUST = YesPlease
NO_GITWEB = YesPlease
HAVE_DEV_TTY = YesPlease
HAVE_SYNC_FILE_RANGE =
PTHREAD_LIBS =
NEEDS_LIBRT =
CURL_LDFLAGS = -lcurl -lmbedtls -lmbedx509 -lmbedcrypto -lz
CURLDIR = $P
MAK
   make -s -j8 git git-remote-http >/dev/null)
  $TC/llvm-strip -o out/$a/libgit.so $SRC/git/git
  $TC/llvm-strip -o out/$a/libgitremotehttp.so $SRC/git/git-remote-http

  (cd $SRC/vim/src && make -s distclean >/dev/null 2>&1 || true
   PKG_CONFIG=/bin/false CPPFLAGS="-I$P/include -I$P/include/ncursesw" LDFLAGS="$LDFLAGS -L$P/lib" \
   vim_cv_toupper_broken=no vim_cv_terminfo=yes vim_cv_tgetent=zero vim_cv_getcwd_broken=no vim_cv_stat_ignores_slash=no \
   vim_cv_memmove_handles_overlap=yes vim_cv_timer_create=yes vim_cv_tty_group=world vim_cv_tty_mode=0620 \
   ./configure -q --host=$host --prefix=/vim --with-features=normal --disable-gui --without-x --disable-nls --disable-netbeans \
     --disable-xsmp --disable-libsodium --disable-canberra --disable-gpm --disable-sysmouse --disable-wayland --with-tlib=ncursesw --enable-multibyte >/dev/null
   make -s -j8 >/dev/null)
  $TC/llvm-strip -o out/$a/libvim.so $SRC/vim/src/vim
done

# vim's runtime: the core and the syntax of what people edit here.
if [ ! -d out/vim ]; then
  R=$SRC/vim/runtime; mkdir -p out/vim
  (cd $R && cp -r --parents defaults.vim filetype.vim ftoff.vim ftplugin.vim ftplugof.vim indent.vim indoff.vim scripts.vim \
    colors/default.vim colors/lists autoload/dist syntax/syntax.vim syntax/synload.vim syntax/nosyntax.vim syntax/syncolor.vim \
    syntax/manual.vim syntax/shared syntax/sh.vim syntax/json.vim syntax/markdown.vim syntax/html.vim syntax/css.vim \
    syntax/javascript.vim syntax/vim.vim syntax/go.vim syntax/python.vim syntax/c.vim syntax/diff.vim syntax/gitcommit.vim \
    syntax/gitrebase.vim syntax/gitconfig.vim syntax/conf.vim syntax/yaml.vim syntax/toml.vim syntax/make.vim syntax/kotlin.vim \
    syntax/rust.vim syntax/lua.vim ftplugin/gitcommit.vim ftplugin/sh.vim ftplugin/vim.vim "$HERE/out/vim/")
fi
# Ours: CUE (vim has none) and Boldly's colours. Copied every build, so edits land.
cp -r "$HERE/vim/." "$HERE/out/vim/"

for l in git:COPYING vim:LICENSE ncurses:COPYING zlib:LICENSE curl:COPYING mbedtls:LICENSE; do
  cp "$SRC/${l%%:*}/${l#*:}" "out/licences/${l%%:*}.txt"
done
echo "$PINS" > out/licences/SOURCES.txt
echo ok
