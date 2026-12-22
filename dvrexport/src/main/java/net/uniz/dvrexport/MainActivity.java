package net.uniz.dvrexport;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.DialogInterface;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * UNI-Z DVR Export — проводник по роликам/фото видеорегистратора.
 *
 * Дизайн (по пожеланиям Ceyhun, 2026-12-22, см. docs/DVREXPORT-SPEC.md): альбомная ориентация,
 * колонка из 4 объёмных цветных кнопок-категорий слева (~27% ширины, как в заводском
 * приложении, только слева, а не вкладками), плитка круглых миниатюр с временем поверх справа
 * (~73% ширины), тап по миниатюре — сразу воспроизведение, без отдельной кнопки "Играть".
 *
 * Про "Сохранить": системные интенты (SAF-пикер, шаринг) на этой магнитоле бросают на домашний
 * экран (подтверждено на проекте PhoneDrop). Поэтому вместо системного пикера — свой
 * FolderPickerActivity, выбор папки происходит в момент нажатия "Сохранить" (не заранее).
 */
public class MainActivity extends Activity {
    private static final int REQ_WRITE = 1;
    private static final int REQ_FOLDER_SINGLE = 2;
    private static final int REQ_FOLDER_BATCH = 3;

    // Место 3 — строка-константа рядом с остальным кодом (не видна пользователю).
    private static final String PASXALKA_RU = About.NOTE_RU;
    private static final String PASXALKA_AZ = About.NOTE_AZ;

    private GridLayout grid;
    private TextView status;
    private TextView serverBanner;
    private Button batchButton;
    private DvrClient.FileInfo pendingSingleSave;
    private final Set<DvrClient.FileInfo> selected = new HashSet<>();
    private final ExecutorService thumbPool = Executors.newFixedThreadPool(2);
    private int columnCount = 4;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        if (BuildConfig.ENABLE_SERVER_SWITCH) {
            DvrClient.loadServerFromPrefs(this);
        }
        askStorage();

        int screenWidthDp = (int) (getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density);
        int contentWidthDp = (int) (screenWidthDp * 0.73f);
        columnCount = Math.max(3, Math.min(6, contentWidthDp / 170));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        int topPad = TopInset.topPaddingPx(this);

        // ---------------- левая колонка: категории ----------------
        LinearLayout leftCol = new LinearLayout(this);
        leftCol.setOrientation(LinearLayout.VERTICAL);
        leftCol.setBackgroundColor(Color.rgb(245, 245, 248));
        int padH = dp(10);
        leftCol.setPadding(padH, topPad, padH, dp(10));

        if (BuildConfig.ENABLE_SERVER_SWITCH) {
            LinearLayout devRow = new LinearLayout(this);
            devRow.setOrientation(LinearLayout.HORIZONTAL);
            devRow.setGravity(Gravity.CENTER_VERTICAL);
            TextView tiny = new TextView(this);
            tiny.setText("DVR Export (dev)");
            tiny.setTextSize(11);
            tiny.setTextColor(Color.GRAY);
            devRow.addView(tiny, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            Button serverBtn = new Button(this);
            serverBtn.setText("\u2699");
            serverBtn.setAllCaps(false);
            serverBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showServerDialog();
                }
            });
            devRow.addView(serverBtn);
            leftCol.addView(devRow);

            serverBanner = new TextView(this);
            serverBanner.setTextSize(10);
            serverBanner.setTextColor(Color.rgb(160, 90, 0));
            leftCol.addView(serverBanner);
            updateServerBanner();
        }

        LinearLayout categories = new LinearLayout(this);
        categories.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams categoriesLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        categoriesLp.topMargin = dp(8);
        int[] colors = {Color.rgb(33, 112, 212), Color.rgb(214, 69, 65), Color.rgb(46, 160, 100)};
        int ci = 0;
        for (final int dirType : DvrClient.allDirTypes()) {
            categories.addView(categoryButton(DvrClient.dirTypeName(dirType), colors[ci % colors.length],
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            load(new int[]{dirType});
                        }
                    }));
            ci++;
        }
        categories.addView(categoryButton("Всё сразу", Color.rgb(130, 90, 200), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                load(DvrClient.allDirTypes());
            }
        }));
        leftCol.addView(categories, categoriesLp);

        TextView author = new TextView(this);
        author.setText(About.line(this));
        author.setTextSize(10);
        author.setTextColor(Color.GRAY);
        author.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams authorLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        authorLp.topMargin = dp(6);
        leftCol.addView(author, authorLp);

        root.addView(leftCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.27f));

        // ---------------- правая колонка: статус + плитка миниатюр + "Сохранить выбранное" ----------------
        LinearLayout rightCol = new LinearLayout(this);
        rightCol.setOrientation(LinearLayout.VERTICAL);
        rightCol.setPadding(dp(10), topPad, dp(10), dp(10));

        status = new TextView(this);
        status.setTextSize(13);
        status.setText("Выберите категорию слева, чтобы получить список файлов.");
        rightCol.addView(status);

        grid = new GridLayout(this);
        grid.setColumnCount(columnCount);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(grid, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        scrollLp.topMargin = dp(8);
        rightCol.addView(scroll, scrollLp);

        batchButton = new Button(this);
        batchButton.setAllCaps(false);
        batchButton.setEnabled(false);
        updateBatchButtonText();
        batchButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                offerSaveChoice(false);
            }
        });
        LinearLayout.LayoutParams batchLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        batchLp.topMargin = dp(8);
        rightCol.addView(batchButton, batchLp);

        root.addView(rightCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.73f));

        setContentView(root);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        thumbPool.shutdownNow();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) return;
        String path = data.getStringExtra(FolderPickerActivity.EXTRA_RESULT_PATH);
        if (path == null) return;
        File dir = new File(path);
        if (requestCode == REQ_FOLDER_SINGLE && pendingSingleSave != null) {
            downloadOne(pendingSingleSave, dir);
            pendingSingleSave = null;
        } else if (requestCode == REQ_FOLDER_BATCH) {
            downloadSelected(dir);
        }
    }

    // ---------------------------------------------------------------- small UI helpers

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private Button categoryButton(String text, int color, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTextColor(Color.WHITE);
        b.setTypeface(b.getTypeface(), android.graphics.Typeface.BOLD);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(14));
        b.setBackground(bg);
        if (Build.VERSION.SDK_INT >= 21) b.setElevation(dp(5));
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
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

    // ---------------------------------------------------------------- тестовый сервер

    /** Показывается только когда адрес сервера не стандартный (т.е. мы тестируем, не в машине). */
    private void updateServerBanner() {
        if (DvrClient.isDefaultServer()) {
            serverBanner.setVisibility(View.GONE);
        } else {
            serverBanner.setVisibility(View.VISIBLE);
            serverBanner.setText(DvrClient.HOST + ":" + DvrClient.JSON_PORT + " (тест)");
        }
    }

    private void showServerDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        box.setPadding(pad, pad, pad, pad);

        final EditText hostField = new EditText(this);
        hostField.setHint("host, напр. 10.0.2.2 для эмулятора");
        hostField.setText(DvrClient.HOST);
        box.addView(hostField);

        final EditText jsonPortField = new EditText(this);
        jsonPortField.setHint("порт getFileList (обычно 7788)");
        jsonPortField.setText(String.valueOf(DvrClient.JSON_PORT));
        jsonPortField.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        box.addView(jsonPortField);

        final EditText filePortField = new EditText(this);
        filePortField.setHint("запасной порт файлов (обычно 80)");
        filePortField.setText(String.valueOf(DvrClient.FILE_PORT));
        filePortField.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        box.addView(filePortField);

        TextView hint = new TextView(this);
        hint.setTextSize(12);
        hint.setTextColor(Color.DKGRAY);
        hint.setText("Для теста без машины: мок-сервер (tools/mock_dvr_server.py) на этом же "
                + "телефоне через Termux — host=127.0.0.1, или на ПК с эмулятором — host=10.0.2.2.");
        hint.setPadding(0, dp(8), 0, 0);
        box.addView(hint);

        new AlertDialog.Builder(this)
                .setTitle("Сервер регистратора")
                .setView(box)
                .setPositiveButton("Применить", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String host = hostField.getText().toString().trim();
                        int jsonPort = parseIntOr(jsonPortField.getText().toString(), DvrClient.DEFAULT_JSON_PORT);
                        int filePort = parseIntOr(filePortField.getText().toString(), DvrClient.DEFAULT_FILE_PORT);
                        if (!host.isEmpty()) {
                            DvrClient.setServer(MainActivity.this, host, jsonPort, filePort);
                            updateServerBanner();
                        }
                    }
                })
                .setNeutralButton("Сбросить (магнитола)", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        DvrClient.setServer(MainActivity.this, DvrClient.DEFAULT_HOST,
                                DvrClient.DEFAULT_JSON_PORT, DvrClient.DEFAULT_FILE_PORT);
                        updateServerBanner();
                    }
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private static int parseIntOr(String s, int fallback) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    // ---------------------------------------------------------------- listing

    private void load(final int[] dirTypes) {
        selected.clear();
        updateBatchButtonText();
        grid.removeAllViews();
        status.setText("Получение списка файлов, подождите...");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<DvrClient.FileInfo> all = new ArrayList<>();
                final StringBuilder errors = new StringBuilder();
                for (int dirType : dirTypes) {
                    DvrClient.ListResult r = DvrClient.getAllFiles(dirType);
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
        grid.removeAllViews();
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
            grid.addView(tile(f));
        }
    }

    private View tile(final DvrClient.FileInfo f) {
        int thumbSize = dp(132);
        FrameLayout box = new FrameLayout(this);
        GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
        glp.width = thumbSize + dp(12);
        glp.height = thumbSize + dp(34);
        box.setLayoutParams(glp);
        box.setPadding(dp(6), dp(6), dp(6), dp(6));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);

        final CircleThumbView thumb = new CircleThumbView(this);
        LinearLayout.LayoutParams thumbLp = new LinearLayout.LayoutParams(thumbSize, thumbSize);
        thumb.setLayoutParams(thumbLp);
        String when = f.createTime > 0
                ? android.text.format.DateFormat.format("HH:mm:ss", new Date(f.createTime)).toString()
                : "";
        thumb.setTimeText(when);
        col.addView(thumb);
        loadThumbnail(f.thumbnailPath, thumb);

        TextView info = new TextView(this);
        info.setText(fmtSize(f.fileSize) + " \u00b7 канал " + f.channel);
        info.setTextSize(10);
        info.setTextColor(Color.DKGRAY);
        info.setGravity(Gravity.CENTER_HORIZONTAL);
        col.addView(info);

        box.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL));

        // тап по миниатюре — сразу воспроизведение/просмотр, без отдельной кнопки "Играть"
        col.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (f.dirType == DvrClient.DIR_PHOTO) {
                    Intent i = new Intent(MainActivity.this, PhotoViewActivity.class);
                    i.putExtra(PhotoViewActivity.EXTRA_URL, f.filePath);
                    i.putExtra(PhotoViewActivity.EXTRA_NAME, f.fileName);
                    startActivity(i);
                } else {
                    Intent i = new Intent(MainActivity.this, PlayerActivity.class);
                    i.putExtra(PlayerActivity.EXTRA_URL, f.filePath);
                    i.putExtra(PlayerActivity.EXTRA_NAME, f.fileName);
                    startActivity(i);
                }
            }
        });

        final CheckBox check = new CheckBox(this);
        check.setChecked(selected.contains(f));
        check.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (isChecked) selected.add(f);
                else selected.remove(f);
                updateBatchButtonText();
            }
        });
        box.addView(check, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START));

        Button save = new Button(this);
        save.setText("\uD83D\uDCBE");
        save.setAllCaps(false);
        save.setTextSize(12);
        save.setMinWidth(0);
        save.setMinHeight(0);
        save.setPadding(dp(4), 0, dp(4), 0);
        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pendingSingleSave = f;
                offerSaveChoice(true);
            }
        });
        FrameLayout.LayoutParams saveLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        box.addView(save, saveLp);

        return box;
    }

    private void loadThumbnail(final String thumbnailPath, final CircleThumbView target) {
        if (thumbnailPath == null || thumbnailPath.isEmpty()) return;
        thumbPool.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final byte[] bytes = DvrClient.fetchBytes(thumbnailPath);
                    final Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                    if (bmp == null) return;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            target.setBitmap(bmp);
                        }
                    });
                } catch (Throwable ignore) {
                    // миниатюра не критична — просто остаётся серый плейсхолдер
                }
            }
        });
    }

    // ---------------------------------------------------------------- "Сохранить": папка или телефон

    /** Диалог с двумя вариантами — свой мини-проводник по папкам, или "Отправить на телефон". */
    private void offerSaveChoice(final boolean single) {
        new AlertDialog.Builder(this)
                .setTitle("Сохранить")
                .setItems(new CharSequence[]{"\uD83D\uDCC1 Выбрать папку", "\uD83D\uDCF1 Отправить на телефон"},
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                if (which == 0) {
                                    startActivityForResult(new Intent(MainActivity.this, FolderPickerActivity.class),
                                            single ? REQ_FOLDER_SINGLE : REQ_FOLDER_BATCH);
                                } else {
                                    android.widget.Toast.makeText(MainActivity.this,
                                            "Отправка на телефон пока не реализована (см. техзадание)",
                                            android.widget.Toast.LENGTH_LONG).show();
                                }
                            }
                        })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void updateBatchButtonText() {
        int n = selected.size();
        batchButton.setText(n > 0 ? ("Сохранить выбранное (" + n + ")") : "Сохранить выбранное");
        batchButton.setEnabled(n > 0);
    }

    private void downloadSelected(final File dir) {
        final List<DvrClient.FileInfo> toDownload = new ArrayList<>(selected);
        if (toDownload.isEmpty()) return;
        status.setText("Сохранение " + toDownload.size() + " файлов...");
        new Thread(new Runnable() {
            @Override
            public void run() {
                int ok = 0;
                final StringBuilder errors = new StringBuilder();
                if (!dir.exists()) //noinspection ResultOfMethodCallIgnored
                    dir.mkdirs();
                for (int i = 0; i < toDownload.size(); i++) {
                    final DvrClient.FileInfo f = toDownload.get(i);
                    final int idx = i + 1;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            status.setText("Сохранение " + idx + " из " + toDownload.size() + ": " + f.fileName);
                        }
                    });
                    try {
                        DvrClient.download(f, uniqueName(dir, f.fileName), null);
                        ok++;
                    } catch (Throwable t) {
                        errors.append(f.fileName).append(": ").append(t.getMessage()).append("\n");
                    }
                }
                final int okFinal = ok;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        selected.clear();
                        updateBatchButtonText();
                        String msg = "Готово: " + okFinal + " из " + toDownload.size() + " сохранено в " + dir;
                        if (errors.length() > 0) msg += "\nОшибки:\n" + errors;
                        status.setText(msg);
                    }
                });
            }
        }).start();
    }

    // ---------------------------------------------------------------- single download

    private void downloadOne(final DvrClient.FileInfo f, final File dir) {
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            status.setText("Нет разрешения на запись в хранилище.");
            askStorage();
            return;
        }
        if (!dir.exists() && !dir.mkdirs()) {
            status.setText("Не удалось создать папку " + dir);
            return;
        }
        final File dest = uniqueName(dir, f.fileName);
        status.setText("Сохранение: 0%");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    DvrClient.download(f, dest, new DvrClient.Progress() {
                        private long lastUpdate;

                        @Override
                        public void onProgress(final long written, final long total) {
                            long now = System.currentTimeMillis();
                            if (now - lastUpdate < 300) return;
                            lastUpdate = now;
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    if (total > 0) {
                                        int pct = (int) (written * 100 / total);
                                        status.setText("Сохранение: " + pct + "%  (" + fmtSize(written) + " из " + fmtSize(total) + ")");
                                    } else {
                                        status.setText("Сохранение: " + fmtSize(written));
                                    }
                                }
                            });
                        }
                    });
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            status.setText("Готово: " + dest.getAbsolutePath());
                        }
                    });
                } catch (final Throwable t) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            status.setText("Ошибка: " + t.getClass().getSimpleName() + ": " + t.getMessage());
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
