package net.uniz.inspector;

import android.app.Activity;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Environment;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;

/** Screen 9: copy the installed APK (base + split APKs) of selected system packages into
 * Download/UniZInspector/apks/, so they can be pulled off the head unit (e.g. via PhoneDrop) and
 * analysed at home. Read-only: only copies files already on the device, nothing is downloaded,
 * nothing on the device is changed. */
public class ExportApkActivity extends Activity {
    private static final String[] CANDIDATES = {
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

    private LinearLayout col;
    private TextView note;
    private TextView log;
    private final java.util.Map<String, CheckBox> boxes = new java.util.LinkedHashMap<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView scroll = new ScrollView(this);
        col = new LinearLayout(this);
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
            boolean all = true;

            @Override
            public void onClick(View v) {
                all = !all;
                for (CheckBox c : boxes.values()) c.setChecked(all);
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
        intro.setText("Копирует установленный APK отмеченных пакетов (как он есть в системе) в "
                + "Загрузки/UniZInspector/apks. Ничего не скачивается и не меняется — только чтение "
                + "уже установленных файлов. Пакетов, которых нет на этой магнитоле, в списке не будет.");
        col.addView(intro);

        note = new TextView(this);
        note.setTextSize(15);
        col.addView(note);

        PackageManager pm = getPackageManager();
        for (String pkg : CANDIDATES) {
            boolean present;
            try {
                pm.getApplicationInfo(pkg, 0);
                present = true;
            } catch (Throwable t) {
                present = false;
            }
            CheckBox cb = new CheckBox(this);
            cb.setText(pkg + (present ? "" : "  (нет на этом устройстве)"));
            cb.setChecked(present);
            cb.setEnabled(present);
            col.addView(cb);
            boxes.put(pkg, cb);
        }

        log = Ui.monoPlain(this, "");
        col.addView(log);
        setContentView(scroll);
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
        for (java.util.Map.Entry<String, CheckBox> e : boxes.entrySet()) {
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
