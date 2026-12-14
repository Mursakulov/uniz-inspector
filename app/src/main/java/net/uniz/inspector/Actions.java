package net.uniz.inspector;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Environment;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Copy / share / save-to-file row used by the new screens. Text is passed through Privacy.scrub once, here. */
final class Actions {
    /** Above this size Binder (clipboard, Intent extras) may throw TransactionTooLargeException. */
    static final int MAX_IPC_CHARS = 90000;

    interface Src {
        String get();
    }

    private Actions() {
    }

    /** Asks for storage permissions once; harmless if already granted or if the system refuses. */
    static void askStorage(Activity a, int req) {
        if (Build.VERSION.SDK_INT < 23) return;
        try {
            if (a.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                    || a.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                a.requestPermissions(new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE,
                        android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, req);
            }
        } catch (Throwable ignore) {
        }
    }

    static boolean hasRead(Context c) {
        if (Build.VERSION.SDK_INT < 23) return true;
        return c.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    static void addRow(final Activity a, LinearLayout parent, final String tag, final Src src, final TextView note) {
        ViewGroup row = new Flow(a);
        row.addView(Ui.button(a, "Копировать", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String text = Privacy.scrub(src.get());
                if (text.length() > MAX_IPC_CHARS) {
                    note.setText("Текст слишком большой для буфера обмена (" + text.length() / 1000 + " тыс. символов). Сохранено в файл: " + save(a, tag, text));
                    return;
                }
                try {
                    ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(ClipData.newPlainText("UniZ Inspector", text));
                    note.setText("Скопировано в буфер обмена.");
                } catch (Throwable t) {
                    note.setText("Буфер обмена не принял текст (" + t.getClass().getSimpleName() + "). Сохранено в файл: " + save(a, tag, text));
                }
            }
        }));
        row.addView(Ui.button(a, "Поделиться", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String text = Privacy.scrub(src.get());
                if (shareBroken(a)) {
                    note.setText(SHARE_BROKEN_NOTE + save(a, tag, text));
                    return;
                }
                if (text.length() > MAX_IPC_CHARS) {
                    note.setText("Текст слишком большой, чтобы передать его как текст (" + text.length() / 1000 + " тыс. символов). Сохранено в файл: "
                            + save(a, tag, text) + "  Отправьте этот файл любым способом.");
                    return;
                }
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("text/plain");
                i.putExtra(Intent.EXTRA_TEXT, text);
                try {
                    a.startActivity(Intent.createChooser(i, "Поделиться"));
                } catch (Throwable t) {
                    note.setText("Нет приложения для отправки. Используйте «Копировать» или «Сохранить». " + t);
                }
            }
        }));
        row.addView(Ui.button(a, "Сохранить в файл", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                note.setText("Сохранено: " + save(a, tag, src.get()));
            }
        }));
        parent.addView(row);
    }

    /** The head unit's system "Share" window closes the calling app (back to the car's home screen), so it is not opened there. */
    static boolean shareBroken(Activity a) {
        if (android.os.Build.VERSION.SDK_INT <= 28) return true;
        try {
            a.getPackageManager().getPackageInfo("com.chinatsp.dvrcamera", 0);
            return true;
        } catch (Throwable ignore) {
            return false;
        }
    }

    static final String SHARE_BROKEN_NOTE = "Системное окно «Поделиться» на магнитоле закрывает приложение и выбрасывает на главный экран, поэтому здесь оно не открывается. Отчёт сохранён в файл: ";

    static String save(Activity a, String tag, String text) {
        String clean = Privacy.scrub(text);
        String name = "uniz-inspector-" + tag + "-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".txt";
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "UniZInspector");
        try {
            if (!dir.exists() && !dir.mkdirs()) throw new Exception("не удалось создать папку " + dir);
            File f = new File(dir, name);
            write(f, clean);
            return f.getAbsolutePath();
        } catch (Throwable t) {
            try {
                File f = new File(a.getExternalFilesDir(null), name);
                write(f, clean);
                return f.getAbsolutePath() + " (в Загрузки не вышло: " + t + ")";
            } catch (Throwable t2) {
                return "не удалось сохранить: " + t2;
            }
        }
    }

    private static void write(File f, String text) throws Exception {
        FileOutputStream os = new FileOutputStream(f);
        try {
            os.write(text.getBytes("UTF-8"));
        } finally {
            os.close();
        }
    }
}
