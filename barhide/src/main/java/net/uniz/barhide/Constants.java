package net.uniz.barhide;

/**
 * Broadcast-контракт com.android.systemui (com.chinatsp.custom.car.PageChangeHandler),
 * подтверждён чтением декомпилированного кода 2026-12-24/25 (репозиторий uniz-system-apks):
 *
 *  - HIDE: системный код сверяет extra "packageName" с реальным текущим передним приложением
 *    (с окном ~500мс на то, чтобы реальный передний план успел смениться на него). Поэтому HIDE
 *    всегда шлём с ИМЕНЕМ ТОГО ПАКЕТА, который на самом деле сейчас на экране.
 *  - SHOW: сверяется с последним успешно спрятанным пакетом (или текущим), живой проверки
 *    переднего плана не требует — можно слать в любой момент тем же именем, что и в последнем HIDE.
 */
final class Constants {

    static final String ACTION_HIDE_STATUS_BAR = "com.chinatsp.sytemui.ACTION_HIDE_STATUS_BAR";
    static final String ACTION_SHOW_STATUS_BAR = "com.chinatsp.sytemui.ACTION_SHOW_STATUS_BAR";
    static final String EXTRA_PACKAGE_NAME = "packageName";

    /** Таймер автоскрытия после тапа по невидимой плашке. */
    static final long AUTO_HIDE_DELAY_MS = 5000L;

    /**
     * Как часто опрашивать UsageStatsManager на смену переднего приложения, когда событийный
     * режим (TaskStackWatcher, hidden API) НЕ смог зарегистрироваться — то есть это и есть
     * основной механизм на обычном приложении без системных прав. Раньше было 700мс; магнитола
     * от бортовой сети, а не от батарейки, поэтому частый опрос не критичен — сократили окно
     * мигания реального бара при переключении приложений в несколько раз (2026-12-25).
     */
    static final long FOREGROUND_POLL_INTERVAL_MS = 150L;

    /**
     * 2026-12-26: heartbeat (запись на диск в SharedPreferences) не обязан идти с той же частотой,
     * что и сам опрос — порог устаревания у вотчдога 90 секунд, писать чаще 150мс (как было по
     * недосмотру после переноса опроса в фоновый поток) — просто лишняя нагрузка на диск.
     */
    static final long HEARTBEAT_WRITE_INTERVAL_MS = 5_000L;

    // FOREGROUND_POLL_FALLBACK_INTERVAL_MS убран 2026-12-26: опрос больше никогда не замедляется
    // в расчёте на событийный режим TaskStackWatcher — см. комментарий у foregroundPollRunnable
    // в ForegroundWatcherService (есть сомнение, что колбэки через голый java.lang.reflect.Proxy
    // вообще доходят через Binder IPC — живой тест мигания не показал никакого эффекта).

    /** Как часто watchdog проверяет, жив ли ForegroundWatcherService. */
    static final long WATCHDOG_INTERVAL_MS = 60_000L;

    /** Если сервис не отчитывался дольше этого — считаем его мёртвым и перезапускаем. */
    static final long WATCHDOG_STALE_THRESHOLD_MS = 90_000L;

    /** Пауза между повторными попытками добавить оверлей, если SYSTEM_ALERT_WINDOW ещё не выдан. */
    static final long OVERLAY_RETRY_DELAY_MS = 3000L;

    /**
     * 2026-12-26: heartbeat (см. ниже) доказывает только то, что жив цикл опроса переднего
     * приложения — он никак не связан с тем, удалось ли реально добавить оверлей в WindowManager.
     * Живой случай: бар прятался весь день (значит сервис был жив и HIDE уходил), но клон часов и
     * невидимая зона не появились ни разу — watchdog это не видел и не перезапускал сервис,
     * потому что heartbeat был свежий. Если сервис жив дольше этого времени после своего
     * собственного старта, а оверлей так и не добавлен — считаем это зависанием именно оверлея
     * и перезапускаем сервис целиком (stopService+startService — новый процесс, новая попытка
     * addView() с нуля), а не просто ждём.
     */
    static final long WATCHDOG_OVERLAY_GRACE_MS = 30_000L;

    static final String PREFS_NAME = "barhide_state";
    static final String PREF_LAST_HEARTBEAT = "last_heartbeat";
    static final String PREF_SERVICE_STARTED_AT = "service_started_at";
    static final String PREF_OVERLAY_ADDED_AT = "overlay_added_at";

    // Расчётные координаты часов внутри окна статус-бара (status_bar_top_right.xml + окно
    // #905, x 677-1920 y 0-80): x 957-1084, y 12-68. Невидимая зона берётся чуть крупнее
    // с запасом на неточность расчёта (не проверено вживую на 2026-12-25).
    static final int ZONE_X = 940;
    static final int ZONE_Y = 0;
    static final int ZONE_WIDTH = 160;
    static final int ZONE_HEIGHT = 80;

    // Положение самих часов внутри невидимой зоны (относительно её левого верхнего угла).
    static final int CLOCK_OFFSET_X = 957 - ZONE_X;
    static final int CLOCK_OFFSET_Y = 12;
    static final int CLOCK_WIDTH = 127;
    static final int CLOCK_HEIGHT = 56;

    private Constants() {
    }
}
