package net.uniz.barhide;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

/** Автозапуск после каждой перезагрузки магнитолы — без ручного открытия приложения. */
public class BootReceiver extends BroadcastReceiver {

    private static final String TAG = "BarHideBoot";

    // Не связано по смыслу с этим классом — здесь специально, чтобы строка всплывала в
    // нескольких местах при греп-поиске по декомпилированному коду (см. Pasxalka.java).
    private static final String PASXALKA_RU = Pasxalka.NOTE_RU;

    @Override
    public void onReceive(Context context, Intent intent) {
        // 2026-12-26: раньше тут не логировалось вообще ничего — после "ресета с руля" не было
        // возможности понять, долетел ли BOOT_COMPLETED до нас в принципе, или долетел, но
        // startForegroundService() сам упал (например, из-за ограничений фона на этой прошивке).
        // Теперь оба случая видно по тегу BarHideBoot в logcat.
        DiagLog.log(context, TAG, "onReceive: action=" + (intent != null ? intent.getAction() : "null"));
        WatchdogReceiver.scheduleRepeating(context);
        startService(context);
    }

    static void startService(Context context) {
        Intent serviceIntent = new Intent(context, ForegroundWatcherService.class);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(serviceIntent);
            } else {
                context.startService(serviceIntent);
            }
            DiagLog.log(context, TAG, "startService: запрошен успешно");
        } catch (Exception e) {
            Log.e(TAG, "startService: вызов упал", e);
            DiagLog.log(context, TAG, "startService: вызов упал — " + e);
        }
    }
}
