package net.uniz.inspector;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Simple read-only folder viewer: type any path or tap a place found by the search. No copying, no deleting.
 * When a folder cannot be listed it says exactly why (does not exist, no permission, what ls says).
 */
public class BrowseActivity extends Activity {
    private static final int PAGE = 500;
    private EditText pathBox;
    private TextView info;
    private LinearLayout list;
    private File cur;
    private int shown;
    private List<File> items = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 12);
        col.setPadding(pad, Ui.TOP_PAD_PX, pad, pad);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.addView(Ui.button(this, "Назад", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        }));
        top.addView(Ui.button(this, "Вверх", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (cur != null && cur.getParentFile() != null) open(cur.getParentFile().getPath());
            }
        }));
        pathBox = new EditText(this);
        pathBox.setSingleLine(true);
        pathBox.setTextSize(16);
        pathBox.setImeOptions(EditorInfo.IME_ACTION_GO);
        pathBox.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                open(pathBox.getText().toString().trim());
                return true;
            }
        });
        top.addView(pathBox, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(Ui.button(this, "Открыть", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                open(pathBox.getText().toString().trim());
            }
        }));
        col.addView(top);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        LinearLayout quick = new LinearLayout(this);
        quick.setOrientation(LinearLayout.HORIZONTAL);
        List<String> places = new ArrayList<>(Arrays.asList("/storage", "/mnt", "/mnt/media_rw", "/sdcard", "/storage/emulated/0",
                "/data/media", "/mnt/runtime/default", "/oem", "/system/media", "/cache"));
        synchronized (Finder.roots) {
            for (String r : Finder.roots) if (!places.contains(r)) places.add(r);
        }
        for (final String p : places) {
            quick.addView(Ui.button(this, p, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    open(p);
                }
            }));
        }
        hs.addView(quick);
        col.addView(hs);

        info = new TextView(this);
        info.setTextSize(14);
        col.addView(info);

        ScrollView sv = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);
        col.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(col);

        String start = getIntent().getStringExtra("path");
        open(start != null ? start : "/storage");
    }

    private void line(String text, int color, final String openPath) {
        TextView t = new TextView(this);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextSize(15);
        t.setTextColor(color);
        t.setText(text);
        t.setPadding(Ui.dp(this, 6), Ui.dp(this, 5), Ui.dp(this, 6), Ui.dp(this, 5));
        if (openPath != null) {
            t.setClickable(true);
            t.setBackgroundColor(Color.rgb(235, 240, 250));
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    open(openPath);
                }
            });
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = 2;
        list.addView(t, lp);
    }

    private void open(String path) {
        if (path == null || path.isEmpty()) path = "/";
        cur = new File(path);
        pathBox.setText(path);
        list.removeAllViews();
        items.clear();
        shown = 0;
        StringBuilder sb = new StringBuilder();
        sb.append(path).append(": ");
        if (!cur.exists()) {
            sb.append("не существует (или скрыта от этого приложения). ls: ").append(Finder.run("ls -ld " + path));
            info.setText(sb);
            return;
        }
        if (!cur.isDirectory()) {
            sb.append("файл, ").append(Finder.fmtSize(cur.length())).append(", изменён ").append(Finder.fmtDate(cur.lastModified()))
                    .append(", читается ").append(cur.canRead());
            info.setText(sb);
            return;
        }
        File[] kids = null;
        try {
            kids = cur.listFiles();
        } catch (Throwable ignore) {
        }
        sb.append("папка, читается ").append(cur.canRead()).append(", открывается ").append(cur.canExecute());
        if (kids == null) {
            sb.append(", СОДЕРЖИМОЕ НЕДОСТУПНО.\nls -ld: ").append(Finder.run("ls -ld " + path))
                    .append("\nls -la: ").append(Finder.run("ls -la " + path + " | head -20"));
            info.setText(sb);
            line("(содержимое недоступно этому приложению)", Color.RED, null);
            return;
        }
        Arrays.sort(kids, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        Collections.addAll(items, kids);
        sb.append(", элементов ").append(kids.length);
        info.setText(sb);
        more();
    }

    private void more() {
        int end = Math.min(items.size(), shown + PAGE);
        for (int i = shown; i < end; i++) {
            File f = items.get(i);
            if (f.isDirectory()) {
                String[] sub = null;
                try {
                    sub = f.list();
                } catch (Throwable ignore) {
                }
                line("📁 " + f.getName() + "/   " + (sub == null ? "(закрыта)" : sub.length + " эл."), Color.rgb(0, 60, 140), f.getPath());
            } else {
                line("   " + f.getName() + "   " + Finder.fmtSize(f.length()) + "   " + Finder.fmtDate(f.lastModified()),
                        Color.BLACK, null);
            }
        }
        shown = end;
        if (shown < items.size()) {
            TextView b = new TextView(this);
            b.setText("Показать ещё (" + (items.size() - shown) + ")");
            b.setTextSize(16);
            b.setTextColor(Color.rgb(0, 60, 140));
            b.setPadding(10, 14, 10, 14);
            final TextView self = b;
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    list.removeView(self);
                    more();
                }
            });
            list.addView(b);
        }
    }
}
