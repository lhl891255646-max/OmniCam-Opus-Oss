package local.jiege.hook.gallery;

import android.content.Context;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;
import java.io.File;
import java.util.List;
import local.jiege.hook.common.Log;

/** Append only standalone LUTs to the stock editor's normal group. */
public final class Ota301RicohFilters {
    private static final String TAG = "Ota301RicohFilters";
    private static final String BASE = "com.oplus.ocs.camera.ipusdk.processunit.filter.list.";
    private static final String[][] FILTERS = {
        {"JG_RICOH_POSITIVE", "理光 正片"},
        {"JG_RICOH_NEGATIVE", "理光 负片"},
        {"JG_RICOH_CINEMA_GREEN", "理光 电影绿"},
        {"JG_RICOH_CINEMA_YELLOW", "理光 电影黄"},
        {"JG_RICOH_VIVID", "理光 鲜艳"},
        {"JG_FUJI_NOSTALGIC_NEG", "富士 怀旧负片"},
        {"JG_FILM_FUJI_C200", "富士 C200"},
        {"JG_FILM_CINESTILL_50D", "CineStill 50D"},
        {"JG_FILM_HASSELBLAD_BLUE", "哈苏蓝"},
        {"JG_FILM_KODAK_5203", "柯达 5203"},
        {"JG_FILM_KODAK_5207", "柯达 5207"},
        {"JG_FILM_KODAK_5219", "柯达 5219"},
        {"JG_FILM_KODAK_E200", "柯达 E200"},
        {"JG_FILM_KODAK_GOLD_200", "柯达 Gold 200"},
        {"JG_FILM_KODAK_PORTRA_400", "柯达 Portra 400"},
        {"JG_FILM_KODAK_ULTRAMAX_400", "柯达 Ultramax 400"},
    };

    private Ota301RicohFilters() {}

    public static void install(ClassLoader loader) {
        Log.guard(TAG, "stock editor filters", () -> {
            Class<?> manager = XposedHelpers.findClass(BASE + "FilterGroupManager", loader);
            Class<?> groupClass = XposedHelpers.findClass(BASE + "FilterGroup", loader);
            XposedHelpers.findMethodExact(groupClass, "addBack", String.class, String.class);
            XposedHelpers.findAndHookMethod(manager, "init", Context.class, boolean.class, boolean.class,
                new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        if (param.hasThrowable()) return;
                        Log.guard(TAG, "append LUTs", () -> append(manager));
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
            String file = filter[0] + ".cube.rgb.bin";
            if (types.contains(file)) continue;
            File lut = new File("/odm/etc/camera/meishe_lut", file);
            if (!lut.isFile() || !lut.canRead() || lut.length() != 98480) continue;
            XposedHelpers.callMethod(group, "addBack", file, filter[1]);
            added++;
        }
        Log.i(TAG, "stock editor filters added: " + added);
    }
}
