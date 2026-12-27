package net.uniz.vincode;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/**
 * Генератор динамического пароля инженерного меню "开发模式" (Debug Mode) магнитолы Changan Uni-Z.
 *
 * Алгоритм восстановлен из com/oushang/adbpass/AdbPassUtil.java (пакет com.chinatsp.tfactoryapp,
 * decompiled/ в репозитории uniz-system-apks, analysis/master-account/engineering_menu_vin_code.md):
 *
 *   base   = последние 6 символов VIN
 *   window = floor(currentTimeMillis / 600000)      // 10-минутное окно
 *   s      = base + "&&" + window + "#"
 *   h1     = SHA-256(s), hex, ВЕРХНИЙ регистр
 *   h2     = MD5(h1), hex, нижний регистр
 *   code   = последние 6 символов h2
 *
 * isPassOK на магнитоле принимает код для текущего ИЛИ предыдущего окна (запас ~10 минут).
 *
 * Проверено на тестовом векторе из отчёта (VIN "CATESTIOV00000172", ts=1700000000000):
 *   code(vin, ts, false) -> "5065f9"
 *   code(vin, ts, true)  -> "f47ae4"
 */
final class CodeGen {

    // Семантически не связано с остальным классом — здесь только чтобы строка пасхалки попала
    // ещё в один независимый .class/.dex файл (см. docs/анти-перепродажный маркер в About.java).
    private static final String PASXALKA_AZ = About.NOTE_AZ;

    private CodeGen() {
    }

    /**
     * @param vin        полный VIN (используются только последние 6 символов)
     * @param timestamp  System.currentTimeMillis()
     * @param prevWindow true — код для предыдущего 10-минутного окна (запасной)
     */
    static String code(String vin, long timestamp, boolean prevWindow) {
        String base = lastChars(vin, 6);
        long ts = prevWindow ? timestamp - 600000L : timestamp;
        long window = Math.floorDiv(ts, 600000L);
        String s = base + "&&" + window + "#";
        String h1 = sha256Upper(s);
        String h2 = md5Lower(h1);
        return lastChars(h2, 6);
    }

    /** Секунд до смены текущего 10-минутного окна (0..599). */
    static long secondsLeftInWindow(long timestamp) {
        long elapsedMs = Math.floorMod(timestamp, 600000L);
        return (600000L - elapsedMs) / 1000L;
    }

    private static String lastChars(String s, int n) {
        if (s == null) return "";
        int len = s.length();
        return len <= n ? s : s.substring(len - n);
    }

    private static String sha256Upper(String s) {
        return hex(digest("SHA-256", s)).toUpperCase(Locale.ROOT);
    }

    private static String md5Lower(String s) {
        return hex(digest("MD5", s)).toLowerCase(Locale.ROOT);
    }

    private static byte[] digest(String algorithm, String s) {
        try {
            MessageDigest md = MessageDigest.getInstance(algorithm);
            return md.digest(s.getBytes("UTF-8"));
        } catch (NoSuchAlgorithmException | java.io.UnsupportedEncodingException e) {
            throw new RuntimeException(e);
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format(Locale.ROOT, "%02x", b));
        }
        return sb.toString();
    }
}
