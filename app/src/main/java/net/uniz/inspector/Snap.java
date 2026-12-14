package net.uniz.inspector;

import android.app.Activity;
import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.Settings;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * Before/after snapshots of everything that can change when something happens on the head unit
 * (open the DVR clip browser, plug a USB stick, switch a camera): mounts, partitions, storage folders,
 * USB/MMC devices, listening ports, neighbours and all system settings.
 */
final class Snap {
    static Set<String> a;
    static Set<String> b;
    static String timeA = "";
    static String timeB = "";

    private Snap() {
    }

    static Set<String> take(Activity act) {
        Set<String> st = new TreeSet<>();
        for (String f : new String[]{"/proc/mounts", "/proc/partitions", "/proc/diskstats", "/proc/net/arp", "/proc/net/route"}) {
            String t = Extra.readFile(f, 60000);
            if (t == null) continue;
            for (String l : t.split("\n")) {
                String x = l.trim();
                if (x.isEmpty()) continue;
                if (f.equals("/proc/diskstats")) {
                    // counters change constantly: keep only the device name so a new device shows up, not I/O noise
                    String[] p = x.split("\\s+");
                    if (p.length > 2) x = p[2];
                }
                st.add(f + " | " + x);
            }
        }
        for (String p : new String[]{"/storage", "/mnt", "/mnt/media_rw", "/mnt/runtime/default", "/mnt/user/0", "/sys/block",
                "/dev/block", "/dev/block/vold", "/sys/class/mmc_host", "/sys/bus/mmc/devices", "/sys/bus/usb/devices",
                "/sys/class/scsi_disk", "/sys/class/net"}) {
            try {
                String[] n = new java.io.File(p).list();
                if (n != null) for (String x : n) st.add(p + "/" + x);
            } catch (Throwable ignore) {
            }
        }
        String[] usb = new java.io.File("/sys/bus/usb/devices").list();
        if (usb != null) {
            for (String d : usb) {
                st.add("usb " + d + " | " + Extra.readFile("/sys/bus/usb/devices/" + d + "/idVendor", 10) + ":"
                        + Extra.readFile("/sys/bus/usb/devices/" + d + "/idProduct", 10) + " "
                        + Extra.readFile("/sys/bus/usb/devices/" + d + "/product", 60));
            }
        }
        for (String f : new String[]{"/proc/net/tcp", "/proc/net/tcp6", "/proc/net/udp", "/proc/net/udp6"}) {
            String t = Extra.readFile(f, 400000);
            if (t == null) continue;
            String[] lines = t.split("\n");
            for (int i = 1; i < lines.length; i++) {
                String[] p = lines[i].trim().split("\\s+");
                if (p.length < 8) continue;
                boolean tcp = f.contains("tcp");
                if (tcp && !"0A".equals(p[3])) continue;
                st.add("порт " + f.substring(10) + " " + p[1] + " uid " + p[7]);
            }
        }
        try {
            for (java.net.NetworkInterface ni : java.util.Collections.list(java.net.NetworkInterface.getNetworkInterfaces())) {
                StringBuilder ad = new StringBuilder();
                for (java.net.InetAddress a : java.util.Collections.list(ni.getInetAddresses())) {
                    String h = a.getHostAddress();
                    int pc = h.indexOf('%');
                    if (pc > 0) h = h.substring(0, pc);
                    ad.append(' ').append(h);
                }
                st.add("интерфейс " + ni.getName() + " | " + (ni.isUp() ? "вверх" : "вниз") + ad);
            }
        } catch (Throwable e) {
            st.add("интерфейсы: ошибка " + e.getClass().getSimpleName());
        }
        try {
            android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager) act.getApplicationContext().getSystemService(android.content.Context.WIFI_SERVICE);
            java.lang.reflect.Method m = wm.getClass().getMethod("isWifiApEnabled");
            st.add("точка доступа | " + m.invoke(wm));
        } catch (Throwable e) {
            st.add("точка доступа | состояние недоступно (" + e.getClass().getSimpleName() + ")");
        }
        settings(act, st, "global", Settings.Global.CONTENT_URI);
        settings(act, st, "secure", Settings.Secure.CONTENT_URI);
        settings(act, st, "system", Settings.System.CONTENT_URI);
        return st;
    }

    private static void settings(Activity act, Set<String> st, String ns, Uri uri) {
        ContentResolver cr = act.getContentResolver();
        Cursor c = null;
        try {
            c = cr.query(uri, new String[]{"name", "value"}, null, null, null);
            if (c == null) return;
            while (c.moveToNext()) {
                String v = c.getString(1);
                if (v != null && v.length() > 200) v = v.substring(0, 200) + "…";
                st.add("настройка " + ns + " | " + c.getString(0) + " = " + v);
            }
        } catch (Throwable ignore) {
        } finally {
            if (c != null) c.close();
        }
    }

    private static String now() {
        return new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
    }

    static int takeA(Activity act) {
        a = take(act);
        timeA = now();
        return a.size();
    }

    static int takeB(Activity act) {
        b = take(act);
        timeB = now();
        return b.size();
    }

    static String diff() {
        if (a == null || b == null) return "Сначала сделайте оба снимка: «до» и «после».\n";
        StringBuilder s = new StringBuilder();
        s.append("Снимок A: ").append(timeA).append(" (").append(a.size()).append(" строк), снимок B: ").append(timeB)
                .append(" (").append(b.size()).append(" строк)\n\n");
        int plus = 0;
        int minus = 0;
        s.append("Появилось в B:\n");
        for (String x : b) {
            if (!a.contains(x)) {
                s.append("  + ").append(x).append("\n");
                plus++;
            }
        }
        s.append("\nИсчезло из A:\n");
        for (String x : a) {
            if (!b.contains(x)) {
                s.append("  − ").append(x).append("\n");
                minus++;
            }
        }
        s.append("\nИтого: появилось ").append(plus).append(", исчезло ").append(minus).append("\n");
        return s.toString();
    }
}
