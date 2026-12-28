package local.jiege.hook.gr;

import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CaptureFailure;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.TotalCaptureResult;
import android.os.Handler;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;
import java.util.Collections;
import java.util.List;
import local.jiege.hook.common.Log;

/** PLK110 .301 / Camera .410: observe GR shutter stages without changing stock behavior. */
public final class Ota301GrShutterTrace {
    private static final String TAG = "GrShutterTrace";
    private static final String SDK = "com.oplus.ocs.camera.";
    private static final String CAMERA2 = SDK + "producer.device.Camera2Impl";
    private static final String REQUEST_TAG = SDK + "common.util.CameraRequestTag";

    private Ota301GrShutterTrace() {}

    public static void install(ClassLoader loader) {
        Log.guard(TAG, "app probes", () -> installApp(loader));
        Log.guard(TAG, "SDK prepare probe", () -> {
            Class<?> camera = XposedHelpers.findClass(CAMERA2, loader);
            Class<?> tag = XposedHelpers.findClass(REQUEST_TAG, loader);
            XposedHelpers.findAndHookMethod(camera, "takePicture", tag, SDK + "metadata.parameter.Parameter",
                Handler.class, boolean.class, boolean.class, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam p) {
                        if (isGrTag(p.args[0], tag)) {
                            Log.i(TAG, "sdk.prepare " + requestTag(p.args[0]) + " sendNow=" + p.args[3]);
                        }
                    }
                });
            Log.i(TAG, "SDK prepare probe installed");
        });
        Log.guard(TAG, "Camera2 probes", () -> installSession(loader));
    }

    private static void installApp(ClassLoader loader) {
        Class<?> gr = XposedHelpers.findClass("km.n", loader);
        Class<?> pro = XposedHelpers.findClass("km.y", loader);
        Class<?> base = XposedHelpers.findClass("com.oplus.camera.module.BaseMode", loader);
        Class<?> attempt = XposedHelpers.findClass("fb.u", loader);
        Class<?> decision = XposedHelpers.findClass("fb.f", loader);
        XposedHelpers.findAndHookMethod(gr, "Hj", "com.oplus.camera.protocal.ui.control."
            + "CameraShutterButtonEventSource$CameraShutterButtonEventMessage", app(gr, "touch", p -> {
                boolean clear = XposedHelpers.getBooleanField(p.args[0], "d");
                return "clear=" + clear + (clear ? "" : " touchDownAccepted="
                    + XposedHelpers.getBooleanField(p.thisObject, "i"));
            }));
        XposedHelpers.findAndHookMethod(pro, "Ef", int.class, app(gr, "click", p -> "source=" + p.args[0]));
        XposedHelpers.findAndHookMethod(base, "k8", decision, boolean.class, boolean.class,
            app(gr, "decision", p -> p.args[0] == null ? "aps=null" : "apsAllow="
                + XposedHelpers.getBooleanField(p.args[0], "a") + " apsCamera="
                + XposedHelpers.getIntField(p.args[0], "b")));
        for (Class<?> type : new Class<?>[]{base, pro}) {
            XposedHelpers.findAndHookMethod(type, "Rd", boolean.class, boolean.class, boolean.class,
                boolean.class, app(gr, type == base ? "ready.base" : "ready.pro", p ->
                    Boolean.FALSE.equals(p.getResult()) ? "stockCode="
                    + XposedHelpers.getIntField(p.thisObject, "S1") : ""));
        }
        XposedHelpers.findAndHookMethod(base, "f8", attempt, app(gr, "capture", Ota301GrShutterTrace::attempt));
        XposedHelpers.findAndHookMethod(base, "e8", attempt, app(gr, "queue", Ota301GrShutterTrace::attempt));
        XposedHelpers.findAndHookMethod(base, "d8", attempt, app(gr, "dispatch", Ota301GrShutterTrace::attempt));
        Log.i(TAG, "app probes installed");
    }

    private static XC_MethodHook app(Class<?> gr, String stage, Detail detail) {
        return new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (!gr.isInstance(p.thisObject) || !"gr".equals(XposedHelpers.getObjectField(p.thisObject, "T0"))
                    || Boolean.TRUE.equals(XposedHelpers.callMethod(p.thisObject, "isFrontCamera"))) return;
                Log.i(TAG, "app." + stage + " camera=" + XposedHelpers.callMethod(p.thisObject, "getCameraId")
                    + " result=" + result(p) + (p.hasThrowable() ? "" : " " + detail.get(p)));
            }
        };
    }

    private static String attempt(XC_MethodHook.MethodHookParam p) {
        return "attempt=" + id(p.args[0]) + (Boolean.FALSE.equals(p.getResult()) ? " stockCode="
            + XposedHelpers.getIntField(p.thisObject, "S1") : "");
    }

    private static void installSession(ClassLoader loader) {
        Class<?> tag = XposedHelpers.findClass(REQUEST_TAG, loader);
        Class<?> pictureCallback = XposedHelpers.findClass(CAMERA2 + "$CaptureCallback", loader);
        Class<?> session = XposedHelpers.findClass("android.hardware.camera2.impl.CameraCaptureSessionImpl", null);
        XC_MethodHook submit = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (!pictureCallback.isInstance(p.args[1])) return;
                List<?> requests = p.args[0] instanceof List<?> list ? list : Collections.singletonList(p.args[0]);
                for (Object item : requests) {
                    if (!(item instanceof CaptureRequest request) || !isGrTag(request.getTag(), tag)) continue;
                    Log.i(TAG, "session.submit " + p.method.getName() + describe(p.thisObject, request)
                        + " count=" + requests.size() + " result=" + result(p));
                    break;
                }
            }
        };
        XposedHelpers.findAndHookMethod(session, "capture", CaptureRequest.class,
            CameraCaptureSession.CaptureCallback.class, Handler.class, submit);
        XposedHelpers.findAndHookMethod(session, "captureBurst", List.class,
            CameraCaptureSession.CaptureCallback.class, Handler.class, submit);
        XposedHelpers.findAndHookMethod(session, "setRepeatingBurst", List.class,
            CameraCaptureSession.CaptureCallback.class, Handler.class, submit);
        XposedHelpers.findAndHookMethod(pictureCallback, "onCaptureStarted", CameraCaptureSession.class,
            CaptureRequest.class, long.class, long.class, callback(tag, "started", p -> "frame=" + p.args[3]));
        XposedHelpers.findAndHookMethod(pictureCallback, "onCaptureCompleted", CameraCaptureSession.class,
            CaptureRequest.class, TotalCaptureResult.class, callback(tag, "result", p ->
                "frame=" + ((TotalCaptureResult) p.args[2]).getFrameNumber()));
        XposedHelpers.findAndHookMethod(pictureCallback, "onCaptureFailed", CameraCaptureSession.class,
            CaptureRequest.class, CaptureFailure.class, callback(tag, "failed", p -> {
                CaptureFailure failure = (CaptureFailure) p.args[2];
                return "frame=" + failure.getFrameNumber() + " reason=" + failure.getReason();
            }));
        Log.i(TAG, "Camera2 probes installed");
    }

    private static XC_MethodHook callback(Class<?> tag, String stage, Detail detail) {
        return new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                CaptureRequest request = (CaptureRequest) p.args[1];
                if (request != null && isGrTag(request.getTag(), tag)) {
                    Log.i(TAG, "session." + stage + describe(p.args[0], request) + " " + detail.get(p));
                }
            }
        };
    }

    private static boolean isGrTag(Object tag, Class<?> type) {
        return type.isInstance(tag) && "gr_mode".equals(XposedHelpers.getObjectField(tag, "mCaptureMode"));
    }

    private static String describe(Object session, CaptureRequest request) {
        return " session=" + id(session) + " request=" + id(request) + " " + requestTag(request.getTag())
            + " intent=" + request.get(CaptureRequest.CONTROL_CAPTURE_INTENT);
    }

    private static String requestTag(Object tag) {
        return "requestId=" + XposedHelpers.getIntField(tag, "mRequestId")
            + " camera=" + XposedHelpers.getIntField(tag, "mCameraId")
            + " mode=" + XposedHelpers.callMethod(tag, "getRequestMode");
    }

    private static String result(XC_MethodHook.MethodHookParam p) {
        return p.hasThrowable() ? p.getThrowable().getClass().getSimpleName()
            : p.getResult() == null ? "void" : p.getResult().toString();
    }

    private static String id(Object value) {
        return Integer.toHexString(System.identityHashCode(value));
    }

    private interface Detail {
        String get(XC_MethodHook.MethodHookParam param);
    }
}
