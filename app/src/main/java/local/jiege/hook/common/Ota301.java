package local.jiege.hook.common;

import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.Process;
import de.robv.android.xposed.XposedHelpers;

/** The CI build is intentionally limited to the firmware and app ABIs it was checked against. */
public final class Ota301 {
    private Ota301() {}

    public static boolean matchesFirmware() {
        return "PLK110".equals(Build.MODEL) && "OP60FFL1".equals(Build.DEVICE)
            && Build.VERSION.SDK_INT == 37 && "PLK110_17.0.2.301(CN01)".equals(Build.DISPLAY);
    }

    public static boolean matchesPackage(String name, String version, long code) {
        try {
            Class<?> globals = XposedHelpers.findClass("android.app.AppGlobals", null);
            Object pm = XposedHelpers.callStaticMethod(globals, "getPackageManager");
            PackageInfo pkg = (PackageInfo) XposedHelpers.callMethod(pm, "getPackageInfo",
                new Class<?>[] {String.class, long.class, int.class}, name, 0L, Process.myUid() / 100000);
            if (pkg == null || !version.equals(pkg.versionName) || code != pkg.getLongVersionCode()) {
                Log.i("OTA301", "Skipping " + name + ": expected " + version + " (" + code + ")");
                return false;
            }
            return true;
        } catch (Throwable error) {
            Log.e("OTA301", "Package version unavailable: " + name, error);
            return false;
        }
    }
}
