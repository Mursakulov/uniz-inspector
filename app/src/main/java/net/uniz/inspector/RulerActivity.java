package net.uniz.inspector;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;

/** Full screen ruler: lines and numbers every 10 px from the very top edge of the SCREEN. */
public class RulerActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Store.ruler = "открывалась (результат определяется по фото экрана)";
        FrameLayout root = new FrameLayout(this);
        root.addView(new RulerView(this), new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        Button back = Ui.button(this, "Назад", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.START);
        lp.leftMargin = Ui.dp(this, 16);
        lp.bottomMargin = Ui.dp(this, 16);
        root.addView(back, lp);
        setContentView(root);
    }

    private static final class RulerView extends View {
        private final Paint thin = new Paint();
        private final Paint mid = new Paint();
        private final Paint bold = new Paint();
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint boldText = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint red = new Paint();
        private final Paint blue = new Paint();
        private final Paint white = new Paint();

        RulerView(Context c) {
            super(c);
            thin.setColor(Color.rgb(150, 150, 150));
            thin.setStrokeWidth(1);
            mid.setColor(Color.rgb(70, 70, 70));
            mid.setStrokeWidth(1);
            bold.setColor(Color.BLACK);
            bold.setStrokeWidth(2);
            text.setColor(Color.BLACK);
            text.setTextSize(15);
            boldText.setColor(Color.BLACK);
            boldText.setTextSize(20);
            boldText.setFakeBoldText(true);
            red.setColor(Color.RED);
            red.setStrokeWidth(3);
            blue.setColor(Color.BLUE);
            blue.setStrokeWidth(3);
            white.setColor(Color.WHITE);
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth();
            int h = getHeight();
            int[] loc = new int[2];
            getLocationOnScreen(loc);
            int off = loc[1]; // view top on the screen; labels use SCREEN coordinates
            c.drawColor(Color.WHITE);

            float[] cols = {0.02f, 0.2f, 0.4f, 0.6f, 0.8f, 0.9f};
            int maxScreenY = 300;
            for (int sy = 0; sy <= maxScreenY; sy++) {
                int y = sy - off;
                if (y < 0) continue;
                if (y > h) break;
                if (sy % 50 == 0) {
                    c.drawLine(0, y, w, y, bold);
                } else if (sy % 10 == 0) {
                    c.drawLine(0, y, w, y, mid);
                } else if (sy % 5 == 0) {
                    c.drawLine(0, y, w, y, thin);
                }
                if (sy % 10 == 0 && sy > 0) {
                    boolean odd = (sy / 10) % 2 == 1;
                    for (float p : cols) {
                        float x = p * w + (odd ? 45 : 0);
                        c.drawText(String.valueOf(sy), x, y - 2, sy % 50 == 0 ? boldText : text);
                    }
                }
            }

            int sys = Report.dimenPx(getResources(), "status_bar_height");
            if (sys > 0) {
                int y = sys - off;
                c.drawLine(0, y, w, y, red);
                label(c, "красная: по системе " + sys, w * 0.3f, y + 18, Color.RED);
            }
            int y80 = 80 - off;
            c.drawLine(0, y80, w, y80, blue);
            label(c, "синяя: нижняя граница отступа в PhoneDrop v1.1 (не меньше 80)", w * 0.52f, y80 + 18, Color.BLUE);

            String[] help = {
                    "Сфотографируйте экран. Последняя целиком видимая цифра (не закрытая иконками бара) = высота бара в px.",
                    "Цифры подписаны от верхнего края ЭКРАНА. Верх области рисования (ниже отступа системы) = " + off + " px.",
                    "Экран " + w + "x" + (h + off) + ". Линии: каждые 5 px светло-серые, 10 px тёмно-серые, 50 px чёрные."
            };
            float ty = 340 - off;
            for (String line : help) {
                // wrap long lines so nothing is cut off on a narrow screen
                String rest = line;
                while (rest.length() > 0) {
                    int n = boldText.breakText(rest, true, w - 60, null);
                    if (n <= 0) n = rest.length();
                    if (n < rest.length()) {
                        int sp = rest.lastIndexOf(' ', n);
                        if (sp > 0) n = sp + 1;
                    }
                    c.drawText(rest.substring(0, n).trim(), 30, ty, boldText);
                    rest = rest.substring(n);
                    ty += 24;
                }
            }
        }

        private void label(Canvas c, String s, float x, float y, int color) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setTextSize(18);
            p.setFakeBoldText(true);
            float tw = p.measureText(s);
            c.drawRect(x - 3, y - 16, x + tw + 3, y + 4, white);
            p.setColor(color);
            c.drawText(s, x, y, p);
        }
    }
}
