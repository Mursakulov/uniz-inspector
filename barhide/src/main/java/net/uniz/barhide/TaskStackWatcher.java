package net.uniz.barhide;

import android.util.Log;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * Пытается подписаться на тот же самый системный сигнал о смене переднего приложения, которым
 * пользуется сама прошивка (com.chinatsp.custom.car.PageChangeHandler.topAppWindowChanged —
 * вызывается системой через скрытый API ActivityManager.registerTaskStackListener). Если
 * получится — узнаём о смене приложения мгновенно, без всякого опроса, вообще без задержки.
 *
 * Это скрытый (hidden/@SystemApi) API, недоступный напрямую в обычном android.jar — поэтому
 * всё через рефлексию. На обычном приложении (не системном, без sharedUserId) регистрация,
 * скорее всего, упадёт с SecurityException — это ожидаемо и не ошибка: start() вернёт false,
 * и ForegroundWatcherService в этом случае просто продолжает работать через обычный быстрый
 * опрос (см. FOREGROUND_POLL_INTERVAL_MS), как и раньше. Ничего не падает и не роняет сервис.
 */
final class TaskStackWatcher {

    private static final String TAG = "TaskStackWatcher";

    interface Callback {
        void onPossibleForegroundChange();
    }

    private Object activityManagerService;
    private Object listenerProxy;
    private Class<?> listenerInterfaceClass;

    /** @return true, если удалось зарегистрироваться (событийный режим активен). */
    boolean start(Callback callback) {
        try {
            Class<?> amClass = Class.forName("android.app.ActivityManager");
            Method getServiceMethod = amClass.getMethod("getService");
            activityManagerService = getServiceMethod.invoke(null);
            if (activityManagerService == null) {
                Log.w(TAG, "ActivityManager.getService() вернул null");
                return false;
            }

            listenerInterfaceClass = Class.forName("android.app.ITaskStackListener");

            listenerProxy = Proxy.newProxyInstance(
                    listenerInterfaceClass.getClassLoader(),
                    new Class<?>[]{listenerInterfaceClass},
                    (InvocationHandler) (proxy, method, args) -> {
                        // Реагируем на ЛЮБОЙ метод интерфейса (onTaskStackChanged,
                        // onTaskMovedToFront и т.д.) — не важно какой именно, смысл один:
                        // "что-то в стеке задач изменилось, стоит перепроверить передний план".
                        // Ложные срабатывания безвредны (лишняя мгновенная проверка), а вот
                        // пропустить реальную смену приложения — плохо.
                        try {
                            callback.onPossibleForegroundChange();
                        } catch (Exception e) {
                            Log.w(TAG, "callback упал", e);
                        }
                        return defaultReturnValue(method.getReturnType());
                    });

            Method registerMethod = activityManagerService.getClass()
                    .getMethod("registerTaskStackListener", listenerInterfaceClass);
            registerMethod.invoke(activityManagerService, listenerProxy);

            Log.i(TAG, "TaskStackListener зарегистрирован — событийный режим активен, "
                    + "опрос переходит в резервный (редкий) режим");
            return true;
        } catch (Throwable t) {
            // Ожидаемый путь на обычном приложении без системных прав: SecurityException
            // (нет доступа к registerTaskStackListener) или ClassNotFoundException/
            // NoSuchMethodException (API отличается на конкретной сборке Android). В любом
            // случае — не роняем сервис, просто остаёмся на обычном опросе.
            Log.i(TAG, "TaskStackListener недоступен (" + t.getClass().getSimpleName()
                    + ": " + t.getMessage() + ") — остаёмся на обычном опросе");
            activityManagerService = null;
            listenerProxy = null;
            return false;
        }
    }

    void stop() {
        if (activityManagerService != null && listenerProxy != null && listenerInterfaceClass != null) {
            try {
                Method unregisterMethod = activityManagerService.getClass()
                        .getMethod("unregisterTaskStackListener", listenerInterfaceClass);
                unregisterMethod.invoke(activityManagerService, listenerProxy);
            } catch (Exception e) {
                Log.w(TAG, "unregisterTaskStackListener упал (не критично)", e);
            }
        }
    }

    private static Object defaultReturnValue(Class<?> returnType) {
        if (!returnType.isPrimitive() || returnType == void.class) return null;
        if (returnType == boolean.class) return Boolean.FALSE;
        if (returnType == int.class) return 0;
        if (returnType == long.class) return 0L;
        if (returnType == float.class) return 0f;
        if (returnType == double.class) return 0d;
        if (returnType == short.class) return (short) 0;
        if (returnType == byte.class) return (byte) 0;
        if (returnType == char.class) return (char) 0;
        return null;
    }
}
