#!/usr/bin/env bash
# Install an APK on a running emulator/device, start the server and check
# that FreeLLMAPI answers on localhost. Used by CI; also handy locally:
#   scripts/smoke_test.sh path/to/FreeLLMAPI-x.y.z-x86_64.apk
set -uo pipefail
APK="$1"
PKG=io.github.josebamuro.freellmapi
PORT=3001

adb wait-for-device
adb install -r -g "$APK"
adb logcat -c
adb shell am start -n "$PKG/.MainActivity" --ez autostart true
adb forward tcp:$PORT tcp:$PORT

ok=0
for i in $(seq 1 90); do
  code=$(curl -s -m 5 -o /tmp/models.json -w '%{http_code}' "http://127.0.0.1:$PORT/v1/models" || true)
  if [ "$code" = "401" ] || [ "$code" = "200" ]; then ok=1; break; fi
  sleep 2
done

echo "---- server log (logcat) ----"
adb logcat -d -s FreeLLMAPI:* AndroidRuntime:E | tail -120

if [ "$ok" != 1 ]; then
  echo "FAIL: no answer from http://127.0.0.1:$PORT/v1/models"
  exit 1
fi
echo "OK: /v1/models answered HTTP $code: $(head -c 200 /tmp/models.json)"
dash=$(curl -s -m 5 -o /dev/null -w '%{http_code}' "http://127.0.0.1:$PORT/")
echo "Dashboard: HTTP $dash"
[ "$dash" = "200" ] || { echo "FAIL: dashboard did not load"; exit 1; }

# Give the server a moment to reach the internet once (catalog sync) and make
# sure TLS from the embedded node works.
sleep 20
if adb logcat -d -s FreeLLMAPI:* | grep -Ei 'unable to get local issuer|self.signed|CERT_|certificate' ; then
  echo "FAIL: TLS certificate errors from node"
  exit 1
fi
echo "Smoke test passed"
