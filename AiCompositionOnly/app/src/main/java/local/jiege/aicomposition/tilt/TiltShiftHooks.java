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

/**
 * Official Tilt-Shift ("移轴") mode hooks for Find X8 Ultra (.300):
 *  1. App-side CameraConfig bridge for com.oplus.feature.tilt.shift.photo.support (clean toggle without
 *     polluting override_config_data.xml).
 *  2. PhotoMode.getSurfaceUseCase: for TiltShiftPhotoMode, switch sat_photo_none_yuv_case ->
 *     sat_photo_case (and full_size variant) so HAL carries capture_yuv NV12 streams.
 *  3. ApsProcessor.createMetaItemInfo: insert aps_algo_tilt_shift before aps_algo_rotate_mirror when
 *     mbTiltShiftOpen && mTiltShiftBlurValue > 0.
 *  4. PreviewResultHelper.setApsDecisionResult: steer TiltShift capture decision to plain NV12 MFNR
 *     (ApsConstant.FEATURE_TYPE_MFNR=3, SCENE_MODE_MFNR=9, ImageFormat.YUV_420_888=35) without
 *     replacing encrypted .300 oplus_camera_preview_decision_config.json or conflicting with
 *     libmuse_photo_v2.so's native ApsPreviewDecisionJson hook.
 */
public final class TiltShiftHooks {
    private static final String TAG = "[MuseTilt] ";
    private static final String SDK = "com.oplus.ocs.camera.";
    private static final String TILT_FEATURE_KEY = "com.oplus.feature.tilt.shift.photo.support";
    private static final String TILT_SHIFT_ALGO = "aps_algo_tilt_shift";
    private static final String ROTATE_MIRROR = "aps_algo_rotate_mirror";

    // Verified against com.oplus.ocs.camera.common.util.ApsConstant
    private static final int FORMAT_YUV_420_888 = 35;
    private static final int FEATURE_TYPE_MFNR = 3;
    private static final int SCENE_MODE_MFNR = 9;

    private static volatile boolean tiltSessionActive;
    private static volatile boolean loggedDecision;

    private TiltShiftHooks() {}

    public static void installCamera(ClassLoader classLoader) {
        if (!FeaturePrefs.tiltEnabled()) {
            XposedBridge.log(TAG + "disabled by config; keeping stock");
            return;
        }
        guard("config-bridge", () -> hookConfigBridge(classLoader));
        guard("use-case", () -> hookUseCase(classLoader));
        guard("capture-algo", () -> hookCaptureList(classLoader));
        guard("decision-guard", () -> hookDecisionGuard(classLoader));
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
                        if (param.hasThrowable()) return;
                        boolean isTilt = tiltShift.isInstance(param.thisObject);
                        if (isTilt != tiltSessionActive) {
                            tiltSessionActive = isTilt;
                            if (isTilt) loggedDecision = false;
                        }
                        if (!isTilt) return;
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
                    XposedBridge.log(TAG + "capture algo=" + updated
                            + " fmt=" + readIntField(tag, "mRequestFormat", -1)
                            + " feat=" + readIntField(tag, "mApsDecisionFeatureType", -1)
                            + " reqNum=" + readIntField(tag, "mRequestNum", -1));
                } catch (Throwable t) {
                    XposedBridge.log(TAG + "capture algo update failed: " + t);
                }
            }
        });
    }

    private static void hookDecisionGuard(ClassLoader classLoader) {
        Class<?> decisionCls = XposedHelpers.findClassIfExists(
                SDK + "consumer.apsAdapter.adapter.ApsAdapterDecision$DecisionResult", classLoader);
        Class<?> helperCls = XposedHelpers.findClassIfExists(
                SDK + "appinterface.adapter.PreviewResultHelper", classLoader);
        if (decisionCls == null || helperCls == null) return;

        XposedHelpers.findAndHookMethod(helperCls, "setApsDecisionResult", decisionCls, Boolean.TYPE,
                new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        if (!tiltSessionActive || !FeaturePrefs.tiltEnabled()) return;
                        Object dr = param.args[0];
                        if (dr == null) return;
                        if (!loggedDecision) {
                            loggedDecision = true;
                            XposedBridge.log(TAG + "stock .300 DecisionResult: fmt=" + readIntField(dr, "mRequestFormat", -1)
                                    + " feat=" + readIntField(dr, "mApsDecisionFeatureType", -1)
                                    + " scene=" + readIntField(dr, "mApsDecisionSceneMode", -1)
                                    + " cnt=" + readIntField(dr, "mMultiFrameCount", -1)
                                    + " case=" + readObjField(dr, "mCaseAlgoName"));
                        }
                        steerTiltDecisionToMfnr(dr);
                    }
                });
    }

    private static void steerTiltDecisionToMfnr(Object dr) {
        try {
            int reqFmt = readIntField(dr, "mRequestFormat", -1);
            int feat = readIntField(dr, "mApsDecisionFeatureType", -1);
            if (reqFmt == FORMAT_YUV_420_888 && feat == FEATURE_TYPE_MFNR) return;
            // Steer non-NV12 / HybridRaw / TurboHDR decision cleanly to plain NV12 MFNR
            setIntFieldIfExists(dr, "mRequestFormat", FORMAT_YUV_420_888);
            setIntFieldIfExists(dr, "mApsDecisionFeatureType", FEATURE_TYPE_MFNR);
            setIntFieldIfExists(dr, "mBeforeAlgoFeatureType", FEATURE_TYPE_MFNR);
            setIntFieldIfExists(dr, "mCurrentAlgoFeatureType", FEATURE_TYPE_MFNR);
            setIntFieldIfExists(dr, "mApsDecisionSceneMode", SCENE_MODE_MFNR);
            setIntFieldIfExists(dr, "mApsBracketMode", 0);
            setIntFieldIfExists(dr, "mMultiFrameCount", 1);
            setIntFieldIfExists(dr, "mPreCollectFrameCount", 0);
            setIntFieldIfExists(dr, "mZslFrameCnt", 0);
            setIntFieldIfExists(dr, "mMFSRFrameCount", 0);
            setIntFieldIfExists(dr, "mApsDecisionShowHdrIcon", 0);
            setIntFieldIfExists(dr, "mSupportQuickJpeg", 0);
            setIntFieldIfExists(dr, "mIsHdrFusion", 0);
            setBoolFieldIfExists(dr, "mbRequestMixedFormat", false);
            setObjFieldIfExists(dr, "mCaseAlgoName", "ALGO_MFNR");
            setObjFieldIfExists(dr, "mApsAlgoFlag", new String[0]);
            setObjFieldIfExists(dr, "mCaptureEVList", null);
            setObjFieldIfExists(dr, "mPreEVList", null);
        } catch (Throwable ignored) {
        }
    }

    private static int readIntField(Object obj, String name, int def) {
        try {
            Field f = XposedHelpers.findFieldIfExists(obj.getClass(), name);
            return f != null && f.getType() == int.class ? f.getInt(obj) : def;
        } catch (Throwable t) {
            return def;
        }
    }

    private static Object readObjField(Object obj, String name) {
        try {
            Field f = XposedHelpers.findFieldIfExists(obj.getClass(), name);
            return f != null ? f.get(obj) : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static void setIntFieldIfExists(Object obj, String name, int value) {
        try {
            Field f = XposedHelpers.findFieldIfExists(obj.getClass(), name);
            if (f != null && f.getType() == int.class) f.setInt(obj, value);
        } catch (Throwable ignored) {
        }
    }

    private static void setBoolFieldIfExists(Object obj, String name, boolean value) {
        try {
            Field f = XposedHelpers.findFieldIfExists(obj.getClass(), name);
            if (f != null && f.getType() == boolean.class) f.setBoolean(obj, value);
        } catch (Throwable ignored) {
        }
    }

    private static void setObjFieldIfExists(Object obj, String name, Object value) {
        try {
            Field f = XposedHelpers.findFieldIfExists(obj.getClass(), name);
            if (f != null && (value == null || f.getType().isInstance(value))) f.set(obj, value);
        } catch (Throwable ignored) {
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
