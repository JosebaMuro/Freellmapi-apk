package io.github.josebamuro.freellmapi;

import android.content.Context;
import android.content.res.AssetManager;
import android.os.Build;
import android.system.ErrnoException;
import android.system.Os;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Prepares the embedded Node.js runtime and the FreeLLMAPI server files.
 *
 * <p>The node executable ships as {@code libnode_exec.so} in the APK's native
 * library directory (the only place Android lets an app execute files from),
 * and its shared libraries as {@code libtx_*.so}. They keep their original
 * sonames through symlinks in {@code files/nodelibs}, which is what
 * LD_LIBRARY_PATH points at. The server itself is unpacked from
 * {@code assets/server.zip} on first run and after every app update.</p>
 */
final class NodeRuntime {
    static final String NODE_EXEC = "libnode_exec.so";

    interface Progress {
        void onProgress(String message);
    }

    private final Context ctx;

    NodeRuntime(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    File nativeDir() {
        return new File(ctx.getApplicationInfo().nativeLibraryDir);
    }

    File nodeBinary() {
        return new File(nativeDir(), NODE_EXEC);
    }

    File serverDir() {
        return new File(ctx.getFilesDir(), "server");
    }

    File libLinkDir() {
        return new File(ctx.getFilesDir(), "nodelibs");
    }

    File dataDir() {
        return new File(ctx.getFilesDir(), "data");
    }

    File homeDir() {
        return new File(ctx.getFilesDir(), "home");
    }

    File tmpDir() {
        return new File(ctx.getCacheDir(), "tmp");
    }

    File caFile() {
        return new File(ctx.getFilesDir(), "cacert.pem");
    }

    /** Version line of the bundled server ("0.16.55"), from assets/server.version. */
    String bundledServerVersion() {
        try {
            return readAsset("server.version").split("\n")[0].trim();
        } catch (IOException e) {
            return "?";
        }
    }

    /** Make sure everything is unpacked and linked. Safe to call on every start. */
    void prepare(Progress progress) throws IOException {
        if (!nodeBinary().exists()) {
            throw new IOException("Node runtime missing from the APK for ABI "
                    + Build.SUPPORTED_ABIS[0] + " (" + nodeBinary() + ")");
        }
        linkLibraries();
        mkdirs(dataDir());
        mkdirs(homeDir());
        mkdirs(tmpDir());

        String stamp = readAsset("server.version").trim() + "\n" + appVersionCode();
        File marker = new File(serverDir(), ".installed");
        if (marker.exists() && stamp.equals(readFile(marker))) {
            return;
        }
        progress.onProgress("unpack");
        deleteRecursively(serverDir());
        mkdirs(serverDir());
        unzipAsset("server.zip", serverDir(), progress);
        copyAsset("cacert.pem", caFile());
        writeFile(marker, stamp);
    }

    private long appVersionCode() {
        try {
            return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    /** Symlink each original soname to the renamed copy in the native lib dir. */
    private void linkLibraries() throws IOException {
        Map<String, String> map = null;
        for (String abi : Build.SUPPORTED_ABIS) {
            Map<String, String> candidate = readLibMap(abi);
            if (candidate != null && allPresent(candidate)) {
                map = candidate;
                break;
            }
        }
        if (map == null) {
            throw new IOException("No matching native library set for " + String.join(",", Build.SUPPORTED_ABIS));
        }
        File dir = libLinkDir();
        deleteRecursively(dir);
        mkdirs(dir);
        for (Map.Entry<String, String> e : map.entrySet()) {
            File target = new File(nativeDir(), e.getValue());
            try {
                Os.symlink(target.getAbsolutePath(), new File(dir, e.getKey()).getAbsolutePath());
            } catch (ErrnoException ex) {
                throw new IOException("symlink " + e.getKey() + ": " + ex.getMessage(), ex);
            }
        }
    }

    private boolean allPresent(Map<String, String> map) {
        for (String target : map.values()) {
            if (!new File(nativeDir(), target).exists()) return false;
        }
        return true;
    }

    private Map<String, String> readLibMap(String abi) {
        String text;
        try {
            text = readAsset("nodelibs/" + abi + ".txt");
        } catch (IOException e) {
            return null;
        }
        Map<String, String> map = new LinkedHashMap<>();
        for (String line : text.split("\n")) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] parts = line.split("\\s+");
            if (parts.length == 2) map.put(parts[0], parts[1]);
        }
        return map;
    }

    /** Environment for the node process. */
    Map<String, String> environment(Settings settings, String encryptionKey) {
        Map<String, String> env = new LinkedHashMap<>();
        env.put("LD_LIBRARY_PATH", libLinkDir().getAbsolutePath());
        env.put("HOME", homeDir().getAbsolutePath());
        env.put("TMPDIR", tmpDir().getAbsolutePath());
        env.put("SSL_CERT_FILE", caFile().getAbsolutePath());
        env.put("NODE_ENV", "production");
        env.put("NODE_OPTIONS", "--no-warnings=ExperimentalWarning");
        env.put("PORT", String.valueOf(settings.port()));
        env.put("HOST", settings.lanAccess() ? "0.0.0.0" : "127.0.0.1");
        env.put("FREEAPI_DB_PATH", new File(dataDir(), "freeapi.db").getAbsolutePath());
        env.put("FREEAPI_ENV_PATH", new File(dataDir(), ".env").getAbsolutePath());
        env.put("ENCRYPTION_KEY", encryptionKey);
        env.put("FREELLMAPI_INSTALL_METHOD", "android-apk");
        // files/data is app-private; let the server tighten its permissions.
        env.put("FREEAPI_DB_DIR_HARDENING", "1");
        env.put("FREEAPI_VERSION", bundledServerVersion());
        return env;
    }

    String[] command() {
        return new String[]{
                nodeBinary().getAbsolutePath(),
                new File(serverDir(), "server/dist/index.js").getAbsolutePath(),
        };
    }

    // ---- small IO helpers -------------------------------------------------

    private void unzipAsset(String asset, File dest, Progress progress) throws IOException {
        String destPath = dest.getCanonicalPath() + File.separator;
        byte[] buf = new byte[64 * 1024];
        int count = 0;
        try (ZipInputStream zin = new ZipInputStream(ctx.getAssets().open(asset, AssetManager.ACCESS_STREAMING))) {
            ZipEntry entry;
            while ((entry = zin.getNextEntry()) != null) {
                File out = new File(dest, entry.getName());
                if (!out.getCanonicalPath().startsWith(destPath)) {
                    throw new IOException("Bad zip entry " + entry.getName());
                }
                if (entry.isDirectory()) {
                    mkdirs(out);
                    continue;
                }
                mkdirs(out.getParentFile());
                try (OutputStream os = new FileOutputStream(out)) {
                    int n;
                    while ((n = zin.read(buf)) > 0) os.write(buf, 0, n);
                }
                if (++count % 250 == 0) progress.onProgress("unpack:" + count);
            }
        }
    }

    private void copyAsset(String asset, File out) throws IOException {
        try (InputStream in = ctx.getAssets().open(asset); OutputStream os = new FileOutputStream(out)) {
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
        }
    }

    private String readAsset(String name) throws IOException {
        try (InputStream in = ctx.getAssets().open(name)) {
            return readStream(in);
        }
    }

    static String readFile(File f) throws IOException {
        try (InputStream in = new java.io.FileInputStream(f)) {
            return readStream(in);
        }
    }

    static void writeFile(File f, String text) throws IOException {
        try (OutputStream os = new FileOutputStream(f)) {
            os.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String readStream(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
        }
        return sb.toString().trim();
    }

    private static void mkdirs(File dir) throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("mkdir " + dir);
    }

    static void deleteRecursively(File f) {
        if (f == null || !f.exists() && !isSymlink(f)) return;
        if (f.isDirectory() && !isSymlink(f)) {
            File[] children = f.listFiles();
            if (children != null) for (File c : children) deleteRecursively(c);
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    private static boolean isSymlink(File f) {
        try {
            return android.system.Os.lstat(f.getAbsolutePath()) != null
                    && android.system.OsConstants.S_ISLNK(android.system.Os.lstat(f.getAbsolutePath()).st_mode);
        } catch (ErrnoException e) {
            return false;
        }
    }
}
