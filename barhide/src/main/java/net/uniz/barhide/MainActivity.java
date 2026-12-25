package net.uniz.barhide;

import android.app.Activity;
import android.app.AppOpsManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Нужна только для первой настройки (выдать разрешения один раз) — дальше приложение работает
 * само по себе через BootReceiver, открывать эту активность каждый раз не требуется.
 *
 * 2026-12-25: добавлены — переключатель языка (AZ по умолчанию, тап циклит AZ→RU→EN),
 * крупный шрифт статусных строк/подсказки (на экране магнитолы мелкий текст было не разглядеть
 * без лупы — живой репорт пользователя), цветные "+"/"-" (зелёный/красный) вместо прежнего
 * пробела внутри скобок, и объединённая инструкция-подсказка снизу. Тексты утверждены с
 * рецензентом-переводчиком — см. UiStrings.
 */
public class MainActivity extends Activity {

    private static final String PREF_LANGUAGE = "ui_language";

    private static final int COLOR_GRANTED = Color.parseColor("#1B8A3A"); // зелёный
    private static final int COLOR_MISSING = Color.parseColor("#C62828"); // красный

    private static final float STATUS_TEXT_SIZE = 26f;
    private static final float HINT_TEXT_SIZE = 22f;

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

    private static final String TAG = "BarHideMain";

    private void buildUi() {
        int lang = getLanguage();
        android.util.Log.i(TAG, "buildUi: overlay=" + hasOverlayPermission()
                + " usageAccess=" + hasUsageAccess() + " myUid=" + Process.myUid());

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(40, 40, 40, 40);
        root.setGravity(Gravity.CENTER_HORIZONTAL);

        root.addView(buildLanguageSwitch(lang));

        // Строка-статус и её кнопка идут парой одна за другой — видно, какая кнопка к какому
        // разрешению относится, и подсказка "нажмите кнопку с таким же названием" ей соответствует.
        addStatusLine(root, UiStrings.OVERLAY_STATUS[lang], hasOverlayPermission());
        if (!hasOverlayPermission()) {
            Button b = new Button(this);
            b.setText(UiStrings.OVERLAY_BUTTON[lang]);
            b.setOnClickListener(v -> startActivity(new Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()))));
            root.addView(b);
        }

        addStatusLine(root, UiStrings.USAGE_STATUS[lang], hasUsageAccess());
        if (!hasUsageAccess()) {
            Button b = new Button(this);
            b.setText(UiStrings.USAGE_BUTTON[lang]);
            b.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
            root.addView(b);
        }

        Button restart = new Button(this);
        restart.setText(UiStrings.RESTART_BUTTON[lang]);
        restart.setOnClickListener(v -> BootReceiver.startService(this));
        root.addView(restart);

        TextView hint = new TextView(this);
        hint.setText(colorizeHint(UiStrings.HINT[lang]));
        hint.setTextSize(HINT_TEXT_SIZE);
        hint.setPadding(0, 32, 0, 0);
        root.addView(hint);

        TextView author = new TextView(this);
        author.setText(About.line(this));
        author.setTextSize(12);
        author.setTextColor(Color.DKGRAY);
        author.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams authorLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        authorLp.topMargin = 24;
        root.addView(author, authorLp);

        setContentView(root);
        TopInset.apply(root);
    }

    /** Плашка с текущим языком (AZ/RU/EN) — тап циклически переключает и перерисовывает экран. */
    private TextView buildLanguageSwitch(int lang) {
        TextView tv = new TextView(this);
        tv.setText(UiStrings.LANG_CODE[lang]);
        tv.setTextSize(20f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(32, 12, 32, 12);
        tv.setBackgroundColor(Color.parseColor("#E0E0E0"));
        tv.setOnClickListener(v -> {
            int next = (getLanguage() + 1) % UiStrings.LANG_CODE.length;
            setLanguage(next);
            buildUi();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = 24;
        tv.setLayoutParams(lp);
        return tv;
    }

    private void addStatusLine(LinearLayout root, String label, boolean granted) {
        String symbol = granted ? "+" : "-";
        String full = "[" + symbol + "] " + label;
        SpannableString ss = new SpannableString(full);
        int symbolStart = 1;
        int symbolEnd = symbolStart + 1;
        int color = granted ? COLOR_GRANTED : COLOR_MISSING;
        ss.setSpan(new ForegroundColorSpan(color), symbolStart, symbolEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        ss.setSpan(new StyleSpan(Typeface.BOLD), symbolStart, symbolEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        TextView tv = new TextView(this);
        tv.setText(ss);
        tv.setTextSize(STATUS_TEXT_SIZE);
        tv.setPadding(0, 16, 0, 16);
        root.addView(tv);
    }

    /**
     * Красит "+"/"-" в тексте подсказки в те же цвета, что и статусы. Красится сам символ, где
     * бы он ни стоял — учитываем, что RU-текст (утверждён рецензентом) использует типографские
     * кавычки-ёлочки «» и знак минуса "−" (U+2212), а не обычные прямые кавычки и дефис, как в
     * AZ/EN — поэтому красим по символам напрямую, а не ищем конкретный шаблон кавычек.
     */
    private SpannableString colorizeHint(String text) {
        SpannableString ss = new SpannableString(text);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            Integer color = null;
            if (c == '+') {
                color = COLOR_GRANTED;
            } else if (c == '-' || c == '\u2212') { // обычный дефис или типографский минус
                color = COLOR_MISSING;
            }
            if (color != null) {
                ss.setSpan(new ForegroundColorSpan(color), i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                ss.setSpan(new StyleSpan(Typeface.BOLD), i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        return ss;
    }

    private int getLanguage() {
        return prefs().getInt(PREF_LANGUAGE, UiStrings.AZ);
    }

    private void setLanguage(int lang) {
        prefs().edit().putInt(PREF_LANGUAGE, lang).apply();
    }

    private SharedPreferences prefs() {
        return getSharedPreferences(Constants.PREFS_NAME, MODE_PRIVATE);
    }

    private boolean hasOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return Settings.canDrawOverlays(this);
        }
        return true; // до API 23 разрешение выдавалось при установке
    }

    /**
     * 2026-12-26: живой случай в машине — в системном экране "Usage access" тумблер нашего
     * приложения уже стоял включённым ("Allowed"), а наш собственный индикатор [+]/[-] всё равно
     * показывал "-". Просто зайти в этот системный экран и выйти ничего не меняя — и индикатор
     * сам стал "+". Причина: у AppOpsManager есть не два, а три состояния — MODE_ALLOWED,
     * MODE_IGNORED (запрещено) и MODE_DEFAULT ("смотри системное значение по умолчанию"). Для
     * системно-подписанных/привилегированных приложений (как эта сборка — sharedUserId=
     * android.uid.system) доступ реально может действовать через MODE_DEFAULT ещё до того, как
     * запись явно зафиксируется как MODE_ALLOWED — сам системный экран настроек, судя по всему,
     * и "фиксирует" её при открытии. Раньше сравнивали строго с MODE_ALLOWED, из-за чего
     * индикатор врал в сторону "не выдано", хотя слежение за передним приложением
     * (UsageStatsManager.queryEvents) уже реально работало.
     *
     * MODE_DEFAULT трактуем как "выдано" ТОЛЬКО когда реально работаем под android.uid.system
     * (сборка car, Process.myUid() == SYSTEM_UID) — именно для таких привилегированных процессов
     * MODE_DEFAULT фактически означает доступ. На обычной (phone-TEST) сборке без системных
     * прав MODE_DEFAULT для этого app-op'а как раз и означает "не выдано" (система там падает на
     * проверку обычного разрешения, которого у непривилегированного приложения нет) — там
     * по-прежнему нужен строгий MODE_ALLOWED, иначе диагностический экран перестанет замечать
     * реально не выданное разрешение на телефоне.
     */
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
        if (mode == AppOpsManager.MODE_ALLOWED) return true;
        boolean isSystemUid = Process.myUid() == Process.SYSTEM_UID;
        return isSystemUid && mode == AppOpsManager.MODE_DEFAULT;
    }
}
