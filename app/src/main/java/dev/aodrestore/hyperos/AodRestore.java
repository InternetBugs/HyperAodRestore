package dev.aodrestore.hyperos;

import android.os.Handler;
import android.os.PowerManager;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;

public final class AodRestore implements IXposedHookLoadPackage {
    private static final String TAG = "HyperAodRestore";
    private static final String SYSTEM_UI = "com.android.systemui";
    private static final String HOST = "com.android.keyguard.injector.DozeServiceHostInjector";

    @Override
    public void handleLoadPackage(LoadPackageParam app) {
        if (!SYSTEM_UI.equals(app.packageName) || !SYSTEM_UI.equals(app.processName)) {
            return;
        }
        try {
            Class<?> host = app.classLoader.loadClass(HOST);
            Class<?> callback = app.classLoader.loadClass(HOST + "$initialize$2");
            Field owner = callback.getDeclaredField("this$0");
            if (owner.getType() != host) {
                Log.w(TAG, "Unsupported lock screen callback");
                return;
            }
            owner.setAccessible(true);
            Method changed = callback.getDeclaredMethod("onKeyguardOccludedChanged", boolean.class);
            XposedBridge.hookMethod(changed, new OcclusionHook(host, owner));
            Log.i(TAG, "Watching lock screen occlusion");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            Log.e(TAG, "Incompatible SystemUI, hook skipped", error);
        }
    }

    private static final class OcclusionHook extends XC_MethodHook {
        private final Field owner;
        private final Field handler;
        private final Field power;
        private final Field occluded;
        private final Field started;
        private final Field interactive;
        private final Field showing;
        private final Field bouncer;
        private final Field powerSave;
        private final Field fullAod;
        private final Method isAodShow;
        private final Method isFullAodEnabled;
        private final Method recalculate;
        private final Method sendCommand;

        OcclusionHook(Class<?> host, Field owner) throws ReflectiveOperationException {
            this.owner = owner;
            handler = host.getField("mHandler");
            power = host.getField("mPowerManager");
            occluded = host.getField("mKeyguardOccluded");
            started = host.getField("mAodStarted");
            interactive = host.getField("mDeviceInteractive");
            showing = host.getField("mKeyguardShowing");
            bouncer = host.getField("mKeyguardBouncerShowing");
            powerSave = host.getField("mIsSuperSaveOpen");
            fullAod = host.getField("mScreenOffNeedFullAodAnim");
            isAodShow = host.getMethod("isAodShow");
            isFullAodEnabled = host.getMethod("isCurrentScreenFullAodEnabled");
            recalculate = host.getMethod("updateScreenOffNeedFullAodAnimStateInternal");
            sendCommand = host.getMethod("sendCommand", int.class, String.class);
        }

        @Override
        protected void beforeHookedMethod(MethodHookParam param) throws IllegalAccessException {
            if ((boolean) param.args[0]) {
                return;
            }
            Object host = owner.get(param.thisObject);
            // Capture the old value before HyperOS overwrites it. Repeated false events are common.
            if (occluded.getBoolean(host) && started.getBoolean(host) && !interactive.getBoolean(host)) {
                param.setObjectExtra(TAG, host);
            }
        }

        @Override
        protected void afterHookedMethod(MethodHookParam param) throws IllegalAccessException {
            Object host = param.getObjectExtra(TAG);
            if (host != null && !param.hasThrowable()) {
                // Let all keyguard observers finish processing this transition first.
                Handler queue = (Handler) handler.get(host);
                queue.post(() -> restoreIfEligible(host));
            }
        }

        private void restoreIfEligible(Object host) {
            try {
                if (!started.getBoolean(host) || interactive.getBoolean(host)
                        || ((PowerManager) power.get(host)).isInteractive()
                        || occluded.getBoolean(host) || !showing.getBoolean(host)
                        || bouncer.getBoolean(host) || powerSave.getBoolean(host)
                        || !(boolean) isAodShow.invoke(host) || !(boolean) isFullAodEnabled.invoke(host)) {
                    Log.d(TAG, "Skipped restore after lock screen state changed");
                    return;
                }

                recalculate.invoke(host);
                if (fullAod.getBoolean(host)) {
                    sendCommand.invoke(host, 1, "full_aod");
                    Log.i(TAG, "Requested full AOD after occlusion cleared");
                } else {
                    Log.d(TAG, "HyperOS kept the standard AOD style");
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                Log.e(TAG, "Could not restore AOD", error);
            }
        }
    }
}
