package net.uniz.inspector;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.text.format.DateFormat;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * Цель A: список роликов/фото регистратора и их скачивание на магнитолу (внутренняя память или
 * воткнутая флешка). Отправка на телефон сюда не входит — это отдельный, не обязательный шаг
 * поверх уже скачанного файла (например, через PhoneDrop).
 * <p>
 * Протокол — DvrClient, прочитан из собственного кода com.chinatsp.dvrcamera, без авторизации.
 * Не проверено на реальном устройстве: см. комментарий в DvrClient.
 */
public class DvrActivity extends Activity {
    private static final int REQ_WRITE = 9;

    private LinearLayout destRow;
    private LinearLayout fileList;
    private TextView status;
    private File selectedDest;
    private final List<File> destinations = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Actions.askStorage(this, REQ_WRITE);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 12);
        col.setPadding(pad, Ui.TOP_PAD_PX, pad, pad);

        ViewGroup top = new Flow(this);
        top.addView(Ui.button(this, "Назад", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        }));
        for (final int dirType : DvrClient.allDirTypes()) {
            top.addView(Ui.button(this, DvrClient.dirTypeName(dirType), new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    load(new int[]{dirType});
                }
            }));
        }
        top.addView(Ui.button(this, "Всё сразу", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                load(DvrClient.allDirTypes());
            }
        }));
        col.addView(top);

        TextView destLabel = new TextView(this);
        destLabel.setText("Куда сохранять:");
        destLabel.setTextSize(14);
        col.addView(destLabel);

        HorizontalScrollView destScroll = new HorizontalScrollView(this);
        destRow = new LinearLayout(this);
        destRow.setOrientation(LinearLayout.HORIZONTAL);
        destScroll.addView(destRow);
        col.addView(destScroll);

        status = new TextView(this);
        status.setTextSize(13);
        status.setTextIsSelectable(true); // so the raw JSON diagnostics can be long-pressed and copied
        status.setText("Выберите категорию выше, чтобы получить список файлов с модуля регистратора ("
                + DvrClient.HOST + ").");

        ScrollView sv = new ScrollView(this);
        LinearLayout svCol = new LinearLayout(this);
        svCol.setOrientation(LinearLayout.VERTICAL);
        svCol.addView(status);
        fileList = new LinearLayout(this);
        fileList.setOrientation(LinearLayout.VERTICAL);
        svCol.addView(fileList);
        sv.addView(svCol);
        col.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(col);

        refreshDestinations();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_WRITE) refreshDestinations();
    }

    // ---------------------------------------------------------------- destinations (internal / USB)

    /**
     * Внутренняя память всегда первая и всегда есть. Съёмные тома (обычно это и есть воткнутая
     * флешка) — через StorageManager.getStorageVolumes(), тот же механизм, что уже проверен и
     * работает в Finder.volumes(). Если на этой прошивке путь тома недоступен для прямой записи
     * через java.io.File (не подтверждено без теста в машине), соответствующая кнопка просто не
     * появится — ниже отфильтрованы только реально пишущиеся пути.
     */
    private void refreshDestinations() {
        destinations.clear();
        destRow.removeAllViews();

        File internal = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "UniZInspector/DVR");
        destinations.add(internal);

        if (Build.VERSION.SDK_INT >= 24 && Actions.hasRead(this)) {
            try {
                StorageManager sm = (StorageManager) getSystemService(Context.STORAGE_SERVICE);
                for (StorageVolume v : sm.getStorageVolumes()) {
                    if (v.isPrimary()) continue; // внутренняя память уже добавлена выше
                    try {
                        Object o = StorageVolume.class.getMethod("getPath").invoke(v);
                        if (o == null) continue;
                        File root = new File(o.toString());
                        if (root.exists() && root.canWrite()) {
                            destinations.add(new File(root, "UniZInspector/DVR"));
                        }
                    } catch (Throwable ignore) {
                        // скрытый метод недоступен на этой прошивке — пропускаем том молча
                    }
                }
            } catch (Throwable ignore) {
            }
        }

        for (int i = 0; i < destinations.size(); i++) {
            final File d = destinations.get(i);
            final boolean removable = i > 0;
            String label = (removable ? "Флешка: " : "Внутр. память: ") + d.getPath();
            TextView b = new TextView(this);
            b.setText(label);
            b.setTextSize(14);
            b.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
            b.setClickable(true);
            final TextView self = b;
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectedDest = d;
                    markSelected(self);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Ui.dp(this, 8);
            destRow.addView(b, lp);
        }
        if (!destinations.isEmpty()) {
            selectedDest = destinations.get(destinations.size() - 1); // флешка, если есть, иначе внутренняя
            markSelected((TextView) destRow.getChildAt(destRow.getChildCount() - 1));
        }
    }

    private void markSelected(TextView selected) {
        for (int i = 0; i < destRow.getChildCount(); i++) {
            TextView t = (TextView) destRow.getChildAt(i);
            t.setBackgroundColor(t == selected ? Color.rgb(200, 230, 200) : Color.rgb(235, 235, 235));
        }
    }

    // ---------------------------------------------------------------- listing

    private void load(final int[] dirTypes) {
        fileList.removeAllViews();
        status.setText("Запрашиваю список у " + DvrClient.HOST + "...");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<DvrClient.FileInfo> all = new ArrayList<>();
                final StringBuilder errors = new StringBuilder();
                final StringBuilder diag = new StringBuilder();
                for (int dirType : dirTypes) {
                    DvrClient.ListResult r = DvrClient.getAllFiles(dirType);
                    if (r.ok) {
                        all.addAll(r.files);
                    } else {
                        errors.append(DvrClient.dirTypeName(dirType)).append(": ").append(r.error).append("\n");
                    }
                    diag.append("=== ").append(DvrClient.dirTypeName(dirType)).append(" ===\n")
                            .append("→ ").append(truncate(r.rawRequest, 500)).append("\n")
                            .append("← ").append(truncate(r.rawResponse, 1500)).append("\n\n");
                }
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        showFiles(all, errors.toString(), diag.toString());
                    }
                });
            }
        }).start();
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) + "…[обрезано]" : s;
    }

    private void showFiles(List<DvrClient.FileInfo> files, String errors, String diag) {
        fileList.removeAllViews();
        StringBuilder st = new StringBuilder();
        st.append("Найдено файлов: ").append(files.size());
        if (!errors.isEmpty()) st.append("\nОшибки:\n").append(errors);
        st.append("\n\n--- Сырой запрос/ответ сервера (для разбора) ---\n").append(diag);
        status.setText(st.toString());
        if (files.isEmpty()) return;

        // новые сверху
        java.util.Collections.sort(files, new java.util.Comparator<DvrClient.FileInfo>() {
            @Override
            public int compare(DvrClient.FileInfo a, DvrClient.FileInfo b) {
                return Long.compare(b.createTime, a.createTime);
            }
        });
        for (final DvrClient.FileInfo f : files) {
            fileList.addView(row(f));
        }
    }

    private View row(final DvrClient.FileInfo f) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 10));

        TextView title = new TextView(this);
        String when = f.createTime > 0
                ? DateFormat.format("yyyy-MM-dd HH:mm:ss", new Date(f.createTime)).toString()
                : "? время";
        title.setText(DvrClient.dirTypeName(f.dirType) + "  ·  канал " + f.channel + "  ·  " + when + "  ·  "
                + Finder.fmtSize(f.fileSize));
        title.setTextSize(14);
        r.addView(title);

        TextView name = new TextView(this);
        name.setText(f.fileName);
        name.setTextSize(12);
        name.setTextColor(Color.DKGRAY);
        r.addView(name);

        ViewGroup actions = new Flow(this);
        final TextView progress = new TextView(this);
        progress.setTextSize(12);
        actions.addView(Ui.button(this, "Скачать", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startDownload(f, progress);
            }
        }));
        r.addView(actions);
        r.addView(progress);
        return r;
    }

    // ---------------------------------------------------------------- download

    private void startDownload(final DvrClient.FileInfo f, final TextView progress) {
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            progress.setText("Нет разрешения на запись в хранилище.");
            Actions.askStorage(this, REQ_WRITE);
            return;
        }
        final File dir = selectedDest;
        if (dir == null) {
            progress.setText("Не выбрано, куда сохранять.");
            return;
        }
        if (!dir.exists() && !dir.mkdirs()) {
            progress.setText("Не удалось создать папку " + dir);
            return;
        }
        final File dest = uniqueName(dir, f.fileName);
        progress.setText("Скачивание: 0%");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    DvrClient.download(f, dest, new DvrClient.Progress() {
                        private long lastUpdate;

                        @Override
                        public boolean onProgress(final long written, final long total) {
                            long now = System.currentTimeMillis();
                            if (now - lastUpdate < 300) return true; // не дёргать UI на каждый блок
                            lastUpdate = now;
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    if (total > 0) {
                                        int pct = (int) (written * 100 / total);
                                        progress.setText("Скачивание: " + pct + "%  (" + Finder.fmtSize(written) + " из " + Finder.fmtSize(total) + ")");
                                    } else {
                                        progress.setText("Скачивание: " + Finder.fmtSize(written));
                                    }
                                }
                            });
                            return true;
                        }
                    });
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            progress.setText("Готово: " + dest.getAbsolutePath());
                        }
                    });
                } catch (final Throwable t) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            progress.setText("Ошибка: " + t.getClass().getSimpleName() + ": " + t.getMessage());
                        }
                    });
                }
            }
        }).start();
    }

    private static File uniqueName(File dir, String name) {
        File f = new File(dir, name);
        if (!f.exists()) return f;
        String base = name;
        String ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            base = name.substring(0, dot);
            ext = name.substring(dot);
        }
        int i = 2;
        File alt;
        do {
            alt = new File(dir, base + "_" + i + ext);
            i++;
        } while (alt.exists());
        return alt;
    }
}
