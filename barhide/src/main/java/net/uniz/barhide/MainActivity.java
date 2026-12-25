package net.uniz.barhide;

import android.app.Activity;
import android.app.AppOpsManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Нужна только для первой настройки (выдать разрешения один раз) — дальше приложение работает
 * само по себе через BootReceiver, открывать эту активность каждый раз не требуется.
 */
public class MainActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        WatchdogReceiver.scheduleRepeating(this);
        BootReceiver.startService(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        buildUi(); // перерисовать статус разрешений после возврата из настроек
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(40, 40, 40, 40);
        root.setGravity(Gravity.CENTER_HORIZONTAL);

        addStatusLine(root, "Оверлей (поверх других приложений)", hasOverlayPermission());
        addStatusLine(root, "Доступ к данным об использовании", hasUsageAccess());

        if (!hasOverlayPermission()) {
            Button b = new Button(this);
            b.setText("Открыть настройки оверлея");
            b.setOnClickListener(v -> startActivity(new Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()))));
            root.addView(b);
        }

        if (!hasUsageAccess()) {
            Button b = new Button(this);
            b.setText("Открыть доступ к данным об использовании");
            b.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
            root.addView(b);
        }

        Button restart = new Button(this);
        restart.setText("Перезапустить сервис");
        restart.setOnClickListener(v -> BootReceiver.startService(this));
        root.addView(restart);

        TextView author = new TextView(this);
        author.setText(About.line(this));
        author.setTextSize(12);
        author.setTextColor(android.graphics.Color.DKGRAY);
        author.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams authorLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        authorLp.topMargin = 24;
        root.addView(author, authorLp);

        setContentView(root);
    }

    private void addStatusLine(LinearLayout root, String label, boolean granted) {
        TextView tv = new TextView(this);
        tv.setText((granted ? "[+] " : "[ ] ") + label);
        tv.setTextSize(16f);
        tv.setPadding(0, 12, 0, 12);
        root.addView(tv);
    }

    private boolean hasOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return Settings.canDrawOverlays(this);
        }
        return true; // до API 23 разрешение выдавалось при установке
    }

    private boolean hasUsageAccess() {
        AppOpsManager appOps = (AppOpsManager) getSystemService(APP_OPS_SERVICE);
        if (appOps == null) return false;
        int mode;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            mode = appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(), getPackageName());
        } else {
            mode = appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(), getPackageName());
        }
        return mode == AppOpsManager.MODE_ALLOWED;
    }
}
