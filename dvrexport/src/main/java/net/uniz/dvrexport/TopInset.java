package net.uniz.dvrexport;

import android.content.Context;
import android.view.View;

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
 *
 * ВАЖНО (найдено и исправлено 2026-12-23, после жалобы Ceyhun на "огромный отступ сверху" на
 * телефоне, в обеих ориентациях): первая версия этого класса в dvrexport считала этот отступ
 * БЕЗУСЛОВНО и использовала его как единственный top-padding, не проверяя, действительно ли
 * окно рисуется ПОД системным баром на конкретном устройстве. На магнитоле это так и есть,
 * но на телефоне (HyperOS) `SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN` не обязательно даёт тот же эффект
 * — и тогда отступ добавлялся ПОВЕРХ уже корректного системного, то есть дважды. В оригинале
 * (phonedrop/TopInset.apply, ветка feature/v1.1-send-receive) есть проверка фактической
 * Y-позиции окна на экране (`getLocationOnScreen`) ПОСЛЕ отрисовки — добавляется ровно
 * недостающая величина, и только если окно действительно перекрыто баром. Эта проверка была
 * потеряна при переносе в dvrexport — теперь перенесена обратно.
 *
 * ВТОРАЯ НАХОДКА (2026-12-23, по диагностике с реального телефона Ceyhun): на его HyperOS
 * `loc.y` и так был 0 (окно рисуется под баром, как на магнитоле) — значит первая правка выше
 * тут ничего не меняла, "огромный" отступ был не из-за неё. Реальная причина — ниже: отступ под
 * статус-бар (`added`) и обычный дизайнерский отступ экрана (`basePad`, тот что был у вью ДО
 * вызова apply()) СКЛАДЫВАЛИСЬ, хотя решают одну и ту же задачу "не рисовать контент слишком
 * близко к верху". На замере: sys=104px(~40dp, у этого телефона статус-бар крупный из-за
 * выреза камеры) → target=146px → added=146px (т.к. loc.y=0) → итог = basePad(26px) + 146px =
 * 172px(~65.6dp) — почти вдвое больше самого статус-бара. Исправлено: берём БОЛЬШИЙ из двух
 * отступов (`Math.max`), а не их сумму — итог = max(26,146) = 146px(~55.6dp), статус-бар плюс
 * наш воздух, без двойного наложения с обычным отступом экрана.
 */
final class TopInset {

    static final int AIR_DP = 16;
    static final int FLOOR_PX = 80;

    private static volatile String last = "ещё не применялось";

    private TopInset() {
    }

    /**
     * Последний рассчитанный отступ и из чего он сложился — для отладки (см. диагностическую
     * строку в MainActivity, только dev-сборка). Нужно, потому что проверка loc[1]==0 "на
     * глаз" ничего не доказывает: если окно и так рисуется с y=0 (как на магнитоле), условная
     * проверка не меняет результат — тогда искать причину "огромного" отступа нужно в самом
     * значении systemStatusBarPx(), а не в логике apply(). Без реальных цифр с конкретного
     * телефона это гадание, а не диагностика.
     */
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
     * величину (не поверх всего, что уже есть). Вызывать один раз, после setContentView(...),
     * передавая корневую вью экрана (или колонку — если на экране несколько колонок, стоящих
     * у самого верха, вызвать для каждой отдельно).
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
                // Не basePad + added (раньше складывали — см. "ВТОРАЯ НАХОДКА" выше), а
                // больший из двух: оба — это просто "сколько отступить от верха", не два разных
                // отступа, которые нужно оба сохранить одновременно.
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
