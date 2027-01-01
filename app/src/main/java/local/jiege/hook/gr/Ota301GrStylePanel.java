package local.jiege.hook.gr;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.Method;
import local.jiege.hook.common.Log;
import local.jiege.hook.common.Symbols;

/** Camera .410 shares the cached style panel across GR and Master; keep their axes separate. */
final class Ota301GrStylePanel {
    private static final String TAG = "RicohGrPort";

    private Ota301GrStylePanel() {}

    static void installLifecycle() {
        Symbols symbols = Symbols.get();
        Method release = symbols.method("CaptureParams.releasePanel");
        XposedBridge.hookMethod(symbols.method("CaptureParams.onModeSwitch"), new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    Object stage = p.args[0];
                    if (stage == null || !Integer.valueOf(2).equals(symbols.get("ModeSwitchStage.stage", stage))) return;
                    Object to = symbols.get("ModeSwitchStage.toMode", stage);
                    if (!"gr".equals(to) && !"professional".equals(to)) return;
                    if (symbols.get("CaptureParams.panel", p.thisObject) != null) {
                        release.invoke(p.thisObject);
                        Log.i(TAG, "reset cached style panel for " + to);
                    }
                } catch (Throwable error) {
                    Log.e(TAG, "style panel reset", error);
                }
            }
        });
    }

    static void installRestoreIsolation() {
        Symbols symbols = Symbols.get();
        Method supported = symbols.method("GrSupport.supported");
        ThreadLocal<Boolean> restoringMaster = new ThreadLocal<>();
        XposedBridge.hookMethod(symbols.method("CaptureParams.restoreEffects"), new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) throws IllegalAccessException {
                p.setObjectExtra("prevMasterRestore", restoringMaster.get());
                if ("professional".equals(symbols.get("FeaturePresenter.modeName", p.thisObject))) {
                    restoringMaster.set(Boolean.TRUE);
                } else {
                    restoringMaster.remove();
                }
            }

            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (Boolean.TRUE.equals(p.getObjectExtra("prevMasterRestore"))) restoringMaster.set(Boolean.TRUE);
                else restoringMaster.remove();
            }
        });
        XposedBridge.hookMethod(supported, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (Boolean.TRUE.equals(restoringMaster.get())) p.setResult(Boolean.FALSE);
            }
        });
    }
}
