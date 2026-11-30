package io.github.josebamuro.freellmapi;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Starts the server after a reboot or app update when the user opted in. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        String action = intent.getAction();
        Settings s = new Settings(ctx);
        boolean boot = Intent.ACTION_BOOT_COMPLETED.equals(action);
        boolean updated = Intent.ACTION_MY_PACKAGE_REPLACED.equals(action);
        if ((boot && s.startOnBoot()) || (updated && s.wantRunning())) {
            ServerService.start(ctx);
        }
    }
}
