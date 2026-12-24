package net.uniz.barhide;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** Автозапуск после каждой перезагрузки магнитолы — без ручного открытия приложения. */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        WatchdogReceiver.scheduleRepeating(context);
        startService(context);
    }

    static void startService(Context context) {
        Intent serviceIntent = new Intent(context, ForegroundWatcherService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(serviceIntent);
        } else {
            context.startService(serviceIntent);
        }
    }
}
