package net.uniz.dvrexport;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.DialogInterface;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.text.format.DateFormat;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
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
 * UNI-Z DVR Export — проводник по роликам/фото видеорегистратора: список с миниатюрами,
 * воспроизведение прямо в приложении, мультивыбор и скачивание на внутреннюю память или флешку.
 *
 * Про "Сохранить": изначально предполагалась одна кнопка с системным выбором папки, но на этой
 * магнитоле системные интенты (SAF-пикер, шаринг) бросают на домашний экран — подтверждено на
 * проекте PhoneDrop (docs/CONTEXT.md). Поэтому назначение выбирается заранее в строке ниже
 * (внутренняя память / флешка — тот же проверенный механизм, что уже был здесь), а "Скачать"
 * сохраняет сразу туда — никакого системного пикера.
 */
public class MainActivity extends Activity {
    private static final int REQ_WRITE = 1;

    // Место 3 — строка-константа рядом с остальным кодом (не видна пользователю).
    private static final String PASXALKA_RU = About.NOTE_RU;
    private static final String PASXALKA_AZ = About.NOTE_AZ;

    private LinearLayout destRow;
    private LinearLayout fileList;
    private TextView status;
    private TextView serverBanner;
    private Button batchButton;
    private File selectedDest;
    private final List<File> destinations = new ArrayList<>();
    private final Set<DvrClient.FileInfo> selected = new HashSet<>();
    private final ExecutorService thumbPool = Executors.newFixedThreadPool(2);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Окно на весь экран, под системной шапкой магнитолы — сами резервируем сверху
        // ровно 80dp (см. col.setPadding ниже), а не полагаемся на то, что ОС сама отступит.
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        // В car-сборке (магнитола) этот флаг false — адрес регистратора всегда настоящий,
        // переключатель сервера ниже не создаётся вообще (см. BuildConfig.ENABLE_SERVER_SWITCH
        // в build.gradle, flavor car/dev).
        if (BuildConfig.ENABLE_SERVER_SWITCH) {
            DvrClient.loadServerFromPrefs(this);
        }
        askStorage();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(12);
        col.setPadding(pad, TopInset.topPaddingPx(this), pad, pad);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView title = new TextView(this);
        title.setText("UNI-Z DVR Export");
        title.setTextSize(20);
        titleRow.addView(title, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button aboutBtn = new Button(this);
        aboutBtn.setText("?");
        aboutBtn.setAllCaps(false);
        aboutBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, AboutActivity.class));
            }
        });
        titleRow.addView(aboutBtn);
        if (BuildConfig.ENABLE_SERVER_SWITCH) {
            Button serverBtn = new Button(this);
            serverBtn.setText("⚙");
            serverBtn.setAllCaps(false);
            serverBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showServerDialog();
                }
            });
            titleRow.addView(serverBtn);
        }
        col.addView(titleRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        if (BuildConfig.ENABLE_SERVER_SWITCH) {
            serverBanner = new TextView(this);
            serverBanner.setTextSize(12);
            serverBanner.setTextColor(Color.rgb(160, 90, 0));
            serverBanner.setPadding(0, dp(2), 0, 0);
            col.addView(serverBanner);
            updateServerBanner();
        }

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
        destLabel.setPadding(0, dp(8), 0, 0);
        col.addView(destLabel);

        HorizontalScrollView destScroll = new HorizontalScrollView(this);
        destRow = new LinearLayout(this);
        destRow.setOrientation(LinearLayout.HORIZONTAL);
        destScroll.addView(destRow);
        col.addView(destScroll);

        batchButton = new Button(this);
        batchButton.setAllCaps(false);
        batchButton.setEnabled(false);
        updateBatchButtonText();
        batchButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                downloadSelected();
            }
        });
        LinearLayout.LayoutParams batchLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        batchLp.topMargin = dp(8);
        col.addView(batchButton, batchLp);

        status = new TextView(this);
        status.setTextSize(14);
        status.setPadding(0, dp(8), 0, 0);
        status.setText("Выберите категорию выше, чтобы получить список файлов.");
        col.addView(status);

        fileList = new LinearLayout(this);
        fileList.setOrientation(LinearLayout.VERTICAL);
        col.addView(fileList);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(col);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView author = new TextView(this);
        author.setText(About.line(this));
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
    protected void onDestroy() {
        super.onDestroy();
        thumbPool.shutdownNow();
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

    private void markSelected(TextView selectedView) {
        for (int i = 0; i < destRow.getChildCount(); i++) {
            TextView t = (TextView) destRow.getChildAt(i);
            t.setBackgroundColor(t == selectedView ? Color.rgb(200, 230, 200) : Color.rgb(235, 235, 235));
        }
    }

    // ---------------------------------------------------------------- тестовый сервер

    /** Показывается только когда адрес сервера не стандартный (т.е. мы тестируем, не в машине). */
    private void updateServerBanner() {
        if (DvrClient.isDefaultServer()) {
            serverBanner.setVisibility(View.GONE);
        } else {
            serverBanner.setVisibility(View.VISIBLE);
            serverBanner.setText("Тестовый сервер: " + DvrClient.HOST + ":" + DvrClient.JSON_PORT
                    + " (не магнитола — нажмите \u2699 и \u00abСбросить\u00bb перед поездкой)");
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
        fileList.removeAllViews();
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
        r.setPadding(0, dp(8), 0, dp(10));
        r.setBackgroundColor(Color.rgb(250, 250, 250));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(android.view.Gravity.CENTER_VERTICAL);

        CheckBox check = new CheckBox(this);
        check.setChecked(selected.contains(f));
        check.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (isChecked) selected.add(f);
                else selected.remove(f);
                updateBatchButtonText();
            }
        });
        top.addView(check);

        final ImageView thumb = new ImageView(this);
        int thumbSize = dp(56);
        LinearLayout.LayoutParams thumbLp = new LinearLayout.LayoutParams(thumbSize, thumbSize);
        thumbLp.rightMargin = dp(8);
        thumb.setLayoutParams(thumbLp);
        thumb.setBackgroundColor(Color.rgb(220, 220, 220));
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        top.addView(thumb);
        loadThumbnail(f.thumbnailPath, thumb);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        String when = f.createTime > 0
                ? DateFormat.format("yyyy-MM-dd HH:mm:ss", new Date(f.createTime)).toString()
                : "? время";
        title.setText(DvrClient.dirTypeName(f.dirType) + "  ·  канал " + f.channel + "  ·  " + when + "  ·  "
                + fmtSize(f.fileSize));
        title.setTextSize(14);
        texts.addView(title);
        TextView name = new TextView(this);
        name.setText(f.fileName);
        name.setTextSize(12);
        name.setTextColor(Color.DKGRAY);
        name.setTypeface(Typeface.MONOSPACE);
        texts.addView(name);
        top.addView(texts, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        r.addView(top);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setPadding(dp(32), dp(4), 0, 0);

        boolean isVideo = f.dirType != DvrClient.DIR_PHOTO;
        if (isVideo) {
            Button play = new Button(this);
            play.setText("Играть");
            play.setAllCaps(false);
            play.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Intent i = new Intent(MainActivity.this, PlayerActivity.class);
                    i.putExtra(PlayerActivity.EXTRA_URL, f.filePath);
                    i.putExtra(PlayerActivity.EXTRA_NAME, f.fileName);
                    startActivity(i);
                }
            });
            buttons.addView(play);
        }

        final TextView progress = new TextView(this);
        progress.setTextSize(12);
        progress.setPadding(dp(8), 0, 0, 0);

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
        buttons.addView(download, blp);
        buttons.addView(progress);

        r.addView(buttons);
        return r;
    }

    private void loadThumbnail(final String thumbnailPath, final ImageView target) {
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
                            target.setImageBitmap(bmp);
                        }
                    });
                } catch (Throwable ignore) {
                    // миниатюра не критична — просто остаётся серый плейсхолдер
                }
            }
        });
    }

    // ---------------------------------------------------------------- selection / batch download

    private void updateBatchButtonText() {
        int n = selected.size();
        batchButton.setText(n > 0 ? ("Скачать выбранное (" + n + ")") : "Скачать выбранное");
        batchButton.setEnabled(n > 0);
    }

    private void downloadSelected() {
        final List<DvrClient.FileInfo> toDownload = new ArrayList<>(selected);
        if (toDownload.isEmpty()) return;
        final File dir = selectedDest;
        if (dir == null) {
            status.setText("Не выбрано, куда сохранять.");
            return;
        }
        status.setText("Скачивание " + toDownload.size() + " файлов...");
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
                            status.setText("Скачивание " + idx + " из " + toDownload.size() + ": " + f.fileName);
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
                        public void onProgress(final long written, final long total) {
                            long now = System.currentTimeMillis();
                            if (now - lastUpdate < 300) return;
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
