package net.uniz.inspector;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity {
    private TextView summary;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ScrollView scroll = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 16);
        col.setPadding(pad, Ui.TOP_PAD_PX, pad, pad);
        scroll.addView(col);

        TextView title = new TextView(this);
        String ver = "?";
        try {
            ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable ignore) {
        }
        title.setText("UniZ Inspector v" + ver);
        title.setTextSize(22);
        title.setTextColor(Color.BLACK);
        col.addView(title);

        summary = Ui.mono(this, "...");
        col.addView(summary);

        col.addView(row("1. Линейка (замер на глаз по фото)", RulerActivity.class));
        col.addView(row("2. Снимок экрана (замер по пикселям)", CaptureActivity.class));
        col.addView(row("3. Окна системы (через спец. возможности)", WindowsActivity.class));
        col.addView(row("4. Данные магнитолы (полный отчёт)", DataActivity.class));
        col.addView(row("5. Поиск накопителей и просмотр папок (microSD регистратора)", FinderActivity.class));
        col.addView(row("6. Запись интерфейса приложений (регистратор, файловый менеджер)", UiTreeActivity.class));
        col.addView(row("7. Приборная панель: второй экран и тесты", ClusterActivity.class));
        col.addView(row("8. Скрытие статус-бара", BarHideActivity.class));
        col.addView(row("9. Выгрузить APK пакетов", ExportApkActivity.class));
        col.addView(row("10. Ролики регистратора: список и скачивание (цель A)", DvrActivity.class));
        col.addView(row("11. Проверка экрана Usage Access (для foreground-детекции)", UsageAccessTestActivity.class));
        col.addView(row("12. Прямая привязка к DvrCameraService (EVS, цель A)", EvsProbeActivity.class));

        setContentView(scroll);
        Actions.askStorage(this, 5);
    }

    private Button row(String text, final Class<?> target) {
        Button b = Ui.button(this, text, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, target));
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 12);
        b.setLayoutParams(lp);
        return b;
    }

    @Override
    protected void onResume() {
        super.onResume();
        summary.post(new Runnable() {
            @Override
            public void run() {
                summary.setText("Штатные значения системы (для сравнения с замерами):\n"
                        + Report.statusBarLines(MainActivity.this));
            }
        });
    }
}
