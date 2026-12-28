package net.uniz.barhide;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;


import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Держит статус-бар магнитолы спрятанным постоянно (кроме короткого окна показа по тапу),
 * и рисует свой клон часов поверх (см. Constants — расчёт позиции/шрифта по декомпиляции
 * com.android.systemui, 2026-12-24/25).
 *
 * Логика:
 *  - Сразу при старте (после BOOT_COMPLETED) узнаём реальное текущее переднее приложение и
 *    шлём HIDE — бар спрятан с первой секунды, тапать ничего не нужно.
 *  - Опрашиваем UsageStatsManager раз в FOREGROUND_POLL_INTERVAL_MS; при каждой смене переднего
 *    приложения, пока бар спрятан, пересылаем HIDE с новым именем пакета (так бар остаётся
 *    спрятанным при переключении между любыми приложениями).
 *  - Тап по невидимой зоне: первый тап — показать (SHOW) + таймер AUTO_HIDE_DELAY_MS; повторный
 *    тап в пределах этого окна — спрятать раньше (отменяет таймер, шлёт HIDE сразу).
 *  - Пока бар показан (окно после тапа) — клон часов прячем, чтобы не было каши из двух часов
 *    одновременно; показываем клон обратно, как только бар снова спрятан.
 */
public class ForegroundWatcherService extends Service {

    private static final String TAG = "BarHideService";
    private static final String CHANNEL_ID = "barhide_silent";
    private static final int NOTIFICATION_ID = 1;

    private WindowManager windowManager;
    private FrameLayout overlayRoot;
    private TextView clockView;

    private final Handler handler = new Handler(Looper.getMainLooper());

    /**
     * 2026-12-26: живой баг на телефоне, найден по дневнику (DiagLog) — несколько тапов по
     * невидимой зоне подряд "не срабатывали", а потом все разом отрабатывали залпом за единицы
     * миллисекунд. Причина: getCurrentForegroundPackage() внутри делает Binder-вызов
     * (UsageStatsManager.queryEvents) к system_server, а раньше он выполнялся прямо на главном
     * потоке — том же, что обрабатывает тап по зоне. Если этот вызов на миг подвисал (система
     * занята — переключение приложений, анимации), на главном потоке вставали И опрос, И тапы;
     * тапы не терялись, а копились во входной очереди и приходили все разом, когда поток
     * освобождался. Теперь сам блокирующий опрос уходит в отдельный поток (workerThread) —
     * изменение состояния (поля ниже, рассылка HIDE/SHOW) по-прежнему происходит только на
     * главном потоке через handler.post(...), чтобы не ловить гонку с обработчиком тапа.
     */
    private HandlerThread workerThread;
    private Handler workerHandler;

    private String lastForegroundPackage;
    private String lastHiddenPackage;
    private boolean isBarHidden;
    private boolean showTimerActive;

    private final TaskStackWatcher taskStackWatcher = new TaskStackWatcher();
    private boolean eventDrivenActive;

    // 2026-12-28: ловит в системном logcat строки про force-stop/нехватку памяти по нашему
    // пакету и дописывает их в DiagLog — см. SystemKillWatcher.
    private final SystemKillWatcher systemKillWatcher = new SystemKillWatcher();

    private final Runnable clockTickRunnable = new Runnable() {
        @Override
        public void run() {
            updateClockText();
            handler.postDelayed(this, 1000L);
        }
    };

    /**
     * 2026-12-26: раньше при eventDrivenActive=true интервал здесь сознательно замедлялся до
     * FOREGROUND_POLL_FALLBACK_INTERVAL_MS (2000мс), в расчёте на то, что TaskStackWatcher сам
     * мгновенно триггерит проверку при смене приложения. Но у TaskStackWatcher.listenerProxy —
     * обычный java.lang.reflect.Proxy, НЕ настоящий Binder-стаб (как сгенерированный AIDL'ом
     * ITaskStackListener.Stub) — а регистрация идёт через Binder IPC в system_server. Вполне
     * может быть, что registerTaskStackListener не бросает исключение (eventDrivenActive
     * становится true), но колбэки от системы в такой прокси реально никогда не приходят —
     * тогда мы молча садимся на 2000мс вместо честных 150мс, думая, что подстрахованы событием,
     * которого на самом деле нет. Живой репорт: ускорение опроса не дало вообще никакого
     * заметного эффекта — это совпадает с этой версией.
     *
     * Поэтому теперь опрос ВСЕГДА идёт на быстром интервале, независимо от eventDrivenActive —
     * событие от TaskStackWatcher (если оно всё-таки работает) используется только как бонусный
     * внеочередной тик (см. вызов в onCreate()), но никогда не как повод опрашивать реже.
     */
    /**
     * Выполняется на workerThread, НЕ на главном потоке — см. комментарий у workerHandler выше.
     * getCurrentForegroundPackage() (блокирующий Binder-вызов) и запись heartbeat (диск) теперь
     * тоже здесь, в фоне; на главный поток уходит только сравнение/реакция на смену пакета.
     */
    private final Runnable foregroundPollRunnable = new Runnable() {
        @Override
        public void run() {
            String current = getCurrentForegroundPackage();
            handler.post(() -> handleForegroundResult(current));
            writeHeartbeat();
            workerHandler.postDelayed(this, Constants.FOREGROUND_POLL_INTERVAL_MS);
        }
    };

    private final Runnable autoHideRunnable = new Runnable() {
        @Override
        public void run() {
            showTimerActive = false;
            hideBarNow();
        }
    };

    private final Runnable overlayRetryRunnable = new Runnable() {
        @Override
        public void run() {
            addOverlayView();
        }
    };

    private boolean overlayAdded;

    @Override
    public void onCreate() {
        super.onCreate();
        installCrashLogger();
        DiagLog.log(this, TAG, "onCreate: сервис стартует");
        getSharedPreferences(Constants.PREFS_NAME, MODE_PRIVATE).edit()
                .putLong(Constants.PREF_SERVICE_STARTED_AT, System.currentTimeMillis())
                .apply();
        startForegroundSilently();
        systemKillWatcher.start(this);
        buildOverlayViews();
        addOverlayView();

        String initial = getCurrentForegroundPackage();
        lastForegroundPackage = initial;
        hideBarNow(); // спрятать сразу при старте, без ожидания первого тапа

        workerThread = new HandlerThread("BarHideWorker");
        workerThread.start();
        workerHandler = new Handler(workerThread.getLooper());

        // Пробуем событийный режим (см. TaskStackWatcher) — на обычном приложении без системных
        // прав ожидаемо не получится, start() тогда просто вернёт false, и ниже продолжаем
        // работать через обычный опрос (interval см. foregroundPollRunnable). Бонусный тик тоже
        // уходит в workerHandler — сам блокирующий запрос нигде не должен попадать на главный поток.
        eventDrivenActive = taskStackWatcher.start(() -> workerHandler.post(() -> {
            String current = getCurrentForegroundPackage();
            handler.post(() -> handleForegroundResult(current));
        }));
        DiagLog.log(this, TAG, "onCreate: eventDrivenActive=" + eventDrivenActive
                + " (не влияет на скорость опроса, см. foregroundPollRunnable)");

        handler.post(clockTickRunnable);
        workerHandler.post(foregroundPollRunnable);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    /**
     * 2026-12-27: живой случай в машине — системная тема сменилась на ночную, пока сервис уже
     * работал, но часы остались прежнего (дневного, тёмного на тёмном фоне) цвета — еле видны.
     * Цвет выставлялся только один раз, в onCreate/addOverlayView, и больше никогда не
     * перечитывался. Этот колбэк Android шлёт сервису сам при смене uiMode (в т.ч. ночной
     * темы) — перекрашиваем часы сразу, без пересоздания оверлея.
     */
    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (clockView != null) {
            clockView.setTextColor(isNightMode() ? 0xFFE1E2E9 : 0xFF262626);
            DiagLog.log(this, TAG, "onConfigurationChanged: перекрасили часы, isNightMode="
                    + isNightMode());
        }
    }

    @Override
    public void onDestroy() {
        DiagLog.log(this, TAG, "onDestroy: сервис останавливается");
        systemKillWatcher.stop();
        handler.removeCallbacksAndMessages(null);
        if (workerThread != null) {
            workerThread.quitSafely();
        }
        taskStackWatcher.stop();
        if (windowManager != null && overlayRoot != null && overlayAdded) {
            try {
                windowManager.removeView(overlayRoot);
            } catch (Exception e) {
                Log.w(TAG, "removeView failed", e);
            }
        }
        super.onDestroy();
    }

    /**
     * 2026-12-27: живой случай в машине — приложение (`dumpsys package` подтвердил
     * stopped=true) перестаёт подниматься ДАЖЕ после перезагрузки магнитолы, независимо от
     * долгого простоя. Дневник при этом молчит начиная с какого-то момента — то есть сервис
     * падает так, что ни один наш catch(Exception) этого не ловит (необработанное исключение
     * валит процесс целиком). Ставим свой UncaughtExceptionHandler, чтобы при любом таком
     * падении успеть записать стектрейс на диск до смерти процесса — иначе logcat (единственный
     * источник стектрейса по умолчанию) живёт всего несколько часов и к моменту, когда баг
     * замечают, он уже затёрт. После записи передаём исключение штатному обработчику (previous)
     * — поведение системы (завершение процесса и т.п.) не меняем, только добавляем лог.
     */
    private void installCrashLogger() {
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            try {
                java.io.StringWriter sw = new java.io.StringWriter();
                throwable.printStackTrace(new java.io.PrintWriter(sw));
                DiagLog.log(ForegroundWatcherService.this, TAG,
                        "CRASH необработанное исключение на потоке " + thread.getName() + ": " + sw);
            } catch (Throwable ignored) {
                // не дать самому логированию крэша упасть и скрыть исходную причину падения
            }
            if (previous != null) {
                previous.uncaughtException(thread, throwable);
            } else {
                android.os.Process.killProcess(android.os.Process.myPid());
                System.exit(10);
            }
        });
    }

    // ---- оверлей (невидимая зона + клон часов) ----

    /** Строит view-иерархию (делается один раз). Само добавление в WindowManager — в addOverlayView(). */
    private void buildOverlayViews() {
        windowManager = (WindowManager) getSystemService(Context.WINDOW_SERVICE);

        overlayRoot = new FrameLayout(this);
        overlayRoot.setOnClickListener(v -> onZoneTapped());
        // 2026-12-26: диагностика "тап не срабатывает, потом срабатывает залпом" — логируем
        // СЫРЫЕ касания (до любой обработки click'а), чтобы увидеть, доходят ли они вовремя,
        // или тоже пропадают на то же время, что и остальная диагностика (подозрение —
        // ОС замораживает процесс целиком в фоне, а не баг в нашей логике). return false —
        // не перехватывает событие, обычная обработка клика продолжает идти как обычно.
        overlayRoot.setOnTouchListener((v, event) -> {
            DiagLog.log(this, TAG, "onTouch: action=" + android.view.MotionEvent.actionToString(
                    event.getActionMasked()) + " eventTime=" + event.getEventTime());
            return false;
        });

        clockView = new TextView(this);
        FrameLayout.LayoutParams clockParams = new FrameLayout.LayoutParams(
                Constants.CLOCK_WIDTH, Constants.CLOCK_HEIGHT);
        clockParams.leftMargin = Constants.CLOCK_OFFSET_X;
        clockParams.topMargin = Constants.CLOCK_OFFSET_Y;
        clockView.setLayoutParams(clockParams);
        clockView.setTextSize(TypedValue.COMPLEX_UNIT_PX, 38f);
        clockView.setTypeface(Typeface.DEFAULT_BOLD);
        clockView.setGravity(Gravity.CENTER_VERTICAL);
        clockView.setTextColor(isNightMode() ? 0xFFE1E2E9 : 0xFF262626);
        clockView.setClickable(false);
        clockView.setSingleLine(true);
        overlayRoot.addView(clockView);
        updateClockText();
    }

    /**
     * Добавляет оверлей в WindowManager. Если SYSTEM_ALERT_WINDOW ещё не выдан (первый запуск
     * до похода в настройки), addView бросает исключение — раньше это роняло весь сервис
     * (и только случайно вытягивало START_STICKY-рестартом, если право выдавали позже).
     * Теперь — ловим, логируем и пробуем снова каждые OVERLAY_RETRY_DELAY_MS, пока не получится
     * или пока сервис не остановят.
     */
    private void addOverlayView() {
        if (overlayAdded) return;

        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_SYSTEM_ALERT;

        // FLAG_NOT_FOCUSABLE — не перехватывать клавиатурный фокус у приложения под нами.
        // FLAG_NOT_TOUCH_MODAL — обязательно: без него это маленькое окно 160x80 станет
        // модальным и будет глотать ВСЕ тапы по экрану, а не только по своей области (так
        // устроены все floating-оверлеи, напр. "головы" чатов в Messenger).
        // FLAG_NOT_TOUCHABLE намеренно НЕ ставим — зона должна ловить тапы по себе.
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                Constants.ZONE_WIDTH, Constants.ZONE_HEIGHT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = Constants.ZONE_X;
        params.y = Constants.ZONE_Y;

        try {
            windowManager.addView(overlayRoot, params);
            overlayAdded = true;
            getSharedPreferences(Constants.PREFS_NAME, MODE_PRIVATE).edit()
                    .putLong(Constants.PREF_OVERLAY_ADDED_AT, System.currentTimeMillis())
                    .apply();
            DiagLog.log(this, TAG, "addOverlayView: добавлен успешно");
        } catch (Exception e) {
            Log.w(TAG, "addView failed (SYSTEM_ALERT_WINDOW ещё не выдан?), повтор через "
                    + Constants.OVERLAY_RETRY_DELAY_MS + "ms", e);
            DiagLog.log(this, TAG, "addOverlayView: не удалось (" + e
                    + "), повтор через " + Constants.OVERLAY_RETRY_DELAY_MS + "ms");
            handler.postDelayed(overlayRetryRunnable, Constants.OVERLAY_RETRY_DELAY_MS);
        }
    }

    private boolean isNightMode() {
        int mode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    /**
     * ВАЖНО (найдено 2026-12-25, живой баг в машине: часы показывали "02:44 PM" вместо "14:44"):
     * родные часы (com.chinatsp.custom.widget.Clock) определяют 24ч/12ч НЕ через стандартный
     * android.text.format.DateFormat.is24HourFormat() — тот при пустом/неустановленном системном
     * значении TIME_12_24 откатывается на формат ПО ЛОКАЛИ (en -> 12ч). Родной виджет читает
     * сырую Settings.System строку сам и по умолчанию (пусто/что угодно кроме "12") считает,
     * что формат 24-часовой:
     *   isTimeStyle24H() { return !"12".equals(Settings.System.getString(cr, "time_12_24")); }
     * На этой магнитоле TIME_12_24, судя по всему, не выставлен явно, поэтому стандартный API и
     * родной виджет расходятся. Повторяем точно ту же проверку, а не DateFormat.is24HourFormat().
     */
    private boolean isTimeStyle24H() {
        String value = Settings.System.getString(getContentResolver(), Settings.System.TIME_12_24);
        return !"12".equals(value);
    }

    private void updateClockText() {
        if (clockView == null) return;
        String pattern = isTimeStyle24H() ? "HH:mm" : "hh:mm a";
        // Примечание: 24-часовой формат ("HH:mm") совпадает с заводским пиксель-в-пиксель.
        // 12-часовой у заводских часов устроен иначе (AM/PM маркер перед временем, своя
        // логика переноса) — здесь упрощённый аналог, не сверен вживую.
        String text = new SimpleDateFormat(pattern, Locale.getDefault()).format(new Date());
        clockView.setText(text);
    }

    private void updateClockVisibility() {
        if (clockView != null) {
            clockView.setVisibility(isBarHidden ? android.view.View.VISIBLE : android.view.View.GONE);
        }
    }

    // ---- тап по зоне ----

    private void onZoneTapped() {
        DiagLog.log(this, TAG, "onZoneTapped: тап по невидимой зоне, showTimerActive=" + showTimerActive);
        if (!showTimerActive) {
            // первый тап: показать бар
            handler.removeCallbacks(autoHideRunnable);
            showBarNow();
            showTimerActive = true;
            handler.postDelayed(autoHideRunnable, Constants.AUTO_HIDE_DELAY_MS);
        } else {
            // повторный тап в пределах таймера: спрятать раньше
            handler.removeCallbacks(autoHideRunnable);
            showTimerActive = false;
            hideBarNow();
        }
    }

    private void showBarNow() {
        String pkg = lastHiddenPackage != null ? lastHiddenPackage : lastForegroundPackage;
        DiagLog.log(this, TAG, "showBarNow: SHOW для пакета " + pkg);
        sendBroadcastTo(Constants.ACTION_SHOW_STATUS_BAR, pkg);
        isBarHidden = false;
        updateClockVisibility();
    }

    private void hideBarNow() {
        String pkg = lastForegroundPackage;
        DiagLog.log(this, TAG, "hideBarNow: HIDE для пакета " + pkg);
        sendBroadcastTo(Constants.ACTION_HIDE_STATUS_BAR, pkg);
        lastHiddenPackage = pkg;
        isBarHidden = true;
        updateClockVisibility();
    }

    private void sendBroadcastTo(String action, String packageName) {
        Intent intent = new Intent(action);
        intent.putExtra(Constants.EXTRA_PACKAGE_NAME, packageName == null ? "" : packageName);
        sendBroadcast(intent);
    }

    // ---- слежение за передним приложением ----

    /** Выполняется на главном потоке — сюда уже приходит готовый результат запроса, без IPC. */
    private void handleForegroundResult(String current) {
        if (current == null || current.equals(lastForegroundPackage)) {
            return;
        }
        DiagLog.log(this, TAG, "pollForeground: передний план сменился на " + current);
        lastForegroundPackage = current;
        if (isBarHidden) {
            // бар должен оставаться спрятанным на любом приложении — пересылаем HIDE с новым именем
            sendBroadcastTo(Constants.ACTION_HIDE_STATUS_BAR, current);
            lastHiddenPackage = current;
        }
    }

    private String getCurrentForegroundPackage() {
        try {
            UsageStatsManager usm = (UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE);
            if (usm == null) return null;
            long end = System.currentTimeMillis();
            long begin = end - 10_000L;
            UsageEvents events = usm.queryEvents(begin, end);
            String result = null;
            UsageEvents.Event event = new UsageEvents.Event();
            while (events.hasNextEvent()) {
                events.getNextEvent(event);
                if (event.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                    result = event.getPackageName();
                }
            }
            return result;
            // Если "Доступ к данным об использовании" не выдан — queryEvents просто не вернёт
            // событий, result останется null, смена приложения не поймается. Это ожидаемое и
            // известное ограничение, не ошибка (см. MainActivity — там это проверяется и
            // предлагается включить вручную при первом запуске).
        } catch (Exception e) {
            Log.w(TAG, "getCurrentForegroundPackage failed", e);
            return null;
        }
    }

    // ---- heartbeat для watchdog ----

    private long lastHeartbeatWriteAt;

    /**
     * 2026-12-26: собственная недоработка вчерашнего фикса — вместе с опросом на фоновый поток
     * сюда же уехала запись heartbeat каждые FOREGROUND_POLL_INTERVAL_MS (150мс), то есть
     * ~400 записей на диск в минуту. Порог устаревания у вотчдога — 90 секунд (WATCHDOG_STALE_
     * THRESHOLD_MS), чаще писать нет смысла. Пишем не чаще раза в HEARTBEAT_WRITE_INTERVAL_MS.
     */
    private void writeHeartbeat() {
        long now = System.currentTimeMillis();
        if (now - lastHeartbeatWriteAt < Constants.HEARTBEAT_WRITE_INTERVAL_MS) {
            return;
        }
        lastHeartbeatWriteAt = now;
        SharedPreferences prefs = getSharedPreferences(Constants.PREFS_NAME, MODE_PRIVATE);
        prefs.edit().putLong(Constants.PREF_LAST_HEARTBEAT, now).apply();
    }

    private void startForegroundSilently() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "BarHide", NotificationManager.IMPORTANCE_MIN);
            channel.setShowBadge(false);
            nm.createNotificationChannel(channel);

            android.app.Notification notification = new android.app.Notification.Builder(this, CHANNEL_ID)
                    .setContentTitle(getString(R.string.app_name))
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setPriority(android.app.Notification.PRIORITY_MIN)
                    .setOngoing(true)
                    .build();
            startForeground(NOTIFICATION_ID, notification);
        }
    }
}
