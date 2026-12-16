package net.uniz.inspector;

import android.app.Activity;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.DocumentsContract;

import java.io.File;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Aggressive storage finder: looks for the dash-cam microSD card by every non-root route the system exposes.
 * It only reads and lists. Nothing is written, deleted or changed, and no file contents are fetched.
 */
final class Finder {
    static final String[] CANDIDATES = {
            "/storage", "/storage/emulated", "/storage/emulated/0", "/storage/self", "/storage/self/primary",
            "/storage/sdcard0", "/storage/sdcard1", "/storage/sdcard2", "/storage/extsd", "/storage/ext_sd",
            "/storage/extSdCard", "/storage/external_SD", "/storage/external_sd", "/storage/external", "/storage/usb",
            "/storage/usbotg", "/storage/usb0", "/storage/usb1", "/storage/udisk", "/storage/UDISK", "/storage/tfcard",
            "/storage/TF", "/storage/sd", "/storage/card", "/storage/microsd",
            "/mnt", "/mnt/sdcard", "/mnt/sdcard0", "/mnt/sdcard1", "/mnt/sdcard2", "/mnt/extsd", "/mnt/ext_sd",
            "/mnt/ext_sdcard", "/mnt/external_sd", "/mnt/m_external_sd", "/mnt/external", "/mnt/usb", "/mnt/usb_storage",
            "/mnt/usbhost", "/mnt/usbhost1", "/mnt/udisk", "/mnt/UDISK", "/mnt/tf", "/mnt/tfcard", "/mnt/TF", "/mnt/dvr",
            "/mnt/dvrtemp", "/mnt/cardvr", "/mnt/media_rw", "/mnt/runtime", "/mnt/runtime/default", "/mnt/runtime/read",
            "/mnt/runtime/write", "/mnt/user", "/mnt/user/0", "/mnt/pass_through", "/mnt/pass_through/0", "/mnt/vendor",
            "/mnt/obb", "/mnt/asec", "/mnt/secure",
            "/sdcard", "/sdcard1", "/sdcard2", "/extsd", "/ext_sd", "/external_sd", "/udisk", "/usbdisk", "/tf", "/TF",
            "/dvr", "/DVR", "/cardvr", "/CARDVR", "/record", "/Record", "/video", "/Video", "/DCIM",
            "/data/media", "/data/media/0", "/data/dvr", "/data/cardvr", "/data/vendor/dvr", "/data/vendor",
            "/cache", "/oem", "/persist", "/mnt/vendor/persist", "/vendor/dvr", "/system/dvr"};

    private static final String[] PARENTS = {"/storage", "/mnt", "/mnt/media_rw", "/mnt/runtime/default", "/mnt/runtime/read",
            "/mnt/runtime/write", "/mnt/user/0", "/mnt/pass_through/0", "/mnt/vendor"};

    private static final Set<String> MEDIA_EXT = new HashSet<>(Arrays.asList("mp4", "mov", "avi", "mkv", "ts", "3gp", "m4v",
            "mpg", "mpeg", "h264", "264", "mjpeg", "jpg", "jpeg", "png", "bmp", "gif", "wav", "mp3", "aac"));

    static volatile boolean cancel;
    /** Existing readable places found in the last run (shown as quick buttons in the file viewer). */
    static final List<String> roots = Collections.synchronizedList(new ArrayList<String>());

    private Finder() {
    }

    // ---------------------------------------------------------------- small helpers

    static String run(String cmd) {
        return Recorder.run(cmd);
    }

    static String fmtSize(long b) {
        if (b < 1024) return b + " Б";
        if (b < 1024L * 1024) return String.format(Locale.US, "%.1f КБ", b / 1024.0);
        if (b < 1024L * 1024 * 1024) return String.format(Locale.US, "%.1f МБ", b / 1048576.0);
        return String.format(Locale.US, "%.2f ГБ", b / 1073741824.0);
    }

    static String fmtDate(long ms) {
        if (ms <= 0) return "?";
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date(ms));
    }

    private static String trunc(String v, int n) {
        if (v == null) return "null";
        v = v.replace('\n', ' ');
        return v.length() > n ? v.substring(0, n) + "…" : v;
    }

    private static void dump(StringBuilder s, String path, int max) {
        String t = Extra.readFile(path, max);
        s.append("\n--- ").append(path).append(" ---\n").append(t == null ? "(недоступно)" : t).append("\n");
    }

    private static String[] list(String path) {
        try {
            String[] n = new File(path).list();
            if (n != null) Arrays.sort(n);
            return n;
        } catch (Throwable t) {
            return null;
        }
    }

    private static String stat(String path) {
        try {
            StatFs st = new StatFs(path);
            return fmtSize(st.getTotalBytes()) + " всего, " + fmtSize(st.getAvailableBytes()) + " свободно";
        } catch (Throwable t) {
            return "размер не читается";
        }
    }

    /** Runs a task with a time limit so a hanging provider or system call cannot freeze the whole search. */
    static String timed(final Callable<String> c, int seconds) {
        ExecutorService ex = Executors.newSingleThreadExecutor();
        Future<String> f = ex.submit(c);
        try {
            return f.get(seconds, TimeUnit.SECONDS);
        } catch (java.util.concurrent.TimeoutException te) {
            f.cancel(true);
            return "превышено время ожидания " + seconds + " с";
        } catch (Throwable t) {
            Throwable r = t.getCause() != null ? t.getCause() : t;
            return "ошибка: " + r.getClass().getSimpleName() + ": " + trunc(r.getMessage(), 160);
        } finally {
            ex.shutdownNow();
        }
    }

    // ---------------------------------------------------------------- 1. tables

    private static void kv(StringBuilder s, String dir, String... names) {
        s.append("  ").append(dir).append(": ");
        for (String n : names) {
            String v = Extra.readFile(dir + "/" + n, 120);
            if (v != null && !v.isEmpty()) s.append(n).append("=").append(trunc(v, 80)).append("; ");
        }
        s.append("\n");
    }

    static void tables(StringBuilder s) {
        dump(s, "/proc/mounts", 30000);
        dump(s, "/proc/partitions", 8000);
        dump(s, "/proc/diskstats", 8000);

        s.append("\n--- /sys/block: каждое блочное устройство ---\n");
        String[] blocks = list("/sys/block");
        if (blocks == null) {
            s.append("(недоступно)\n");
        } else {
            for (String b : blocks) {
                String p = "/sys/block/" + b;
                String sz = Extra.readFile(p + "/size", 30);
                long mbv = -1;
                try {
                    mbv = Long.parseLong(sz.trim()) * 512L / (1024 * 1024);
                } catch (Throwable ignore) {
                }
                s.append("  ").append(b).append(": ").append(mbv >= 0 ? mbv + " МБ" : "?")
                        .append(", removable=").append(Extra.readFile(p + "/removable", 8))
                        .append(", ro=").append(Extra.readFile(p + "/ro", 8))
                        .append(", dev=").append(Extra.readFile(p + "/dev", 16))
                        .append(", тип=").append(Extra.readFile(p + "/device/type", 30))
                        .append(", имя=").append(Extra.readFile(p + "/device/name", 60))
                        .append(", модель=").append(Extra.readFile(p + "/device/model", 60))
                        .append(", вендор=").append(Extra.readFile(p + "/device/vendor", 60)).append("\n");
            }
        }
        names(s, "/sys/class/block");
        names(s, "/dev/block");
        names(s, "/dev/block/vold");
        names(s, "/dev/block/platform");

        s.append("\n--- MMC / SD (sysfs) ---\n");
        String[] hosts = list("/sys/class/mmc_host");
        if (hosts == null) {
            s.append("/sys/class/mmc_host: недоступно\n");
        } else {
            s.append("/sys/class/mmc_host: ").append(Arrays.toString(hosts)).append("\n");
            for (String h : hosts) {
                String[] kids = list("/sys/class/mmc_host/" + h);
                s.append("  ").append(h).append(" содержит: ").append(kids == null ? "(закрыто)" : Arrays.toString(kids)).append("\n");
                if (kids != null) {
                    for (String k : kids) {
                        if (k.startsWith(h + ":")) {
                            kv(s, "/sys/class/mmc_host/" + h + "/" + k, "type", "name", "manfid", "oemid", "hwrev", "fwrev",
                                    "date", "erase_size", "preferred_erase_size", "uevent");
                        }
                    }
                }
            }
        }
        String[] mmcDev = list("/sys/bus/mmc/devices");
        s.append("/sys/bus/mmc/devices: ").append(mmcDev == null ? "недоступно" : Arrays.toString(mmcDev)).append("\n");
        if (mmcDev != null) {
            for (String d : mmcDev) kv(s, "/sys/bus/mmc/devices/" + d, "type", "name", "manfid", "oemid", "hwrev", "fwrev", "date");
        }

        s.append("\n--- USB (sysfs, без серийных номеров) ---\n");
        String[] usb = list("/sys/bus/usb/devices");
        if (usb == null) {
            s.append("/sys/bus/usb/devices: недоступно\n");
        } else {
            for (String d : usb) {
                kv(s, "/sys/bus/usb/devices/" + d, "idVendor", "idProduct", "manufacturer", "product", "speed", "busnum", "devnum",
                        "bDeviceClass", "bInterfaceClass", "bNumInterfaces");
            }
        }
        names(s, "/sys/class/scsi_disk");
        names(s, "/sys/class/scsi_host");
        names(s, "/sys/class/udc");
        s.append("\n--- платформенные устройства mmc/msdc/usb/ufs ---\n")
                .append(run("ls /sys/bus/platform/devices 2>&1 | grep -i -E 'mmc|msdc|usb|ufs|sdio|tf|sd'")).append("\n");
        s.append("\n--- ls -l /dev/block (все узлы) ---\n").append(run("ls -l /dev/block 2>&1 | head -120")).append("\n");
    }

    private static void names(StringBuilder s, String path) {
        String[] n = list(path);
        s.append(path).append(": ");
        if (n == null) {
            s.append("(недоступно)\n");
            return;
        }
        s.append(n.length).append(" шт.");
        if (n.length > 0 && n.length <= 400) s.append(": ").append(Arrays.toString(n));
        s.append("\n");
    }

    // ---------------------------------------------------------------- 2. candidates

    private static void probe(StringBuilder s, String path, Set<String> seen) {
        if (!seen.add(path)) return;
        File d = new File(path);
        if (!d.exists()) return;
        s.append(path).append(": ").append(d.isDirectory() ? "папка" : "файл").append(", читается ").append(d.canRead())
                .append(", открывается ").append(d.canExecute()).append(", пишется ").append(d.canWrite());
        String[] kids = d.isDirectory() ? list(path) : null;
        if (d.isDirectory()) {
            if (kids == null) {
                s.append(", содержимое НЕДОСТУПНО (").append(trunc(run("ls -ld " + path), 120)).append(")\n");
                return;
            }
            s.append(", элементов ").append(kids.length).append(", ").append(stat(path)).append("\n");
            if (!roots.contains(path)) roots.add(path);
            int n = 0;
            for (String k : kids) {
                if (n++ >= 14) {
                    s.append("      …\n");
                    break;
                }
                File c = new File(d, k);
                s.append("      ").append(k).append(c.isDirectory() ? "/" : "").append(c.isDirectory()
                        ? (list(c.getPath()) == null ? "  (внутрь не заглянуть)" : "")
                        : "  " + fmtSize(c.length())).append("\n");
            }
        } else {
            s.append(", размер ").append(fmtSize(d.length())).append("\n");
        }
    }

    static void candidates(StringBuilder s) {
        roots.clear();
        Set<String> seen = new HashSet<>();
        s.append("Проверяю ").append(CANDIDATES.length).append(" известных путей и все вложенные в /storage, /mnt и подобные.\n");
        s.append("(Показаны только существующие. Остальные пути из списка отсутствуют.)\n\n");
        for (String c : CANDIDATES) probe(s, c, seen);
        s.append("\n-- вложенные в родительские каталоги --\n");
        for (String p : PARENTS) {
            String[] kids = list(p);
            if (kids == null) continue;
            for (String k : kids) probe(s, p + "/" + k, seen);
        }
    }

    // ---------------------------------------------------------------- 3. storage manager

    static void volumes(Activity a, StringBuilder s) {
        s.append("Environment.getExternalStorageState: ").append(Environment.getExternalStorageState()).append("\n");
        StorageManager sm = (StorageManager) a.getSystemService(Context.STORAGE_SERVICE);
        if (Build.VERSION.SDK_INT >= 24) {
            List<StorageVolume> vols = sm.getStorageVolumes();
            s.append("Томов по версии StorageManager: ").append(vols.size()).append("\n");
            for (StorageVolume v : vols) {
                String path = "?";
                try {
                    Object o = StorageVolume.class.getMethod("getPath").invoke(v);
                    if (o != null) path = o.toString();
                } catch (Throwable t) {
                    path = "(getPath: " + t.getClass().getSimpleName() + ")";
                }
                s.append("  «").append(v.getDescription(a)).append("» путь ").append(path).append(", uuid ").append(v.getUuid())
                        .append(", состояние ").append(v.getState()).append(", съёмный ").append(v.isRemovable())
                        .append(", основной ").append(v.isPrimary()).append(", эмулируемый ").append(v.isEmulated()).append("\n");
            }
        }
        try {
            Object arr = StorageManager.class.getMethod("getVolumeList").invoke(sm);
            int n = java.lang.reflect.Array.getLength(arr);
            s.append("Скрытый getVolumeList(): ").append(n).append(" шт.\n");
            for (int i = 0; i < n; i++) {
                Object v = java.lang.reflect.Array.get(arr, i);
                Object p = v.getClass().getMethod("getPath").invoke(v);
                Object st = null;
                try {
                    st = StorageManager.class.getMethod("getVolumeState", String.class).invoke(sm, String.valueOf(p));
                } catch (Throwable ignore) {
                }
                s.append("  ").append(p).append(" состояние ").append(st).append("\n");
            }
        } catch (Throwable t) {
            s.append("Скрытый getVolumeList(): ").append(t.getClass().getSimpleName()).append("\n");
        }
        try {
            Object arr = StorageManager.class.getMethod("getVolumePaths").invoke(sm);
            s.append("Скрытый getVolumePaths(): ").append(Arrays.toString((Object[]) arr)).append("\n");
        } catch (Throwable t) {
            s.append("Скрытый getVolumePaths(): ").append(t.getClass().getSimpleName()).append("\n");
        }
        File[] f1 = a.getExternalFilesDirs(null);
        File[] f2 = a.getExternalCacheDirs();
        File[] f3 = Build.VERSION.SDK_INT >= 21 ? a.getExternalMediaDirs() : new File[0];
        s.append("getExternalFilesDirs: ").append(f1 == null ? "null" : Arrays.toString(f1)).append("\n");
        s.append("getExternalCacheDirs: ").append(f2 == null ? "null" : Arrays.toString(f2)).append("\n");
        s.append("getExternalMediaDirs: ").append(f3 == null ? "null" : Arrays.toString(f3)).append("\n");
    }

    // ---------------------------------------------------------------- 4. MediaStore index

    static void mediaStore(final Activity a, StringBuilder s) {
        if (!Actions.hasRead(a)) {
            s.append("Нет разрешения на чтение хранилища: индекс медиа не прочитать (разрешение запрашивается при открытии этого экрана).\n");
        }
        final ContentResolver cr = a.getContentResolver();
        String[][] uris = {
                {"видео", "content://media/external/video/media"},
                {"фото", "content://media/external/images/media"},
                {"аудио", "content://media/external/audio/media"},
                {"все файлы", "content://media/external/file"},
                {"внутренний индекс", "content://media/internal/file"}};
        List<String[]> all = new ArrayList<>(Arrays.asList(uris));
        String[] kids = list("/storage");
        if (kids != null) {
            for (String k : kids) {
                if (k.equals("emulated") || k.equals("self")) continue;
                String l = k.toLowerCase(Locale.ROOT);
                all.add(new String[]{"том " + k + " (вариант 1)", "content://media/external_" + l.replace("-", "") + "/file"});
                all.add(new String[]{"том " + k + " (вариант 2)", "content://media/external-" + l + "/file"});
                all.add(new String[]{"том " + k + " (вариант 3)", "content://media/" + l + "/file"});
            }
        }
        for (final String[] u : all) {
            s.append("\n").append(u[0]).append(" ").append(u[1]).append(": ");
            s.append(timed(new Callable<String>() {
                @Override
                public String call() {
                    return groupIndex(cr, Uri.parse(u[1]));
                }
            }, 25)).append("\n");
        }
    }

    private static String groupIndex(ContentResolver cr, Uri uri) {
        Cursor c = null;
        try {
            c = cr.query(uri, new String[]{"_data", "_size"}, null, null, null);
            if (c == null) return "запрос вернул null";
            Map<String, long[]> groups = new TreeMap<>();
            Map<String, String> sample = new HashMap<>();
            int rows = 0;
            while (c.moveToNext() && rows < 200000) {
                rows++;
                String p = c.getString(0);
                if (p == null) continue;
                String[] parts = p.split("/");
                String g = parts.length >= 4 ? "/" + parts[1] + "/" + parts[2] + "/" + parts[3] : p;
                long[] v = groups.get(g);
                if (v == null) {
                    v = new long[2];
                    groups.put(g, v);
                    sample.put(g, p);
                }
                v[0]++;
                v[1] += c.getLong(1);
            }
            StringBuilder sb = new StringBuilder("записей " + rows + "\n");
            for (Map.Entry<String, long[]> e : groups.entrySet()) {
                sb.append("    ").append(e.getKey()).append(": ").append(e.getValue()[0]).append(" шт., ")
                        .append(fmtSize(e.getValue()[1])).append("   например ").append(sample.get(e.getKey())).append("\n");
            }
            return sb.toString().trim();
        } catch (Throwable t) {
            return t.getClass().getSimpleName() + ": " + trunc(t.getMessage(), 140);
        } finally {
            if (c != null) c.close();
        }
    }

    // ---------------------------------------------------------------- 5. content providers (CoagentMedia first)

    private static String queryUri(ContentResolver cr, Uri uri, int maxRows) {
        StringBuilder sb = new StringBuilder();
        try {
            String type = cr.getType(uri);
            sb.append("тип ").append(type);
        } catch (Throwable t) {
            sb.append("тип: ").append(t.getClass().getSimpleName());
        }
        Cursor c = null;
        try {
            c = cr.query(uri, null, null, null, null);
            if (c == null) {
                sb.append(" | запрос вернул null");
                return sb.toString();
            }
            sb.append(" | столбцы ").append(Arrays.toString(c.getColumnNames())).append(" | строк ").append(c.getCount());
            int n = 0;
            while (c.moveToNext() && n < maxRows) {
                n++;
                sb.append("\n        ");
                for (int i = 0; i < c.getColumnCount() && i < 10; i++) {
                    String v;
                    try {
                        v = c.getString(i);
                    } catch (Throwable t) {
                        v = "(blob)";
                    }
                    sb.append(c.getColumnName(i)).append("=").append(trunc(v, 70)).append("; ");
                }
            }
        } catch (Throwable t) {
            sb.append(" | ").append(t.getClass().getSimpleName()).append(": ").append(trunc(t.getMessage(), 200));
        } finally {
            if (c != null) c.close();
        }
        return sb.toString();
    }

    static void providers(final Activity a, StringBuilder s) {
        final ContentResolver cr = a.getContentResolver();
        s.append("--- CoagentMedia (индексатор медиа com.chinatsp.media.scan): основной адрес и варианты путей ---\n");
        String[] suffixes = {"", "/", "/video", "/videos", "/media", "/file", "/files", "/storage", "/storages", "/usb", "/tf",
                "/sd", "/sdcard", "/mount", "/volume", "/volumes", "/scan", "/list", "/all", "/dvr", "/image", "/images",
                "/audio", "/music", "/photo", "/picture", "/folder", "/path"};
        for (final String suf : suffixes) {
            final String u = "content://CoagentMedia" + suf;
            s.append("  ").append(u).append(" -> ").append(timed(new Callable<String>() {
                @Override
                public String call() {
                    return queryUri(cr, Uri.parse(u), 15);
                }
            }, 8)).append("\n");
        }

        s.append("\n--- Открытые провайдеры, связанные с хранилищем, медиа, файлами и регистратором (без защиты чтения): запрос основного адреса (до 3 строк) ---\n");
        PackageManager pm = a.getPackageManager();
        List<PackageInfo> pkgs = pm.getInstalledPackages(PackageManager.GET_PROVIDERS);
        Collections.sort(pkgs, new java.util.Comparator<PackageInfo>() {
            @Override
            public int compare(PackageInfo x, PackageInfo y) {
                return x.packageName.compareTo(y.packageName);
            }
        });
        int tested = 0;
        for (PackageInfo pi : pkgs) {
            if (pi.providers == null || cancel) continue;
            // Only storage/media/file/DVR related providers: on the phone a blanket sweep crashed Instagram and Xiaomi HyperAI Engine,
            // and on the head unit it could crash a system app.
            for (ProviderInfo p : pi.providers) {
                if (!p.exported || p.readPermission != null || p.authority == null) continue;
                if (p.authority.contains("CoagentMedia") || p.authority.startsWith("media") || p.authority.equals("settings")) continue;
                String key = (pi.packageName + " " + p.authority).toLowerCase(Locale.ROOT);
                if (!key.matches(".*(media|scan|file|storage|usb|dvr|record|video|gallery|album|photo|disk|card|tfcard|tfast|volume|mount|cloudeye|avm).*")) continue;
                for (final String auth : p.authority.split(";")) {
                    tested++;
                    s.append("  ").append(pi.packageName).append(" content://").append(auth).append(" -> ").append(timed(new Callable<String>() {
                        @Override
                        public String call() {
                            return queryUri(cr, Uri.parse("content://" + auth), 3);
                        }
                    }, 6)).append("\n");
                }
            }
        }
        s.append("Опрошено адресов: ").append(tested).append("\n");
    }

    // ---------------------------------------------------------------- 6. walk

    private static boolean interestingDir(String name) {
        String l = name.toLowerCase(Locale.ROOT);
        return l.contains("dcim") || l.contains("dvr") || l.contains("video") || l.contains("movie") || l.contains("record")
                || l.contains("cam") || l.equals("tf") || l.contains("event") || l.contains("front") || l.contains("rear")
                || l.contains("avm") || l.contains("lock") || l.contains("normal") || l.contains("photo") || l.contains("picture")
                || name.contains("行车") || name.contains("录像") || name.contains("视频");
    }

    private static final class WalkStat {
        long dirs, files, media, mediaBytes, newest, oldest = Long.MAX_VALUE, denied;
        final List<String> samples = new ArrayList<>();
        final Map<String, Integer> byDir = new HashMap<>();
        final List<String> interesting = new ArrayList<>();
    }

    private static void walkDir(File d, int depth, WalkStat st, Set<String> visited, long deadline, int[] budget) {
        if (cancel || System.currentTimeMillis() > deadline || budget[0] <= 0) return;
        try {
            String canon = d.getCanonicalPath();
            if (!visited.add(canon)) return;
        } catch (Throwable ignore) {
        }
        File[] kids;
        try {
            kids = d.listFiles();
        } catch (Throwable t) {
            kids = null;
        }
        if (kids == null) {
            st.denied++;
            return;
        }
        st.dirs++;
        for (File k : kids) {
            if (cancel || budget[0] <= 0) return;
            budget[0]--;
            if (k.isDirectory()) {
                if (interestingDir(k.getName()) && st.interesting.size() < 40) st.interesting.add(k.getPath());
                if (depth > 0) walkDir(k, depth - 1, st, visited, deadline, budget);
            } else {
                st.files++;
                String n = k.getName();
                int dot = n.lastIndexOf('.');
                if (dot > 0 && MEDIA_EXT.contains(n.substring(dot + 1).toLowerCase(Locale.ROOT))) {
                    st.media++;
                    long len = k.length();
                    long mt = k.lastModified();
                    st.mediaBytes += len;
                    if (mt > st.newest) st.newest = mt;
                    if (mt > 0 && mt < st.oldest) st.oldest = mt;
                    String parent = d.getPath();
                    Integer c = st.byDir.get(parent);
                    st.byDir.put(parent, c == null ? 1 : c + 1);
                    if (st.samples.size() < 30) st.samples.add(k.getPath() + "  " + fmtSize(len) + "  " + fmtDate(mt));
                }
            }
        }
    }

    static void walk(StringBuilder s, int seconds) {
        long deadline = System.currentTimeMillis() + seconds * 1000L;
        List<String> starts = new ArrayList<>();
        synchronized (roots) {
            for (String r : roots) {
                if (r.equals("/cache") || r.equals("/oem") || r.equals("/persist")) continue;
                starts.add(r);
            }
        }
        if (starts.isEmpty()) {
            s.append("Нет читаемых мест для обхода (сначала нужны результаты поиска по путям).\n");
            return;
        }
        Set<String> visited = new HashSet<>();
        int[] budget = {120000};
        for (String r : starts) {
            if (cancel || System.currentTimeMillis() > deadline) break;
            WalkStat st = new WalkStat();
            walkDir(new File(r), 6, st, visited, deadline, budget);
            if (st.dirs == 0 && st.files == 0) continue;
            s.append("\n▶ ").append(r).append(": папок ").append(st.dirs).append(", файлов ").append(st.files)
                    .append(", видео/фото/аудио ").append(st.media).append(" (").append(fmtSize(st.mediaBytes)).append(")");
            if (st.media > 0) s.append(", от ").append(fmtDate(st.oldest)).append(" до ").append(fmtDate(st.newest));
            s.append(", закрытых папок ").append(st.denied).append("\n");
            for (String i : st.interesting) s.append("    похоже на папку записей: ").append(i).append("\n");
            List<Map.Entry<String, Integer>> es = new ArrayList<>(st.byDir.entrySet());
            Collections.sort(es, new java.util.Comparator<Map.Entry<String, Integer>>() {
                @Override
                public int compare(Map.Entry<String, Integer> x, Map.Entry<String, Integer> y) {
                    return y.getValue() - x.getValue();
                }
            });
            int n = 0;
            for (Map.Entry<String, Integer> e : es) {
                if (n++ >= 10) break;
                s.append("    папка с медиа: ").append(e.getKey()).append("  (").append(e.getValue()).append(" шт.)\n");
            }
            for (String x : st.samples) s.append("    ").append(x).append("\n");
        }
        s.append("\nОбход завершён").append(cancel ? " (остановлен)" : "").append(". Просмотрено элементов: ").append(120000 - budget[0]).append("\n");
    }

    // ---------------------------------------------------------------- 7. neighbor probe

    private static final int[] EXTRA_PORTS = {1883, 2000, 2222, 3000, 3306, 3389, 4000, 4444, 4747, 5000, 5001, 5060, 5353,
            5555, 5556, 5900, 6000, 6666, 7000, 7001, 7100, 7547, 7701, 7702, 7800, 8000, 8001, 8008, 8080, 8081, 8082, 8083,
            8085, 8088, 8090, 8099, 8181, 8443, 8554, 8765, 8888, 9000, 9001, 9090, 9100, 9999, 10000, 10001, 12345, 15000,
            20000, 30000, 33452, 37215, 49152, 49153, 50000, 52869, 55555, 60001, 60002};

    /** Neighbors that are not on Wi-Fi (the internal USB/RNDIS link to the other module), taken from the ARP table. */
    static List<String> usbNeighbors() {
        List<String> out = new ArrayList<>();
        String arp = Extra.readFile("/proc/net/arp", 8000);
        if (arp == null) return out;
        String[] lines = arp.split("\n");
        for (int i = 1; i < lines.length; i++) {
            String[] f = lines[i].trim().split("\\s+");
            if (f.length < 6) continue;
            if (f[5].startsWith("wlan") || f[5].equals("lo") || f[2].equals("0x0")) continue;
            out.add(f[0] + " (" + f[5] + ")");
        }
        return out;
    }

    static boolean arpReadable() {
        String arp = Extra.readFile("/proc/net/arp", 8000);
        return arp != null && arp.trim().length() > 0;
    }

    /** Own IPv4 addresses on non-Wi-Fi interfaces, as "name ip". */
    static List<String> ownWiredAddresses() {
        List<String> out = new ArrayList<>();
        try {
            for (java.net.NetworkInterface ni : Collections.list(java.net.NetworkInterface.getNetworkInterfaces())) {
                String n = ni.getName();
                if (n.startsWith("wlan") || n.equals("lo") || n.startsWith("rmnet") || n.startsWith("dummy")) continue;
                for (java.net.InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof java.net.Inet4Address) out.add(n + " " + a.getHostAddress());
                }
            }
        } catch (Throwable ignore) {
        }
        return out;
    }

    static void neighbors(StringBuilder s) {
        boolean arp = arpReadable();
        List<String> nb = usbNeighbors();
        List<String> own = ownWiredAddresses();
        s.append("Свои адреса вне Wi-Fi: ").append(own).append("\n");
        if (arp) s.append("Соседи вне Wi-Fi по таблице ARP: ").append(nb).append("\n");
        else s.append("Таблица ARP недоступна этому устройству, соседи не определены.\n");
        // fallback: known internal head-unit link 192.168.3.x (neighbour .101 seen in the v0.5 report)
        if (nb.isEmpty()) {
            for (String o : own) {
                if (o.contains(" 192.168.3.") && !o.endsWith(".101")) {
                    nb.add("192.168.3.101 (известный адрес, проверка без ARP)");
                    break;
                }
            }
        }
        s.append("Только проверка: соединение с портом устанавливается и сразу закрывается. Данные не отправляются и не читаются.\n");
        if (nb.isEmpty()) {
            s.append(arp ? "В таблице ARP соседей нет.\n" : "Проверять нечего: адреса соседей неизвестны.\n");
            return;
        }
        List<Integer> ports = new ArrayList<>();
        for (int p = 1; p <= 1100; p++) ports.add(p);
        for (int p : EXTRA_PORTS) if (!ports.contains(p)) ports.add(p);
        for (String entry : nb) {
            final String ip = entry.substring(0, entry.indexOf(' '));
            s.append("\n▶ ").append(entry).append(", проверяю портов: ").append(ports.size()).append("\n");
            s.append("ping: ").append(trunc(run("ping -c 2 -W 1 " + ip), 300)).append("\n");
            final List<Integer> open = Collections.synchronizedList(new ArrayList<Integer>());
            final int[] refused = {0};
            ExecutorService ex = Executors.newFixedThreadPool(48);
            List<Future<?>> fs = new ArrayList<>();
            for (final int port : ports) {
                fs.add(ex.submit(new Runnable() {
                    @Override
                    public void run() {
                        Socket so = new Socket();
                        try {
                            so.connect(new InetSocketAddress(ip, port), 350);
                            open.add(port);
                        } catch (java.net.ConnectException ce) {
                            synchronized (refused) {
                                refused[0]++;
                            }
                        } catch (Throwable ignore) {
                        } finally {
                            try {
                                so.close();
                            } catch (Throwable ignore) {
                            }
                        }
                    }
                }));
            }
            for (Future<?> f : fs) {
                try {
                    f.get(60, TimeUnit.SECONDS);
                } catch (Throwable ignore) {
                }
            }
            ex.shutdownNow();
            List<Integer> o = new ArrayList<>(open);
            Collections.sort(o);
            s.append("Открытые порты: ").append(o.isEmpty() ? "нет" : o.toString()).append("\n");
            s.append("Отказов в соединении (узел отвечает, порт закрыт): ").append(refused[0]).append("\n");
            s.append(refused[0] > 0 || !o.isEmpty() ? "Вывод: устройство живое и отвечает по TCP.\n"
                    : "Вывод: ни отказов, ни открытых портов: узел не отвечает по TCP (или фильтрует всё).\n");
        }
    }

    /** Read-only HTTP GET on a few common paths and an RTSP OPTIONS/DESCRIBE on :554. Nothing is sent beyond
     * a standard request; responses are truncated for display. */
    static void httpRtspProbe(StringBuilder s, String ip) {
        s.append("Только чтение: обычный GET-запрос и стандартный RTSP OPTIONS/DESCRIBE, ничего не отправляется сверх этого.\n");
        for (String path : new String[]{"/", "/files", "/video", "/stream", "/api", "/status"}) {
            s.append("\n▶ http://").append(ip).append(path).append("\n");
            try {
                java.net.HttpURLConnection c = (java.net.HttpURLConnection)
                        new java.net.URL("http://" + ip + path).openConnection();
                c.setConnectTimeout(1500);
                c.setReadTimeout(1500);
                c.setInstanceFollowRedirects(false);
                int code = c.getResponseCode();
                s.append("код ответа: ").append(code).append("\n");
                for (Map.Entry<String, List<String>> h : c.getHeaderFields().entrySet()) {
                    if (h.getKey() == null) continue;
                    s.append("  ").append(h.getKey()).append(": ").append(h.getValue()).append("\n");
                }
                java.io.InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
                if (in != null) {
                    byte[] buf = new byte[2000];
                    int n = in.read(buf);
                    in.close();
                    if (n > 0) s.append("тело (до 2000 байт): ")
                            .append(new String(buf, 0, n, java.nio.charset.StandardCharsets.UTF_8)
                                    .replace("\r", "").replace("\n", " | ")).append("\n");
                }
                c.disconnect();
            } catch (Throwable t) {
                s.append("не удалось: ").append(t.getClass().getSimpleName()).append(": ").append(t.getMessage()).append("\n");
            }
        }
        s.append("\n▶ rtsp://").append(ip).append(":554/\n");
        for (String method : new String[]{"OPTIONS", "DESCRIBE"}) {
            Socket so = null;
            try {
                so = new Socket();
                so.connect(new InetSocketAddress(ip, 554), 1500);
                so.setSoTimeout(1500);
                String req = method + " rtsp://" + ip + ":554/ RTSP/1.0\r\nCSeq: 1\r\n"
                        + (method.equals("DESCRIBE") ? "Accept: application/sdp\r\n" : "") + "\r\n";
                so.getOutputStream().write(req.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                so.getOutputStream().flush();
                byte[] buf = new byte[2000];
                int n = so.getInputStream().read(buf);
                s.append(method).append(": ").append(n > 0
                        ? new String(buf, 0, n, java.nio.charset.StandardCharsets.UTF_8).replace("\r", "").replace("\n", " | ")
                        : "нет ответа").append("\n");
            } catch (Throwable t) {
                s.append(method).append(": не удалось: ").append(t.getClass().getSimpleName()).append(": ").append(t.getMessage()).append("\n");
            } finally {
                if (so != null) try {
                    so.close();
                } catch (Throwable ignore) {
                }
            }
        }
    }

    // ---------------------------------------------------------------- 8. OEM file manager

    static List<String> exportedActivities(PackageManager pm, String pkg) {
        List<String> out = new ArrayList<>();
        try {
            PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES);
            if (pi.activities != null) {
                for (ActivityInfo ai : pi.activities) if (ai.exported) out.add(ai.name);
            }
        } catch (Throwable ignore) {
        }
        return out;
    }

    static String openComponent(Activity a, String pkg, String cls) {
        try {
            Intent i = new Intent();
            i.setComponent(new ComponentName(pkg, cls));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            a.startActivity(i);
            return "startActivity прошёл без ошибки (окно должно открыться)";
        } catch (Throwable t) {
            return "не открылось: " + t.getClass().getSimpleName() + ": " + trunc(t.getMessage(), 240);
        }
    }

    // ---------------------------------------------------------------- 9. SAF

    static void safTree(ContentResolver cr, Uri tree, StringBuilder s) {
        try {
            String rootId = DocumentsContract.getTreeDocumentId(tree);
            s.append("Выбрана папка: ").append(tree).append("\n");
            safDir(cr, tree, rootId, 0, 3, s, new int[]{800});
        } catch (Throwable t) {
            s.append("SAF: ошибка ").append(t).append("\n");
        }
    }

    private static void safDir(ContentResolver cr, Uri tree, String docId, int level, int maxLevel, StringBuilder s, int[] budget) {
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId);
        Cursor c = null;
        try {
            c = cr.query(children, new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED}, null, null, null);
            if (c == null) {
                s.append(indent(level)).append("(пусто или нет доступа)\n");
                return;
            }
            while (c.moveToNext() && budget[0] > 0) {
                budget[0]--;
                String id = c.getString(0);
                String name = c.getString(1);
                String mime = c.getString(2);
                boolean dir = DocumentsContract.Document.MIME_TYPE_DIR.equals(mime);
                s.append(indent(level)).append(name).append(dir ? "/" : "  " + fmtSize(c.getLong(3)) + "  " + fmtDate(c.getLong(4))).append("\n");
                if (dir && level + 1 < maxLevel) safDir(cr, tree, id, level + 1, maxLevel, s, budget);
            }
        } catch (Throwable t) {
            s.append(indent(level)).append("ошибка: ").append(t.getClass().getSimpleName()).append("\n");
        } finally {
            if (c != null) c.close();
        }
    }

    private static String indent(int n) {
        StringBuilder b = new StringBuilder("    ");
        for (int i = 0; i < n; i++) b.append("  ");
        return b.toString();
    }

    // ---------------------------------------------------------------- 10. watcher (changes of mounts while you use the DVR app)

    static final StringBuilder wlog = new StringBuilder();
    private static volatile Thread watcher;
    private static volatile boolean watchStop;

    private static Set<String> watchState() {
        Set<String> st = new TreeSet<>();
        for (String f : new String[]{"/proc/mounts", "/proc/partitions"}) {
            String t = Extra.readFile(f, 40000);
            if (t != null) for (String l : t.split("\n")) st.add(f + " | " + l.trim());
        }
        for (String p : new String[]{"/storage", "/mnt", "/mnt/media_rw", "/sys/block", "/dev/block/vold", "/mnt/runtime/default"}) {
            String[] n = list(p);
            if (n != null) for (String x : n) st.add(p + "/" + x);
        }
        String[] usb = list("/sys/bus/usb/devices");
        if (usb != null) for (String d : usb) st.add("usb | " + d + " " + Extra.readFile("/sys/bus/usb/devices/" + d + "/idVendor", 10)
                + ":" + Extra.readFile("/sys/bus/usb/devices/" + d + "/idProduct", 10));
        String[] mmc = list("/sys/bus/mmc/devices");
        if (mmc != null) for (String d : mmc) st.add("mmc | " + d);
        return st;
    }

    static boolean watching() {
        return watcher != null && watcher.isAlive();
    }

    static void startWatch(final int minutes) {
        if (watching()) return;
        watchStop = false;
        watcher = new Thread(new Runnable() {
            @Override
            public void run() {
                SimpleDateFormat tf = new SimpleDateFormat("HH:mm:ss", Locale.US);
                Set<String> prev = watchState();
                synchronized (wlog) {
                    wlog.append(tf.format(new Date())).append(" начало наблюдения на ").append(minutes)
                            .append(" мин, строк состояния ").append(prev.size()).append("\n");
                }
                long end = System.currentTimeMillis() + minutes * 60000L;
                while (!watchStop && System.currentTimeMillis() < end) {
                    try {
                        Thread.sleep(2000);
                    } catch (InterruptedException e) {
                        break;
                    }
                    Set<String> cur = watchState();
                    if (!cur.equals(prev)) {
                        synchronized (wlog) {
                            String now = tf.format(new Date());
                            for (String x : cur) if (!prev.contains(x)) wlog.append(now).append("  + ").append(x).append("\n");
                            for (String x : prev) if (!cur.contains(x)) wlog.append(now).append("  − ").append(x).append("\n");
                        }
                        prev = cur;
                    }
                }
                synchronized (wlog) {
                    wlog.append(tf.format(new Date())).append(" наблюдение закончено\n");
                }
            }
        }, "inspector-watch");
        watcher.setDaemon(true);
        watcher.start();
    }

    static void stopWatch() {
        watchStop = true;
    }

    static String watchLog() {
        synchronized (wlog) {
            return wlog.length() == 0 ? "(наблюдатель не запускался)\n" : wlog.toString();
        }
    }
}
