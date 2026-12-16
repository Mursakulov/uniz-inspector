package net.uniz.inspector;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Screen "Поиск накопителей": every non-root route to the dash-cam microSD card, with a detailed log. */
public class FinderActivity extends Activity {
    private static final int REQ_PERM = 21;
    private static final int REQ_SAF = 22;
    private static final String PKG_FM = "com.chinatsp.filemanager";

    private final StringBuilder log = new StringBuilder();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView body;
    private TextView note;
    private volatile boolean dirty;
    private volatile boolean running;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Actions.askStorage(this, REQ_PERM);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 12);
        col.setPadding(pad, Ui.TOP_PAD_PX, pad, pad);

        ViewGroup r1 = row();
        r1.addView(Ui.button(this, "Назад", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        }));
        r1.addView(Ui.button(this, "▶ Искать накопители", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startSearch();
            }
        }));
        r1.addView(Ui.button(this, "■ Стоп", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Finder.cancel = true;
                note.setText("Останавливаю после текущего шага…");
            }
        }));
        r1.addView(Ui.button(this, "Просмотр папок", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(FinderActivity.this, BrowseActivity.class));
            }
        }));
        col.addView(r1);

        ViewGroup r2 = row();
        r2.addView(Ui.button(this, "Снимок A (до)", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                snap(true);
            }
        }));
        r2.addView(Ui.button(this, "Снимок B (после)", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                snap(false);
            }
        }));
        r2.addView(Ui.button(this, "Сравнить A и B", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                section("СРАВНЕНИЕ СНИМКОВ", Snap.diff());
            }
        }));
        r2.addView(Ui.button(this, "Наблюдатель 5 мин", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (Finder.watching()) {
                    Finder.stopWatch();
                    note.setText("Наблюдатель остановлен.");
                } else {
                    Finder.startWatch(5);
                    note.setText("Наблюдатель запущен на 5 минут: откройте регистратор, пролистайте ролики, вернитесь и нажмите «Журнал наблюдателя».");
                }
            }
        }));
        r2.addView(Ui.button(this, "Журнал наблюдателя", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                section("НАБЛЮДАТЕЛЬ: изменения носителей и монтирования", Finder.watchLog());
            }
        }));
        col.addView(r2);

        ViewGroup r3 = row();
        r3.addView(Ui.button(this, "Сосед по USB-сети", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runStep("СОСЕД ПО ВНУТРЕННЕЙ USB-СЕТИ (порты)", new Step() {
                    public void run(StringBuilder s) {
                        Finder.neighbors(s);
                    }
                });
            }
        }));
        r3.addView(Ui.button(this, "HTTP/RTSP проба соседа", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runStep("HTTP/RTSP ПРОБА 192.168.3.101", new Step() {
                    public void run(StringBuilder s) {
                        Finder.httpRtspProbe(s, "192.168.3.101");
                    }
                });
            }
        }));
        r3.addView(Ui.button(this, "SAF: выбрать папку", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_SAF);
                } catch (Throwable t) {
                    section("SAF", "Системный выбор папки не открылся: " + t + "\n");
                }
            }
        }));
        r3.addView(Ui.button(this, "SAF: съёмный том", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openRemovableVolume();
            }
        }));
        col.addView(r3);

        ViewGroup r4 = row();
        TextView lbl = new TextView(this);
        lbl.setText("Штатный файловый менеджер: ");
        lbl.setTextSize(16);
        r4.addView(lbl);
        List<String> acts = Finder.exportedActivities(getPackageManager(), PKG_FM);
        if (acts.isEmpty()) {
            TextView none = new TextView(this);
            none.setText("(com.chinatsp.filemanager не найден или нет открытых окон)");
            r4.addView(none);
        }
        for (final String cls : acts) {
            String sh = cls.substring(cls.lastIndexOf('.') + 1);
            r4.addView(Ui.button(this, sh, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    String r = Finder.openComponent(FinderActivity.this, PKG_FM, cls);
                    section("ОТКРЫТИЕ ШТАТНОГО МЕНЕДЖЕРА: " + cls, r + "\n");
                }
            }));
        }
        col.addView(r4);

        note = new TextView(this);
        note.setTextSize(15);
        col.addView(note);
        Actions.addRow(this, col, "finder", new Actions.Src() {
            @Override
            public String get() {
                synchronized (log) {
                    return log.toString();
                }
            }
        }, note);

        ScrollView scroll = new ScrollView(this);
        body = Ui.mono(this, "Нажмите «▶ Искать накопители». Поиск идёт в фоне, результат появляется по мере работы.\n"
                + "Ничего не записывается и не меняется: только чтение и перечисление.");
        scrollView = scroll;
        scroll.addView(body);
        col.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(col);
        tick();
    }

    private ScrollView scrollView;
    private boolean toEnd;

    private ViewGroup row() {
        return new Flow(this);
    }

    private void tick() {
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (dirty) {
                    dirty = false;
                    String t;
                    synchronized (log) {
                        t = log.length() > 150000 ? "…(начало журнала обрезано на экране; в «Копировать/Сохранить» оно есть)…\n"
                                + log.substring(log.length() - 150000) : log.toString();
                    }
                    body.setText(Privacy.scrub(t));
                    if (toEnd && scrollView != null) {
                        toEnd = false;
                        scrollView.post(new Runnable() {
                            @Override
                            public void run() {
                                scrollView.fullScroll(View.FOCUS_DOWN);
                            }
                        });
                    }
                }
                tick();
            }
        }, 700);
    }

    private interface Step {
        void run(StringBuilder s) throws Exception;
    }

    private void append(String title, String text) {
        synchronized (log) {
            log.append("\n=== ").append(title).append(" ===\n").append(text).append("\n");
            Store.finder = log.toString();
        }
        dirty = true;
    }

    private void section(String title, String text) {
        append(title, text);
        toEnd = true;
    }

    private void runStep(final String title, final Step st) {
        if (running) {
            note.setText("Уже идёт другая проверка, подождите.");
            return;
        }
        running = true;
        Finder.cancel = false;
        note.setText("Выполняется: " + title);
        new Thread(new Runnable() {
            @Override
            public void run() {
                StringBuilder s = new StringBuilder();
                try {
                    st.run(s);
                } catch (Throwable t) {
                    s.append("ошибка: ").append(t).append("\n");
                }
                append(title, s.toString());
                running = false;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        note.setText("Готово: " + title);
                    }
                });
            }
        }).start();
    }

    private void startSearch() {
        if (running) {
            note.setText("Поиск уже идёт.");
            return;
        }
        running = true;
        Finder.cancel = false;
        synchronized (log) {
            log.setLength(0);
            log.append("UniZ Inspector: поиск накопителей, ")
                    .append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date())).append("\n");
        }
        dirty = true;
        note.setText("Поиск идёт…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final Activity a = FinderActivity.this;
                phase("1/7 ТАБЛИЦЫ: монтирование, разделы, блочные устройства, MMC, USB", new Step() {
                    public void run(StringBuilder s) {
                        Finder.tables(s);
                    }
                });
                phase("2/7 ПУТИ: известные места карт и всё вложенное в /storage, /mnt", new Step() {
                    public void run(StringBuilder s) {
                        Finder.candidates(s);
                    }
                });
                phase("3/7 ТОМА: StorageManager и каталоги приложения на внешних томах", new Step() {
                    public void run(StringBuilder s) {
                        Finder.volumes(a, s);
                    }
                });
                phase("4/7 ИНДЕКС МЕДИА: какие файлы и где видит система (MediaStore)", new Step() {
                    public void run(StringBuilder s) {
                        Finder.mediaStore(a, s);
                    }
                });
                phase("5/7 ПРОВАЙДЕРЫ: CoagentMedia и все открытые провайдеры", new Step() {
                    public void run(StringBuilder s) {
                        Finder.providers(a, s);
                    }
                });
                phase("6/7 ОБХОД: поиск видео и фото по всем читаемым папкам", new Step() {
                    public void run(StringBuilder s) {
                        Finder.walk(s, 45);
                    }
                });
                phase("7/7 ИТОГ", new Step() {
                    public void run(StringBuilder s) {
                        summary(s);
                    }
                });
                running = false;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        note.setText(Finder.cancel ? "Остановлено." : "Поиск закончен. Сохраните журнал кнопкой «Сохранить в файл».");
                    }
                });
            }
        }).start();
    }

    private void phase(String title, Step st) {
        if (Finder.cancel) return;
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                note.setText("Поиск идёт…");
            }
        });
        StringBuilder s = new StringBuilder();
        try {
            st.run(s);
        } catch (Throwable t) {
            s.append("ошибка этапа: ").append(t).append("\n");
        }
        append(title, s.toString());
    }

    private void summary(StringBuilder s) {
        List<String> r;
        synchronized (Finder.roots) {
            r = new java.util.ArrayList<>(Finder.roots);
        }
        s.append("Читаемых мест найдено: ").append(r.size()).append("\n");
        boolean any = false;
        for (String p : r) {
            String l = p.toLowerCase(Locale.ROOT);
            boolean primary = l.equals("/sdcard") || l.startsWith("/storage/emulated") || l.startsWith("/storage/self")
                    || l.equals("/storage") || l.equals("/mnt") || l.startsWith("/mnt/runtime") || l.startsWith("/mnt/user")
                    || l.startsWith("/mnt/pass_through") || l.startsWith("/data/media") || l.equals("/cache") || l.equals("/oem")
                    || l.equals("/persist") || l.equals("/mnt/sdcard");
            if (!primary) {
                s.append("  ★ ").append(p).append("\n");
                any = true;
            }
        }
        if (!any) s.append("Кроме основной памяти и служебных папок других читаемых накопителей нет.\n");
        s.append("\nДальше: «Просмотр папок» открывает любое место из списка; «Наблюдатель» ловит появление карты, ")
                .append("когда вы открываете регистратор; «Сосед по USB-сети» проверяет второй модуль по внутренней сети.\n");
    }

    private void snap(boolean first) {
        final boolean f = first;
        runStep(f ? "СНИМОК A" : "СНИМОК B", new Step() {
            public void run(StringBuilder s) {
                int n = f ? Snap.takeA(FinderActivity.this) : Snap.takeB(FinderActivity.this);
                s.append("Снято строк состояния: ").append(n).append(" в ")
                        .append(f ? Snap.timeA : Snap.timeB).append("\n");
            }
        });
    }

    private void openRemovableVolume() {
        try {
            if (Build.VERSION.SDK_INT >= 24) {
                StorageManager sm = (StorageManager) getSystemService(Context.STORAGE_SERVICE);
                for (StorageVolume v : sm.getStorageVolumes()) {
                    if (v.isRemovable() && !v.isPrimary()) {
                        // API 29+: createOpenDocumentTreeIntent; Android 7-9 (the head unit): createAccessIntent(null) = whole volume
                        Intent i = Build.VERSION.SDK_INT >= 29 ? v.createOpenDocumentTreeIntent() : v.createAccessIntent(null);
                        if (i != null) {
                            startActivityForResult(i, REQ_SAF);
                            return;
                        }
                    }
                }
            }
            section("SAF: съёмный том", "Съёмных томов в списке StorageManager нет: система не видит ни одного съёмного тома.\n");
        } catch (Throwable t) {
            section("SAF: съёмный том", "ошибка: " + t + "\n");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_SAF) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                final Uri tree = data.getData();
                runStep("SAF: содержимое выбранной папки", new Step() {
                    public void run(StringBuilder s) {
                        Finder.safTree(getContentResolver(), tree, s);
                    }
                });
            } else {
                section("SAF", "Папка не выбрана (код " + resultCode + ").\n");
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERM) {
            boolean ok = grantResults.length > 0;
            for (int g : grantResults) if (g != android.content.pm.PackageManager.PERMISSION_GRANTED) ok = false;
            note.setText(ok ? "Доступ к памяти выдан." : "Доступ к памяти не выдан: поиск по папкам будет неполным.");
        }
    }
}
