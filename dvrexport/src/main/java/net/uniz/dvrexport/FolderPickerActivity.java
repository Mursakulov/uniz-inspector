package net.uniz.dvrexport;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Свой мини-проводник по папкам — системный SAF-пикер на этой магнитоле бросает на домашний
 * экран (см. docs/DVREXPORT-SPEC.md, раздел "Сохранить"), поэтому папку назначения пользователь
 * выбирает здесь, в момент нажатия "Сохранить", а не заранее одной строкой над списком.
 */
public class FolderPickerActivity extends Activity {
    public static final String EXTRA_RESULT_PATH = "result_path";

    private final List<File> roots = new ArrayList<>();
    private File current; // null => показываем список корней (внутр. память / флешки)
    private TextView pathLabel;
    private ListView listView;
    private Button hereButton;
    private List<File> shownDirs;
    private boolean atRootList = true;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        T.init(this);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(12);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText(T.t("Куда сохранить?", "Hara saxlansın?", "Where to save?"));
        title.setTextSize(18);
        root.addView(title);

        pathLabel = new TextView(this);
        pathLabel.setTextSize(13);
        pathLabel.setTextColor(Color.DKGRAY);
        pathLabel.setPadding(0, dp(4), 0, dp(8));
        root.addView(pathLabel);

        listView = new ListView(this);
        root.addView(listView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setPadding(0, dp(8), 0, 0);

        hereButton = new Button(this);
        hereButton.setText(T.t("Сохранить сюда", "Buraya saxla", "Save here"));
        hereButton.setAllCaps(false);
        hereButton.setEnabled(false);
        hereButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (current == null) return;
                if (!current.exists() && !current.mkdirs()) {
                    Toast.makeText(FolderPickerActivity.this, T.t("Не удалось создать папку", "Qovluq yaradıla bilmədi", "Could not create the folder"), Toast.LENGTH_LONG).show();
                    return;
                }
                Intent data = new Intent();
                data.putExtra(EXTRA_RESULT_PATH, current.getAbsolutePath());
                setResult(RESULT_OK, data);
                finish();
            }
        });
        buttons.addView(hereButton, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button cancel = new Button(this);
        cancel.setText(T.t("Отмена", "Ləğv et", "Cancel"));
        cancel.setAllCaps(false);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setResult(RESULT_CANCELED);
                finish();
            }
        });
        buttons.addView(cancel);
        root.addView(buttons);

        setContentView(root);
        TopInset.apply(root);

        buildRoots();
        showRootList();

        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                onEntryClicked(position);
            }
        });
    }

    /**
     * Было (баг, тест в машине 23.12, b103): стартовым "корнем" жёстко задавался
     * Environment.getExternalStoragePublicDirectory(DIRECTORY_DOWNLOADS) — пользователю сразу
     * показывали подпапку Download, а не корень накопителя, и флешка не находилась вовсе (поиск
     * шёл только через StorageManager.getStorageVolumes() + приватный StorageVolume.getPath()
     * через рефлексию — на этой кастомной прошивке Android 9 это либо тихо падает, либо не видит
     * смонтированную флешку).
     *
     * Требование Ceyhun: максимально широкий доступ ко всей файловой системе устройства, включая
     * любые подключённые накопители, без искусственных ограничений на стартовую точку. Основной
     * механизм теперь — getExternalFilesDirs(null): этот системный метод даёт app-specific папку
     * приложения НА КАЖДОМ смонтированном томе (внутренняя память + любая флешка/SD), не требуя
     * вообще никаких доп. разрешений, и на Android 9 (в отличие от StorageVolume.getPath())
     * работает надёжно даже на нестандартных прошивках. Поднимаемся от
     * ".../<корень_тома>/Android/data/<package>/files" на 4 уровня вверх — получаем настоящий
     * корень тома. Старый путь через StorageManager/StorageVolume оставлен как дополнительная
     * попытка (вдруг добавит том, которого нет в getExternalFilesDirs на какой-то прошивке).
     */
    private void buildRoots() {
        roots.clear();
        Set<String> seen = new HashSet<>();

        File[] filesDirs = getExternalFilesDirs(null);
        if (filesDirs != null) {
            for (File fd : filesDirs) {
                File volumeRoot = volumeRootFromAppFilesDir(fd);
                if (volumeRoot != null && volumeRoot.exists()
                        && seen.add(volumeRoot.getAbsolutePath())) {
                    roots.add(volumeRoot);
                }
            }
        }

        if (Build.VERSION.SDK_INT >= 24) {
            try {
                StorageManager sm = (StorageManager) getSystemService(Context.STORAGE_SERVICE);
                for (StorageVolume v : sm.getStorageVolumes()) {
                    try {
                        Object o = StorageVolume.class.getMethod("getPath").invoke(v);
                        if (o == null) continue;
                        File f = new File(o.toString());
                        if (f.exists() && seen.add(f.getAbsolutePath())) roots.add(f);
                    } catch (Throwable ignore) {
                    }
                }
            } catch (Throwable ignore) {
            }
        }

        // Совсем крайний случай (ни один из способов выше ничего не нашёл) — хотя бы основная
        // внутренняя память, чтобы проводник не остался полностью пустым.
        if (roots.isEmpty()) {
            File primary = Environment.getExternalStorageDirectory();
            if (primary != null) roots.add(primary);
        }
    }

    /** ".../<корень_тома>/Android/data/<package>/files" -> "<корень_тома>" (4 уровня вверх). */
    private static File volumeRootFromAppFilesDir(File filesDir) {
        File f = filesDir;
        for (int i = 0; i < 4 && f != null; i++) f = f.getParentFile();
        return f;
    }

    private void showRootList() {
        atRootList = true;
        current = null;
        hereButton.setEnabled(false);
        pathLabel.setText(T.t("Выберите внутреннюю память или флешку", "Daxili yaddaşı və ya fleş kartı seçin", "Choose internal storage or a flash drive"));
        File primary = Environment.getExternalStorageDirectory();
        List<String> labels = new ArrayList<>();
        for (File r : roots) {
            boolean isPrimary = primary != null && r.getAbsolutePath().equals(primary.getAbsolutePath());
            labels.add(String.format(isPrimary
                    ? T.t("\uD83D\uDCF1 Внутр. память: %1$s", "\uD83D\uDCF1 Daxili yaddaş: %1$s",
                            "\uD83D\uDCF1 Internal storage: %1$s")
                    : T.t("\uD83D\uDD0C Флешка: %1$s", "\uD83D\uDD0C Xarici yaddaş: %1$s",
                            "\uD83D\uDD0C Flash drive: %1$s"), r.getAbsolutePath()));
        }
        listView.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, labels));
    }

    private void showDir(File dir) {
        atRootList = false;
        current = dir;
        hereButton.setEnabled(true);
        pathLabel.setText(dir.getAbsolutePath());

        shownDirs = new ArrayList<>();
        File[] kids = dir.listFiles();
        if (kids != null) {
            for (File k : kids) if (k.isDirectory() && !k.getName().startsWith(".")) shownDirs.add(k);
        }
        Collections.sort(shownDirs, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });

        List<String> labels = new ArrayList<>();
        labels.add(T.t("\u2B06\uFE0F .. (назад)", "\u2B06\uFE0F .. (geriyə)", "\u2B06\uFE0F .. (back)"));
        for (File k : shownDirs) labels.add("\uD83D\uDCC1 " + k.getName());
        listView.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, labels));
    }

    private void onEntryClicked(int position) {
        if (atRootList) {
            showDir(roots.get(position));
            return;
        }
        if (position == 0) {
            // ".." — назад: если текущая папка сама является одним из корней, уходим к списку корней
            if (roots.contains(current)) {
                showRootList();
            } else {
                File parent = current.getParentFile();
                if (parent == null) showRootList();
                else showDir(parent);
            }
            return;
        }
        File kid = shownDirs.get(position - 1);
        showDir(kid);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
