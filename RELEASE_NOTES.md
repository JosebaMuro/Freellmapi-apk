FreeLLMAPI ejecutándose como API local en Android, sin Termux ni root.

**Qué APK descargar**
- `arm64-v8a`: casi todos los móviles actuales (recomendado).
- `armeabi-v7a`: móviles antiguos de 32 bits.
- `x86_64`: emuladores y Chromebooks.

**Uso**
1. Instala el APK (permite "instalar apps desconocidas" para tu navegador o gestor de archivos).
2. Abre FreeLLMAPI y pulsa **Iniciar**. El primer arranque descomprime el servidor (unos segundos).
3. Pulsa **Panel** para abrir el dashboard en el navegador, crea tu cuenta y añade las claves de los proveedores.
4. Usa `http://127.0.0.1:3001/v1` como base URL compatible con OpenAI desde cualquier app del móvil, con la clave unificada del panel (página Keys).

Recomendado: pulsa **Batería** y desactiva la optimización para que Android no detenga el servidor con la pantalla apagada.

Comprueba la descarga con `SHA256SUMS.txt`.
