package net.uniz.dvrtest;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * UNI-Z DVR Test — маленькое отдельное приложение с нуля, 2026-12-21.
 * <p>
 * Единственная цель: проверить на магнитоле, в установленном APK (не adb shell, не root),
 * методом, подтверждённым в тот же день через adb-forward + nc-relay (байт в байт, 189 338 545 Б
 * за 11.9с) — голым {@link java.net.Socket}, без HttpURLConnection (см. DvrTestClient):
 * 1) POST /getFileList на порт 7788 — список роликов по категории;
 * 2) GET по прямому filePath на порт 80 — скачивание конкретного файла.
 * <p>
 * Путь к файлу для скачивания вводится вручную (поле ниже) — если его ещё нет под рукой, сначала
 * нажми "Список", скопируй filePath из сырого ответа и вставь в поле.
 */
public class MainActivity extends Activity {
    private static final int REQ_WRITE = 1;

    private EditText pathField;
    private EditText dirField;
    private LinearLayout browseList;
    private TextView browseRaw;
    private TextView status;
    private String currentDir = "/tmp/mmc01/";
    private TextView evsStatus;
    private LinearLayout evsList;
    private EditText pageSizeField;
    private TextView fileListStatus;
    private LinearLayout fileListContainer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Build.VERSION.SDK_INT >= 23
                && (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED)) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE,
                    Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_WRITE);
        }

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(12);
        col.setPadding(pad, dp(32), pad, pad);

        TextView title = new TextView(this);
        title.setText("UNI-Z DVR Test — голый Socket, без relay | Ceyhun Mursakulov");
        title.setTextSize(14);
        col.addView(title);

        TextView listLabel = new TextView(this);
        listLabel.setText("1) Список файлов (POST /getFileList, порт " + DvrTestClient.JSON_PORT + "):");
        listLabel.setTextSize(13);
        listLabel.setPadding(0, dp(12), 0, dp(4));
        col.addView(listLabel);

        LinearLayout catRow = new LinearLayout(this);
        catRow.setOrientation(LinearLayout.HORIZONTAL);
        for (final int dirType : DvrTestClient.allDirTypes()) {
            Button b = new Button(this);
            b.setText(DvrTestClient.dirTypeName(dirType));
            b.setAllCaps(false);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    testList(dirType, DvrTestClient.CHANNEL_ALL);
                }
            });
            catRow.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        col.addView(catRow);

        TextView catRow2Label = new TextView(this);
        catRow2Label.setText("То же самое, но channel=0 (не 5 — проверка гипотезы):");
        catRow2Label.setTextSize(12);
        col.addView(catRow2Label);
        LinearLayout catRow2 = new LinearLayout(this);
        catRow2.setOrientation(LinearLayout.HORIZONTAL);
        for (final int dirType : DvrTestClient.allDirTypes()) {
            Button b = new Button(this);
            b.setText(DvrTestClient.dirTypeName(dirType));
            b.setAllCaps(false);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    testList(dirType, 0);
                }
            });
            catRow2.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        col.addView(catRow2);

        TextView catRow3Label = new TextView(this);
        catRow3Label.setText("Цепочка: getCalenderParam → getFileList в ОДНОМ соединении (keep-alive):");
        catRow3Label.setTextSize(12);
        col.addView(catRow3Label);
        LinearLayout catRow3 = new LinearLayout(this);
        catRow3.setOrientation(LinearLayout.HORIZONTAL);
        for (final int dirType : DvrTestClient.allDirTypes()) {
            Button b = new Button(this);
            b.setText(DvrTestClient.dirTypeName(dirType));
            b.setAllCaps(false);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    testChain(dirType, DvrTestClient.CHANNEL_ALL);
                }
            });
            catRow3.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        col.addView(catRow3);

        TextView catRow4Label = new TextView(this);
        catRow4Label.setText("С заголовками как у OkHttp (User-Agent + Accept-Encoding: gzip):");
        catRow4Label.setTextSize(12);
        col.addView(catRow4Label);
        LinearLayout catRow4 = new LinearLayout(this);
        catRow4.setOrientation(LinearLayout.HORIZONTAL);
        for (final int dirType : DvrTestClient.allDirTypes()) {
            Button b = new Button(this);
            b.setText(DvrTestClient.dirTypeName(dirType));
            b.setAllCaps(false);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    testListMimicOkHttp(dirType, DvrTestClient.CHANNEL_ALL);
                }
            });
            catRow4.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        col.addView(catRow4);

        TextView catRow5Label = new TextView(this);
        catRow5Label.setText("Один write() на весь запрос (заголовки+тело вместе) + TCP_NODELAY:");
        catRow5Label.setTextSize(12);
        col.addView(catRow5Label);
        LinearLayout catRow5 = new LinearLayout(this);
        catRow5.setOrientation(LinearLayout.HORIZONTAL);
        for (final int dirType : DvrTestClient.allDirTypes()) {
            Button b = new Button(this);
            b.setText(DvrTestClient.dirTypeName(dirType));
            b.setAllCaps(false);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    testListSingleWrite(dirType, DvrTestClient.CHANNEL_ALL);
                }
            });
            catRow5.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        col.addView(catRow5);

        TextView fileListLabel = new TextView(this);
        fileListLabel.setText("1b) Кликабельный список файлов (как в проводнике — имя/размер/дата, кнопка \"Скачать\"):");
        fileListLabel.setTextSize(13);
        fileListLabel.setPadding(0, dp(16), 0, dp(4));
        col.addView(fileListLabel);

        LinearLayout pageSizeRow = new LinearLayout(this);
        pageSizeRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView pageSizeLabel = new TextView(this);
        pageSizeLabel.setText("pageSize: ");
        pageSizeRow.addView(pageSizeLabel);
        pageSizeField = new EditText(this);
        // 2026-12-22: сервер роняет себя в 500 на больших pageSize (между 128 и 140 — граница
        // плавает, зависит от текущего числа файлов на карте). 100 проверено рабочим стабильно.
        pageSizeField.setText("100");
        pageSizeRow.addView(pageSizeField, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(pageSizeRow);

        LinearLayout fileListCatRow = new LinearLayout(this);
        fileListCatRow.setOrientation(LinearLayout.HORIZONTAL);
        for (final int dirType : DvrTestClient.allDirTypes()) {
            Button b = new Button(this);
            b.setText(DvrTestClient.dirTypeName(dirType));
            b.setAllCaps(false);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    loadFileList(dirType, DvrTestClient.CHANNEL_ALL);
                }
            });
            fileListCatRow.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        col.addView(fileListCatRow);

        fileListStatus = new TextView(this);
        fileListStatus.setTextIsSelectable(true);
        fileListStatus.setTextSize(11);
        fileListStatus.setPadding(0, dp(6), 0, 0);
        col.addView(fileListStatus);

        fileListContainer = new LinearLayout(this);
        fileListContainer.setOrientation(LinearLayout.VERTICAL);
        col.addView(fileListContainer);

        TextView dlLabel = new TextView(this);
        dlLabel.setText("2) Скачать файл по filePath (GET, порт " + DvrTestClient.FILE_PORT + "):");
        dlLabel.setTextSize(13);
        dlLabel.setPadding(0, dp(16), 0, dp(4));
        col.addView(dlLabel);

        pathField = new EditText(this);
        pathField.setHint("вставь filePath из ответа выше, напр. /file/root?filepath=...");
        // Реальный файл, подтверждённый рабочим 2026-12-21 через adb-forward+relay (байт в байт,
        // 189 338 545 Б). Подставлен по умолчанию, чтобы не набирать длинный путь вручную в машине —
        // просто сотри/замени, когда понадобится другой файл.
        pathField.setText("/file/root?filepath=%2Ftmp%2Fmmc01%2FNOR%2FNOR_20261221_172625_M_04101.mp4");
        col.addView(pathField);

        Button downloadBtn = new Button(this);
        downloadBtn.setText("Скачать");
        downloadBtn.setAllCaps(false);
        downloadBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                testDownload();
            }
        });
        col.addView(downloadBtn);

        TextView browseLabel = new TextView(this);
        browseLabel.setText("3) Проводник по папкам модуля (GET на сам путь, автоиндекс):");
        browseLabel.setTextSize(13);
        browseLabel.setPadding(0, dp(16), 0, dp(4));
        col.addView(browseLabel);

        LinearLayout dirRow = new LinearLayout(this);
        dirRow.setOrientation(LinearLayout.HORIZONTAL);
        dirField = new EditText(this);
        dirField.setText(currentDir);
        dirRow.addView(dirField, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button openBtn = new Button(this);
        openBtn.setText("Открыть");
        openBtn.setAllCaps(false);
        openBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openDir(dirField.getText().toString().trim());
            }
        });
        dirRow.addView(openBtn);
        col.addView(dirRow);

        browseList = new LinearLayout(this);
        browseList.setOrientation(LinearLayout.VERTICAL);
        col.addView(browseList);

        browseRaw = new TextView(this);
        browseRaw.setTextIsSelectable(true);
        browseRaw.setTextSize(11);
        browseRaw.setPadding(0, dp(6), 0, 0);
        col.addView(browseRaw);

        TextView evsLabel = new TextView(this);
        evsLabel.setText("4) Без HTTP и без root: системный сервис → путь к файлам → обычное чтение:");
        evsLabel.setTextSize(13);
        evsLabel.setPadding(0, dp(16), 0, dp(4));
        col.addView(evsLabel);

        LinearLayout evsRow = new LinearLayout(this);
        evsRow.setOrientation(LinearLayout.HORIZONTAL);
        addEvsButton(evsRow, "Регистратор\n(NOR/EVT/PHO/ADS)", EvsBridge.ACTION_DVR,
                new String[]{"", "NOR", "EVT", "PHO", "ADS"});
        addEvsButton(evsRow, "360°\n(CAM)", EvsBridge.ACTION_HD_360, new String[]{"", "CAM"});
        addEvsButton(evsRow, "Задняя\n(EVT)", EvsBridge.ACTION_HD_BACK, new String[]{"", "EVT"});
        col.addView(evsRow);

        evsStatus = new TextView(this);
        evsStatus.setTextIsSelectable(true);
        evsStatus.setTextSize(11);
        evsStatus.setPadding(0, dp(6), 0, 0);
        col.addView(evsStatus);

        evsList = new LinearLayout(this);
        evsList.setOrientation(LinearLayout.VERTICAL);
        col.addView(evsList);

        status = new TextView(this);
        status.setTextIsSelectable(true);
        status.setTextSize(12);
        status.setPadding(0, dp(12), 0, 0);
        status.setText("Готов. " + DvrTestClient.HOST + " — JSON порт " + DvrTestClient.JSON_PORT
                + ", файловый порт " + DvrTestClient.FILE_PORT + ".");

        ScrollView sv = new ScrollView(this);
        sv.addView(status);
        col.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(col);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private void testList(final int dirType, final int channel) {
        status.setText("Запрашиваю список (" + DvrTestClient.dirTypeName(dirType) + ", channel=" + channel + ")...");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final DvrTestClient.JsonResult r = DvrTestClient.getFileList(dirType, channel);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (!r.error.isEmpty()) {
                            status.setText("Ошибка: " + r.error);
                        } else {
                            status.setText("→ " + r.rawRequest + "\n←️ " + r.rawResponse);
                        }
                    }
                });
            }
        }).start();
    }

    private void testChain(final int dirType, final int channel) {
        status.setText("Цепочка getCalenderParam→getFileList (" + DvrTestClient.dirTypeName(dirType) + ")...");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final DvrTestClient.ChainResult r = DvrTestClient.getFileListAfterCalendar(dirType, channel);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (!r.error.isEmpty()) {
                            status.setText("Ошибка: " + r.error);
                        } else {
                            status.setText("1) getCalenderParam " + r.calStep
                                    + "\n\n2) getFileList (то же соединение) " + r.listStep);
                        }
                    }
                });
            }
        }).start();
    }

    private void testListMimicOkHttp(final int dirType, final int channel) {
        status.setText("Запрашиваю (заголовки как у OkHttp) (" + DvrTestClient.dirTypeName(dirType) + ")...");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final DvrTestClient.JsonResult r = DvrTestClient.getFileListMimicOkHttp(dirType, channel);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (!r.error.isEmpty()) {
                            status.setText("Ошибка: " + r.error);
                        } else {
                            status.setText("→ " + r.rawRequest + "\n←️ " + r.rawResponse);
                        }
                    }
                });
            }
        }).start();
    }

    private void testListSingleWrite(final int dirType, final int channel) {
        status.setText("Запрашиваю (один write()) (" + DvrTestClient.dirTypeName(dirType) + ")...");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final DvrTestClient.JsonResult r = DvrTestClient.getFileListSingleWrite(dirType, channel);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (!r.error.isEmpty()) {
                            status.setText("Ошибка: " + r.error);
                        } else {
                            status.setText("→ " + r.rawRequest + "\n←️ " + r.rawResponse);
                        }
                    }
                });
            }
        }).start();
    }

    /**
     * 2026-12-22: кликабельный список вместо сырого JSON в status — разобранные FileEntry,
     * имя/размер/дата, кнопка "Скачать" на каждой строке (тот же проверенный downloadGet()
     * с прогрессом, что и в проводнике раздела 3). См. docs/CAR-FINDINGS.md, разделы Q/R/S.
     */
    private void loadFileList(final int dirType, final int channel) {
        int pageSize;
        try {
            pageSize = Integer.parseInt(pageSizeField.getText().toString().trim());
        } catch (NumberFormatException e) {
            pageSize = 100;
        }
        final int finalPageSize = pageSize;
        fileListContainer.removeAllViews();
        fileListStatus.setText("Запрашиваю список (" + DvrTestClient.dirTypeName(dirType)
                + ", pageSize=" + finalPageSize + ")...");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final DvrTestClient.FileListResult r = DvrTestClient.getFileListParsed(dirType, channel, finalPageSize);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        showFileListResult(r);
                    }
                });
            }
        }).start();
    }

    private final SimpleDateFormat fileTimeFmt = new SimpleDateFormat("dd.MM HH:mm:ss", Locale.US);

    private void showFileListResult(DvrTestClient.FileListResult r) {
        fileListContainer.removeAllViews();
        if (!r.error.isEmpty()) {
            fileListStatus.setText("Ошибка: " + r.error);
            return;
        }
        if (r.entries.isEmpty()) {
            fileListStatus.setText("Пусто. returnFileNum=" + r.returnFileNum + ", totalFileNum=" + r.totalFileNum
                    + "\nСырой ответ: " + r.rawResponse);
            return;
        }
        fileListStatus.setText("returnFileNum=" + r.returnFileNum + ", totalFileNum=" + r.totalFileNum
                + " (помни: сервер падает в 500 на больших pageSize — см. CAR-FINDINGS, раздел S)");
        for (final DvrTestClient.FileEntry e : r.entries) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, dp(4), 0, dp(4));

            TextView info = new TextView(this);
            String when = e.createTime > 0 ? fileTimeFmt.format(new Date(e.createTime * 1000L)) : "?";
            double mb = e.fileSize / 1048576.0;
            info.setText(e.fileName + "\n" + when + ", " + String.format(Locale.US, "%.1f", mb) + " МБ");
            info.setTextSize(11);
            row.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            final TextView prog = new TextView(this);
            prog.setTextSize(10);

            Button dlBtn = new Button(this);
            dlBtn.setText("Скачать");
            dlBtn.setAllCaps(false);
            dlBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    downloadFileEntry(e.filePath, e.fileName, prog);
                }
            });
            row.addView(dlBtn);

            fileListContainer.addView(row);
            fileListContainer.addView(prog);
        }
    }

    /** То же самое, что downloadEntry(), но путь — уже готовая полная ссылка из getFileList, не fs-путь. */
    private void downloadFileEntry(final String fullUrl, final String fileName, final TextView prog) {
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "UniZDvrTest");
        if (!dir.exists() && !dir.mkdirs()) {
            prog.setText("Не удалось создать папку " + dir);
            return;
        }
        final File dest = new File(dir, fileName);
        prog.setText("Скачивание: 0%");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    DvrTestClient.downloadGet(fullUrl, dest, new DvrTestClient.Progress() {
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
                                        prog.setText("Скачивание: " + (written * 100 / total) + "%  ("
                                                + written + " из " + total + " Б)");
                                    } else {
                                        prog.setText("Скачивание: " + written + " Б");
                                    }
                                }
                            });
                        }
                    });
                    final long size = dest.length();
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            prog.setText("Готово: " + dest.getAbsolutePath() + " (" + size + " Б)");
                        }
                    });
                } catch (final Throwable t) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            prog.setText("Ошибка: " + t.getClass().getSimpleName() + ": " + t.getMessage());
                        }
                    });
                }
            }
        }).start();
    }

    private void openDir(final String path) {
        currentDir = path.endsWith("/") ? path : path + "/";
        dirField.setText(currentDir);
        browseList.removeAllViews();
        browseRaw.setText("Открываю " + currentDir + "...");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final DvrTestClient.BrowseResult r = DvrTestClient.browse(currentDir);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        showBrowseResult(r);
                    }
                });
            }
        }).start();
    }

    private void showBrowseResult(DvrTestClient.BrowseResult r) {
        browseList.removeAllViews();
        if (!r.error.isEmpty()) {
            browseRaw.setText("Ошибка: " + r.error);
            return;
        }
        List<DvrTestClient.Entry> entries = r.entries;
        if (entries.isEmpty()) {
            browseRaw.setText("Ссылок-элементов не нашёл — сырой ответ сервера:\n" + r.rawResponse);
            return;
        }
        browseRaw.setText("Найдено элементов: " + entries.size());

        LinearLayout up = new LinearLayout(this);
        Button upBtn = new Button(this);
        upBtn.setText(".. (вверх)");
        upBtn.setAllCaps(false);
        upBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String p = currentDir;
                if (p.endsWith("/")) p = p.substring(0, p.length() - 1);
                int slash = p.lastIndexOf('/');
                openDir(slash > 0 ? p.substring(0, slash + 1) : "/");
            }
        });
        up.addView(upBtn);
        browseList.addView(up);

        for (final DvrTestClient.Entry e : entries) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, dp(4), 0, dp(4));

            Button nameBtn = new Button(this);
            nameBtn.setText(e.name + (e.isDir ? "/" : ""));
            nameBtn.setAllCaps(false);
            if (e.isDir) {
                nameBtn.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openDir(currentDir + e.name + "/");
                    }
                });
            }
            row.addView(nameBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            if (!e.isDir) {
                final TextView prog = new TextView(this);
                Button saveBtn = new Button(this);
                saveBtn.setText("Сохранить");
                saveBtn.setAllCaps(false);
                saveBtn.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        downloadEntry(currentDir + e.name, e.name, prog);
                    }
                });
                row.addView(saveBtn);
                browseList.addView(row);
                browseList.addView(prog);
            } else {
                browseList.addView(row);
            }
        }
    }

    private void downloadEntry(final String fullFsPath, final String fileName, final TextView prog) {
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "UniZDvrTest");
        if (!dir.exists() && !dir.mkdirs()) {
            prog.setText("Не удалось создать папку " + dir);
            return;
        }
        final File dest = new File(dir, fileName);
        final String requestPath = DvrTestClient.downloadPathFor(fullFsPath);
        prog.setText("Скачивание: 0%");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    DvrTestClient.downloadGet(requestPath, dest, new DvrTestClient.Progress() {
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
                                        prog.setText("Скачивание: " + (written * 100 / total) + "%  ("
                                                + written + " из " + total + " Б)");
                                    } else {
                                        prog.setText("Скачивание: " + written + " Б");
                                    }
                                }
                            });
                        }
                    });
                    final long size = dest.length();
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            prog.setText("Готово: " + dest.getAbsolutePath() + " (" + size + " Б)");
                        }
                    });
                } catch (final Throwable t) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            prog.setText("Ошибка: " + t.getClass().getSimpleName() + ": " + t.getMessage());
                        }
                    });
                }
            }
        }).start();
    }

    private void addEvsButton(LinearLayout row, String label, final String action, final String[] subdirs) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                evsBind(action, subdirs);
            }
        });
        row.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    }

    /**
     * READ_EXTERNAL_STORAGE реально выдан (а не просто запрошен) + что Android вообще видит
     * как подключённые диски (StorageManager.getStorageVolumes) — на случай, если наш
     * диск с регистратором/камерой зарегистрирован не как обычный публичный том, и для него
     * нет ни /mnt/media_rw/..., ни /storage/... в привычном смысле.
     */
    private String diagStorageAccess() {
        StringBuilder sb = new StringBuilder();
        boolean granted = Build.VERSION.SDK_INT < 23
                || checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        sb.append("READ_EXTERNAL_STORAGE выдан: ").append(granted).append("\n");
        try {
            StorageManager sm = (StorageManager) getSystemService(STORAGE_SERVICE);
            List<StorageVolume> vols = sm.getStorageVolumes();
            sb.append("StorageManager видит томов: ").append(vols.size()).append("\n");
            for (StorageVolume v : vols) {
                String path = "?";
                try {
                    if (Build.VERSION.SDK_INT >= 30) {
                        File dir = v.getDirectory();
                        path = dir != null ? dir.getAbsolutePath() : "(getDirectory()=null)";
                    } else {
                        // На API<30 getPath() скрыт (@hide), достаём рефлексией.
                        java.lang.reflect.Method m = StorageVolume.class.getMethod("getPath");
                        Object p = m.invoke(v);
                        path = String.valueOf(p);
                    }
                } catch (Throwable t) {
                    path = "(не удалось получить путь: " + t + ")";
                }
                sb.append("  том: \"").append(v.getDescription(this)).append("\""
                        + " state=").append(v.getState())
                        .append(" removable=").append(v.isRemovable())
                        .append(" path=").append(path).append("\n");
            }
        } catch (Throwable t) {
            sb.append("StorageManager ошибка: ").append(t).append("\n");
        }
        return sb.toString();
    }

    private void evsBind(final String action, final String[] subdirs) {
        evsList.removeAllViews();
        evsStatus.setText("Биндюсь к " + action + "...");
        EvsBridge.bindAndGetRoot(this, action, new EvsBridge.RootCallback() {
            @Override
            public void onResult(final String root, final String error) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (root == null) {
                            evsStatus.setText(action + " → ошибка: " + error);
                            return;
                        }
                        if (root.isEmpty()) {
                            evsStatus.setText(action + " → сервис подключился, но вернул ПУСТОЙ root "
                                    + "(локального пути у него нет — видимо, этот сервис отдаёт только сетевой модуль)");
                            return;
                        }
                        evsStatus.setText(action + " → root = " + root + "\n" + diagStorageAccess()
                                + "\nЛистаю " + Arrays.toString(subdirs) + "...");
                        listEvsFiles(root, subdirs);
                    }
                });
            }
        });
    }

    /**
     * /mnt/media_rw/X — сырая точка монтирования vold, обычно читается только системными
     * процессами (media_rw группа). Android обычно подсовывает тот же диск приложениям через
     * FUSE-прослойку /storage/X с проверкой обычного READ_EXTERNAL_STORAGE. Пробуем оба пути.
     */
    private static List<String> evsRootCandidates(String root) {
        List<String> out = new java.util.ArrayList<>();
        out.add(root);
        String prefix = "/mnt/media_rw/";
        if (root.startsWith(prefix)) {
            out.add("/storage/" + root.substring(prefix.length()));
        }
        return out;
    }

    private void listEvsFiles(final String root, final String[] subdirs) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final StringBuilder summary = new StringBuilder();
                final List<File> all = new java.util.ArrayList<>();
                for (String candidateRoot : evsRootCandidates(root)) {
                    summary.append("— пробую корень: ").append(candidateRoot).append("\n");
                    for (String sub : subdirs) {
                        boolean isRootItself = sub.isEmpty();
                        File dir = isRootItself ? new File(candidateRoot) : new File(candidateRoot + "/" + sub);
                        File[] files = dir.listFiles();
                        String label = isRootItself ? "(сам корень)" : sub;
                        if (files == null) {
                            summary.append("  ").append(label).append(": ").append(dir.getAbsolutePath())
                                    .append(" — нет доступа/не существует\n");
                            continue;
                        }
                        if (isRootItself) {
                            // Показываем реальные имена того, что лежит в корне — не гадаем по
                            // жёстко зашитым NOR/EVT/PHO/ADS/CAM из декомпиля, вдруг тут иначе.
                            StringBuilder names = new StringBuilder();
                            for (File f : files) {
                                names.append(f.isDirectory() ? "[папка] " : "[файл] ").append(f.getName()).append("; ");
                            }
                            summary.append("  ").append(label).append(": ").append(dir.getAbsolutePath())
                                    .append(" — ").append(files.length).append(" элементов: ").append(names).append("\n");
                        } else {
                            summary.append("  ").append(label).append(": ").append(dir.getAbsolutePath())
                                    .append(" — ").append(files.length).append(" файлов\n");
                        }
                        for (File f : files) if (f.isFile()) all.add(f);
                    }
                }
                Collections_sortByTime(all);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        evsStatus.setText(evsStatus.getText() + "\n" + summary);
                        showEvsFiles(all);
                    }
                });
            }
        }).start();
    }

    private static void Collections_sortByTime(List<File> files) {
        java.util.Collections.sort(files, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return Long.compare(b.lastModified(), a.lastModified());
            }
        });
    }

    private void showEvsFiles(List<File> files) {
        evsList.removeAllViews();
        if (files.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("Файлов не нашлось (или путь недоступен — см. сообщение выше).");
            evsList.addView(empty);
            return;
        }
        for (final File f : files) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, dp(4), 0, dp(4));

            TextView name = new TextView(this);
            name.setText(f.getName() + "  (" + f.length() + " Б)");
            name.setTextSize(12);
            row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            final TextView prog = new TextView(this);
            Button saveBtn = new Button(this);
            saveBtn.setText("Сохранить");
            saveBtn.setAllCaps(false);
            saveBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    evsCopyFile(f, prog);
                }
            });
            row.addView(saveBtn);
            evsList.addView(row);
            evsList.addView(prog);
        }
    }

    private void evsCopyFile(final File src, final TextView prog) {
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "UniZDvrTest");
        if (!dir.exists() && !dir.mkdirs()) {
            prog.setText("Не удалось создать папку " + dir);
            return;
        }
        final File dest = new File(dir, src.getName());
        prog.setText("Копирование: 0%");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    EvsBridge.copyFile(src, dest, new DvrTestClient.Progress() {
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
                                        prog.setText("Копирование: " + (written * 100 / total) + "%  ("
                                                + written + " из " + total + " Б)");
                                    } else {
                                        prog.setText("Копирование: " + written + " Б");
                                    }
                                }
                            });
                        }
                    });
                    final long size = dest.length();
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            prog.setText("Готово: " + dest.getAbsolutePath() + " (" + size + " Б)");
                        }
                    });
                } catch (final Throwable t) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            prog.setText("Ошибка: " + t.getClass().getSimpleName() + ": " + t.getMessage());
                        }
                    });
                }
            }
        }).start();
    }

    private void testDownload() {
        final String path = pathField.getText().toString().trim();
        if (path.isEmpty()) {
            status.setText("Сначала вставь filePath в поле выше.");
            return;
        }
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "UniZDvrTest");
        if (!dir.exists() && !dir.mkdirs()) {
            status.setText("Не удалось создать папку " + dir);
            return;
        }
        String name = "test_" + System.currentTimeMillis() + ".bin";
        final File dest = new File(dir, name);
        status.setText("Скачивание: 0%");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final long start = System.currentTimeMillis();
                try {
                    DvrTestClient.downloadGet(path, dest, new DvrTestClient.Progress() {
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
                                        status.setText("Скачивание: " + (written * 100 / total) + "%  ("
                                                + written + " из " + total + " Б)");
                                    } else {
                                        status.setText("Скачивание: " + written + " Б");
                                    }
                                }
                            });
                        }
                    });
                    final long ms = System.currentTimeMillis() - start;
                    final long size = dest.length();
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            status.setText("Готово: " + dest.getAbsolutePath() + "\n" + size + " Б за " + ms + " мс");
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
}
