package net.uniz.barhide;

import android.content.Context;
import android.os.Process;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 2026-12-26: собственный дневник приложения, отдельный от системного logcat.
 *
 * logcat живёт только в оперативной памяти и доступен лишь пока держится живое ADB-соединение —
 * он не переживает ни перезагрузку магнитолы, ни разрыв связи (хотспот/Termux) во время
 * многочасового простоя. Этот класс пишет те же ключевые события в обычный файл на диске самой
 * магнитолы — он переживает что угодно, кроме полной очистки данных приложения, и его можно
 * скачать/прочитать в любой удобный момент, даже на следующий день.
 *
 * Путь — getExternalFilesDir(null): специфичная для приложения внешняя папка, доступна без
 * опасного разрешения (начиная с API 19) и легко читается через adb pull или файловый менеджер
 * (Android/data/net.uniz.barhide/files/barhide_diag.log).
 */
final class DiagLog {

    private static final String FILE_NAME = "barhide_diag.log";
    private static final String OLD_FILE_NAME = "barhide_diag.log.old";
    private static final long MAX_SIZE_BYTES = 300_000L; // ~300КБ — ротация, чтобы не расти бесконечно
    private static final SimpleDateFormat FORMAT =
            new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US);

    static synchronized void log(Context context, String tag, String message) {
        // Дублируем в logcat — для живого теста это по-прежнему удобно.
        Log.i(tag, message);
        try {
            File dir = context.getExternalFilesDir(null);
            if (dir == null) {
                // Внешнее хранилище недоступно (редко, но бывает сразу после загрузки системы) —
                // не падаем, просто на этот раз запись останется только в logcat.
                return;
            }
            if (!dir.exists()) {
                dir.mkdirs();
            }
            File file = new File(dir, FILE_NAME);
            if (file.exists() && file.length() > MAX_SIZE_BYTES) {
                File old = new File(dir, OLD_FILE_NAME);
                if (old.exists()) {
                    old.delete();
                }
                file.renameTo(old);
            }
            String line = FORMAT.format(new Date())
                    + " uid=" + Process.myUid()
                    + " [" + tag + "] " + message + "\n";
            try (FileOutputStream out = new FileOutputStream(file, true)) {
                out.write(line.getBytes("UTF-8"));
            }
        } catch (IOException | RuntimeException e) {
            // Собственный дневник не должен уметь уронить приложение — в logcat след всё равно уже есть.
            Log.e("DiagLog", "не удалось записать в файл", e);
        }
    }

    private DiagLog() {
    }
}
