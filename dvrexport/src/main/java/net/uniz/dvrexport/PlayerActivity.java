package net.uniz.dvrexport;

import android.app.Activity;
import android.graphics.Color;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.MediaController;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

/**
 * Встроенный проигрыватель: стримит ролик напрямую по его HTTP-ссылке с модуля регистратора,
 * без предварительного скачивания. Отдельный экран, а не системный просмотрщик — на магнитоле
 * системные интенты показа/шаринга не работают (бросает на домашний экран, см.
 * docs/CONTEXT.md проекта phonedrop, раздел про файловый пикер).
 */
public class PlayerActivity extends Activity {
    public static final String EXTRA_URL = "url";
    public static final String EXTRA_NAME = "name";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);

        String url = getIntent().getStringExtra(EXTRA_URL);
        String name = getIntent().getStringExtra(EXTRA_NAME);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        root.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        int pad = dp(12);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText(name != null ? name : "");
        title.setTextColor(Color.WHITE);
        title.setTextSize(13);
        root.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout videoHolder = new FrameLayout(this);
        final VideoView video = new VideoView(this);
        // MATCH_PARENT — даём VideoView максимум места для вписывания по пропорциям ролика
        // (сам он всё равно ужмётся под реальное соотношение сторон кадра, не растянется).
        // Gravity.CENTER — а уже этот (ужатый) итоговый размер центрируется в холдере, а не
        // прижимается в левый верхний угол (поведение FrameLayout по умолчанию).
        // ВАЖНО: WRAP_CONTENT здесь не годится — тогда VideoView меряет себя по минимальному/
        // нативному размеру ролика, а не по максимально доступному месту (кадр станет крошечным).
        videoHolder.addView(video, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.Gravity.CENTER));
        root.addView(videoHolder, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        android.widget.Button close = new android.widget.Button(this);
        close.setText("Закрыть");
        close.setAllCaps(false);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        root.addView(close, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);
        TopInset.apply(root);

        if (url == null || url.isEmpty()) {
            Toast.makeText(this, "Нет ссылки на файл", Toast.LENGTH_LONG).show();
            return;
        }

        MediaController controller = new MediaController(this);
        controller.setAnchorView(video);
        video.setMediaController(controller);
        video.setVideoURI(Uri.parse(url));
        video.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override
            public void onPrepared(MediaPlayer mp) {
                video.start();
            }
        });
        video.setOnErrorListener(new MediaPlayer.OnErrorListener() {
            @Override
            public boolean onError(MediaPlayer mp, int what, int extra) {
                Toast.makeText(PlayerActivity.this,
                        "Не удалось воспроизвести (what=" + what + ", extra=" + extra + ")",
                        Toast.LENGTH_LONG).show();
                return true;
            }
        });
    }

    @Override
    public void onBackPressed() {
        finish();
    }

    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        // onBackPressed() сам по себе не помогал: MediaController — отдельная вью, которая
        // перехватывает клавишу "назад" ещё ДО того, как она доходит до Activity.onBackPressed()
        // (стандартный порядок у Android: Activity.dispatchKeyEvent сначала отдаёт событие во
        // всю иерархию вью через window.superDispatchKeyEvent — и только если никто его не
        // "съел", событие доходит до onBackPressed()). Поэтому первое нажатие "назад"
        // MediaController тихо забирал себе (прятал свою панель управления), и Activity об этом
        // даже не узнавала — отсюда "срабатывает со второго-третьего раза". Перехватываем
        // клавишу здесь, раньше иерархии вью, и сразу выходим — так же, как кнопка "Закрыть".
        if (event.getKeyCode() == android.view.KeyEvent.KEYCODE_BACK
                && event.getAction() == android.view.KeyEvent.ACTION_UP) {
            finish();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
