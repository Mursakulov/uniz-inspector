package net.uniz.inspector;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Shows the device data report with the same three actions as PhoneDrop diagnostics. */
public class DataActivity extends Activity {
    private static final int REQ_WRITE = 7;
    /** Above this many characters Binder (clipboard, Intent extras) may throw TransactionTooLargeException. */
    private static final int MAX_IPC_CHARS = 90000;
    /** Only the beginning is drawn on screen: a multi-megabyte TextView is slow; copy/save always use the full text. */
    private static final int MAX_SHOWN_CHARS = 60000;
    private TextView body;
    private TextView note;
    private volatile String report = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 12);
        col.setPadding(pad, Ui.TOP_PAD_PX, pad, pad);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout buttons2 = new LinearLayout(this);
        buttons2.setOrientation(LinearLayout.HORIZONTAL);
        buttons.addView(Ui.button(this, "Назад", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        }));
        buttons.addView(Ui.button(this, "Обновить", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                load();
            }
        }));
        buttons.addView(Ui.button(this, "Копировать", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (report.length() > MAX_IPC_CHARS) {
                    // the system clipboard and Intent extras go through Binder (about 1 MB limit): a huge report crashes there
                    note.setText("Отчёт слишком большой для буфера обмена (" + report.length() / 1000 + " тыс. символов). Сохранено в файл: " + saveNow());
                    return;
                }
                try {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(ClipData.newPlainText("UniZ Inspector", report));
                    note.setText("Скопировано в буфер обмена.");
                } catch (Throwable t) {
                    note.setText("Буфер обмена не принял отчёт (" + t.getClass().getSimpleName() + "). Сохранено в файл: " + saveNow());
                }
            }
        }));
        buttons2.addView(Ui.button(this, "Поделиться", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (Actions.shareBroken(DataActivity.this)) {
                    note.setText(Actions.SHARE_BROKEN_NOTE + saveNow());
                    return;
                }
                if (report.length() > MAX_IPC_CHARS) {
                    note.setText("Отчёт слишком большой, чтобы передать его текстом (" + report.length() / 1000
                            + " тыс. символов). Сохранено в файл: " + saveNow() + "  Отправьте этот файл любым способом (например, через PhoneDrop).");
                    return;
                }
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("text/plain");
                i.putExtra(Intent.EXTRA_TEXT, report);
                try {
                    startActivity(Intent.createChooser(i, "Поделиться отчётом"));
                } catch (Throwable t) {
                    note.setText("Нет приложения для отправки. Используйте «Копировать» или «Сохранить в файл». " + t);
                }
            }
        }));
        buttons2.addView(Ui.button(this, "Сохранить в файл", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveClicked();
            }
        }));
        col.addView(buttons);
        col.addView(buttons2);

        note = new TextView(this);
        note.setTextSize(15);
        col.addView(note);

        ScrollView scroll = new ScrollView(this);
        body = Ui.monoPlain(this, "Собираю данные...");
        scroll.addView(body);
        col.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(col);
        load();
    }

    private void load() {
        body.setText("Собираю данные...");
        body.post(new Runnable() {
            @Override
            public void run() {
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        final String r = Privacy.scrub(Report.build(DataActivity.this));
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                report = r;
                                body.setText(r.length() > MAX_SHOWN_CHARS
                                        ? r.substring(0, MAX_SHOWN_CHARS) + "\n\n…(на экране показано " + MAX_SHOWN_CHARS / 1000
                                        + " тыс. символов из " + r.length() / 1000 + " тыс.; полный отчёт: «Сохранить в файл»)…"
                                        : r);
                                note.setText("Отчёт готов: " + r.length() / 1000 + " тыс. символов. Личные идентификаторы (VIN, ICCID/IMSI, TUID, координаты, MAC) скрыты.");
                            }
                        });
                    }
                }).start();
            }
        });
    }

    private void saveClicked() {
        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_WRITE);
            return;
        }
        save();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_WRITE) save();
    }

    private String saveNow() {
        return Actions.save(this, "report", report);
    }

    private void save() {
        String name = "uniz-inspector-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".txt";
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "UniZInspector");
        String where;
        try {
            if (!dir.exists() && !dir.mkdirs()) throw new Exception("не удалось создать папку " + dir);
            File f = new File(dir, name);
            write(f);
            where = f.getAbsolutePath();
        } catch (Throwable t) {
            try {
                File f = new File(getExternalFilesDir(null), name);
                write(f);
                where = f.getAbsolutePath() + " (в Загрузки не вышло: " + t + ")";
            } catch (Throwable t2) {
                where = "не удалось сохранить: " + t2;
            }
        }
        note.setText("Сохранено: " + where);
    }

    private void write(File f) throws Exception {
        FileOutputStream os = new FileOutputStream(f);
        try {
            os.write(report.getBytes("UTF-8"));
        } finally {
            os.close();
        }
    }
}
