package local.jiege.hook.guard;

import android.system.Os;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import local.jiege.hook.common.DataStore;
import local.jiege.hook.common.Diagnostics;
import local.jiege.hook.common.Log;
import local.jiege.hook.common.Symbols;
import local.jiege.settings.LaunchModes;

import java.io.File;

/** Leaves Camera in a stock mode when port assets or a matching POP pipeline are absent. */
public final class UnmountedGuard {
    private static final String TAG = "UnmountedGuard";
    /** Bind-mounted from /data by the KSU module, so it sits on another device than its directory. */
    private static final String UNIT_CONFIG = "/odm/etc/camera/config/camera_unit_config";

    private static volatile Object modeKey;
    private static volatile boolean logged;

    private UnmountedGuard() {}

    public static boolean filesMounted() {
        try {
            return Os.stat(UNIT_CONFIG).st_dev != Os.stat("/odm/etc/camera/config").st_dev
                && new File("/data/user/0/com.oplus.camera/files/ricoh_gr/lmt_ota301/.muse-ready").canRead();
        } catch (Exception ignored) {
            return false;
        }
    }

    public static void installCamera(ClassLoader loader, boolean portsReady) {
        Diagnostics.setFilesMounted(portsReady);
        if (!portsReady) Log.i(TAG, "module unit config or GR LUTs not visible; GR / POP disabled");
        Log.guard(TAG, "stock mode flags for unavailable modes", () -> XposedHelpers.findAndHookMethod(
            "com.oplus.camera.configure.CameraConfig", loader, "getConfigBooleanValue", String.class, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    String key = (String) param.args[0];
                    if ("com.oplus.feature.retro.camera.support".equals(key)
                        || (!portsReady && "com.oplus.gr.mode.support".equals(key))) param.setResult(Boolean.FALSE);
                }
            }));
        Log.guard(TAG, "do not reopen unavailable modes", () -> install(!portsReady));
        Log.guard(TAG, "reject unavailable mode entry", () -> XposedBridge.hookMethod(Symbols.get().method("CameraEntry.enter"), new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                if ("retroCamera".equals(param.args[0]) || (!portsReady && "gr".equals(param.args[0]))) {
                    param.setResult(Boolean.FALSE);
                }
            }
        }));
    }

    /**
     * Every read of the camera mode (also the early ones before the activity, which reopen the
     * remembered mode) answers the photo mode in place of GR / POP.
     */
    private static void install(boolean guardGr) {
        Symbols symbols = Symbols.get();
        XC_MethodHook photoMode = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                Object mode = param.getResult();
                if (!(mode instanceof String)) return;
                String sanitized = guardGr && "gr".equals(mode) ? "common" : LaunchModes.compatible((String) mode);
                if (mode.equals(sanitized)) return;
                try {
                    if (modeKey == null) modeKey = DataStore.key(symbols, "Keys.cameraMode", "pref_camera_mode_key");
                } catch (Throwable error) {
                    Log.e(TAG, "camera mode key unavailable", error);
                    return;
                }
                if (param.args[0] != modeKey) return;
                param.setResult(sanitized);
                if (!logged) Log.i(TAG, "camera mode " + mode + " -> common");
                logged = true;
            }
        };
        XposedBridge.hookMethod(symbols.method("DataManager.get"), photoMode);
        XposedBridge.hookMethod(symbols.method("DataManager.getOr"), photoMode);
    }
}
