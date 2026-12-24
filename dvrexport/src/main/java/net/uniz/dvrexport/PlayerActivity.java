package net.uniz.dvrexport;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

/**
 * Встроенный проигрыватель: стримит ролик напрямую по его HTTP-ссылке с модуля регистратора,
 * без предварительного скачивания. Отдельный экран, а не системный просмотрщик — на магнитоле
 * системные интенты показа/шаринга не работают (бросает на домашний экран, см.
 * docs/CONTEXT.md проекта phonedrop, раздел про файловый пикер).
 *
 * Свои элементы управления (кнопка play/pause + полоса перемотки) вместо системного
 * android.widget.MediaController — найдено и исправлено 2026-12-23: MediaController показывает
 * свою панель через ОТДЕЛЬНОЕ всплывающее окно (PopupWindow). Два предыдущих фикса жеста "назад"
 * (onBackPressed(), затем dispatchKeyEvent() на Activity) не помогли до конца — Ceyhun обнаружил,
 * что пока эта панель видна, жест "назад" (именно жест, не кнопка/клавиша) не делает вообще
 * ничего, и срабатывает только после того как панель сама скрывается по таймауту: жестовая
 * навигация на части устройств адресуется окну, которое сейчас в фокусе, а не обязательно нашей
 * Activity — и этим окном оказывается всплывающая панель MediaController. Патчить закрытый
 * системный виджет через рефлексию по приватным полям ненадёжно и может сломаться на любой
 * прошивке. Вместо этого панель управления написана с нуля как обычные дочерние вью в НАШЕМ ЖЕ
 * окне (FrameLayout поверх VideoView) — тогда перехватывать "назад" просто нечему, кроме самой
 * Activity, и оба обработчика ниже (onBackPressed/dispatchKeyEvent) гарантированно работают.
 *
 * Свайп влево/вправо — переход к следующему/предыдущему ролику в текущем списке (задача #22,
 * 23-24.12.2026, расширено с фото и на видео), без выхода на список файлов. Обычный тап по видео
 * по-прежнему показывает/прячет панель управления (см. SwipeNavHelper.Listener.onTap).
 */
public class PlayerActivity extends Activity {
    /** @deprecated оставлено только для совместимости, новый код использует EXTRA_URLS/EXTRA_NAMES */
    public static final String EXTRA_URL = "url";
    /** @deprecated см. EXTRA_URL */
    public static final String EXTRA_NAME = "name";
    public static final String EXTRA_URLS = "urls";
    public static final String EXTRA_NAMES = "names";
    public static final String EXTRA_START_INDEX = "start_index";

    private static final int HIDE_DELAY_MS = 3000;
    private static final int PROGRESS_TICK_MS = 500;

    private String[] urls;
    private String[] names;
    private int index;

    private TextView title;
    private VideoView video;
    private LinearLayout controlsBar;
    private PlayPauseButton playPauseBtn;
    private SeekBar seekBar;
    private TextView timeText;
    private boolean userIsSeeking = false;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable hideControlsTask = new Runnable() {
        @Override
        public void run() {
            if (safeIsPlaying()) {
                controlsBar.setVisibility(View.GONE);
            }
        }
    };

    private final Runnable progressTick = new Runnable() {
        @Override
        public void run() {
            if (!userIsSeeking) {
                try {
                    int pos = video.getCurrentPosition();
                    seekBar.setProgress(pos);
                    timeText.setText(fmtTime(pos) + " / " + fmtTime(seekBar.getMax()));
                } catch (Exception ignored) {
                    // VideoView иногда бросает между release()/повторным start() — не критично
                }
            }
            handler.postDelayed(this, PROGRESS_TICK_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        T.init(this);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);

        urls = getIntent().getStringArrayExtra(EXTRA_URLS);
        names = getIntent().getStringArrayExtra(EXTRA_NAMES);
        index = getIntent().getIntExtra(EXTRA_START_INDEX, 0);
        if (urls == null) {
            // Совместимость со старым форматом интента (один файл, без списка).
            String singleUrl = getIntent().getStringExtra(EXTRA_URL);
            String singleName = getIntent().getStringExtra(EXTRA_NAME);
            urls = new String[]{singleUrl != null ? singleUrl : ""};
            names = new String[]{singleName != null ? singleName : ""};
            index = 0;
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = dp(12);
        root.setPadding(pad, pad, pad, pad);

        title = new TextView(this);
        title.setTextColor(Color.WHITE);
        title.setTextSize(16);
        root.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout videoHolder = new FrameLayout(this);
        video = new VideoView(this);
        // MATCH_PARENT — даём VideoView максимум места для вписывания по пропорциям ролика
        // (сам он всё равно ужмётся под реальное соотношение сторон кадра, не растянется).
        // Gravity.CENTER — а уже этот (ужатый) итоговый размер центрируется в холдере, а не
        // прижимается в левый верхний угол (поведение FrameLayout по умолчанию).
        // ВАЖНО: WRAP_CONTENT здесь не годится — тогда VideoView меряет себя по минимальному/
        // нативному размеру ролика, а не по максимально доступному месту (кадр станет крошечным).
        videoHolder.addView(video, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER));

        controlsBar = new LinearLayout(this);
        controlsBar.setOrientation(LinearLayout.HORIZONTAL);
        controlsBar.setGravity(Gravity.CENTER_VERTICAL);
        controlsBar.setBackgroundColor(Color.argb(170, 0, 0, 0));
        int cbPad = dp(8);
        controlsBar.setPadding(cbPad, cbPad, cbPad, cbPad);
        controlsBar.setVisibility(View.GONE); // появится после onPrepared()

        // Было: Button с compound-drawable (прижимался к краю), потом ImageButton+ScaleType.CENTER
        // (24.12.2026) — но на этой урезанной прошивке (уже ловили на ней отсутствующие стандартные
        // методы типа getStorageVolume(Uri)) штатное центрирование ImageView тоже повело себя
        // непредсказуемо: иконка то пропадала совсем (b151), то всё ещё не появлялась (b152).
        // Вместо того чтобы и дальше гадать про внутренности ImageView на этой прошивке — простой
        // View с собственным onDraw(), который сам берёт getWidth()/getHeight() и рисует фигуру
        // ровно по центру — без Drawable/ScaleType/intrinsic-size посредников вообще.
        playPauseBtn = new PlayPauseButton(this);
        setPlayPauseIcon(true);
        playPauseBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                togglePlayPause();
                showControls();
            }
        });
        // Фиксированный размер кнопки (а не WRAP_CONTENT) — без него кнопка схлопывалась почти до
        // размера одной иконки и выглядела "микроскопической" (жалоба 24.12.2026). По просьбе
        // Ceyhun (24.12.2026) кнопка теперь прямоугольная, а не квадратная — иконка (всегда
        // квадратная сама по себе, см. PlayPauseDrawable) при этом остаётся строго по центру
        // прямоугольника, т.к. центрирует её сам ImageView через ScaleType.CENTER.
        // Чуть уменьшено (24.12.2026, по просьбе Ceyhun — было 72x48, "кнопка получилась
        // немножко большая").
        int playBtnWidth = dp(60);
        int playBtnHeight = dp(40);
        controlsBar.addView(playPauseBtn, new LinearLayout.LayoutParams(playBtnWidth, playBtnHeight));

        seekBar = new SeekBar(this);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (fromUser) {
                    timeText.setText(fmtTime(progress) + " / " + fmtTime(sb.getMax()));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
                userIsSeeking = true;
                showControls();
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                userIsSeeking = false;
                video.seekTo(sb.getProgress());
                showControls();
            }
        });
        controlsBar.addView(seekBar, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        timeText = new TextView(this);
        timeText.setTextColor(Color.WHITE);
        timeText.setTextSize(13);
        timeText.setText("0:00 / 0:00");
        int ttPad = dp(6);
        timeText.setPadding(ttPad, 0, 0, 0);
        controlsBar.addView(timeText, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        videoHolder.addView(controlsBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM));

        // Тап по видео — показать/спрятать панель; свайп влево/вправо — следующий/предыдущий
        // ролик (см. SwipeNavHelper — один обработчик различает тап и свайп).
        SwipeNavHelper.attach(video, new SwipeNavHelper.Listener() {
            @Override
            public void onSwipeNext() {
                navigate(1);
            }

            @Override
            public void onSwipePrev() {
                navigate(-1);
            }

            @Override
            public void onTap() {
                if (controlsBar.getVisibility() == View.VISIBLE) {
                    controlsBar.setVisibility(View.GONE);
                    handler.removeCallbacks(hideControlsTask);
                } else {
                    showControls();
                }
            }
        });

        root.addView(videoHolder, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        Button close = new Button(this);
        close.setText(T.t("Закрыть", "Bağla", "Close"));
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

        video.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override
            public void onPrepared(MediaPlayer mp) {
                seekBar.setMax(video.getDuration());
                video.start();
                setPlayPauseIcon(true);
                handler.removeCallbacks(progressTick);
                handler.post(progressTick);
                showControls();
            }
        });
        video.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
            @Override
            public void onCompletion(MediaPlayer mp) {
                setPlayPauseIcon(false);
                handler.removeCallbacks(hideControlsTask);
                controlsBar.setVisibility(View.VISIBLE);
            }
        });
        video.setOnErrorListener(new MediaPlayer.OnErrorListener() {
            @Override
            public boolean onError(MediaPlayer mp, int what, int extra) {
                Toast.makeText(PlayerActivity.this,
                        String.format(T.t(
                                "Не удалось воспроизвести видео (what=%1$d, extra=%2$d)",
                                "Videonu oxutmaq mümkün olmadı (what=%1$d, extra=%2$d)",
                                "Could not play the video (what=%1$d, extra=%2$d)"), what, extra),
                        Toast.LENGTH_LONG).show();
                return true;
            }
        });

        loadAt(index);
    }

    private void navigate(int delta) {
        int n = urls.length;
        if (n <= 1) return;
        int next = index + delta;
        if (next < 0 || next >= n) {
            Toast.makeText(this, delta > 0
                            ? T.t("Это последний ролик", "Bu son videodur", "This is the last clip")
                            : T.t("Это первый ролик", "Bu ilk videodur", "This is the first clip"),
                    Toast.LENGTH_SHORT).show();
            return;
        }
        index = next;
        loadAt(index);
    }

    private void loadAt(int i) {
        String url = urls[i];
        String name = names[i];
        title.setText(name != null ? name : "");

        if (url == null || url.isEmpty()) {
            Toast.makeText(this, T.t("Нет ссылки на файл", "Fayl üçün keçid yoxdur",
                    "No link to the file"), Toast.LENGTH_LONG).show();
            return;
        }
        handler.removeCallbacks(hideControlsTask);
        controlsBar.setVisibility(View.GONE);
        seekBar.setProgress(0);
        timeText.setText("0:00 / 0:00");
        video.setVideoURI(Uri.parse(url)); // запустит onPrepared заново
    }

    private void togglePlayPause() {
        if (safeIsPlaying()) {
            video.pause();
            setPlayPauseIcon(false);
        } else {
            video.start();
            setPlayPauseIcon(true);
        }
    }

    private boolean safeIsPlaying() {
        try {
            return video.isPlaying();
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Было: play/pause — просто текст-эмодзи ("▶"/"⏸") на кнопке. Ceyhun заметил (24.12.2026, п.8
     * бэклога), что на прошивке магнитолы "⏸" рендерится цветным (жёлтым), а "▶" — монохромным
     * чёрным, из-за чего кнопки выглядят несогласованно; попытка форсировать монохромный рендер
     * через Unicode text-presentation selector (U+FE0E) эффекта не дала (прошивка его игнорирует).
     * Системные иконки (`ic_media_play`/`ic_media_pause`) заменены (24.12.2026, по жалобе на
     * смещённый от центра и нечёткий вид при растягивании растрового системного ресурса до 28dp)
     * на свою отрисовку треугольника/прямоугольников через Canvas — рисуется заново под каждый
     * конкретный размер, поэтому не бывает размытости от масштабирования, и центрируется явным
     * геометрическим расчётом (центроид треугольника и середина между двумя барами паузы
     * совмещены буквально с центром квадрата). Первая попытка (компаунд-драйвабл на обычной
     * `Button`) всё равно оставалась прижатой влево и "микроскопической" — оказалось, что у
     * TextView/Button компаунд-драйвабл ВСЕГДА рисуется у края отступа независимо от gravity
     * (gravity центрирует только текст), это особенность Android, а не промах в размерах. Поэтому
     * кнопка переведена на `ImageButton` (см. создание выше) — там картинка центрируется штатно
     * через ScaleType.CENTER, без этих костылей.
     */
    private void setPlayPauseIcon(boolean playing) {
        playPauseBtn.setPlaying(playing);
    }

    /** Кнопка play/pause как обычный View с собственным onDraw() — без Drawable/ImageView/
     *  ScaleType посредников (те на этой урезанной прошивке вели себя непредсказуемо: иконка то
     *  пропадала совсем (b151), то не появлялась вовсе (b152), хотя логика их настройки выглядела
     *  правильно — похоже, сама урезанная реализация ImageView.configureBounds() здесь нестандартна,
     *  как и отсутствующий getStorageVolume(Uri) в другом месте прошивки). Здесь же центр всегда
     *  берётся напрямую из getWidth()/getHeight() самой кнопки в момент отрисовки — никаких
     *  промежуточных размеров/матриц/bounds, которым можно было бы не доверять. */
    private static final class PlayPauseButton extends View {
        private boolean playing = true;
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bgRect = new RectF();

        PlayPauseButton(android.content.Context ctx) {
            super(ctx);
            // Серый прямоугольный фон, чёрная фигура сверху, строго по центру (24.12.2026, по
            // просьбе Ceyhun — раньше был просто белый значок без подложки на чёрном фоне плеера:
            // "мы договаривались, что на прямоугольном сером фоне будут чёрные кнопки").
            bgPaint.setColor(Color.rgb(210, 210, 210));
            bgPaint.setStyle(Paint.Style.FILL);
            iconPaint.setColor(Color.BLACK);
            iconPaint.setStyle(Paint.Style.FILL);
        }

        void setPlaying(boolean playing) {
            this.playing = playing;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            float cx = w / 2f;
            float cy = h / 2f;

            bgRect.set(0, 0, w, h);
            float corner = Math.min(w, h) * 0.18f;
            canvas.drawRoundRect(bgRect, corner, corner, bgPaint);

            // Фигуру вписываем в прямоугольник по ОБЕИМ осям отдельно (не только по меньшей
            // стороне, как раньше) — иначе при широкой прямоугольной кнопке внутри серого фона
            // визуально рисуется "квадрат" с пустым местом по бокам (жалоба Ceyhun 24.12.2026).
            // Запас по воздуху от края фона — 24% по ширине и 20% по высоте.
            float contentW = w * 0.52f;
            float contentH = h * 0.6f;
            if (playing) {
                float barW = contentW * 0.34f;
                float gap = contentW * 0.26f;
                float top = cy - contentH / 2f;
                float bottom = cy + contentH / 2f;
                float left1 = cx - gap / 2f - barW;
                float left2 = cx + gap / 2f;
                canvas.drawRect(left1, top, left1 + barW, bottom, iconPaint);
                canvas.drawRect(left2, top, left2 + barW, bottom, iconPaint);
            } else {
                float left = cx - contentW / 2f;
                float right = cx + contentW / 2f;
                float top = cy - contentH / 2f;
                float bottom = cy + contentH / 2f;
                Path path = new Path();
                path.moveTo(left, top);
                path.lineTo(left, bottom);
                path.lineTo(right, cy);
                path.close();
                canvas.drawPath(path, iconPaint);
            }
        }
    }

    private void showControls() {
        controlsBar.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideControlsTask);
        handler.postDelayed(hideControlsTask, HIDE_DELAY_MS);
    }

    private static String fmtTime(int ms) {
        int totalSec = Math.max(0, ms) / 1000;
        int m = totalSec / 60;
        int s = totalSec % 60;
        return m + ":" + (s < 10 ? "0" : "") + s;
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(progressTick);
        handler.removeCallbacks(hideControlsTask);
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(progressTick);
    }

    @Override
    public void onBackPressed() {
        finish();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK
                && event.getAction() == KeyEvent.ACTION_UP) {
            finish();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
