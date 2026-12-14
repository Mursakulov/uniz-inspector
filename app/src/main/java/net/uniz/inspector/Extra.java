package net.uniz.inspector;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.app.UiModeManager;
import android.app.admin.DevicePolicyManager;
import android.bluetooth.BluetoothAdapter;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Rect;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.display.DisplayManager;
import android.hardware.usb.UsbAccessory;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaDrm;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.Settings;
import android.telephony.TelephonyManager;
import android.text.format.DateFormat;
import android.util.DisplayMetrics;
import android.util.Size;
import android.view.Display;
import android.view.DisplayCutout;
import android.view.View;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityManager;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Everything that can be read without root: system, firmware and hardware details.
 * Each section is isolated (Report.sec catches failures), so one broken API does not stop the rest.
 */
final class Extra {
    private Extra() {
    }

    static void all(final StringBuilder sb, final Activity a) {
        Report.sec(sb, "РЕЖИМ ИНТЕРФЕЙСА, ЛОКАЛЬ, СРЕДА ВЫПОЛНЕНИЯ", s -> uiMode(a, s));
        Report.sec(sb, "ЭКРАНЫ: все дисплеи, вырез, отступы системы", s -> displays(a, s));
        Report.sec(sb, "ГРАФИКА: OpenGL ES / GPU", s -> gpu(s));
        Report.sec(sb, "ИНТЕРЕСНЫЕ СВОЙСТВА (выжимка из getprop: бар, дисплей, оверлеи, авто, OEM)", s -> interesting(s));
        Report.sec(sb, "НАСТРОЙКИ СИСТЕМЫ: Settings.Global", s -> dumpSettings(a, Settings.Global.CONTENT_URI, s));
        Report.sec(sb, "НАСТРОЙКИ СИСТЕМЫ: Settings.Secure", s -> dumpSettings(a, Settings.Secure.CONTENT_URI, s));
        Report.sec(sb, "НАСТРОЙКИ СИСТЕМЫ: Settings.System", s -> dumpSettings(a, Settings.System.CONTENT_URI, s));
        Report.sec(sb, "СЕТЬ: Wi-Fi, точка доступа, Bluetooth, интерфейсы, SIM (без MAC и имён сетей; локальные IP включены)",
                s -> network(a, s));
        Report.sec(sb, "АУДИО", s -> audio(a, s));
        Report.sec(sb, "USB", s -> usb(a, s));
        Report.sec(sb, "ПО УМОЛЧАНИЮ, ОБРАБОТЧИКИ, КЛАВИАТУРЫ, СПЕЦ. ВОЗМОЖНОСТИ", s -> defaults(a, s));
        Report.sec(sb, "ВСЕ СИСТЕМНЫЕ ПАКЕТЫ (версия, раздел, target SDK)", s -> systemPackages(a, s));
        Report.sec(sb, "СИСТЕМНЫЕ БИБЛИОТЕКИ (shared libraries)", s -> libs(a, s));
        Report.sec(sb, "СЛУЖБЫ СИСТЕМЫ (ServiceManager, если доступно)", s -> services(s));
        Report.sec(sb, "ХРАНИЛИЩЕ: разделы, тома, внешняя память", s -> storage(a, s));
        Recorder.all(sb, a);
        Report.sec(sb, "ПИТАНИЕ И БАТАРЕЯ", s -> battery(a, s));
        Report.sec(sb, "НАКОПИТЕЛИ: таблицы (монтирование, разделы, блочные устройства, MMC, USB в sysfs)", s -> Finder.tables(s));
        Report.sec(sb, "НАКОПИТЕЛИ: возможные места карт (известные пути и всё вложенное в /storage, /mnt)", s -> Finder.candidates(s));
        Report.sec(sb, "НАКОПИТЕЛИ: тома StorageManager и каталоги приложения", s -> Finder.volumes(a, s));
        Report.sec(sb, "ПОИСК НАКОПИТЕЛЕЙ: результат последнего запуска на экране «Поиск накопителей»",
                s -> s.append(Store.finder.isEmpty() ? "не запускался\n" : Store.finder));
        Report.sec(sb, "ЗАПИСЬ ИНТЕРФЕЙСА ПРИЛОЖЕНИЙ (регистратор, файловый менеджер, приборка)",
                s -> s.append(InspectorAccessibilityService.recorded()));
        Report.sec(sb, "ПРИБОРНАЯ ПАНЕЛЬ: дисплеи подробно", s -> Cluster.displaysDeep(a, s));
        Report.sec(sb, "ПРИБОРНАЯ ПАНЕЛЬ: приложение com.chinatsp.dashboard и key_meter_page_state", s -> Cluster.dashboard(a, s));
        Report.sec(sb, "ПРИБОРНАЯ ПАНЕЛЬ: результаты тестов с экрана «Приборная панель»",
                s -> s.append(Store.cluster.isEmpty() ? "не запускались\n" : Store.cluster));
        Report.sec(sb, "СТАТУС-БАР: тест скрытия и policy_control с экрана «Скрытие статус-бара»",
                s -> s.append(Store.bar.isEmpty() ? "не запускался\n" : Store.bar));
        Report.sec(sb, "АВТОМОБИЛЬ: car_service и свойства (android.car)", s -> Deep.car(a, s));
        Report.sec(sb, "ВСЕ ПАКЕТЫ: открытые компоненты (окна, службы, приёмники, провайдеры)", s -> Deep.exportedAll(a, s));
        Report.sec(sb, "ПРОВАЙДЕРЫ, ЧИТАЕМЫЕ БЕЗ ПРАВ (экспорт, без защиты чтения)", s -> Deep.openProviders(a, s));
        Report.sec(sb, "ПАПКИ: содержимое на 2-3 уровня (/storage, /mnt, /oem, /cache и др.)", s -> Deep.trees(s));
        Report.sec(sb, "ПРОЦЕССОР: частоты, ядра, температуры", s -> cpuThermal(s));
        Report.sec(sb, "ЯДРО И ЖЕЛЕЗО: /proc и /sys (что доступно без root)", s -> procFiles(s));
        Report.sec(sb, "КАТАЛОГИ: /dev, /sys/class, оверлеи, системные приложения (только имена)", s -> listings(s));
        Report.sec(sb, "КАМЕРЫ", s -> cameras(a, s));
        Report.sec(sb, "МЕДИА: кодеки и DRM", s -> media(s));
        Report.sec(sb, "БЕЗОПАСНОСТЬ: шифрование, блокировка, SELinux", s -> security(a, s));
        Report.sec(sb, "ПРОЦЕСС ПРИЛОЖЕНИЯ: окружение, Java-свойства", s -> environment(a, s));
    }

    // ---------------------------------------------------------------- helpers

    static String readFile(String path, int max) {
        BufferedReader r = null;
        try {
            File f = new File(path);
            if (!f.exists() || !f.canRead()) return null;
            r = new BufferedReader(new FileReader(f));
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[2048];
            int n;
            while ((n = r.read(buf)) > 0 && sb.length() < max) sb.append(buf, 0, n);
            if (sb.length() > max) sb.setLength(max);
            return sb.toString().replace('\0', ' ').trim();
        } catch (Throwable t) {
            return null;
        } finally {
            try {
                if (r != null) r.close();
            } catch (Throwable ignore) {
            }
        }
    }

    private static String[] listDir(String path) {
        try {
            File d = new File(path);
            String[] n = d.list();
            if (n == null) return null;
            java.util.Arrays.sort(n);
            return n;
        } catch (Throwable t) {
            return null;
        }
    }

    private static String mb(long bytes) {
        return (bytes / (1024 * 1024)) + " МБ";
    }

    // ---------------------------------------------------------------- sections

    private static String uiType(int t) {
        switch (t) {
            case Configuration.UI_MODE_TYPE_NORMAL:
                return "обычный";
            case Configuration.UI_MODE_TYPE_DESK:
                return "док/стол";
            case Configuration.UI_MODE_TYPE_CAR:
                return "АВТОМОБИЛЬ (car)";
            case Configuration.UI_MODE_TYPE_TELEVISION:
                return "телевизор";
            case Configuration.UI_MODE_TYPE_APPLIANCE:
                return "прибор";
            case Configuration.UI_MODE_TYPE_WATCH:
                return "часы";
            case 7:
                return "VR";
            default:
                return "не задан (" + t + ")";
        }
    }

    private static void uiMode(Activity a, StringBuilder s) {
        Configuration c = a.getResources().getConfiguration();
        int type = c.uiMode & Configuration.UI_MODE_TYPE_MASK;
        int night = c.uiMode & Configuration.UI_MODE_NIGHT_MASK;
        s.append("Configuration.uiMode 0x").append(Integer.toHexString(c.uiMode)).append(": тип ").append(uiType(type))
                .append(", ночной режим ")
                .append(night == Configuration.UI_MODE_NIGHT_YES ? "да" : night == Configuration.UI_MODE_NIGHT_NO ? "нет" : "не задан")
                .append("\n");
        UiModeManager um = (UiModeManager) a.getSystemService(Context.UI_MODE_SERVICE);
        if (um != null) {
            s.append("UiModeManager: текущий тип ").append(uiType(um.getCurrentModeType()));
            if (Build.VERSION.SDK_INT >= 23) s.append(", nightMode=").append(um.getNightMode());
            s.append("\n");
        }
        int sz = c.screenLayout & Configuration.SCREENLAYOUT_SIZE_MASK;
        s.append("Класс размера экрана: ").append(sz == 1 ? "small" : sz == 2 ? "normal" : sz == 3 ? "large" : sz == 4 ? "xlarge" : "?")
                .append(", long=").append((c.screenLayout & Configuration.SCREENLAYOUT_LONG_MASK) == Configuration.SCREENLAYOUT_LONG_YES)
                .append("\n");
        s.append("Ширина/высота (dp): ").append(c.screenWidthDp).append("x").append(c.screenHeightDp)
                .append(", наименьшая ширина ").append(c.smallestScreenWidthDp).append(" dp, densityDpi ").append(c.densityDpi).append("\n");
        s.append("touchscreen=").append(c.touchscreen).append(" (1 нет, 3 палец), keyboard=").append(c.keyboard)
                .append(", navigation=").append(c.navigation).append(", orientation=").append(c.orientation)
                .append(", fontScale=").append(c.fontScale).append(", mcc/mnc=").append(c.mcc).append("/").append(c.mnc).append("\n");
        s.append("Язык по умолчанию: ").append(Locale.getDefault()).append(", 24-часовой формат: ")
                .append(DateFormat.is24HourFormat(a)).append("\n");
        TimeZone tz = TimeZone.getDefault();
        s.append("Часовой пояс: ").append(tz.getID()).append(" (UTC").append(tz.getRawOffset() >= 0 ? "+" : "")
                .append(tz.getRawOffset() / 3600000.0).append(")\n");
        ActivityManager am = (ActivityManager) a.getSystemService(Context.ACTIVITY_SERVICE);
        if (am != null && Build.VERSION.SDK_INT >= 19) s.append("isLowRamDevice: ").append(am.isLowRamDevice()).append("\n");
        Runtime rt = Runtime.getRuntime();
        s.append("Java heap процесса: max ").append(mb(rt.maxMemory())).append(", выделено ").append(mb(rt.totalMemory()))
                .append(", свободно ").append(mb(rt.freeMemory())).append(", ядер ").append(rt.availableProcessors()).append("\n");
        s.append("Процесс: uid ").append(android.os.Process.myUid()).append(", pid ").append(android.os.Process.myPid());
        if (Build.VERSION.SDK_INT >= 23) s.append(", 64-бит ").append(android.os.Process.is64Bit());
        s.append("\n");
        s.append("ABI: основной ").append(Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "?")
                .append(", 32-бит: ").append(join(Build.SUPPORTED_32_BIT_ABIS)).append(", 64-бит: ").append(join(Build.SUPPORTED_64_BIT_ABIS)).append("\n");
        s.append("targetSdk этого приложения: ").append(a.getApplicationInfo().targetSdkVersion).append("\n");
    }

    private static String join(String[] arr) {
        if (arr == null || arr.length == 0) return "нет";
        StringBuilder sb = new StringBuilder();
        for (String x : arr) {
            if (sb.length() > 0) sb.append(",");
            sb.append(x);
        }
        return sb.toString();
    }

    private static void displays(Activity a, StringBuilder s) {
        DisplayManager dm = (DisplayManager) a.getSystemService(Context.DISPLAY_SERVICE);
        Display[] ds = dm.getDisplays();
        s.append("Дисплеев: ").append(ds.length).append("\n");
        for (Display d : ds) {
            DisplayMetrics m = new DisplayMetrics();
            d.getRealMetrics(m);
            s.append("  #").append(d.getDisplayId()).append(" «").append(d.getName()).append("» ")
                    .append(m.widthPixels).append("x").append(m.heightPixels).append(" px, ").append(m.densityDpi).append(" dpi, ")
                    .append(d.getRefreshRate()).append(" Гц, поворот ").append(d.getRotation() * 90)
                    .append("°, flags 0x").append(Integer.toHexString(d.getFlags()))
                    .append(", state ").append(d.getState());
            if (Build.VERSION.SDK_INT >= 26) s.append(", wideGamut ").append(d.isWideColorGamut());
            if (Build.VERSION.SDK_INT >= 23) {
                Display.Mode md = d.getMode();
                s.append(", физ. режим ").append(md.getPhysicalWidth()).append("x").append(md.getPhysicalHeight());
            }
            s.append("\n");
        }
        Display[] pres = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION);
        s.append("Презентационных (для вывода на второй экран): ").append(pres.length).append("\n");

        View dv = a.getWindow().getDecorView();
        WindowInsets wi = Build.VERSION.SDK_INT >= 23 ? dv.getRootWindowInsets() : null;
        if (wi == null) {
            s.append("WindowInsets недоступны.\n");
            return;
        }
        s.append("Отступы системы (systemWindow): лево ").append(wi.getSystemWindowInsetLeft()).append(", верх ")
                .append(wi.getSystemWindowInsetTop()).append(", право ").append(wi.getSystemWindowInsetRight())
                .append(", низ ").append(wi.getSystemWindowInsetBottom()).append("\n");
        s.append("Постоянные отступы (stable): лево ").append(wi.getStableInsetLeft()).append(", верх ")
                .append(wi.getStableInsetTop()).append(", право ").append(wi.getStableInsetRight())
                .append(", низ ").append(wi.getStableInsetBottom()).append("\n");
        if (Build.VERSION.SDK_INT >= 28) {
            DisplayCutout dc = wi.getDisplayCutout();
            if (dc == null) {
                s.append("Вырез экрана (cutout): нет\n");
            } else {
                s.append("Вырез экрана: безопасные отступы лево ").append(dc.getSafeInsetLeft()).append(", верх ")
                        .append(dc.getSafeInsetTop()).append(", право ").append(dc.getSafeInsetRight()).append(", низ ")
                        .append(dc.getSafeInsetBottom()).append("\n");
                for (Rect r : dc.getBoundingRects()) s.append("  область выреза: ").append(r.toShortString()).append("\n");
            }
        }
    }

    private static void gpu(StringBuilder s) {
        EGLDisplay dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] ver = new int[2];
        if (!EGL14.eglInitialize(dpy, ver, 0, ver, 1)) {
            s.append("EGL: eglInitialize не удался\n");
            return;
        }
        s.append("EGL ").append(ver[0]).append(".").append(ver[1]).append(", vendor ")
                .append(EGL14.eglQueryString(dpy, EGL14.EGL_VENDOR)).append(", version ")
                .append(EGL14.eglQueryString(dpy, EGL14.EGL_VERSION)).append("\n");
        int[] cfgAttr = {EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_NONE};
        EGLConfig[] cfgs = new EGLConfig[1];
        int[] num = new int[1];
        EGL14.eglChooseConfig(dpy, cfgAttr, 0, cfgs, 0, 1, num, 0);
        if (num[0] < 1) {
            s.append("EGL: подходящая конфигурация не найдена\n");
            return;
        }
        int[] ctxAttr = {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE};
        EGLContext ctx = EGL14.eglCreateContext(dpy, cfgs[0], EGL14.EGL_NO_CONTEXT, ctxAttr, 0);
        int[] surfAttr = {EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE};
        EGLSurface surf = EGL14.eglCreatePbufferSurface(dpy, cfgs[0], surfAttr, 0);
        try {
            if (!EGL14.eglMakeCurrent(dpy, surf, surf, ctx)) {
                s.append("EGL: eglMakeCurrent не удался\n");
                return;
            }
            s.append("GL_VENDOR: ").append(GLES20.glGetString(GLES20.GL_VENDOR)).append("\n");
            s.append("GL_RENDERER: ").append(GLES20.glGetString(GLES20.GL_RENDERER)).append("\n");
            s.append("GL_VERSION: ").append(GLES20.glGetString(GLES20.GL_VERSION)).append("\n");
            s.append("GLSL: ").append(GLES20.glGetString(GLES20.GL_SHADING_LANGUAGE_VERSION)).append("\n");
            int[] v = new int[1];
            GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, v, 0);
            s.append("GL_MAX_TEXTURE_SIZE: ").append(v[0]).append("\n");
            String ext = GLES20.glGetString(GLES20.GL_EXTENSIONS);
            s.append("Расширения: ").append(ext).append("\n");
        } finally {
            EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            EGL14.eglDestroySurface(dpy, surf);
            EGL14.eglDestroyContext(dpy, ctx);
        }
    }

    private static void interesting(StringBuilder s) throws Exception {
        String[] kw = {"inset", "statusbar", "status_bar", "hide", "navbar", "navigation", "density", "lcd", "overlay",
                "vehicle", "automotive", "carplay", "mcu", "canbus", "display", "resolution", "rotation", "orientation",
                "screen", "uimode", "immersive", "fullscreen", "launcher", "factory", "engineer", "oem", "customer",
                "project", "hmi", "bsp", "adb", "debuggable", "secure", "usb.config", "audio.output", "sf."};
        TreeMap<String, String> m = Report.props();
        int n = 0;
        for (Map.Entry<String, String> e : m.entrySet()) {
            if (Report.secretProp(e.getKey())) continue;
            String k = e.getKey().toLowerCase(Locale.ROOT);
            if (k.startsWith("log.tag") || k.startsWith("init.svc") || k.startsWith("dev.mnt") || k.startsWith("cache_key")) continue;
            for (String w : kw) {
                if (k.contains(w)) {
                    s.append(e.getKey()).append(" = ").append(e.getValue()).append("\n");
                    n++;
                    break;
                }
            }
        }
        s.append("(строк: ").append(n).append(")\n");
    }

    private static boolean badSetting(String name, String value) {
        String l = name.toLowerCase(Locale.ROOT);
        String[] deny = {"android_id", "address", "mac", "serial", "imei", "password", "pin", "token", "secret", "account",
                "device_name", "bluetooth_name", "lock_screen", "lockscreen", "unique", "email", "phone_number", "ssid", "bssid",
                "credential", "fingerprint_", "face_", "gaia", "advertising_id", "backup_transport", "user_serial"};
        for (String d : deny) if (l.contains(d)) return true;
        return value != null && value.contains("@");
    }

    private static void dumpSettings(Activity a, Uri uri, StringBuilder s) {
        ContentResolver cr = a.getContentResolver();
        Cursor c = null;
        try {
            c = cr.query(uri, new String[]{"name", "value"}, null, null, null);
            if (c == null) {
                s.append("недоступно (запрос вернул null)\n");
                return;
            }
            TreeMap<String, String> m = new TreeMap<>();
            while (c.moveToNext()) m.put(c.getString(0), c.getString(1));
            int hidden = 0;
            for (Map.Entry<String, String> e : m.entrySet()) {
                if (badSetting(e.getKey(), e.getValue())) {
                    hidden++;
                    continue;
                }
                String v = e.getValue();
                if (v != null && v.length() > 300) v = v.substring(0, 300) + "…";
                s.append(e.getKey()).append(" = ").append(v).append("\n");
            }
            s.append("(всего ключей ").append(m.size()).append(", скрыто как личные ").append(hidden).append(")\n");
        } finally {
            if (c != null) c.close();
        }
    }

    private static String netName(int t) {
        return t == 0 ? "сотовая" : t == 1 ? "Wi-Fi" : t == 2 ? "Bluetooth" : t == 3 ? "Ethernet" : t == 4 ? "VPN" : "тип " + t;
    }

    private static void network(Activity a, StringBuilder s) throws Exception {
        ConnectivityManager cm = (ConnectivityManager) a.getSystemService(Context.CONNECTIVITY_SERVICE);
        Network[] nets = cm.getAllNetworks();
        s.append("Сетей: ").append(nets.length).append("\n");
        for (Network n : nets) {
            NetworkCapabilities nc = cm.getNetworkCapabilities(n);
            LinkProperties lp = cm.getLinkProperties(n);
            s.append("  сеть ").append(n).append(": ");
            if (nc != null) {
                for (int t = 0; t <= 4; t++) if (nc.hasTransport(t)) s.append(netName(t)).append(" ");
                s.append("| интернет=").append(nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET));
                if (Build.VERSION.SDK_INT >= 23) s.append(", проверена=").append(nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED));
                s.append(", не лимитная=").append(nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED));
                s.append(", вниз ").append(nc.getLinkDownstreamBandwidthKbps()).append(" кбит/с, вверх ")
                        .append(nc.getLinkUpstreamBandwidthKbps()).append(" кбит/с");
            }
            if (lp != null) {
                s.append("\n     интерфейс ").append(lp.getInterfaceName()).append(", адреса:");
                for (LinkAddress la : lp.getLinkAddresses()) {
                    s.append(" ").append(la.getAddress().getHostAddress()).append("/").append(la.getPrefixLength());
                }
                s.append(", DNS:");
                for (InetAddress d : lp.getDnsServers()) s.append(" ").append(d.getHostAddress());
            }
            s.append("\n");
        }

        WifiManager w = (WifiManager) a.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (w == null) {
            s.append("Wi-Fi: сервиса нет\n");
        } else {
            s.append("Wi-Fi: включён ").append(w.isWifiEnabled()).append(", состояние ").append(w.getWifiState()).append(" (3 = включён)");
            if (Build.VERSION.SDK_INT >= 21) {
                s.append(", 5 ГГц поддерживается ").append(w.is5GHzBandSupported()).append(", P2P ").append(w.isP2pSupported());
            }
            s.append("\n");
            try {
                WifiInfo wi = w.getConnectionInfo();
                if (wi != null) {
                    s.append("  соединение: RSSI ").append(wi.getRssi()).append(", скорость ").append(wi.getLinkSpeed())
                            .append(" Мбит/с");
                    if (Build.VERSION.SDK_INT >= 21) s.append(", частота ").append(wi.getFrequency()).append(" МГц");
                    s.append("\n");
                }
            } catch (Throwable t) {
                s.append("  соединение: ошибка ").append(t).append("\n");
            }
            try {
                java.lang.reflect.Method m = w.getClass().getDeclaredMethod("getWifiApState");
                m.setAccessible(true);
                s.append("Точка доступа: состояние ").append(m.invoke(w)).append(" (13 = включена, 11 = выключена)\n");
            } catch (Throwable t) {
                s.append("Точка доступа: состояние не читается (").append(t.getClass().getSimpleName()).append(")\n");
            }
        }

        try {
            BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
            if (ad == null) {
                s.append("Bluetooth: адаптера нет\n");
            } else {
                s.append("Bluetooth: состояние ").append(ad.getState()).append(" (12 = включён), включён ").append(ad.isEnabled());
                try {
                    s.append(", спаренных устройств ").append(ad.getBondedDevices().size());
                } catch (Throwable t) {
                    s.append(", спаренные: нет доступа (").append(t.getClass().getSimpleName()).append(")");
                }
                s.append("\n");
            }
        } catch (Throwable t) {
            s.append("Bluetooth: ошибка ").append(t).append("\n");
        }

        try {
            Enumeration<NetworkInterface> en = NetworkInterface.getNetworkInterfaces();
            s.append("Сетевые интерфейсы:\n");
            while (en != null && en.hasMoreElements()) {
                NetworkInterface ni = en.nextElement();
                s.append("  ").append(ni.getName()).append(" up=").append(ni.isUp()).append(" loopback=").append(ni.isLoopback())
                        .append(" mtu=").append(ni.getMTU()).append(" multicast=").append(ni.supportsMulticast()).append("\n");
            }
        } catch (Throwable t) {
            s.append("Сетевые интерфейсы: ошибка ").append(t).append("\n");
        }
        String[] sys = listDir("/sys/class/net");
        if (sys != null) {
            s.append("/sys/class/net: ");
            for (String n : sys) {
                s.append(n).append("(").append(readFile("/sys/class/net/" + n + "/operstate", 32)).append(") ");
            }
            s.append("\n");
        }

        try {
            TelephonyManager tm = (TelephonyManager) a.getSystemService(Context.TELEPHONY_SERVICE);
            if (tm != null) {
                s.append("Телефония: тип ").append(tm.getPhoneType()).append(" (0 нет, 1 GSM), SIM состояние ").append(tm.getSimState())
                        .append(" (1 нет SIM, 5 готова), оператор SIM ").append(tm.getSimOperator()).append(", сеть ")
                        .append(tm.getNetworkOperator()).append(" ").append(tm.getNetworkOperatorName()).append("\n");
            }
        } catch (Throwable t) {
            s.append("Телефония: ошибка ").append(t).append("\n");
        }
    }

    private static String audioType(int t) {
        String[] n = {"?", "earpiece", "speaker", "wired headset", "wired headphones", "line analog", "line digital", "BT SCO",
                "BT A2DP", "HDMI", "HDMI ARC", "USB device", "USB accessory", "dock", "FM", "built-in mic", "FM tuner",
                "TV tuner", "telephony", "aux line", "IP", "BUS (авто)", "USB headset", "hearing aid"};
        return t >= 0 && t < n.length ? n[t] : "тип " + t;
    }

    private static String ints(int[] v) {
        if (v == null || v.length == 0) return "-";
        StringBuilder sb = new StringBuilder();
        for (int x : v) {
            if (sb.length() > 0) sb.append(",");
            sb.append(x);
        }
        return sb.toString();
    }

    private static void audio(Activity a, StringBuilder s) {
        AudioManager am = (AudioManager) a.getSystemService(Context.AUDIO_SERVICE);
        s.append("Режим ").append(am.getMode()).append(", звонок ").append(am.getRingerMode()).append(", музыка играет ")
                .append(am.isMusicActive()).append(", громкая связь ").append(am.isSpeakerphoneOn()).append("\n");
        String[] sn = {"VOICE_CALL", "SYSTEM", "RING", "MUSIC", "ALARM", "NOTIFICATION", "BLUETOOTH_SCO", "SYSTEM_ENFORCED",
                "DTMF", "TTS", "ACCESSIBILITY"};
        for (int i = 0; i < sn.length; i++) {
            // each value in its own try: on this head unit some streams reject getStreamMinVolume (IllegalArgumentException)
            s.append("  поток ").append(sn[i]).append(": ");
            try {
                s.append(am.getStreamVolume(i)).append(" из ").append(am.getStreamMaxVolume(i));
            } catch (Throwable t) {
                s.append("громкость не читается (").append(t.getClass().getSimpleName()).append(")");
            }
            if (Build.VERSION.SDK_INT >= 28) {
                try {
                    s.append(" (мин ").append(am.getStreamMinVolume(i)).append(")");
                } catch (Throwable t) {
                    s.append(" (мин: ").append(t.getClass().getSimpleName()).append(")");
                }
            }
            s.append("\n");
        }
        if (Build.VERSION.SDK_INT >= 17) {
            s.append("Частота вывода (нативная): ").append(am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE))
                    .append(", кадров в буфере: ").append(am.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)).append("\n");
        }
        if (Build.VERSION.SDK_INT >= 23) {
            AudioDeviceInfo[] ds = am.getDevices(AudioManager.GET_DEVICES_ALL);
            s.append("Аудиоустройств: ").append(ds.length).append("\n");
            for (AudioDeviceInfo d : ds) {
                s.append("  #").append(d.getId()).append(" ").append(audioType(d.getType())).append(d.isSink() ? " (вывод)" : " (ввод)")
                        .append(" «").append(d.getProductName()).append("» каналы ").append(ints(d.getChannelCounts()))
                        .append(" частоты ").append(ints(d.getSampleRates())).append("\n");
            }
        }
    }

    private static void usb(Activity a, StringBuilder s) {
        UsbManager um = (UsbManager) a.getSystemService(Context.USB_SERVICE);
        if (um == null) {
            s.append("UsbManager недоступен\n");
            return;
        }
        HashMap<String, UsbDevice> m = um.getDeviceList();
        s.append("USB-устройств (хост): ").append(m.size()).append("\n");
        for (Map.Entry<String, UsbDevice> e : m.entrySet()) {
            UsbDevice d = e.getValue();
            s.append("  ").append(e.getKey()).append(String.format(Locale.US, " vid %04x pid %04x класс %d интерфейсов %d",
                    d.getVendorId(), d.getProductId(), d.getDeviceClass(), d.getInterfaceCount()));
            try {
                s.append(" продукт «").append(d.getProductName()).append("», производитель «").append(d.getManufacturerName()).append("»");
            } catch (Throwable t) {
                s.append(" (имена недоступны)");
            }
            s.append("\n");
        }
        UsbAccessory[] acc = um.getAccessoryList();
        s.append("USB-аксессуаров: ").append(acc == null ? 0 : acc.length).append("\n");
    }

    private static void handlers(PackageManager pm, StringBuilder s, String title, Intent i) {
        List<ResolveInfo> l = pm.queryIntentActivities(i, 0);
        s.append(title).append(" (").append(l.size()).append("):");
        for (ResolveInfo r : l) s.append(" ").append(r.activityInfo.packageName).append("/").append(shortName(r.activityInfo.name));
        s.append("\n");
    }

    private static String shortName(String n) {
        int p = n.lastIndexOf('.');
        return p >= 0 ? n.substring(p + 1) : n;
    }

    private static void defaults(Activity a, StringBuilder s) {
        PackageManager pm = a.getPackageManager();
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        ResolveInfo def = pm.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
        s.append("Лаунчер по умолчанию: ").append(def == null ? "нет" : def.activityInfo.packageName + "/" + def.activityInfo.name).append("\n");
        handlers(pm, s, "Все лаунчеры (HOME)", home);
        handlers(pm, s, "Открыть https-ссылку", new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")));
        handlers(pm, s, "Установить APK", new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://x/y.apk"),
                "application/vnd.android.package-archive"));
        handlers(pm, s, "Поделиться текстом (SEND text/plain)", new Intent(Intent.ACTION_SEND).setType("text/plain"));
        handlers(pm, s, "Выбор файла (GET_CONTENT)", new Intent(Intent.ACTION_GET_CONTENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE));
        handlers(pm, s, "Настройки (SETTINGS)", new Intent(Settings.ACTION_SETTINGS));
        handlers(pm, s, "Карта (geo:)", new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=test")));
        List<ResolveInfo> mb = pm.queryBroadcastReceivers(new Intent(Intent.ACTION_MEDIA_BUTTON), 0);
        s.append("Приёмники медиакнопок (").append(mb.size()).append("):");
        for (ResolveInfo r : mb) s.append(" ").append(r.activityInfo.packageName);
        s.append("\n");

        InputMethodManager imm = (InputMethodManager) a.getSystemService(Context.INPUT_METHOD_SERVICE);
        s.append("Клавиатуры (IME):");
        for (InputMethodInfo i : imm.getInputMethodList()) s.append(" ").append(i.getId());
        s.append("\nКлавиатура по умолчанию: ").append(Settings.Secure.getString(a.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD)).append("\n");

        AccessibilityManager acc = (AccessibilityManager) a.getSystemService(Context.ACCESSIBILITY_SERVICE);
        s.append("Службы спец. возможностей установлено:");
        for (AccessibilityServiceInfo i : acc.getInstalledAccessibilityServiceList()) s.append(" ").append(i.getId());
        s.append("\nВключено:");
        for (AccessibilityServiceInfo i : acc.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)) {
            s.append(" ").append(i.getId());
        }
        s.append("\nAccessibilityManager: включён ").append(acc.isEnabled()).append(", озвучка касаний ").append(acc.isTouchExplorationEnabled()).append("\n");

        DevicePolicyManager dpm = (DevicePolicyManager) a.getSystemService(Context.DEVICE_POLICY_SERVICE);
        List<ComponentName> admins = dpm.getActiveAdmins();
        s.append("Администраторы устройства:");
        if (admins == null || admins.isEmpty()) {
            s.append(" нет");
        } else {
            for (ComponentName c : admins) s.append(" ").append(c.flattenToShortString());
        }
        s.append("\n");
    }

    private static String partition(String src) {
        if (src == null) return "?";
        if (src.startsWith("/data/")) return "data (обновление/установка)";
        String[] c = src.split("/");
        if (c.length > 2 && c[1].equals("system")) return "system/" + c[2];
        return c.length > 1 ? c[1] + (c.length > 2 ? "/" + c[2] : "") : src;
    }

    private static void systemPackages(Activity a, StringBuilder s) {
        PackageManager pm = a.getPackageManager();
        List<PackageInfo> all = pm.getInstalledPackages(0);
        List<String> lines = new ArrayList<>();
        TreeMap<String, Integer> byPart = new TreeMap<>();
        for (PackageInfo pi : all) {
            ApplicationInfo ai = pi.applicationInfo;
            if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) == 0) continue;
            String part = partition(ai.sourceDir);
            Integer c = byPart.get(part);
            byPart.put(part, c == null ? 1 : c + 1);
            lines.add(pi.packageName + " " + pi.versionName + " [" + part
                    + ((ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0 ? ", обновлён" : "")
                    + ((ai.flags & ApplicationInfo.FLAG_PERSISTENT) != 0 ? ", persistent" : "")
                    + ", tgt " + ai.targetSdkVersion + "]");
        }
        Collections.sort(lines);
        s.append("Системных пакетов: ").append(lines.size()).append("; по разделам:\n");
        for (Map.Entry<String, Integer> e : byPart.entrySet()) s.append("  ").append(e.getKey()).append(": ").append(e.getValue()).append("\n");
        s.append("\n");
        for (String l : lines) s.append(l).append("\n");
    }

    private static void libs(Activity a, StringBuilder s) {
        String[] l = a.getPackageManager().getSystemSharedLibraryNames();
        if (l == null) {
            s.append("нет данных\n");
            return;
        }
        java.util.Arrays.sort(l);
        for (String x : l) s.append("  ").append(x).append("\n");
    }

    private static void services(StringBuilder s) throws Exception {
        Class<?> c = Class.forName("android.os.ServiceManager");
        Object r = c.getMethod("listServices").invoke(null);
        String[] names = (String[]) r;
        java.util.Arrays.sort(names);
        s.append("Служб: ").append(names.length).append("\n");
        for (String n : names) s.append("  ").append(n).append("\n");
    }

    private static void statLine(StringBuilder s, String path) {
        try {
            StatFs st = new StatFs(path);
            s.append("  ").append(path).append(": всего ").append(mb(st.getTotalBytes())).append(", свободно ").append(mb(st.getAvailableBytes())).append("\n");
        } catch (Throwable t) {
            s.append("  ").append(path).append(": недоступно\n");
        }
    }

    private static void storage(Activity a, StringBuilder s) {
        s.append("Внешняя память: ").append(Environment.getExternalStorageDirectory()).append(", состояние ")
                .append(Environment.getExternalStorageState()).append(", эмулируется ").append(Environment.isExternalStorageEmulated()).append("\n");
        File[] dirs = a.getExternalFilesDirs(null);
        s.append("Каталоги приложения на внешних томах: ").append(dirs == null ? 0 : dirs.length).append("\n");
        if (dirs != null) {
            for (File d : dirs) {
                if (d != null) statLine(s, d.getAbsolutePath());
            }
        }
        if (Build.VERSION.SDK_INT >= 24) {
            StorageManager sm = (StorageManager) a.getSystemService(Context.STORAGE_SERVICE);
            for (StorageVolume v : sm.getStorageVolumes()) {
                s.append("  том «").append(v.getDescription(a)).append("» состояние ").append(v.getState()).append(", съёмный ")
                        .append(v.isRemovable()).append(", основной ").append(v.isPrimary()).append(", эмулируемый ").append(v.isEmulated()).append("\n");
            }
        }
        s.append("Размеры разделов:\n");
        String[] paths = {"/", "/data", "/system", "/vendor", "/product", "/system_ext", "/cache", "/oem", "/storage", "/mnt",
                Environment.getDataDirectory().getPath(), Environment.getRootDirectory().getPath(),
                Environment.getDownloadCacheDirectory().getPath()};
        for (String p : paths) statLine(s, p);
    }

    private static void battery(Activity a, StringBuilder s) {
        Intent b = a.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b == null) {
            s.append("Данных о батарее нет\n");
        } else {
            s.append("Батарея: есть ").append(b.getBooleanExtra(BatteryManager.EXTRA_PRESENT, false)).append(", уровень ")
                    .append(b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)).append("/").append(b.getIntExtra(BatteryManager.EXTRA_SCALE, -1))
                    .append(", статус ").append(b.getIntExtra(BatteryManager.EXTRA_STATUS, -1))
                    .append(", здоровье ").append(b.getIntExtra(BatteryManager.EXTRA_HEALTH, -1))
                    .append(", питание от ").append(b.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1))
                    .append(" (0 батарея, 1 AC, 2 USB), температура ").append(b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) / 10.0)
                    .append(" °C, напряжение ").append(b.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)).append(" мВ, технология ")
                    .append(b.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY)).append("\n");
        }
        String[] ps = listDir("/sys/class/power_supply");
        if (ps != null) {
            for (String n : ps) {
                String base = "/sys/class/power_supply/" + n + "/";
                s.append("  ").append(n).append(": тип ").append(readFile(base + "type", 40)).append(", статус ")
                        .append(readFile(base + "status", 40)).append(", уровень ").append(readFile(base + "capacity", 40))
                        .append(", online ").append(readFile(base + "online", 10)).append("\n");
            }
        }
    }

    private static void cpuThermal(StringBuilder s) {
        String base = "/sys/devices/system/cpu/";
        s.append("CPU possible ").append(readFile(base + "possible", 40)).append(", present ").append(readFile(base + "present", 40))
                .append(", online ").append(readFile(base + "online", 40)).append("\n");
        for (int i = 0; i < 16; i++) {
            String p = base + "cpu" + i + "/cpufreq/";
            if (!new File(p).exists()) continue;
            s.append("  cpu").append(i).append(": ").append(readFile(p + "cpuinfo_min_freq", 20)).append(" .. ")
                    .append(readFile(p + "cpuinfo_max_freq", 20)).append(" кГц, сейчас ").append(readFile(p + "scaling_cur_freq", 20))
                    .append(", governor ").append(readFile(p + "scaling_governor", 40)).append(", доступные: ")
                    .append(readFile(p + "scaling_available_governors", 200)).append("\n");
        }
        String[] tz = listDir("/sys/class/thermal");
        if (tz != null) {
            for (String n : tz) {
                if (!n.startsWith("thermal_zone")) continue;
                String t = "/sys/class/thermal/" + n + "/";
                s.append("  ").append(n).append(": ").append(readFile(t + "type", 60)).append(" = ").append(readFile(t + "temp", 20)).append("\n");
            }
        }
    }

    private static void fileBlock(StringBuilder s, String path, int max) {
        String t = readFile(path, max);
        s.append("\n--- ").append(path).append(" ---\n");
        s.append(t == null ? "(недоступно)" : t).append("\n");
    }

    private static void procFiles(StringBuilder s) {
        String[] files = {"/proc/version", "/proc/loadavg", "/proc/uptime", "/proc/meminfo", "/proc/swaps", "/proc/filesystems",
                "/proc/partitions", "/proc/devices", "/proc/misc", "/proc/bus/input/devices", "/proc/asound/version",
                "/proc/asound/cards", "/proc/asound/devices", "/proc/asound/pcm", "/proc/tty/drivers", "/proc/modules",
                "/proc/device-tree/model", "/proc/device-tree/compatible", "/sys/firmware/devicetree/base/model",
                "/proc/mounts"};
        String cmd = readFile("/proc/cmdline", 8000);
        s.append("--- /proc/cmdline (без серийных номеров и адресов) ---\n");
        if (cmd == null) {
            s.append("(недоступно)\n");
        } else {
            for (String tok : cmd.split("\\s+")) {
                String l = tok.toLowerCase(Locale.ROOT);
                if (l.contains("serial") || l.contains("sn=") || l.contains("imei") || l.contains("mac") || l.contains("addr")
                        || l.contains("uid")) continue;
                s.append(tok).append("\n");
            }
        }
        for (String f : files) fileBlock(s, f, 15000);
        String[] blocks = listDir("/sys/block");
        if (blocks != null) {
            s.append("\n--- блочные устройства (/sys/block) ---\n");
            for (String b : blocks) {
                String p = "/sys/block/" + b + "/";
                String size = readFile(p + "size", 24);
                long mbv = -1;
                try {
                    mbv = Long.parseLong(size.trim()) * 512L / (1024 * 1024);
                } catch (Throwable ignore) {
                }
                s.append("  ").append(b).append(": ").append(mbv >= 0 ? mbv + " МБ" : "?").append(", съёмный ")
                        .append(readFile(p + "removable", 8)).append(", имя ").append(readFile(p + "device/name", 60))
                        .append(", модель ").append(readFile(p + "device/model", 60)).append("\n");
            }
        }
    }

    private static void names(StringBuilder s, String path) {
        String[] n = listDir(path);
        s.append(path).append(": ");
        if (n == null) {
            s.append("(недоступно)\n");
            return;
        }
        s.append(n.length).append(" шт.");
        if (n.length > 0 && n.length <= 600) {
            s.append(": ");
            StringBuilder sb = new StringBuilder();
            for (String x : n) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(x);
            }
            s.append(sb);
        }
        s.append("\n");
    }

    private static void listings(StringBuilder s) {
        String[] dirs = {"/dev", "/dev/block/by-name", "/sys/class", "/sys/bus", "/system/etc/permissions", "/vendor/etc/permissions",
                "/system/overlay", "/vendor/overlay", "/product/overlay", "/system/vendor/overlay", "/system/product/overlay", "/oem",
                "/system/priv-app", "/system/app", "/vendor/app", "/vendor/priv-app", "/product/app", "/product/priv-app",
                "/system_ext/app", "/system_ext/priv-app", "/system/framework", "/system/vendor/app"};
        for (String d : dirs) names(s, d);
    }

    private static void cameras(Activity a, StringBuilder s) throws Exception {
        CameraManager cm = (CameraManager) a.getSystemService(Context.CAMERA_SERVICE);
        String[] ids = cm.getCameraIdList();
        s.append("Камер: ").append(ids.length).append("\n");
        for (String id : ids) {
            CameraCharacteristics cc = cm.getCameraCharacteristics(id);
            Integer facing = cc.get(CameraCharacteristics.LENS_FACING);
            Integer level = cc.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL);
            Size px = cc.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE);
            Integer ori = cc.get(CameraCharacteristics.SENSOR_ORIENTATION);
            s.append("  камера ").append(id).append(": направление ").append(facing).append(" (0 передняя, 1 задняя, 2 внешняя), уровень ")
                    .append(level).append(" (0 limited, 1 full, 2 legacy, 3 level_3), матрица ").append(px).append(", ориентация ")
                    .append(ori).append("\n");
        }
    }

    private static void media(StringBuilder s) throws Exception {
        MediaCodecInfo[] infos = new MediaCodecList(MediaCodecList.ALL_CODECS).getCodecInfos();
        s.append("Кодеков: ").append(infos.length).append("\n");
        List<String> lines = new ArrayList<>();
        for (MediaCodecInfo ci : infos) {
            StringBuilder l = new StringBuilder();
            l.append(ci.isEncoder() ? "[энкодер] " : "[декодер] ").append(ci.getName());
            if (Build.VERSION.SDK_INT >= 29) {
                l.append(ci.isHardwareAccelerated() ? " (железо)" : "").append(ci.isSoftwareOnly() ? " (софт)" : "");
            }
            l.append(" : ").append(join(ci.getSupportedTypes()));
            lines.add(l.toString());
        }
        Collections.sort(lines);
        for (String l : lines) s.append("  ").append(l).append("\n");

        UUID widevine = new UUID(0xEDEF8BA979D64ACEL, 0xA3C827DCD51D21EDL);
        UUID clearkey = new UUID(0xE2719D58A985B3C9L, 0x781AB030AF78D30EL);
        UUID playready = new UUID(0x9A04F07998404286L, 0xAB92E65BE0885F95L);
        s.append("DRM-схемы: Widevine ").append(MediaDrm.isCryptoSchemeSupported(widevine)).append(", ClearKey ")
                .append(MediaDrm.isCryptoSchemeSupported(clearkey)).append(", PlayReady ")
                .append(MediaDrm.isCryptoSchemeSupported(playready)).append("\n");
        if (MediaDrm.isCryptoSchemeSupported(widevine)) {
            MediaDrm md = null;
            try {
                md = new MediaDrm(widevine);
                String[] keys = {"vendor", "version", "description", "algorithms", "securityLevel", "systemId", "hdcpLevel",
                        "maxHdcpLevel", "usageReportingSupport", "maxNumberOfSessions", "numberOfOpenSessions"};
                for (String k : keys) {
                    try {
                        s.append("  Widevine ").append(k).append(": ").append(md.getPropertyString(k)).append("\n");
                    } catch (Throwable t) {
                        try {
                            s.append("  Widevine ").append(k).append(": ").append(md.getPropertyByteArray(k).length).append(" байт\n");
                        } catch (Throwable t2) {
                            s.append("  Widevine ").append(k).append(": недоступно\n");
                        }
                    }
                }
            } finally {
                if (md != null) {
                    if (Build.VERSION.SDK_INT >= 28) md.close();
                    else md.release();
                }
            }
        }
    }

    private static void security(Activity a, StringBuilder s) {
        DevicePolicyManager dpm = (DevicePolicyManager) a.getSystemService(Context.DEVICE_POLICY_SERVICE);
        s.append("Шифрование хранилища: ").append(dpm.getStorageEncryptionStatus())
                .append(" (0 не поддерживается, 1 выключено, 2 включено, 3 включено с ключом по умолчанию, 5 file-based)\n");
        KeyguardManager km = (KeyguardManager) a.getSystemService(Context.KEYGUARD_SERVICE);
        s.append("Экран блокировки: защищён ").append(km.isKeyguardSecure());
        if (Build.VERSION.SDK_INT >= 23) s.append(", устройство защищено ").append(km.isDeviceSecure());
        s.append("\n");
        String se = readFile("/sys/fs/selinux/enforce", 8);
        s.append("SELinux enforce: ").append(se == null ? "(не читается)" : se + " (1 = enforcing, 0 = permissive)").append("\n");
        s.append("Патч безопасности: ").append(Build.VERSION.SDK_INT >= 23 ? Build.VERSION.SECURITY_PATCH : "?").append("\n");
    }

    private static void environment(Activity a, StringBuilder s) {
        s.append("Переменные окружения процесса:\n");
        TreeMap<String, String> env = new TreeMap<>(System.getenv());
        for (Map.Entry<String, String> e : env.entrySet()) s.append("  ").append(e.getKey()).append("=").append(e.getValue()).append("\n");
        s.append("Java-свойства (выборка):\n");
        String[] keys = {"java.vm.name", "java.vm.version", "java.vm.vendor", "java.specification.version", "os.name", "os.arch",
                "os.version", "http.agent", "java.library.path", "java.io.tmpdir", "file.encoding"};
        for (String k : keys) s.append("  ").append(k).append("=").append(System.getProperty(k)).append("\n");
        s.append("Каталог нативных библиотек приложения: ").append(a.getApplicationInfo().nativeLibraryDir).append("\n");
    }
}
