package net.uniz.inspector;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.Presentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Screen "Приборная панель": everything about the second display and three safe tests.
 * The tests use only Inspector's own windows: a ruler/grid and a trial window. No system app is started on the cluster.
 */
public class ClusterActivity extends Activity {
    private final StringBuilder log = new StringBuilder();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView body;
    private TextView note;
    private static Presentation pres;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 12);
        col.setPadding(pad, Ui.TOP_PAD_PX, pad, pad);

        ViewGroup r1 = new Flow(this);
        r1.addView(Ui.button(this, "Назад", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        }));
        r1.addView(Ui.button(this, "Дисплеи подробно", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                StringBuilder s = new StringBuilder();
                try {
                    Cluster.displaysDeep(ClusterActivity.this, s);
                } catch (Throwable t) {
                    s.append("ошибка: ").append(t).append("\n");
                }
                add("ДИСПЛЕИ ПОДРОБНО", s.toString());
            }
        }));
        r1.addView(Ui.button(this, "Приложение приборки", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                StringBuilder s = new StringBuilder();
                try {
                    Cluster.dashboard(ClusterActivity.this, s);
                } catch (Throwable t) {
                    s.append("ошибка: ").append(t).append("\n");
                }
                add("ПРИБОРНАЯ ПАНЕЛЬ: com.chinatsp.dashboard и key_meter_page_state", s.toString());
            }
        }));
        col.addView(r1);

        ViewGroup r2 = new Flow(this);
        r2.addView(Ui.button(this, "Линейка и сетка на дисплей #1 (30 с)", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showRuler();
            }
        }));
        r2.addView(Ui.button(this, "Пробное окно Inspector на дисплей #1 (10 с)", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launchTest();
            }
        }));
        r2.addView(Ui.button(this, "■ Закрыть всё на приборке", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeAll();
                note.setText("Закрыто.");
            }
        }));
        col.addView(r2);

        note = new TextView(this);
        note.setTextSize(15);
        col.addView(note);
        Actions.addRow(this, col, "cluster", new Actions.Src() {
            @Override
            public String get() {
                return log.toString();
            }
        }, note);

        ScrollView sv = new ScrollView(this);
        body = Ui.mono(this, "Здесь результаты. Тесты используют только окна самого Inspector, штатные приложения не запускаются.");
        sv.addView(body);
        col.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(col);
    }

    private void add(String title, String text) {
        log.append("\n=== ").append(title).append(" ===\n").append(text).append("\n");
        Store.cluster = log.toString();
        body.setText(Privacy.scrub(log.toString()));
    }

    private String now() {
        return new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
    }

    private void closeAll() {
        try {
            if (pres != null) pres.dismiss();
        } catch (Throwable ignore) {
        }
        pres = null;
        ClusterTestActivity.closeNow();
    }

    // ---------------------------------------------------------------- ruler + grid on the second display

    private void showRuler() {
        Display d = Cluster.second(this);
        if (d == null) {
            add("ЛИНЕЙКА НА ПРИБОРКЕ", now() + " второго дисплея нет, вывод некуда.\n");
            return;
        }
        closeAll();
        try {
            pres = new Presentation(this, d);
            pres.setContentView(new GridView(pres.getContext(), d));
            pres.show();
            add("ЛИНЕЙКА НА ПРИБОРКЕ", now() + " окно запрошено на дисплее #" + d.getDisplayId() + " «" + d.getName()
                    + "» (система приняла запрос без ошибки — это не значит, что картинка физически видна на экране, проверяется фотографией),"
                    + " закроется через 30 с (или кнопкой «Закрыть всё на приборке»).\n"
                    + "Сфотографируйте приборную панель: видны сетка, углы, круг, шкала 100 мм и цветные полосы.\n");
            final Presentation mine = pres;
            ui.postDelayed(new Runnable() {
                @Override
                public void run() {
                    try {
                        mine.dismiss();
                    } catch (Throwable ignore) {
                    }
                    if (pres == mine) pres = null;
                }
            }, 30000);
        } catch (Throwable t) {
            pres = null;
            add("ЛИНЕЙКА НА ПРИБОРКЕ", now() + " не получилось: " + t.getClass().getSimpleName() + ": " + t.getMessage() + "\n");
        }
    }

    // ---------------------------------------------------------------- trial launch of Inspector's own window

    private void launchTest() {
        final Display d = Cluster.second(this);
        if (d == null) {
            add("ПРОБНЫЙ ЗАПУСК ОКНА", now() + " второго дисплея нет.\n");
            return;
        }
        closeAll();
        ClusterTestActivity.created = false;
        ClusterTestActivity.displayId = -1;
        final StringBuilder s = new StringBuilder();
        s.append(now()).append(" запуск окна Inspector на дисплее #").append(d.getDisplayId()).append(" через ActivityOptions.setLaunchDisplayId\n");
        try {
            if (Build.VERSION.SDK_INT < 26) throw new IllegalStateException("нужен Android 8+");
            ActivityOptions o = ActivityOptions.makeBasic();
            o.setLaunchDisplayId(d.getDisplayId());
            Intent i = new Intent(this, ClusterTestActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
            startActivity(i, o.toBundle());
            s.append("startActivity прошёл без исключения.\n");
        } catch (Throwable t) {
            s.append("ОШИБКА запуска: ").append(t.getClass().getSimpleName()).append(": ").append(t.getMessage()).append("\n");
            add("ПРОБНЫЙ ЗАПУСК ОКНА", s.toString());
            return;
        }
        add("ПРОБНЫЙ ЗАПУСК ОКНА", s.toString());
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                StringBuilder r = new StringBuilder();
                r.append(now()).append(" проверка через 3 с: ");
                if (!ClusterTestActivity.created) {
                    r.append("окно НЕ появилось (прошивка не пустила или перенесла запуск).\n");
                } else {
                    r.append("окно создано, оно работает на дисплее #").append(ClusterTestActivity.displayId)
                            .append(ClusterTestActivity.displayId == d.getDisplayId() ? " (это нужный дисплей: путь 1 работает)\n"
                                    : " (НЕ на целевом дисплее #" + d.getDisplayId() + ": система перенесла окно)\n");
                    r.append(ClusterTestActivity.report).append("\n");
                }
                add("ПРОБНЫЙ ЗАПУСК ОКНА: итог", r.toString());
            }
        }, 3000);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        closeAll();
    }

    // ---------------------------------------------------------------- the grid drawn on the second display

    private static final class GridView extends View {
        private final Display d;
        private final Paint p = new Paint();
        private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final long t0 = System.currentTimeMillis();

        GridView(Context c, Display d) {
            super(c);
            this.d = d;
            tp.setTextSize(22);
            tp.setColor(Color.BLACK);
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth();
            int h = getHeight();
            DisplayMetrics m = new DisplayMetrics();
            d.getRealMetrics(m);
            c.drawColor(Color.WHITE);

            p.setStrokeWidth(1);
            for (int x = 0; x <= w; x += 10) {
                p.setColor(x % 100 == 0 ? Color.BLACK : x % 50 == 0 ? Color.rgb(90, 90, 90) : Color.rgb(205, 205, 205));
                c.drawLine(x, 0, x, h, p);
            }
            for (int y = 0; y <= h; y += 10) {
                p.setColor(y % 100 == 0 ? Color.BLACK : y % 50 == 0 ? Color.rgb(90, 90, 90) : Color.rgb(205, 205, 205));
                c.drawLine(0, y, w, y, p);
            }
            tp.setTextSize(20);
            tp.setColor(Color.BLACK);
            for (int x = 100; x < w; x += 100) c.drawText(String.valueOf(x), x + 3, 22, tp);
            for (int y = 100; y < h; y += 100) c.drawText(String.valueOf(y), 6, y - 4, tp);

            p.setStrokeWidth(2);
            p.setColor(Color.rgb(160, 160, 160));
            c.drawLine(0, 0, w, h, p);
            c.drawLine(0, h, w, 0, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(3);
            p.setColor(Color.RED);
            c.drawRect(1, 1, w - 2, h - 2, p);
            c.drawCircle(w / 2f, h / 2f, Math.min(w, h) / 2f - 30, p);
            c.drawCircle(w / 2f, h / 2f, 100, p);
            p.setStyle(Paint.Style.FILL);

            int[] cols = {Color.RED, Color.rgb(0, 160, 0), Color.BLUE, Color.rgb(230, 200, 0)};
            String[] names = {"ЛВ", "ПВ", "ЛН", "ПН"};
            int sz = 64;
            int[][] pos = {{0, 0}, {w - sz, 0}, {0, h - sz}, {w - sz, h - sz}};
            for (int i = 0; i < 4; i++) {
                p.setColor(cols[i]);
                c.drawRect(pos[i][0], pos[i][1], pos[i][0] + sz, pos[i][1] + sz, p);
                tp.setColor(Color.WHITE);
                tp.setTextSize(24);
                c.drawText(names[i], pos[i][0] + 8, pos[i][1] + 40, tp);
            }

            float pxPerMm = m.xdpi > 0 ? m.xdpi / 25.4f : m.densityDpi / 25.4f;
            float y0 = h * 0.74f;
            float x0 = 120;
            p.setColor(Color.BLACK);
            p.setStrokeWidth(4);
            c.drawLine(x0, y0, x0 + 100 * pxPerMm, y0, p);
            for (int mm = 0; mm <= 100; mm += 10) {
                float x = x0 + mm * pxPerMm;
                c.drawLine(x, y0 - (mm % 50 == 0 ? 26 : 14), x, y0 + (mm % 50 == 0 ? 26 : 14), p);
            }
            tp.setColor(Color.BLACK);
            tp.setTextSize(24);
            c.drawText("Эта линия = 100 мм по настройке экрана (" + String.format(Locale.US, "%.2f", pxPerMm) + " px/мм). Приложите линейку и сравните.",
                    x0, y0 + 56, tp);
            float vy = h * 0.2f;
            c.drawLine(w - 120, vy, w - 120, vy + 50 * pxPerMm, p);
            c.drawText("50 мм", w - 215, vy + 50 * pxPerMm / 2, tp);

            int bw = (w - 400) / 8;
            int by = h - 150;
            int[] strip = {Color.RED, Color.GREEN, Color.BLUE, Color.CYAN, Color.MAGENTA, Color.YELLOW, Color.BLACK, Color.WHITE};
            for (int i = 0; i < 8; i++) {
                p.setColor(strip[i]);
                c.drawRect(200 + i * bw, by, 200 + (i + 1) * bw, by + 40, p);
            }
            for (int i = 0; i < 16; i++) {
                int g = i * 17;
                p.setColor(Color.rgb(g, g, g));
                c.drawRect(200 + i * (w - 400) / 16f, by + 50, 200 + (i + 1) * (w - 400) / 16f, by + 90, p);
            }
            p.setColor(Color.BLACK);
            p.setStyle(Paint.Style.STROKE);
            c.drawRect(200, by, w - 200, by + 90, p);
            p.setStyle(Paint.Style.FILL);

            long left = Math.max(0, 30 - (System.currentTimeMillis() - t0) / 1000);
            tp.setColor(Color.BLACK);
            tp.setTextSize(30);
            c.drawText("UniZ Inspector: линейка на дисплее #" + d.getDisplayId() + " «" + d.getName() + "»", 120, h * 0.34f, tp);
            tp.setTextSize(24);
            c.drawText("Размер " + w + "x" + h + " px, плотность " + m.densityDpi + " dpi, " + d.getRefreshRate() + " Гц. Закроется через " + left + " с.",
                    120, h * 0.34f + 34, tp);
            c.drawText("Если срезаны края: видны ли красная рамка, все 4 цветных угла (ЛВ/ПВ/ЛН/ПН), круг целиком?", 120, h * 0.34f + 66, tp);
            postInvalidateDelayed(1000);
        }
    }
}
