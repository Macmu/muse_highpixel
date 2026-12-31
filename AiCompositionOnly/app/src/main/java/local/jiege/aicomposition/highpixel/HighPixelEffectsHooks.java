package local.jiege.aicomposition.highpixel;

import android.content.res.Resources;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import local.jiege.aicomposition.AiCompositionModeGate;
import local.jiege.aicomposition.DexSymbolFinder;
import local.jiege.aicomposition.FeaturePrefs;

/**
 * Hasselblad HighPixel ("哈苏超清" / highPixel): unlock photo mode's filters, palette and soft light.
 *
 * The BeautyModel fallback ("highPixel" -> "common") is gated by highpixel_effects_enable; when
 * disabled, stock behavior runs first and the fallback is only retried if the stock lookup throws.
 * All visible UI entries, preview palette engine, filter lists and soft light hooks are strictly
 * gated by FeaturePrefs.highPixelEffectsEnabled().
 *
 * capture_defer is disabled only while the camera is in highPixel mode via a scoped hook on
 * sa.d.b(), keeping stock deferred capture enabled in photo/portrait/video/POP modes.
 */
public final class HighPixelEffectsHooks {
    private static final String TAG = "[MuseHighPixelFx] ";
    private static final String MODE = "highPixel";
    private static final String FILTER_PROCESS = "pref_filter_process_key";
    private static final String FILTER_MENU = "pref_filter_menu";
    private static final String PALETTE = "key_support_palette";

    private static final Set<String> answered = Collections.synchronizedSet(new HashSet<>());
    private static volatile int resModeName = 0x7f110380;      // fallback string/camera_hasselblad_super_definition
    private static volatile int resShortcutName = 0x7f1106f2;  // fallback string/camera_shortcut_hasselblad_super_definition
    private static volatile boolean nameIdsResolved;
    private static final String MODE_SHORT_NAME = "超清";
    private static boolean deferHooked;
    private static boolean modeNameHooked;

    private HighPixelEffectsHooks() {}

    /** Install the highPixel-scoped capture_defer guard even if symbol lookup fails. */
    public static void installCaptureDeferScope(ClassLoader classLoader) {
        guard("capture-defer-scope", () -> hookHighPixelCaptureDefer(classLoader));
    }

    /** Shorten the highPixel/hasselblad mode label from "哈苏超清" to "超清". */
    public static void installShortModeName() {
        guard("short-mode-name", HighPixelEffectsHooks::hookShortModeName);
    }

    private static void resolveNameIds(Resources res) {
        if (nameIdsResolved || res == null) return;
        synchronized (HighPixelEffectsHooks.class) {
            if (nameIdsResolved) return;
            try {
                int id = res.getIdentifier("camera_hasselblad_super_definition", "string", "com.oplus.camera");
                if (id != 0) resModeName = id;
                id = res.getIdentifier("camera_shortcut_hasselblad_super_definition", "string", "com.oplus.camera");
                if (id != 0) resShortcutName = id;
                if (resModeName != 0 && resShortcutName != 0) {
                    nameIdsResolved = true;
                    XposedBridge.log(TAG + "mode name resource ids resolved=" + resModeName + "/" + resShortcutName);
                }
            } catch (Throwable ignored) {}
        }
    }

    private static void hookShortModeName() {
        if (modeNameHooked) return;
        final XC_MethodHook nameHook = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (!FeaturePrefs.highPixelEffectsEnabled()) return;
                if (param.args == null || param.args.length == 0 || !(param.args[0] instanceof Integer)) return;
                if (!nameIdsResolved && param.thisObject instanceof Resources) {
                    resolveNameIds((Resources) param.thisObject);
                }
                int id = (Integer) param.args[0];
                if (id == resModeName || id == resShortcutName) {
                    param.setResult(MODE_SHORT_NAME);
                }
            }
        };
        XposedBridge.hookAllMethods(Resources.class, "getString", nameHook);
        XposedBridge.hookAllMethods(Resources.class, "getText", nameHook);
        modeNameHooked = true;
        XposedBridge.log(TAG + "mode name shortened to " + MODE_SHORT_NAME + " ids=" + resModeName + "/" + resShortcutName);
    }

    public static void installCamera(ClassLoader classLoader, DexSymbolFinder.CameraSymbols syms) {
        // Capture-defer suppression must only apply in highPixel mode; keep stock capture_defer
        // enabled for ordinary photo/portrait/video/POP modes.
        guard("capture-defer-scope", () -> hookHighPixelCaptureDefer(classLoader));

        // Guard BeautyModel; when effects are disabled only fall back if stock lookup throws.
        if (syms.beautyModel != null) {
            guard("beauty-model", () -> hookBeautyModel(syms.beautyModel));
        }

        if (!FeaturePrefs.highPixelEffectsEnabled()) {
            XposedBridge.log(TAG + "disabled by config; keeping stock highPixel UI");
            return;
        }

        if (syms.highPixelMode != null && syms.lut3dPaletteMode != null) {
            guard("mode-entries", () -> hookEntries(syms.highPixelMode, syms.lut3dPaletteMode));
            guard("preview-palette", () -> hookPreviewPalette(syms.lut3dPaletteMode));
        }
        if (!syms.filterModesIsFilterMode.isEmpty()) {
            guard("filter-modes", () -> hookFilterModes(syms.filterModesIsFilterMode));
        }
        if (syms.palettePreview != null && syms.palettePreviewFlag != null
                && syms.palettePreviewRequest != null && syms.lut3dPaletteMode != null) {
            guard("palette-preview-engine", () -> hookPalettePreview(
                    syms.palettePreview, syms.palettePreviewFlag, syms.palettePreviewRequest, syms.lut3dPaletteMode));
        }
        if (syms.modeNeedBasicToneLut != null && syms.highPixelMode != null) {
            guard("preview-lut-texture", () -> hookLutTexture(syms.modeNeedBasicToneLut, syms.highPixelMode));
        }
        if (!syms.softLightTypesForMode.isEmpty()) {
            guard("soft-light-lists", () -> hookSoftLightLists(syms.softLightTypesForMode));
        }
        if (syms.filterPresenterCaptureRequest != null && syms.filterPresenterSoftLightIndex != null
                && syms.featurePresenterModeName != null && syms.stageBuilder != null && syms.stageRequestPut != null) {
            guard("soft-light-capture", () -> hookSoftLightCapture(classLoader, syms));
        }
        if (syms.modeEffectEntry != null && syms.highPixelMode != null) {
            guard("entry-button", () -> hookEntryButton(syms.modeEffectEntry, syms.highPixelMode));
        }
        XposedBridge.log(TAG + "installed");
    }

    private static boolean paletteConfigured(Method paletteMode) throws Throwable {
        return (Boolean) XposedBridge.invokeOriginalMethod(paletteMode, null, new Object[]{"common"});
    }

    private static void hookEntries(Class<?> mode, final Method paletteMode) {
        XposedHelpers.findAndHookMethod(mode, "getSupportFunction", String.class, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                String key = (String) param.args[0];
                if (!FILTER_PROCESS.equals(key) && !FILTER_MENU.equals(key) && !PALETTE.equals(key)) return;
                if (!FeaturePrefs.highPixelEffectsEnabled()) return;
                Boolean answer = PALETTE.equals(key) ? paletteConfigured(paletteMode) : Boolean.TRUE;
                param.setResult(answer);
                if (answered.add(key + "=" + answer)) {
                    XposedBridge.log(TAG + "mode answers " + key + "=" + answer);
                }
            }
        });
    }

    private static void hookPreviewPalette(final Method paletteMode) {
        XposedBridge.hookMethod(paletteMode, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                if (!MODE.equals(param.args[0]) || !FeaturePrefs.highPixelEffectsEnabled()) return;
                Boolean answer = paletteConfigured(paletteMode);
                param.setResult(answer);
                if (answered.add("previewPalette=" + answer)) {
                    XposedBridge.log(TAG + "preview palette gate for highPixel=" + answer);
                }
            }
        });
    }

    private static void hookPalettePreview(Class<?> engine, final Field flag, final Field request, final Method paletteMode) {
        flag.setAccessible(true);
        request.setAccessible(true);
        XposedBridge.hookAllMethods(engine, "createEngine", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                Object owner = request.get(param.thisObject);
                if (owner == null || !MODE.equals(XposedHelpers.callMethod(owner, "getCapModeName"))) return;
                if (!FeaturePrefs.highPixelEffectsEnabled() || !paletteConfigured(paletteMode)) return;
                if (!flag.getBoolean(param.thisObject)) {
                    flag.setBoolean(param.thisObject, true);
                    if (answered.add("previewEngine")) {
                        XposedBridge.log(TAG + "preview palette engine enabled for highPixel");
                    }
                }
            }
        });
    }

    private static void hookLutTexture(Method base, Class<?> mode) {
        final Method own;
        try {
            own = mode.getDeclaredMethod(base.getName());
        } catch (NoSuchMethodException inherited) {
            return;
        }
        XposedBridge.hookMethod(own, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (Boolean.TRUE.equals(param.getResult()) || !FeaturePrefs.highPixelEffectsEnabled()) return;
                if (Boolean.TRUE.equals(XposedHelpers.callMethod(param.thisObject, "getSupportFunction", PALETTE))) {
                    param.setResult(Boolean.TRUE);
                    if (answered.add("lutTexture")) {
                        XposedBridge.log(TAG + "preview lut texture enabled for highPixel");
                    }
                }
            }
        });
    }

    private static void hookHighPixelCaptureDefer(ClassLoader classLoader) {
        if (deferHooked) return;
        final Class<?> vendor = XposedHelpers.findClassIfExists("sa.d", classLoader);
        if (vendor == null) {
            XposedBridge.log(TAG + "capture_defer helper sa.d not found; keeping config value");
            return;
        }
        try {
            XposedHelpers.findAndHookMethod(vendor, "b", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (MODE.equals(AiCompositionModeGate.currentMode())) {
                        param.setResult(Boolean.FALSE);
                    }
                }
            });
            deferHooked = true;
            XposedBridge.log(TAG + "capture_defer scoped: disabled only in highPixel mode");
        } catch (Throwable t) {
            XposedBridge.log(TAG + "capture_defer scope hook failed: " + t);
        }
    }

    private static void hookBeautyModel(Class<?> model) {
        int hooked = 0;
        for (Method method : model.getDeclaredMethods()) {
            Class<?>[] types = method.getParameterTypes();
            boolean hasString = false;
            for (Class<?> type : types) hasString |= type == String.class;
            if (!hasString || method.isSynthetic()) continue;
            method.setAccessible(true);
            XposedBridge.hookMethod(method, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (!FeaturePrefs.highPixelEffectsEnabled()) return;
                    for (int i = 0; i < param.args.length; i++) {
                        if (MODE.equals(param.args[i])) param.args[i] = "common";
                    }
                }
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (!param.hasThrowable() || FeaturePrefs.highPixelEffectsEnabled()) return;
                    Object[] fallbackArgs = param.args != null ? param.args.clone() : null;
                    if (fallbackArgs == null) return;
                    boolean changed = false;
                    for (int i = 0; i < fallbackArgs.length; i++) {
                        if (MODE.equals(fallbackArgs[i])) {
                            fallbackArgs[i] = "common";
                            changed = true;
                        }
                    }
                    if (!changed) return;
                    try {
                        Object result = XposedBridge.invokeOriginalMethod(param.method, param.thisObject, fallbackArgs);
                        param.setResult(result);
                    } catch (Throwable ignored) {}
                }
            });
            hooked++;
        }
        XposedBridge.log(TAG + "beauty model guard hooked=" + hooked);
    }

    private static void hookEntryButton(Method entry, final Class<?> mode) {
        // Real filter/palette entry switch resolved by DexSymbolFinder (BaseMode.e7 in 7.006.430).
        XposedBridge.hookMethod(entry, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (!mode.isInstance(param.thisObject) || !FeaturePrefs.highPixelEffectsEnabled()) return;
                if (Boolean.TRUE.equals(param.getResult())) return;
                param.setResult(Boolean.TRUE);
                if (answered.add("entryButton")) {
                    XposedBridge.log(TAG + "right-hand effect entry enabled for highPixel (method=" + param.method.getName() + ")");
                }
            }
        });
    }

    private static void hookFilterModes(List<Method> candidates) {
        int hooked = 0;
        for (Method method : candidates) {
            if (method.getDeclaringClass().getName().startsWith("com.oplus.camera.statistics.")) continue;
            XposedBridge.hookMethod(method, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (MODE.equals(param.args[0]) && FeaturePrefs.highPixelEffectsEnabled()) {
                        param.setResult(Boolean.TRUE);
                    }
                }
            });
            hooked++;
        }
        XposedBridge.log(TAG + "filter modes hooked=" + hooked);
    }

    private static void hookSoftLightLists(List<Method> lists) {
        for (Method method : lists) {
            XposedBridge.hookMethod(method, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (MODE.equals(param.args[1]) && FeaturePrefs.highPixelEffectsEnabled()) {
                        param.args[1] = "common";
                    }
                }
            });
        }
    }

    private static void hookSoftLightCapture(ClassLoader classLoader, final DexSymbolFinder.CameraSymbols syms) {
        final Class<?> util = XposedHelpers.findClass("com.oplus.camera.filter.FilterUtil", classLoader);
        final Class<?> parameter = XposedHelpers.findClass("com.oplus.ocs.camera.CameraParameter", classLoader);
        final Object openKey = XposedHelpers.getStaticObjectField(parameter, "SOFT_LIGHT_OPEN");
        XposedBridge.hookMethod(syms.filterPresenterCaptureRequest, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                if (param.hasThrowable() || !FeaturePrefs.highPixelEffectsEnabled()) return;
                if (!MODE.equals(syms.featurePresenterModeName.get(param.thisObject))) return;
                int index = (Integer) syms.filterPresenterSoftLightIndex.invoke(param.thisObject);
                if (index == XposedHelpers.getStaticIntField(util, "sSoftLightNoneIndex")) return;
                Object builder = syms.stageBuilder.get(param.args[0]);
                if (builder != null) {
                    syms.stageRequestPut.invoke(builder, openKey, Boolean.TRUE);
                    if (answered.add("captureSoftLight")) {
                        XposedBridge.log(TAG + "soft light opened for highPixel capture index=" + index);
                    }
                }
            }
        });
    }

    private static void guard(String name, Runnable action) {
        try {
            action.run();
        } catch (Throwable t) {
            XposedBridge.log(TAG + name + " failed: " + t);
        }
    }
}
