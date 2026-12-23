package local.jiege.hook;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.IXposedHookZygoteInit;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import local.jiege.hook.common.Log;
import local.jiege.hook.common.Ota301;
import local.jiege.hook.gr.GrEffectTransport;
import local.jiege.hook.common.Symbols;
import local.jiege.hook.guard.UnmountedGuard;

/** Conservative PLK110 OTA build. Gallery and native processing stay stock. */
public final class ModuleEntry implements IXposedHookLoadPackage, IXposedHookZygoteInit {
    private static final String CAMERA = "com.oplus.camera";

    @Override public void initZygote(StartupParam param) {
        Symbols.setModulePath(param.modulePath);
    }

    @Override public void handleLoadPackage(XC_LoadPackage.LoadPackageParam param) {
        if (!Ota301.matchesFirmware() || !CAMERA.equals(param.packageName)) return;
        if (!Ota301.matchesPackage(CAMERA, "7.006.410", 60000)) return;
        ClassLoader loader = param.classLoader;
        Symbols.install("camera", loader, param.appInfo.sourceDir, param.appInfo.dataDir);
        boolean ready = UnmountedGuard.filesMounted();
        UnmountedGuard.installCamera(loader, ready);
        if (!ready) return;
        Log.guard("OTA301", "GR preview", () -> GrEffectTransport.installOta301(loader));
    }
}
