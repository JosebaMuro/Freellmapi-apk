package io.github.josebamuro.freellmapi;

import android.content.Context;
import android.content.SharedPreferences;

import java.security.SecureRandom;

/** User preferences plus the server's persistent encryption key. */
final class Settings {
    static final int DEFAULT_PORT = 3001;

    private final SharedPreferences prefs;

    Settings(Context ctx) {
        prefs = ctx.getApplicationContext().getSharedPreferences("freellmapi", Context.MODE_PRIVATE);
    }

    int port() {
        return prefs.getInt("port", DEFAULT_PORT);
    }

    void setPort(int port) {
        prefs.edit().putInt("port", port).apply();
    }

    /** Listen on all interfaces (other devices on the Wi-Fi) instead of loopback only. */
    boolean lanAccess() {
        return prefs.getBoolean("lan", false);
    }

    void setLanAccess(boolean on) {
        prefs.edit().putBoolean("lan", on).apply();
    }

    boolean startOnBoot() {
        return prefs.getBoolean("boot", false);
    }

    void setStartOnBoot(boolean on) {
        prefs.edit().putBoolean("boot", on).apply();
    }

    /** Whether the user wants the server running (restored after a reboot or crash). */
    boolean wantRunning() {
        return prefs.getBoolean("want_running", false);
    }

    void setWantRunning(boolean on) {
        prefs.edit().putBoolean("want_running", on).apply();
    }

    /**
     * FreeLLMAPI encrypts stored provider keys and refuses to start in production
     * without ENCRYPTION_KEY. Generated once per install and kept in app-private
     * storage, so it survives restarts and updates (but not an uninstall).
     */
    synchronized String encryptionKey() {
        String key = prefs.getString("encryption_key", null);
        if (key == null || key.length() != 64) {
            byte[] bytes = new byte[32];
            new SecureRandom().nextBytes(bytes);
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) sb.append(String.format("%02x", b));
            key = sb.toString();
            prefs.edit().putString("encryption_key", key).commit();
        }
        return key;
    }
}
