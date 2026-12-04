FreeLLMAPI ejecutándose como API local en Android (sin Termux ni root), Windows y Linux.

**Android: qué APK descargar**
- `arm64-v8a`: casi todos los móviles actuales (recomendado).
- `armeabi-v7a`: móviles antiguos de 32 bits.
- `x86_64`: emuladores y Chromebooks.

**Uso**
1. Instala el APK (permite "instalar apps desconocidas" para tu navegador o gestor de archivos).
2. Abre FreeLLMAPI y pulsa **Iniciar**. El primer arranque descomprime el servidor (unos segundos).
3. Pulsa **Panel** para abrir el dashboard en el navegador, crea tu cuenta y añade las claves de los proveedores.
4. Usa `http://127.0.0.1:3001/v1` como base URL compatible con OpenAI desde cualquier app del móvil, con la clave unificada del panel (página Keys).

Recomendado: pulsa **Batería** y desactiva la optimización para que Android no detenga el servidor con la pantalla apagada.

**Windows y Linux con instalador**
- `FreeLLMAPI-…-windows.N-x64.msi`: instala y abre **Inicio → FreeLLMAPI**. Se desinstala desde Configuración → Aplicaciones.
- `FreeLLMAPI-…-linux.N-x64.AppImage` / `…-arm64.AppImage`: `chmod +x` y ejecútalo; no instala nada.
- `FreeLLMAPI-…-linux.N-x64.run` / `…-arm64.run`: `sh FreeLLMAPI-….run` instala el comando `freellmapi` y un acceso en el menú (con `sudo`, para todos los usuarios).

**Windows y Linux (portable, sin instalador)**
- `FreeLLMAPI-…-windows.N-x64.zip`: descomprime y abre `FreeLLMAPI.cmd`. Deja la ventana abierta mientras lo uses.
- `FreeLLMAPI-…-linux.N-x64.tar.gz` / `…-linux.N-arm64.tar.gz` (Raspberry Pi 64 bits): descomprime y ejecuta `./freellmapi`.
- Panel en `http://127.0.0.1:3001/` y API en `http://127.0.0.1:3001/v1`, igual que en Android.
- Tus datos quedan en `%LOCALAPPDATA%\FreeLLMAPI` (Windows) o `~/.local/share/freellmapi` (Linux): para actualizar, descomprime la versión nueva.
- Windows puede avisar con SmartScreen porque no está firmado: "Más información" → "Ejecutar de todas formas".

Comprueba la descarga con `SHA256SUMS.txt`.
