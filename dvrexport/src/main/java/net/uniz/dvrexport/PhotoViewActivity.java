package net.uniz.dvrexport;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Простой полноэкранный просмотр фото с регистратора (категория "Фото") — по тапу на
 * миниатюру, без скачивания, стримом по filePath (тот же принцип, что PlayerActivity для видео).
 *
 * Свайп влево/вправо — переход к следующему/предыдущему фото в текущем списке (задача #22,
 * 23-24.12.2026), без выхода на список файлов. MainActivity передаёт сюда весь список файлов
 * того же типа (только фото) и индекс того, по которому тапнули.
 */
public class PhotoViewActivity extends Activity {
    /** @deprecated оставлено только для совместимости, новый код использует EXTRA_URLS/EXTRA_NAMES */
    public static final String EXTRA_URL = "url";
    /** @deprecated см. EXTRA_URL */
    public static final String EXTRA_NAME = "name";
    public static final String EXTRA_URLS = "urls";
    public static final String EXTRA_NAMES = "names";
    public static final String EXTRA_START_INDEX = "start_index";

    private String[] urls;
    private String[] names;
    private int index;
    private TextView title;
    private ImageView image;
    /** Счётчик запросов — чтобы просроченный ответ медленной загрузки не перезаписал уже новое фото. */
    private int loadGeneration = 0;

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
        root.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        int pad = dp(12);
        root.setPadding(pad, pad, pad, pad);

        title = new TextView(this);
        title.setTextColor(Color.WHITE);
        title.setTextSize(16);
        root.addView(title);

        FrameLayout holder = new FrameLayout(this);
        image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        holder.addView(image, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(holder, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        SwipeNavHelper.attach(holder, new SwipeNavHelper.Listener() {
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
                // нечего показывать/прятать у фото — тап игнорируем
            }
        });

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

        loadAt(index);
    }

    private void navigate(int delta) {
        int n = urls.length;
        if (n <= 1) return;
        int next = index + delta;
        if (next < 0 || next >= n) {
            Toast.makeText(this, delta > 0
                            ? T.t("Это последнее фото", "Bu son fotodur", "This is the last photo")
                            : T.t("Это первое фото", "Bu ilk fotodur", "This is the first photo"),
                    Toast.LENGTH_SHORT).show();
            return;
        }
        index = next;
        loadAt(index);
    }

    private void loadAt(int i) {
        final int generation = ++loadGeneration;
        final String url = urls[i];
        final String name = names[i];
        title.setText(name != null ? name : "");
        image.setImageBitmap(null);

        if (url == null || url.isEmpty()) {
            Toast.makeText(this, T.t("Нет ссылки на файл", "Fayl üçün keçid yoxdur",
                    "No link to the file"), Toast.LENGTH_LONG).show();
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final byte[] bytes = DvrClient.fetchBytes(url);
                    final Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (generation != loadGeneration) return; // уже перелистнули дальше
                            if (bmp != null) image.setImageBitmap(bmp);
                            else {
                                Toast.makeText(PhotoViewActivity.this,
                                        T.t("Не удалось открыть фото", "Fotonu açmaq mümkün olmadı",
                                                "Could not open the photo"), Toast.LENGTH_LONG).show();
                            }
                        }
                    });
                } catch (final Throwable t) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (generation != loadGeneration) return;
                            Toast.makeText(PhotoViewActivity.this,
                                    String.format(T.t("Ошибка: %1$s", "Xəta: %1$s", "Error: %1$s"),
                                            t.getClass().getSimpleName() + ": " + t.getMessage()),
                                    Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }).start();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
