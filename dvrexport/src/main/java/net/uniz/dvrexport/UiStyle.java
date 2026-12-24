package net.uniz.dvrexport;

import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;

/**
 * Общий "объёмный" (глянцевый) стиль заливки для кнопок/карточек — вынесено отдельно, чтобы
 * проводник папок (FolderPickerActivity) мог использовать ту же формулу, что и кнопки категорий
 * на главном экране (MainActivity.volumetricButtonDrawable), без изменения уже проверенного кода
 * главного экрана. Формула (радиус 14dp, рамка 1dp, 3-ступенчатый градиент +45%/база/-30%, блик
 * 90/0/0 по вертикали ровно до середины) идентична — см. docs/DVREXPORT-SPEC.md.
 */
final class UiStyle {
    private UiStyle() {
    }

    /** Синий цвет карточек хранилища — тот же, что был показан Ceyhun в макете при сверке
     * формулы блика/градиента (24.12.2026); намеренно не входит в палитру цветов категорий DVR
     * (красный/зелёный/фиолетовый), чтобы не намекать, что это тоже категория файлов. */
    static final int STORAGE_CARD_COLOR = Color.rgb(55, 138, 221);

    /** Нейтрально-серый — для второстепенных действий (например, "Отмена"), чтобы они не
     * конкурировали по вниманию с основной синей кнопкой, но были в том же объёмном стиле. */
    static final int SECONDARY_BUTTON_COLOR = Color.rgb(130, 130, 130);

    static Drawable volumetricDrawable(int color, int radiusPx, int strokePx) {
        GradientDrawable base = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{lighten(color, 0.45f), color, darken(color, 0.30f)});
        base.setCornerRadius(radiusPx);
        base.setStroke(strokePx, darken(color, 0.45f));

        GradientDrawable sheen = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.argb(90, 255, 255, 255), Color.argb(0, 255, 255, 255),
                        Color.argb(0, 255, 255, 255)});
        sheen.setCornerRadius(radiusPx);

        return new LayerDrawable(new Drawable[]{base, sheen});
    }

    static int lighten(int color, float amt) {
        float r = Color.red(color) + (255 - Color.red(color)) * amt;
        float g = Color.green(color) + (255 - Color.green(color)) * amt;
        float b = Color.blue(color) + (255 - Color.blue(color)) * amt;
        return Color.rgb(clamp255(r), clamp255(g), clamp255(b));
    }

    static int darken(int color, float amt) {
        float r = Color.red(color) * (1 - amt);
        float g = Color.green(color) * (1 - amt);
        float b = Color.blue(color) * (1 - amt);
        return Color.rgb(clamp255(r), clamp255(g), clamp255(b));
    }

    static int clamp255(float v) {
        return Math.max(0, Math.min(255, Math.round(v)));
    }
}
