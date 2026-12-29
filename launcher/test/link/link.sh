#!/bin/sh
# Called by check.sh: compiles the link code with kotlinc and runs LinkCheck.
set -e
kotlinc -nowarn -cp "$OUT/json.jar" -d "$OUT/link.jar" \
  "$SRC/Nip44.java" "$SRC/Schnorr.java" "$SRC/Hex.java" "$SRC/Event.java" "$SRC/Gift.java" "$SRC/WebSocket.java" \
  "$SRC/Relay.kt" "$SRC/Npub.kt" "$SRC/Courier.kt" "$HERE/TinyRelay.java" "$HERE/LinkCheck.kt" 2>&1 | grep -v '^warning' || true
javac -d "$OUT/linkjava" -cp "$OUT/json.jar:$OUT/link.jar" "$SRC/Nip44.java" "$SRC/Schnorr.java" "$SRC/Hex.java" "$SRC/Event.java" "$SRC/Gift.java" "$SRC/WebSocket.java" "$HERE/TinyRelay.java"
HERE="$HERE" kotlin -cp "$OUT/link.jar:$OUT/linkjava:$OUT/json.jar" casa.cassidy.boldly.link.LinkCheckKt
