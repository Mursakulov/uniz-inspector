package net.uniz.inspector;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.ComponentInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PermissionInfo;
import android.content.pm.ProviderInfo;
import android.content.pm.ServiceInfo;
import android.database.Cursor;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Display;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;

/** Facts about the second display (instrument cluster candidate) and the cluster app com.chinatsp.dashboard. */
final class Cluster {
    static final String DASH = "com.chinatsp.dashboard";

    private Cluster() {
    }

    static String flags(int f) {
        StringBuilder s = new StringBuilder("0x" + Integer.toHexString(f) + " (");
        if ((f & 1) != 0) s.append("защищённые буферы ");
        if ((f & 2) != 0) s.append("защищённый ");
        if ((f & 4) != 0) s.append("ЧАСТНЫЙ ");
        if ((f & 8) != 0) s.append("презентационный ");
        if ((f & 16) != 0) s.append("круглый ");
        return s.toString().trim() + ")";
    }

    /** Display to use for tests: the first one that is not the default (id 0). Returns null when there is only one display. */
    static Display second(Context c) {
        DisplayManager dm = (DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE);
        Display best = null;
        for (Display d : dm.getDisplays()) {
            if (d.getDisplayId() == Display.DEFAULT_DISPLAY) continue;
            if (best == null || (d.getFlags() & 8) != 0) best = d;
        }
        return best;
    }

    private static Object hidden(Object o, String method) {
        try {
            return o.getClass().getMethod(method).invoke(o);
        } catch (Throwable t) {
            return "(" + t.getClass().getSimpleName() + ")";
        }
    }

    static void displaysDeep(Context c, StringBuilder s) {
        DisplayManager dm = (DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE);
        Display[] ds = dm.getDisplays();
        s.append("Дисплеев: ").append(ds.length).append("\n");
        for (Display d : ds) {
            DisplayMetrics m = new DisplayMetrics();
            d.getRealMetrics(m);
            s.append("\n#").append(d.getDisplayId()).append(" «").append(d.getName()).append("»\n");
            s.append("  размер ").append(m.widthPixels).append("x").append(m.heightPixels).append(" px, плотность ")
                    .append(m.densityDpi).append(" dpi (density ").append(m.density).append("), xdpi ").append(m.xdpi)
                    .append(", ydpi ").append(m.ydpi).append("\n");
            if (m.xdpi > 0) {
                s.append("  физически (по dpi): ").append(String.format(Locale.US, "%.0f x %.0f мм", m.widthPixels / m.xdpi * 25.4,
                        m.heightPixels / m.ydpi * 25.4)).append("; 1 px = ").append(String.format(Locale.US, "%.3f мм", 25.4 / m.xdpi)).append("\n");
            }
            s.append("  частота ").append(d.getRefreshRate()).append(" Гц, поворот ").append(d.getRotation() * 90)
                    .append("°, состояние ").append(d.getState()).append(" (1 выкл, 2 вкл, 3 doze), флаги ").append(flags(d.getFlags())).append("\n");
            s.append("  скрытое: тип ").append(hidden(d, "getType")).append(" (1 встроенный, 2 HDMI, 3 Wi-Fi, 4 оверлей, 5 виртуальный), ")
                    .append("владелец-uid ").append(hidden(d, "getOwnerUid")).append(", владелец-пакет ").append(hidden(d, "getOwnerPackageName"))
                    .append(", адрес ").append(hidden(d, "getAddress")).append("\n");
            if (Build.VERSION.SDK_INT >= 23) {
                Display.Mode cur = d.getMode();
                s.append("  текущий режим #").append(cur.getModeId()).append(" ").append(cur.getPhysicalWidth()).append("x")
                        .append(cur.getPhysicalHeight()).append("@").append(cur.getRefreshRate()).append("; все режимы:");
                for (Display.Mode md : d.getSupportedModes()) {
                    s.append(" #").append(md.getModeId()).append(" ").append(md.getPhysicalWidth()).append("x")
                            .append(md.getPhysicalHeight()).append("@").append(md.getRefreshRate());
                }
                s.append("\n");
            }
            s.append("  частоты: ").append(Arrays.toString(d.getSupportedRefreshRates())).append(", presentation deadline ")
                    .append(d.getPresentationDeadlineNanos()).append(" нс\n");
            if (Build.VERSION.SDK_INT >= 24) {
                Display.HdrCapabilities h = d.getHdrCapabilities();
                s.append("  HDR: ").append(h == null ? "нет данных" : Arrays.toString(h.getSupportedHdrTypes())).append("\n");
            }
        }
        Display[] pres = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION);
        s.append("\nПрезентационных дисплеев (куда приложение может вывести своё окно): ").append(pres.length).append("\n");
        s.append("Фича activities_on_secondary_displays: ")
                .append(c.getPackageManager().hasSystemFeature("android.software.activities_on_secondary_displays")).append("\n");
        s.append("Фича freeform_window_management: ").append(c.getPackageManager().hasSystemFeature("android.software.freeform_window_management")).append("\n");

        s.append("\n--- DRM / framebuffer (sysfs) ---\n");
        String[] drm = new File("/sys/class/drm").list();
        if (drm == null) {
            s.append("/sys/class/drm: недоступно\n");
        } else {
            Arrays.sort(drm);
            for (String n : drm) {
                String p = "/sys/class/drm/" + n + "/";
                String st = Extra.readFile(p + "status", 20);
                String modes = Extra.readFile(p + "modes", 300);
                String en = Extra.readFile(p + "enabled", 20);
                s.append("  ").append(n).append(st != null ? ": status=" + st : "").append(en != null ? ", enabled=" + en : "")
                        .append(modes != null ? ", modes=" + modes.replace('\n', ' ') : "").append("\n");
            }
        }
        String[] fb = new File("/sys/class/graphics").list();
        if (fb != null) {
            Arrays.sort(fb);
            for (String n : fb) {
                String p = "/sys/class/graphics/" + n + "/";
                s.append("  ").append(n).append(": имя=").append(Extra.readFile(p + "name", 60))
                        .append(", размер=").append(Extra.readFile(p + "virtual_size", 40))
                        .append(", bpp=").append(Extra.readFile(p + "bits_per_pixel", 10)).append("\n");
            }
        }

        s.append("\n--- настройки с признаками приборки/второго экрана ---\n");
        settingsLike(c, s, "meter|dash|cluster|panel|instrument|vice|second|hdmi|cast|mirror|projection|screen_|aux_");

        s.append("\n--- попытка dumpsys (без прав обычно отказ; показываю как есть) ---\n");
        for (String cmd : new String[]{"dumpsys display", "dumpsys window displays", "cmd display get-displays"}) {
            String r = Recorder.run(cmd + " | head -60");
            s.append("$ ").append(cmd).append("\n").append(r.length() > 3000 ? r.substring(0, 3000) + "…" : r).append("\n");
        }
        s.append("\nКто на втором дисплее: список окон спец. возможностей на этой версии Android показывает только основной дисплей ")
                .append("(getWindowsOnAllDisplays появился в Android 11). Поэтому прямой ответ даст «Пробный запуск окна Inspector» и запись интерфейса приложения-приборки.\n");
    }

    static void settingsLike(Context c, StringBuilder s, String regex) {
        java.util.regex.Pattern p = java.util.regex.Pattern.compile("(?i)(" + regex + ")");
        String[] ns = {"global", "secure", "system"};
        Uri[] uris = {Settings.Global.CONTENT_URI, Settings.Secure.CONTENT_URI, Settings.System.CONTENT_URI};
        for (int i = 0; i < 3; i++) {
            Cursor cur = null;
            try {
                cur = c.getContentResolver().query(uris[i], new String[]{"name", "value"}, null, null, null);
                if (cur == null) continue;
                TreeMap<String, String> m = new TreeMap<>();
                while (cur.moveToNext()) m.put(cur.getString(0), cur.getString(1));
                for (java.util.Map.Entry<String, String> e : m.entrySet()) {
                    if (p.matcher(e.getKey()).find()) {
                        String v = e.getValue();
                        if (v != null && v.length() > 200) v = v.substring(0, 200) + "…";
                        s.append("  [").append(ns[i]).append("] ").append(e.getKey()).append(" = ").append(v).append("\n");
                    }
                }
            } catch (Throwable t) {
                s.append("  [").append(ns[i]).append("] ошибка ").append(t.getClass().getSimpleName()).append("\n");
            } finally {
                if (cur != null) cur.close();
            }
        }
    }

    private static String comp(ComponentInfo ci, String extra) {
        return "    " + (ci.name.startsWith(ci.packageName) ? ci.name.substring(ci.packageName.length()) : ci.name)
                + "  экспорт " + ci.exported + (ci.processName != null && !ci.processName.equals(ci.packageName) ? ", процесс " + ci.processName : "")
                + (ci.enabled ? "" : ", ВЫКЛЮЧЕНО") + extra;
    }

    static void packageDeep(PackageManager pm, String pkg, StringBuilder s) {
        int flags = PackageManager.GET_ACTIVITIES | PackageManager.GET_SERVICES | PackageManager.GET_RECEIVERS
                | PackageManager.GET_PROVIDERS | PackageManager.GET_PERMISSIONS | PackageManager.GET_META_DATA
                | PackageManager.GET_SHARED_LIBRARY_FILES | PackageManager.GET_CONFIGURATIONS;
        try {
            PackageInfo pi = pm.getPackageInfo(pkg, flags);
            ApplicationInfo ai = pi.applicationInfo;
            s.append("\n▶ ").append(pkg).append("  «").append(pm.getApplicationLabel(ai)).append("»  версия ").append(pi.versionName)
                    .append(" (").append(pi.versionCode).append("), uid ").append(ai.uid).append(", sharedUserId ").append(pi.sharedUserId)
                    .append(", targetSdk ").append(ai.targetSdkVersion).append(", persistent ").append((ai.flags & ApplicationInfo.FLAG_PERSISTENT) != 0).append("\n");
            s.append("  apk ").append(ai.sourceDir).append(" (").append(Finder.fmtSize(new File(ai.sourceDir).length())).append("), данные ").append(ai.dataDir)
                    .append(", обновлён ").append(Finder.fmtDate(pi.lastUpdateTime)).append("\n");
            if (pi.requestedPermissions != null) {
                s.append("  запрашивает права (").append(pi.requestedPermissions.length).append("): ");
                for (String p : pi.requestedPermissions) s.append(p.replace("android.permission.", "")).append(", ");
                s.append("\n");
            }
            if (pi.permissions != null && pi.permissions.length > 0) {
                s.append("  объявляет права:");
                for (PermissionInfo p : pi.permissions) s.append(" ").append(p.name);
                s.append("\n");
            }
            appMeta(ai.metaData, "  meta приложения", s);
            if (pi.activities != null) {
                s.append("  окна (").append(pi.activities.length).append("):\n");
                for (ActivityInfo a : pi.activities) {
                    s.append(comp(a, ", ориентация " + a.screenOrientation + ", режим запуска " + a.launchMode
                            + (a.permission != null ? ", право " + a.permission : ""))).append("\n");
                    appMeta(a.metaData, "      meta", s);
                }
            }
            if (pi.services != null) {
                s.append("  службы (").append(pi.services.length).append("):\n");
                for (ServiceInfo sv : pi.services) {
                    s.append(comp(sv, sv.permission != null ? ", право " + sv.permission : "")).append("\n");
                    appMeta(sv.metaData, "      meta", s);
                }
            }
            if (pi.receivers != null) {
                s.append("  приёмники (").append(pi.receivers.length).append("):\n");
                for (ActivityInfo r : pi.receivers) s.append(comp(r, r.permission != null ? ", право " + r.permission : "")).append("\n");
            }
            if (pi.providers != null) {
                s.append("  провайдеры (").append(pi.providers.length).append("):\n");
                for (ProviderInfo p : pi.providers) {
                    s.append(comp(p, ", адрес " + p.authority + ", чтение " + p.readPermission + ", запись " + p.writePermission)).append("\n");
                }
            }
        } catch (PackageManager.NameNotFoundException e) {
            s.append("\n▶ ").append(pkg).append(": не установлен\n");
        } catch (Throwable t) {
            s.append("\n▶ ").append(pkg).append(": ошибка ").append(t).append("\n");
        }
    }

    private static void appMeta(Bundle b, String label, StringBuilder s) {
        if (b == null || b.isEmpty()) return;
        List<String> keys = new ArrayList<>(b.keySet());
        Collections.sort(keys);
        s.append(label).append(":");
        for (String k : keys) s.append(" ").append(k).append("=").append(b.get(k));
        s.append("\n");
    }

    static void dashboard(Context c, StringBuilder s) {
        PackageManager pm = c.getPackageManager();
        s.append("Настройка key_meter_page_state: ");
        String[] ns = {"global", "secure", "system"};
        for (String n : ns) {
            String v = null;
            try {
                if (n.equals("global")) v = Settings.Global.getString(c.getContentResolver(), "key_meter_page_state");
                else if (n.equals("secure")) v = Settings.Secure.getString(c.getContentResolver(), "key_meter_page_state");
                else v = Settings.System.getString(c.getContentResolver(), "key_meter_page_state");
            } catch (Throwable ignore) {
            }
            s.append(n).append("=").append(v).append("  ");
        }
        s.append("\n\nВсе настройки со словами meter / dash / cluster:\n");
        settingsLike(c, s, "meter|dash|cluster|instrument");
        s.append("\nПакеты с признаками приборки в названии:\n");
        List<PackageInfo> all = pm.getInstalledPackages(0);
        List<String> names = new ArrayList<>();
        for (PackageInfo pi : all) {
            String l = pi.packageName.toLowerCase(Locale.ROOT);
            if (l.contains("dashboard") || l.contains("meter") || l.contains("cluster") || l.contains("instrument") || l.contains("panel")) {
                names.add(pi.packageName);
            }
        }
        Collections.sort(names);
        for (String n : names) s.append("  ").append(n).append("\n");
        packageDeep(pm, DASH, s);
        for (String n : names) if (!n.equals(DASH)) packageDeep(pm, n, s);
        s.append("\nПапка приложения: ");
        s.append(Recorder.run("ls -la /system/app/B561_Dashboard 2>&1 | head -20")).append("\n");
    }
}
