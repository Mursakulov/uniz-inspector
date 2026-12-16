package net.uniz.inspector;

import android.app.Activity;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Environment;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Screen 9: copy the installed APK (base + split APKs) of selected packages into
 * Download/UniZInspector/apks/, so they can be pulled off the head unit (e.g. via PhoneDrop) and
 * analysed at home. Read-only: only copies files already on the device, nothing is downloaded,
 * nothing on the device is changed. Lists every installed package (full scan, not a fixed list);
 * packages previously picked out by hand come pre-checked, everything else starts unchecked. */
public class ExportApkActivity extends Activity {
    /** Pre-checked by default (previously hand-picked candidates); every other installed package
     * is also listed, just unchecked. */
    private static final String[] PRECHECKED = {
            "com.chinatsp.dvrcamera",
            "com.chinatsp.media.scan",
            "com.oushang.uploadservice",
            "com.changan.oushangCos1",
            "com.chinatsp.filemanager",
            "com.chinatsp.launcher",
            "com.android.systemui",
            "com.chinatsp.settings",
            "com.chinatsp.dashboard",
            "cn.loopon.app.navi",
            "cn.loopon.app.server",
            "cn.loopon.app.travel",
            "com.chinatsp.automate",
            "com.chinatsp.customscene",
            "com.chinatsp.drivercenter",
            "com.oushang.weather",
    };

    private LinearLayout listCol;
    private TextView note;
    private TextView log;
    private TextView countTV;
    private final Map<String, CheckBox> boxes = new LinkedHashMap<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView scroll = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 12);
        col.setPadding(pad, Ui.TOP_PAD_PX, pad, pad);
        scroll.addView(col);

        android.view.ViewGroup r1 = new Flow(this);
        r1.addView(Ui.button(this, "Назад", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        }));
        r1.addView(Ui.button(this, "Все / ни одного", new View.OnClickListener() {
            boolean all = false;

            @Override
            public void onClick(View v) {
                all = !all;
                for (CheckBox c : boxes.values()) if (c.getVisibility() == View.VISIBLE) c.setChecked(all);
            }
        }));
        r1.addView(Ui.button(this, "Как при сборке", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                java.util.Set<String> pre = new java.util.HashSet<>(java.util.Arrays.asList(PRECHECKED));
                for (Map.Entry<String, CheckBox> e : boxes.entrySet()) {
                    e.getValue().setChecked(pre.contains(e.getKey()));
                }
            }
        }));
        r1.addView(Ui.button(this, "Экспортировать отмеченные", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                exportSelected();
            }
        }));
        col.addView(r1);

        TextView intro = new TextView(this);
        intro.setTextSize(15);
        intro.setText("Полный список установленных пакетов этого устройства. Копирует APK (base + split, "
                + "если есть) отмеченных в Загрузки/UniZInspector/apks — только чтение уже установленных "
                + "файлов, ничего не скачивается и не меняется. Предыдущий короткий список предотмечен "
                + "(кнопка «Как при сборке» возвращает именно его), остальное — на твой выбор.");
        col.addView(intro);

        EditText filter = new EditText(this);
        filter.setHint("Фильтр по имени пакета…");
        col.addView(filter);

        note = new TextView(this);
        note.setTextSize(15);
        col.addView(note);

        countTV = new TextView(this);
        countTV.setTextSize(13);
        col.addView(countTV);

        listCol = new LinearLayout(this);
        listCol.setOrientation(LinearLayout.VERTICAL);
        col.addView(listCol);

        log = Ui.monoPlain(this, "");
        col.addView(log);
        setContentView(scroll);

        buildList();

        filter.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int st, int c, int a) {
            }

            @Override
            public void onTextChanged(CharSequence s, int st, int b2, int c) {
                applyFilter(s.toString().trim().toLowerCase(java.util.Locale.US));
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
    }

    private void buildList() {
        java.util.Set<String> pre = new java.util.HashSet<>(java.util.Arrays.asList(PRECHECKED));
        PackageManager pm = getPackageManager();
        List<ApplicationInfo> apps;
        try {
            apps = pm.getInstalledApplications(0);
        } catch (Throwable t) {
            note.setText("Не удалось получить список пакетов: " + t);
            apps = new ArrayList<>();
        }
        List<String> names = new ArrayList<>();
        for (ApplicationInfo ai : apps) names.add(ai.packageName);
        Collections.sort(names);
        for (String pkg : names) {
            CheckBox cb = new CheckBox(this);
            cb.setText(pkg);
            cb.setChecked(pre.contains(pkg));
            listCol.addView(cb);
            boxes.put(pkg, cb);
        }
        countTV.setText("Всего пакетов на устройстве: " + names.size());
    }

    private void applyFilter(String q) {
        int shown = 0;
        for (Map.Entry<String, CheckBox> e : boxes.entrySet()) {
            boolean match = q.isEmpty() || e.getKey().toLowerCase(java.util.Locale.US).contains(q);
            e.getValue().setVisibility(match ? View.VISIBLE : View.GONE);
            if (match) shown++;
        }
        countTV.setText("Показано: " + shown + " из " + boxes.size());
    }

    private void exportSelected() {
        PackageManager pm = getPackageManager();
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "UniZInspector/apks");
        StringBuilder sb = new StringBuilder();
        if (!dir.exists() && !dir.mkdirs()) {
            note.setText("Не удалось создать папку " + dir);
            return;
        }
        int ok = 0, fail = 0;
        for (Map.Entry<String, CheckBox> e : boxes.entrySet()) {
            if (!e.getValue().isChecked()) continue;
            String pkg = e.getKey();
            try {
                ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                int n = copyOne(ai.sourceDir, new File(dir, pkg + ".apk"));
                sb.append(pkg).append(": base.apk — ").append(n).append(" байт\n");
                ok++;
                if (ai.splitSourceDirs != null) {
                    for (int i = 0; i < ai.splitSourceDirs.length; i++) {
                        int n2 = copyOne(ai.splitSourceDirs[i], new File(dir, pkg + "_split" + i + ".apk"));
                        sb.append(pkg).append(": split").append(i).append(".apk — ").append(n2).append(" байт\n");
                    }
                }
            } catch (Throwable t) {
                sb.append(pkg).append(": ошибка — ").append(t).append("\n");
                fail++;
            }
        }
        sb.append("\nГотово. Успешно: ").append(ok).append(", с ошибкой: ").append(fail)
                .append("\nПапка: ").append(dir.getAbsolutePath());
        note.setText("Готово: " + ok + " успешно, " + fail + " с ошибкой. Папка: " + dir.getAbsolutePath());
        log.setText(sb.toString());
    }

    private int copyOne(String src, File dst) throws Exception {
        FileInputStream in = new FileInputStream(src);
        FileOutputStream out = new FileOutputStream(dst);
        byte[] buf = new byte[65536];
        int total = 0, n;
        try {
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                total += n;
            }
        } finally {
            in.close();
            out.close();
        }
        return total;
    }
}
