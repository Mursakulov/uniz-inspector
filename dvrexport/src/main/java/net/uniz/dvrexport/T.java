package net.uniz.dvrexport;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Tiny three-language helper: 0 = Russian, 1 = Azerbaijani, 2 = English. Switch order: AZ -> RU -> EN.
 * Ported from phonedrop's T.java (net.phonedrop.receiver.T) — same design on purpose: language is
 * independent of the device's system locale, defaults to Azerbaijani, and is switched in-app via a
 * button (not Android resource qualifiers / values-XX folders).
 */
final class T {
    private static int lang = -1;

    private T() {
    }

    static synchronized void init(Context c) {
        if (lang >= 0) {
            return;
        }
        SharedPreferences p = c.getSharedPreferences("prefs", Context.MODE_PRIVATE);
        int saved = p.getInt("lang", -1);
        if (saved >= 0 && saved <= 2) {
            lang = saved;
            return;
        }
        // Default language is Azerbaijani; the user can switch with the language button.
        lang = 1;
    }

    static synchronized void next(Context c) {
        init(c);
        lang = lang == 1 ? 0 : lang == 0 ? 2 : 1;
        c.getSharedPreferences("prefs", Context.MODE_PRIVATE).edit().putInt("lang", lang).apply();
    }

    static String code() {
        return lang == 1 ? "AZ" : lang == 2 ? "EN" : "RU";
    }

    static String t(String ru, String az, String en) {
        return lang == 1 ? az : lang == 2 ? en : ru;
    }
}
