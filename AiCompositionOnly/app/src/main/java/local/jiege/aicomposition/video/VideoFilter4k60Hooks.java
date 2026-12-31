package local.jiege.aicomposition.video;

import android.text.TextUtils;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import local.jiege.aicomposition.DexSymbolFinder;
import local.jiege.aicomposition.FeaturePrefs;

/**
 * Normal video: keep normal (.bin) filters at 4K and at 60fps.
 * Lifts the three stock restrictions in commonVideo (up to 4K60, excluding AI video enhancement,
 * portrait retention and neon):
 *  1. ProtobufFeatureInfoImpl.getConflictFeatureList: drop feature_filter_index <-> size/fps conflicts.
 *  2. FilterPresenter.rebuildVideo: do not reset .bin filter index at 4K/60fps.
 *  3. FilterPresenter.select: call apply() + resetState() at 4K/60fps for .bin filters.
 */
public final class VideoFilter4k60Hooks {
    private static final String TAG = "[MuseVid4K60] ";
    private static final String MODE = "commonVideo";
    private static final List<String> SPEC_KEYS = Arrays.asList("pref_video_fps_key", "pref_video_size_key");
    private static final String FILTER_KEY = "feature_filter_index";
    private static final String RETENTION = "oplus_video_filter_portrait_retention";
    private static final String NEON = "oplus_video_filter_neon";

    private static volatile String activeMode;
    private static volatile WeakReference<Object> lastPresenter = new WeakReference<>(null);

    private VideoFilter4k60Hooks() {}

    public static void installCamera(ClassLoader classLoader, DexSymbolFinder.CameraSymbols syms) {
        if (!FeaturePrefs.videoFilter4k60Enabled()) {
            XposedBridge.log(TAG + "disabled by config; keeping stock");
            return;
        }
        try {
            install(classLoader, syms);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "install failed: " + t);
        }
    }

    private static void install(ClassLoader classLoader, final DexSymbolFinder.CameraSymbols syms) throws Throwable {
        if (syms.modeSwitch != null) {
            XposedBridge.hookMethod(syms.modeSwitch, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    String to = (String) param.args[1];
                    if (!TextUtils.isEmpty(to)) activeMode = to;
                }
            });
        }

        if (syms.featureKeys == null || syms.featureKey == null
                || syms.featurePresenterFeature == null || syms.featurePresenterResetState == null
                || syms.featurePresenterModeName == null || syms.filterPresenterRebuildVideo == null
                || syms.filterPresenterSelect == null || syms.filterPresenterCurrentIndex == null
                || syms.filterPresenterPreviewRequest == null || syms.filterPresenterApply == null
                || syms.filterPresenterSoftLightIndex == null || syms.filterPresenterStyleIndex == null
                || syms.filterPresenterGroupIndex == null || syms.filterPresenterTypes == null
                || syms.filterPresenterVideoIndex == null) {
            XposedBridge.log(TAG + "missing required symbols; skipping 4K60 video filter hooks");
            return;
        }

        final Object sizeKey = findFeatureKey(syms.featureKeys, syms.featureKey, "getVideoSizeFromSp");
        final Object fpsKey = findFeatureKey(syms.featureKeys, syms.featureKey, "getVideoFpsFromSp");
        final Object aiKey = findFeatureKey(syms.featureKeys, syms.featureKey, "isAiEnhancementVideoOpen");
        final int noneIndex = XposedHelpers.getStaticIntField(
                XposedHelpers.findClass("com.oplus.camera.filter.FilterUtil", classLoader), "sNoneIndex");

        Class<?> featureInfo = XposedHelpers.findClass("com.oplus.ocs.camera.configure.ProtobufFeatureInfoImpl", classLoader);
        XposedBridge.hookAllMethods(featureInfo, "getConflictFeatureList", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (!FeaturePrefs.videoFilter4k60Enabled()) return;
                if (!(param.getResult() instanceof List)) return;
                String from = String.valueOf(XposedHelpers.callMethod(param.thisObject, "getFeatureKeyName"));
                boolean fromSpec = SPEC_KEYS.contains(from);
                if (!fromSpec && !FILTER_KEY.equals(from)) return;
                Object presenter = lastPresenter.get();
                if (presenter == null) return;
                Spec current;
                try {
                    if (!MODE.equals(mode(syms, presenter))) return;
                    current = readSpec(syms, presenter, sizeKey, fpsKey, aiKey);
                } catch (Throwable t) {
                    XposedBridge.log(TAG + "conflict spec read failed: " + t);
                    return;
                }
                if (current == null || !current.allowed()) return;
                List<?> result = (List<?>) param.getResult();
                List<Object> kept = new ArrayList<>(result.size());
                for (Object item : result) {
                    Object key = XposedHelpers.callMethod(item, "getFeatureKey");
                    String to = String.valueOf(XposedHelpers.callMethod(key, "getName"));
                    boolean drop = fromSpec ? FILTER_KEY.equals(to) : SPEC_KEYS.contains(to);
                    if (!drop) kept.add(item);
                }
                if (kept.size() != result.size()) param.setResult(kept);
            }
        });

        XposedBridge.hookMethod(syms.filterPresenterRebuildVideo, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                if (!FeaturePrefs.videoFilter4k60Enabled()) return;
                Object w = param.thisObject;
                lastPresenter = new WeakReference<>(w);
                if (!MODE.equals(mode(syms, w))) return;
                Spec spec = readSpec(syms, w, sizeKey, fpsKey, aiKey);
                if (spec == null || !spec.allowed()) return;
                int index = (Integer) syms.filterPresenterCurrentIndex.invoke(w);
                String type = type(syms, w, index);
                if (type == null || RETENTION.equals(type) || NEON.equals(type)) return;
                Object request = syms.filterPresenterPreviewRequest.invoke(w);
                XposedHelpers.callMethod(request, "setVideoRetentionState", false);
                XposedHelpers.callMethod(request, "setVideoNeonState", false);
                syms.filterPresenterVideoIndex.setInt(w, index);
                param.setResult(null);
            }
        });

        XposedBridge.hookMethod(syms.filterPresenterSelect, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                if (!FeaturePrefs.videoFilter4k60Enabled()) return;
                Object w = param.thisObject;
                lastPresenter = new WeakReference<>(w);
                if (!MODE.equals(mode(syms, w))) return;
                int index = (Integer) param.args[0];
                if (index <= 0 || index <= noneIndex || (Integer) syms.filterPresenterCurrentIndex.invoke(w) != index) return;
                String type = type(syms, w, index);
                if (type == null || !type.endsWith(".bin")) return;
                Spec spec = readSpec(syms, w, sizeKey, fpsKey, aiKey);
                if (spec == null || !spec.allowed() || (!spec.is4k() && spec.fps != 60)) return;
                syms.filterPresenterApply.invoke(w, index,
                        syms.filterPresenterSoftLightIndex.invoke(w),
                        syms.filterPresenterStyleIndex.invoke(w),
                        syms.filterPresenterGroupIndex.invoke(w));
                syms.featurePresenterResetState.invoke(w);
            }
        });

        XposedBridge.log(TAG + "installed");
    }

    private static String mode(DexSymbolFinder.CameraSymbols syms, Object presenter) throws IllegalAccessException {
        return String.valueOf(syms.featurePresenterModeName.get(presenter));
    }

    private static String type(DexSymbolFinder.CameraSymbols syms, Object presenter, int index) throws Throwable {
        Object types = syms.filterPresenterTypes.invoke(presenter);
        if (!(types instanceof List) || index < 0 || index >= ((List<?>) types).size()) return null;
        return String.valueOf(((List<?>) types).get(index));
    }

    private static Object findFeatureKey(Class<?> holder, Class<?> keyType, String name) throws IllegalAccessException {
        for (Field field : holder.getDeclaredFields()) {
            if (!Modifier.isStatic(field.getModifiers()) || field.getType() != keyType) continue;
            field.setAccessible(true);
            Object key = field.get(null);
            if (key != null && hasStringField(key, name)) return key;
        }
        throw new IllegalStateException("feature key not found: " + name);
    }

    private static boolean hasStringField(Object obj, String value) throws IllegalAccessException {
        for (Class<?> c = obj.getClass(); c != null; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (f.getType() == String.class && !Modifier.isStatic(f.getModifiers())) {
                    f.setAccessible(true);
                    if (value.equals(f.get(obj))) return true;
                }
            }
        }
        return false;
    }

    private static Spec readSpec(DexSymbolFinder.CameraSymbols syms, Object presenter,
            Object sizeKey, Object fpsKey, Object aiKey) throws Throwable {
        Object size = syms.featurePresenterFeature.invoke(presenter, "com.oplus.camera.feature.video_size", sizeKey, "");
        Object fps = syms.featurePresenterFeature.invoke(presenter, "com.oplus.configure.video.fps", fpsKey, 30);
        Object ai = syms.featurePresenterFeature.invoke(presenter, "com.oplus.camera.feature.ai_enhancement_video", aiKey, Boolean.FALSE);
        if (!(fps instanceof Integer) || !(ai instanceof Boolean)) return null;
        Spec spec = new Spec();
        spec.size = String.valueOf(size);
        spec.fps = (Integer) fps;
        spec.ai = (Boolean) ai;
        return spec;
    }

    private static final class Spec {
        String size;
        int fps;
        boolean ai;

        boolean is4k() {
            return "video_size_4kuhd".equals(size);
        }

        boolean allowed() {
            return !ai && fps <= 60 && (is4k() || "video_size_1080p".equals(size));
        }
    }
}
