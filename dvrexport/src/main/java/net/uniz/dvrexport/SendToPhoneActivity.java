package net.uniz.dvrexport;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

/**
 * Экран "Отправить на телефон" — поднимает маленький HTTP-сервер ({@link SendToPhoneServer}),
 * который отдаёт телефону файлы прямо с регистратора (без сохранения на магнитоле — см.
 * {@link SendToPhoneServer}). Список файлов приходит из {@code MainActivity} тремя
 * параллельными массивами ({@code EXTRA_NAMES}/{@code EXTRA_PATHS}/{@code EXTRA_SIZES}), экран
 * поднимает сервер и показывает QR сразу же, без какой-либо подготовительной загрузки — как
 * в PhoneDrop, только магнитола тут не принимает, а отдаёт файлы.
 */
public class SendToPhoneActivity extends Activity {
    private static final String TAG = "SendToPhone";
    static final String EXTRA_NAMES = "names";
    static final String EXTRA_PATHS = "paths";
    static final String EXTRA_SIZES = "sizes";

    // Было 3000мс (задача #25, тест в машине 23.12, b103: QR появлялся с задержкой ~10с). Это
    // собственный опрос наличия Wi-Fi-адреса поверх реального времени подключения к хотспоту
    // телефона (которое наш код не контролирует) — опрос сам по себе добавлял до 3с задержки.
    // Опрос NetUtil.candidates() дешёвый (просто чтение сетевых интерфейсов), поэтому интервал
    // можно сильно уменьшить, не добавляя заметной нагрузки.
    private static final long TICK_INTERVAL_MS = 300;

    private SendToPhoneServer server;
    private List<DvrClient.FileInfo> files;
    private String token;

    private ImageView qrView;
    private TextView urlView;
    private TextView statusView;
    private TextView filesView;
    private int totalCount;
    private int sentCount;

    private long screenOpenedAtMs;
    private boolean addressLoggedOnce = false;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refreshUi();
            ui.postDelayed(this, TICK_INTERVAL_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        T.init(this);
        screenOpenedAtMs = SystemClock.elapsedRealtime();
        Log.i(TAG, "onCreate: экран открыт, замеряем время до появления Wi-Fi-адреса");
        String[] names = getIntent().getStringArrayExtra(EXTRA_NAMES);
        String[] paths = getIntent().getStringArrayExtra(EXTRA_PATHS);
        long[] sizes = getIntent().getLongArrayExtra(EXTRA_SIZES);
        files = new ArrayList<>();
        if (names != null && paths != null) {
            for (int i = 0; i < names.length && i < paths.length; i++) {
                DvrClient.FileInfo f = new DvrClient.FileInfo();
                f.fileName = names[i];
                f.filePath = paths[i];
                f.fileSize = (sizes != null && i < sizes.length) ? sizes[i] : -1;
                files.add(f);
            }
        }
        token = randomToken();

        ScrollView scroll = new ScrollView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = dp(20);
        page.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText(T.t("Отправить на телефон", "Telefona göndər", "Send to phone"));
        title.setTextSize(18);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        page.addView(title, matchWrap());

        statusView = new TextView(this);
        statusView.setTextSize(20); // крупнее (24.12.2026, по просьбе Ceyhun)
        statusView.setGravity(Gravity.CENTER_HORIZONTAL);
        statusView.setPadding(0, dp(8), 0, dp(12));
        page.addView(statusView, matchWrap());

        qrView = new ImageView(this);
        LinearLayout.LayoutParams qrLp = new LinearLayout.LayoutParams(dp(220), dp(220));
        page.addView(qrView, qrLp);

        urlView = new TextView(this);
        urlView.setTextSize(15);
        urlView.setTextColor(Color.DKGRAY);
        urlView.setGravity(Gravity.CENTER_HORIZONTAL);
        urlView.setPadding(0, dp(12), 0, dp(4));
        urlView.setTextIsSelectable(true);
        page.addView(urlView, matchWrap());

        filesView = new TextView(this);
        filesView.setTextSize(21); // крупнее, второй заход (24.12.2026, по просьбе Ceyhun — 17 оказалось мало заметно)
        filesView.setTextColor(Color.DKGRAY);
        filesView.setPadding(0, dp(12), 0, 0);
        page.addView(filesView, matchWrap());

        Button closeBtn = new Button(this);
        closeBtn.setAllCaps(false);
        closeBtn.setText(T.t("Готово", "Hazır", "Done"));
        // Значительно крупнее (24.12.2026, по просьбе Ceyhun) — раньше размер вообще не задавался,
        // кнопка была на системном размере по умолчанию (мелкая).
        closeBtn.setTextSize(22);
        closeBtn.setPadding(dp(16), dp(16), dp(16), dp(16));
        closeBtn.setTextColor(Color.WHITE);
        closeBtn.setTypeface(closeBtn.getTypeface(), Typeface.BOLD);
        closeBtn.setBackground(UiStyle.volumetricDrawable(UiStyle.STORAGE_CARD_COLOR, dp(14), dp(1)));
        if (Build.VERSION.SDK_INT >= 21) closeBtn.setElevation(dp(4));
        // Ширина кнопки = ширине QR-кода (dp(220) ниже), а не во весь экран: на широком
        // landscape-экране магнитолы MATCH_PARENT растягивал кнопку во весь край, что смотрелось
        // несоразмерно компактному QR-блоку сверху (обсуждение 24.12.2026).
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(dp(220), ViewGroup.LayoutParams.WRAP_CONTENT);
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

        if (files.isEmpty()) {
            statusView.setText(T.t("Нет файлов для отправки.", "Göndəriləcək fayl yoxdur.",
                    "No files to send."));
            return;
        }
        totalCount = files.size();
        sentCount = 0;
        updateFilesText();

        server = new SendToPhoneServer(files, token, new SendToPhoneServer.Listener() {
            @Override
            public void onFileSent(final String name, final long size) {
                // Файл шёл напрямую с регистратора в сокет телефона — на магнитоле ничего не
                // лежало и удалять нечего, здесь только обновляем счётчик на экране.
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
            statusView.setText(String.format(T.t(
                    "Не удалось запустить сервер: %1$s", "Server işə salına bilmədi: %1$s",
                    "Could not start the server: %1$s"), e.getMessage()));
        }
    }

    private void updateFilesText() {
        if (sentCount >= totalCount && totalCount > 0) {
            filesView.setText(String.format(T.t(
                    "Отправлено: %1$d из %2$d. Можно закрыть это окно.",
                    "Göndərildi: %1$d/%2$d. Bu pəncərəni bağlaya bilərsiniz.",
                    "Sent: %1$d of %2$d. You can close this screen."),
                    sentCount, totalCount));
        } else {
            filesView.setText(String.format(T.t(
                    "Отправлено: %1$d из %2$d (файлы идут напрямую с регистратора, не сохраняясь на магнитоле).",
                    "Göndərildi: %1$d/%2$d (fayllar birbaşa videoqeydediciden gəlir, maqnitolada saxlanmır).",
                    "Sent: %1$d of %2$d (files stream straight from the DVR, nothing is stored on the head unit)."),
                    sentCount, totalCount));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshUi();
        ui.postDelayed(tick, TICK_INTERVAL_MS);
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
    }

    private void refreshUi() {
        if (server == null || !server.isRunning()) return;
        List<NetUtil.Addr> addrs = NetUtil.candidates();
        String url = "";
        if (!addrs.isEmpty()) {
            url = "http://" + addrs.get(0).ip + ":" + server.port() + "/?k=" + token;
        }
        urlView.setText(url);
        if (!url.isEmpty() && !addressLoggedOnce) {
            addressLoggedOnce = true;
            long elapsed = SystemClock.elapsedRealtime() - screenOpenedAtMs;
            // Задача #25: этот лог отвечает на вопрос, сколько из задержки появления QR —
            // реальное время подключения к Wi-Fi-хотспоту телефона (нашим кодом не управляется),
            // а сколько — собственный опрос (TICK_INTERVAL_MS). adb logcat -s SendToPhone.
            Log.i(TAG, "Wi-Fi-адрес появился через " + elapsed
                    + "мс после открытия экрана (ip=" + addrs.get(0).ip + ")");
        }
        if (url.isEmpty()) {
            qrView.setImageBitmap(null);
            statusView.setText(T.t(
                    "Нет Wi-Fi. Подключите магнитолу к точке доступа телефона и подождите несколько секунд.",
                    "Wi-Fi yoxdur. Maqnitolanı telefonun hotspotuna qoşun və bir neçə saniyə gözləyin.",
                    "No Wi-Fi. Connect the head unit to the phone's hotspot and wait a few seconds."));
        } else {
            qrView.setImageBitmap(QrUtil.make(url, dp(220)));
            statusView.setText(T.t(
                    "Наведите камеру телефона на QR-код — откроется список файлов.",
                    "Telefonunuzun kamerasını QR-koda yönəldin — fayl siyahısı açılacaq.",
                    "Point your phone's camera at the QR code — the file list will open."));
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

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
