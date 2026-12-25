package net.uniz.barhide;

import android.content.Context;

/** Строка авторства, показанная внизу главного экрана — тот же стандарт, что и в dvrexport. */
final class About {

    static final String AUTHOR = "Ceyhun Mursakulov";

    private About() {
    }

    static String version(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    /** "UNI-Z BarHide v0.3 (b165) | Ceyhun Mursakulov" */
    static String line(Context c) {
        return "UNI-Z BarHide v" + version(c) + " (b" + BuildConfig.BUILD_NUMBER + ") | " + AUTHOR;
    }
}
