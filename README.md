# FreeLLMAPI para Android, Windows y Linux

APK que ejecuta [FreeLLMAPI](https://github.com/tashfeenahmed/freellmapi) dentro del móvil y lo expone como **API local compatible con OpenAI** en `http://127.0.0.1:3001/v1`, para que cualquier app del teléfono (clientes de chat, agentes, Tasker, scripts…) pueda usarlo. No necesita Termux ni root.

**Descargas:** [Releases](../../releases/latest) · `arm64-v8a` para casi cualquier móvil actual, `armeabi-v7a` para móviles de 32 bits, `x86_64` para emuladores y Chromebooks.

**Instaladores de escritorio:** cada Release trae

| Archivo | Para | Cómo |
| --- | --- | --- |
| `FreeLLMAPI-<versión>-windows.N-x64.msi` | Windows 10/11 x64 | Doble clic para instalar en `Archivos de programa`; arranca desde **Inicio → FreeLLMAPI** y deja la ventana abierta. Se desinstala desde Configuración → Aplicaciones. |
| `…-linux.N-x64.AppImage` / `…-linux.N-arm64.AppImage` | Cualquier Linux de 64 bits | `chmod +x` y ejecútalo (desde un terminal, o con doble clic: abre el panel en el navegador). No instala nada. |
| `…-linux.N-x64.run` / `…-linux.N-arm64.run` | Cualquier Linux de 64 bits | `sh FreeLLMAPI-….run` instala en `~/.local/opt/freellmapi` con el comando `freellmapi` y un acceso en el menú (con `sudo`, en `/opt` para todos). Desinstalar: `~/.local/opt/freellmapi/uninstall.sh`. |

Las tres opciones guardan los datos en el mismo sitio que la versión portable, así que puedes pasar de una a otra sin perder nada.

**Windows y Linux portable:** cada Release incluye también una versión portable del mismo servidor, sin instalador y con Node.js incluido: `FreeLLMAPI-<versión>-windows.N-x64.zip`, `…-linux.N-x64.tar.gz` y `…-linux.N-arm64.tar.gz` (este último para Raspberry Pi 4/5 con sistema de 64 bits y servidores ARM). Cada archivo lleva el nombre de su plataforma, igual que los APK llevan `android.N`. Descomprime y ejecuta `FreeLLMAPI.cmd` (Windows) o `./freellmapi` (Linux); la API queda en `http://127.0.0.1:3001/v1` y el panel en `http://127.0.0.1:3001/`. Los datos y la clave de cifrado (`.env`) se guardan en `%LOCALAPPDATA%\FreeLLMAPI` o `~/.local/share/freellmapi`, fuera de la carpeta del programa, así que para actualizar basta con descomprimir la versión nueva. Ahí mismo puedes poner `PORT=` o `HOST=0.0.0.0` (abre la API a la red local). Detalles en [`desktop/LEEME.txt`](desktop/LEEME.txt). Si prefieres una app con icono en la barra de tareas e instalador, FreeLLMAPI publica la suya oficial en su [repositorio](https://github.com/tashfeenahmed/freellmapi/releases).

## Cómo funciona

| Pieza | Detalle |
| --- | --- |
| Servidor | FreeLLMAPI oficial (versión fijada en [`UPSTREAM_REF`](UPSTREAM_REF)), compilado en CI: `server/dist` + dashboard (`client/dist`) + dependencias de producción del servidor, empaquetado en `assets/server.zip`. |
| Node.js | Build de Node LTS para Android del repositorio de paquetes de [Termux](https://termux.dev), incluido en el APK como `libnode_exec.so` junto a sus librerías (`libtx_*.so`). Android solo permite ejecutar binarios desde el directorio de librerías nativas de la app, por eso el renombrado; al arrancar, la app enlaza los nombres originales y fija `LD_LIBRARY_PATH`. |
| Base de datos | `node:sqlite` integrado en Node (FreeLLMAPI ya lo usa automáticamente en Android), sin módulos nativos. |
| App | Servicio en primer plano que lanza `node server/dist/index.js`, lo reinicia si se cae, mantiene un wake lock y muestra el log. La clave `ENCRYPTION_KEY` se genera una vez por instalación y se guarda en el almacenamiento privado de la app. |

Ajustes en la app: puerto (3001 por defecto), **acceso desde la red local** (escucha en `0.0.0.0` en lugar de `127.0.0.1`; actívalo solo en redes de confianza) y **arranque al encender el móvil**.

Los datos (base de datos y claves cifradas) viven en el almacenamiento privado de la app y se borran al desinstalarla.

## Uso desde otras apps

```bash
curl http://127.0.0.1:3001/v1/chat/completions \
  -H "Authorization: Bearer <clave unificada del panel>" \
  -H "Content-Type: application/json" \
  -d '{"model":"auto","messages":[{"role":"user","content":"Hola"}]}'
```

El panel se abre en `http://127.0.0.1:3001/` desde el navegador del móvil (botón **Panel**). Desde el propio móvil no hace falta el código de configuración inicial; para configurarlo desde otro dispositivo, la app muestra ese código.

## Compilar

Todo se compila en GitHub Actions ([`.github/workflows/build.yml`](.github/workflows/build.yml)): cada push genera los APK como artefacto y los prueba en un emulador Android (instala, arranca, comprueba `/v1/models` y el panel). Las versiones de Windows y Linux se compilan cada una en su sistema (Windows x64, Linux x64 y Linux ARM64), porque los módulos nativos (`better-sqlite3`, `sharp`) y Node.js se toman de esa máquina, y pasan la misma prueba ([`scripts/smoke_test_desktop.sh`](scripts/smoke_test_desktop.sh)). Después se empaquetan como MSI (WiX 5), AppImage y `.run` (makeself) con [`scripts/build_installers.sh`](scripts/build_installers.sh), y cada instalador se instala, se arranca y se desinstala en el propio runner ([`scripts/smoke_test_installers.sh`](scripts/smoke_test_installers.sh)). Cada push a `main` con una versión nueva en [`VERSION`](VERSION) publica la Release `v<VERSION>` con los APK (también vale empujar un tag `v*`).

En local (Linux con Android SDK, Node 22 y Python 3.12):

```bash
scripts/build_server_bundle.sh                     # usa UPSTREAM_REF
for abi in arm64-v8a armeabi-v7a x86_64; do
  python3 scripts/fetch_termux_node.py --abi $abi \
    --jnilibs app/src/main/jniLibs --map-out app/src/main/assets/nodelibs/$abi.txt
done
./gradlew assembleRelease

# Versión portable para el sistema en el que lo ejecutas (Linux o Git Bash en Windows):
scripts/build_desktop_bundle.sh linux-x64          # o windows-x64, linux-arm64
# Instaladores a partir de esa versión portable (wix en Windows, makeself en Linux):
scripts/build_installers.sh linux-x64
```

Para actualizar FreeLLMAPI, cambia el tag en `UPSTREAM_REF`, sube `VERSION` (por ejemplo `0.16.60-android.1`) y fusiona en `main`.

### Firma

Las releases se firman con la clave guardada en los secrets del repositorio (`SIGNING_KEYSTORE_BASE64`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`), así cada versión se instala encima de la anterior. Sin esos secrets se usa una clave de depuración temporal.

## Limitaciones

- El redimensionado de imágenes de FreeLLMAPI (`sharp`) no está disponible en Android; las imágenes se envían tal cual.
- Algunos fabricantes cierran procesos en segundo plano de forma agresiva: desactiva la optimización de batería (botón **Batería**).

## Licencias

FreeLLMAPI es MIT (© Tashfeen Ahmed). Node.js y sus librerías se distribuyen con sus propias licencias (MIT, ICU, Apache-2.0/OpenSSL…), tal como las publica Termux.
