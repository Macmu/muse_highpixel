package local.jiege.aicomposition.xpan;

import android.content.res.Resources;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewPropertyAnimator;
import android.widget.ImageView;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import local.jiege.aicomposition.DexSymbolFinder;
import local.jiege.aicomposition.FeaturePrefs;

/**
 * XPan viewfinder clean ("XPan 取景净化"): removes feathered mask inset on both small and large
 * XPan viewfinders and skips the inverted-negative developing animation when xpan_clean_enable=1.
 */
public final class XpanCleanHooks {
    private static final String TAG = "[MuseXpanClean] ";
    private static final String COVER = "com.oplus.camera.feature.xpan.view.widget.CoverDrawable";

    private static final ThreadLocal<int[]> READING = new ThreadLocal<>();
    private static final Map<Object, int[]> PADDING = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Object, Float> RADIUS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<ViewPropertyAnimator, WeakReference<View>> ANIMATORS =
            Collections.synchronizedMap(new WeakHashMap<>());

    private XpanCleanHooks() {}

    public static void installCamera(ClassLoader loader, DexSymbolFinder.CameraSymbols syms) {
        if (!FeaturePrefs.xpanCleanEnabled()) {
            XposedBridge.log(TAG + "disabled by config; keeping classic XPan viewfinder");
            return;
        }
        guard("xpan-mask", () -> installMask(syms));
        guard("xpan-anim", () -> installCapture(loader));
    }

    private static void installMask(DexSymbolFinder.CameraSymbols syms) throws Exception {
        Class<?> drawer = syms.xpanMaskDrawer;
        Method release = syms.xpanMaskReleaseTexture;
        if (drawer == null || release == null) {
            XposedBridge.log(TAG + "XpanMaskDrawer symbols missing; skipping mask clean");
            return;
        }
        Field radius = only(drawer, float.class, true);
        Field frame = only(drawer, Rect.class, false);
        Method padding = null;
        for (Method method : drawer.getDeclaredMethods()) {
            Class<?>[] types = method.getParameterTypes();
            if (types.length != 2 || types[0] != Resources.class || types[1].isPrimitive() || method.getReturnType() != void.class) continue;
            if (padding != null) throw new IllegalStateException("mask has several padding readers");
            padding = method;
        }
        if (padding == null) throw new IllegalStateException("mask padding reader not found");
        Class<?> screen = padding.getParameterTypes()[1];
        Method layout = null;
        for (Method method : drawer.getDeclaredMethods()) {
            if (method.getParameterCount() != 1 || method.getParameterTypes()[0] != screen || method.getReturnType() != void.class) continue;
            if (layout != null) throw new IllegalStateException("mask has several frame layouts");
            layout = method;
        }
        if (layout == null) throw new IllegalStateException("mask frame layout not found");
        Field[] ints = fields(drawer, int.class);
        Method apply = null;
        for (Method method : drawer.getDeclaredMethods()) {
            if (method.getParameterCount() != 0 || method.getReturnType() != void.class || method.equals(release)
                    || Modifier.isStatic(method.getModifiers())) continue;
            if (apply != null) throw new IllegalStateException("mask has several apply methods");
            apply = method;
        }
        if (apply == null) throw new IllegalStateException("mask apply method not found");
        apply.setAccessible(true);
        final Method applyNow = apply;

        XposedBridge.hookMethod(padding, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                READING.set(new int[]{-1, -1});
            }
            @Override protected void afterHookedMethod(MethodHookParam param) {
                int[] read = READING.get();
                READING.remove();
                if (read != null && read[0] >= 0 && read[1] >= 0) PADDING.put(param.thisObject, read);
            }
        });
        XposedHelpers.findAndHookMethod(Resources.class, "getDimensionPixelSize", int.class, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                int[] read = READING.get();
                if (read == null) return;
                String name;
                try {
                    name = ((Resources) param.thisObject).getResourceEntryName((Integer) param.args[0]);
                } catch (Resources.NotFoundException unnamed) {
                    return;
                }
                if (name.startsWith("xpan_mask_view_horizontal_inner_padding")) read[0] = (Integer) param.getResult();
                else if (name.startsWith("xpan_mask_view_vertical_inner_padding")) read[1] = (Integer) param.getResult();
            }
        });
        XposedBridge.hookMethod(layout, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) throws IllegalAccessException {
                Object mask = param.thisObject;
                Rect rect = (Rect) frame.get(mask);
                int[] inset = PADDING.get(mask);
                if (rect == null || rect.isEmpty() || inset == null) return;
                Float own = RADIUS.get(mask);
                if (own == null) RADIUS.put(mask, own = radius.getFloat(mask));
                float before = radius.getFloat(mask);
                if (!FeaturePrefs.xpanCleanEnabled()) {
                    radius.setFloat(mask, own);
                    if (before != own) apply(applyNow, mask);
                    return;
                }
                int[] padded = {rect.left + inset[0], rect.top + inset[1], rect.width() - 2 * inset[0], rect.height() - 2 * inset[1]};
                int[] whole = {rect.left, rect.top, rect.width(), rect.height()};
                Field[] opening = new Field[4];
                for (int i = 0; i < 4; i++) {
                    for (Field field : ints) {
                        if (field.getInt(mask) != padded[i]) continue;
                        if (opening[i] != null) return;
                        opening[i] = field;
                    }
                    if (opening[i] == null) return;
                }
                for (int i = 0; i < 4; i++) opening[i].setInt(mask, whole[i]);
                radius.setFloat(mask, 0f);
                if (before != 0f) apply(applyNow, mask);
            }
        });
        XposedBridge.log(TAG + "viewfinder mask clean installed");
    }

    private static void installCapture(ClassLoader loader) throws Exception {
        Class<?> cover = XposedHelpers.findClass(COVER, loader);
        Field[] longs = fields(cover, long.class);
        if (longs.length != 2) throw new IllegalStateException("CoverDrawable has " + longs.length + " long fields");
        Method tick = null;
        for (Method method : cover.getDeclaredMethods()) {
            if (method.getParameterCount() == 0 && method.getReturnType() == void.class && !Modifier.isStatic(method.getModifiers())) {
                if (tick != null) throw new IllegalStateException("CoverDrawable has several frame methods");
                tick = method;
            }
        }
        if (tick == null) throw new IllegalStateException("CoverDrawable frame method not found");

        XposedBridge.hookAllConstructors(cover, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) throws IllegalAccessException {
                if (!FeaturePrefs.xpanCleanEnabled()) return;
                for (Field field : fields(cover, Paint.class)) {
                    Paint paint = (Paint) field.get(param.thisObject);
                    if (paint != null && paint.getColorFilter() != null) paint.setColorFilter(null);
                }
            }
        });
        XposedBridge.hookMethod(tick, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) throws IllegalAccessException {
                if (!FeaturePrefs.xpanCleanEnabled()) return;
                long a = longs[0].getLong(param.thisObject);
                long b = longs[1].getLong(param.thisObject);
                if (a <= 0 || b <= 0) return;
                Field start = a > b ? longs[0] : longs[1];
                if (SystemClock.elapsedRealtime() - 1 >= Math.min(a, b)) start.setLong(param.thisObject, 1);
            }
        });
        XposedHelpers.findAndHookMethod(View.class, "animate", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (!FeaturePrefs.xpanCleanEnabled() || !(param.thisObject instanceof ImageView)) return;
                Drawable drawable = ((ImageView) param.thisObject).getDrawable();
                if (cover.isInstance(drawable)) {
                    ANIMATORS.put((ViewPropertyAnimator) param.getResult(), new WeakReference<>((View) param.thisObject));
                } else {
                    ANIMATORS.remove(param.getResult());
                }
            }
        });
        XposedHelpers.findAndHookMethod(ViewPropertyAnimator.class, "setDuration", long.class, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                WeakReference<View> owner = ANIMATORS.remove(param.thisObject);
                View view = owner != null ? owner.get() : null;
                if (view == null || !FeaturePrefs.xpanCleanEnabled()) return;
                view.setVisibility(View.INVISIBLE);
                param.args[0] = 0L;
            }
        });
        XposedBridge.log(TAG + "developing animation clean installed");
    }

    private static void apply(Method method, Object mask) {
        try {
            method.invoke(mask);
        } catch (ReflectiveOperationException error) {
            XposedBridge.log(TAG + "mask apply failed: " + error);
        }
    }

    private static Field only(Class<?> owner, Class<?> type, boolean isFinal) {
        Field found = null;
        for (Field field : fields(owner, type)) {
            if (Modifier.isFinal(field.getModifiers()) != isFinal) continue;
            if (found != null) throw new IllegalStateException(owner.getName() + " has several " + type.getSimpleName() + " fields");
            found = field;
        }
        if (found == null) throw new IllegalStateException(owner.getName() + " has no " + type.getSimpleName() + " field");
        return found;
    }

    private static Field[] fields(Class<?> owner, Class<?> type) {
        return Arrays.stream(owner.getDeclaredFields())
                .filter(field -> field.getType() == type && !Modifier.isStatic(field.getModifiers()))
                .peek(field -> field.setAccessible(true))
                .toArray(Field[]::new);
    }

    private interface ThrowingAction {
        void run() throws Exception;
    }

    private static void guard(String name, ThrowingAction action) {
        try {
            action.run();
        } catch (Throwable t) {
            XposedBridge.log(TAG + name + " failed: " + t);
        }
    }
}
