package net.uniz.dvrtest;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;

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
    private TextView status;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_WRITE);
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
                    testList(dirType);
                }
            });
            catRow.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        col.addView(catRow);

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

    private void testList(final int dirType) {
        status.setText("Запрашиваю список (" + DvrTestClient.dirTypeName(dirType) + ")...");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final DvrTestClient.JsonResult r = DvrTestClient.getFileList(dirType);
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
