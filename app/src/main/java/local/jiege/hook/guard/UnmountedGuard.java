package local.jiege.hook.guard;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import local.jiege.hook.common.DataStore;
import local.jiege.hook.common.Diagnostics;
import local.jiege.hook.common.Log;
import local.jiege.hook.common.Symbols;
import local.jiege.settings.LaunchModes;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.List;

/** Leaves Camera in a stock mode when port assets or a matching POP pipeline are absent. */
public final class UnmountedGuard {
    private static final String TAG = "UnmountedGuard";
    // Verify the bytes this process can actually read, not filesystem metadata.
    private static final String UNIT_CONFIG = "/odm/etc/camera/config/camera_unit_config";

    private static volatile Object modeKey;
    private static volatile boolean logged;

    private UnmountedGuard() {}

    private static final String GR_CONFIG_SHA256 = "6a7c2e89a7ae4c8b7abac0ffdc05b8f29115d655b2921a06f2537fc334803852";

    public static boolean filesMounted() {
        boolean configReady = false;
        try (FileInputStream file = new FileInputStream(UNIT_CONFIG)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] chunk = new byte[4096];
            int total = 0;
            for (int n; (n = file.read(chunk)) != -1;) {
                total += n;
                if (total > 65536) break;
                digest.update(chunk, 0, n);
            }
            if (total <= 65536) {
                StringBuilder hex = new StringBuilder(64);
                for (byte value : digest.digest()) {
                    hex.append(Character.forDigit((value >>> 4) & 15, 16));
                    hex.append(Character.forDigit(value & 15, 16));
                }
                configReady = GR_CONFIG_SHA256.contentEquals(hex);
            }
            Log.i(TAG, configReady ? "GR unit config matches package" : "GR unit config does not match package");
        } catch (IOException | NoSuchAlgorithmException | SecurityException error) {
            Log.e(TAG, "cannot verify GR unit config", error);
        }
        boolean lutsReady = new File("/data/user/0/com.oplus.camera/files/ricoh_gr/lmt_ota301/.muse-ready").canRead();
        Log.i(TAG, lutsReady ? "GR LUT readiness marker readable" : "GR LUT readiness marker unreadable");
        return configReady && lutsReady;
    }

    public static void installCamera(ClassLoader loader, boolean portsReady) {
        Diagnostics.setFilesMounted(portsReady);
        if (!portsReady) Log.i(TAG, "module unit config or GR LUTs not visible; GR / POP disabled");
        XC_MethodHook flags = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                String key = (String) param.args[0];
                if ("com.oplus.feature.retro.camera.support".equals(key)) {
                    param.setResult(Boolean.FALSE);
                } else if ("com.oplus.gr.mode.support".equals(key)) {
                    param.setResult(portsReady);
                }
            }
        };
        String config = "com.oplus.camera.configure.CameraConfig";
        Log.guard(TAG, "stock mode flags", () -> XposedHelpers.findAndHookMethod(
            config, loader, "getConfigBooleanValue", String.class, flags));
        // The stock .410 mode factory uses this overload instead of the public getter.
        Log.guard(TAG, "stock mode factory flags", () -> XposedHelpers.findAndHookMethod(
            config, loader, "d", String.class, boolean.class, boolean.class, flags));
        if (portsReady) Log.guard(TAG, "fallback GR zoom values", () -> XposedHelpers.findAndHookMethod(
            config, loader, "u", String.class, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (param.hasThrowable()) return;
                    Object result = param.getResult();
                    if (result != null && (!(result instanceof List) || !((List<?>) result).isEmpty())) return;
                    if ("com.oplus.available.gr.mode.zoomvalues".equals(param.args[0])) {
                        param.setResult(Arrays.asList("0.6(14)", "1(23)", "2(47)", "3(70)", "6(139)", "10(230)"));
                    } else if ("com.oplus.gr.mode.marked.zoomvalues".equals(param.args[0])) {
                        param.setResult(Arrays.asList("1.2173913(28)", "1.7391304(40)"));
                    }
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
