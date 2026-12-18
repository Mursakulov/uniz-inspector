package net.uniz.inspector;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/**
 * Screen 11: one-off, read-only probe of whether this firmware exposes the standard Android
 * "Usage access" screen ({@link Settings#ACTION_USAGE_ACCESS_SETTINGS}) to a third-party app — the
 * screen that normally grants android.permission.PACKAGE_USAGE_STATS. Reading the decompiled
 * com.chinatsp.settings found no trace of that screen/activity at all, unlike stock AOSP — a strong
 * but not conclusive signal (the screen could in theory live in a different system package, or this
 * build's Settings component list could simply be incomplete in what got decompiled). This settles
 * it on the real device instead of guessing.
 * <p>
 * Nothing here is monitored or persisted: it only resolves and (optionally) launches one system
 * Intent. {@link #probe()} first logs which component(s), if any, {@link PackageManager#queryIntentActivities}
 * finds for the action — useful even if the screen turns out broken, since an unexpected resolved
 * component is itself a finding. It then calls {@link #startActivity} wrapped in a try/catch for
 * {@link ActivityNotFoundException} so a missing screen shows up as a clear log line instead of a
 * crash. A successful startActivity() is deliberately NOT reported as success: some firmwares
 * resolve the action to an empty or stub screen, so the only real answer is what actually appeared
 * on screen, which only a human looking at it can confirm.
 */
public class UsageAccessTestActivity extends Activity {
    private TextView log;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView scroll = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 12);
        col.setPadding(pad, Ui.TOP_PAD_PX, pad, pad);
        scroll.addView(col);

        Flow r1 = new Flow(this);
        r1.addView(Ui.button(this, "Назад", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        }));
        r1.addView(Ui.button(this, "Проверить экран Usage Access", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                probe();
            }
        }));
        col.addView(r1);

        TextView intro = new TextView(this);
        intro.setTextSize(15);
        intro.setText("Разовая проверка, ничего не меняет и ничего не мониторит: есть ли у этой прошивки "
                + "рабочий системный экран «Доступ к данным об использовании» "
                + "(Settings.ACTION_USAGE_ACCESS_SETTINGS) — тот самый, через который обычно выдают "
                + "android.permission.PACKAGE_USAGE_STATS стороннему приложению. В коде штатных "
                + "настроек (com.chinatsp.settings) следов этого экрана не нашлось, но это не "
                + "стопроцентное доказательство — он теоретически может жить в другом системном "
                + "пакете. Нажми кнопку и смотри на экран сам: появился настоящий список приложений "
                + "с переключателями — экран живой; ничего не произошло, вылетело на домашний экран, "
                + "или открылась пустышка без списка — экрана по факту нет.");
        col.addView(intro);

        log = Ui.mono(this, "Нажми «Проверить экран Usage Access».");
        col.addView(log);
        setContentView(scroll);
    }

    private void probe() {
        StringBuilder sb = new StringBuilder();
        Intent intent = new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS);

        List<ResolveInfo> matches = getPackageManager().queryIntentActivities(intent, 0);
        if (matches.isEmpty()) {
            sb.append("queryIntentActivities: ничего не нашло — этот action нигде в системе не обработан.\n\n");
        } else {
            sb.append("queryIntentActivities нашло ").append(matches.size()).append(" компонент(ов):\n");
            for (ResolveInfo ri : matches) {
                sb.append("  ").append(ri.activityInfo.packageName)
                        .append(" / ").append(ri.activityInfo.name).append("\n");
            }
            sb.append("\n");
        }

        sb.append("Пробую startActivity()…\n");
        try {
            startActivity(intent);
            sb.append("startActivity прошёл БЕЗ исключения.\n"
                    + "Это ЕЩЁ НЕ значит, что экран рабочий — посмотри глазами: появился ли настоящий "
                    + "список приложений с переключателями доступа, или открылось что-то другое "
                    + "(пустой экран, заглушка, домашний экран и т.п.). Скажи, что реально увидел в машине.");
        } catch (ActivityNotFoundException e) {
            sb.append("ЭКРАН НЕ НАЙДЕН (ActivityNotFoundException): ").append(e.getMessage());
        } catch (Throwable t) {
            sb.append("Другая ошибка при запуске: ").append(t);
        }

        log.setText(sb.toString());
    }
}
