package net.uniz.inspector;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.ServiceInfo;
import android.os.IBinder;

import java.io.File;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Wide, slow sections of the full report: all exported components, unprotected providers, folder trees, car service. */
final class Deep {
    private Deep() {
    }

    private static String sn(String n, String pkg) {
        if (n == null) return "?";
        if (n.startsWith(pkg + ".")) return n.substring(pkg.length());
        return n;
    }

    private static List<PackageInfo> allSorted(PackageManager pm, int flags) {
        List<PackageInfo> all = pm.getInstalledPackages(flags);
        Collections.sort(all, new Comparator<PackageInfo>() {
            @Override
            public int compare(PackageInfo a, PackageInfo b) {
                return a.packageName.compareTo(b.packageName);
            }
        });
        return all;
    }

    /** Every installed package, only its exported (reachable from outside) components. */
    static void exportedAll(Activity a, StringBuilder s) {
        PackageManager pm = a.getPackageManager();
        int flags = PackageManager.GET_ACTIVITIES | PackageManager.GET_SERVICES | PackageManager.GET_RECEIVERS | PackageManager.GET_PROVIDERS;
        List<PackageInfo> all = allSorted(pm, flags);
        int pk = 0;
        int comps = 0;
        for (PackageInfo pi : all) {
            StringBuilder b = new StringBuilder();
            int n = 0;
            if (pi.activities != null) {
                for (ActivityInfo x : pi.activities) {
                    if (!x.exported) continue;
                    n++;
                    b.append("    окно ").append(sn(x.name, pi.packageName)).append(x.permission != null ? "  право " + x.permission : "").append("\n");
                }
            }
            if (pi.services != null) {
                for (ServiceInfo x : pi.services) {
                    if (!x.exported) continue;
                    n++;
                    b.append("    служба ").append(sn(x.name, pi.packageName)).append(x.permission != null ? "  право " + x.permission : "").append("\n");
                }
            }
            if (pi.receivers != null) {
                for (ActivityInfo x : pi.receivers) {
                    if (!x.exported) continue;
                    n++;
                    b.append("    приёмник ").append(sn(x.name, pi.packageName)).append(x.permission != null ? "  право " + x.permission : "").append("\n");
                }
            }
            if (pi.providers != null) {
                for (ProviderInfo x : pi.providers) {
                    if (!x.exported) continue;
                    n++;
                    b.append("    провайдер ").append(x.authority).append(" (").append(sn(x.name, pi.packageName)).append(")  чтение ")
                            .append(x.readPermission).append(", запись ").append(x.writePermission).append("\n");
                }
            }
            if (n == 0) continue;
            pk++;
            comps += n;
            ApplicationInfo ai = pi.applicationInfo;
            s.append("▶ ").append(pi.packageName).append("  uid ").append(ai.uid).append(pi.sharedUserId != null ? ", sharedUserId " + pi.sharedUserId : "")
                    .append((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0 ? ", системное" : ", пользовательское")
                    .append("  (открытых: ").append(n).append(")\n").append(b);
        }
        s.append("\nПакетов с открытыми компонентами: ").append(pk).append(" из ").append(all.size()).append(", компонентов: ").append(comps).append("\n");
    }

    /** Providers anyone can read (exported, no read permission): compact list without querying them. */
    static void openProviders(Activity a, StringBuilder s) {
        PackageManager pm = a.getPackageManager();
        int n = 0;
        for (PackageInfo pi : allSorted(pm, PackageManager.GET_PROVIDERS)) {
            if (pi.providers == null) continue;
            for (ProviderInfo p : pi.providers) {
                if (!p.exported || p.readPermission != null) continue;
                n++;
                s.append("  ").append(p.authority).append("  (").append(pi.packageName).append(")  запись ").append(p.writePermission)
                        .append(p.grantUriPermissions ? ", grantUri" : "").append("\n");
            }
        }
        s.append("Всего: ").append(n).append("\n");
    }

    // ---------------------------------------------------------------- folder trees

    private static void tree(StringBuilder s, File d, int level, int maxLevel, int[] budget) {
        String[] kids;
        try {
            kids = d.list();
        } catch (Throwable t) {
            kids = null;
        }
        if (kids == null) {
            return;
        }
        Arrays.sort(kids);
        int shown = 0;
        for (String k : kids) {
            if (budget[0]-- <= 0) return;
            if (shown++ >= 80) {
                for (int i = 0; i < level; i++) s.append("  ");
                s.append("  … ещё ").append(kids.length - 80).append("\n");
                return;
            }
            File c = new File(d, k);
            for (int i = 0; i < level; i++) s.append("  ");
            if (c.isDirectory()) {
                String[] sub = null;
                try {
                    sub = c.list();
                } catch (Throwable ignore) {
                }
                s.append("  ").append(k).append("/").append(sub == null ? "  (закрыта)" : "  (" + sub.length + ")").append("\n");
                if (sub != null && level + 1 < maxLevel) tree(s, c, level + 1, maxLevel, budget);
            } else {
                s.append("  ").append(k).append("  ").append(Finder.fmtSize(c.length())).append("\n");
            }
        }
    }

    static void trees(StringBuilder s) {
        Object[][] roots = {{"/storage", 3}, {"/mnt", 3}, {"/mnt/media_rw", 3}, {"/mnt/vendor", 3}, {"/sdcard", 3},
                {"/storage/emulated/0", 3}, {"/oem", 2}, {"/system/media", 2}, {"/cache", 2}, {"/data/local", 2}, {"/data/media", 2},
                {"/sys/class/mmc_host", 3}, {"/sys/bus/mmc", 3}};
        for (Object[] r : roots) {
            File d = new File((String) r[0]);
            s.append("\n").append(r[0]).append(": ");
            String[] top = d.list();
            if (top == null) {
                s.append(d.exists() ? "содержимое недоступно\n" : "нет\n");
                continue;
            }
            s.append(top.length).append(" эл.\n");
            tree(s, d, 0, (Integer) r[1], new int[]{1500});
        }
    }

    // ---------------------------------------------------------------- vehicle service (android.car)

    static void car(final Activity a, StringBuilder s) {
        s.append(Finder.timed(new Callable<String>() {
            @Override
            public String call() throws Exception {
                return carImpl(a);
            }
        }, 25)).append("\n");
    }

    private static Object invoke(Object o, String m, Class<?>[] types, Object... args) throws Exception {
        Method me = o.getClass().getMethod(m, types);
        return me.invoke(o, args);
    }

    private static String carImpl(Activity a) throws Exception {
        StringBuilder s = new StringBuilder();
        Class<?> carC;
        try {
            carC = Class.forName("android.car.Car");
            s.append("Класс android.car.Car виден приложению.\n");
        } catch (Throwable t) {
            File jar = new File("/system/framework/android.car.jar");
            s.append("android.car.Car не виден приложению (").append(t.getClass().getSimpleName()).append("); android.car.jar существует ")
                    .append(jar.exists()).append(", читается ").append(jar.canRead()).append("\n");
            dalvik.system.PathClassLoader pcl = new dalvik.system.PathClassLoader(jar.getPath(), ClassLoader.getSystemClassLoader());
            carC = Class.forName("android.car.Car", true, pcl);
            s.append("Загружен из jar напрямую.\n");
        }
        final CountDownLatch latch = new CountDownLatch(1);
        ServiceConnection sc = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder service) {
                latch.countDown();
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {
            }
        };
        Object car;
        try {
            car = carC.getMethod("createCar", Context.class, ServiceConnection.class).invoke(null, a.getApplicationContext(), sc);
            carC.getMethod("connect").invoke(car);
        } catch (NoSuchMethodException e) {
            car = carC.getMethod("createCar", Context.class).invoke(null, a.getApplicationContext());
            latch.countDown();
        }
        boolean ok = latch.await(8, TimeUnit.SECONDS);
        s.append("Подключение к car_service: ").append(ok ? "есть" : "не подключилось за 8 с").append("\n");
        if (!ok) return s.toString();
        try {
            String[] names = {"property", "info", "sensor", "hvac", "audio", "cabin", "diagnostic", "vendor_extension", "power",
                    "app_focus", "car_navigation_service", "instrument_cluster", "cluster_render", "car_cluster", "projection",
                    "car_usb_handling", "car_media", "radio", "vehicle_map_service", "storage_monitoring"};
            s.append("Менеджеры, которые отдаёт car_service: ");
            for (String n : names) {
                try {
                    Object m = carC.getMethod("getCarManager", String.class).invoke(car, n);
                    if (m != null) s.append(n).append("(").append(m.getClass().getSimpleName()).append(") ");
                } catch (Throwable ignore) {
                }
            }
            s.append("\n");
            Object info = carC.getMethod("getCarManager", String.class).invoke(car, "info");
            if (info != null) {
                for (String g : new String[]{"getManufacturer", "getModel", "getModelYear", "getFuelCapacity", "getEvBatteryCapacity",
                        "getFuelTypes", "getEvConnectorTypes", "getDriverSeat"}) {
                    try {
                        Object v = info.getClass().getMethod(g).invoke(info);
                        if (v instanceof int[]) v = Arrays.toString((int[]) v);
                        s.append("  info.").append(g).append(" = ").append(v).append("\n");
                    } catch (Throwable t) {
                        Throwable r = t.getCause() != null ? t.getCause() : t;
                        s.append("  info.").append(g).append(": ").append(r.getClass().getSimpleName()).append("\n");
                    }
                }
            }
            Object mgr = carC.getMethod("getCarManager", String.class).invoke(car, "property");
            if (mgr == null) {
                s.append("Менеджер свойств (property) не выдан.\n");
            } else {
                Object cfgs = mgr.getClass().getMethod("getPropertyList").invoke(mgr);
                List<?> list = (List<?>) cfgs;
                s.append("Свойств автомобиля: ").append(list.size()).append("\n");
                List<String> lines = new ArrayList<>();
                for (Object cfg : list) {
                    int id = (Integer) cfg.getClass().getMethod("getPropertyId").invoke(cfg);
                    int[] areas = (int[]) cfg.getClass().getMethod("getAreaIds").invoke(cfg);
                    Class<?> type = (Class<?>) cfg.getClass().getMethod("getPropertyType").invoke(cfg);
                    StringBuilder l = new StringBuilder();
                    l.append(String.format(java.util.Locale.US, "  0x%08x (%d) тип %s зоны %s", id, id, type.getSimpleName(), Arrays.toString(areas)));
                    boolean vin = id == 286261504;
                    if (vin) {
                        l.append("  значение: <скрыто: личный идентификатор>");
                    } else {
                        int cnt = 0;
                        for (int area : areas) {
                            if (cnt++ >= 3) break;
                            try {
                                Object cv = mgr.getClass().getMethod("getProperty", Class.class, int.class, int.class).invoke(mgr, type, id, area);
                                Object val = cv == null ? null : cv.getClass().getMethod("getValue").invoke(cv);
                                String vs = String.valueOf(val);
                                if (vs.length() > 60) vs = vs.substring(0, 60) + "…";
                                l.append("  [зона ").append(area).append("]=").append(vs);
                            } catch (Throwable t) {
                                Throwable r = t.getCause() != null ? t.getCause() : t;
                                l.append("  [зона ").append(area).append("] ").append(r.getClass().getSimpleName());
                                break;
                            }
                        }
                    }
                    lines.add(l.toString());
                }
                for (String l : lines) s.append(l).append("\n");
            }
        } finally {
            try {
                carC.getMethod("disconnect").invoke(car);
            } catch (Throwable ignore) {
            }
        }
        return s.toString();
    }
}
