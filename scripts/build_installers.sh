#!/usr/bin/env bash
# Turn the portable bundle made by build_desktop_bundle.sh into installers:
#   windows-x64             -> FreeLLMAPI-<ver>-windows.N-x64.msi      (WiX 5)
#   linux-x64 / linux-arm64 -> FreeLLMAPI-<ver>-linux.N-<cpu>.AppImage (appimagetool)
#                              FreeLLMAPI-<ver>-linux.N-<cpu>.run      (makeself)
#
#   scripts/build_installers.sh <name> [version]
#
# Run it right after build_desktop_bundle.sh with the same arguments, on the
# same machine. Needs `wix` (dotnet tool) on Windows and `makeself` on Linux;
# appimagetool is downloaded.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NAME="$1"
VERSION="${2:-$(tr -d '[:space:]' < "$ROOT/VERSION")}"
PLATFORM="${NAME%%-*}"
ARCH="${NAME#*-}"
if [[ "$VERSION" == *-android* ]]; then
  PKG="FreeLLMAPI-${VERSION/-android/-$PLATFORM}-$ARCH"
else
  PKG="FreeLLMAPI-$VERSION-$NAME"
fi
BUNDLE="$ROOT/build/desktop/$PKG"
DIST="$ROOT/dist"
WORK="$ROOT/build/installers"
[ -d "$BUNDLE" ] || { echo "missing $BUNDLE: run build_desktop_bundle.sh first" >&2; exit 1; }
rm -rf "$WORK"
mkdir -p "$WORK" "$DIST"

# 0.16.55-android.2 -> 0.16.5502: MSI versions are numeric and only the first
# three fields count for upgrades, so the release number goes into the third.
upstream="${VERSION%%-*}"
rel="$(echo "$VERSION" | sed -n 's/.*\.\([0-9]\{1,\}\)$/\1/p')"
IFS=. read -r vmaj vmin vpatch <<< "$upstream"
MSI_VERSION="$vmaj.$vmin.$((vpatch * 100 + ${rel:-0}))"

case "$NAME" in
  windows-*)
    echo "==> MSI $MSI_VERSION"
    src="$(cygpath -w "$BUNDLE")"
    wix build -arch x64 \
      -d "SourceDir=$src" \
      -d "MsiVersion=$MSI_VERSION" \
      -d "DisplayVersion=$VERSION" \
      -d "IconFile=$(cygpath -w "$ROOT/desktop/freellmapi.ico")" \
      -o "$(cygpath -w "$DIST/$PKG.msi")" \
      "$(cygpath -w "$ROOT/desktop/windows/FreeLLMAPI.wxs")"
    ls -lh "$DIST/$PKG.msi"
    ;;

  linux-*)
    case "$ARCH" in
      x64) AI_ARCH=x86_64 ;;
      arm64) AI_ARCH=aarch64 ;;
      *) echo "unknown arch $ARCH" >&2; exit 1 ;;
    esac

    echo "==> AppImage"
    appdir="$WORK/FreeLLMAPI.AppDir"
    mkdir -p "$appdir/usr/lib/freellmapi"
    cp -a "$BUNDLE/." "$appdir/usr/lib/freellmapi/"
    cp "$ROOT/desktop/linux/AppRun" "$appdir/AppRun"
    cp "$ROOT/desktop/linux/freellmapi.desktop" "$appdir/freellmapi.desktop"
    cp "$ROOT/desktop/freellmapi.png" "$appdir/freellmapi.png"
    cp "$ROOT/desktop/freellmapi.png" "$appdir/.DirIcon"
    chmod +x "$appdir/AppRun"
    tool="$WORK/appimagetool"
    curl -fsSL --retry 4 -o "$tool" \
      "https://github.com/AppImage/appimagetool/releases/download/continuous/appimagetool-$AI_ARCH.AppImage"
    chmod +x "$tool"
    ARCH="$AI_ARCH" APPIMAGE_EXTRACT_AND_RUN=1 "$tool" --no-appstream "$appdir" "$DIST/$PKG.AppImage"
    chmod +x "$DIST/$PKG.AppImage"
    ls -lh "$DIST/$PKG.AppImage"

    echo "==> .run (makeself)"
    payload="$WORK/run-payload"
    mkdir -p "$payload/app"
    cp -a "$BUNDLE/." "$payload/app/"
    cp "$ROOT/desktop/linux/install.sh" "$ROOT/desktop/linux/freellmapi.desktop" \
       "$ROOT/desktop/freellmapi.png" "$payload/"
    chmod +x "$payload/install.sh"
    makeself --xz --tar-quietly "$payload" "$DIST/$PKG.run" "FreeLLMAPI $VERSION" ./install.sh
    ls -lh "$DIST/$PKG.run"
    ;;
  *)
    echo "unknown target $NAME" >&2; exit 1 ;;
esac
