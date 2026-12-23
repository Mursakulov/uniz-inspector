package net.uniz.dvrexport;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * Прямоугольная миниатюра кадра (со скруглёнными углами) + время поверх картинки снизу.
 *
 * Раньше превью рисовалось кругом (см. git-историю CircleThumbView.java, которую заменяет этот
 * класс) — это было ошибочное решение: Ceyhun показал фото заводского родного приложения
 * регистратора (файловый проводник на магнитоле) — там превью прямоугольные, не круглые.
 * Видимые "четыре кружка" внутри одного кадра — это сам кадр квадро-камеры рыбьего глаза
 * (4 вида, записанные в один видеофайл дашкамом), а не круглая маска на уровне UI, как
 * предполагалось раньше.
 */
final class RectThumbView extends View {

    private static final float CORNER_RADIUS_DP = 10f;

    private Bitmap bitmap;
    private BitmapShader shader;
    private final float density;
    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint placeholderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint timeBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint timePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clipPath = new Path();
    private String timeText;

    RectThumbView(Context c) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;
        placeholderPaint.setColor(Color.rgb(210, 210, 210));
        timeBgPaint.setColor(Color.argb(150, 0, 0, 0));
        timePaint.setColor(Color.WHITE);
        timePaint.setTextSize(density * 12);
        timePaint.setTextAlign(Paint.Align.CENTER);
    }

    void setTimeText(String t) {
        timeText = t;
        invalidate();
    }

    void setBitmap(Bitmap b) {
        bitmap = b;
        if (b == null) {
            shader = null;
        } else {
            shader = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            bitmapPaint.setShader(shader);
        }
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        clipPath.reset();
        float r = CORNER_RADIUS_DP * density;
        clipPath.addRoundRect(new RectF(0, 0, w, h), r, r, Path.Direction.CW);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        canvas.save();
        canvas.clipPath(clipPath);

        if (bitmap != null && shader != null) {
            // CENTER_CROP: заполняем весь прямоугольник, не искажая пропорции кадра (в отличие
            // от растягивания FIT_XY) — так же, как раньше круг заполнялся с CENTER_CROP.
            float bw = bitmap.getWidth();
            float bh = bitmap.getHeight();
            float scale = Math.max(w / bw, h / bh);
            Matrix m = new Matrix();
            m.setScale(scale, scale);
            m.postTranslate((w - bw * scale) / 2f, (h - bh * scale) / 2f);
            shader.setLocalMatrix(m);
            canvas.drawRect(0, 0, w, h, bitmapPaint);
        } else {
            canvas.drawRect(0, 0, w, h, placeholderPaint);
        }

        if (timeText != null && !timeText.isEmpty()) {
            float stripH = h * 0.18f;
            canvas.drawRect(0, h - stripH, w, h, timeBgPaint);
            canvas.drawText(timeText, w / 2f, h - stripH / 2f + timePaint.getTextSize() / 3f, timePaint);
        }

        canvas.restore();
    }
}
