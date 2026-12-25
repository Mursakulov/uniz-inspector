package net.uniz.barhide;

import android.content.Context;
import android.view.View;

/**
 * Верхний отступ контента — единый стандарт для всех проектов Ceyhun под эту магнитолу
 * (утверждено Ceyhun 14.12.2026, замер UniZ Inspector 0.5 на реальном Uni-Z, перенесено
 * из docs/CONTEXT.md проекта phonedrop, ветка feature/v1.1-send-receive; код идентичен
 * net.uniz.dvrexport.TopInset — портировано в barhide 2026-12-25).
 *
 *   отступ = max(системная_высота_статус-бара + 16dp "воздуха", FLOOR_PX)
 *
 * FLOOR_PX = 80 — измеренная высота окна статус-бара на самой магнитоле (прошивка репортит
 * только 45px, видимые иконки по снимку экрана доходят до ~63px, а системное окно бара реально
 * 80px высотой). Пол задан в СЫРЫХ пикселях, не в dp — срабатывает только на низкоплотных
 * экранах вроде этой магнитолы (160dpi), на обычном телефоне с более высокой плотностью почти
 * всегда побеждает "системное + 16dp воздуха".
 *
 * apply() добавляет отступ только если после отрисовки видно, что вью реально оказалась под
 * баром (проверка через getLocationOnScreen), и берёт больший из basePad/added, а не их сумму —
 * см. полный разбор в net.uniz.dvrexport.TopInset.
 */
final class TopInset {

    static final int AIR_DP = 16;
    static final int FLOOR_PX = 80;

    private static volatile String last = "ещё не применялось";

    private TopInset() {
    }

    static String last() {
        return last;
    }

    private static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    /** Системная высота статус-бара в пикселях, или 0 если система её не сообщает. */
    static int systemStatusBarPx(Context c) {
        int id = c.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? c.getResources().getDimensionPixelSize(id) : 0;
    }

    /**
     * Добавляет верхний отступ к уже выставленному базовому padding вью — но только если после
     * отрисовки выяснилось, что вью реально оказалась под баром, и ровно на недостающую
     * величину (не поверх всего, что уже есть). Вызывать один раз, после setContentView(...).
     */
    static void apply(final View root) {
        final int basePad = root.getPaddingTop();
        root.post(new Runnable() {
            @Override
            public void run() {
                Context c = root.getContext();
                int[] loc = new int[2];
                root.getLocationOnScreen(loc);
                int sys = systemStatusBarPx(c);
                int air = dp(c, AIR_DP);
                int covered = Math.max(0, sys - loc[1]);
                int target = Math.max(sys + air, FLOOR_PX);
                int added = covered > 0 ? Math.max(0, target - loc[1]) : 0;
                int finalPad = Math.max(basePad, added);
                last = "sys=" + sys + "px air=" + air + "px floor=" + FLOOR_PX
                        + "px target=" + target + "px loc.y=" + loc[1] + "px basePad="
                        + basePad + "px added=" + added + "px итог=" + finalPad + "px";
                android.util.Log.i("TopInset", last);
                if (finalPad != basePad) {
                    root.setPadding(root.getPaddingLeft(), finalPad,
                            root.getPaddingRight(), root.getPaddingBottom());
                }
            }
        });
    }
}
