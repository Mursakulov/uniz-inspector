package net.uniz.inspector;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.FeatureInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.InputDevice;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.WebSettings;
import android.webkit.WebView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.TreeMap;

/** Builds the text report about the device. Every section is isolated: one failure does not stop the rest. */
final class Report {
    interface Block {
        void run(StringBuilder sb) throws Exception;
    }

    private Report() {
    }

    static void sec(StringBuilder sb, String title, Block b) {
        sb.append("\n=== ").append(title).append(" ===\n");
        try {
            b.run(sb);
        } catch (Throwable t) {
            sb.append("ошибка: ").append(t).append('\n');
        }
    }

    static int dimenPx(Resources r, String name) {
        int id = r.getIdentifier(name, "dimen", "android");
        return id > 0 ? r.getDimensionPixelSize(id) : -1;
    }

    /** Short block used on the main screen and inside the report. */
    static String statusBarLines(Activity a) {
        StringBuilder sb = new StringBuilder();
        Resources r = a.getResources();
        sb.append("Ресурс status_bar_height: ").append(dimenPx(r, "status_bar_height")).append(" px\n");
        sb.append("Ресурс navigation_bar_height: ").append(dimenPx(r, "navigation_bar_height")).append(" px\n");
        View decor = a.getWindow().getDecorView();
        if (Build.VERSION.SDK_INT >= 23) {
            WindowInsets wi = decor.getRootWindowInsets();
            if (wi == null) {
                sb.append("WindowInsets: пока нет\n");
            } else {
                sb.append("WindowInsets: верх ").append(wi.getSystemWindowInsetTop())
                        .append(", низ ").append(wi.getSystemWindowInsetBottom())
                        .append(", лево ").append(wi.getSystemWindowInsetLeft())
                        .append(", право ").append(wi.getSystemWindowInsetRight()).append(" px\n");
            }
        }
        int[] loc = new int[2];
        decor.getLocationOnScreen(loc);
        sb.append("Окно приложения: верх на экране ").append(loc[1]).append(" px, высота ")
                .append(decor.getHeight()).append(" px\n");
        DisplayMetrics dm = new DisplayMetrics();
        a.getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        sb.append("Экран: ").append(dm.widthPixels).append("x").append(dm.heightPixels)
                .append(", ").append(dm.densityDpi).append(" dpi\n");
        return sb.toString();
    }

    private static List<String> readLines(String path, int max) throws Exception {
        List<String> out = new ArrayList<>();
        BufferedReader br = new BufferedReader(new FileReader(path));
        try {
            String s;
            while ((s = br.readLine()) != null && out.size() < max) out.add(s);
        } finally {
            br.close();
        }
        return out;
    }

    static TreeMap<String, String> props() throws Exception {
        Process p = Runtime.getRuntime().exec("getprop");
        BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
        TreeMap<String, String> m = new TreeMap<>();
        try {
            String line;
            while ((line = r.readLine()) != null) {
                int a = line.indexOf("]: [");
                if (line.startsWith("[") && a > 0 && line.endsWith("]")) {
                    m.put(line.substring(1, a), line.substring(a + 4, line.length() - 1));
                }
            }
        } finally {
            r.close();
        }
        return m;
    }

    static boolean secretProp(String k) {
        String l = k.toLowerCase(Locale.ROOT);
        return l.contains("serial") || l.contains("imei") || l.contains("meid") || l.contains("macaddr")
                || l.contains("bt.addr") || l.contains("wifi.addr") || l.contains(".sno") || l.contains("locksettings")
                || l.contains("serialno") || l.contains("btaddr");
    }

    private static String pkgLine(PackageManager pm, String name) {
        try {
            PackageInfo pi = pm.getPackageInfo(name, 0);
            long code = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
            CharSequence label = pi.applicationInfo.loadLabel(pm);
            String inst = null;
            try {
                inst = pm.getInstallerPackageName(name);
            } catch (Throwable ignored) {
            }
            return name + ": " + pi.versionName + " (" + code + "), «" + label + "», системный="
                    + ((pi.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0) + ", установщик=" + inst;
        } catch (PackageManager.NameNotFoundException e) {
            return name + ": нет";
        }
    }

    private static String mb(long b) {
        return (b / (1024 * 1024)) + " МБ";
    }

    static String build(final Activity a) {
        final StringBuilder sb = new StringBuilder();
        String ver = "?";
        try {
            ver = a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionName;
        } catch (Throwable ignore) {
        }
        sb.append("UniZ Inspector v").append(ver).append("\n");
        sb.append("Время отчёта: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()))
                .append("  (часовой пояс ").append(TimeZone.getDefault().getID()).append(")\n");

        sec(sb, "СТАТУС-БАР: штатные значения", new Block() {
            public void run(StringBuilder s) {
                s.append(statusBarLines(a));
            }
        });
        sec(sb, "СТАТУС-БАР: результаты замеров из этой сессии", new Block() {
            public void run(StringBuilder s) {
                s.append("Линейка: ").append(Store.ruler.isEmpty() ? "не открывалась" : Store.ruler).append("\n\n");
                s.append("Снимок экрана:\n").append(Store.capture.isEmpty() ? "не запускался\n" : Store.capture).append("\n");
                s.append("Окна системы:\n").append(Store.windows.isEmpty() ? "не запускались\n" : Store.windows);
            }
        });

        sec(sb, "ANDROID", new Block() {
            public void run(StringBuilder s) {
                s.append("Версия: ").append(Build.VERSION.RELEASE).append(" (SDK ").append(Build.VERSION.SDK_INT)
                        .append("), кодовое имя ").append(Build.VERSION.CODENAME).append("\n");
                if (Build.VERSION.SDK_INT >= 23) {
                    s.append("Патч безопасности: ").append(Build.VERSION.SECURITY_PATCH).append("\n");
                }
                s.append("Incremental: ").append(Build.VERSION.INCREMENTAL).append("\n");
                s.append("Build ID: ").append(Build.ID).append("\n");
                s.append("Display: ").append(Build.DISPLAY).append("\n");
                s.append("Fingerprint: ").append(Build.FINGERPRINT).append("\n");
                s.append("Тип/теги: ").append(Build.TYPE).append(" / ").append(Build.TAGS).append("\n");
                s.append("Дата сборки: ").append(new Date(Build.TIME)).append("\n");
                s.append("Bootloader: ").append(Build.BOOTLOADER).append("\n");
                s.append("Ядро: ").append(System.getProperty("os.version")).append("\n");
                s.append("Java VM: ").append(System.getProperty("java.vm.name")).append(" ")
                        .append(System.getProperty("java.vm.version")).append("\n");
                s.append("Работает с загрузки: ").append(SystemClock.elapsedRealtime() / 60000).append(" мин\n");
            }
        });
        sec(sb, "УСТРОЙСТВО", new Block() {
            public void run(StringBuilder s) {
                s.append("Производитель/бренд: ").append(Build.MANUFACTURER).append(" / ").append(Build.BRAND).append("\n");
                s.append("Модель: ").append(Build.MODEL).append("\n");
                s.append("Device/Product/Board: ").append(Build.DEVICE).append(" / ").append(Build.PRODUCT)
                        .append(" / ").append(Build.BOARD).append("\n");
                s.append("Hardware: ").append(Build.HARDWARE).append("\n");
                s.append("ABI: ");
                for (String abi : Build.SUPPORTED_ABIS) s.append(abi).append(" ");
                s.append("\n");
            }
        });
        sec(sb, "ЭКРАН", new Block() {
            public void run(StringBuilder s) {
                Display d = a.getWindowManager().getDefaultDisplay();
                DisplayMetrics real = new DisplayMetrics();
                DisplayMetrics use = new DisplayMetrics();
                d.getRealMetrics(real);
                d.getMetrics(use);
                s.append("Полный размер: ").append(real.widthPixels).append("x").append(real.heightPixels).append(" px\n");
                s.append("Доступная область: ").append(use.widthPixels).append("x").append(use.heightPixels).append(" px\n");
                s.append("Плотность: ").append(real.densityDpi).append(" dpi (density ").append(real.density)
                        .append("), xdpi ").append(real.xdpi).append(", ydpi ").append(real.ydpi).append("\n");
                s.append("Частота: ").append(d.getRefreshRate()).append(" Гц, поворот ").append(d.getRotation() * 90)
                        .append("°, имя дисплея ").append(d.getName()).append("\n");
                if (Build.VERSION.SDK_INT >= 23) {
                    s.append("Режимы: ");
                    for (Display.Mode m : d.getSupportedModes()) {
                        s.append(m.getPhysicalWidth()).append("x").append(m.getPhysicalHeight()).append("@")
                                .append(m.getRefreshRate()).append(" ");
                    }
                    s.append("\n");
                }
                Configuration c = a.getResources().getConfiguration();
                s.append("Конфигурация: ширина ").append(c.screenWidthDp).append(" dp, высота ").append(c.screenHeightDp)
                        .append(" dp, наименьшая ширина ").append(c.smallestScreenWidthDp).append(" dp, ориентация ")
                        .append(c.orientation).append(", масштаб шрифта ").append(c.fontScale)
                        .append(", uiMode ").append(c.uiMode).append("\n");
                s.append("Язык: ").append(Locale.getDefault()).append("\n");
            }
        });
        sec(sb, "ПРОЦЕССОР И ПАМЯТЬ", new Block() {
            public void run(StringBuilder s) throws Exception {
                s.append("Ядер (Runtime): ").append(Runtime.getRuntime().availableProcessors()).append("\n");
                int cpus = 0;
                List<String> seen = new ArrayList<>();
                for (String l : readLines("/proc/cpuinfo", 400)) {
                    String low = l.toLowerCase(Locale.ROOT);
                    if (low.startsWith("processor")) cpus++;
                    if ((low.startsWith("hardware") || low.startsWith("model name") || low.startsWith("cpu architecture")
                            || low.startsWith("cpu part") || low.startsWith("features")) && !seen.contains(l)) {
                        seen.add(l);
                        s.append(l).append("\n");
                    }
                }
                s.append("Строк processor в /proc/cpuinfo: ").append(cpus).append("\n");
                for (String l : readLines("/proc/meminfo", 5)) s.append(l).append("\n");
                ActivityManager am = (ActivityManager) a.getSystemService(Context.ACTIVITY_SERVICE);
                ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(mi);
                s.append("ActivityManager: всего ").append(mb(mi.totalMem)).append(", свободно ").append(mb(mi.availMem))
                        .append(", порог ").append(mb(mi.threshold)).append("\n");
                s.append("memoryClass ").append(am.getMemoryClass()).append(" МБ, large ")
                        .append(am.getLargeMemoryClass()).append(" МБ\n");
            }
        });
        sec(sb, "ХРАНИЛИЩЕ", new Block() {
            public void run(StringBuilder s) {
                File[] dirs = {Environment.getDataDirectory(), Environment.getExternalStorageDirectory()};
                for (File f : dirs) {
                    StatFs st = new StatFs(f.getPath());
                    s.append(f.getPath()).append(": всего ").append(mb(st.getTotalBytes()))
                            .append(", свободно ").append(mb(st.getAvailableBytes())).append("\n");
                }
                s.append("Состояние внешней памяти: ").append(Environment.getExternalStorageState()).append("\n");
            }
        });

        final TreeMap<String, String>[] pr = new TreeMap[1];
        sec(sb, "ИЗБРАННЫЕ СВОЙСТВА СИСТЕМЫ (getprop)", new Block() {
            public void run(StringBuilder s) throws Exception {
                TreeMap<String, String> m = props();
                pr[0] = m;
                String[] keys = {
                        "ro.product.model", "ro.product.brand", "ro.product.name", "ro.product.device",
                        "ro.product.manufacturer", "ro.product.board", "ro.product.cpu.abi", "ro.product.cpu.abilist",
                        "ro.build.version.release", "ro.build.version.sdk", "ro.build.id", "ro.build.display.id",
                        "ro.build.fingerprint", "ro.build.description", "ro.build.type", "ro.build.tags",
                        "ro.build.characteristics", "ro.build.flavor", "ro.build.date",
                        "ro.hardware", "ro.board.platform", "ro.sf.lcd_density", "ro.opengles.version",
                        "ro.mediatek.version.release", "ro.mediatek.platform", "ro.vendor.build.fingerprint",
                        "ro.vendor.build.date", "ro.bootloader", "ro.boot.hardware", "ro.crypto.state",
                        "persist.sys.timezone", "persist.sys.language", "persist.sys.country",
                        "ro.carrier", "ro.config.low_ram", "dalvik.vm.heapsize", "dalvik.vm.heapgrowthlimit"};
                for (String k : keys) {
                    String v = m.get(k);
                    if (v != null && !v.isEmpty()) s.append(k).append(" = ").append(v).append("\n");
                }
                s.append("(всего свойств: ").append(m.size()).append(", полный список в конце отчёта)\n");
            }
        });
        sec(sb, "ДЕТАЛИ СЕРВИСОВ GOOGLE И ВЕБ", new Block() {
            public void run(StringBuilder s) {
                PackageManager pm = a.getPackageManager();
                String[] names = {"com.google.android.gms", "com.google.android.gsf", "com.android.vending",
                        "com.google.android.webview", "com.android.webview", "com.android.chrome",
                        "com.google.android.youtube", "com.huawei.hwid", "com.huawei.hicar", "com.android.systemui",
                        "com.android.settings", "com.android.packageinstaller"};
                for (String n : names) s.append(pkgLine(pm, n)).append("\n");
                if (Build.VERSION.SDK_INT >= 26) {
                    PackageInfo w = WebView.getCurrentWebViewPackage();
                    s.append("Текущий WebView: ").append(w == null ? "нет" : w.packageName + " " + w.versionName).append("\n");
                }
                try {
                    s.append("User-Agent WebView: ").append(WebSettings.getDefaultUserAgent(a)).append("\n");
                } catch (Throwable t) {
                    s.append("User-Agent WebView: ошибка ").append(t).append("\n");
                }
            }
        });
        sec(sb, "ПРИЛОЖЕНИЯ", new Block() {
            public void run(StringBuilder s) {
                PackageManager pm = a.getPackageManager();
                List<PackageInfo> all = pm.getInstalledPackages(0);
                List<String> user = new ArrayList<>();
                List<String> inter = new ArrayList<>();
                int sys = 0;
                String[] kw = {"launcher", "systemui", "statusbar", "carlink", "hicar", "iccoa", "carplay", "autolink",
                        "zlink", "weblink", "mirror", "navi", "radio", "bluetooth", "setting", "installer", "adb",
                        "factory", "engineer", "tool", "carwith", "android.auto", "gms"};
                for (PackageInfo pi : all) {
                    boolean isSys = (pi.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                    if (!isSys) {
                        user.add(pi.packageName + " " + pi.versionName);
                    } else {
                        sys++;
                        String l = pi.packageName.toLowerCase(Locale.ROOT);
                        for (String k : kw) {
                            if (l.contains(k)) {
                                inter.add(pi.packageName + " " + pi.versionName);
                                break;
                            }
                        }
                    }
                }
                Collections.sort(user);
                Collections.sort(inter);
                s.append("Всего пакетов: ").append(all.size()).append(", системных ").append(sys)
                        .append(", установленных пользователем ").append(user.size()).append("\n\n");
                s.append("Установленные пользователем:\n");
                for (String u : user) s.append("  ").append(u).append("\n");
                s.append("\nСистемные, имеющие отношение к бару, лаунчеру, связи, навигации и т.п.:\n");
                for (String u : inter) s.append("  ").append(u).append("\n");
            }
        });
        sec(sb, "ВОЗМОЖНОСТИ СИСТЕМЫ (features)", new Block() {
            public void run(StringBuilder s) {
                FeatureInfo[] fi = a.getPackageManager().getSystemAvailableFeatures();
                List<String> names = new ArrayList<>();
                for (FeatureInfo f : fi) {
                    if (f.name != null) {
                        names.add(f.name);
                    } else {
                        s.append("OpenGL ES: ").append(f.getGlEsVersion()).append("\n");
                    }
                }
                Collections.sort(names);
                for (String n : names) s.append("  ").append(n).append("\n");
            }
        });
        sec(sb, "ДАТЧИКИ", new Block() {
            public void run(StringBuilder s) {
                SensorManager sm = (SensorManager) a.getSystemService(Context.SENSOR_SERVICE);
                List<Sensor> list = sm.getSensorList(Sensor.TYPE_ALL);
                s.append("Всего: ").append(list.size()).append("\n");
                for (Sensor x : list) s.append("  ").append(x.getName()).append(" (").append(x.getVendor()).append(")\n");
            }
        });
        sec(sb, "УСТРОЙСТВА ВВОДА", new Block() {
            public void run(StringBuilder s) {
                for (int id : InputDevice.getDeviceIds()) {
                    InputDevice d = InputDevice.getDevice(id);
                    if (d != null) {
                        s.append("  #").append(id).append(" ").append(d.getName()).append(" (источники 0x")
                                .append(Integer.toHexString(d.getSources())).append(")\n");
                    }
                }
            }
        });
        Extra.all(sb, a);

        sec(sb, "ПОЛНЫЙ СПИСОК СВОЙСТВ (getprop, без серийных номеров и адресов)", new Block() {
            public void run(StringBuilder s) throws Exception {
                TreeMap<String, String> m = pr[0] != null ? pr[0] : props();
                for (Map.Entry<String, String> e : m.entrySet()) {
                    if (secretProp(e.getKey())) continue;
                    s.append(e.getKey()).append(" = ").append(e.getValue()).append("\n");
                }
            }
        });
        return sb.toString();
    }
}
