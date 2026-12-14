package net.uniz.inspector;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.util.List;

/** Full-screen window with immersive sticky flags; logs when the status bar hides/shows. */
public class BarHideTestActivity extends Activity {
    private static BarHideTestActivity current;

    private final Handler handler = new Handler();
    private final StringBuilder log = new StringBuilder();
    private TextView view;
    private long t0;
    private String lastBar = "";
    private int lastInset = Integer.MIN_VALUE;
    private int lastFlag = Integer.MIN_VALUE;

    static void closeNow() {
        if (current != null) {
            current.finish();
            current = null;
        }
    }

    private void line(String s) {
        long sec = (SystemClock.elapsedRealtime() - t0) / 100;
        log.append(sec / 10).append('.').append(sec % 10).append(" с: ").append(s).append("\n");
        view.setText(log.toString());
        Store.bar = "=== тест скрытия статус-бара ===\n" + log;
    }

    private void apply() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        current = this;
        t0 = SystemClock.elapsedRealtime();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.WHITE);
        view = new TextView(this);
        view.setTextColor(Color.BLACK);
        view.setTextSize(14);
        view.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12));
        root.addView(view);
        setContentView(root);
        line("Тест открыт, статус-бар запрошен скрытым.");
        apply();
        final View decor = getWindow().getDecorView();
        decor.setOnSystemUiVisibilityChangeListener(new View.OnSystemUiVisibilityChangeListener() {
            @Override
            public void onSystemUiVisibilityChange(int vis) {
                int f = (vis & View.SYSTEM_UI_FLAG_FULLSCREEN) == 0 ? 0 : 1;
                if (f != lastFlag) {
                    lastFlag = f;
                    line(f == 0 ? "Система сообщает: статус-бар ПОКАЗАН." : "Система сообщает: статус-бар СКРЫТ.");
                }
            }
        });
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets in) {
                int top = in.getSystemWindowInsetTop();
                if (top != lastInset) {
                    lastInset = top;
                    line("Верхний отступ окна: " + top + " px.");
                }
                return in;
            }
        });
        handler.postDelayed(poll, 500);
    }

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            String s = bars();
            if (!s.equals(lastBar)) {
                lastBar = s;
                line(s);
            }
            handler.postDelayed(this, 700);
        }
    };

    private String bars() {
        InspectorAccessibilityService svc = InspectorAccessibilityService.instance;
        if (svc == null) return "Служба окон выключена, окно бара не проверено.";
        StringBuilder sb = new StringBuilder();
        try {
            List<AccessibilityWindowInfo> ws = svc.getWindows();
            int w = getResources().getDisplayMetrics().widthPixels;
            if (ws != null) {
                for (AccessibilityWindowInfo wi : ws) {
                    Rect r = new Rect();
                    wi.getBoundsInScreen(r);
                    if (r.top <= 2 && r.height() >= 20 && r.height() <= 200 && r.width() < w + 1
                            && wi.getType() == AccessibilityWindowInfo.TYPE_SYSTEM) {
                        if (sb.length() > 0) sb.append("; ");
                        sb.append("#").append(wi.getId()).append(" левый ").append(r.left)
                                .append(" правый ").append(r.right).append(" высота ").append(r.height());
                    }
                }
            }
        } catch (Throwable t) {
            return "Окна прочитать не удалось: " + t;
        }
        return sb.length() == 0 ? "Окно бара по данным службы окон: нет."
                : "Окно бара по данным службы окон: есть, " + sb + ".";
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) apply();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(poll);
        if (current == this) current = null;
        super.onDestroy();
    }
}
