package net.uniz.barhide;

import android.content.Context;
import android.util.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;

/**
 * 2026-12-28: после persistent="true" источник проблемы (reload в stopped=true) остаётся
 * неизвестным — собственный краш-логгер (UncaughtExceptionHandler) ни разу не сработал, значит
 * либо это намеренный forceStopPackage() со стороны прошивки, либо убийство по памяти на уровне
 * ядра (lowmemorykiller/OOM) — ни то, ни другое не доходит до Java-кода нашего процесса никаким
 * колбэком, их видно только в СИСТЕМНОМ logcat, который пишет сам system_server/ядро.
 *
 * Раньше для этого предлагалось держать отдельную adb-сессию с logcat вручную — неудобно, легко
 * забыть. Вместо этого: раз процесс теперь идёт с android.uid.system (sharedUserId), у него есть
 * доступ к системному logcat (READ_LOGS — подписной уровень, доступен системной подписи). Этот
 * класс в фоновом потоке постоянно читает системный журнал, фильтрует на уровне самой утилиты
 * logcat (а не в Java) только нужные теги, и при совпадении с нашим пакетом или словами про
 * нехватку памяти/force-stop — сразу дописывает строку в наш же DiagLog. Файл на диске переживает
 * смерть процесса, так что к следующему разу нужная строка уже сохранена, доставать вручную через
 * Termux не нужно.
 *
 * Если процесс logcat по какой-то причине завершится (например briefly после ротации буфера) —
 * поток сам перезапускает его через небольшую паузу, пока сервис жив.
 */
final class SystemKillWatcher {

    private static final String TAG = "BarHideKillWatch";
    private static final String[] LOGCAT_CMD = {
            "logcat", "-v", "time", "ActivityManager:I", "lowmemorykiller:I", "*:S"
    };

    private volatile boolean running;
    private Thread thread;

    void start(Context appContext) {
        if (running) {
            return;
        }
        running = true;
        Context ctx = appContext.getApplicationContext();
        thread = new Thread(() -> loop(ctx), "BarHideKillWatch");
        thread.setDaemon(true);
        thread.start();
    }

    void stop() {
        running = false;
        if (thread != null) {
            thread.interrupt();
        }
    }

    private void loop(Context ctx) {
        while (running) {
            Process process = null;
            try {
                process = new ProcessBuilder(LOGCAT_CMD)
                        .redirectErrorStream(true)
                        .start();
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(process.getInputStream(), "UTF-8"))) {
                    String line;
                    while (running && (line = reader.readLine()) != null) {
                        if (isInteresting(line)) {
                            DiagLog.log(ctx, TAG, "системный journal: " + line.trim());
                        }
                    }
                }
            } catch (IOException e) {
                Log.e(TAG, "logcat-процесс недоступен или прервался", e);
            } finally {
                if (process != null) {
                    process.destroy();
                }
            }
            if (!running) {
                return;
            }
            // Процесс logcat завершился сам (не должен, но на всякий случай) — короткая пауза,
            // чтобы не крутиться в холостую, и перезапуск.
            try {
                Thread.sleep(3000L);
            } catch (InterruptedException ignored) {
                return;
            }
        }
    }

    private static final String PACKAGE_NAME = "net.uniz.barhide";

    private boolean isInteresting(String line) {
        String lower = line.toLowerCase(java.util.Locale.US);
        return lower.contains(PACKAGE_NAME)
                || lower.contains("force stopping")
                || lower.contains("force-stopping")
                || lower.contains("low on memory")
                || lower.contains("killing")
                || lower.contains("out of memory");
    }
}
