package net.uniz.inspector;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.nio.ByteBuffer;

/**
 * Takes a screenshot of the whole display (MediaProjection) while this screen is plain white, then plain
 * black, and looks for pixels in the top rows that are NOT the background: those are the status bar icons.
 */
public class CaptureActivity extends Activity {
    private static final int REQ = 101;
    private static final int ROWS = 220;

    private final Handler h = new Handler(Looper.getMainLooper());
    private View bg;
    private TextView status;
    private MediaProjectionManager mpm;
    private MediaProjection projection;
    private VirtualDisplay vd;
    private ImageReader reader;
    private int w, hh, dpi, rows;
    private volatile int[] latest;
    private volatile int frames;
    private volatile String grabError = "";
    private int[] shotWhite, shotBlack;
    private int framesWhite = -1, framesAtSwitch = -1, framesBlack = -1;

    private static final class Ext {
        int minRow = -1, maxRow = -1, minX = Integer.MAX_VALUE, maxX = -1, diffPixels, skippedCols;
        boolean[] rowDiff;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        DisplayMetrics dm = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        w = dm.widthPixels;
        hh = dm.heightPixels;
        dpi = dm.densityDpi;
        rows = Math.min(ROWS, hh);

        FrameLayout root = new FrameLayout(this);
        bg = new View(this);
        bg.setBackgroundColor(Color.WHITE);
        root.addView(bg, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        status = new TextView(this);
        status.setTextSize(18);
        status.setTextColor(Color.BLACK);
        status.setText("Замер. Не трогайте экран, нужно несколько секунд...");
        root.addView(status, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        setContentView(root);

        mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        try {
            startActivityForResult(mpm.createScreenCaptureIntent(), REQ);
        } catch (Throwable t) {
            showResult("Не удалось запросить разрешение на снимок экрана: " + t, null, null);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ) return;
        if (resultCode != RESULT_OK || data == null) {
            showResult("Разрешение на снимок экрана не дано.", null, null);
            return;
        }
        final int rc = resultCode;
        final Intent d = data;
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                start(rc, d);
            }
        }, 800);
    }

    private void start(int rc, Intent data) {
        try {
            projection = mpm.getMediaProjection(rc, data);
            projection.registerCallback(new MediaProjection.Callback() {
            }, h);
            reader = ImageReader.newInstance(w, hh, PixelFormat.RGBA_8888, 2);
            reader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
                @Override
                public void onImageAvailable(ImageReader r) {
                    grab(r);
                }
            }, h);
            vd = projection.createVirtualDisplay("uniz-inspector", w, hh, dpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, h);
        } catch (Throwable t) {
            cleanup();
            showResult("Снимок не запущен: " + t
                    + "\n(Android 10+ требует для этого отдельную службу переднего плана; на магнитоле с Android 9 она не нужна.)",
                    null, null);
            return;
        }
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                shotWhite = latest;
                framesWhite = frames;
                framesAtSwitch = frames;
                bg.setBackgroundColor(Color.BLACK);
                status.setTextColor(Color.WHITE);
                h.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        shotBlack = latest;
                        framesBlack = frames;
                        cleanup();
                        finishMeasure();
                    }
                }, 1800);
            }
        }, 1800);
    }

    private void grab(ImageReader r) {
        Image img = null;
        try {
            img = r.acquireLatestImage();
            if (img == null) return;
            Image.Plane p = img.getPlanes()[0];
            ByteBuffer b = p.getBuffer();
            int rs = p.getRowStride();
            int ps = p.getPixelStride();
            int[] out = new int[w * rows];
            for (int y = 0; y < rows; y++) {
                for (int x = 0; x < w; x++) {
                    int o = y * rs + x * ps;
                    out[y * w + x] = 0xFF000000 | ((b.get(o) & 0xFF) << 16)
                            | ((b.get(o + 1) & 0xFF) << 8) | (b.get(o + 2) & 0xFF);
                }
            }
            latest = out;
            frames++;
        } catch (Throwable t) {
            grabError = t.toString();
        } finally {
            if (img != null) img.close();
        }
    }

    private void cleanup() {
        try {
            if (vd != null) vd.release();
        } catch (Throwable ignored) {
        }
        try {
            if (reader != null) reader.close();
        } catch (Throwable ignored) {
        }
        try {
            if (projection != null) projection.stop();
        } catch (Throwable ignored) {
        }
        vd = null;
        reader = null;
        projection = null;
    }

    private Ext analyze(int[] px, boolean dark) {
        if (px == null) return null;
        Ext e = new Ext();
        e.rowDiff = new boolean[rows];
        // Columns that differ from the background in (almost) every row are a side strip
        // (display cutout, side panel), not part of the status bar: skip them.
        boolean[] skip = new boolean[w];
        for (int x = 0; x < w; x++) {
            int cnt = 0;
            for (int y = 0; y < rows; y++) {
                if (isDiff(px[y * w + x], dark)) cnt++;
            }
            if (cnt >= rows * 9 / 10) {
                skip[x] = true;
                e.skippedCols++;
            }
        }
        for (int y = 0; y < rows; y++) {
            boolean any = false;
            for (int x = 0; x < w; x++) {
                if (skip[x]) continue;
                if (isDiff(px[y * w + x], dark)) {
                    any = true;
                    e.diffPixels++;
                    if (x < e.minX) e.minX = x;
                    if (x > e.maxX) e.maxX = x;
                }
            }
            e.rowDiff[y] = any;
            if (any) {
                if (e.minRow < 0) e.minRow = y;
                e.maxRow = y;
            }
        }
        return e;
    }

    private static boolean isDiff(int c, boolean dark) {
        int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
        return dark ? (Math.max(r, Math.max(g, b)) > 24)
                : (Math.min(r, Math.min(g, b)) < 232);
    }

    private static String runs(boolean[] rd) {
        StringBuilder sb = new StringBuilder();
        int start = -1;
        for (int y = 0; y <= rd.length; y++) {
            boolean on = y < rd.length && rd[y];
            if (on && start < 0) start = y;
            if (!on && start >= 0) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(start).append('-').append(y - 1);
                start = -1;
            }
        }
        return sb.length() == 0 ? "нет" : sb.toString();
    }

    private String describe(String name, Ext e) {
        if (e == null) return name + ": кадр не получен.\n";
        if (e.maxRow < 0) {
            return name + ": в верхних " + rows + " строках ничего не отличается от фона.\n";
        }
        return name + ": отличия в строках " + e.minRow + ".." + e.maxRow
                + " (низ на " + (e.maxRow + 1) + " px), по горизонтали x=" + e.minX + ".." + e.maxX
                + ", точек " + e.diffPixels + ".\n   сплошные участки строк: " + runs(e.rowDiff)
                + (e.skippedCols > 0 ? "\n   исключено колонок-полос (вырез/боковая панель): " + e.skippedCols : "") + "\n";
    }

    private void finishMeasure() {
        Ext ew = analyze(shotWhite, false);
        Ext eb = analyze(shotBlack, true);
        StringBuilder sb = new StringBuilder();
        sb.append("Кадр ").append(w).append("x").append(hh).append(", ").append(dpi).append(" dpi, строк разобрано ")
                .append(rows).append(".\n");
        sb.append("Получено кадров: до смены фона ").append(framesWhite).append(", всего ").append(framesBlack);
        if (framesBlack == framesAtSwitch) {
            sb.append(" (после смены на чёрный новых кадров НЕ было: чёрный замер не засчитан)");
            eb = null;
        }
        sb.append(".\n");
        if (!grabError.isEmpty()) sb.append("Ошибка при чтении кадра: ").append(grabError).append("\n");
        sb.append("\n").append(describe("На белом фоне", ew));
        sb.append(describe("На чёрном фоне", eb));
        int bottom = -1;
        if (ew != null && ew.maxRow >= 0) bottom = Math.max(bottom, ew.maxRow + 1);
        if (eb != null && eb.maxRow >= 0) bottom = Math.max(bottom, eb.maxRow + 1);
        sb.append("\n");
        if (bottom > 0) {
            sb.append("ИТОГ: иконки и элементы бара доходят примерно до ").append(bottom)
                    .append(" px от верхнего края экрана.\n");
            sb.append("Штатно система сообщает ").append(Report.dimenPx(getResources(), "status_bar_height"))
                    .append(" px.\n");
        } else {
            sb.append("ИТОГ: бар в снимке не найден. Возможно, он рисуется отдельным слоем и в снимок не попадает, ")
                    .append("либо его иконки совпадают с фоном. Этот способ тут не сработал.\n");
        }
        String text = sb.toString();
        Store.capture = text;
        showResult(text, preview(shotWhite, ew), preview(shotBlack, eb));
    }

    private Bitmap preview(int[] px, Ext e) {
        if (px == null) return null;
        int ph = Math.min(rows, 160);
        Bitmap bm = Bitmap.createBitmap(w, ph, Bitmap.Config.ARGB_8888);
        bm.setPixels(px, 0, w, 0, 0, w, ph);
        Canvas c = new Canvas(bm);
        Paint red = new Paint();
        red.setColor(Color.RED);
        red.setStrokeWidth(1);
        if (e != null && e.maxRow >= 0) c.drawLine(0, e.maxRow + 1, w, e.maxRow + 1, red);
        Paint blue = new Paint();
        blue.setColor(Color.BLUE);
        blue.setStrokeWidth(1);
        int sys = Report.dimenPx(getResources(), "status_bar_height");
        if (sys > 0 && sys < ph) c.drawLine(0, sys, w, sys, blue);
        return bm;
    }

    private void showResult(String text, Bitmap white, Bitmap black) {
        if (isFinishing()) return;
        ScrollView scroll = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 12);
        col.setPadding(pad, Ui.TOP_PAD_PX, pad, pad);
        scroll.addView(col);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.addView(Ui.button(this, "Назад", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        }));
        buttons.addView(Ui.button(this, "Повторить", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                recreate();
            }
        }));
        col.addView(buttons);
        col.addView(Ui.mono(this, text));
        if (white != null) {
            col.addView(Ui.mono(this, "\nВерх экрана на белом фоне (красная линия: найденный низ, синяя: по системе):"));
            col.addView(imageView(white));
        }
        if (black != null) {
            col.addView(Ui.mono(this, "\nТо же на чёрном фоне:"));
            col.addView(imageView(black));
        }
        setContentView(scroll);
    }

    private ImageView imageView(Bitmap b) {
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(b);
        iv.setScaleType(ImageView.ScaleType.FIT_XY);
        iv.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, b.getHeight()));
        return iv;
    }

    @Override
    protected void onDestroy() {
        h.removeCallbacksAndMessages(null);
        cleanup();
        super.onDestroy();
    }
}
