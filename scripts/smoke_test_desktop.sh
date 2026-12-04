#!/usr/bin/env bash
# Unpack a portable desktop build, start it with a throwaway data folder and
# check that the API and the dashboard answer. Used by CI; also handy locally:
#   scripts/smoke_test_desktop.sh dist/FreeLLMAPI-x.y.z-linux-x64.tar.gz
set -uo pipefail
ARCHIVE="$1"
PORT="${PORT:-3911}"
WORK="$(mktemp -d)"
mkdir -p "$WORK/pkg" "$WORK/data"

case "$ARCHIVE" in
  *.zip) 7z x -bd -o"$WORK/pkg" "$ARCHIVE" >/dev/null ;;
  *)     tar -C "$WORK/pkg" -xzf "$ARCHIVE" ;;
esac
DIR="$(echo "$WORK"/pkg/*)"

# Start through the same entry point users double-click / run.
export FREELLMAPI_DATA_DIR="$WORK/data" PORT
if [ -f "$DIR/FreeLLMAPI.cmd" ]; then
  (cd "$DIR" && cmd //c FreeLLMAPI.cmd > "$WORK/server.log" 2>&1) &
else
  "$DIR/freellmapi" > "$WORK/server.log" 2>&1 &
fi

ok=0
for i in $(seq 1 60); do
  code=$(curl -s -m 5 -o "$WORK/models.json" -w '%{http_code}' "http://127.0.0.1:$PORT/v1/models" || true)
  if [ "$code" = "401" ] || [ "$code" = "200" ]; then ok=1; break; fi
  sleep 2
done
dash=$(curl -s -m 5 -o /dev/null -w '%{http_code}' "http://127.0.0.1:$PORT/" || true)
sleep 5

echo "---- server log ----"
tail -80 "$WORK/server.log"
echo "---- data folder ----"
ls -la "$WORK/data"

fail=0
[ "$ok" = 1 ] && echo "OK: /v1/models answered HTTP $code" || { echo "FAIL: no answer from /v1/models"; fail=1; }
[ "$dash" = 200 ] && echo "OK: dashboard HTTP 200" || { echo "FAIL: dashboard answered HTTP $dash"; fail=1; }
[ -f "$WORK/data/.env" ] && [ -f "$WORK/data/freeapi.db" ] || { echo "FAIL: data folder not populated"; fail=1; }
if grep -Eqi 'better-sqlite3 is not installed|Failed to start' "$WORK/server.log"; then
  echo "FAIL: server reported a startup error"; fail=1
fi

# Stop the server (and on Windows the node.exe behind cmd).
if [ -f "$DIR/FreeLLMAPI.cmd" ]; then
  taskkill //F //IM node.exe >/dev/null 2>&1 || true
else
  pkill -f "$DIR/launcher.mjs" || true
fi
[ "$fail" = 0 ] && echo "Smoke test passed"
exit "$fail"
