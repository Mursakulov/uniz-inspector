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

    /** "UNI-Z DVR Export v0.2-dev (b154) | Ceyhun Mursakulov" — номер сборки добавлен 24.12.2026,
     *  чтобы на глаз отличать, какая именно сборка CI установлена (versionName один и тот же у
     *  всех сборок внутри версии 0.2). */
    static String line(Context c) {
        return "UNI-Z DVR Export v" + version(c) + " (b" + BuildConfig.BUILD_NUMBER + ") | " + AUTHOR;
    }
}
