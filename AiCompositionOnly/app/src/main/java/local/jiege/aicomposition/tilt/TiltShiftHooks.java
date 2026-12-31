package local.jiege.aicomposition.tilt;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import local.jiege.aicomposition.FeaturePrefs;
import android.os.SystemClock;

/**
 * Official Tilt-Shift ("移轴") mode hooks for Find X8 Ultra (.300):
 *  1. App-side CameraConfig bridge for com.oplus.feature.tilt.shift.photo.support (clean toggle without
 *     polluting override_config_data.xml).
 *  2. PhotoMode.getSurfaceUseCase: for TiltShiftPhotoMode, switch sat_photo_none_yuv_case ->
 *     sat_photo_case (and full_size variant) so HAL carries capture_yuv streams.
 *  3. ApsProcessor.createMetaItemInfo: insert aps_algo_tilt_shift before aps_algo_rotate_mirror when
 *     mbTiltShiftOpen && mTiltShiftBlurValue > 0 (placed after aps_algo_fb_hdr_convert so it receives
 *     standard 8-bit YUV/NV21 without breaking stock .300 preview decision or 25MP native hooks).
 */
public final class TiltShiftHooks {
    private static final String TAG = "[MuseTilt] ";
    private static final String SDK = "com.oplus.ocs.camera.";
    private static final String TILT_FEATURE_KEY = "com.oplus.feature.tilt.shift.photo.support";
    private static final String TILT_SHIFT_ALGO = "aps_algo_tilt_shift";
    private static final String ROTATE_MIRROR = "aps_algo_rotate_mirror";

    private TiltShiftHooks() {}

    public static void installCamera(ClassLoader classLoader) {
        if (!FeaturePrefs.tiltEnabled()) {
            XposedBridge.log(TAG + "disabled by config; keeping stock");
            return;
        }
        guard("config-bridge", () -> hookConfigBridge(classLoader));
        guard("use-case", () -> hookUseCase(classLoader));
        guard("capture-algo", () -> hookCaptureList(classLoader));
        guard("preview-log", () -> hookPreviewLog(classLoader));
        XposedBridge.log(TAG + "installed");
    }

    private static void hookConfigBridge(ClassLoader classLoader) {
        Class<?> cfg = XposedHelpers.findClassIfExists("com.oplus.camera.configure.CameraConfig", classLoader);
        if (cfg == null) return;
        int hooked = 0;
        for (Method m : cfg.getDeclaredMethods()) {
            if (!Modifier.isStatic(m.getModifiers())) continue;
            Class<?>[] ps = m.getParameterTypes();
            if (ps.length == 1 && ps[0] == String.class && m.getReturnType() == boolean.class) {
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        if (TILT_FEATURE_KEY.equals(param.args[0])) {
                            param.setResult(FeaturePrefs.tiltEnabled());
                        }
                    }
                });
                hooked++;
            }
        }
        XposedBridge.log(TAG + "CameraConfig bridge hooked=" + hooked);
    }

    private static void hookUseCase(ClassLoader classLoader) {
        final Class<?> tiltShift = XposedHelpers.findClass(SDK + "producer.mode.TiltShiftPhotoMode", classLoader);
        final Class<?> photoMode = XposedHelpers.findClass(SDK + "producer.mode.PhotoMode", classLoader);
        XposedHelpers.findAndHookMethod(photoMode, "getSurfaceUseCase", String.class, Boolean.TYPE, Float.class,
                new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        if (param.hasThrowable() || !tiltShift.isInstance(param.thisObject)) return;
                        String useCase = (String) param.getResult();
                        String withYuv = "sat_photo_none_yuv_case".equals(useCase) ? "sat_photo_case"
                                : "sat_photo_none_yuv_full_size_case".equals(useCase) ? "sat_photo_full_size_case" : null;
                        if (withYuv != null) {
                            param.setResult(withYuv);
                            XposedBridge.log(TAG + "use case " + useCase + " -> " + withYuv);
                        }
                    }
                });
    }

    private static void hookCaptureList(ClassLoader classLoader) {
        Class<?> processor = XposedHelpers.findClass(SDK + "consumer.ApsProcessor", classLoader);
        Class<?> tagClass = XposedHelpers.findClass(SDK + "common.util.CameraRequestTag", classLoader);
        final Object algorithmKey = XposedHelpers.getStaticObjectField(
                XposedHelpers.findClass(SDK + "common.util.ParameterKeys", classLoader), "KEY_CAPTURE_ALGO_LIST");
        XposedHelpers.findAndHookMethod(processor, "createMetaItemInfo", tagClass, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (param.hasThrowable() || !FeaturePrefs.tiltEnabled()) return;
                try {
                    Object tag = param.args[0];
                    if (tag == null) return;
                    if (!XposedHelpers.getBooleanField(tag, "mbTiltShiftOpen")
                            || XposedHelpers.getIntField(tag, "mTiltShiftBlurValue") <= 0) return;
                    Object meta = param.getResult();
                    if (meta == null) return;
                    String[] algorithms = (String[]) XposedHelpers.callMethod(meta, "get", algorithmKey);
                    if (algorithms == null) return;
                    List<String> updated = new ArrayList<>(Arrays.asList(algorithms));
                    if (!updated.contains(TILT_SHIFT_ALGO)) {
                        int insertion = updated.indexOf(ROTATE_MIRROR);
                        updated.add(insertion < 0 ? updated.size() : insertion, TILT_SHIFT_ALGO);
                        XposedHelpers.callMethod(meta, "setParameter", algorithmKey, (Object) updated.toArray(new String[0]));
                    }
                    if (FeaturePrefs.diagLog()) {
                        XposedBridge.log(TAG + "capture algo=" + updated
                                + " fmt=" + readIntField(tag, "mRequestFormat", -1)
                                + " feat=" + readIntField(tag, "mApsDecisionFeatureType", -1)
                                + " reqNum=" + readIntField(tag, "mRequestNum", -1));
                    }
                } catch (Throwable t) {
                    XposedBridge.log(TAG + "capture algo update failed: " + t);
                }
            }
        });
    }

    private static volatile String lastPreviewSig = "";
    private static volatile int cachedRotation = -2;
    private static volatile long cachedRotationAt;
    private static volatile int quarterTurnState; // 0 unknown, 1 compensate, -1 keep raw
    private static volatile int lastPreviewRotation = -2;

    private static void hookPreviewLog(ClassLoader classLoader) {
        final Class<?> preview = XposedHelpers.findClassIfExists("com.oplus.camera.tiltshift.TiltShiftPreview", classLoader);
        if (preview == null) return;
        XposedBridge.hookAllMethods(preview, "getMaskTexture", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                try {
                    if (!FeaturePrefs.tiltEnabled() || param.args == null || param.args.length < 8) return;
                    float angleRad = (Float) param.args[5];
                    int rot = displayRotation();
                    float outAngle = angleRad;
                    if (rot != lastPreviewRotation) {
                        lastPreviewRotation = rot;
                        quarterTurnState = 0;
                    }
                    // 相机 App 在横屏下对 rotateAngle 有 90 和 180 两种合法状态：
                    // 冷启动横屏下发约 90（未补偿），方向切换后下发约 180（App 已补偿）。
                    // 双指缩放时手指夹角抖动会让角度在 90°±几度内浮动，不能用 0.5° 硬阈值，
                    // 否则会反复在补偿/不补偿间跳变，指示层上下/左右闪烁。这里用带迟滞的状态锁：
                    // 一旦处于 90° 邻域就持续补偿，直到角度明确离开到 0/180° 邻域才切回。
                    if ((rot == 1 || rot == 3) && isQuarterTurnHysteresis(angleRad)) {
                        outAngle = angleRad + (float) (Math.PI / 2.0);
                        param.args[5] = outAngle;
                    }
                    if (FeaturePrefs.diagLog()) {
                        String sig = param.args[0] + "x" + param.args[1] + " c=" + param.args[2] + "," + param.args[3]
                                + " d=" + param.args[4] + " a=" + angleRad + "->" + outAngle + " r=" + rot;
                        if (!sig.equals(lastPreviewSig)) {
                            lastPreviewSig = sig;
                            XposedBridge.log(TAG + "mask " + sig + " circle=" + param.args[6]);
                        }
                    }
                } catch (Throwable t) {
                    XposedBridge.log(TAG + "mask adjust failed: " + t);
                }
            }
        });
        XposedBridge.log(TAG + "preview orientation hooked");
    }

    private static boolean isQuarterTurnHysteresis(float angleRad) {
        if (!Float.isFinite(angleRad)) return false;
        double mod = ((angleRad % Math.PI) + Math.PI) % Math.PI;
        double deg = Math.toDegrees(mod);
        double dist = Math.abs(deg - 90.0);
        int state = quarterTurnState;
        if (state == 1) {
            // Staying near 90° (including pinch-induced ±finger rotation) remains compensated.
            if (dist > 30.0) {
                quarterTurnState = -1;
                return false;
            }
            return true;
        }
        if (state == -1) {
            // Only return to the compensation branch when clearly back near 90°.
            if (dist < 15.0) {
                quarterTurnState = 1;
                return true;
            }
            return false;
        }
        boolean yes = dist <= 20.0;
        quarterTurnState = yes ? 1 : -1;
        return yes;
    }

    private static int displayRotation() {
        long now = SystemClock.uptimeMillis();
        int cached = cachedRotation;
        if (cached != -2 && now - cachedRotationAt < 250) return cached;
        int rot;
        try {
            android.app.Application app = android.app.AndroidAppHelper.currentApplication();
            if (app == null) return -1;
            android.hardware.display.DisplayManager dm =
                    (android.hardware.display.DisplayManager) app.getSystemService(android.content.Context.DISPLAY_SERVICE);
            if (dm == null) return -1;
            android.view.Display display = dm.getDisplay(android.view.Display.DEFAULT_DISPLAY);
            rot = display == null ? -1 : display.getRotation();
        } catch (Throwable t) {
            rot = -2;
        }
        cachedRotation = rot;
        cachedRotationAt = now;
        return rot;
    }

    private static int readIntField(Object obj, String name, int def) {
        try {
            Field f = XposedHelpers.findFieldIfExists(obj.getClass(), name);
            return f != null && f.getType() == int.class ? f.getInt(obj) : def;
        } catch (Throwable t) {
            return def;
        }
    }

    private static void guard(String name, Runnable action) {
        try {
            action.run();
        } catch (Throwable t) {
            XposedBridge.log(TAG + name + " failed: " + t);
        }
    }
}
