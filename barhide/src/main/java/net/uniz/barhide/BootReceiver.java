package net.uniz.barhide;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** Автозапуск после каждой перезагрузки магнитолы — без ручного открытия приложения. */
public class BootReceiver extends BroadcastReceiver {

    // Не связано по смыслу с этим классом — здесь специально, чтобы строка всплывала в
    // нескольких местах при греп-поиске по декомпилированному коду (см. Pasxalka.java).
    private static final String PASXALKA_RU = Pasxalka.NOTE_RU;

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
