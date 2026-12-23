package local.jiege.hook.gr;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import local.jiege.hook.common.Log;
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
        install(classLoader);
    }

    static void install(ClassLoader classLoader) {
        Symbols symbols = Symbols.get();
        Method load = symbols.method("Lut3d.load");
        Field mode = symbols.field("Lut3d.mode");
        Field index = symbols.field("Lut3d.index");
        Class<?> combiner = XposedHelpers.findClass("com.oplus.ocs.camera.CombineLutHelper", classLoader);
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
            @Override protected void beforeHookedMethod(MethodHookParam param) throws IllegalAccessException {
                param.setObjectExtra("musePrevGrLut", loadingGrLut.get());
                boolean gr = "gr".equals(param.args[2]);
                // The cache compares camera and index, but not mode. Also reset when leaving GR.
                if (gr != "gr".equals(mode.get(param.thisObject))) index.setInt(param.thisObject, -1);
                loadingGrLut.set(gr);
            }

            @Override protected void afterHookedMethod(MethodHookParam param) {
                Boolean previous = (Boolean) param.getObjectExtra("musePrevGrLut");
                if (previous == null) loadingGrLut.remove();
                else loadingGrLut.set(previous);
            }
        });
        Log.i(TAG, "GR preview LUT hooks installed; capture stays on stock writer");
    }
}
