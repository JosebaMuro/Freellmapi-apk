#!/bin/sh
# Installer run by the self-extracting FreeLLMAPI-*.run file (makeself).
#   sh FreeLLMAPI-...-x64.run                 install for this user (~/.local)
#   sudo sh FreeLLMAPI-...-x64.run            install for everyone (/opt, /usr/local)
#   sh FreeLLMAPI-...-x64.run -- --prefix DIR install the program into DIR
# Data stays in ~/.local/share/freellmapi and is never touched.
set -e
SRC="$(pwd)"
if [ "$(id -u)" = 0 ]; then
  PREFIX=/opt/freellmapi; BIN=/usr/local/bin; SHARE=/usr/share
else
  PREFIX="$HOME/.local/opt/freellmapi"; BIN="$HOME/.local/bin"; SHARE="${XDG_DATA_HOME:-$HOME/.local/share}"
fi
while [ $# -gt 0 ]; do
  case "$1" in
    --prefix) PREFIX="$2"; shift 2 ;;
    --prefix=*) PREFIX="${1#*=}"; shift ;;
    *) echo "Opción desconocida: $1" >&2; exit 2 ;;
  esac
done

echo "Instalando FreeLLMAPI en $PREFIX"
# Only ever replace a folder that a previous FreeLLMAPI install created.
if [ -d "$PREFIX" ] && [ -n "$(ls -A "$PREFIX")" ]; then
  if [ ! -f "$PREFIX/.freellmapi-install" ]; then
    echo "$PREFIX ya existe y no es una instalación de FreeLLMAPI; elige otro --prefix." >&2
    exit 1
  fi
  rm -rf "$PREFIX"
fi
mkdir -p "$PREFIX" "$BIN" "$SHARE/applications" "$SHARE/icons/hicolor/256x256/apps"
cp -a "$SRC/app/." "$PREFIX/"
touch "$PREFIX/.freellmapi-install"
ln -sf "$PREFIX/freellmapi" "$BIN/freellmapi"
cp "$SRC/freellmapi.png" "$SHARE/icons/hicolor/256x256/apps/freellmapi.png"
sed "s|^Exec=.*|Exec=$PREFIX/freellmapi|" "$SRC/freellmapi.desktop" > "$SHARE/applications/freellmapi.desktop"

cat > "$PREFIX/uninstall.sh" <<UNINSTALL
#!/bin/sh
# Removes the program. Your data in ~/.local/share/freellmapi is kept.
rm -f "$BIN/freellmapi" "$SHARE/applications/freellmapi.desktop" "$SHARE/icons/hicolor/256x256/apps/freellmapi.png"
rm -rf "$PREFIX"
echo "FreeLLMAPI desinstalado (tus datos siguen en ~/.local/share/freellmapi)."
UNINSTALL
chmod +x "$PREFIX/uninstall.sh"

echo
echo "Listo. Arráncalo con: freellmapi   (o desde el menú de aplicaciones)"
case ":$PATH:" in *":$BIN:"*) ;; *) echo "Nota: $BIN no está en tu PATH; usa $PREFIX/freellmapi" ;; esac
echo "Panel: http://127.0.0.1:3001/   API: http://127.0.0.1:3001/v1"
echo "Desinstalar: $PREFIX/uninstall.sh"
