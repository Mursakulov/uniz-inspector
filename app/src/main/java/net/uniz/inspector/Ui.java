package net.uniz.inspector;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

final class Ui {
    /** The Uni-Z head unit draws its status bar over apps: ordinary screens start below it. */
    static final int TOP_PAD_PX = 72;

    private Ui() {
    }

    static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static Button button(Context c, String text, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(18);
        b.setOnClickListener(l);
        return b;
    }

    /** Same as mono, but not selectable: for very long texts (selectable TextView with 500+ KB is slow and fragile). */
    static TextView monoPlain(Context c, String text) {
        TextView t = mono(c, text);
        t.setTextIsSelectable(false);
        return t;
    }

    static TextView mono(Context c, String text) {
        TextView t = new TextView(c);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextSize(13);
        t.setTextColor(Color.BLACK);
        t.setText(text);
        t.setTextIsSelectable(true);
        return t;
    }
}
