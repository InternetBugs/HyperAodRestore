package io.github.internetbugs.HyperAodRestore;

import android.os.Handler;
import android.os.PowerManager;
import android.util.Log;
import android.view.View;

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
    private static final String PANEL = "com.android.keyguard.panel.KeyguardPanelViewController";

    @Override
    public void handleLoadPackage(LoadPackageParam app) {
        if (!SYSTEM_UI.equals(app.packageName) || !SYSTEM_UI.equals(app.processName)) {
            return;
        }
        try {
            Class<?> host = app.classLoader.loadClass(HOST);
            Class<?> panel = app.classLoader.loadClass(PANEL);
            Class<?> callback = app.classLoader.loadClass(PANEL + "$keyguardUpdateMonitorInjectorCallback$1");
            Field owner = callback.getDeclaredField("this$0");
            if (owner.getType() != panel) {
                Log.w(TAG, "Unsupported lock screen callback");
                return;
            }
            owner.setAccessible(true);
            Method changed = callback.getDeclaredMethod("onKeyguardOccludedChanged", boolean.class);
            Class<?> service = app.classLoader.loadClass("com.android.keyguard.doze.MiuiDozeService");
            Class<?> observer = app.classLoader.loadClass(PANEL + "$wakeObserver$1");
            Method start = service.getDeclaredMethod("onDreamingStarted");
            Field serviceHost = service.getField("mDozeServiceHostInjector");
            Method wake = observer.getDeclaredMethod("onStartedWakingUp");
            OcclusionHook hook = new OcclusionHook(host, panel, owner);
            XposedBridge.hookMethod(wake, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    hook.pendingPanel = null;
                    if (hook.transition != null) {
                        hook.transition.finish(true);
                    }
                }
            });
            XposedBridge.hookMethod(start, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) throws IllegalAccessException {
                    Object panel = hook.pendingPanel;
                    if (panel != null && !param.hasThrowable()
                            && serviceHost.get(param.thisObject) == hook.dozeHost.get(panel)) {
                        hook.restoreIfEligible(panel);
                    }
                }
            });
            XposedBridge.hookMethod(changed, hook);
            Log.i(TAG, "Watching lock screen occlusion and full AOD layout");
            hook.installTransitionHooks(host, panel, observer);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            Log.e(TAG, "Incompatible SystemUI, hook skipped", error);
        }
    }

    private static final class OcclusionHook extends XC_MethodHook {
        private static final long OCCLUSION_GRACE_MS = 500;
        // Keyguard and MiuiDozeService dispatch these callbacks on the SystemUI main thread.
        private Object pendingPanel;
        private CoveredSleep transition;
        private final Field owner;
        private final Field dozeHost;
        private final Field panelOccluded;
        private final Field panelInteractive;
        private final Field hasAnimatedToFullAod;
        private final Field depthEnabled;
        private final Field depthInteractor;
        private final Field depthImage;
        private final Field root;
        private final Method applyLayout;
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

        OcclusionHook(Class<?> host, Class<?> panel, Field owner) throws ReflectiveOperationException {
            this.owner = owner;
            dozeHost = panel.getField("dozeServiceHost");
            panelOccluded = panel.getField("keyguardOccluded");
            panelInteractive = panel.getField("interactive");
            hasAnimatedToFullAod = panel.getField("hasAnimatedToFullAod");
            depthEnabled = panel.getField("depthEffectEnable");
            depthInteractor = panel.getField("keyguardDepthInteractor");
            depthImage = depthInteractor.getType().getField("deductedImageView");
            root = panel.getField("keyguardRootView");
            applyLayout = panel.getDeclaredMethod("linkageViewAnim$default",
                    panel, boolean.class, String.class, int.class);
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

        private void installTransitionHooks(Class<?> host, Class<?> panel, Class<?> observer) {
            try {
                Field editor = host.getField("isInEnteringEditorMode");
                Field editBouncer = host.getField("mKeyguardEditBouncer");
                Field pinned = host.getField("mScreenPinningActive");
                Field fade = host.getField("mNeedScreenFade");
                Field linkage = host.getField("mScreenOffNeedLinkageAnim");
                Field shortcut = host.getField("miuiShortcutController");
                Method launching = host.getClassLoader()
                        .loadClass("com.android.keyguard.shortcut.MiuiShortcutController")
                        .getMethod("isOccludedAnimationPlaying");
                Field wakeOwner = observer.getDeclaredField("this$0");
                wakeOwner.setAccessible(true);
                Field controller = panel.getField("miuiBiometricUnlockController");
                Field wallpaperTarget = controller.getType().getField("mIsWallpaperastarget");
                Method setWallpaper = controller.getType().getMethod("setWallpaperAsTarget", boolean.class);
                Method sleep = observer.getDeclaredMethod("onStartedGoingToSleep");

                // Prepare the wallpaper before the camera surface disappears. The
                // normal unocclude callback may arrive hundreds of milliseconds later.
                XposedBridge.hookMethod(sleep, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) throws ReflectiveOperationException {
                        Object owner = wakeOwner.get(param.thisObject);
                        Object target = dozeHost.get(owner);
                        if (transition != null || !panelOccluded.getBoolean(owner) || !occluded.getBoolean(target)
                                || !fullAod.getBoolean(target) || !linkage.getBoolean(target)
                                || started.getBoolean(target) || !canShowFullAod(target)) {
                            return;
                        }
                        Object wallpaper = wallpaperTarget.getBoolean(null) ? null : controller.get(owner);
                        CoveredSleep current = new CoveredSleep(target, wallpaper, setWallpaper);
                        Handler queue = (Handler) handler.get(target);
                        if (queue.postDelayed(current, OCCLUSION_GRACE_MS)) {
                            transition = current;
                            if (wallpaper != null) {
                                setWallpaper.invoke(wallpaper, true);
                            }
                        }
                    }
                });

                // HyperOS checks this flag both when choosing the power policy
                // while awake and when selecting the first frame of the AOD.
                XposedBridge.hookMethod(recalculate, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) throws ReflectiveOperationException {
                        Object target = param.thisObject;
                        if (param.hasThrowable() || !occluded.getBoolean(target) || fullAod.getBoolean(target)
                                || fade.getBoolean(target) || editor.getBoolean(target)
                                || editBouncer.getBoolean(target) || pinned.getBoolean(target)
                                || !canShowFullAod(target) || (boolean) launching.invoke(shortcut.get(target))) {
                            return;
                        }
                        if (interactive.getBoolean(target) || (transition != null && transition.host == target
                                && linkage.getBoolean(target) && !started.getBoolean(target))) {
                            fullAod.setBoolean(target, true);
                        }
                    }
                });
                Log.i(TAG, "Watching full AOD transition policy");
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                Log.w(TAG, "Direct AOD transition unavailable", error);
            }
        }

        private final class CoveredSleep implements Runnable {
            final Object host;
            final Object wallpaper;
            final Method setWallpaper;

            CoveredSleep(Object host, Object wallpaper, Method setWallpaper) {
                this.host = host;
                this.wallpaper = wallpaper;
                this.setWallpaper = setWallpaper;
            }

            @Override
            public void run() {
                if (transition == this) {
                    finish(false);
                }
            }

            void finish(boolean waking) {
                transition = null;
                try {
                    if (!occluded.getBoolean(host)) {
                        return;
                    }
                    if (wallpaper != null) {
                        setWallpaper.invoke(wallpaper, false);
                    }
                    if (waking || !started.getBoolean(host) || interactive.getBoolean(host)
                            || ((PowerManager) power.get(host)).isInteractive()) {
                        return;
                    }
                    recalculate.invoke(host);
                    sendCommand.invoke(host, 0, "full_aod");
                    Log.d(TAG, "Restored standard AOD while lock screen remains covered");
                } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                    Log.e(TAG, "Could not reset AOD while covered", error);
                }
            }
        }

        private boolean canShowFullAod(Object host) throws ReflectiveOperationException {
            return showing.getBoolean(host) && !bouncer.getBoolean(host) && !powerSave.getBoolean(host)
                    && (boolean) isFullAodEnabled.invoke(host) && (boolean) isAodShow.invoke(host);
        }

        @Override
        protected void beforeHookedMethod(MethodHookParam param) throws IllegalAccessException {
            if ((boolean) param.args[0]) {
                pendingPanel = null;
                return;
            }
            Object panel = owner.get(param.thisObject);
            // Capture the old value before HyperOS overwrites it. Repeated false events are common.
            if (panelOccluded.getBoolean(panel) && !panelInteractive.getBoolean(panel)) {
                param.setObjectExtra(TAG, panel);
            }
        }

        @Override
        protected void afterHookedMethod(MethodHookParam param) throws IllegalAccessException {
            Object panel = param.getObjectExtra(TAG);
            if (panel != null && !param.hasThrowable()) {
                transition = null;
                Handler queue = (Handler) handler.get(dozeHost.get(panel));
                pendingPanel = panel;
                // Let the other occlusion observers run before checking the AOD host.
                queue.post(() -> restoreIfEligible(panel));
            }
        }

        private boolean needsAodLayout(Object panel) throws IllegalAccessException {
            if (!hasAnimatedToFullAod.getBoolean(panel)) {
                return true;
            }
            // The panel flag can outlive the transition. Check the foreground that
            // HyperOS normally fades to zero, leaving an in-progress fade alone.
            if (!depthEnabled.getBoolean(panel)) {
                return false;
            }
            View foreground = (View) depthImage.get(depthInteractor.get(panel));
            return foreground != null && foreground.getVisibility() == View.VISIBLE
                    && foreground.getAlpha() > 0f && foreground.getTransitionAlpha() == 1f;
        }

        private void restoreIfEligible(Object panel) {
            if (panel != pendingPanel) {
                return;
            }
            try {
                Object host = dozeHost.get(panel);
                // Camera can close before onDreamingStarted. Finish there, or cancel on wake.
                if (!started.getBoolean(host)) {
                    return;
                }
                pendingPanel = null;
                if (panelInteractive.getBoolean(panel) || panelOccluded.getBoolean(panel)
                        || interactive.getBoolean(host)
                        || ((PowerManager) power.get(host)).isInteractive()
                        || occluded.getBoolean(host) || !canShowFullAod(host)) {
                    Log.d(TAG, "Skipped restore after lock screen state changed");
                    return;
                }

                recalculate.invoke(host);
                if (!fullAod.getBoolean(host)) {
                    Log.d(TAG, "HyperOS kept the standard AOD style");
                    return;
                }

                // Use the ROM's non-animated sleep path to hide the depth layer and place
                // the clock, status bar and notifications before removing the small AOD.
                boolean needsLayout = needsAodLayout(panel);
                if (needsLayout) {
                    if (root.get(panel) == null) {
                        return;
                    }
                    applyLayout.invoke(null, panel, false, null, 4);
                }
                sendCommand.invoke(host, 1, "full_aod");
                Log.i(TAG, "Requested full AOD after occlusion cleared, applied layout=" + needsLayout);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                pendingPanel = null;
                Log.e(TAG, "Could not restore AOD", error);
            }
        }
    }
}
