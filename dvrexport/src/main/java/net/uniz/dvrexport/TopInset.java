package net.uniz.dvrexport;

import android.content.Context;

/**
 * Верхний отступ, рассчитанный с прицелом на то, что приложение может оказаться
 * на любом Android-устройстве, не только на этой магнитоле:
 *   отступ = max(системная_высота_статус-бара + 16dp "воздуха", 80dp)
 * На этой магнитоле системное значение маленькое (около 45dp), поэтому побеждает
 * минимум 80dp. На обычном телефоне/планшете с более высоким статус-баром победит
 * реальное значение + 16dp, а не заниженные для магнитолы 80dp.
 */
final class TopInset {

    private static final int BREATHING_DP = 16;
    private static final int MIN_DP = 80;

    private TopInset() {
    }

    private static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    /** Системная высота статус-бара в пикселях, или 0 если система её не сообщает. */
    static int systemStatusBarPx(Context c) {
        int id = c.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? c.getResources().getDimensionPixelSize(id) : 0;
    }

    /** Итоговый верхний отступ в пикселях: max(системное + 16dp, 80dp). */
    static int topPaddingPx(Context c) {
        return Math.max(systemStatusBarPx(c) + dp(c, BREATHING_DP), dp(c, MIN_DP));
    }
}
