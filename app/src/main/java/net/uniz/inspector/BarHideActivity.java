package net.uniz.inspector;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Screen 8: hide-the-status-bar test (immersive sticky) and a read-only look at policy_control. */
public class BarHideActivity extends Activity {
    private TextView body;
    private TextView note;
    private final StringBuilder log = new StringBuilder();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 12);
        col.setPadding(pad, Ui.TOP_PAD_PX, pad, pad);

        android.view.ViewGroup r1 = new Flow(this);
        r1.addView(Ui.button(this, "Назад", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        }));
        r1.addView(Ui.button(this, "Открыть тест", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(BarHideActivity.this, BarHideTestActivity.class));
            }
        }));
        r1.addView(Ui.button(this, "Закрыть тест", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                BarHideTestActivity.closeNow();
                note.setText("Закрыто.");
            }
        }));
        r1.addView(Ui.button(this, "Проверить policy_control", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                checkPolicy();
            }
        }));
        col.addView(r1);

        android.view.ViewGroup r2 = new Flow(this);
        r2.addView(Ui.button(this, "Скрыть/показать (новый механизм)", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleBar();
            }
        }));
        col.addView(r2);

        TextView intro2 = new TextView(this);
        intro2.setTextSize(15);
        intro2.setText("Проверка найденного в APK погодного виджета механизма: обычный broadcast "
                + "ACTION_HIDE_STATUS_BAR/ACTION_SHOW_STATUS_BAR, без root и adb. Нажали — прячет или "
                + "показывает, запоминает состояние. Тест в машине: нажать, свернуть в другое приложение "
                + "(например YouTube) и посмотреть, вернулся бар сам или нет — это покажет, глобальный "
                + "переключатель или привязан к этому приложению.");
        col.addView(intro2);

        TextView intro = new TextView(this);
        intro.setTextSize(15);
        intro.setText("Откроется тестовое окно на весь экран. Статус-бар должен скрыться. "
                + "Свайп сверху вниз вернёт его, через несколько секунд он должен исчезнуть снова.");
        col.addView(intro);

        note = new TextView(this);
        note.setTextSize(15);
        col.addView(note);
        Actions.addRow(this, col, "statusbar_hide", new Actions.Src() {
            @Override
            public String get() {
                return Store.bar;
            }
        }, note);

        ScrollView sv = new ScrollView(this);
        body = Ui.mono(this, "");
        sv.addView(body);
        col.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(col);
    }

    @Override
    protected void onResume() {
        super.onResume();
        body.setText(Privacy.scrub(Store.bar));
    }

    private static final String PREFS = "bar_hide";
    private static final String KEY_HIDDEN = "hidden";
    private static final String ACTION_HIDE_BAR = "com.chinatsp.sytemui.ACTION_HIDE_STATUS_BAR";
    private static final String ACTION_SHOW_BAR = "com.chinatsp.sytemui.ACTION_SHOW_STATUS_BAR";

    private void toggleBar() {
        android.content.SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        boolean nowHidden = !p.getBoolean(KEY_HIDDEN, false);
        Intent i = new Intent(nowHidden ? ACTION_HIDE_BAR : ACTION_SHOW_BAR);
        i.putExtra("packageName", getPackageName());
        try {
            sendBroadcast(i);
            p.edit().putBoolean(KEY_HIDDEN, nowHidden).apply();
            String msg = (nowHidden ? "Отправлено: ПРЯЧУ (" : "Отправлено: ПОКАЗЫВАЮ (") + i.getAction() + ")";
            note.setText(msg);
            Store.bar = Store.bar + "\n=== кнопка статус-бара ===\n" + now() + " " + msg + "\n";
        } catch (Throwable t) {
            note.setText("Broadcast не прошёл: " + t);
        }
    }

    private static String now() {
        return new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(new java.util.Date());
    }

    private void checkPolicy() {
        StringBuilder sb = new StringBuilder();
        String v = null;
        try {
            v = Settings.Global.getString(getContentResolver(), "policy_control");
        } catch (Throwable t) {
            sb.append("policy_control прочитать не удалось: ").append(t).append("\n");
        }
        sb.append("policy_control сейчас: ").append(v == null || v.isEmpty() ? "не задан" : v).append("\n");
        boolean granted = checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS")
                == PackageManager.PERMISSION_GRANTED;
        sb.append("Право WRITE_SECURE_SETTINGS: ").append(granted ? "есть" : "нет").append("\n");
        sb.append("Это только чтение, ничего не меняется.\n");
        Store.bar = Store.bar + "\n=== policy_control ===\n" + sb;
        body.setText(Privacy.scrub(Store.bar));
    }
}
