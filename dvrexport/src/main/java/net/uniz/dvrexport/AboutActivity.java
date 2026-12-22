package net.uniz.dvrexport;

import android.app.Activity;
import android.os.Bundle;
import android.webkit.WebView;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Экран "О программе" — показывает assets/about.html (версия подставляется на лету). */
public class AboutActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WebView wv = new WebView(this);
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
}
