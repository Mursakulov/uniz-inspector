package net.uniz.inspector;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.os.IBinder;
import android.os.RemoteException;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

import video.evs.camera.IEvsCameraV2;

/**
 * Screen 12: probes the system "EVS" (Extended View System) DVR camera service directly over
 * Binder/AIDL, bypassing both the HTTP module (192.168.3.101:7788, which answers truthfully empty
 * for this unit) and the ordinary filesystem (which a non-system app can't see the DVR's actual
 * storage through at all on this firmware — a full scan of every reachable storage root found
 * nothing, because com.chinatsp.dvrcamera reads its "builtin" files through this privileged
 * service, not through java.io.File).
 * <p>
 * The service is called video.evs.camera.DvrCameraService and the factory app binds to it with a
 * plain implicit Intent (see EvsCameraBase.bindAIDLService/getExplicitIntent, read from the
 * decompiled factory APK) — no permission check visible anywhere in the CLIENT code. Whether
 * Android actually lets a third-party app bind to it depends entirely on whether the service's own
 * manifest entry (which we don't have — it isn't in any of the APKs sent to Claude) declares an
 * android:permission requiring a platform signature. That is not knowable by reading code we don't
 * have; it is knowable by just trying it here and seeing whether bindService() throws
 * SecurityException, returns false, or actually connects.
 * <p>
 * IEvsCameraV2/IEvsCameraCallback in this project are copied byte-for-byte from the decompiled
 * factory APK (package video.evs.camera, matching DESCRIPTOR strings) — this is plain AIDL-stub
 * Java, nothing native, so it's exactly reproducible.
 */
public class EvsProbeActivity extends Activity {
    private static final String ACTION_DVR = "video.evs.camera.DvrCameraService";
    // Found by reading the factory source properly this time: the 4-camera "круговой обзор" /
    // CloudEye view the user actually plays back is driven by a COMPLETELY SEPARATE class,
    // video.evs.camera.HDCamera (BuiltinHDCameraManager's own mCamera field), bound to its own
    // service action — not DvrCameraService at all. Same AIDL interface (IEvsCameraV2), different
    // live component behind it, so everything we queried against DvrCameraService (build 29-31)
    // says nothing about where the HD/circular footage's real storage is.
    private static final String ACTION_HD = "video.evs.camera.HDCameraService";

    private TextView log;
    private volatile IBinder boundBinder;
    private boolean bound;
    private String currentAction = ACTION_DVR;

    private final ServiceConnection conn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            boundBinder = binder;
            append("\nonServiceConnected: " + name + "\n");
            queryEverything(binder);
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            append("\nonServiceDisconnected: " + name + "\n");
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView scroll = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 12);
        col.setPadding(pad, Ui.TOP_PAD_PX, pad, pad);
        scroll.addView(col);

        Flow r1 = new Flow(this);
        r1.addView(Ui.button(this, "Назад", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                unbindIfNeeded();
                finish();
            }
        }));
        r1.addView(Ui.button(this, "Привязаться к DvrCameraService (обычная)", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                probe(ACTION_DVR);
            }
        }));
        r1.addView(Ui.button(this, "Привязаться к HDCameraService (круговой/HD)", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                probe(ACTION_HD);
            }
        }));
        col.addView(r1);

        TextView intro = new TextView(this);
        intro.setTextSize(14);
        intro.setText("Пробует привязаться напрямую к системному сервису регистратора и вызвать его методы: "
                + "getStorageRoot(), getSdcardState(), isRecording() и т.д. DvrCameraService — обычная/экстренная/"
                + "ДАС/фото запись (подтверждено: там пусто). HDCameraService — отдельный сервис именно для "
                + "кругового/HD-режима (\"環視\"), который ты реально смотрел — его мы раньше не проверяли.");
        col.addView(intro);

        log = Ui.mono(this, "Выбери, к какому сервису привязаться.");
        log.setTextIsSelectable(true);
        col.addView(log);
        setContentView(scroll);
    }

    @Override
    protected void onDestroy() {
        unbindIfNeeded();
        super.onDestroy();
    }

    private void unbindIfNeeded() {
        if (bound) {
            try {
                unbindService(conn);
            } catch (Throwable ignore) {
            }
            bound = false;
        }
    }

    private void append(String s) {
        log.append(s);
    }

    private void probe(String action) {
        currentAction = action;
        log.setText("");
        unbindIfNeeded();

        Intent implicit = new Intent(action);
        List<ResolveInfo> matches = getPackageManager().queryIntentServices(implicit, 0);
        StringBuilder sb = new StringBuilder();
        sb.append("action = ").append(action).append("\n");
        if (matches == null || matches.isEmpty()) {
            sb.append("queryIntentServices: ничего не нашло для этого action "
                    + "— сервис в системе не зарегистрирован (или не отвечает на implicit Intent).\n");
            log.setText(sb.toString());
            return;
        }
        sb.append("queryIntentServices нашло ").append(matches.size()).append(" компонент(ов):\n");
        for (ResolveInfo ri : matches) {
            sb.append("  ").append(ri.serviceInfo.packageName).append(" / ").append(ri.serviceInfo.name).append("\n");
        }
        log.setText(sb.toString());

        ResolveInfo ri = matches.get(0);
        ComponentName component = new ComponentName(ri.serviceInfo.packageName, ri.serviceInfo.name);
        Intent explicit = new Intent(action);
        explicit.setComponent(component);

        append("\nbindService к " + component + " ...\n");
        try {
            boolean ok = bindService(explicit, conn, Context.BIND_AUTO_CREATE);
            bound = ok;
            append(ok ? "bindService вернул true — ждём onServiceConnected...\n"
                    : "bindService вернул false — сервис не нашёлся или не разрешает привязку.\n");
        } catch (SecurityException se) {
            append("ОТКАЗАНО: SecurityException при bindService — сервис защищён разрешением, "
                    + "которого у стороннего приложения нет: " + se.getMessage() + "\n");
        } catch (Throwable t) {
            append("Другая ошибка при bindService: " + t + "\n");
        }
    }

    private void queryEverything(IBinder binder) {
        IEvsCameraV2 api = IEvsCameraV2.Stub.asInterface(binder);
        if (api == null) {
            append("IEvsCameraV2.Stub.asInterface вернул null\n");
            return;
        }

        // Factory code (EvsCameraBase.onServiceConnected) registers a callback right after
        // connecting, before calling anything else. Mirror that exactly in case the service
        // only finishes initializing (mounts/scans the card) once a callback is attached.
        try {
            api.addEvsCameraCallback(new video.evs.camera.IEvsCameraCallback.Stub() {
                @Override
                public void onEvent(int code, String event) {
                    append("[событие от сервиса] code=" + code + " event=" + event + "\n");
                }
            });
            append("addEvsCameraCallback() — ок\n");
        } catch (Throwable t) {
            append("addEvsCameraCallback() — ошибка: " + t + "\n");
        }

        call("getStorageRoot()", new Call<String>() {
            @Override
            public String run() throws RemoteException {
                return api.getStorageRoot();
            }
        });
        call("getSdcardState()", new Call<Integer>() {
            @Override
            public Integer run() throws RemoteException {
                return api.getSdcardState();
            }
        });

        // IMPORTANT: getSdcardSize/getSdcardUsedAmount use a DIFFERENT enum (EvsConstant.SdcardLocation)
        // than isTypeRecording/getVideoDuration (EvsConstant's plain EVS_TYPE_* constants). Confirmed by
        // reading the factory's own EvsConstant.java:
        //   SdcardLocation: 0=SDCARD(overall card), 1=PHO, 2=EVT, 3=DAS, 4=CAM, 5=NOR  (6=temp, invalid)
        //   EVS_TYPE_*:     0=NOR, 1=EVT, 2=PHO, 3=ADS, 4=SETY_CRS, 5=SETY_LOCK, 6=HDC, 7=SETY_15_15S
        final String[] locationNames = {"SDCARD(общая)", "PHO", "EVT", "DAS", "CAM", "NOR"};
        for (int l = 0; l < locationNames.length; l++) {
            final int loc = l;
            final String name = locationNames[l];
            call("getSdcardSize(" + loc + ") [" + name + "]", new Call<Long>() {
                @Override
                public Long run() throws RemoteException {
                    return api.getSdcardSize(loc);
                }
            });
            call("getSdcardUsedAmount(" + loc + ") [" + name + "]", new Call<Long>() {
                @Override
                public Long run() throws RemoteException {
                    return api.getSdcardUsedAmount(loc);
                }
            });
        }

        final int[] types = {0, 1, 2, 3, 6};
        final String[] typeNames = {"NOR", "EVT", "PHO", "ADS", "HDC(круговой/HD)"};
        for (int t = 0; t < types.length; t++) {
            final int type = types[t];
            final String name = typeNames[t];
            call("isTypeRecording(" + type + ") [" + name + "]", new Call<Boolean>() {
                @Override
                public Boolean run() throws RemoteException {
                    return api.isTypeRecording(type);
                }
            });
        }
        call("getCameraState()", new Call<Integer>() {
            @Override
            public Integer run() throws RemoteException {
                return api.getCameraState();
            }
        });
        call("isRecording()", new Call<Boolean>() {
            @Override
            public Boolean run() throws RemoteException {
                return api.isRecording();
            }
        });
        call("getVideoDuration(0) [NOR]", new Call<Integer>() {
            @Override
            public Integer run() throws RemoteException {
                return api.getVideoDuration(0);
            }
        });
        call("getPreviewMode()", new Call<Integer>() {
            @Override
            public Integer run() throws RemoteException {
                return api.getPreviewMode();
            }
        });
    }

    private interface Call<T> {
        T run() throws RemoteException;
    }

    private <T> void call(String label, Call<T> c) {
        try {
            T result = c.run();
            append(label + " = " + result + "\n");
        } catch (SecurityException se) {
            append(label + " — ОТКАЗАНО (SecurityException): " + se.getMessage() + "\n");
        } catch (Throwable t) {
            append(label + " — ошибка: " + t + "\n");
        }
    }
}
