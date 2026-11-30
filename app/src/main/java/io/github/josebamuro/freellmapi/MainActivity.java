package io.github.josebamuro.freellmapi;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings.Secure;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;

public class MainActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Settings settings;
    private TextView statusView, urlView, setupView, lanView, logView, versionView;
    private Button toggleButton;
    private ScrollView logScroll;
    private EditText portEdit;
    private Switch lanSwitch, bootSwitch;
    private long shownVersion = -1;

    static String apiUrl(Context ctx) {
        return "http://127.0.0.1:" + new Settings(ctx).port() + "/v1";
    }

    static String dashboardUrl(Context ctx) {
        return "http://127.0.0.1:" + new Settings(ctx).port() + "/";
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        settings = new Settings(this);

        statusView = findViewById(R.id.status);
        urlView = findViewById(R.id.api_url);
        setupView = findViewById(R.id.setup_code);
        lanView = findViewById(R.id.lan_url);
        logView = findViewById(R.id.log);
        logScroll = findViewById(R.id.log_scroll);
        versionView = findViewById(R.id.version);
        toggleButton = findViewById(R.id.toggle);
        portEdit = findViewById(R.id.port);
        lanSwitch = findViewById(R.id.lan_switch);
        bootSwitch = findViewById(R.id.boot_switch);

        versionView.setText(getString(R.string.version_line,
                new NodeRuntime(this).bundledServerVersion(), BuildConfig.VERSION_NAME));

        toggleButton.setOnClickListener(v -> {
            ServerState.Status s = ServerState.status();
            if (s == ServerState.Status.STOPPED || s == ServerState.Status.ERROR) {
                applyPort();
                ServerService.start(this);
            } else {
                ServerService.stop(this);
            }
        });
        findViewById(R.id.open_dashboard).setOnClickListener(v ->
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(dashboardUrl(this)))));
        findViewById(R.id.copy_url).setOnClickListener(v -> copy(apiUrl(this)));
        findViewById(R.id.battery).setOnClickListener(v -> requestBatteryExemption());

        portEdit.setText(String.valueOf(settings.port()));
        portEdit.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) { applyPort(); refresh(true); }
        });
        lanSwitch.setChecked(settings.lanAccess());
        lanSwitch.setOnCheckedChangeListener((CompoundButton b, boolean on) -> {
            settings.setLanAccess(on);
            refresh(true);
            if (ServerState.status() == ServerState.Status.RUNNING) {
                Toast.makeText(this, R.string.restart_needed, Toast.LENGTH_LONG).show();
            }
        });
        bootSwitch.setChecked(settings.startOnBoot());
        bootSwitch.setOnCheckedChangeListener((b, on) -> settings.setStartOnBoot(on));

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        // `adb shell am start -n .../.MainActivity --ez autostart true` (used by CI).
        if (getIntent().getBooleanExtra("autostart", false)
                && ServerState.status() == ServerState.Status.STOPPED) {
            ServerService.start(this);
        }
    }

    private void applyPort() {
        try {
            int p = Integer.parseInt(portEdit.getText().toString().trim());
            if (p >= 1024 && p <= 65535) settings.setPort(p);
        } catch (NumberFormatException ignored) {
        }
    }

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            refresh(false);
            handler.postDelayed(this, 700);
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(ticker);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(ticker);
        super.onPause();
    }

    private void refresh(boolean force) {
        long v = ServerState.version();
        if (!force && v == shownVersion) return;
        shownVersion = v;

        ServerState.Status s = ServerState.status();
        String detail = ServerState.detail();
        switch (s) {
            case RUNNING:
                statusView.setText(R.string.status_running);
                break;
            case PREPARING:
                statusView.setText(getString(R.string.status_preparing,
                        detail.startsWith("unpack:") ? detail.substring(7) : ""));
                break;
            case STARTING:
                statusView.setText(R.string.status_starting);
                break;
            case STOPPING:
                statusView.setText(R.string.status_stopping);
                break;
            case ERROR:
                statusView.setText(getString(R.string.status_error, detail));
                break;
            default:
                statusView.setText(R.string.status_stopped);
        }
        boolean idle = s == ServerState.Status.STOPPED || s == ServerState.Status.ERROR;
        toggleButton.setText(idle ? R.string.start : R.string.stop);
        portEdit.setEnabled(idle);

        urlView.setText(apiUrl(this));
        String code = ServerState.setupCode();
        setupView.setVisibility(code == null ? View.GONE : View.VISIBLE);
        if (code != null) setupView.setText(getString(R.string.setup_code, code));

        String ip = settings.lanAccess() ? wifiAddress() : null;
        lanView.setVisibility(ip == null ? View.GONE : View.VISIBLE);
        if (ip != null) lanView.setText(getString(R.string.lan_url, "http://" + ip + ":" + settings.port() + "/v1"));

        String text = ServerState.logText();
        if (!text.contentEquals(logView.getText())) {
            logView.setText(text);
            logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
        }
    }

    private void copy(String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("FreeLLMAPI", text));
        Toast.makeText(this, getString(R.string.copied, text), Toast.LENGTH_SHORT).show();
    }

    private void requestBatteryExemption() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null && pm.isIgnoringBatteryOptimizations(getPackageName())) {
            Toast.makeText(this, R.string.battery_ok, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            startActivity(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }
    }

    private static String wifiAddress() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) return a.getHostAddress();
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }
}
