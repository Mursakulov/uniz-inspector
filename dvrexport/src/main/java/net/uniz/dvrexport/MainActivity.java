package net.uniz.dvrexport;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.text.format.DateFormat;
import android.view.View;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * UNI-Z DVR Export — отдельное мини-приложение, выделенное из экрана «Ролики регистратора»
 * UniZ Inspector после подтверждения, что схема рабочая. Та же функциональность, тот же код
 * протокола (DvrClient), но без остальной диагностики Inspector — одна кнопка запуска, один экран.
 */
public class MainActivity extends Activity {
    private static final int REQ_WRITE = 1;

    private LinearLayout destRow;
    private LinearLayout fileList;
    private TextView status;
    private File selectedDest;
    private final List<File> destinations = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        askStorage();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(12);
        col.setPadding(pad, dp(24), pad, pad);

        TextView title = new TextView(this);
        title.setText("UNI-Z DVR Export");
        title.setTextSize(20);
        title.setGravity(android.view.Gravity.CENTER);
        col.addView(title, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout categories = new LinearLayout(this);
        categories.setOrientation(LinearLayout.VERTICAL);
        for (final int dirType : DvrClient.allDirTypes()) {
            categories.addView(categoryButton(DvrClient.dirTypeName(dirType), new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    load(new int[]{dirType});
                }
            }));
        }
        categories.addView(categoryButton("Всё сразу", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                load(DvrClient.allDirTypes());
            }
        }));
        col.addView(categories);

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
        status.setTextSize(14);
        status.setText("Выберите категорию выше, чтобы получить список файлов с модуля регистратора ("
                + DvrClient.HOST + ").");
        col.addView(status);

        fileList = new LinearLayout(this);
        fileList.setOrientation(LinearLayout.VERTICAL);
        col.addView(fileList);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(col);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        String ver = "?";
        try {
            ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable ignore) {
        }
        TextView author = new TextView(this);
        author.setText("UNI-Z DVR Export v" + ver + " | Ceyhun Mursakulov");
        author.setTextSize(12);
        author.setTextColor(Color.DKGRAY);
        author.setGravity(android.view.Gravity.CENTER);
        LinearLayout.LayoutParams authorLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        authorLp.topMargin = dp(8);
        authorLp.bottomMargin = dp(8);
        authorLp.leftMargin = pad;
        authorLp.rightMargin = pad;
        root.addView(author, authorLp);

        setContentView(root);

        refreshDestinations();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_WRITE) refreshDestinations();
    }

    // ---------------------------------------------------------------- small UI helpers

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private Button categoryButton(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(18);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        b.setLayoutParams(lp);
        return b;
    }

    private static String fmtSize(long b) {
        if (b < 1024) return b + " Б";
        if (b < 1024L * 1024) return String.format(Locale.US, "%.1f КБ", b / 1024.0);
        if (b < 1024L * 1024 * 1024) return String.format(Locale.US, "%.1f МБ", b / 1048576.0);
        return String.format(Locale.US, "%.2f ГБ", b / 1073741824.0);
    }

    private boolean hasRead() {
        if (Build.VERSION.SDK_INT < 23) return true;
        return checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    private void askStorage() {
        if (Build.VERSION.SDK_INT < 23) return;
        try {
            if (checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                    || checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE,
                        android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_WRITE);
            }
        } catch (Throwable ignore) {
        }
    }

    // ---------------------------------------------------------------- destinations (internal / USB)

    private void refreshDestinations() {
        destinations.clear();
        destRow.removeAllViews();

        File internal = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "UniZDvrExport");
        destinations.add(internal);

        if (Build.VERSION.SDK_INT >= 24 && hasRead()) {
            try {
                StorageManager sm = (StorageManager) getSystemService(Context.STORAGE_SERVICE);
                for (StorageVolume v : sm.getStorageVolumes()) {
                    if (v.isPrimary()) continue;
                    try {
                        Object o = StorageVolume.class.getMethod("getPath").invoke(v);
                        if (o == null) continue;
                        File root = new File(o.toString());
                        if (root.exists() && root.canWrite()) {
                            destinations.add(new File(root, "UniZDvrExport"));
                        }
                    } catch (Throwable ignore) {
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
            b.setPadding(dp(10), dp(8), dp(10), dp(8));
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
            lp.rightMargin = dp(8);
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
                for (int dirType : dirTypes) {
                    DvrClient.ListResult r = DvrClient.getFileList(dirType, 200);
                    if (r.ok) {
                        all.addAll(r.files);
                    } else {
                        errors.append(DvrClient.dirTypeName(dirType)).append(": ").append(r.error).append("\n");
                    }
                }
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        showFiles(all, errors.toString());
                    }
                });
            }
        }).start();
    }

    private void showFiles(List<DvrClient.FileInfo> files, String errors) {
        fileList.removeAllViews();
        StringBuilder st = new StringBuilder();
        st.append("Найдено файлов: ").append(files.size());
        if (!errors.isEmpty()) st.append("\nОшибки:\n").append(errors);
        status.setText(st.toString());
        if (files.isEmpty()) return;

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
        r.setPadding(0, dp(6), 0, dp(10));

        TextView title = new TextView(this);
        String when = f.createTime > 0
                ? DateFormat.format("yyyy-MM-dd HH:mm:ss", new Date(f.createTime)).toString()
                : "? время";
        title.setText(DvrClient.dirTypeName(f.dirType) + "  ·  канал " + f.channel + "  ·  " + when + "  ·  "
                + fmtSize(f.fileSize));
        title.setTextSize(14);
        r.addView(title);

        TextView name = new TextView(this);
        name.setText(f.fileName);
        name.setTextSize(12);
        name.setTextColor(Color.DKGRAY);
        name.setTypeface(Typeface.MONOSPACE);
        r.addView(name);

        final TextView progress = new TextView(this);
        progress.setTextSize(12);
        Button download = new Button(this);
        download.setText("Скачать");
        download.setAllCaps(false);
        download.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startDownload(f, progress);
            }
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(4);
        r.addView(download, blp);
        r.addView(progress);
        return r;
    }

    // ---------------------------------------------------------------- download

    private void startDownload(final DvrClient.FileInfo f, final TextView progress) {
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            progress.setText("Нет разрешения на запись в хранилище.");
            askStorage();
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
                            if (now - lastUpdate < 300) return true;
                            lastUpdate = now;
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    if (total > 0) {
                                        int pct = (int) (written * 100 / total);
                                        progress.setText("Скачивание: " + pct + "%  (" + fmtSize(written) + " из " + fmtSize(total) + ")");
                                    } else {
                                        progress.setText("Скачивание: " + fmtSize(written));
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
