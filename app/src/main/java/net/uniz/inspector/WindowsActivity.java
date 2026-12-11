package net.uniz.inspector;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/** Lists system windows (with their screen bounds) through the accessibility service. */
public class WindowsActivity extends Activity {
    private TextView out;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ScrollView scroll = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 12);
        col.setPadding(pad, Ui.TOP_PAD_PX, pad, pad);
        scroll.addView(col);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.addView(Ui.button(this, "Назад", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        }));
        buttons.addView(Ui.button(this, "Обновить", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                refresh();
            }
        }));
        buttons.addView(Ui.button(this, "Спец. возможности", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                } catch (ActivityNotFoundException e) {
                    out.setText("На этой магнитоле нет экрана специальных возможностей: " + e);
                }
            }
        }));
        col.addView(buttons);

        out = Ui.mono(this, "");
        col.addView(out);
        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private boolean enabledInSettings() {
        try {
            String s = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            return s != null && s.contains(getPackageName());
        } catch (Throwable t) {
            return false;
        }
    }

    private static String typeName(int t) {
        switch (t) {
            case AccessibilityWindowInfo.TYPE_APPLICATION:
                return "приложение";
            case AccessibilityWindowInfo.TYPE_INPUT_METHOD:
                return "клавиатура";
            case AccessibilityWindowInfo.TYPE_SYSTEM:
                return "СИСТЕМА";
            case AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY:
                return "оверлей спец.возм.";
            default:
                return "тип " + t;
        }
    }

    private void refresh() {
        InspectorAccessibilityService svc = InspectorAccessibilityService.instance;
        StringBuilder sb = new StringBuilder();
        sb.append("Служба включена в настройках: ").append(enabledInSettings() ? "да" : "нет")
                .append(", подключена: ").append(svc != null ? "да" : "нет").append("\n");
        if (svc == null) {
            sb.append("\nВключите службу «UniZ Inspector» в специальных возможностях (кнопка выше), ")
                    .append("затем вернитесь сюда и нажмите «Обновить».\n");
            String t = sb.toString();
            out.setText(t);
            Store.windows = t;
            return;
        }
        DisplayMetrics dm = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        sb.append("Экран: ").append(dm.widthPixels).append("x").append(dm.heightPixels).append("\n");
        sb.append("Штатный status_bar_height: ").append(Report.dimenPx(getResources(), "status_bar_height"))
                .append(" px\n\n");
        List<AccessibilityWindowInfo> ws = null;
        try {
            ws = svc.getWindows();
        } catch (Throwable t) {
            sb.append("getWindows() не удалось: ").append(t).append("\n");
        }
        StringBuilder cand = new StringBuilder();
        if (ws != null) {
            sb.append("Окон: ").append(ws.size()).append("\n");
            for (AccessibilityWindowInfo wi : ws) {
                Rect r = new Rect();
                wi.getBoundsInScreen(r);
                String pkg = "?";
                try {
                    AccessibilityNodeInfo root = wi.getRoot();
                    if (root != null) {
                        pkg = String.valueOf(root.getPackageName());
                        root.recycle();
                    }
                } catch (Throwable ignored) {
                }
                CharSequence title = null;
                if (Build.VERSION.SDK_INT >= 24) {
                    try {
                        title = wi.getTitle();
                    } catch (Throwable ignored) {
                    }
                }
                int height = r.height();
                boolean maybeBar = r.top <= 2 && height >= 20 && height <= 200 && r.width() >= dm.widthPixels / 2;
                sb.append("\n#").append(wi.getId()).append(" ").append(typeName(wi.getType()))
                        .append(", слой ").append(wi.getLayer())
                        .append(wi.isActive() ? ", активное" : "")
                        .append(wi.isFocused() ? ", в фокусе" : "").append("\n")
                        .append("   границы: левый ").append(r.left).append(" верх ").append(r.top)
                        .append(" правый ").append(r.right).append(" низ ").append(r.bottom)
                        .append(" (ширина ").append(r.width()).append(", высота ").append(height).append(")\n")
                        .append("   пакет: ").append(pkg);
                if (title != null && title.length() > 0) sb.append(", заголовок: ").append(title);
                sb.append("\n");
                if (maybeBar) {
                    sb.append("   ★ похоже на статус-бар: высота ").append(height).append(" px\n");
                    cand.append("окно #").append(wi.getId()).append(" пакет ").append(pkg)
                            .append(" высота ").append(height).append(" px; ");
                }
                try {
                    wi.recycle();
                } catch (Throwable ignored) {
                }
            }
        }
        sb.append("\nИТОГ: ");
        if (cand.length() > 0) {
            sb.append("кандидаты на статус-бар: ").append(cand).append("\n");
        } else {
            sb.append("окна, похожего на статус-бар (сверху, широкое, высотой 20..200 px), не найдено. ")
                    .append("Скорее всего, бар магнитолы не виден через спец. возможности как отдельное окно.\n");
        }
        String t = sb.toString();
        out.setText(t);
        Store.windows = t;
    }
}
