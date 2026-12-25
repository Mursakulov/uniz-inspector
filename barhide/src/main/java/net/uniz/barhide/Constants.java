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
     * Если TaskStackWatcher подключился успешно — он сам мгновенно триггерит проверку при любой
     * смене переднего приложения, и обычный опрос с этим интервалом становится просто резервной
     * подстраховкой на случай, если событие вдруг не придёт (а не основным механизмом).
     */
    static final long FOREGROUND_POLL_FALLBACK_INTERVAL_MS = 2000L;

    /** Как часто watchdog проверяет, жив ли ForegroundWatcherService. */
    static final long WATCHDOG_INTERVAL_MS = 60_000L;

    /** Если сервис не отчитывался дольше этого — считаем его мёртвым и перезапускаем. */
    static final long WATCHDOG_STALE_THRESHOLD_MS = 90_000L;

    /** Пауза между повторными попытками добавить оверлей, если SYSTEM_ALERT_WINDOW ещё не выдан. */
    static final long OVERLAY_RETRY_DELAY_MS = 3000L;

    static final String PREFS_NAME = "barhide_state";
    static final String PREF_LAST_HEARTBEAT = "last_heartbeat";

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
