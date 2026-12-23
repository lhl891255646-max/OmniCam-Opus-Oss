package local.jiege.hook.gallery;

import android.content.Context;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;
import java.io.File;
import java.util.List;
import local.jiege.hook.common.Log;

/** Append only standalone Ricoh LUTs to the stock editor's normal group. */
public final class Ota301RicohFilters {
    private static final String TAG = "Ota301RicohFilters";
    private static final String BASE = "com.oplus.ocs.camera.ipusdk.processunit.filter.list.";
    private static final String[][] FILTERS = {
        {"POSITIVE", "理光 正片"}, {"NEGATIVE", "理光 负片"},
        {"CINEMA_GREEN", "理光 电影绿"}, {"CINEMA_YELLOW", "理光 电影黄"}, {"VIVID", "理光 鲜艳"},
    };

    private Ota301RicohFilters() {}

    public static void install(ClassLoader loader) {
        Log.guard(TAG, "stock editor Ricoh filters", () -> {
            Class<?> manager = XposedHelpers.findClass(BASE + "FilterGroupManager", loader);
            Class<?> groupClass = XposedHelpers.findClass(BASE + "FilterGroup", loader);
            XposedHelpers.findMethodExact(groupClass, "addBack", String.class, String.class);
            XposedHelpers.findAndHookMethod(manager, "init", Context.class, boolean.class, boolean.class,
                new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        if (param.hasThrowable()) return;
                        Log.guard(TAG, "append Ricoh LUTs", () -> append(manager));
                    }
                });
        });
    }

    private static void append(Class<?> manager) {
        Object group = XposedHelpers.getStaticObjectField(manager, "sFilterGroup");
        if (group == null) return;
        List<?> types = (List<?>) XposedHelpers.getObjectField(group, "mBackTypeList");
        if (types == null) return;
        int added = 0;
        for (String[] filter : FILTERS) {
            String file = "JG_RICOH_" + filter[0] + ".cube.rgb.bin";
            if (types.contains(file)) continue;
            File lut = new File("/odm/etc/camera/meishe_lut", file);
            if (!lut.isFile() || !lut.canRead() || lut.length() != 98480) continue;
            XposedHelpers.callMethod(group, "addBack", file, filter[1]);
            added++;
        }
        Log.i(TAG, "stock editor Ricoh filters added: " + added);
    }
}
