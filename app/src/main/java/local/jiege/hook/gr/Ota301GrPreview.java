package local.jiege.hook.gr;

import android.util.Size;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;
import java.util.List;
import local.jiege.hook.common.Log;
import local.jiege.hook.common.Settings;
import local.jiege.settings.ModuleSettings;

/** .410 rear GR only. The stock 0x8009 stream combination has not been validated at the larger size. */
public final class Ota301GrPreview {
    private static final String TAG = "GrPreviewTrial";
    private static final Size STOCK_4_3 = new Size(1600, 1200);
    private static final Size HIGH = new Size(1920, 1440);

    private Ota301GrPreview() {}

    public static void install(ClassLoader loader) {
        Log.guard(TAG, "GR size selector", () -> {
            Class<?> mode = XposedHelpers.findClass("km.n", loader);
            Class<?> info = XposedHelpers.findClass("fb.d1", loader);
            XposedHelpers.findAndHookMethod(mode, "Z9", info, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (p.hasThrowable() || !(p.getResult() instanceof Size stock)
                        || !"gr".equals(XposedHelpers.getObjectField(p.thisObject, "T0"))
                        || Boolean.TRUE.equals(XposedHelpers.callMethod(p.thisObject, "isFrontCamera"))) return;
                    Object camera = XposedHelpers.callMethod(p.thisObject, "getCameraId");
                    boolean enabled = Settings.get(ModuleSettings.GR_PREVIEW_HD_TRIAL);
                    String reason;
                    if (!enabled) reason = "switch-off";
                    else if (!STOCK_4_3.equals(stock)) reason = "outside-4x3-trial";
                    else if (!Integer.valueOf(0).equals(camera)) reason = "other-logical-camera";
                    else if (p.args[0] == null) reason = "no-stream-info";
                    else if (XposedHelpers.callMethod(p.thisObject, "Q2") != null) reason = "special-size-path";
                    else {
                        Object sizes = XposedHelpers.callMethod(p.args[0], "H", false);
                        if (sizes instanceof List<?> supported && supported.contains(HIGH)) {
                            // Candidate-list support is not proof of a valid multi-stream combination.
                            p.setResult(HIGH);
                            reason = "candidate-selected";
                        } else reason = "candidate-unavailable";
                    }
                    Log.i(TAG, "app stock=" + stock + " selected=" + p.getResult() + " camera=" + camera
                        + " hd=" + enabled + " reason=" + reason);
                }
            });
        });
        Log.guard(TAG, "SDK preview surface sizes", () -> {
            String sdk = "com.oplus.ocs.camera.";
            Class<?> gr = XposedHelpers.findClass(sdk + "producer.mode.GRCapMode", loader);
            XposedHelpers.findAndHookMethod(sdk + "producer.mode.ProfessionalMode", loader, "getSurfaceSize",
                sdk + "common.parameter.SdkCameraDeviceConfig", String.class, String.class, String.class,
                int.class, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        if (!p.hasThrowable() && gr.isInstance(p.thisObject) && "preview".equals(p.args[1])) {
                            Log.i(TAG, "sdk preview sizes=" + p.getResult() + " cameraType=" + p.args[3]);
                        }
                    }
                });
        });
    }
}
