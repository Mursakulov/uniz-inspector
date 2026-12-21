package net.uniz.dvrtest;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ResolveInfo;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.List;

/**
 * UNI-Z DVR Test, 2026-12-21 (вечер): третий, независимый путь к файлам регистратора/камеры —
 * без HTTP (getFileList на 192.168.3.101 сломан и в заводском приложении тоже) и без root.
 * <p>
 * Источник идеи — декомпилированные com.chinatsp.dvrcamera: {@code BuiltinCameraManager},
 * {@code BuiltinHDCameraManager} и т.п. вообще не ходят по сети за списком файлов. Они один раз
 * вызывают системный AIDL-сервис ({@code video.evs.camera.DvrCameraService} для обычного
 * регистратора NOR/EVT/PHO/ADS, {@code video.evs.camera.HDCameraService} для круговой 360°-камеры,
 * {@code video.evs.camera.HDBackVisionService} для камеры заднего вида), получают от него голый
 * путь в файловой системе ({@code getStorageRoot()}), а дальше просто делают обычный
 * {@code File.listFiles()} — такой же код, каким мог бы пользоваться и сторонний файловый менеджер.
 * <p>
 * Здесь воспроизведён ровно этот один вызов (getStorageRoot, он же transaction-код 15 в
 * video.evs.camera.IEvsCameraV2) — вручную, через Parcel/IBinder.transact, без копирования чужих
 * .aidl/сгенерированных классов. Если система пустит наш bindService — дальше это обычное чтение
 * файлов, без каких-либо дальнейших привилегированных вызовов.
 */
class EvsBridge {
    private static final String DESCRIPTOR = "video.evs.camera.IEvsCameraV2";
    private static final int TRANSACTION_getStorageRoot = 15;

    static final String ACTION_DVR = "video.evs.camera.DvrCameraService";
    static final String ACTION_HD_360 = "video.evs.camera.HDCameraService";
    static final String ACTION_HD_BACK = "video.evs.camera.HDBackVisionService";

    interface RootCallback {
        void onResult(String root, String error);
    }

    /**
     * Резолвит action в конкретный компонент (как делает сам dvrcamera через
     * queryIntentServices), биндится и вызывает getStorageRoot(). Результат/ошибка приходят в
     * cb асинхронно (onServiceConnected вызывается системой, не сразу).
     */
    static void bindAndGetRoot(final Context ctx, final String action, final RootCallback cb) {
        Intent implicit = new Intent().setAction(action);
        List<ResolveInfo> matches;
        try {
            matches = ctx.getPackageManager().queryIntentServices(implicit, 0);
        } catch (Throwable t) {
            cb.onResult(null, "queryIntentServices: " + t);
            return;
        }
        if (matches == null || matches.isEmpty()) {
            cb.onResult(null, "Сервис не найден (0 совпадений на action=" + action + ") — в системе нет "
                    + "компонента с таким intent-filter, либо он скрыт от сторонних приложений");
            return;
        }
        ResolveInfo ri = matches.get(0);
        ComponentName cn = new ComponentName(ri.serviceInfo.packageName, ri.serviceInfo.name);
        Intent explicit = new Intent(action);
        explicit.setComponent(cn);

        final ServiceConnection[] holder = new ServiceConnection[1];
        ServiceConnection conn = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder binder) {
                String root;
                String err = null;
                try {
                    root = callGetStorageRoot(binder);
                } catch (Throwable t) {
                    root = null;
                    err = t.getClass().getSimpleName() + ": " + t.getMessage();
                }
                try {
                    ctx.unbindService(holder[0]);
                } catch (Throwable ignored) {
                }
                cb.onResult(root, err);
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {
            }
        };
        holder[0] = conn;

        try {
            boolean ok = ctx.bindService(explicit, conn, Context.BIND_AUTO_CREATE);
            if (!ok) {
                cb.onResult(null, "bindService(" + cn.flattenToShortString() + ") вернул false "
                        + "(компонент не существует или не экспортирован)");
            }
            // при ok==true результат придёт позже через onServiceConnected выше
        } catch (SecurityException se) {
            cb.onResult(null, "SecurityException при bindService: " + se.getMessage()
                    + " — сервис требует permission (signature/system), которого у нашего APK нет");
        } catch (Throwable t) {
            cb.onResult(null, t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    private static String callGetStorageRoot(IBinder binder) throws RemoteException {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR);
            binder.transact(TRANSACTION_getStorageRoot, data, reply, 0);
            reply.readException();
            return reply.readString();
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    /**
     * Обычное копирование файла (File.listFiles() уже дал нам реальный java.io.File —
     * дальше это именно файловый, не сетевой путь).
     */
    static void copyFile(File src, File dest, DvrTestClient.Progress progress) throws IOException {
        long total = src.length();
        long written = 0;
        FileInputStream in = null;
        FileOutputStream out = null;
        try {
            in = new FileInputStream(src);
            out = new FileOutputStream(dest);
            byte[] buf = new byte[256 * 1024];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
                written += n;
                if (progress != null) progress.onProgress(written, total);
            }
        } finally {
            if (in != null) try { in.close(); } catch (IOException ignored) { }
            if (out != null) try { out.close(); } catch (IOException ignored) { }
        }
    }
}
