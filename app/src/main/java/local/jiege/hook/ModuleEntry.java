package local.jiege.hook;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.IXposedHookZygoteInit;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import local.jiege.hook.common.Log;
import local.jiege.hook.common.Ota301;
import local.jiege.hook.gr.GrEffectTransport;
import local.jiege.hook.gr.Ota301ExposureTrace;
import local.jiege.hook.gr.Ota301GrHeadline;
import local.jiege.hook.gr.Ota301GrPreview;
import local.jiege.hook.gr.Ota301GrShutterTrace;
import local.jiege.hook.gallery.AddressNavigation;
import local.jiege.hook.gallery.GallerySortSize;
import local.jiege.hook.gallery.Ota301RicohFilters;
import local.jiege.hook.common.Symbols;
import local.jiege.hook.guard.UnmountedGuard;

/** Conservative PLK110 OTA build. Gallery rendering and native processing stay stock. */
public final class ModuleEntry implements IXposedHookLoadPackage, IXposedHookZygoteInit {
    private static final String GALLERY = "com.coloros.gallery3d";
    private static final String CAMERA = "com.oplus.camera";

    @Override public void initZygote(StartupParam param) {
        Symbols.setModulePath(param.modulePath);
    }

    @Override public void handleLoadPackage(XC_LoadPackage.LoadPackageParam param) {
        if (!Ota301.matchesFirmware()) return;
        if (GALLERY.equals(param.packageName)) {
            if (!GALLERY.equals(param.processName) || !Ota301.matchesPackage(GALLERY, "17.31.15", 17031015)) return;
            ClassLoader loader = param.classLoader;
            AddressNavigation.installGallery(loader);
            Symbols.install("gallery", loader, param.appInfo.sourceDir, param.appInfo.dataDir);
            GallerySortSize.installGallery(loader);
            Ota301RicohFilters.install(loader);
            return;
        }
        if (!CAMERA.equals(param.packageName)) return;
        if (!Ota301.matchesPackage(CAMERA, "7.006.410", 60000)) return;
        ClassLoader loader = param.classLoader;
        Symbols.install("camera", loader, param.appInfo.sourceDir, param.appInfo.dataDir);
        boolean ready = UnmountedGuard.filesMounted();
        UnmountedGuard.installCamera(loader, ready);
        if (!ready) return;
        Log.guard("OTA301", "GR preview", () -> GrEffectTransport.installOta301(loader));
        if (CAMERA.equals(param.processName)) {
            Log.guard("OTA301", "GR headline from mode cache", () -> Ota301GrHeadline.install(loader));
            Log.guard("OTA301", "GR stock capture diagnostics", () -> GrEffectTransport.installCaptureDiagnostics(loader));
            Ota301GrShutterTrace.install(loader);
            Ota301GrPreview.install(loader);
            Ota301ExposureTrace.install(loader);
        }
    }
}
