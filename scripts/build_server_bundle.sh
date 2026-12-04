#!/usr/bin/env bash
# Build FreeLLMAPI (server + dashboard) from upstream and pack the production
# runtime into app/src/main/assets/server.zip for the Android app.
#
#   scripts/build_server_bundle.sh [upstream-ref]
#
# The ref defaults to the contents of UPSTREAM_REF. Only pure-JavaScript
# production dependencies are shipped: on Android the server uses Node's
# built-in node:sqlite instead of better-sqlite3, and image resizing (sharp)
# is skipped gracefully when its native library is missing.
#
# With BUNDLE_TARGET=desktop the native modules (better-sqlite3, sharp) are
# installed for the machine running the script and kept, and the staged tree
# is left in build/server-stage instead of being zipped: see
# scripts/build_desktop_bundle.sh.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
REF="${1:-$(tr -d '[:space:]' < "$ROOT/UPSTREAM_REF")}"
REPO_URL="${FREELLMAPI_REPO_URL:-https://github.com/tashfeenahmed/freellmapi.git}"
WORK="$ROOT/build/upstream"
STAGE="$ROOT/build/server-stage"
ASSETS="$ROOT/app/src/main/assets"
TARGET="${BUNDLE_TARGET:-android}"

rm -rf "$WORK" "$STAGE"
mkdir -p "$WORK" "$STAGE" "$ASSETS"

echo "==> Fetching $REPO_URL @ $REF"
git -C "$WORK" init -q
git -C "$WORK" remote add origin "$REPO_URL"
git -C "$WORK" fetch -q --depth 1 origin "$REF"
git -C "$WORK" checkout -q FETCH_HEAD
COMMIT="$(git -C "$WORK" rev-parse HEAD)"
# cd first: on Windows (Git Bash) node cannot resolve /d/... style paths.
VERSION="$(cd "$WORK" && node -p "require('./desktop/package.json').version")"

echo "==> Building FreeLLMAPI $VERSION ($COMMIT)"
(
  cd "$WORK"
  npm ci --no-audit --no-fund
  npm run build -w server
  npm run build -w client
)

echo "==> Installing the server's production dependencies only"
# The workspace root also carries the dashboard's and CLI's dependencies; a
# fresh install scoped to the server workspace ships a third of the size.
cp "$WORK/package.json" "$WORK/package-lock.json" "$STAGE/"
for ws in shared server client cli; do
  mkdir -p "$STAGE/$ws"
  cp "$WORK/$ws/package.json" "$STAGE/$ws/"
done
if [ "$TARGET" = desktop ]; then
  # Install scripts fetch better-sqlite3's prebuilt binary, and the optional
  # @img/* packages carry sharp's, both for this OS and CPU.
  (cd "$STAGE" && npm ci --omit=dev -w server --no-audit --no-fund)
else
  (cd "$STAGE" && npm ci --omit=dev --omit=optional -w server --ignore-scripts --no-audit --no-fund)
fi
rm -rf "$STAGE/client" "$STAGE/cli" "$STAGE/package-lock.json"
mkdir -p "$STAGE/client" "$STAGE/desktop"
cp -r "$WORK/shared/." "$STAGE/shared/"
cp -r "$WORK/server/dist" "$STAGE/server/dist"
cp -r "$WORK/client/dist" "$STAGE/client/dist"
cp "$WORK/desktop/package.json" "$STAGE/desktop/package.json"
cp "$WORK/LICENSE" "$STAGE/LICENSE"

# Native modules cannot load on Android (no prebuilt android binaries); drop
# them so the APK stays small. The server handles their absence.
if [ "$TARGET" = android ]; then
  rm -rf "$STAGE/node_modules/sharp" "$STAGE/node_modules/@img" \
         "$STAGE/node_modules/better-sqlite3" "$STAGE/server/node_modules/sharp"
fi
# Workspace links (node_modules/@freellmapi/*, the CLI) are not needed at
# runtime: the server only imports @freellmapi/shared for types.
rm -rf "$STAGE/node_modules/@freellmapi" "$STAGE/node_modules/freellmapi" \
       "$STAGE/node_modules/.bin" "$STAGE/server/node_modules/.bin"
find "$STAGE" -name '*.map' -delete
find "$STAGE" \( -name '*.md' -o -name '*.d.ts' -o -name '*.d.mts' -o -name '*.d.cts' \) \
  -not -path '*/client/dist/*' -delete

cat > "$STAGE/BUNDLE_INFO" <<EOF
version=$VERSION
commit=$COMMIT
EOF

if [ "$TARGET" = desktop ]; then
  echo "==> Server staged in $STAGE (FreeLLMAPI $VERSION)"
  exit 0
fi

echo "==> Packing server.zip"
rm -f "$ASSETS/server.zip"
python3 "$ROOT/scripts/zip_tree.py" "$STAGE" "$ASSETS/server.zip"
printf '%s\n%s\n' "$VERSION" "$COMMIT" > "$ASSETS/server.version"
ls -lh "$ASSETS/server.zip"
