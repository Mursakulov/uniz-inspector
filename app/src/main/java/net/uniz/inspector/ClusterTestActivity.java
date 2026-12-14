package net.uniz.inspector;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.widget.TextView;

/**
 * Inspector's own window, started on the second display by ClusterActivity as a launch test.
 * Closes itself after 10 seconds. No system apps are involved.
 */
public class ClusterTestActivity extends Activity {
    static volatile boolean created;
    static volatile int displayId = -1;
    static volatile String report = "";
    static volatile ClusterTestActivity current;
    private int touches;
    private TextView t;
    private final Handler h = new Handler(Looper.getMainLooper());
    private long start;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        created = true;
        current = this;
        start = System.currentTimeMillis();
        t = new TextView(this);
        t.setBackgroundColor(Color.rgb(0, 40, 90));
        t.setTextColor(Color.WHITE);
        t.setTextSize(22);
        t.setPadding(40, 30, 40, 30);
        setContentView(t);
        final Display d = getWindowManager().getDefaultDisplay();
        displayId = d.getDisplayId();
        update(d);
        t.post(new Runnable() {
            @Override
            public void run() {
                update(d);
            }
        });
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                finish();
            }
        }, 10000);
        tick(d);
    }

    private void tick(final Display d) {
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (isFinishing()) return;
                update(d);
                tick(d);
            }
        }, 1000);
    }

    private void update(Display d) {
        DisplayMetrics m = new DisplayMetrics();
        d.getRealMetrics(m);
        View decor = getWindow().getDecorView();
        int[] loc = new int[2];
        decor.getLocationOnScreen(loc);
        WindowInsets wi = decor.getRootWindowInsets();
        StringBuilder s = new StringBuilder();
        s.append("UniZ Inspector: пробное окно на приборной панели\n\n");
        s.append("Это окно открыто на дисплее #").append(d.getDisplayId()).append(" «").append(d.getName()).append("»\n");
        s.append("Размер дисплея ").append(m.widthPixels).append("x").append(m.heightPixels).append(" px, ").append(m.densityDpi)
                .append(" dpi, ").append(d.getRefreshRate()).append(" Гц\n");
        s.append("Окно: ").append(decor.getWidth()).append("x").append(decor.getHeight()).append(", верх на экране ").append(loc[1])
                .append(", лево ").append(loc[0]).append("\n");
        if (wi != null) {
            s.append("Отступы системы: верх ").append(wi.getSystemWindowInsetTop()).append(", низ ").append(wi.getSystemWindowInsetBottom())
                    .append(", лево ").append(wi.getSystemWindowInsetLeft()).append(", право ").append(wi.getSystemWindowInsetRight()).append("\n");
        }
        s.append("Касаний этого окна: ").append(touches).append(" (если приборка не сенсорная, останется 0)\n");
        long left = 10 - (System.currentTimeMillis() - start) / 1000;
        s.append("\nЗакроется само через ").append(Math.max(0, left)).append(" с. Закрыть сразу: кнопка на главном экране магнитолы.\n");
        t.setText(s);
        report = s.toString();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_DOWN) touches++;
        return super.onTouchEvent(e);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        h.removeCallbacksAndMessages(null);
        if (current == this) current = null;
    }

    static void closeNow() {
        ClusterTestActivity c = current;
        if (c != null) c.finish();
    }
}
