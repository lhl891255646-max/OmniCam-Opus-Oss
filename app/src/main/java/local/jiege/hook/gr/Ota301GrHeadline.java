package local.jiege.hook.gr;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicReference;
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
        Method byId = XposedHelpers.findMethodExact(operator, "q", int.class);
        if (query.getReturnType() != ArrayList.class || byId.getReturnType() != AtomicReference.class
            || name.getType() != String.class
            || rank.getType() != int.class || id.getType() != int.class) {
            throw new IllegalStateException("unexpected .410 mode query signature");
        }
        AtomicReference<Object> fallback = new AtomicReference<>();
        XposedBridge.hookMethod(byId, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (!Integer.valueOf(GR_ID).equals(param.args[0]) || param.hasThrowable()
                    || !(param.getResult() instanceof AtomicReference)) return;
                Object gr = fallback.get();
                if (gr != null && ((AtomicReference<?>) param.getResult()).get() == null) {
                    param.setResult(new AtomicReference<>(gr));
                }
            }
        });
        XposedBridge.hookMethod(query, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                // The display path passes (true, false); (false, true) is rank maintenance.
                if (!HEADLINE.equals(param.args[0]) || !Boolean.TRUE.equals(param.args[1])
                    || !Boolean.FALSE.equals(param.args[2]) || param.hasThrowable()) return;
                Log.guard(TAG, "append stock GR headline row", () -> {
                    Object result = param.getResult();
                    if (!(result instanceof ArrayList) || !Boolean.TRUE.equals(XposedHelpers.callStaticMethod(config,
                        "d", "com.oplus.gr.mode.support", false, false))) {
                        fallback.set(null);
                        return;
                    }
                    ArrayList<?> original = (ArrayList<?>) result;
                    int insert = -1;
                    int lastRank = -1;
                    for (int i = 0; i < original.size(); i++) {
                        Object current = original.get(i);
                        if (!mode.isInstance(current)) {
                            fallback.set(null);
                            return;
                        }
                        String label = (String) name.get(current);
                        if ("gr".equals(label) || id.getInt(current) == GR_ID) {
                            fallback.set(null);
                            return;
                        }
                        int order = rank.getInt(current);
                        if ("more".equals(label) && order == Integer.MAX_VALUE) {
                            insert = i;
                        } else {
                            lastRank = Math.max(lastRank, order);
                        }
                    }
                    if (insert < 0 || lastRank < 0 || lastRank >= Integer.MAX_VALUE - 1) {
                        fallback.set(null);
                        return;
                    }
                    ArrayList<Object> updated = new ArrayList<>(original);
                    Object gr = row.newInstance("gr", true, HEADLINE, lastRank + 1, GR_ID, false);
                    updated.add(insert, gr);
                    param.setResult(updated);
                    if (fallback.getAndSet(gr) == null) {
                        Log.i(TAG, "GR added to displayed headline (no database write)");
                    }
                });
            }
        });
        Log.i(TAG, "GR headline and mode lookup hooks installed");
    }
}
