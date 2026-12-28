package local.jiege.hook.gr;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import local.jiege.hook.common.Log;

/** PLK110 Camera .410: expose GR when its pre-existing mode cache lacks the stock row. */
public final class Ota301GrHeadline {
    private static final String TAG = "Ota301GrHeadline";
    private static final String HEADLINE = "position_headline";
    private static final int GR_ID = 39;

    private Ota301GrHeadline() {}

    public static void install(ClassLoader loader) {
        Class<?> mode = XposedHelpers.findClass("ka.a", loader);
        Field name = XposedHelpers.findField(mode, "a");
        Field rank = XposedHelpers.findField(mode, "e");
        Field id = XposedHelpers.findField(mode, "f");
        Constructor<?> row = XposedHelpers.findConstructorExact(mode, String.class, boolean.class,
            String.class, int.class, int.class, boolean.class);
        Class<?> operator = XposedHelpers.findClass("qp.d", loader);
        Class<?> config = XposedHelpers.findClass("com.oplus.camera.configure.CameraConfig", loader);
        Method query = XposedHelpers.findMethodExact(operator, "p", String.class, boolean.class, boolean.class);
        if (query.getReturnType() != ArrayList.class || name.getType() != String.class
            || rank.getType() != int.class || id.getType() != int.class) {
            throw new IllegalStateException("unexpected .410 mode query signature");
        }
        XposedHelpers.findAndHookMethod(operator, "p", String.class, boolean.class, boolean.class,
            new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (!HEADLINE.equals(param.args[0]) || !Boolean.TRUE.equals(param.args[2])
                        || param.hasThrowable() || !(param.getResult() instanceof ArrayList)) return;
                    Log.guard(TAG, "append stock GR headline row", () -> {
                        if (!Boolean.TRUE.equals(XposedHelpers.callStaticMethod(config,
                            "getConfigBooleanValue", "com.oplus.gr.mode.support"))) return;
                        ArrayList<?> original = (ArrayList<?>) param.getResult();
                        int insert = -1;
                        int lastRank = -1;
                        for (int i = 0; i < original.size(); i++) {
                            Object current = original.get(i);
                            if (!mode.isInstance(current)) return;
                            String label = (String) name.get(current);
                            if ("gr".equals(label) || id.getInt(current) == GR_ID) return;
                            if ("more".equals(label)) {
                                insert = i;
                            } else {
                                lastRank = Math.max(lastRank, rank.getInt(current));
                            }
                        }
                        if (insert < 0 || lastRank >= Integer.MAX_VALUE - 1) return;
                        ArrayList<Object> updated = new ArrayList<>(original);
                        updated.add(insert, row.newInstance("gr", true, HEADLINE, lastRank + 1, GR_ID, false));
                        param.setResult(updated);
                        Log.i(TAG, "GR added to cached headline query (no database write)");
                    });
                }
            });
        Log.i(TAG, "GR headline query hook installed");
    }
}
