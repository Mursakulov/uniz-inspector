package net.uniz.dvrexport;

import android.content.Context;

/**
 * Верхний отступ контента — единый стандарт для всех проектов Ceyhun под эту магнитолу
 * (утверждено Ceyhun 14.12.2026, замер UniZ Inspector 0.5 на реальном Uni-Z, перенесено
 * из docs/CONTEXT.md проекта phonedrop, ветка feature/v1.1-send-receive):
 *
 *   отступ = max(системная_высота_статус-бара + 16dp "воздуха", FLOOR_PX)
 *
 * FLOOR_PX = 80 — это измеренная высота окна статус-бара на самой магнитоле (прошивка
 * репортит только 45px, видимые иконки по снимку экрана доходят до ~63px, а системное окно
 * бара реально 80px высотой). Пол задан в СЫРЫХ пикселях, не в dp — это намеренно: так пол
 * срабатывает только на низкоплотных экранах вроде этой магнитолы (160dpi), а на обычном
 * телефоне с более высокой плотностью почти всегда побеждает "системное + 16dp воздуха".
 * Если задать пол в dp (как было тут раньше, ошибочно), он бы наоборот доминировал почти
 * везде на телефонах — то есть делал бы ровно обратное задуманному.
 */
final class TopInset {

    static final int AIR_DP = 16;
    static final int FLOOR_PX = 80;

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

    /** Итоговый верхний отступ в пикселях: max(системное + 16dp, 80 сырых px). */
    static int topPaddingPx(Context c) {
        return Math.max(systemStatusBarPx(c) + dp(c, AIR_DP), FLOOR_PX);
    }
}
