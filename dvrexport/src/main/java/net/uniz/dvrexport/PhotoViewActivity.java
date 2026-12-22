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
 */
public class PhotoViewActivity extends Activity {
    public static final String EXTRA_URL = "url";
    public static final String EXTRA_NAME = "name";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        T.init(this);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);

        final String url = getIntent().getStringExtra(EXTRA_URL);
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
        root.addView(title);

        FrameLayout holder = new FrameLayout(this);
        final ImageView image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        holder.addView(image, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(holder, new LinearLayout.LayoutParams(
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
