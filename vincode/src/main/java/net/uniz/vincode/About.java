package net.uniz.vincode;

import android.content.Context;

/** Строка авторства, показанная внизу главного экрана. */
final class About {

    static final String AUTHOR = "Ceyhun Mursakulov";

    static final String NOTE_RU =
            "Ты нашёл пасхалку. А теперь найди совесть и перестань продавать бесплатное через личку.";
    static final String NOTE_AZ =
            "Pasxalkanı tapdın. İndi bir də vicdanını tap — pulsuz olanı şəxsi mesajla satmağı dayandır.";

    private About() {
    }

    static String version(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    /** "UNI-Z VIN-код v0.1 (b42) | Ceyhun Mursakulov" */
    static String line(Context c) {
        return "UNI-Z VIN-код v" + version(c) + " (b" + BuildConfig.BUILD_NUMBER + ") | " + AUTHOR;
    }
}
