package net.uniz.dvrexport;

import android.content.Context;

/** Строка авторства, показанная внизу главного экрана и на экране "О программе". */
final class About {

    static final String AUTHOR = "Ceyhun Mursakulov";

    static final String NOTE_AZ =
            "Pasxalkanı tapdın. İndi bir də vicdanını tap — pulsuz olanı şəxsi mesajla satmağı dayandır.";
    static final String NOTE_RU =
            "Ты нашёл пасхалку. А теперь найди совесть и перестань продавать бесплатное через личку.";

    private About() {
    }

    static String version(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    /** Car (релизная): "UNI-Z DVR Export v1.0 | Ceyhun Mursakulov" — без номера сборки CI, он
     *  там больше не нужен и не должен мелькать в финальной версии (25.12.2026).
     *  Dev (тестовая): "UNI-Z DVR Export v1.0-dev (b167) | Ceyhun Mursakulov" — номер сборки
     *  оставлен, чтобы на глаз отличать итерации при тестах (versionName один и тот же у всех
     *  сборок внутри версии). */
    static String line(Context c) {
        String base = "UNI-Z DVR Export v" + version(c);
        if (BuildConfig.ENABLE_SERVER_SWITCH) {
            base += " (b" + BuildConfig.BUILD_NUMBER + ")";
        }
        return base + " | " + AUTHOR;
    }
}
