package net.uniz.dvrexport;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.List;

/**
 * Экран "Отправить на телефон" — поднимает маленький HTTP-сервер ({@link SendToPhoneServer}),
 * раздающий уже скачанные с регистратора файлы (см. {@code EXTRA_DIR}) телефону по Wi-Fi.
 * Показывает QR-код (как в PhoneDrop, только магнитола тут не принимает, а отдаёт файлы) —
 * предполагается та же сеть, что уже используется для ADB (магнитола подключена к хотспоту
 * телефона).
 */
public class SendToPhoneActivity extends Activity {
    static final String EXTRA_DIR = "dir";

    private SendToPhoneServer server;
    private File dir;
    private String token;

    private ImageView qrView;
    private TextView urlView;
    private TextView statusView;
    private TextView filesView;
    private int totalCount;
    private int sentCount;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refreshUi();
            ui.postDelayed(this, 3000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String path = getIntent().getStringExtra(EXTRA_DIR);
        dir = path != null ? new File(path) : null;
        token = randomToken();

        ScrollView scroll = new ScrollView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = dp(20);
        page.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("Отправить на телефон");
        title.setTextSize(18);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        page.addView(title, matchWrap());

        statusView = new TextView(this);
        statusView.setTextSize(14);
        statusView.setGravity(Gravity.CENTER_HORIZONTAL);
        statusView.setPadding(0, dp(8), 0, dp(12));
        page.addView(statusView, matchWrap());

        qrView = new ImageView(this);
        LinearLayout.LayoutParams qrLp = new LinearLayout.LayoutParams(dp(220), dp(220));
        page.addView(qrView, qrLp);

        urlView = new TextView(this);
        urlView.setTextSize(13);
        urlView.setTextColor(Color.DKGRAY);
        urlView.setGravity(Gravity.CENTER_HORIZONTAL);
        urlView.setPadding(0, dp(12), 0, dp(4));
        urlView.setTextIsSelectable(true);
        page.addView(urlView, matchWrap());

        filesView = new TextView(this);
        filesView.setTextSize(13);
        filesView.setTextColor(Color.DKGRAY);
        filesView.setPadding(0, dp(12), 0, 0);
        page.addView(filesView, matchWrap());

        Button closeBtn = new Button(this);
        closeBtn.setAllCaps(false);
        closeBtn.setText("Готово");
        LinearLayout.LayoutParams closeLp = matchWrap();
        closeLp.topMargin = dp(16);
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        page.addView(closeBtn, closeLp);

        scroll.addView(page, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(scroll);
        TopInset.apply(page);

        if (dir == null || !dir.isDirectory()) {
            statusView.setText("Нет файлов для отправки.");
            return;
        }
        File[] files = dir.listFiles();
        totalCount = files == null ? 0 : files.length;
        sentCount = 0;
        updateFilesText();

        server = new SendToPhoneServer(dir, token, new SendToPhoneServer.Listener() {
            @Override
            public void onFileSent(final String name, final long size) {
                // Память на магнитоле маленькая — файл уже удалён сервером сразу после отправки
                // (см. SendToPhoneServer.serveFile); здесь только обновляем счётчик на экране.
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        sentCount++;
                        updateFilesText();
                    }
                });
            }
        });
        try {
            server.start(new int[]{8080, 8081, 8082, 8083, 8084, 8085, 0});
        } catch (IOException e) {
            statusView.setText("Не удалось запустить сервер: " + e.getMessage());
        }
    }

    private void updateFilesText() {
        if (sentCount >= totalCount && totalCount > 0) {
            filesView.setText("Отправлено и удалено с магнитолы: " + sentCount + " из " + totalCount
                    + ". Можно закрыть это окно.");
        } else {
            filesView.setText("Отправлено: " + sentCount + " из " + totalCount
                    + " (каждый файл удаляется с магнитолы сразу после отправки).");
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshUi();
        ui.postDelayed(tick, 3000);
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(tick);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (server != null) server.stop();
        // Файлы, подготовленные для отправки, — временные, после закрытия экрана больше не нужны.
        if (dir != null) deleteRecursive(dir);
    }

    private void refreshUi() {
        if (server == null || !server.isRunning()) return;
        List<NetUtil.Addr> addrs = NetUtil.candidates();
        String url = "";
        if (!addrs.isEmpty()) {
            url = "http://" + addrs.get(0).ip + ":" + server.port() + "/?k=" + token;
        }
        urlView.setText(url);
        if (url.isEmpty()) {
            qrView.setImageBitmap(null);
            statusView.setText("Нет Wi-Fi. Подключите магнитолу к точке доступа телефона и подождите "
                    + "несколько секунд.");
        } else {
            qrView.setImageBitmap(QrUtil.make(url, dp(220)));
            statusView.setText("Наведите камеру телефона на QR-код — откроется список файлов.");
        }
    }

    private static String randomToken() {
        String alphabet = "abcdefghjkmnpqrstuvwxyz23456789";
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            sb.append(alphabet.charAt(r.nextInt(alphabet.length())));
        }
        return sb.toString();
    }

    private static void deleteRecursive(File f) {
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) deleteRecursive(c);
            }
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
