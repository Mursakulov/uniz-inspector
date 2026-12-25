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
 *
 * 2026-12-26: heartbeat — это только про цикл опроса переднего приложения, он НЕ доказывает,
 * что оверлей (клон часов + невидимая зона) реально добавлен в WindowManager. Живой случай:
 * весь день бар корректно прятался (сервис жив, heartbeat свежий), а оверлей так и не появился —
 * этот вотчдог тогда ничего не замечал и не перезапускал сервис. Теперь дополнительно сверяем
 * PREF_OVERLAY_ADDED_AT с PREF_SERVICE_STARTED_AT текущего поколения сервиса: если сервис жив
 * дольше WATCHDOG_OVERLAY_GRACE_MS, а оверлей за это время (после своего же старта) так и не
 * добавился — это зависший оверлей, а не мёртвый сервис, и перезапускаем его принудительно
 * (stop+start, а не просто startService — иначе система просто дошлёт onStartCommand в тот же
 * зависший процесс, не вызывая onCreate()/addOverlayView() заново).
 *
 * 2026-12-26: `AlarmManager.setRepeating()` с RTC_WAKEUP — НЕТОЧНЫЙ таймер. Начиная с Android 6
 * (Doze) система сама батчит и откладывает именно такие повторяющиеся неточные будильники при
 * долгом простое экрана/системы — то есть ровно в сценарии "машина простояла несколько часов",
 * когда вотчдог нужен больше всего, он мог срабатывать значительно реже, чем раз в минуту, или
 * не срабатывать вовсе. Переходим на самоперезаводящуюся цепочку `setExactAndAllowWhileIdle()` —
 * это единственный штатный способ для обычного (не ровно system) приложения получать будильники
 * даже в глубоком простое; каждое срабатывание само взводит следующее.
 */
public class WatchdogReceiver extends BroadcastReceiver {

    private static final String TAG = "BarHideWatchdog";
    private static final String ACTION_CHECK = "net.uniz.barhide.ACTION_WATCHDOG_CHECK";

    @Override
    public void onReceive(Context context, Intent intent) {
        SharedPreferences prefs = context.getSharedPreferences(Constants.PREFS_NAME, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();

        long lastHeartbeat = prefs.getLong(Constants.PREF_LAST_HEARTBEAT, 0L);
        boolean heartbeatStale = lastHeartbeat == 0L
                || (now - lastHeartbeat) > Constants.WATCHDOG_STALE_THRESHOLD_MS;
        if (heartbeatStale) {
            DiagLog.log(context, TAG, "heartbeat устарел или отсутствует — перезапуск сервиса");
            BootReceiver.startService(context);
        } else {
            long serviceStartedAt = prefs.getLong(Constants.PREF_SERVICE_STARTED_AT, 0L);
            long overlayAddedAt = prefs.getLong(Constants.PREF_OVERLAY_ADDED_AT, 0L);
            boolean overlayStuck = serviceStartedAt > 0L
                    && (now - serviceStartedAt) > Constants.WATCHDOG_OVERLAY_GRACE_MS
                    && overlayAddedAt < serviceStartedAt;
            if (overlayStuck) {
                DiagLog.log(context, TAG, "сервис жив, но оверлей не добавлен дольше "
                        + Constants.WATCHDOG_OVERLAY_GRACE_MS + "мс после своего старта — "
                        + "принудительный перезапуск сервиса");
                context.stopService(new Intent(context, ForegroundWatcherService.class));
                BootReceiver.startService(context);
            } else {
                DiagLog.log(context, TAG, "проверка: сервис жив, оверлей на месте");
            }
        }

        // Самоперезавод: что бы ни случилось выше, следующая проверка всё равно должна быть
        // назначена — иначе цепочка просто оборвётся после первого же срабатывания.
        scheduleRepeating(context);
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent);
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            am.setExact(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent);
        } else {
            am.set(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent);
        }
    }
}
