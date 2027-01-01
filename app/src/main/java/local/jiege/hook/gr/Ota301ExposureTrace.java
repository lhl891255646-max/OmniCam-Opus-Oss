package local.jiege.hook.gr;

import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.os.SystemClock;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;
import local.jiege.hook.common.Log;

/** Samples stock preview metadata, not pixels. Does not change AE or the session. */
public final class Ota301ExposureTrace {
    private static final String TAG = "GrExposureTrace";
    private static final String SDK = "com.oplus.ocs.camera.";

    private Ota301ExposureTrace() {}

    public static void install(ClassLoader loader) {
        Log.guard(TAG, "preview AE metadata", () -> {
            Class<?> tagClass = XposedHelpers.findClass(SDK + "common.util.CameraRequestTag", loader);
            XposedHelpers.findAndHookMethod(SDK + "producer.device.Camera2Impl$6", loader,
                "onCaptureCompleted", CameraCaptureSession.class, CaptureRequest.class, TotalCaptureResult.class,
                new XC_MethodHook() {
                    private long lastSample = -1500;
                    private String lastMode = "";
                    private String lastDevice = "";

                    @Override protected synchronized void beforeHookedMethod(MethodHookParam p) {
                        CaptureRequest request = (CaptureRequest) p.args[1];
                        TotalCaptureResult result = (TotalCaptureResult) p.args[2];
                        if (request == null || result == null) return;
                        Object tag = request.getTag();
                        if (!tagClass.isInstance(tag) || XposedHelpers.getIntField(tag, "mRearFrontCameraId") == 1) return;
                        Object name = XposedHelpers.getObjectField(tag, "mCaptureMode");
                        if (!(name instanceof String mode) || !("gr_mode".equals(mode) || "photo_mode".equals(mode))) return;
                        String device = ((CameraCaptureSession) p.args[0]).getDevice().getId();
                        long now = SystemClock.elapsedRealtime();
                        if (mode.equals(lastMode) && device.equals(lastDevice) && now - lastSample < 1500) return;
                        lastSample = now;
                        lastMode = mode;
                        lastDevice = device;
                        Log.i(TAG, "mode=" + mode + " device=" + device + " frame=" + result.getFrameNumber()
                            + " reqAe=" + request.get(CaptureRequest.CONTROL_AE_MODE)
                            + " reqLock=" + request.get(CaptureRequest.CONTROL_AE_LOCK)
                            + " reqEvSteps=" + request.get(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION)
                            + " reqIso=" + request.get(CaptureRequest.SENSOR_SENSITIVITY)
                            + " reqTimeNs=" + request.get(CaptureRequest.SENSOR_EXPOSURE_TIME)
                            + " ae=" + result.get(CaptureResult.CONTROL_AE_MODE)
                            + " state=" + result.get(CaptureResult.CONTROL_AE_STATE)
                            + " lock=" + result.get(CaptureResult.CONTROL_AE_LOCK)
                            + " evSteps=" + result.get(CaptureResult.CONTROL_AE_EXPOSURE_COMPENSATION)
                            + " iso=" + result.get(CaptureResult.SENSOR_SENSITIVITY)
                            + " timeNs=" + result.get(CaptureResult.SENSOR_EXPOSURE_TIME));
                    }
                });
            Log.i(TAG, "preview AE metadata installed");
        });
    }
}
