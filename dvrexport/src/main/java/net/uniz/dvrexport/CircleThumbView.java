package net.uniz.dvrexport;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * Круглая миниатюра кадра + время поверх картинки снизу (как в заводском приложении
 * регистратора). Круглая форма — не стилизация, а честное отображение: камеры этой машины
 * физически снимают "рыбий глаз" (круговой/360°-обзор, см. docs/CAR-FINDINGS.md, находка про
 * HDCameraService 360°), так что квадратный/прямоугольный кроп выглядел бы менее правдиво.
 *
 * Пока миниатюра не загрузилась — серый круг-заглушка. Бит BitmapShader вместо
 * Canvas.clipPath — надёжнее и быстрее на слабом железе магнитолы (clipPath с антиалиасингом
 * на некоторых GPU не ускоряется аппаратно).
 */
final class CircleThumbView extends View {

    private Bitmap bitmap;
    private BitmapShader shader;
    private final Paint circlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint placeholderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint timeBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint timePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private String timeText;

    CircleThumbView(Context c) {
        super(c);
        placeholderPaint.setColor(Color.rgb(210, 210, 210));
        timeBgPaint.setColor(Color.argb(150, 0, 0, 0));
        timePaint.setColor(Color.WHITE);
        timePaint.setTextSize(c.getResources().getDisplayMetrics().density * 12);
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
            circlePaint.setShader(shader);
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        float r = Math.min(w, h) / 2f;
        float cx = w / 2f;
        float cy = h / 2f;

        if (bitmap != null && shader != null) {
            // Вписываем битмап в круг с CENTER_CROP (как обычное превью, не растягивая).
            float scale;
            float bw = bitmap.getWidth();
            float bh = bitmap.getHeight();
            float side = r * 2f;
            if (bw * side / bh < side) {
                scale = side / bh;
            } else {
                scale = side / bw;
            }
            Matrix m = new Matrix();
            m.setScale(scale, scale);
            m.postTranslate(cx - bw * scale / 2f, cy - bh * scale / 2f);
            shader.setLocalMatrix(m);
            canvas.drawCircle(cx, cy, r, circlePaint);
        } else {
            canvas.drawCircle(cx, cy, r, placeholderPaint);
        }

        if (timeText != null && !timeText.isEmpty()) {
            float stripH = h * 0.22f;
            RectF strip = new RectF(0, h - stripH, w, h);
            canvas.save();
            canvas.clipRect(strip);
            canvas.drawCircle(cx, cy, r, timeBgPaint); // затемнение только внутри полосы (clip)
            canvas.restore();
            canvas.drawText(timeText, cx, h - stripH / 2f + timePaint.getTextSize() / 3f, timePaint);
        }
    }
}
