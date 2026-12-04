#!/usr/bin/env bash
# Install each installer in dist/ for this platform, start FreeLLMAPI from the
# installed copy with a throwaway data folder, check the API and the
# dashboard, then uninstall. Used by CI:
#   scripts/smoke_test_installers.sh windows-x64|linux-x64|linux-arm64
set -uo pipefail
NAME="$1"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
PORT="${PORT:-3921}"
WORK="$(mktemp -d)"
fail=0

check_api() { # <label> <log>
  local ok=0 code dash
  for i in $(seq 1 60); do
    code=$(curl -s -m 5 -o /dev/null -w '%{http_code}' "http://127.0.0.1:$PORT/v1/models" || true)
    if [ "$code" = 401 ] || [ "$code" = 200 ]; then ok=1; break; fi
    sleep 2
  done
  dash=$(curl -s -m 5 -o /dev/null -w '%{http_code}' "http://127.0.0.1:$PORT/" || true)
  sleep 3
  echo "---- $1: server log ----"
  tail -40 "$2"
  if [ "$ok" = 1 ] && [ "$dash" = 200 ]; then
    echo "OK $1: /v1/models HTTP $code, dashboard HTTP $dash"
  else
    echo "FAIL $1: /v1/models HTTP ${code:-none}, dashboard HTTP $dash"; fail=1
  fi
  if grep -Eqi 'EROFS|EACCES|read-only file system|Failed to start' "$2"; then
    echo "FAIL $1: server reported a write/startup error"; fail=1
  fi
}

case "$NAME" in
  windows-*)
    msi="$(ls "$ROOT"/dist/*.msi)"
    echo "==> msiexec /i $msi"
    msiexec //i "$(cygpath -w "$msi")" //qn //norestart //l*v "$(cygpath -w "$WORK/install.log")"
    rc=$?
    [ $rc = 0 ] || { echo "FAIL: msiexec exit $rc"; tail -60 "$WORK/install.log"; exit 1; }
    dir="/c/Program Files/FreeLLMAPI"
    lnk="/c/ProgramData/Microsoft/Windows/Start Menu/Programs/FreeLLMAPI.lnk"
    [ -f "$dir/FreeLLMAPI.cmd" ] && [ -f "$dir/node/node.exe" ] || { echo "FAIL: files missing in $dir"; fail=1; }
    [ -f "$lnk" ] && echo "OK: Start menu shortcut" || { echo "FAIL: no Start menu shortcut"; fail=1; }

    export FREELLMAPI_DATA_DIR="$(cygpath -w "$WORK/data")" PORT
    (cd "$dir" && cmd //c FreeLLMAPI.cmd > "$WORK/msi.log" 2>&1) &
    check_api "MSI" "$WORK/msi.log"
    taskkill //F //IM node.exe >/dev/null 2>&1 || true
    sleep 3

    echo "==> msiexec /x"
    msiexec //x "$(cygpath -w "$msi")" //qn //norestart
    [ ! -e "$dir/FreeLLMAPI.cmd" ] && echo "OK: uninstalled" || { echo "FAIL: files left after uninstall"; fail=1; }
    ;;

  linux-*)
    export FREELLMAPI_NO_BROWSER=1 PORT

    app="$(ls "$ROOT"/dist/*.AppImage)"
    echo "==> AppImage $app"
    # GitHub runners have no FUSE; the runtime extracts itself instead. (The
    # read-only program folder case is covered by the .run test below.)
    export APPIMAGE_EXTRACT_AND_RUN=1
    FREELLMAPI_DATA_DIR="$WORK/data-appimage" "$app" > "$WORK/appimage.log" 2>&1 &
    check_api "AppImage" "$WORK/appimage.log"
    pkill -f 'usr/lib/freellmapi/launcher.mjs' || true
    unset APPIMAGE_EXTRACT_AND_RUN
    sleep 2

    run="$(ls "$ROOT"/dist/*.run)"
    echo "==> .run $run (into a throwaway HOME)"
    home="$WORK/home"
    mkdir -p "$home"
    HOME="$home" sh "$run" || { echo "FAIL: .run installer exit $?"; fail=1; }
    for f in "$home/.local/bin/freellmapi" "$home/.local/share/applications/freellmapi.desktop" \
             "$home/.local/opt/freellmapi/node/bin/node"; do
      [ -e "$f" ] || { echo "FAIL: missing $f"; fail=1; }
    done
    # Read-only program folder, as it would be for a root install used by a user.
    chmod -R a-w "$home/.local/opt/freellmapi"
    HOME="$home" FREELLMAPI_DATA_DIR="$WORK/data-run" "$home/.local/bin/freellmapi" > "$WORK/run.log" 2>&1 &
    check_api ".run" "$WORK/run.log"
    pkill -f '.local/opt/freellmapi/launcher.mjs' || true
    sleep 2
    chmod -R u+w "$home/.local/opt/freellmapi"
    HOME="$home" "$home/.local/opt/freellmapi/uninstall.sh"
    [ ! -e "$home/.local/bin/freellmapi" ] && [ ! -e "$home/.local/opt/freellmapi" ] \
      && echo "OK: uninstalled" || { echo "FAIL: files left after uninstall"; fail=1; }
    ;;
esac

[ "$fail" = 0 ] && echo "Installer smoke test passed"
exit "$fail"
