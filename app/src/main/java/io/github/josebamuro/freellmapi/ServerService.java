package io.github.josebamuro.freellmapi;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Foreground service that runs `node server/dist/index.js` and keeps it alive
 * while the user wants the API available.
 */
public class ServerService extends Service {
    static final String ACTION_START = "io.github.josebamuro.freellmapi.START";
    static final String ACTION_STOP = "io.github.josebamuro.freellmapi.STOP";
    private static final String TAG = "FreeLLMAPI";
    private static final String CHANNEL = "server";
    private static final int NOTIFICATION_ID = 1;
    private static final int MAX_RESTARTS = 5;

    private final Handler main = new Handler(Looper.getMainLooper());
    private Process process;
    private Thread worker;
    private volatile boolean stopping;
    private int restarts;
    private PowerManager.WakeLock wakeLock;

    static void start(Context ctx) {
        new Settings(ctx).setWantRunning(true);
        Intent i = new Intent(ctx, ServerService.class).setAction(ACTION_START);
        if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
        else ctx.startService(i);
    }

    static void stop(Context ctx) {
        new Settings(ctx).setWantRunning(false);
        ctx.startService(new Intent(ctx, ServerService.class).setAction(ACTION_STOP));
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : ACTION_START;
        goForeground();
        if (ACTION_STOP.equals(action)) {
            shutdown();
            return START_NOT_STICKY;
        }
        // A null intent means the system restarted us after killing the process.
        if (intent == null && !new Settings(this).wantRunning()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (worker == null || !worker.isAlive()) {
            restarts = 0;
            launch();
        }
        return START_STICKY;
    }

    private void launch() {
        stopping = false;
        acquireWakeLock();
        worker = new Thread(this::runServer, "node-server");
        worker.start();
    }

    private void runServer() {
        NodeRuntime rt = new NodeRuntime(this);
        Settings settings = new Settings(this);
        ServerState.clearLog();
        try {
            ServerState.set(ServerState.Status.PREPARING, "");
            rt.prepare(msg -> ServerState.set(ServerState.Status.PREPARING, msg));
            ServerState.set(ServerState.Status.STARTING, "");

            ProcessBuilder pb = new ProcessBuilder(rt.command())
                    .directory(rt.serverDir())
                    .redirectErrorStream(true);
            pb.environment().putAll(rt.environment(settings, settings.encryptionKey()));
            process = pb.start();
            updateNotification();

            File logFile = new File(getFilesDir(), "server.log");
            try (BufferedReader r = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8));
                 OutputStream logOut = new FileOutputStream(logFile)) {
                String line;
                long written = 0;
                while ((line = r.readLine()) != null) {
                    ServerState.appendLog(line);
                    Log.i(TAG, line);
                    if (written < 5_000_000) {
                        byte[] b = (line + "\n").getBytes(StandardCharsets.UTF_8);
                        logOut.write(b);
                        written += b.length;
                    }
                    if (ServerState.status() == ServerState.Status.RUNNING) updateNotification();
                }
            }
            int code = process.waitFor();
            process = null;
            if (stopping) {
                ServerState.set(ServerState.Status.STOPPED, "");
            } else {
                ServerState.set(ServerState.Status.ERROR, "exit " + code);
                scheduleRestart();
            }
        } catch (IOException | InterruptedException | RuntimeException e) {
            Log.e(TAG, "server failed", e);
            ServerState.appendLog("[android] " + e);
            ServerState.set(ServerState.Status.ERROR, String.valueOf(e.getMessage()));
        } finally {
            main.post(this::updateNotification);
            if (stopping || ServerState.status() == ServerState.Status.ERROR && restarts >= MAX_RESTARTS) {
                main.post(this::finish);
            }
        }
    }

    private void scheduleRestart() {
        if (restarts >= MAX_RESTARTS || !new Settings(this).wantRunning()) return;
        restarts++;
        long delay = 2000L * restarts;
        ServerState.appendLog("[android] server exited, restarting in " + delay / 1000 + "s (" + restarts + "/" + MAX_RESTARTS + ")");
        main.postDelayed(() -> {
            if (!stopping && new Settings(this).wantRunning()) launch();
        }, delay);
    }

    private void shutdown() {
        stopping = true;
        Process p = process;
        if (p == null) {
            ServerState.set(ServerState.Status.STOPPED, "");
            finish();
            return;
        }
        ServerState.set(ServerState.Status.STOPPING, "");
        updateNotification();
        p.destroy(); // SIGTERM: FreeLLMAPI flushes its database and exits.
        new Thread(() -> {
            try {
                if (Build.VERSION.SDK_INT >= 26 && !p.waitFor(8, TimeUnit.SECONDS)) p.destroyForcibly();
            } catch (InterruptedException ignored) {
            }
        }, "node-stop").start();
    }

    private void finish() {
        releaseWakeLock();
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        stopping = true;
        if (process != null) process.destroy();
        releaseWakeLock();
        super.onDestroy();
    }

    // ---- notification -----------------------------------------------------

    private void goForeground() {
        Notification n = buildNotification();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, n);
        }
    }

    private void updateNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null && !stopping) nm.notify(NOTIFICATION_ID, buildNotification());
    }

    private Notification buildNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26 && nm != null && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL,
                    getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW));
        }
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), piFlags);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, ServerService.class).setAction(ACTION_STOP), piFlags);
        PendingIntent dashboard = PendingIntent.getActivity(this, 2,
                new Intent(Intent.ACTION_VIEW, Uri.parse(MainActivity.dashboardUrl(this))), piFlags);

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        String text;
        switch (ServerState.status()) {
            case RUNNING:
                text = getString(R.string.notif_running, MainActivity.apiUrl(this));
                break;
            case ERROR:
                text = getString(R.string.status_error, ServerState.detail());
                break;
            default:
                text = getString(R.string.status_starting);
        }
        b.setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(text)
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, getString(R.string.open_dashboard), dashboard).build())
                .addAction(new Notification.Action.Builder(null, getString(R.string.stop), stop).build());
        return b.build();
    }

    // ---- wake lock --------------------------------------------------------

    private void acquireWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) return;
        PowerManager pm = getSystemService(PowerManager.class);
        if (pm == null) return;
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FreeLLMAPI::server");
        wakeLock.setReferenceCounted(false);
        wakeLock.acquire();
    }

    private void releaseWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        wakeLock = null;
    }
}
