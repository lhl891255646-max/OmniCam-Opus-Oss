package local.jiege.hook.gr;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicReference;
import local.jiege.hook.common.Log;
import local.jiege.hook.common.Lut3dInvalidate;
import local.jiege.hook.common.Symbols;

/** Use the staged GR tables for preview only. Camera .410 already writes the GR capture payload. */
public final class GrEffectTransport {
    private static final String TAG = "RicohGrPort";
    private static final String GR_LMT_DIR = "/data/user/0/com.oplus.camera/files/ricoh_gr/lmt_ota301";

    private GrEffectTransport() {}

    public static void installOta301(ClassLoader classLoader) {
        GrState.init(Symbols.get());
        XposedHelpers.findAndHookMethod("com.oplus.camera.configure.CameraConfig", classLoader,
            "getConfigBooleanValue", String.class, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if ("com.oplus.feature.effect.style.support".equals(param.args[0]) && GrState.isGrMode()) {
                        param.setResult(Boolean.FALSE);
                    }
                }
            });
        install(classLoader, true);
        Log.guard(TAG, "GR style panel lifecycle", Ota301GrStylePanel::installLifecycle);
        Log.guard(TAG, "master effect restore isolation", Ota301GrStylePanel::installRestoreIsolation);
    }

    /** Observe the stock request only; don't insert parameters or call the old native hooks. */
    public static void installCaptureDiagnostics(ClassLoader loader) {
        String sdk = "com.oplus.ocs.camera.";
        Class<?> tag = XposedHelpers.findClass(sdk + "common.util.CameraRequestTag", loader);
        Field effect = XposedHelpers.findField(tag, "mGrEffectParam");
        XposedHelpers.findAndHookMethod(sdk + "producer.mode.GRCapMode", loader, "updateCaptureRequestTag",
            sdk + "metadata.parameter.PreviewParameter$Builder", tag, String.class, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (!GrState.isGrMode() || param.hasThrowable() || param.args[1] == null) return;
                    try {
                        Object value = effect.get(param.args[1]);
                        byte[] bytes = value == null ? null : (byte[]) XposedHelpers.callMethod(value, "getGrEffectParams");
                        Log.i(TAG, "GR stock capture effect bytes: " + (bytes == null ? 0 : bytes.length));
                    } catch (Throwable error) {
                        Log.e(TAG, "GR stock capture diagnostics", error);
                    }
                }
            });
    }

    static void install(ClassLoader classLoader) {
        install(classLoader, false);
    }

    private static void install(ClassLoader classLoader, boolean ota301) {
        Symbols symbols = Symbols.get();
        Method load = symbols.method("Lut3d.load");
        Field mode = symbols.field("Lut3d.mode");
        Field index = symbols.field("Lut3d.index");
        Class<?> combiner = XposedHelpers.findClass("com.oplus.ocs.camera.CombineLutHelper", classLoader);
        AtomicReference<String> pendingUpload = new AtomicReference<>();
        boolean canInvalidate = ota301 && symbols.has("Lut3d.release") && symbols.has("Lut3d.cacheKey");
        if (ota301) Log.guard(TAG, "GR preview renderer upload", () ->
            XposedBridge.hookMethod(symbols.method("Lut3d.upload"), new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    String load = param.hasThrowable() ? null : pendingUpload.getAndSet(null);
                    if (load != null && GrState.isGrMode()) Log.i(TAG, "preview GL upload after " + load);
                }
            }));
        ThreadLocal<Boolean> loadingGrLut = new ThreadLocal<>();
        XC_MethodHook useGrTables = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                if (Boolean.TRUE.equals(loadingGrLut.get())) {
                    param.setObjectExtra("museGrLut", Boolean.TRUE);
                    param.args[0] = GR_LMT_DIR;
                }
            }

            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (Boolean.TRUE.equals(param.getObjectExtra("museGrLut"))) {
                    Log.i(TAG, "GR preview LUT init status: " + (param.hasThrowable() ? "exception" : param.getResult()));
                }
            }
        };
        XposedHelpers.findAndHookMethod(combiner, "init", String.class, String.class, String.class,
            int.class, useGrTables);
        XposedHelpers.findAndHookMethod(combiner, "init", String.class, String.class, String.class,
            int.class, int.class, useGrTables);
        XposedHelpers.findAndHookMethod(combiner, "init", String.class, String.class, String.class,
            int.class, int.class, String.class, useGrTables);
        XposedBridge.hookMethod(load, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                param.setObjectExtra("musePrevGrLut", loadingGrLut.get());
                boolean gr = "gr".equals(param.args[2]);
                // The cache compares camera and index, but not mode. Also reset when leaving GR.
                loadingGrLut.set(gr);
                boolean crossing = gr != "gr".equals(mode.get(param.thisObject));
                if (ota301) pendingUpload.set(null);
                if (crossing) {
                    if (canInvalidate) {
                        try {
                            Lut3dInvalidate.now(param.thisObject, param.args);
                        } catch (Throwable error) {
                            Log.e(TAG, "GR mode-boundary cache invalidation", error);
                        }
                    }
                    index.setInt(param.thisObject, -1);
                }
                if (ota301 && gr) Log.i(TAG, "preview load index=" + param.args[0] + " sizeKey=" + param.args[1]
                    + " previousIndex=" + index.getInt(param.thisObject) + " modeChanged=" + crossing);
            }

            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (ota301 && Boolean.TRUE.equals(loadingGrLut.get())) {
                    String trace = "index=" + param.args[0] + " sizeKey=" + param.args[1];
                    boolean ok = !param.hasThrowable() && Boolean.TRUE.equals(param.getResult());
                    Log.i(TAG, "preview load " + trace + " success=" + ok);
                    if (ok && (Integer) param.args[0] != -1) pendingUpload.set(trace);
                }
                Boolean previous = (Boolean) param.getObjectExtra("musePrevGrLut");
                if (previous == null) loadingGrLut.remove();
                else loadingGrLut.set(previous);
            }
        });
        Log.i(TAG, "GR preview LUT hooks installed; capture stays on stock writer");
    }
}
