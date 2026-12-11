package net.uniz.inspector;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PermissionInfo;
import android.content.pm.ProviderInfo;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Deep look at external storage, recorder-like apps and local network sockets.
 * Added to find out whether the dash-cam microSD is visible to Android at all and, if not,
 * which app or network service serves its files. All of it works without root.
 */
final class Recorder {
    private Recorder() {
    }

    static void all(final StringBuilder sb, final Activity a) {
        Report.sec(sb, "ВНЕШНЯЯ ПАМЯТЬ И КАРТЫ: что видит Android (/storage, /mnt, тома, df, mount)", s -> volumes(a, s));
        Report.sec(sb, "ПРИЛОЖЕНИЯ ЗАПИСИ, КАМЕР И ФАЙЛОВ: права, провайдеры, службы, экспортируемые окна", s -> apps(a, s));
        Report.sec(sb, "РУТ И ОТЛАДКА: есть ли su, режим сборки, ADB, как смонтирован /system (без получения рута)", s -> root(a, s));
        Report.sec(sb, "ПРЯМАЯ ПРОВЕРКА su: попытка выполнить команду от рута (если su есть)", s -> suDirect(s));
        Report.sec(sb, "СЕТЬ ГЛУБОКО: слушающие порты, ARP, маршруты (где может жить сервер регистратора)", s -> net(s));
    }

    // ---------------------------------------------------------------- storage

    private static String run(String cmd) {
        try {
            final Process p = new ProcessBuilder("sh", "-c", cmd + " 2>&1").redirectErrorStream(true).start();
            final StringBuilder out = new StringBuilder();
            Thread t = new Thread(() -> {
                try {
                    BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
                    String line;
                    while ((line = r.readLine()) != null && out.length() < 20000) out.append(line).append('\n');
                } catch (Throwable ignore) {
                }
            });
            t.start();
            t.join(6000);
            try {
                p.destroy();
            } catch (Throwable ignore) {
            }
            return out.toString().trim();
        } catch (Throwable t) {
            return "(не выполнилось: " + t + ")";
        }
    }

    private static void dirInfo(StringBuilder s, String path) {
        File d = new File(path);
        s.append(path).append(": ");
        if (!d.exists()) {
            s.append("нет\n");
            return;
        }
        s.append(d.isDirectory() ? "каталог" : "файл").append(", читаемый ").append(d.canRead())
                .append(", записываемый ").append(d.canWrite());
        String[] kids = d.list();
        if (kids == null) {
            s.append(", содержимое недоступно\n");
            return;
        }
        java.util.Arrays.sort(kids);
        s.append(", элементов ").append(kids.length).append("\n");
        int n = 0;
        for (String k : kids) {
            if (n++ >= 40) {
                s.append("    ...\n");
                break;
            }
            File c = new File(d, k);
            String[] sub = c.list();
            s.append("    ").append(k).append(c.isDirectory() ? "/" : "").append("  читаемый ").append(c.canRead())
                    .append(", записываемый ").append(c.canWrite())
                    .append(sub == null ? ", внутрь не заглянуть" : ", внутри " + sub.length).append("\n");
        }
    }

    private static void volumes(Activity a, StringBuilder s) {
        s.append("Environment.getExternalStorageState: ").append(Environment.getExternalStorageState()).append("\n");
        s.append("Основное хранилище: ").append(Environment.getExternalStorageDirectory().getAbsolutePath()).append("\n");
        if (Build.VERSION.SDK_INT >= 24) {
            StorageManager sm = (StorageManager) a.getSystemService(Context.STORAGE_SERVICE);
            List<StorageVolume> vols = sm.getStorageVolumes();
            s.append("Томов по версии StorageManager: ").append(vols.size()).append("\n");
            for (StorageVolume v : vols) {
                String path = "?";
                try {
                    Method m = StorageVolume.class.getMethod("getPath");
                    Object o = m.invoke(v);
                    if (o != null) path = o.toString();
                } catch (Throwable t) {
                    path = "(getPath недоступен: " + t.getClass().getSimpleName() + ")";
                }
                s.append("  том «").append(v.getDescription(a)).append("»: путь ").append(path)
                        .append(", uuid ").append(v.getUuid()).append(", состояние ").append(v.getState())
                        .append(", съёмный ").append(v.isRemovable()).append(", основной ").append(v.isPrimary())
                        .append(", эмулируемый ").append(v.isEmulated()).append("\n");
            }
        }
        File[] ext = a.getExternalFilesDirs(null);
        s.append("getExternalFilesDirs: ");
        if (ext == null) {
            s.append("null\n");
        } else {
            s.append(ext.length).append(" шт.\n");
            for (File f : ext) s.append("  ").append(f == null ? "null (том недоступен)" : f.getAbsolutePath()).append("\n");
        }
        s.append("\nКаталоги монтирования (читаемость и содержимое):\n");
        String[] dirs = {"/storage", "/mnt", "/mnt/media_rw", "/mnt/runtime", "/mnt/usb", "/mnt/sdcard", "/mnt/extsd",
                "/mnt/ext_sdcard", "/mnt/external_sd", "/mnt/m_external_sd", "/mnt/udisk", "/mnt/sdcard2", "/mnt/dvr",
                "/storage/emulated", "/storage/self", "/data/media", "/sdcard", "/dvr", "/DVR", "/cardvr"};
        for (String d : dirs) dirInfo(s, d);
        s.append("\n--- df ---\n").append(run("df")).append("\n");
        s.append("\n--- mount (только внешние ФС: vfat, exfat, ntfs, fuse, sdcardfs, ext4 вне system) ---\n")
                .append(run("mount | grep -i -E 'vfat|exfat|ntfs|fuse|sdcardfs|media_rw|storage|mnt'")).append("\n");
        s.append("\n--- ls -l /dev/block (имена блочных устройств) ---\n").append(run("ls -l /dev/block | head -80")).append("\n");
        s.append("\n--- /dev/block/vold ---\n").append(run("ls -l /dev/block/vold")).append("\n");
        s.append("\n--- Что системе известно про mmc/sd/usb диски в /sys/block ---\n");
        String[] blocks = new File("/sys/block").list();
        if (blocks != null) {
            java.util.Arrays.sort(blocks);
            for (String b : blocks) {
                String l = b.toLowerCase(Locale.ROOT);
                if (!(l.startsWith("mmcblk") || l.startsWith("sd") || l.startsWith("nvme") || l.startsWith("ubi") || l.startsWith("mtdblock"))) continue;
                s.append("  ").append(b).append(": размер(секторов) ").append(Extra.readFile("/sys/block/" + b + "/size", 40))
                        .append(", removable ").append(Extra.readFile("/sys/block/" + b + "/removable", 10))
                        .append(", модель ").append(Extra.readFile("/sys/block/" + b + "/device/name", 60))
                        .append(Extra.readFile("/sys/block/" + b + "/device/model", 60)).append("\n");
            }
        } else {
            s.append("  /sys/block недоступен\n");
        }
    }

    // ---------------------------------------------------------------- apps

    private static final String[] KEYS = {"dvr", "record", "dashcam", "dash_cam", "cardvr", "tachograph", "camera", "video",
            "album", "gallery", "usb", "storage", "filemanager", "file_manager", "explorer", "documents", "media",
            "行车", "记录", "录像", "相册", "视频", "文件"};

    private static boolean match(String text) {
        String l = text.toLowerCase(Locale.ROOT);
        for (String k : KEYS) if (l.contains(k)) return true;
        return false;
    }

    private static String shortPerm(String p) {
        return p.replace("android.permission.", "").replace("android.", "");
    }

    private static void apps(Activity a, StringBuilder s) {
        PackageManager pm = a.getPackageManager();
        List<PackageInfo> all = pm.getInstalledPackages(0);
        List<String> names = new ArrayList<>();
        for (PackageInfo pi : all) {
            String label = "";
            try {
                label = String.valueOf(pm.getApplicationLabel(pi.applicationInfo));
            } catch (Throwable ignore) {
            }
            if (match(pi.packageName + " " + label)) names.add(pi.packageName);
        }
        Collections.sort(names);
        s.append("Подходящих по имени пакетов: ").append(names.size()).append(" из ").append(all.size()).append("\n");
        int flags = PackageManager.GET_PERMISSIONS | PackageManager.GET_PROVIDERS | PackageManager.GET_SERVICES
                | PackageManager.GET_ACTIVITIES | PackageManager.GET_RECEIVERS;
        for (String pkg : names) {
            s.append("\n▶ ").append(pkg).append("\n");
            try {
                PackageInfo pi = pm.getPackageInfo(pkg, flags);
                ApplicationInfo ai = pi.applicationInfo;
                s.append("  название: ").append(pm.getApplicationLabel(ai)).append(", версия ").append(pi.versionName)
                        .append(" (").append(pi.versionCode).append("), uid ").append(ai.uid)
                        .append(", targetSdk ").append(ai.targetSdkVersion).append("\n");
                s.append("  системное ").append((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0)
                        .append(", обновлённое ").append((ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0)
                        .append(", sharedUserId ").append(pi.sharedUserId)
                        .append(", включено ").append(ai.enabled).append("\n");
                s.append("  apk: ").append(ai.sourceDir).append("\n");
                s.append("  данные: ").append(ai.dataDir).append("\n");
                if (pi.requestedPermissions != null) {
                    StringBuilder b = new StringBuilder();
                    for (String p : pi.requestedPermissions) {
                        String l = p.toLowerCase(Locale.ROOT);
                        if (l.contains("storage") || l.contains("usb") || l.contains("camera") || l.contains("media")
                                || l.contains("mount") || l.contains("sdcard") || l.contains("external") || l.contains("manage")
                                || l.contains("dvr") || l.contains("record") || l.contains("internet") || l.contains("wifi")) {
                            if (b.length() > 0) b.append(", ");
                            b.append(shortPerm(p));
                        }
                    }
                    s.append("  запрашивает (по теме): ").append(b.length() == 0 ? "—" : b).append("  [всего ")
                            .append(pi.requestedPermissions.length).append("]\n");
                }
                if (pi.permissions != null && pi.permissions.length > 0) {
                    s.append("  объявляет свои права:");
                    for (PermissionInfo p : pi.permissions) s.append(" ").append(p.name);
                    s.append("\n");
                }
                if (pi.providers != null) {
                    for (ProviderInfo p : pi.providers) {
                        s.append("  провайдер ").append(p.authority).append(" (").append(shortName(p.name)).append("): экспорт ")
                                .append(p.exported).append(", чтение ").append(p.readPermission).append(", запись ")
                                .append(p.writePermission).append(", grantUri ").append(p.grantUriPermissions).append("\n");
                    }
                }
                if (pi.services != null) {
                    for (ServiceInfo sv : pi.services) {
                        if (!sv.exported) continue;
                        s.append("  служба (экспорт) ").append(shortName(sv.name)).append(", право ").append(sv.permission).append("\n");
                    }
                }
                if (pi.activities != null) {
                    int n = 0;
                    for (ActivityInfo ac : pi.activities) {
                        if (!ac.exported) continue;
                        if (n++ >= 25) {
                            s.append("  ... окон с экспортом больше\n");
                            break;
                        }
                        s.append("  окно (экспорт) ").append(shortName(ac.name)).append(", право ").append(ac.permission).append("\n");
                    }
                }
                if (pi.receivers != null) {
                    int n = 0;
                    for (ActivityInfo r : pi.receivers) {
                        if (!r.exported) continue;
                        if (n++ >= 15) break;
                        s.append("  приёмник (экспорт) ").append(shortName(r.name)).append("\n");
                    }
                }
            } catch (Throwable t) {
                s.append("  ошибка: ").append(t).append("\n");
            }
        }
    }

    private static String shortName(String n) {
        if (n == null) return "?";
        int i = n.lastIndexOf('.');
        return i >= 0 && n.length() - i < 40 ? n.substring(i + 1) : n;
    }


    // ---------------------------------------------------------------- root probe

    private static void root(Activity a, StringBuilder s) {
        s.append("Здесь рут не запрашивается и ничего не меняется: только проверка, что лежит в системе.\n\n");
        String[] sus = {"/system/bin/su", "/system/xbin/su", "/sbin/su", "/system/sbin/su", "/vendor/bin/su", "/su/bin/su",
                "/system/su", "/system/bin/.ext/.su", "/system/usr/we-need-root/su", "/data/local/su", "/data/local/bin/su",
                "/data/local/xbin/su", "/system/app/Superuser.apk", "/system/app/SuperSU", "/sbin/.magisk", "/data/adb/magisk",
                "/data/adb/modules", "/cache/su", "/dev/com.koushikdutta.superuser.daemon", "/system/bin/busybox", "/system/xbin/busybox"};
        s.append("Файлы, по которым узнают рут:\n");
        for (String p : sus) {
            File f = new File(p);
            s.append("  ").append(p).append(": ").append(f.exists() ? "ЕСТЬ" : "нет").append(f.exists() ? (", читаемый " + f.canRead() + ", исполняемый " + f.canExecute()) : "").append("\n");
        }
        s.append("\nwhich su: ").append(run("which su")).append("\n");
        s.append("su -v (версия, прав не просит): ").append(run("su -v")).append("\n");
        s.append("id (кем работает приложение): ").append(run("id")).append("\n");
        s.append("\nСвойства сборки и отладки:\n");
        String[] props = {"ro.build.type", "ro.build.tags", "ro.debuggable", "ro.secure", "ro.adb.secure", "ro.allow.mock.location",
                "persist.sys.usb.config", "sys.usb.config", "sys.usb.state", "service.adb.tcp.port", "persist.adb.tcp.port",
                "init.svc.adbd", "ro.boot.verifiedbootstate", "ro.boot.flash.locked", "ro.boot.veritymode", "ro.boot.selinux",
                "ro.build.selinux", "persist.sys.root_access", "ro.kernel.qemu"};
        for (String p : props) s.append("  ").append(p).append(" = ").append(run("getprop " + p)).append("\n");
        s.append("\nНастройки: adb_enabled = ").append(android.provider.Settings.Global.getInt(a.getContentResolver(), "adb_enabled", -1))
                .append(", development_settings_enabled = ").append(android.provider.Settings.Global.getInt(a.getContentResolver(), "development_settings_enabled", -1))
                .append(", install_non_market_apps = ").append(android.provider.Settings.Secure.getInt(a.getContentResolver(), "install_non_market_apps", -1)).append("\n");
        s.append("\nКак смонтированы системные разделы (ro/rw):\n");
        s.append(run("grep -E ' /(system|vendor|oem|product|data|cache|mnt/vendor|persist) ' /proc/mounts | cut -c1-200")).append("\n");
        String[] pk = {"com.topjohnwu.magisk", "eu.chainfire.supersu", "com.koushikdutta.superuser", "com.noshufou.android.su",
                "com.kingroot.kinguser", "com.kingo.root", "me.weishu.kernelsu", "com.thirdparty.superuser", "com.yellowes.su"};
        s.append("\nПриложения управления рутом:\n");
        PackageManager pm = a.getPackageManager();
        boolean any = false;
        for (String p : pk) {
            try {
                pm.getPackageInfo(p, 0);
                s.append("  УСТАНОВЛЕНО ").append(p).append("\n");
                any = true;
            } catch (Throwable ignore) {
            }
        }
        if (!any) s.append("  ни одного известного\n");
    }


    private static void suDirect(StringBuilder s) {
        s.append("Пробуем реально запустить su. Если на экране появится запрос прав, его можно подтвердить или отклонить: отчёт покажет результат.\n\n");
        String[] tries = {"su -c id", "su 0 id", "su root id", "/system/xbin/su -c id", "/system/bin/su -c id", "/sbin/su -c id"};
        boolean ok = false;
        for (String c : tries) {
            String r = run(c);
            s.append("  $ ").append(c).append("\n      ").append(r.isEmpty() ? "(пусто)" : r.replace("\n", "\n      ")).append("\n");
            if (r.contains("uid=0")) {
                ok = true;
                s.append("\nРУТ РАБОТАЕТ командой: ").append(c).append("\n");
                String base = c.substring(0, c.length() - 2) + (c.contains(" -c ") ? "" : "sh -c ");
                s.append("\n--- под рутом: ls -l /mnt/media_rw /storage ---\n").append(run(base + "'ls -l /mnt/media_rw /storage'")).append("\n");
                s.append("\n--- под рутом: /proc/mounts (внешние ФС) ---\n").append(run(base + "'grep -i -E \"vfat|exfat|ntfs|fuse|media_rw\" /proc/mounts'")).append("\n");
                s.append("\n--- под рутом: /dev/block ---\n").append(run(base + "'ls -l /dev/block | head -60'")).append("\n");
                break;
            }
        }
        if (!ok) s.append("\nИтог: рут получить не удалось (su нет, отказал или запрос не подтверждён).\n");
    }

    // ---------------------------------------------------------------- network

    private static String hexIp4(String h) {
        if (h.length() != 8) return h;
        try {
            return Integer.parseInt(h.substring(6, 8), 16) + "." + Integer.parseInt(h.substring(4, 6), 16) + "."
                    + Integer.parseInt(h.substring(2, 4), 16) + "." + Integer.parseInt(h.substring(0, 2), 16);
        } catch (Throwable t) {
            return h;
        }
    }

    private static void sockets(StringBuilder s, String file, boolean tcp) {
        String t = Extra.readFile(file, 400000);
        s.append("\n--- ").append(file).append(tcp ? " (слушающие и число соединений) ---\n" : " (занятые порты) ---\n");
        if (t == null) {
            s.append("(недоступно)\n");
            return;
        }
        String[] lines = t.split("\n");
        int established = 0;
        List<String> out = new ArrayList<>();
        for (int i = 1; i < lines.length; i++) {
            String[] f = lines[i].trim().split("\\s+");
            if (f.length < 4) continue;
            String local = f[1];
            int c = local.lastIndexOf(':');
            if (c < 0) continue;
            String addr = local.substring(0, c);
            int port;
            try {
                port = Integer.parseInt(local.substring(c + 1), 16);
            } catch (Throwable e) {
                continue;
            }
            String st = f[3];
            if (tcp && "01".equals(st)) established++;
            if (tcp && !"0A".equals(st)) continue;
            String ip = addr.length() == 8 ? hexIp4(addr) : (addr.matches("0+") ? "::" : "ipv6:" + addr.substring(addr.length() - 8));
            out.add(ip + ":" + port + (f.length > 7 ? "  uid " + f[7] : ""));
        }
        if (out.isEmpty()) s.append("пусто\n");
        for (String o : out) s.append("  ").append(o).append("\n");
        if (tcp) s.append("  установленных соединений: ").append(established).append("\n");
    }

    private static void net(StringBuilder s) {
        sockets(s, "/proc/net/tcp", true);
        sockets(s, "/proc/net/tcp6", true);
        sockets(s, "/proc/net/udp", false);
        sockets(s, "/proc/net/udp6", false);
        s.append("\n--- /proc/net/arp (без MAC) ---\n");
        String arp = Extra.readFile("/proc/net/arp", 8000);
        if (arp == null) {
            s.append("(недоступно)\n");
        } else {
            for (String l : arp.split("\n")) {
                String[] f = l.trim().split("\\s+");
                if (f.length >= 6) s.append("  ").append(f[0]).append("  флаги ").append(f[2]).append("  интерфейс ").append(f[5]).append("\n");
            }
        }
        s.append("\n--- /proc/net/route ---\n");
        String rt = Extra.readFile("/proc/net/route", 8000);
        if (rt == null) {
            s.append("(недоступно)\n");
        } else {
            String[] lines = rt.split("\n");
            for (int i = 1; i < lines.length; i++) {
                String[] f = lines[i].trim().split("\\s+");
                if (f.length >= 8) {
                    s.append("  ").append(f[0]).append("  сеть ").append(hexIp4(f[1])).append("  шлюз ").append(hexIp4(f[2]))
                            .append("  маска ").append(hexIp4(f[7])).append("\n");
                }
            }
        }
        s.append("\n--- ip addr (все интерфейсы, включая внутренние) ---\n").append(run("ip -o addr 2>&1 | sed 's/link\\/ether [0-9a-f:]*//'")).append("\n");
    }
}
