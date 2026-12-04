#!/usr/bin/env bash
# Build a portable FreeLLMAPI for the machine running the script and pack it
# into dist/: a folder with Node.js, the server, the dashboard and a launcher.
#
#   scripts/build_desktop_bundle.sh <name> [version]
#
# <name> is <platform>-<cpu> (windows-x64, linux-x64, linux-arm64) and must
# match the OS and CPU running the script, because the native modules
# (better-sqlite3, sharp) and Node.js itself are taken from this machine.
# Windows runs it under Git Bash. [version] defaults to the contents of VERSION.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NAME="$1"
VERSION="${2:-$(tr -d '[:space:]' < "$ROOT/VERSION")}"
STAGE="$ROOT/build/server-stage"
# Releases are versioned like 0.16.55-android.2; the desktop files carry their
# own platform instead: FreeLLMAPI-0.16.55-windows.2-x64.zip,
# FreeLLMAPI-0.16.55-linux.2-arm64.tar.gz.
PLATFORM="${NAME%%-*}"
ARCH="${NAME#*-}"
if [[ "$VERSION" == *-android* ]]; then
  PKG="FreeLLMAPI-${VERSION/-android/-$PLATFORM}-$ARCH"
else
  PKG="FreeLLMAPI-$VERSION-$NAME"
fi
OUT="$ROOT/build/desktop/$PKG"

BUNDLE_TARGET=desktop "$ROOT/scripts/build_server_bundle.sh"

echo "==> Assembling $PKG"
rm -rf "$OUT"
mkdir -p "$OUT" "$ROOT/dist"
cp -r "$STAGE/." "$OUT/"
cp "$ROOT/desktop/launcher.mjs" "$ROOT/desktop/LEEME.txt" "$OUT/"

# Ship the very Node.js binary that installed the native modules, so their ABI
# always matches. setup-node provides the official nodejs.org build.
NODE_EXE="$(node -p process.execPath)"
case "$NAME" in
  windows-*)
    NODE_EXE="$(cygpath -u "$NODE_EXE")"
    NODE_HOME="$(dirname "$NODE_EXE")"
    mkdir -p "$OUT/node"
    cp "$NODE_EXE" "$OUT/node/node.exe"
    cp "$ROOT/desktop/FreeLLMAPI.cmd" "$OUT/"
    ;;
  *)
    NODE_HOME="$(dirname "$(dirname "$NODE_EXE")")"
    mkdir -p "$OUT/node/bin"
    cp "$NODE_EXE" "$OUT/node/bin/node"
    cp "$ROOT/desktop/freellmapi" "$OUT/"
    chmod +x "$OUT/freellmapi" "$OUT/node/bin/node"
    ;;
esac
if [ -f "$NODE_HOME/LICENSE" ]; then
  cp "$NODE_HOME/LICENSE" "$OUT/node/LICENSE"
else
  echo "::warning::Node.js LICENSE not found next to $NODE_EXE"
fi
"$OUT/node/"*node* -v 2>/dev/null || "$OUT/node/bin/node" -v

echo "==> Packing"
case "$NAME" in
  windows-*)
    rm -f "$ROOT/dist/$PKG.zip"
    (cd "$ROOT/build/desktop" && 7z a -tzip -mx=9 -bd "$ROOT/dist/$PKG.zip" "$PKG" >/dev/null)
    ls -lh "$ROOT/dist/$PKG.zip"
    ;;
  *)
    tar -C "$ROOT/build/desktop" -czf "$ROOT/dist/$PKG.tar.gz" "$PKG"
    ls -lh "$ROOT/dist/$PKG.tar.gz"
    ;;
esac
