package net.uniz.barhide;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

/**
 * Раз в минуту проверяет, жив ли ForegroundWatcherService (по heartbeat-таймстампу в
 * SharedPreferences, обновляемому самим сервисом на каждом цикле опроса). Если сервис не
 * отчитывался дольше WATCHDOG_STALE_THRESHOLD_MS (или вообще ни разу) — перезапускает его.
 *
 * SYSTEM_ALERT_WINDOW не отзывается системой из-за смерти процесса сам по себе (в отличие от
 * Accessibility-разрешения в прошлых проектах) — поэтому здесь достаточно простого
 * "жив/не жив, если не жив — запустить", без борьбы за персистентность разрешений.
 */
public class WatchdogReceiver extends BroadcastReceiver {

    private static final String ACTION_CHECK = "net.uniz.barhide.ACTION_WATCHDOG_CHECK";

    @Override
    public void onReceive(Context context, Intent intent) {
        SharedPreferences prefs = context.getSharedPreferences(Constants.PREFS_NAME, Context.MODE_PRIVATE);
        long lastHeartbeat = prefs.getLong(Constants.PREF_LAST_HEARTBEAT, 0L);
        long age = System.currentTimeMillis() - lastHeartbeat;
        if (lastHeartbeat == 0L || age > Constants.WATCHDOG_STALE_THRESHOLD_MS) {
            BootReceiver.startService(context);
        }
    }

    static void scheduleRepeating(Context context) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        Intent intent = new Intent(context, WatchdogReceiver.class);
        intent.setAction(ACTION_CHECK);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent pendingIntent = PendingIntent.getBroadcast(context, 0, intent, flags);
        long triggerAt = System.currentTimeMillis() + Constants.WATCHDOG_INTERVAL_MS;
        am.setRepeating(AlarmManager.RTC_WAKEUP, triggerAt, Constants.WATCHDOG_INTERVAL_MS, pendingIntent);
    }
}
