package video.evs.camera;

import android.os.Binder;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;
import android.os.RemoteException;
import android.view.Surface;
import video.evs.camera.IEvsCameraCallback;

/* loaded from: classes2.dex */
public interface IEvsCameraV2 extends IInterface {
    void addEvsCameraCallback(IEvsCameraCallback iEvsCameraCallback) throws RemoteException;

    boolean delete(String[] strArr) throws RemoteException;

    void doUnMountStorage() throws RemoteException;

    void formatStorage() throws RemoteException;

    boolean getAudioFeature() throws RemoteException;

    int getCameraState() throws RemoteException;

    boolean getGeoFeature() throws RemoteException;

    int getPreviewMode() throws RemoteException;

    long getSdcardSize(int i) throws RemoteException;

    int getSdcardState() throws RemoteException;

    long getSdcardUsedAmount(int i) throws RemoteException;

    int getSecureGeoFeature() throws RemoteException;

    String getStorageRoot() throws RemoteException;

    int getVideoDuration(int i) throws RemoteException;

    boolean isRecording() throws RemoteException;

    boolean isTypeRecording(int i) throws RemoteException;

    void removeEvsCameraCallback(IEvsCameraCallback iEvsCameraCallback) throws RemoteException;

    void setAudioFeature(boolean z) throws RemoteException;

    void setGeoFeature(boolean z) throws RemoteException;

    void setMaxFile(int i, int i2) throws RemoteException;

    void setPreviewMode(int i) throws RemoteException;

    void setPreviewSurface(Surface surface, int i) throws RemoteException;

    void setSecureGeoFeature(int i) throws RemoteException;

    void setVideoDuration(int i, int i2) throws RemoteException;

    void startPreview(int i) throws RemoteException;

    void startRecording(int i, int i2) throws RemoteException;

    void stopPreview(int i) throws RemoteException;

    void stopRecording(int i) throws RemoteException;

    void takeSnapshot(int i, int i2) throws RemoteException;

    public static abstract class Stub extends Binder implements IEvsCameraV2 {
        private static final String DESCRIPTOR = "video.evs.camera.IEvsCameraV2";
        static final int TRANSACTION_addEvsCameraCallback = 20;
        static final int TRANSACTION_delete = 18;
        static final int TRANSACTION_doUnMountStorage = 22;
        static final int TRANSACTION_formatStorage = 19;
        static final int TRANSACTION_getAudioFeature = 24;
        static final int TRANSACTION_getCameraState = 1;
        static final int TRANSACTION_getGeoFeature = 26;
        static final int TRANSACTION_getPreviewMode = 4;
        static final int TRANSACTION_getSdcardSize = 16;
        static final int TRANSACTION_getSdcardState = 14;
        static final int TRANSACTION_getSdcardUsedAmount = 17;
        static final int TRANSACTION_getSecureGeoFeature = 29;
        static final int TRANSACTION_getStorageRoot = 15;
        static final int TRANSACTION_getVideoDuration = 8;
        static final int TRANSACTION_isRecording = 10;
        static final int TRANSACTION_isTypeRecording = 27;
        static final int TRANSACTION_removeEvsCameraCallback = 21;
        static final int TRANSACTION_setAudioFeature = 23;
        static final int TRANSACTION_setGeoFeature = 25;
        static final int TRANSACTION_setMaxFile = 9;
        static final int TRANSACTION_setPreviewMode = 3;
        static final int TRANSACTION_setPreviewSurface = 2;
        static final int TRANSACTION_setSecureGeoFeature = 28;
        static final int TRANSACTION_setVideoDuration = 7;
        static final int TRANSACTION_startPreview = 5;
        static final int TRANSACTION_startRecording = 11;
        static final int TRANSACTION_stopPreview = 6;
        static final int TRANSACTION_stopRecording = 12;
        static final int TRANSACTION_takeSnapshot = 13;

        @Override // android.os.IInterface
        public IBinder asBinder() {
            return this;
        }

        public Stub() {
            attachInterface(this, DESCRIPTOR);
        }

        public static IEvsCameraV2 asInterface(IBinder iBinder) {
            if (iBinder == null) {
                return null;
            }
            IInterface queryLocalInterface = iBinder.queryLocalInterface(DESCRIPTOR);
            if (queryLocalInterface != null && (queryLocalInterface instanceof IEvsCameraV2)) {
                return (IEvsCameraV2) queryLocalInterface;
            }
            return new Proxy(iBinder);
        }

        @Override // android.os.Binder
        public boolean onTransact(int i, Parcel parcel, Parcel parcel2, int i2) throws RemoteException {
            if (i == 1598968902) {
                parcel2.writeString(DESCRIPTOR);
                return true;
            }
            switch (i) {
                case 1:
                    parcel.enforceInterface(DESCRIPTOR);
                    int cameraState = getCameraState();
                    parcel2.writeNoException();
                    parcel2.writeInt(cameraState);
                    return true;
                case 2:
                    parcel.enforceInterface(DESCRIPTOR);
                    setPreviewSurface(parcel.readInt() != 0 ? (Surface) Surface.CREATOR.createFromParcel(parcel) : null, parcel.readInt());
                    parcel2.writeNoException();
                    return true;
                case 3:
                    parcel.enforceInterface(DESCRIPTOR);
                    setPreviewMode(parcel.readInt());
                    parcel2.writeNoException();
                    return true;
                case 4:
                    parcel.enforceInterface(DESCRIPTOR);
                    int previewMode = getPreviewMode();
                    parcel2.writeNoException();
                    parcel2.writeInt(previewMode);
                    return true;
                case 5:
                    parcel.enforceInterface(DESCRIPTOR);
                    startPreview(parcel.readInt());
                    parcel2.writeNoException();
                    return true;
                case 6:
                    parcel.enforceInterface(DESCRIPTOR);
                    stopPreview(parcel.readInt());
                    parcel2.writeNoException();
                    return true;
                case 7:
                    parcel.enforceInterface(DESCRIPTOR);
                    setVideoDuration(parcel.readInt(), parcel.readInt());
                    parcel2.writeNoException();
                    return true;
                case 8:
                    parcel.enforceInterface(DESCRIPTOR);
                    int videoDuration = getVideoDuration(parcel.readInt());
                    parcel2.writeNoException();
                    parcel2.writeInt(videoDuration);
                    return true;
                case 9:
                    parcel.enforceInterface(DESCRIPTOR);
                    setMaxFile(parcel.readInt(), parcel.readInt());
                    parcel2.writeNoException();
                    return true;
                case 10:
                    parcel.enforceInterface(DESCRIPTOR);
                    boolean isRecording = isRecording();
                    parcel2.writeNoException();
                    parcel2.writeInt(isRecording ? 1 : 0);
                    return true;
                case 11:
                    parcel.enforceInterface(DESCRIPTOR);
                    startRecording(parcel.readInt(), parcel.readInt());
                    parcel2.writeNoException();
                    return true;
                case 12:
                    parcel.enforceInterface(DESCRIPTOR);
                    stopRecording(parcel.readInt());
                    parcel2.writeNoException();
                    return true;
                case 13:
                    parcel.enforceInterface(DESCRIPTOR);
                    takeSnapshot(parcel.readInt(), parcel.readInt());
                    parcel2.writeNoException();
                    return true;
                case 14:
                    parcel.enforceInterface(DESCRIPTOR);
                    int sdcardState = getSdcardState();
                    parcel2.writeNoException();
                    parcel2.writeInt(sdcardState);
                    return true;
                case 15:
                    parcel.enforceInterface(DESCRIPTOR);
                    String storageRoot = getStorageRoot();
                    parcel2.writeNoException();
                    parcel2.writeString(storageRoot);
                    return true;
                case 16:
                    parcel.enforceInterface(DESCRIPTOR);
                    long sdcardSize = getSdcardSize(parcel.readInt());
                    parcel2.writeNoException();
                    parcel2.writeLong(sdcardSize);
                    return true;
                case 17:
                    parcel.enforceInterface(DESCRIPTOR);
                    long sdcardUsedAmount = getSdcardUsedAmount(parcel.readInt());
                    parcel2.writeNoException();
                    parcel2.writeLong(sdcardUsedAmount);
                    return true;
                case 18:
                    parcel.enforceInterface(DESCRIPTOR);
                    boolean delete = delete(parcel.createStringArray());
                    parcel2.writeNoException();
                    parcel2.writeInt(delete ? 1 : 0);
                    return true;
                case 19:
                    parcel.enforceInterface(DESCRIPTOR);
                    formatStorage();
                    parcel2.writeNoException();
                    return true;
                case 20:
                    parcel.enforceInterface(DESCRIPTOR);
                    addEvsCameraCallback(IEvsCameraCallback.Stub.asInterface(parcel.readStrongBinder()));
                    parcel2.writeNoException();
                    return true;
                case 21:
                    parcel.enforceInterface(DESCRIPTOR);
                    removeEvsCameraCallback(IEvsCameraCallback.Stub.asInterface(parcel.readStrongBinder()));
                    parcel2.writeNoException();
                    return true;
                case 22:
                    parcel.enforceInterface(DESCRIPTOR);
                    doUnMountStorage();
                    parcel2.writeNoException();
                    return true;
                case 23:
                    parcel.enforceInterface(DESCRIPTOR);
                    setAudioFeature(parcel.readInt() != 0);
                    parcel2.writeNoException();
                    return true;
                case 24:
                    parcel.enforceInterface(DESCRIPTOR);
                    boolean audioFeature = getAudioFeature();
                    parcel2.writeNoException();
                    parcel2.writeInt(audioFeature ? 1 : 0);
                    return true;
                case 25:
                    parcel.enforceInterface(DESCRIPTOR);
                    setGeoFeature(parcel.readInt() != 0);
                    parcel2.writeNoException();
                    return true;
                case 26:
                    parcel.enforceInterface(DESCRIPTOR);
                    boolean geoFeature = getGeoFeature();
                    parcel2.writeNoException();
                    parcel2.writeInt(geoFeature ? 1 : 0);
                    return true;
                case 27:
                    parcel.enforceInterface(DESCRIPTOR);
                    boolean isTypeRecording = isTypeRecording(parcel.readInt());
                    parcel2.writeNoException();
                    parcel2.writeInt(isTypeRecording ? 1 : 0);
                    return true;
                case 28:
                    parcel.enforceInterface(DESCRIPTOR);
                    setSecureGeoFeature(parcel.readInt());
                    parcel2.writeNoException();
                    return true;
                case 29:
                    parcel.enforceInterface(DESCRIPTOR);
                    int secureGeoFeature = getSecureGeoFeature();
                    parcel2.writeNoException();
                    parcel2.writeInt(secureGeoFeature);
                    return true;
                default:
                    return super.onTransact(i, parcel, parcel2, i2);
            }
        }

        private static class Proxy implements IEvsCameraV2 {
            private IBinder mRemote;

            public String getInterfaceDescriptor() {
                return Stub.DESCRIPTOR;
            }

            Proxy(IBinder iBinder) {
                this.mRemote = iBinder;
            }

            @Override // android.os.IInterface
            public IBinder asBinder() {
                return this.mRemote;
            }

            @Override // video.evs.camera.IEvsCameraV2
            public int getCameraState() throws RemoteException {
                Parcel obtain = Parcel.obtain();
                Parcel obtain2 = Parcel.obtain();
                try {
                    obtain.writeInterfaceToken(Stub.DESCRIPTOR);
                    this.mRemote.transact(1, obtain, obtain2, 0);
                    obtain2.readException();
                    return obtain2.readInt();
                } finally {
                    obtain2.recycle();
                    obtain.recycle();
                }
            }

            @Override // video.evs.camera.IEvsCameraV2
            public void setPreviewSurface(Surface surface, int i) throws RemoteException {
                Parcel obtain = Parcel.obtain();
                Parcel obtain2 = Parcel.obtain();
                try {
                    obtain.writeInterfaceToken(Stub.DESCRIPTOR);
                    if (surface != null) {
                        obtain.writeInt(1);
                        surface.writeToParcel(obtain, 0);
                    } else {
                        obtain.writeInt(0);
                    }
                    obtain.writeInt(i);
                    this.mRemote.transact(2, obtain, obtain2, 0);
                    obtain2.readException();
                } finally {
                    obtain2.recycle();
                    obtain.recycle();
                }
            }

            @Override // video.evs.camera.IEvsCameraV2
            public void setPreviewMode(int i) throws RemoteException {
                Parcel obtain = Parcel.obtain();
                Parcel obtain2 = Parcel.obtain();
                try {
                    obtain.writeInterfaceToken(Stub.DESCRIPTOR);
                    obtain.writeInt(i);
                    this.mRemote.transact(3, obtain, obtain2, 0);
                    obtain2.readException();
                } finally {
                    obtain2.recycle();
                    obtain.recycle();
                }
            }

            @Override // video.evs.camera.IEvsCameraV2
            public int getPreviewMode() throws RemoteException {
                Parcel obtain = Parcel.obtain();
                Parcel obtain2 = Parcel.obtain();
                try {
                    obtain.writeInterfaceToken(Stub.DESCRIPTOR);
                    this.mRemote.transact(4, obtain, obtain2, 0);
                    obtain2.readException();
                    return obtain2.readInt();
                } finally {
                    obtain2.recycle();
                    obtain.recycle();
                }
            }

            @Override // video.evs.camera.IEvsCameraV2
            public void startPreview(int i) throws RemoteException {
                Parcel obtain = Parcel.obtain();
                Parcel obtain2 = Parcel.obtain();
                try {
                    obtain.writeInterfaceToken(Stub.DESCRIPTOR);
                    obtain.writeInt(i);
                    this.mRemote.transact(5, obtain, obtain2, 0);
                    obtain2.readException();
                } finally {
                    obtain2.recycle();
                    obtain.recycle();
                }
            }

            @Override // video.evs.camera.IEvsCameraV2
            public void stopPreview(int i) throws RemoteException {
                Parcel obtain = Parcel.obtain();
                Parcel obtain2 = Parcel.obtain();
                try {
                    obtain.writeInterfaceToken(Stub.DESCRIPTOR);
                    obtain.writeInt(i);
                    this.mRemote.transact(6, obtain, obtain2, 0);
                    obtain2.readException();
                } finally {
                    obtain2.recycle();
                    obtain.recycle();
                }
            }

            @Override // video.evs.camera.IEvsCameraV2
            public void setVideoDuration(int i, int i2) throws RemoteException {
                Parcel obtain = Parcel.obtain();
                Parcel obtain2 = Parcel.obtain();
                try {
                    obtain.writeInterfaceToken(Stub.DESCRIPTOR);
                    obtain.writeInt(i);
                    obtain.writeInt(i2);
                    this.mRemote.transact(7, obtain, obtain2, 0);
                    obtain2.readException();
                } finally {
                    obtain2.recycle();
                    obtain.recycle();
                }
            }

            @Override // video.evs.camera.IEvsCameraV2
            public int getVideoDuration(int i) throws RemoteException {
                Parcel obtain = Parcel.obtain();
                Parcel obtain2 = Parcel.obtain();
                try {
                    obtain.writeInterfaceToken(Stub.DESCRIPTOR);
                    obtain.writeInt(i);
                    this.mRemote.transact(8, obtain, obtain2, 0);
                    obtain2.readException();
                    return obtain2.readInt();
                } finally {
                    obtain2.recycle();
                    obtain.recycle();
                }
            }

            @Override // video.evs.camera.IEvsCameraV2
            public void setMaxFile(int i, int i2) throws RemoteException {
                Parcel obtain = Parcel.obtain();
                Parcel obtain2 = Parcel.obtain();
                try {
                    obtain.writeInterfaceToken(Stub.DESCRIPTOR);
                    obtain.writeInt(i);
                    obtain.writeInt(i2);
                    this.mRemote.transact(9, obtain, obtain2, 0);
                    obtain2.readException();
                } finally {
                    obtain2.recycle();
                    obtain.recycle();
                }
            }

            @Override // video.evs.camera.IEvsCameraV2
            public boolean isRecording() throws RemoteException {
                Parcel obtain = Parcel.obtain();
                Parcel obtain2 = Parcel.obtain();
                try {
                    obtain.writeInterfaceToken(Stub.DESCRIPTOR);
                    this.mRemote.transact(10, obtain, obtain2, 0);
                    obtain2.readException();
                    return obtain2.readInt() != 0;
                } finally {
                    obtain2.recycle();
                    obtain.recycle();
                }
            }

            @Override // video.evs.camera.IEvsCameraV2
            public void startRecording(int i, int i2) throws RemoteException {
                Parcel obtain = Parcel.obtain();
                Parcel obtain2 = Parcel.obtain();
                try {
                    obtain.writeInterfaceToken(Stub.DESCRIPTOR);
                    obtain.writeInt(i);
                    obtain.writeInt(i2);
                    this.mRemote.transact(11, obtain, obtain2, 0);
                    obtain2.readException();
                } finally {
                    obtain2.recycle();
                    obtain.recycle();
                }
            }

            @Override // video.evs.camera.IEvsCameraV2
            public void stopRecording(int i) throws RemoteException {
                Parcel obtain = Parcel.obtain();
                Parcel obtain2 = Parcel.obtain();
                try {
                    obtain.writeInterfaceToken(Stub.DESCRIPTOR);
                    obtain.writeInt(i);
                    this.mRemote.transact(12, obtain, obtain2, 0);
                    obtain2.readException();
                } finally {
                    obtain2.recycle();
                    obtain.recycle();
                }
            }

            @Override // video.evs.camera.IEvsCameraV2
            public void takeSnapshot(int i, int i2) throws RemoteException {
                Parcel obtain = Parcel.obtain();
                Parcel obtain2 = Parcel.obtain();
                try {
                    obtain.writeInterfaceToken(Stub.DESCRIPTOR);
                    obtain.writeInt(i);
                    obtain.writeInt(i2);
                    this.mRemote.transact(13, obtain, obtain2, 0);
                    obtain2.readException();
                } finally {
                    obtain2.recycle();
                    obtain.recycle();
                }
            }

            @Override // video.evs.camera.IEvsCameraV2
            public int getSdcardState() throws RemoteException {
                Parcel obtain = Parcel.obtain();
                Parcel obtain2 = Parcel.obtain();
                try {
                    obtain.writeInterfaceToken(Stub.DESCRIPTOR);
                    this.mRemote.transact(14, obtain, obtain2, 0);
                    obtain2.readException();
                    return obtain2.readInt();
                } finally {
                    obtain2.recycle();
                    obtain.recycle();
                }
            }

            @Override // video.evs.camera.IEvsCameraV2
            public String getStorageRoot() throws RemoteException {
                Parcel obtain = Parcel.obtain();
                Parcel obtain2 = Parcel.obtain();
                try {
                    obtain.writeInterfaceToken(Stub.DESCRIPTOR);
                    this.mRemote.transact(15, obtain, obtain2, 0);
                    obtain2.readException();
                    return obtain2.readString();
                } finally {
                    obtain2.recycle();
                    obtain.recycle();
                }
            }

            @Override // video.evs.camera.IEvsCameraV2
            public long getSdcardSize(int i) throws RemoteException {
                Parcel obtain = Parcel.obtain();
                Parcel obtain2 = Parcel.obtain();
                try {
                    obtain.writeInterfaceToken(Stub.DESCRIPTOR);
                    obtain.writeInt(i);
                    this.mRemote.transact(16, obtain, obtain2, 0);
                    obtain2.readException();
                    return obtain2.readLong();
                } finally {
                    obtain2.recycle();
                    obtain.recycle();
                }
            }

            @Override // video.evs.camera.IEvsCameraV2
            public long getSdcardUsedAmount(int i) throws RemoteException {
                Parcel obtain = Parcel.obtain();
                Parcel obtain2 = Parcel.obtain();
                try {
                    obtain.writeInterfaceToken(Stub.DESCRIPTOR);
                    obtain.writeInt(i);
                    this.mRemote.transact(17, obtain, obtain2, 0);
                    obtain2.readException();
                    return obtain2.readLong();
                } finally {
                    obtain2.recycle();
                    obtain.recycle();
                }
            }

            @Override // video.evs.camera.IEvsCameraV2
            public boolean delete(String[] strArr) throws RemoteException {
                Parcel obtain = Parcel.obtain();
                Parcel obtain2 = Parcel.obtain();
                try {
                    obtain.writeInterfaceToken(Stub.DESCRIPTOR);
                    obtain.writeStringArray(strArr);
                    this.mRemote.transact(18, obtain, obtain2, 0);
                    obtain2.readException();
                    return obtain2.readInt() != 0;
                } finally {
                    obtain2.recycle();
                    obtain.recycle();
                }
            }

            @Override // video.evs.camera.IEvsCameraV2
            public void formatStorage() throws RemoteException {
                Parcel obtain = Parcel.obtain();
                Parcel obtain2 = Parcel.obtain();
                try {
                    obtain.writeInterfaceToken(Stub.DESCRIPTOR);
                    this.mRemote.transact(19, obtain, obtain2, 0);
                    obtain2.readException();
                } finally {
                    obtain2.recycle();
                    obtain.recycle();
                }
            }

            @Override // video.evs.camera.IEvsCameraV2
            public void addEvsCameraCallback(IEvsCameraCallback iEvsCameraCallback) throws RemoteException {
                Parcel obtain = Parcel.obtain();
                Parcel obtain2 = Parcel.obtain();
                try {
                    obtain.writeInterfaceToken(Stub.DESCRIPTOR);
                    obtain.writeStrongBinder(iEvsCameraCallback != null ? iEvsCameraCallback.asBinder() : null);
                    this.mRemote.transact(20, obtain, obtain2, 0);
                    obtain2.readException();
                } finally {
                    obtain2.recycle();
                    obtain.recycle();
                }
            }

            @Override // video.evs.camera.IEvsCameraV2
            public void removeEvsCameraCallback(IEvsCameraCallback iEvsCameraCallback) throws RemoteException {
                Parcel obtain = Parcel.obtain();
                Parcel obtain2 = Parcel.obtain();
                try {
                    obtain.writeInterfaceToken(Stub.DESCRIPTOR);
                    obtain.writeStrongBinder(iEvsCameraCallback != null ? iEvsCameraCallback.asBinder() : null);
                    this.mRemote.transact(21, obtain, obtain2, 0);
                    obtain2.readException();
                } finally {
                    obtain2.recycle();
                    obtain.recycle();
                }
            }

            @Override // video.evs.camera.IEvsCameraV2
            public void doUnMountStorage() throws RemoteException {
                Parcel obtain = Parcel.obtain();
                Parcel obtain2 = Parcel.obtain();
                try {
                    obtain.writeInterfaceToken(Stub.DESCRIPTOR);
                    this.mRemote.transact(22, obtain, obtain2, 0);
                    obtain2.readException();
                } finally {
                    obtain2.recycle();
                    obtain.recycle();
                }
            }

            @Override // video.evs.camera.IEvsCameraV2
            public void setAudioFeature(boolean z) throws RemoteException {
                Parcel obtain = Parcel.obtain();
                Parcel obtain2 = Parcel.obtain();
                try {
                    obtain.writeInterfaceToken(Stub.DESCRIPTOR);
                    obtain.writeInt(z ? 1 : 0);
                    this.mRemote.transact(23, obtain, obtain2, 0);
                    obtain2.readException();
                } finally {
                    obtain2.recycle();
                    obtain.recycle();
                }
            }

            @Override // video.evs.camera.IEvsCameraV2
            public boolean getAudioFeature() throws RemoteException {
                Parcel obtain = Parcel.obtain();
                Parcel obtain2 = Parcel.obtain();
                try {
                    obtain.writeInterfaceToken(Stub.DESCRIPTOR);
                    this.mRemote.transact(24, obtain, obtain2, 0);
                    obtain2.readException();
                    return obtain2.readInt() != 0;
                } finally {
                    obtain2.recycle();
                    obtain.recycle();
                }
            }

            @Override // video.evs.camera.IEvsCameraV2
            public void setGeoFeature(boolean z) throws RemoteException {
                Parcel obtain = Parcel.obtain();
                Parcel obtain2 = Parcel.obtain();
                try {
                    obtain.writeInterfaceToken(Stub.DESCRIPTOR);
                    obtain.writeInt(z ? 1 : 0);
                    this.mRemote.transact(25, obtain, obtain2, 0);
                    obtain2.readException();
                } finally {
                    obtain2.recycle();
                    obtain.recycle();
                }
            }

            @Override // video.evs.camera.IEvsCameraV2
            public boolean getGeoFeature() throws RemoteException {
                Parcel obtain = Parcel.obtain();
                Parcel obtain2 = Parcel.obtain();
                try {
                    obtain.writeInterfaceToken(Stub.DESCRIPTOR);
                    this.mRemote.transact(26, obtain, obtain2, 0);
                    obtain2.readException();
                    return obtain2.readInt() != 0;
                } finally {
                    obtain2.recycle();
                    obtain.recycle();
                }
            }

            @Override // video.evs.camera.IEvsCameraV2
            public boolean isTypeRecording(int i) throws RemoteException {
                Parcel obtain = Parcel.obtain();
                Parcel obtain2 = Parcel.obtain();
                try {
                    obtain.writeInterfaceToken(Stub.DESCRIPTOR);
                    obtain.writeInt(i);
                    this.mRemote.transact(27, obtain, obtain2, 0);
                    obtain2.readException();
                    return obtain2.readInt() != 0;
                } finally {
                    obtain2.recycle();
                    obtain.recycle();
                }
            }

            @Override // video.evs.camera.IEvsCameraV2
            public void setSecureGeoFeature(int i) throws RemoteException {
                Parcel obtain = Parcel.obtain();
                Parcel obtain2 = Parcel.obtain();
                try {
                    obtain.writeInterfaceToken(Stub.DESCRIPTOR);
                    obtain.writeInt(i);
                    this.mRemote.transact(28, obtain, obtain2, 0);
                    obtain2.readException();
                } finally {
                    obtain2.recycle();
                    obtain.recycle();
                }
            }

            @Override // video.evs.camera.IEvsCameraV2
            public int getSecureGeoFeature() throws RemoteException {
                Parcel obtain = Parcel.obtain();
                Parcel obtain2 = Parcel.obtain();
                try {
                    obtain.writeInterfaceToken(Stub.DESCRIPTOR);
                    this.mRemote.transact(29, obtain, obtain2, 0);
                    obtain2.readException();
                    return obtain2.readInt();
                } finally {
                    obtain2.recycle();
                    obtain.recycle();
                }
            }
        }
    }
}
