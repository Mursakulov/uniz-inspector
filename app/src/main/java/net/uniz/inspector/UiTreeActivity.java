package net.uniz.inspector;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/** Screen "Запись интерфейса": records the element tree of the DVR app, the OEM file manager and the cluster app. */
public class UiTreeActivity extends Activity {
    private TextView body;
    private TextView note;
    private TextView status;
    private Button recBtn;
    private EditText filterBox;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean alive;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 12);
        col.setPadding(pad, Ui.TOP_PAD_PX, pad, pad);

        LinearLayout r1 = new LinearLayout(this);
        r1.setOrientation(LinearLayout.HORIZONTAL);
        r1.addView(Ui.button(this, "Назад", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        }));
        recBtn = Ui.button(this, "", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                InspectorAccessibilityService.filter = filterBox.getText().toString().trim();
                InspectorAccessibilityService.recording = !InspectorAccessibilityService.recording;
                refresh();
            }
        });
        r1.addView(recBtn);
        r1.addView(Ui.button(this, "Снять сейчас", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                InspectorAccessibilityService.filter = filterBox.getText().toString().trim();
                boolean was = InspectorAccessibilityService.recording;
                InspectorAccessibilityService.recording = true;
                int n = InspectorAccessibilityService.captureNow("кнопка «Снять сейчас»");
                InspectorAccessibilityService.recording = was;
                note.setText("Новых снимков: " + n + " (снимок не добавляется, если такой экран уже записан).");
                refresh();
            }
        }));
        r1.addView(Ui.button(this, "Очистить", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                InspectorAccessibilityService.clear();
                refresh();
            }
        }));
        r1.addView(Ui.button(this, "Спец. возможности", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                } catch (ActivityNotFoundException e) {
                    note.setText("На этой магнитоле нет экрана специальных возможностей: " + e);
                }
            }
        }));
        col.addView(r1);

        LinearLayout r2 = new LinearLayout(this);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        r2.addView(Ui.button(this, "Открыть регистратор", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openApp("com.chinatsp.dvrcamera", "DVRMainActivity");
            }
        }));
        r2.addView(Ui.button(this, "Открыть штатный файловый менеджер", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openApp("com.chinatsp.filemanager", "MainActivity");
            }
        }));
        col.addView(r2);

        LinearLayout r3 = new LinearLayout(this);
        r3.setOrientation(LinearLayout.HORIZONTAL);
        TextView l = new TextView(this);
        l.setText("Какие приложения записывать (через запятую, пусто = любые): ");
        l.setTextSize(14);
        r3.addView(l);
        filterBox = new EditText(this);
        filterBox.setSingleLine(true);
        filterBox.setTextSize(14);
        filterBox.setText(InspectorAccessibilityService.filter);
        r3.addView(filterBox, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(r3);

        status = new TextView(this);
        status.setTextSize(15);
        col.addView(status);
        note = new TextView(this);
        note.setTextSize(15);
        col.addView(note);
        Actions.addRow(this, col, "uitree", new Actions.Src() {
            @Override
            public String get() {
                return InspectorAccessibilityService.recorded();
            }
        }, note);

        ScrollView sv = new ScrollView(this);
        body = Ui.mono(this, "");
        sv.addView(body);
        col.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(col);
    }

    @Override
    protected void onResume() {
        super.onResume();
        alive = true;
        refresh();
        loop();
    }

    @Override
    protected void onPause() {
        super.onPause();
        alive = false;
    }

    private void loop() {
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!alive) return;
                refresh();
                loop();
            }
        }, 1500);
    }

    private void refresh() {
        boolean rec = InspectorAccessibilityService.recording;
        recBtn.setText(rec ? "■ Запись ВКЛ (нажмите, чтобы выключить)" : "● Включить запись");
        boolean connected = InspectorAccessibilityService.instance != null;
        status.setText("Служба «UniZ Inspector» подключена: " + (connected ? "да" : "НЕТ: включите её в спец. возможностях (кнопка выше)")
                + ". Порядок: включить запись → «Открыть регистратор» → пройти по экранам и разделам, куда ведут ролики и карта → "
                + "вернуться сюда → «Сохранить в файл».");
        body.setText(Privacy.scrub(InspectorAccessibilityService.recorded()));
    }

    private void openApp(String pkg, String shortCls) {
        PackageManager pm = getPackageManager();
        Intent i = pm.getLaunchIntentForPackage(pkg);
        if (i == null) {
            List<String> acts = Finder.exportedActivities(pm, pkg);
            for (String a : acts) {
                if (a.endsWith("." + shortCls) || a.equals(shortCls)) {
                    i = new Intent().setClassName(pkg, a);
                    break;
                }
            }
            if (i == null && !acts.isEmpty()) i = new Intent().setClassName(pkg, acts.get(0));
        }
        if (i == null) {
            note.setText("Не нашёл способ открыть " + pkg);
            return;
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
            note.setText("Открыл " + pkg + ". Когда закончите, вернитесь в Inspector.");
        } catch (Throwable t) {
            note.setText("Не открылось: " + t);
        }
    }
}
