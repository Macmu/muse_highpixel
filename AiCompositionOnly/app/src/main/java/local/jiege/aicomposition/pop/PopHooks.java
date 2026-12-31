package local.jiege.aicomposition.pop;

import android.app.Activity;
import android.app.AndroidAppHelper;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.YuvImage;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Range;
import android.view.View;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import local.jiege.aicomposition.AiCompositionModeGate;
import local.jiege.aicomposition.DexSymbolFinder;
import local.jiege.aicomposition.FeaturePrefs;

/**
 * Official OPPO X9U POP / Retro Camera mode (retro_camera_mode) port for Find X8 Ultra (PKU110).
 *
 * Includes the verified X8U minimal compatibility subset:
 *  - Config & mode DB version bridge (safe on both .104/.201 and .300 OTA)
 *  - APS mode & watermark fallback when stock algo_switch_config lacks retroCamera
 *  - Staged POP UI Lottie/guide resources & Polaroid watermark resources
 *  - X8U null mCaptureSensorModeList fallback
 *  - Rear POP face retouch removal & front POP fisheye metadata preservation
 *  - Optional SDR style + QCOM P010 -> JPEG save compatibility
 *  - Optional rear non-face POP high-pixel output
 *  - Soft-focus dual-LUT temperature & FilterProcessUnitSDK drawPreview/drawFrame split fix
 *  - Shutter geometry resize fix, seamless front-POP blur NPE guard, EV bracket / quick-JPEG guard
 *  - Camera 7.006.430 settled POP filter scroll release & AI guide button collision hiding
 */
public final class PopHooks {
    private static final String TAG = "[MusePOP] ";
    private static final String CAMERA_PKG = "com.oplus.camera";
    private static final String RETRO_MODE = "retro_camera_mode";
    private static final String RETRO_UI_MODE = "retroCamera";
    private static final String PHOTO_MODE = "photo_mode";
    private static final String APK_RESOURCES_DIR = "/data/user/0/com.oplus.camera/files/pop_port/apk_resources";
    private static final String PLD_DIR = "/data/user/0/com.oplus.camera/files/pop_port/pld_watermark";

    private static volatile int[] lastValidSensorModes;
    private static long sensorRepairLogAt;
    private static final ThreadLocal<Object> frontFisheyePicture = new ThreadLocal<>();
    private static final ThreadLocal<Float> softFocusTemp = new ThreadLocal<>();
    private static final ThreadLocal<String> softFocusFilterName = new ThreadLocal<>();
    private static final ThreadLocal<PendingSoftFocus> pendingSdkSoftFocus = new ThreadLocal<>();
    private static final Map<String, Range<Integer>> aeBoundsCache = new HashMap<>();
    private static final List<WeakReference<View>> hiddenGuides = new ArrayList<>();
    private static volatile String activeCameraMode = "";
    private static volatile int guideGen;
    private static final byte[] EMPTY_FACE_DATA = new byte[0];

    private PopHooks() {}

    private static boolean isRetroModeActive() {
        return RETRO_UI_MODE.equals(AiCompositionModeGate.currentMode());
    }

    /** Allow overrides while mode is POP or not resolved yet (very early camera startup). */
    private static boolean allowRetroRuntime() {
        String m = AiCompositionModeGate.currentMode();
        return m == null || m.isEmpty() || RETRO_UI_MODE.equals(m);
    }

    private static boolean isRetroTag(Object tag) {
        if (tag == null) return false;
        try {
            Object mode = XposedHelpers.getObjectField(tag, "mCaptureMode");
            return mode instanceof String && ((String) mode).toLowerCase(Locale.ROOT).contains("retro");
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isRetroContext(Object tag) {
        return isRetroTag(tag) || isRetroModeActive();
    }

    public static void installCamera(ClassLoader classLoader, String apkPath, String dataDir, boolean mainProcess) {
        if (!FeaturePrefs.popEnabled()) {
            XposedBridge.log(TAG + "disabled by config; keeping stock camera");
            return;
        }
        DexSymbolFinder.CameraSymbols syms = DexSymbolFinder.resolveCamera(classLoader, apkPath, dataDir);

        guard("config-bridge", () -> installConfigBridge(classLoader));
        guard("aps-fallback", () -> installApsFallback(classLoader));
        if (mainProcess) {
            guard("pop-resources", () -> installPopResources(classLoader, syms));
        }
        guard("sensor-mode-compat", () -> installSensorModeCompat(classLoader));
        guard("face-retouch-guard", () -> installFaceRetouchGuard(classLoader));
        guard("front-fisheye-meta", () -> installFrontFisheyeCompat(classLoader));
        guard("sdr-style-and-jpeg", () -> installSdrStyleAndJpegCompat(classLoader));
        guard("pop-high-pixel", () -> installPopHighPixel(classLoader));
        guard("soft-focus-temp", () -> installSoftFocusTemperature(classLoader));
        guard("shutter-geometry", () -> installShutterGeometry(classLoader));
        guard("capture-guards", () -> installCaptureGuards(classLoader));
        guard("seamless-blur-guard", () -> installSeamlessBlurGuard(syms));
        if (mainProcess) {
            guard("scroll-and-guide-guard", () -> installCamera430UiGuards(classLoader));
        }
        XposedBridge.log(TAG + "POP hooks active (sdr=" + FeaturePrefs.popSdrStyle()
                + " highPixel=" + FeaturePrefs.popHighPixel() + ")");
    }

    // --- 1. Config & DB version bridge --------------------------------------------------------

    private static void installConfigBridge(ClassLoader classLoader) throws Throwable {
        final Map<String, String> overrides = new HashMap<>();
        overrides.put("com.oplus.feature.retro.camera.support", "1");
        overrides.put("com.oplus.camera.retro.fisheye.enable", "1");
        overrides.put("com.oplus.feature.retro.camera.livephoto.output.size", "1296x1296x1728x1296x1728x972x1728x636");
        overrides.put("com.oplus.flashlevel.configurable.support", "1");

        Class<?> configCls = XposedHelpers.findClassIfExists("com.oplus.camera.configure.CameraConfig", classLoader);
        Class<?> apsUtils = XposedHelpers.findClassIfExists("com.oplus.ocs.camera.consumer.apsAdapter.adapter.ApsUtils", classLoader);

        if (apsUtils != null) {
            try {
                XposedHelpers.findAndHookMethod(apsUtils, "getVendorTagConfig", String.class, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        String key = String.valueOf(param.args[0]);
                        String val = overrides.get(key);
                        if (val == null) return;
                        if ("com.oplus.flashlevel.configurable.support".equals(key) && !allowRetroRuntime()) return;
                        param.setResult(val);
                    }
                });
            } catch (Throwable ignored) {
            }
        }

        if (configCls == null) return;
        XC_MethodHook boolHook = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                String key = String.valueOf(param.args[0]);
                if ("com.oplus.flashlevel.configurable.support".equals(key) && !allowRetroRuntime()) return;
                if ("1".equals(overrides.get(key))) {
                    param.setResult(Boolean.TRUE);
                }
            }
        };
        try {
            XposedHelpers.findAndHookMethod(configCls, "getConfigBooleanValue", String.class, boolHook);
        } catch (Throwable ignored) {
        }
        try {
            Method dMethod = configCls.getDeclaredMethod("d", String.class, boolean.class, boolean.class);
            if (dMethod.getReturnType() == boolean.class) {
                XposedBridge.hookMethod(dMethod, boolHook);
            }
        } catch (Throwable ignored) {
        }
        try {
            Method wMethod = configCls.getDeclaredMethod("w", String.class, boolean.class);
            if (wMethod.getReturnType() == String.class) {
                XposedBridge.hookMethod(wMethod, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        String key = String.valueOf(param.args[0]);
                        String val = overrides.get(key);
                        if (val == null) return;
                        if ("com.oplus.flashlevel.configurable.support".equals(key) && !allowRetroRuntime()) return;
                        param.setResult(val);
                    }
                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        if (param.hasThrowable() || !"com.oplus.camera.mode.data.db.version".equals(param.args[0])) return;
                        Object res = param.getResult();
                        int cur = 3;
                        if (res instanceof String && !((String) res).trim().isEmpty()) {
                            try {
                                cur = Integer.parseInt(((String) res).trim());
                            } catch (NumberFormatException ignored) {
                            }
                        }
                        if (cur > 0 && cur < 100) {
                            param.setResult(String.valueOf(cur + 100));
                        }
                    }
                });
            }
        } catch (Throwable ignored) {
        }
    }

    // --- 2. APS mode & watermark fallback (.300 OTA stock algo_switch_config safety) ----------

    private static void installApsFallback(ClassLoader classLoader) throws Throwable {
        Class<?> algoSwitch = XposedHelpers.findClassIfExists("com.oplus.ocs.camera.consumer.apsAdapter.config.AlgoSwitchConfig", classLoader);
        Class<?> apsConvert = XposedHelpers.findClassIfExists("com.oplus.ocs.camera.consumer.ApsDataConvert", classLoader);
        Class<?> charHelper = XposedHelpers.findClassIfExists("com.oplus.ocs.camera.producer.info.CameraCharacteristicsHelper", classLoader);
        if (algoSwitch == null || apsConvert == null || charHelper == null) return;

        final Method getSupportCaptureMode = algoSwitch.getDeclaredMethod("getSupportCapturMode", String.class, int.class);
        getSupportCaptureMode.setAccessible(true);
        final Method getCameraIdType = charHelper.getDeclaredMethod("getCameraIdType", String.class);
        getCameraIdType.setAccessible(true);
        final Method getCameraId = getCameraIdType.getReturnType().getMethod("getCameraId");

        Method getApsFeatureName = apsConvert.getDeclaredMethod("getApsFeatureName", String.class, String.class, String.class, boolean.class);
        XposedBridge.hookMethod(getApsFeatureName, new XC_MethodHook() {
            private int reports;
            @Override protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                if (param.hasThrowable()) return;
                if (RETRO_MODE.equals(param.args[0]) && RETRO_UI_MODE.equals(param.getResult())) {
                    Object idType = getCameraIdType.invoke(null, param.args[2]);
                    if (idType == null) return;
                    int camId = (Integer) getCameraId.invoke(idType);
                    if (Boolean.FALSE.equals(getSupportCaptureMode.invoke(null, RETRO_UI_MODE, camId))
                            && Boolean.TRUE.equals(getSupportCaptureMode.invoke(null, "common", camId))) {
                        param.setResult("common");
                        if (reports++ < 4) {
                            XposedBridge.log(TAG + "APS fallback retroCamera -> common (camId=" + camId + ")");
                        }
                    }
                }
            }
        });

        try {
            Class<?> l9a = XposedHelpers.findClassIfExists("l9.a", classLoader);
            if (l9a != null) {
                final Method fMethod = l9a.getDeclaredMethod("f", String.class, int.class, String.class);
                XposedBridge.hookMethod(fMethod, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                        if (param.hasThrowable() || Boolean.TRUE.equals(param.getResult())) return;
                        if (!RETRO_UI_MODE.equals(param.args[0]) || !"aps_algo_watermark".equals(param.args[2])) return;
                        int camId = (Integer) param.args[1];
                        if (Boolean.FALSE.equals(getSupportCaptureMode.invoke(null, RETRO_UI_MODE, camId))) {
                            param.setResult(XposedBridge.invokeOriginalMethod(fMethod, null, new Object[]{"common", camId, "aps_algo_watermark"}));
                        }
                    }
                });
            }
        } catch (Throwable ignored) {
        }
    }

    // --- 3. Staged POP UI & Polaroid watermark resources --------------------------------------

    private static void installPopResources(ClassLoader classLoader, DexSymbolFinder.CameraSymbols syms) throws Throwable {
        File pldSub = new File(PLD_DIR, "pld");
        File pldJson = new File(pldSub, "pld.json");
        if (pldJson.isFile()) {
            try {
                Class<?> wmPathCls = XposedHelpers.findClassIfExists(
                        "com.oplus.ocs.ipu.watermark.masterwatermark.MasterWatermarkJsonReader$AiMasterWatermarkResPath",
                        classLoader);
                if (wmPathCls != null) {
                    XposedHelpers.setStaticObjectField(wmPathCls, "RETRO_LIMIT_RES_PATH", pldSub.getAbsolutePath());
                }
            } catch (Throwable ignored) {
            }
            if (syms.pldPathDir != null) {
                syms.pldPathDir.set(null, PLD_DIR);
            }
        } else {
            XposedBridge.log(TAG + "POP PLD resources not staged yet: " + pldJson);
        }

        if (syms.apkResourcesUri != null) {
            XposedBridge.hookMethod(syms.apkResourcesUri, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    String baseDir = (String) param.args[0];
                    String fileName = (String) param.args[1];
                    if (fileName == null) return;
                    boolean isJson = fileName.endsWith(".json")
                            && (fileName.startsWith("filter_retro_") || "retro_mode_title_selected_anim.json".equals(fileName));
                    boolean isImg = fileName.startsWith("retro_") && fileName.endsWith(".webp");
                    if (!isJson && !isImg) return;
                    if (baseDir == null || (isImg && baseDir.endsWith("/apk_resources/img/"))) {
                        File f = new File(new File(APK_RESOURCES_DIR, isJson ? "json" : "img"), fileName);
                        if (f.isFile()) {
                            param.setResult(Uri.fromFile(f));
                        }
                    }
                }
            });
            XposedBridge.log(TAG + "POP resource URI hook installed");
        }
    }

    // --- 4. X8U Sensor Mode Fallback ----------------------------------------------------------

    private static void installSensorModeCompat(ClassLoader classLoader) throws Throwable {
        String model = Build.MODEL;
        if (!"PKU110".equals(model) && !"PKJ110".equals(model)) return;

        Class<?> reqTag = XposedHelpers.findClass("com.oplus.ocs.camera.common.util.CameraRequestTag", classLoader);
        XposedHelpers.findAndHookMethod("com.oplus.ocs.camera.producer.mode.BaseMode", classLoader,
                "getSensorModeFromRequest", reqTag, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        Object tag = param.args[0];
                        if (!isRetroContext(tag)) return;
                        if (tag == null || isUsableSensorModes((int[]) XposedHelpers.getObjectField(tag, "mCaptureSensorModeList"))) {
                            return;
                        }
                        repairSensorModes(tag, null, null, null, "sensor-read");
                        if (!isUsableSensorModes((int[]) XposedHelpers.getObjectField(tag, "mCaptureSensorModeList"))) {
                            int scalar = scalarSensorMode(tag);
                            param.setResult(scalar);
                        }
                    }
                });

        Class<?> decResult = XposedHelpers.findClass("com.oplus.ocs.camera.consumer.apsAdapter.adapter.ApsAdapterDecision$DecisionResult", classLoader);
        XposedHelpers.findAndHookMethod("com.oplus.ocs.camera.appinterface.adapter.PreviewResultHelper", classLoader,
                "setApsDecisionResult", decResult, boolean.class, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        if (!allowRetroRuntime()) return;
                        Object res = param.args[0];
                        if (res == null) return;
                        int[] modes = (int[]) XposedHelpers.getObjectField(res, "mPreviewSensorModeList");
                        if (isUsableSensorModes(modes)) {
                            lastValidSensorModes = modes.clone();
                        }
                    }
                });

        Class<?> previewBuilder = XposedHelpers.findClass("com.oplus.ocs.camera.metadata.parameter.PreviewParameter$Builder", classLoader);
        Class<?> consumerIface = XposedHelpers.findClass("com.oplus.ocs.camera.ProducerConsumerInterfaceContract$ConsumerInterface", classLoader);
        final Class<?> retroModeCls = XposedHelpers.findClass("com.oplus.ocs.camera.producer.mode.RetroCameraMode", classLoader);
        Class<?> photoModeCls = XposedHelpers.findClass("com.oplus.ocs.camera.producer.mode.PhotoMode", classLoader);
        Class<?> uReqKeys = XposedHelpers.findClass("com.oplus.ocs.camera.metadata.URequestKeys", classLoader);
        final Object keySensorMode = XposedHelpers.getStaticObjectField(uReqKeys, "KEY_SENSOR_MODE");
        final Object keySensorModeList = XposedHelpers.getStaticObjectField(uReqKeys, "KEY_SENSOR_MODE_LIST");

        XposedHelpers.findAndHookMethod(retroModeCls, "createRequestTag",
                String.class, Object.class, Handler.class, String.class, previewBuilder, consumerIface,
                new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        if (param.hasThrowable() || param.getResult() == null) return;
                        repairSensorModes(param.getResult(), param.args[4], keySensorMode, keySensorModeList, "create/" + param.args[3]);
                    }
                });

        XposedHelpers.findAndHookMethod(photoModeCls, "updateStageParameterBuilder",
                previewBuilder, String.class, String.class, reqTag,
                new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        if (param.hasThrowable() || !retroModeCls.isInstance(param.thisObject) || param.args[3] == null) return;
                        repairSensorModes(param.args[3], param.args[0], keySensorMode, keySensorModeList, "stage/" + param.args[1]);
                    }
                });
        XposedBridge.log(TAG + "X8U sensor-mode compat installed");
    }

    private static void repairSensorModes(Object tag, Object builder, Object keyMode, Object keyList, String where) {
        try {
            int[] cur = (int[]) XposedHelpers.getObjectField(tag, "mCaptureSensorModeList");
            if (isUsableSensorModes(cur)) {
                lastValidSensorModes = cur.clone();
                return;
            }
            int[] modes = null;
            try {
                Object consumer = XposedHelpers.getObjectField(tag, "mConsumerInterface");
                if (consumer != null) {
                    Object res = XposedHelpers.callMethod(consumer, "getSensorModeListResult");
                    if (res instanceof int[] && isUsableSensorModes((int[]) res)) {
                        modes = ((int[]) res).clone();
                    }
                }
            } catch (Throwable ignored) {
            }
            if (modes == null) {
                int[] req = (int[]) XposedHelpers.getObjectField(tag, "mRequestSensorModeList");
                if (isUsableSensorModes(req)) modes = req.clone();
            }
            if (modes == null && isUsableSensorModes(lastValidSensorModes)) {
                modes = lastValidSensorModes.clone();
            }
            if (modes == null) {
                int scalar = scalarSensorMode(tag);
                if (scalar < 0) return;
                modes = new int[8];
                Arrays.fill(modes, scalar);
            }
            XposedHelpers.setObjectField(tag, "mCaptureSensorModeList", modes);
            if (!isUsableSensorModes((int[]) XposedHelpers.getObjectField(tag, "mRequestSensorModeList"))) {
                XposedHelpers.setObjectField(tag, "mRequestSensorModeList", modes.clone());
            }
            int selected = selectSensorMode(tag, modes);
            if (XposedHelpers.getIntField(tag, "mCaptureSensorMode") < 0 && selected >= 0) {
                XposedHelpers.setIntField(tag, "mCaptureSensorMode", selected);
            }
            if (XposedHelpers.getIntField(tag, "mRequestSensorMode") < 0 && selected >= 0) {
                XposedHelpers.setIntField(tag, "mRequestSensorMode", selected);
            }
            if (builder != null && keyList != null) {
                XposedHelpers.callMethod(builder, "set", keyList, modes);
                if (selected >= 0 && keyMode != null) {
                    XposedHelpers.callMethod(builder, "set", keyMode, selected);
                }
            }
            lastValidSensorModes = modes.clone();
            long now = SystemClock.elapsedRealtime();
            if (FeaturePrefs.diagLog() && now - sensorRepairLogAt > 3000) {
                sensorRepairLogAt = now;
                XposedBridge.log(TAG + "sensor-mode repaired (" + where + "): " + Arrays.toString(modes));
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + "sensor-mode repair failed: " + t);
        }
    }

    private static int scalarSensorMode(Object tag) {
        int m = XposedHelpers.getIntField(tag, "mCaptureSensorMode");
        return m >= 0 ? m : XposedHelpers.getIntField(tag, "mRequestSensorMode");
    }

    private static int selectSensorMode(Object tag, int[] modes) {
        int pipe = XposedHelpers.getIntField(tag, "mMasterPipeline");
        int slot = pipe == 0 ? 2 : pipe == 1 ? 0 : pipe == 2 ? 3 : pipe == 3 ? 4 : -1;
        if (slot < 0) {
            Object typeObj = XposedHelpers.getObjectField(tag, "mCameraType");
            String type = typeObj instanceof String ? (String) typeObj : "";
            if ("rear_main".equals(type)) slot = 0;
            else if ("front_main".equals(type)) slot = 1;
            else if ("rear_wide".equals(type)) slot = 2;
            else if ("rear_tele".equals(type)) slot = 3;
            else if ("rear_ultra_tele".equals(type)) slot = 4;
        }
        if (slot >= 0 && slot < modes.length && modes[slot] >= 0) return modes[slot];
        int scalar = scalarSensorMode(tag);
        if (scalar >= 0) return scalar;
        for (int v : modes) {
            if (v >= 0) return v;
        }
        return -1;
    }

    private static boolean isUsableSensorModes(int[] modes) {
        if (modes == null || modes.length < 5) return false;
        for (int v : modes) {
            if (v >= 0) return true;
        }
        return false;
    }

    // --- 5. Rear POP face retouch guard -------------------------------------------------------

    private static void installFaceRetouchGuard(ClassLoader classLoader) throws Throwable {
        Class<?> apsProc = XposedHelpers.findClass("com.oplus.ocs.camera.consumer.ApsProcessor", classLoader);
        Class<?> reqTag = XposedHelpers.findClass("com.oplus.ocs.camera.common.util.CameraRequestTag", classLoader);
        final Object keyCaptureAlgoList = XposedHelpers.getStaticObjectField(
                XposedHelpers.findClass("com.oplus.ocs.camera.common.util.ParameterKeys", classLoader),
                "KEY_CAPTURE_ALGO_LIST");
        XposedHelpers.findAndHookMethod(apsProc, "createMetaItemInfo", reqTag, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (param.hasThrowable()) return;
                Object tag = param.args[0];
                Object mode = XposedHelpers.getObjectField(tag, "mCaptureMode");
                if (!(mode instanceof String) || !((String) mode).toLowerCase(Locale.ROOT).contains("retro")) return;
                if (XposedHelpers.getIntField(tag, "mRearFrontCameraId") != 0) return;
                Object meta = param.getResult();
                String[] algos = (String[]) XposedHelpers.callMethod(meta, "get", keyCaptureAlgoList);
                if (algos == null) return;
                List<String> filtered = new ArrayList<>(algos.length);
                for (String a : algos) {
                    if (!"aps_algo_facebase_retouch".equals(a)) filtered.add(a);
                }
                if (filtered.size() != algos.length) {
                    XposedHelpers.callMethod(meta, "setParameter", keyCaptureAlgoList, filtered.toArray(new String[0]));
                }
            }
        });
    }

    // --- 6. Front POP fisheye metadata preservation -------------------------------------------

    private static void installFrontFisheyeCompat(ClassLoader classLoader) throws Throwable {
        Class<?> apsProc = XposedHelpers.findClass("com.oplus.ocs.camera.consumer.ApsProcessor", classLoader);
        Class<?> reqTag = XposedHelpers.findClass("com.oplus.ocs.camera.common.util.CameraRequestTag", classLoader);
        Class<?> paramKeys = XposedHelpers.findClass("com.oplus.ocs.camera.common.util.ParameterKeys", classLoader);
        final Object keyRetro = XposedHelpers.getStaticObjectField(paramKeys, "KEY_RETRO_CAMERA_MODE");
        final Object keyFish = XposedHelpers.getStaticObjectField(paramKeys, "KEY_RETRO_FISH_EYE_ENABLE");

        for (Method m : apsProc.getDeclaredMethods()) {
            if ("createMetaItemInfo".equals(m.getName())) {
                XposedBridge.hookMethod(m, new XC_MethodHook(-20000) {
                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        if (!param.hasThrowable() && param.args.length > 0 && isFrontFisheye(param.args[0])) {
                            repairFrontMeta(param.getResult(), keyRetro, keyFish);
                        }
                    }
                });
            } else if ("fillMeta".equals(m.getName())) {
                XposedBridge.hookMethod(m, new XC_MethodHook(-20000) {
                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        if (!param.hasThrowable() && param.args.length == 2 && isFrontFisheye(param.args[1])) {
                            repairFrontMeta(param.args[0], keyRetro, keyFish);
                        }
                    }
                });
            } else if ("addPictureImage".equals(m.getName())) {
                Class<?>[] pt = m.getParameterTypes();
                int tagIdx = -1;
                for (int i = 0; i < pt.length; i++) {
                    if (pt[i] == reqTag) tagIdx = i;
                }
                if (tagIdx >= 0) {
                    final int idx = tagIdx;
                    XposedBridge.hookMethod(m, new XC_MethodHook(60000) {
                        @Override protected void beforeHookedMethod(MethodHookParam param) {
                            param.setObjectExtra("muse.prevFront", frontFisheyePicture.get());
                            Object tag = param.args[idx];
                            if (isFrontFisheye(tag)) frontFisheyePicture.set(tag);
                            else frontFisheyePicture.remove();
                        }
                        @Override protected void afterHookedMethod(MethodHookParam param) {
                            Object prev = param.getObjectExtra("muse.prevFront");
                            if (prev == null) frontFisheyePicture.remove();
                            else frontFisheyePicture.set(prev);
                        }
                    });
                }
            }
        }

        XposedHelpers.findAndHookMethod(
                "com.oplus.ocs.camera.consumer.apsAdapter.adapter.ApsParameters$ParameterModel",
                classLoader, "setParameter",
                XposedHelpers.findClass("com.oplus.ocs.camera.consumer.apsAdapter.adapter.ApsParameters$Key", classLoader),
                Object.class,
                new XC_MethodHook(-20000) {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        if (frontFisheyePicture.get() == null) return;
                        if (param.args[0] == keyRetro || param.args[0] == keyFish) {
                            param.args[1] = Boolean.TRUE;
                        }
                    }
                });
    }

    private static boolean isFrontFisheye(Object tag) {
        if (tag == null) return false;
        try {
            return RETRO_MODE.equals(XposedHelpers.getObjectField(tag, "mCaptureMode"))
                    && String.valueOf(XposedHelpers.getObjectField(tag, "mCameraType")).startsWith("front_")
                    && XposedHelpers.getBooleanField(tag, "mRetroFilterFishEyeEnable");
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void repairFrontMeta(Object meta, Object keyRetro, Object keyFish) {
        if (meta == null) return;
        try {
            XposedHelpers.callMethod(meta, "setParameter", keyRetro, Boolean.TRUE);
            XposedHelpers.callMethod(meta, "setParameter", keyFish, Boolean.TRUE);
        } catch (Throwable ignored) {
        }
    }

    // --- 7. SDR style toggle + P010 -> JPEG save compatibility --------------------------------

    private static void installSdrStyleAndJpegCompat(ClassLoader classLoader) throws Throwable {
        Class<?> cfg = XposedHelpers.findClassIfExists("com.oplus.camera.configure.CameraConfig", classLoader);
        if (cfg != null) {
            for (Method m : cfg.getDeclaredMethods()) {
                if (m.getReturnType() == List.class && m.getParameterCount() == 1 && m.getParameterTypes()[0] == String.class) {
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam param) {
                            if (!"com.oplus.camera.capture.hdr.cap.mode.value".equals(param.args[0])) return;
                            if (!FeaturePrefs.popSdrStyle() || !(param.getResult() instanceof List)) return;
                            List<?> list = (List<?>) param.getResult();
                            if (list.contains(RETRO_UI_MODE)) {
                                List<Object> copy = new ArrayList<>(list);
                                copy.remove(RETRO_UI_MODE);
                                param.setResult(copy);
                            }
                        }
                    });
                }
            }
        }

        Class<?> apsProc = XposedHelpers.findClass("com.oplus.ocs.camera.consumer.ApsProcessor", classLoader);
        XposedBridge.hookAllMethods(apsProc, "onHeicReceived", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                if (!isPopSdrCapture(param.thisObject)) return;
                Object res = param.args[0];
                int bufType = XposedHelpers.getIntField(res, "mBufferType");
                if ((bufType != 2141391882 && bufType != 54) || XposedHelpers.getBooleanField(res, "mbHeifProcessInAps")) {
                    return;
                }
                Object raw = XposedHelpers.getObjectField(res, "mCopyBuffer");
                if (!(raw instanceof byte[])) return;
                int w = XposedHelpers.getIntField(res, "mWidth");
                int h = XposedHelpers.getIntField(res, "mHeight");
                int stride = XposedHelpers.getIntField(res, "mStride");
                int scanline = XposedHelpers.getIntField(res, "mScanline");
                if (stride != w || scanline != h) return;
                byte[] jpeg = encodeP010ToJpeg((byte[]) raw, w, h);
                if (jpeg == null) return;
                XposedHelpers.setObjectField(res, "mCopyBuffer", jpeg);
                XposedHelpers.setIntField(res, "mBufferType", 256);
                XposedHelpers.setLongField(res, "mDataSize", jpeg.length);
                param.setResult(null);
                XposedHelpers.callMethod(param.thisObject, "onJpegReceived", res);
            }
        });
    }

    private static boolean isPopSdrCapture(Object apsProc) {
        try {
            Object apsTag = XposedHelpers.getObjectField(apsProc, "mApsRequestTag");
            return String.valueOf(XposedHelpers.getObjectField(apsTag, "mModeName")).toLowerCase(Locale.ROOT).contains("retro")
                    && !XposedHelpers.getBooleanField(apsTag, "mbUltraHdrEnable");
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static byte[] encodeP010ToJpeg(byte[] p010, int w, int h) {
        long pixels = (long) w * h;
        if (p010 == null || w < 2 || h < 2 || ((w | h) & 1) != 0 || pixels > 16000000L || 3L * pixels != p010.length) {
            return null;
        }
        for (int i = 0; i < p010.length; i += 194) {
            if ((p010[i] & 63) != 0) return null;
        }
        int n = (int) pixels;
        byte[] nv21 = new byte[(n * 3) / 2];
        for (int i = 0; i < n; i++) {
            nv21[i] = p010[(i * 2) + 1];
        }
        for (int i = 0; i < n / 4; i++) {
            int src = (i * 4) + (n * 2);
            int dst = (i * 2) + n;
            nv21[dst] = p010[src + 3];
            nv21[dst + 1] = p010[src + 1];
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(65536, n / 3));
        if (!new YuvImage(nv21, 17, w, h, null).compressToJpeg(new Rect(0, 0, w, h), 100, out)) {
            return null;
        }
        byte[] jpg = out.toByteArray();
        return (jpg.length > 4 && (jpg[0] & 0xFF) == 0xFF && (jpg[1] & 0xFF) == 0xD8) ? jpg : null;
    }

    // --- 8. Optional POP high-pixel output ----------------------------------------------------

    private static void installPopHighPixel(ClassLoader classLoader) throws Throwable {
        Class<?> apsProc = XposedHelpers.findClass("com.oplus.ocs.camera.consumer.ApsProcessor", classLoader);
        Class<?> reqTag = XposedHelpers.findClass("com.oplus.ocs.camera.common.util.CameraRequestTag", classLoader);
        for (Method m : apsProc.getDeclaredMethods()) {
            Class<?>[] pt = m.getParameterTypes();
            if ("updateUpscaleSize".equals(m.getName()) && pt.length == 3 && pt[2] == reqTag) {
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        if (!FeaturePrefs.popHighPixel()) return;
                        Object tag = param.args[2];
                        if (tag == null) return;
                        Object mode = XposedHelpers.getObjectField(tag, "mCaptureMode");
                        if (mode instanceof String && ((String) mode).toLowerCase(Locale.ROOT).contains("retro")
                                && !XposedHelpers.getBooleanField(tag, "mbIsDetectFace")) {
                            param.setObjectExtra("muse.popSavedMode", mode);
                            XposedHelpers.setObjectField(tag, "mCaptureMode", PHOTO_MODE);
                        }
                    }
                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        Object saved = param.getObjectExtra("muse.popSavedMode");
                        if (saved != null) {
                            XposedHelpers.setObjectField(param.args[2], "mCaptureMode", saved);
                        }
                    }
                });
            }
        }
    }

    // --- 9. Soft-focus dual-LUT temperature & FilterProcessUnitSDK split fix ------------------

    private static final class PendingSoftFocus {
        final Object unitSdk;
        final String originalType;
        final String pair;
        final int intensity;
        PendingSoftFocus(Object unitSdk, String originalType, String pair, int intensity) {
            this.unitSdk = unitSdk;
            this.originalType = originalType;
            this.pair = pair;
            this.intensity = intensity;
        }
    }

    private static String stripSoftSuffixIfDualLut(String name) {
        if (name == null || !name.endsWith(",RETRO_FILTER_SOFT")) return null;
        String pair = name.substring(0, name.length() - ",RETRO_FILTER_SOFT".length());
        return pair.contains("_a_1.bin,") ? pair : null;
    }

    private static void installSoftFocusTemperature(ClassLoader classLoader) throws Throwable {
        Class<?> ipuAdapter = XposedHelpers.findClassIfExists("com.oplus.camera.filter.ipuadapter.FilterIpuAdapter", classLoader);
        Class<?> filterParam = XposedHelpers.findClassIfExists("com.oplus.ocs.camera.ipuapi.process.filter.entity.FilterProcessParameter", classLoader);
        if (ipuAdapter != null && filterParam != null) {
            XposedBridge.hookAllMethods(ipuAdapter, "drawFrame", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (!allowRetroRuntime()) return;
                    if (param.args != null && param.args.length > 23 && param.args[23] instanceof Float) {
                        softFocusTemp.set((Float) param.args[23]);
                    }
                }
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    softFocusTemp.remove();
                    softFocusFilterName.remove();
                }
            });
            XposedHelpers.findAndHookMethod(filterParam, "setFilterName", String.class, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    softFocusFilterName.set(param.args[0] instanceof String ? (String) param.args[0] : null);
                }
            });
            XposedHelpers.findAndHookMethod(filterParam, "setColorTemperature", float.class, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    Float live = softFocusTemp.get();
                    if (live == null || stripSoftSuffixIfDualLut(softFocusFilterName.get()) == null) return;
                    if (param.args[0] instanceof Float && (Float) param.args[0] == 0.0f) {
                        param.args[0] = live;
                    }
                }
            });
            // LightFlow step fallback
            try {
                Method lightFlow = ipuAdapter.getDeclaredMethod("getLightFlowStep");
                if (lightFlow.getReturnType() == float.class) {
                    XposedBridge.hookMethod(lightFlow, new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam param) {
                            if (param.hasThrowable() || !(param.getResult() instanceof Float) || (Float) param.getResult() > 0.0f) return;
                            if (!isRetroModeActive()) return;
                            String name = softFocusFilterName.get();
                            if (name != null && stripSoftSuffixIfDualLut(name) == null) return;
                            if (name == null && softFocusTemp.get() == null) return;
                            param.setResult(((SystemClock.uptimeMillis() % 6000) / 1000.0f) + 0.5f);
                        }
                    });
                }
            } catch (Throwable ignored) {
            }
        }

        Class<?> unitSdk = XposedHelpers.findClassIfExists("com.oplus.ocs.camera.ipusdk.processunit.filter.FilterProcessUnitSDK", classLoader);
        Class<?> keySdk = XposedHelpers.findClassIfExists("com.oplus.ocs.camera.ipusdk.processunit.filter.key.FilterProcessKeySDK", classLoader);
        if (unitSdk == null || keySdk == null) return;
        final Object keyType = XposedHelpers.getStaticObjectField(keySdk, "FILTER_TYPE");
        final Object keyIntensity = XposedHelpers.getStaticObjectField(keySdk, "INTENSITY");
        final Object keyFaceData = XposedHelpers.getStaticObjectField(keySdk, "DETECT_FACE_DATA");
        final Field entitiesField = findField(unitSdk, "mRequestEntities");
        final Field previewField = findField(unitSdk, "mPreviewSDK");
        if (entitiesField == null || previewField == null) {
            throw new IllegalStateException("FilterProcessUnitSDK fields not found");
        }
        entitiesField.setAccessible(true);
        previewField.setAccessible(true);
        final Class<?> entitiesClass = entitiesField.getType();
        final Class<?> previewClass = previewField.getType();
        final Method getProcessValue = findMethod(entitiesClass, "getProcessValue", 1);
        final Method setProcessParameter = findMethod(entitiesClass, "setProcessParameter", 2);
        final Method resetFilter = findMethod(previewClass, "resetFilter", 0);
        final Method fastUpdateFilter = findMethod(previewClass, "fastUpdateFilter", 1);
        final Method setEffectBooleanValue = findMethod(previewClass, "setEffectBooleanValue", 2);
        final Method setFaceData = findMethod(previewClass, "setFaceData", 1);
        final Method setEffectFloatValue = findMethod(previewClass, "setEffectFloatValue", 2);
        final Method setIntensity = findMethod(previewClass, "setIntensity", 1);

        XposedHelpers.findAndHookMethod(unitSdk, "drawPreview", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                if (!allowRetroRuntime()) return;
                try {
                    Object entities = entitiesField.get(param.thisObject);
                    if (entities == null) return;
                    Object ftObj = getProcessValue != null
                            ? getProcessValue.invoke(entities, keyType)
                            : XposedHelpers.callMethod(entities, "getProcessValue", keyType);
                    if (!(ftObj instanceof String)) return;
                    String ft = (String) ftObj;
                    String pair = stripSoftSuffixIfDualLut(ft);
                    if (pair == null || "portra400_sdr_gen_a_1.bin,portra400_sdr_gen_d_1.bin".equals(pair)) return;
                    Object intObj = getProcessValue != null
                            ? getProcessValue.invoke(entities, keyIntensity)
                            : XposedHelpers.callMethod(entities, "getProcessValue", keyIntensity);
                    int softInt = intObj instanceof Integer ? (Integer) intObj : 1;
                    pendingSdkSoftFocus.set(new PendingSoftFocus(param.thisObject, ft, pair, softInt));
                    if (setProcessParameter != null) setProcessParameter.invoke(entities, keyType, pair);
                    else XposedHelpers.callMethod(entities, "setProcessParameter", keyType, pair);
                } catch (Throwable t) {
                    pendingSdkSoftFocus.remove();
                }
            }
            @Override protected void afterHookedMethod(MethodHookParam param) {
                PendingSoftFocus p = pendingSdkSoftFocus.get();
                pendingSdkSoftFocus.remove();
                if (p == null || p.unitSdk != param.thisObject) return;
                try {
                    Object entities = entitiesField.get(param.thisObject);
                    if (entities != null) {
                        if (setProcessParameter != null) {
                            setProcessParameter.invoke(entities, keyType, p.originalType);
                        } else {
                            XposedHelpers.callMethod(entities, "setProcessParameter", keyType, p.originalType);
                        }
                    }
                } catch (Throwable ignored) {}
            }
        });
        XposedHelpers.findAndHookMethod(unitSdk, "drawFrame", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                PendingSoftFocus p = pendingSdkSoftFocus.get();
                if (p == null || p.unitSdk != param.thisObject) return;
                try {
                    Object previewSdk = previewField.get(param.thisObject);
                    if (previewSdk == null) return;
                    Object entities = entitiesField.get(param.thisObject);
                    byte[] face = null;
                    if (entities != null) {
                        Object value = getProcessValue != null
                                ? getProcessValue.invoke(entities, keyFaceData)
                                : XposedHelpers.callMethod(entities, "getProcessValue", keyFaceData);
                        if (value instanceof byte[]) face = (byte[]) value;
                    }
                    if (resetFilter != null) resetFilter.invoke(previewSdk);
                    else XposedHelpers.callMethod(previewSdk, "resetFilter");
                    if (fastUpdateFilter != null) fastUpdateFilter.invoke(previewSdk, p.pair);
                    else XposedHelpers.callMethod(previewSdk, "fastUpdateFilter", p.pair);
                    if (setEffectBooleanValue != null) setEffectBooleanValue.invoke(previewSdk, "Soft Focus Enable", Boolean.TRUE);
                    else XposedHelpers.callMethod(previewSdk, "setEffectBooleanValue", "Soft Focus Enable", Boolean.TRUE);
                    if (setFaceData != null) setFaceData.invoke(previewSdk, face != null ? face : EMPTY_FACE_DATA);
                    else XposedHelpers.callMethod(previewSdk, "setFaceData", face != null ? face : EMPTY_FACE_DATA);
                    if (setEffectFloatValue != null) setEffectFloatValue.invoke(previewSdk, "Soft Focus Thresh", p.intensity / 100.0f);
                    else XposedHelpers.callMethod(previewSdk, "setEffectFloatValue", "Soft Focus Thresh", p.intensity / 100.0f);
                    if (setIntensity != null) setIntensity.invoke(previewSdk, 100);
                    else XposedHelpers.callMethod(previewSdk, "setIntensity", 100);
                } catch (Throwable ignored) {}
            }
        });
    }

    private static Field findField(Class<?> cls, String name) {
        for (Class<?> c = cls; c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
            }
        }
        return null;
    }

    private static Method findMethod(Class<?> cls, String name, int paramCount) {
        for (Class<?> c = cls; c != null; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (m.getName().equals(name) && m.getParameterTypes().length == paramCount) {
                    m.setAccessible(true);
                    return m;
                }
            }
        }
        return null;
    }

    // --- 10. MainShutterButton resize geometry fix --------------------------------------------

    private static void installShutterGeometry(ClassLoader classLoader) throws Throwable {
        Class<?> cls = XposedHelpers.findClassIfExists("com.oplus.camera.control.MainShutterButton", classLoader);
        if (cls == null) return;
        boolean v713 = cls.getDeclaredField("b3").getType() == Bitmap.class;
        String[] rectNames = v713
                ? new String[]{"c3", "d3", "e3", "f3", "h3", "i3", "m3"}
                : new String[]{"b3", "c3", "d3", "e3", "g3", "h3", "l3"};
        final Field[] rectFields = new Field[rectNames.length];
        for (int i = 0; i < rectNames.length; i++) {
            Field f = cls.getDeclaredField(rectNames[i]);
            if (f.getType() != RectF.class) return;
            f.setAccessible(true);
            rectFields[i] = f;
        }
        List<Field> shaderList = new ArrayList<>();
        for (Field f : cls.getDeclaredFields()) {
            if (Shader.class.isAssignableFrom(f.getType())) {
                f.setAccessible(true);
                shaderList.add(f);
            }
        }
        final Field[] shaderFields = shaderList.toArray(new Field[0]);
        final Field paintField = cls.getDeclaredField(v713 ? "t3" : "s3");
        final Field c1Field = cls.getDeclaredField(v713 ? "k1" : "j1");
        final Field c2Field = cls.getDeclaredField(v713 ? "l1" : "k1");
        if (paintField.getType() != Paint.class || c1Field.getType() != int.class || c2Field.getType() != int.class) return;
        paintField.setAccessible(true);
        c1Field.setAccessible(true);
        c2Field.setAccessible(true);

        XposedHelpers.findAndHookMethod(cls, "onSizeChanged", int.class, int.class, int.class, int.class, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (!isRetroModeActive()) return;
                try {
                    int w = (Integer) param.args[0], h = (Integer) param.args[1];
                    int ow = (Integer) param.args[2], oh = (Integer) param.args[3];
                    if (ow <= 0 || oh <= 0 || (w == ow && h == oh)) return;
                    float dx = (w - ow) / 2.0f, dy = (h - oh) / 2.0f;
                    boolean moved = false;
                    for (Field rf : rectFields) {
                        RectF r = (RectF) rf.get(param.thisObject);
                        if (r == null || r.isEmpty()) continue;
                        boolean wasCentered = Math.abs(r.centerX() - ow / 2.0f) < 2.0f && Math.abs(r.centerY() - oh / 2.0f) < 2.0f;
                        boolean nowCentered = Math.abs(r.centerX() - w / 2.0f) < 2.0f && Math.abs(r.centerY() - h / 2.0f) < 2.0f;
                        if (wasCentered && !nowCentered) {
                            r.offset(dx, dy);
                            moved = true;
                        }
                    }
                    if (moved) {
                        for (Field sf : shaderFields) sf.set(param.thisObject, null);
                        RectF r1 = (RectF) rectFields[1].get(param.thisObject);
                        Paint p = (Paint) paintField.get(param.thisObject);
                        if (r1 != null && p != null) {
                            p.setShader(new SweepGradient(r1.centerX(), r1.centerY(),
                                    c1Field.getInt(param.thisObject), c2Field.getInt(param.thisObject)));
                        }
                        ((View) param.thisObject).invalidate();
                    }
                } catch (Throwable ignored) {
                }
            }
        });
    }

    // --- 11. POP EV bracket clamp & Quick-JPEG disable ----------------------------------------

    private static void installCaptureGuards(ClassLoader classLoader) throws Throwable {
        Class<?> retroMode = XposedHelpers.findClassIfExists("com.oplus.ocs.camera.producer.mode.RetroCameraMode", classLoader);
        if (retroMode != null) {
            XposedBridge.hookAllMethods(retroMode, "onConfigure", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (!param.hasThrowable() && param.args.length > 3 && param.args[3] != null) {
                        try {
                            XposedHelpers.setBooleanField(param.args[3], "mbSupportQuickJpeg", false);
                        } catch (Throwable ignored) {
                        }
                    }
                }
            });
            XposedBridge.hookAllMethods(retroMode, "createRequestTag", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (!param.hasThrowable() && param.getResult() != null) {
                        try {
                            XposedHelpers.setBooleanField(param.getResult(), "mbSupportQuickJpeg", false);
                        } catch (Throwable ignored) {
                        }
                    }
                }
            });
        }

        Class<?> apsProc = XposedHelpers.findClassIfExists("com.oplus.ocs.camera.consumer.ApsProcessor", classLoader);
        Class<?> reqTag = XposedHelpers.findClassIfExists("com.oplus.ocs.camera.common.util.CameraRequestTag", classLoader);
        if (apsProc != null && reqTag != null) {
            XposedHelpers.findAndHookMethod(apsProc, "createMetaItemInfo", reqTag, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    clampRetroEvBracket(param.args[0]);
                }
            });
        }
    }

    private static void clampRetroEvBracket(Object tag) {
        if (tag == null) return;
        try {
            Object mode = XposedHelpers.getObjectField(tag, "mCaptureMode");
            if (!RETRO_MODE.equals(mode)) return;
            XposedHelpers.setBooleanField(tag, "mbSupportQuickJpeg", false);
            Application app = AndroidAppHelper.currentApplication();
            if (app == null || !CAMERA_PKG.equals(app.getPackageName())) return;
            String camId = String.valueOf(XposedHelpers.getObjectField(tag, "mCameraId"));
            Range<Integer> range;
            synchronized (aeBoundsCache) {
                range = aeBoundsCache.get(camId);
                if (range == null) {
                    CameraManager cm = (CameraManager) app.getSystemService("camera");
                    if (cm != null) {
                        range = cm.getCameraCharacteristics(camId).get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE);
                        if (range != null) aeBoundsCache.put(camId, range);
                    }
                }
            }
            if (range == null) return;
            int lo = range.getLower(), hi = range.getUpper();
            if (lo > 0 || hi < 0 || lo >= hi) return;
            for (String fn : new String[]{"mCaptureEVList", "mCaptureEvList"}) {
                try {
                    int[] arr = (int[]) XposedHelpers.getObjectField(tag, fn);
                    if (arr == null || arr.length == 0 || arr.length > 128) continue;
                    boolean changed = false;
                    int[] copy = arr.clone();
                    for (int i = 0; i < copy.length; i++) {
                        if (copy[i] < lo || copy[i] > hi) {
                            copy[i] = 0;
                            changed = true;
                        }
                    }
                    if (changed) XposedHelpers.setObjectField(tag, fn, copy);
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
    }

    // --- 12. Seamless front POP blur NPE guard ------------------------------------------------

    private static void installSeamlessBlurGuard(DexSymbolFinder.CameraSymbols syms) {
        if (syms.bitmapCropCenterByScale == null) return;
        XposedBridge.hookMethod(syms.bitmapCropCenterByScale, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (!isRetroModeActive()) return;
                if (!param.hasThrowable() && param.getResult() == null && param.args[0] instanceof Bitmap) {
                    param.setResult(param.args[0]);
                }
            }
        });
        XposedBridge.log(TAG + "seamless blur guard installed");
    }

    // --- 13. Camera 7.006.430 POP scroll timeout & AI guide collision guard -------------------

    private static void installCamera430UiGuards(ClassLoader classLoader) {
        // Release stuck POP filter scroll lock on camera 7.006.430
        try {
            Class<?> s1 = XposedHelpers.findClassIfExists("im.s1", classLoader);
            if (s1 != null) {
                final Method hk = s1.getDeclaredMethod("Hk", String.class, boolean.class);
                final Field fS3 = s1.getField("s3");
                final Field fT3 = s1.getField("t3");
                XposedBridge.hookMethod(hk, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(param.args[1])) {
                            XposedHelpers.setAdditionalInstanceField(param.thisObject, "muse.popScroll", SystemClock.uptimeMillis());
                        } else {
                            XposedHelpers.removeAdditionalInstanceField(param.thisObject, "muse.popScroll");
                        }
                    }
                });
                XC_MethodHook release = new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                        if (!fS3.getBoolean(param.thisObject) || !fT3.getBoolean(param.thisObject)) return;
                        Object ts = XposedHelpers.getAdditionalInstanceField(param.thisObject, "muse.popScroll");
                        if (ts instanceof Long && SystemClock.uptimeMillis() - (Long) ts > 1600L) {
                            hk.invoke(param.thisObject, "settled POP filter timeout", false);
                        }
                    }
                };
                XposedBridge.hookMethod(s1.getDeclaredMethod("If", int.class), release);
                XposedBridge.hookMethod(s1.getDeclaredMethod("Jf", int.class), release);
                XposedBridge.hookMethod(s1.getDeclaredMethod("Vd", boolean.class, boolean.class, boolean.class, boolean.class), release);
            }
        } catch (Throwable ignored) {
        }

    }

    private static void restoreGuides(View.OnLayoutChangeListener listener) {
        for (Iterator<WeakReference<View>> it = hiddenGuides.iterator(); it.hasNext(); ) {
            View v = it.next().get();
            if (v != null) {
                v.removeOnLayoutChangeListener(listener);
                if (v.getVisibility() == View.GONE) v.setVisibility(View.VISIBLE);
            }
        }
        hiddenGuides.clear();
    }

    private static void hideGuides(Activity act, View.OnLayoutChangeListener listener) {
        for (String name : new String[]{"ai_composition_switch_button", "camera_menu_right_enter_button_ai_capture_guide"}) {
            int id = act.getResources().getIdentifier(name, "id", act.getPackageName());
            View v = id == 0 ? null : act.findViewById(id);
            if (v != null && v.getVisibility() != View.GONE) {
                v.setVisibility(View.GONE);
                v.removeOnLayoutChangeListener(listener);
                v.addOnLayoutChangeListener(listener);
                hiddenGuides.add(new WeakReference<>(v));
            }
        }
    }

    private interface Step {
        void run() throws Throwable;
    }

    private static void guard(String name, Step step) {
        try {
            step.run();
        } catch (Throwable t) {
            XposedBridge.log(TAG + name + " failed: " + t);
        }
    }
}
