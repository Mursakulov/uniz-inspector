package net.uniz.dvrexport;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.webkit.WebView;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Экран "О программе" — показывает assets/about.html (версия подставляется на лету). */
public class AboutActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        WebView wv = new WebView(this);
        wv.setPadding(0, dp(80), 0, 0);
        wv.setClipToPadding(false);
        String html;
        try {
            InputStream in = getAssets().open("about.html");
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[4096];
            int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
            in.close();
            html = bo.toString("UTF-8").replace("{{ABOUT}}", About.line(this));
        } catch (IOException e) {
            html = "<h3>about.html missing</h3>";
        }
        wv.loadDataWithBaseURL("file:///android_asset/", html, "text/html", "UTF-8", null);
        setContentView(wv);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
