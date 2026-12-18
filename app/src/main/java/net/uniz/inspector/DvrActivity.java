package net.uniz.inspector;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.text.format.DateFormat;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * Цель A: список роликов/фото регистратора и их скачивание на магнитолу (внутренняя память или
 * воткнутая флешка). Отправка на телефон сюда не входит — это отдельный, не обязательный шаг
 * поверх уже скачанного файла (например, через PhoneDrop).
 * <p>
 * Протокол — DvrClient, прочитан из собственного кода com.chinatsp.dvrcamera, без авторизации.
 * Не проверено на реальном устройстве: см. комментарий в DvrClient.
 */
public class DvrActivity extends Activity {
    private static final int REQ_WRITE = 9;

    private LinearLayout destRow;
    private LinearLayout fileList;
    private TextView status;
    private File selectedDest;
    private final List<File> destinations = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Actions.askStorage(this, REQ_WRITE);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 12);
        col.setPadding(pad, Ui.TOP_PAD_PX, pad, pad);

        ViewGroup top = new Flow(this);
        top.addView(Ui.button(this, "Назад", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        }));
        for (final int dirType : DvrClient.allDirTypes()) {
            top.addView(Ui.button(this, DvrClient.dirTypeName(dirType), new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    load(new int[]{dirType});
                }
            }));
        }
        top.addView(Ui.button(this, "Всё сразу", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                load(DvrClient.allDirTypes());
            }
        }));
        top.addView(Ui.button(this, "Искать NOR/EVT/PHO/ADS на диске", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                scanLocalFolders();
            }
        }));
        top.addView(Ui.button(this, "Проверить /mnt/media_rw/udisk_dvr напрямую", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                checkKnownDvrPaths();
            }
        }));
        top.addView(Ui.button(this, "Показать /proc/mounts", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showProcMounts();
            }
        }));
        top.addView(Ui.button(this, "Проверить getNewestFile/getCalenderParam", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                checkAltEndpoints();
            }
        }));
        col.addView(top);

        TextView destLabel = new TextView(this);
        destLabel.setText("Куда сохранять:");
        destLabel.setTextSize(14);
        col.addView(destLabel);

        HorizontalScrollView destScroll = new HorizontalScrollView(this);
        destRow = new LinearLayout(this);
        destRow.setOrientation(LinearLayout.HORIZONTAL);
        destScroll.addView(destRow);
        col.addView(destScroll);

        status = new TextView(this);
        status.setTextSize(13);
        status.setTextIsSelectable(true); // so the raw JSON diagnostics can be long-pressed and copied
        status.setText("Выберите категорию выше, чтобы получить список файлов с модуля регистратора ("
                + DvrClient.HOST + ").");

        ScrollView sv = new ScrollView(this);
        LinearLayout svCol = new LinearLayout(this);
        svCol.setOrientation(LinearLayout.VERTICAL);
        svCol.addView(status);
        fileList = new LinearLayout(this);
        fileList.setOrientation(LinearLayout.VERTICAL);
        svCol.addView(fileList);
        sv.addView(svCol);
        col.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(col);

        refreshDestinations();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_WRITE) refreshDestinations();
    }

    // ---------------------------------------------------------------- destinations (internal / USB)

    /**
     * Внутренняя память всегда первая и всегда есть. Съёмные тома (обычно это и есть воткнутая
     * флешка) — через StorageManager.getStorageVolumes(), тот же механизм, что уже проверен и
     * работает в Finder.volumes(). Если на этой прошивке путь тома недоступен для прямой записи
     * через java.io.File (не подтверждено без теста в машине), соответствующая кнопка просто не
     * появится — ниже отфильтрованы только реально пишущиеся пути.
     */
    private void refreshDestinations() {
        destinations.clear();
        destRow.removeAllViews();

        File internal = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "UniZInspector/DVR");
        destinations.add(internal);

        if (Build.VERSION.SDK_INT >= 24 && Actions.hasRead(this)) {
            try {
                StorageManager sm = (StorageManager) getSystemService(Context.STORAGE_SERVICE);
                for (StorageVolume v : sm.getStorageVolumes()) {
                    if (v.isPrimary()) continue; // внутренняя память уже добавлена выше
                    try {
                        Object o = StorageVolume.class.getMethod("getPath").invoke(v);
                        if (o == null) continue;
                        File root = new File(o.toString());
                        if (root.exists() && root.canWrite()) {
                            destinations.add(new File(root, "UniZInspector/DVR"));
                        }
                    } catch (Throwable ignore) {
                        // скрытый метод недоступен на этой прошивке — пропускаем том молча
                    }
                }
            } catch (Throwable ignore) {
            }
        }

        for (int i = 0; i < destinations.size(); i++) {
            final File d = destinations.get(i);
            final boolean removable = i > 0;
            String label = (removable ? "Флешка: " : "Внутр. память: ") + d.getPath();
            TextView b = new TextView(this);
            b.setText(label);
            b.setTextSize(14);
            b.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
            b.setClickable(true);
            final TextView self = b;
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectedDest = d;
                    markSelected(self);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Ui.dp(this, 8);
            destRow.addView(b, lp);
        }
        if (!destinations.isEmpty()) {
            selectedDest = destinations.get(destinations.size() - 1); // флешка, если есть, иначе внутренняя
            markSelected((TextView) destRow.getChildAt(destRow.getChildCount() - 1));
        }
    }

    private void markSelected(TextView selected) {
        for (int i = 0; i < destRow.getChildCount(); i++) {
            TextView t = (TextView) destRow.getChildAt(i);
            t.setBackgroundColor(t == selected ? Color.rgb(200, 230, 200) : Color.rgb(235, 235, 235));
        }
    }

    // ---------------------------------------------------------------- local-storage scan
    //
    // The network module (192.168.3.101:7788) genuinely answered "statue=0, totalFileNum=0" for
    // every video category — a truthful empty index, not an error — while the factory app's own
    // native gallery showed real footage. Reading com.chinatsp.dvrcamera's decompiled code
    // (BuiltinCameraManager.getFilePath / AlbumFileUtil) shows this firmware variant stores
    // recordings as plain files under <sdcard root>/NOR (normal/loop), /EVT (emergency), /PHO
    // (photo), /ADS (DAS) — read directly off storage, no network server involved at all. This
    // scans every storage root we can find for those exact folder names instead of guessing which
    // one the native getSdcardRoot() call resolves to on this unit.

    private static final String[] DVR_FOLDER_NAMES = {"NOR", "EVT", "PHO", "ADS"};
    private static final int SCAN_MAX_DEPTH = 5;
    private static final int SCAN_MAX_DIRS = 8000; // safety cap so a huge internal storage can't hang the scan

    private void scanLocalFolders() {
        status.setText("Ищу папки NOR / EVT / PHO / ADS на всех дисках — это может занять немного времени...");
        fileList.removeAllViews();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String report = doScanLocalFolders();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        status.setText(report);
                    }
                });
            }
        }).start();
    }

    private String doScanLocalFolders() {
        List<File> roots = new ArrayList<>();
        File internal = Environment.getExternalStorageDirectory();
        if (internal != null) {
            roots.add(internal);
            roots.add(new File(internal, "dvr")); // native fallback path if getSdcardRoot() itself fails
        }
        if (Build.VERSION.SDK_INT >= 24) {
            try {
                StorageManager sm = (StorageManager) getSystemService(Context.STORAGE_SERVICE);
                for (StorageVolume v : sm.getStorageVolumes()) {
                    try {
                        Object o = StorageVolume.class.getMethod("getPath").invoke(v);
                        if (o != null) {
                            File f = new File(o.toString());
                            if (f.exists()) roots.add(f);
                        }
                    } catch (Throwable ignore) {
                    }
                }
            } catch (Throwable ignore) {
            }
        }
        // Common raw mount parents — list their immediate children as extra candidate roots too,
        // in case the DVR's card is mounted somewhere StorageManager doesn't report to this app.
        for (String parent : new String[]{"/mnt/media_rw", "/storage", "/mnt"}) {
            File pf = new File(parent);
            File[] kids = pf.listFiles();
            if (kids != null) {
                for (File k : kids) roots.add(k);
            }
        }

        StringBuilder sb = new StringBuilder();
        sb.append("Проверенные корни:\n");
        List<File> seenRoots = new ArrayList<>();
        for (File r : roots) {
            String canon;
            try {
                canon = r.getCanonicalPath();
            } catch (Throwable t) {
                canon = r.getAbsolutePath();
            }
            boolean dup = false;
            for (File s : seenRoots) {
                if (s.getAbsolutePath().equals(canon)) {
                    dup = true;
                    break;
                }
            }
            if (dup) continue;
            File rc = new File(canon);
            seenRoots.add(rc);
            sb.append("  ").append(canon).append(r.exists() ? "" : "  (нет доступа/не существует)").append("\n");
        }
        sb.append("\nНайдено:\n");

        int[] dirsVisited = {0};
        List<File> found = new ArrayList<>();
        for (File root : seenRoots) {
            scanDir(root, 0, dirsVisited, found);
            if (dirsVisited[0] >= SCAN_MAX_DIRS) break;
        }

        if (found.isEmpty()) {
            sb.append("  ничего не нашлось (проверено папок: ").append(dirsVisited[0]).append(")\n");
        } else {
            for (File f : found) {
                File[] inside = f.listFiles();
                int count = inside == null ? -1 : inside.length;
                sb.append("  ").append(f.getAbsolutePath())
                        .append("  —  файлов внутри: ").append(count == -1 ? "нет доступа" : String.valueOf(count))
                        .append("\n");
                if (inside != null && inside.length > 0) {
                    java.util.Arrays.sort(inside, new java.util.Comparator<File>() {
                        @Override
                        public int compare(File a, File b) {
                            return Long.compare(b.lastModified(), a.lastModified());
                        }
                    });
                    for (int i = 0; i < Math.min(3, inside.length); i++) {
                        File it = inside[i];
                        sb.append("      ").append(it.getName()).append("  (")
                                .append(DateFormat.format("yyyy-MM-dd HH:mm:ss", new Date(it.lastModified())))
                                .append(", ").append(it.length()).append(" Б)\n");
                    }
                }
            }
        }
        return sb.toString();
    }

    // ---------------------------------------------------------------- direct known-path check
    //
    // The factory app hardcodes /mnt/media_rw/udisk_apa as the root for a SIBLING video feature
    // (parking-assist sentry clips — UploadUtil.root), and BuiltinCameraManager's own storage
    // broadcast receiver explicitly checks for the string "udisk_dvr" in MEDIA_MOUNTED/MEDIA_EJECT
    // URIs. Together that's strong evidence the DVR's real storage is a separate mounted volume
    // literally named udisk_dvr — not a plain folder under /storage/emulated/0. The earlier scan
    // (doScanLocalFolders) could miss it: it only looks at /mnt/media_rw's children if
    // listFiles() on /mnt/media_rw itself succeeds, and a third-party app is often denied that
    // directory *listing* even when it CAN read a specific known child path directly. This checks
    // the exact candidate paths with no dependency on listing their parent first.

    private static final String[] KNOWN_DVR_PATHS = {
            // The DVR/"regular" categories (NOR/EVT/PHO/ADS) queried via the network protocol are
            // confirmed genuinely empty on this unit (three independent endpoints agree). But the
            // footage the user actually plays back comes from a DIFFERENT screen in the same APK —
            // "环视行车记录仪" (CloudEyeCameraMainActivity, the 4-camera surround/HD view), which
            // uses a completely separate manager (BuiltinHDCameraManager) and a hardcoded fallback
            // path read straight from its own decompiled source (InsideFileUtil.root):
            "/data/navi/chinatsp/dvr/camera",
            "/data/navi/chinatsp/dvr",
            "/data/navi/chinatsp",
            "/data/navi",
            "/mnt/media_rw/udisk_dvr",
            "/mnt/media_rw/udisk_apa",
            "/storage/udisk_dvr",
            "/mnt/udisk_dvr",
            "/mnt/runtime/default/udisk_dvr",
            "/storage/emulated/0/udisk_dvr",
    };

    private void checkKnownDvrPaths() {
        status.setText("Проверяю конкретные пути напрямую...");
        fileList.removeAllViews();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String report = doCheckKnownDvrPaths();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        status.setText(report);
                    }
                });
            }
        }).start();
    }

    private String doCheckKnownDvrPaths() {
        StringBuilder sb = new StringBuilder();
        for (String path : KNOWN_DVR_PATHS) {
            File f = new File(path);
            sb.append(path).append("\n");
            boolean exists;
            try {
                exists = f.exists();
            } catch (Throwable t) {
                sb.append("  exists() бросил исключение: ").append(t).append("\n\n");
                continue;
            }
            sb.append("  exists=").append(exists)
                    .append(" isDirectory=").append(f.isDirectory())
                    .append(" canRead=").append(f.canRead())
                    .append(" canExecute=").append(f.canExecute())
                    .append("\n");
            if (!exists) {
                sb.append("\n");
                continue;
            }
            File[] kids;
            try {
                kids = f.listFiles();
            } catch (Throwable t) {
                sb.append("  listFiles() бросил исключение: ").append(t).append("\n\n");
                continue;
            }
            if (kids == null) {
                sb.append("  listFiles() = null (есть, но доступ к содержимому запрещён)\n\n");
                continue;
            }
            sb.append("  Содержимое (").append(kids.length).append("):\n");
            for (File k : kids) {
                sb.append("    ").append(k.getName()).append(k.isDirectory() ? "/" : "").append("\n");
                // Один уровень вглубь — если это и есть корень регистратора, тут должны быть
                // NOR/EVT/PHO/ADS с настоящими файлами внутри.
                if (k.isDirectory()) {
                    File[] inner;
                    try {
                        inner = k.listFiles();
                    } catch (Throwable t) {
                        inner = null;
                    }
                    if (inner != null) {
                        for (int i = 0; i < Math.min(5, inner.length); i++) {
                            File it = inner[i];
                            sb.append("        ").append(it.getName())
                                    .append("  (").append(DateFormat.format("yyyy-MM-dd HH:mm:ss", new Date(it.lastModified())))
                                    .append(", ").append(it.length()).append(" Б)\n");
                        }
                        if (inner.length > 5) sb.append("        … и ещё ").append(inner.length - 5).append("\n");
                    } else if (inner == null && k.isDirectory()) {
                        sb.append("        (listFiles внутри = null)\n");
                    }
                }
            }
            sb.append("\n");
        }
        return sb.toString();
    }

    // ---------------------------------------------------------------- alternate endpoints
    //
    // /proc/mounts showed no SD card or USB disk mounted anywhere in Android's own filesystem at
    // all — only internal eMMC partitions. So the card really is only reachable through the
    // network module, which means the earlier empty getFileList result deserves a second look via
    // two endpoints we hadn't tried: getNewestFile (no date range, no paging — just "newest file in
    // this category") and getCalenderParam (which dates actually have recordings). If either shows
    // real data while getFileList stays empty, that pins the bug to the listing endpoint itself.

    private void checkAltEndpoints() {
        status.setText("Проверяю getNewestFile и getCalenderParam по всем категориям...");
        fileList.removeAllViews();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String report = doCheckAltEndpoints();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        status.setText(report);
                    }
                });
            }
        }).start();
    }

    private String doCheckAltEndpoints() {
        StringBuilder sb = new StringBuilder();
        for (int dirType : DvrClient.allDirTypes()) {
            sb.append("=== ").append(DvrClient.dirTypeName(dirType)).append(" ===\n");

            DvrClient.RawResult newest = DvrClient.getNewestFile(dirType);
            sb.append("getNewestFile →\n");
            if (!newest.error.isEmpty()) {
                sb.append("  ошибка: ").append(newest.error).append("\n");
            } else {
                sb.append("  запрос:  ").append(newest.rawRequest).append("\n");
                sb.append("  ответ:   ").append(truncate(newest.rawResponse, 1000)).append("\n");
            }

            DvrClient.RawResult cal = DvrClient.getCalenderParam(dirType);
            sb.append("getCalenderParam →\n");
            if (!cal.error.isEmpty()) {
                sb.append("  ошибка: ").append(cal.error).append("\n");
            } else {
                sb.append("  запрос:  ").append(cal.rawRequest).append("\n");
                sb.append("  ответ:   ").append(truncate(cal.rawResponse, 1000)).append("\n");
            }
            sb.append("\n");
        }
        return sb.toString();
    }

    // ---------------------------------------------------------------- /proc/mounts
    //
    // Guessing mount-point names (udisk_dvr, udisk_apa) came up empty — none of those paths exist
    // at all on this unit. Rather than guess more names, read the real mount table directly:
    // /proc/mounts is a plain file (not a directory listing), so it's usually readable by any app
    // regardless of the storage-permission walls that block listFiles() on /mnt or /storage. This
    // shows the real device/mount-point name, whatever it actually is on this firmware.

    private void showProcMounts() {
        status.setText("Читаю /proc/mounts...");
        fileList.removeAllViews();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String report = doShowProcMounts();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        status.setText(report);
                    }
                });
            }
        }).start();
    }

    private String doShowProcMounts() {
        StringBuilder sb = new StringBuilder();
        String raw = readWholeFile("/proc/mounts");
        if (raw == null) raw = readWholeFile("/proc/self/mounts");
        if (raw == null) {
            sb.append("Не удалось прочитать ни /proc/mounts, ни /proc/self/mounts (доступ запрещён или файла нет).\n");
            return sb.toString();
        }
        String[] lines = raw.split("\n");
        sb.append("Всего строк в таблице монтирования: ").append(lines.length).append("\n\n");

        sb.append("--- Строки, похожие на хранилище регистратора/карты (dvr, cam, evs, media_rw, sdcard, usb, vold) ---\n");
        boolean any = false;
        for (String line : lines) {
            String low = line.toLowerCase();
            if (low.contains("dvr") || low.contains("cam") || low.contains("evs") || low.contains("media_rw")
                    || low.contains("sdcard") || low.contains("usb") || low.contains("vold") || low.contains("udisk")) {
                sb.append(line).append("\n");
                any = true;
            }
        }
        if (!any) sb.append("(ничего не совпало по ключевым словам)\n");

        sb.append("\n--- Весь /proc/mounts целиком ---\n").append(raw);
        return sb.toString();
    }

    private static String readWholeFile(String path) {
        File f = new File(path);
        if (!f.exists()) return null;
        try {
            java.io.BufferedReader br = new java.io.BufferedReader(new java.io.FileReader(f));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append("\n");
            }
            br.close();
            return sb.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    /** Depth-limited search for directories named NOR/EVT/PHO/ADS (case-insensitive). */
    private void scanDir(File dir, int depth, int[] dirsVisited, List<File> found) {
        if (dir == null || depth > SCAN_MAX_DEPTH || dirsVisited[0] >= SCAN_MAX_DIRS) return;
        dirsVisited[0]++;
        File[] kids;
        try {
            kids = dir.listFiles();
        } catch (Throwable t) {
            return;
        }
        if (kids == null) return;
        for (File k : kids) {
            if (dirsVisited[0] >= SCAN_MAX_DIRS) return;
            if (!k.isDirectory()) continue;
            String name = k.getName();
            for (String want : DVR_FOLDER_NAMES) {
                if (want.equalsIgnoreCase(name)) {
                    found.add(k);
                    break;
                }
            }
            // Android/, .../data and .../obb on shared storage are huge and permission-walled — skip them.
            if (name.equals("Android")) continue;
            scanDir(k, depth + 1, dirsVisited, found);
        }
    }

    // ---------------------------------------------------------------- listing

    private void load(final int[] dirTypes) {
        fileList.removeAllViews();
        status.setText("Запрашиваю список у " + DvrClient.HOST + "...");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<DvrClient.FileInfo> all = new ArrayList<>();
                final StringBuilder errors = new StringBuilder();
                final StringBuilder diag = new StringBuilder();
                for (int dirType : dirTypes) {
                    DvrClient.ListResult r = DvrClient.getAllFiles(dirType);
                    if (r.ok) {
                        all.addAll(r.files);
                    } else {
                        errors.append(DvrClient.dirTypeName(dirType)).append(": ").append(r.error).append("\n");
                    }
                    diag.append("=== ").append(DvrClient.dirTypeName(dirType)).append(" ===\n")
                            .append("→ ").append(truncate(r.rawRequest, 500)).append("\n")
                            .append("← ").append(truncate(r.rawResponse, 1500)).append("\n\n");
                }
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        showFiles(all, errors.toString(), diag.toString());
                    }
                });
            }
        }).start();
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) + "…[обрезано]" : s;
    }

    private void showFiles(List<DvrClient.FileInfo> files, String errors, String diag) {
        fileList.removeAllViews();
        StringBuilder st = new StringBuilder();
        st.append("Найдено файлов: ").append(files.size());
        if (!errors.isEmpty()) st.append("\nОшибки:\n").append(errors);
        st.append("\n\n--- Сырой запрос/ответ сервера (для разбора) ---\n").append(diag);
        status.setText(st.toString());
        if (files.isEmpty()) return;

        // новые сверху
        java.util.Collections.sort(files, new java.util.Comparator<DvrClient.FileInfo>() {
            @Override
            public int compare(DvrClient.FileInfo a, DvrClient.FileInfo b) {
                return Long.compare(b.createTime, a.createTime);
            }
        });
        for (final DvrClient.FileInfo f : files) {
            fileList.addView(row(f));
        }
    }

    private View row(final DvrClient.FileInfo f) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 10));

        TextView title = new TextView(this);
        String when = f.createTime > 0
                ? DateFormat.format("yyyy-MM-dd HH:mm:ss", new Date(f.createTime)).toString()
                : "? время";
        title.setText(DvrClient.dirTypeName(f.dirType) + "  ·  канал " + f.channel + "  ·  " + when + "  ·  "
                + Finder.fmtSize(f.fileSize));
        title.setTextSize(14);
        r.addView(title);

        TextView name = new TextView(this);
        name.setText(f.fileName);
        name.setTextSize(12);
        name.setTextColor(Color.DKGRAY);
        r.addView(name);

        ViewGroup actions = new Flow(this);
        final TextView progress = new TextView(this);
        progress.setTextSize(12);
        actions.addView(Ui.button(this, "Скачать", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startDownload(f, progress);
            }
        }));
        r.addView(actions);
        r.addView(progress);
        return r;
    }

    // ---------------------------------------------------------------- download

    private void startDownload(final DvrClient.FileInfo f, final TextView progress) {
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            progress.setText("Нет разрешения на запись в хранилище.");
            Actions.askStorage(this, REQ_WRITE);
            return;
        }
        final File dir = selectedDest;
        if (dir == null) {
            progress.setText("Не выбрано, куда сохранять.");
            return;
        }
        if (!dir.exists() && !dir.mkdirs()) {
            progress.setText("Не удалось создать папку " + dir);
            return;
        }
        final File dest = uniqueName(dir, f.fileName);
        progress.setText("Скачивание: 0%");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    DvrClient.download(f, dest, new DvrClient.Progress() {
                        private long lastUpdate;

                        @Override
                        public boolean onProgress(final long written, final long total) {
                            long now = System.currentTimeMillis();
                            if (now - lastUpdate < 300) return true; // не дёргать UI на каждый блок
                            lastUpdate = now;
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    if (total > 0) {
                                        int pct = (int) (written * 100 / total);
                                        progress.setText("Скачивание: " + pct + "%  (" + Finder.fmtSize(written) + " из " + Finder.fmtSize(total) + ")");
                                    } else {
                                        progress.setText("Скачивание: " + Finder.fmtSize(written));
                                    }
                                }
                            });
                            return true;
                        }
                    });
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            progress.setText("Готово: " + dest.getAbsolutePath());
                        }
                    });
                } catch (final Throwable t) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            progress.setText("Ошибка: " + t.getClass().getSimpleName() + ": " + t.getMessage());
                        }
                    });
                }
            }
        }).start();
    }

    private static File uniqueName(File dir, String name) {
        File f = new File(dir, name);
        if (!f.exists()) return f;
        String base = name;
        String ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            base = name.substring(0, dot);
            ext = name.substring(dot);
        }
        int i = 2;
        File alt;
        do {
            alt = new File(dir, base + "_" + i + ext);
            i++;
        } while (alt.exists());
        return alt;
    }
}
