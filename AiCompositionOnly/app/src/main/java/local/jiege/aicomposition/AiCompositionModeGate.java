package local.jiege.aicomposition;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewParent;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.WeakHashMap;
import android.app.AndroidAppHelper;

/**
 * AI 灵感构图（灵感构图）只保留在普通拍照入口；X9 特征配置把 ai_composition 带进更多模式后，
 * 人像、大师、视频、POP、XPAN、哈苏超清等模式也会残留/复现入口按钮，这里统一按当前相机模式门禁。
 */
public final class AiCompositionModeGate {
    private static final String TAG = "[MuseAiGate] ";
    private static final String CAMERA_PKG = "com.oplus.camera";
    private static final Set<String> ALLOWED = new HashSet<>(Arrays.asList("common", "photo"));
    private static final WeakHashMap<View, Boolean> hiddenByUs = new WeakHashMap<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile String activeMode = "";
    private static volatile int gen;
    private static int aiButtonId;
    private static int guideButtonId;
    private static int legacyLeftButtonId;
    private static boolean setVisibilityHooked;

    private AiCompositionModeGate() {}

    /** Current camera mode string, e.g. common / portrait / commonVideo / retroCamera / highPixel. */
    public static String currentMode() {
        return activeMode;
    }

    /** AI composition engine is only allowed in the same modes that may show its entry button. */
    public static boolean isActiveModeAllowed() {
        return ALLOWED.contains(activeMode);
    }

    public static void installCamera(ClassLoader loader) {
        try {
            Context ctx = AndroidAppHelper.currentApplication();
            if (ctx != null) {
                aiButtonId = ctx.getResources().getIdentifier("ai_composition_switch_button", "id", CAMERA_PKG);
                guideButtonId = ctx.getResources().getIdentifier("camera_menu_right_enter_button_ai_capture_guide", "id", CAMERA_PKG);
                legacyLeftButtonId = ctx.getResources().getIdentifier("camera_menu_left_enter_button", "id", CAMERA_PKG);
            }
            hookVisibility();
            final Method getMode = loader.loadClass("jp.a").getMethod("j");
            final Field fPresenter = loader.loadClass("nq.f").getDeclaredField("e");
            final Field fActivity = loader.loadClass("nq.f").getDeclaredField("c");
            fPresenter.setAccessible(true);
            fActivity.setAccessible(true);
            XposedBridge.hookMethod(loader.loadClass("dq.i").getDeclaredMethod("k1"), new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                    if (param.hasThrowable()) return;
                    Object presenter = fPresenter.get(param.thisObject);
                    Activity act = (Activity) fActivity.get(param.thisObject);
                    if (presenter == null || act == null) return;
                    if (aiButtonId == 0 && act.getResources() != null) {
                        aiButtonId = act.getResources().getIdentifier("ai_composition_switch_button", "id", CAMERA_PKG);
                        guideButtonId = act.getResources().getIdentifier("camera_menu_right_enter_button_ai_capture_guide", "id", CAMERA_PKG);
                        legacyLeftButtonId = act.getResources().getIdentifier("camera_menu_left_enter_button", "id", CAMERA_PKG);
                        XposedBridge.log(TAG + "resolved ids ai=" + aiButtonId + " guide=" + guideButtonId + " left=" + legacyLeftButtonId);
                    }
                    String m = (String) getMode.invoke(presenter);
                    if (m == null) return;
                    if (!m.equals(activeMode)) {
                        activeMode = m;
                        boolean allowed = ALLOWED.contains(m);
                        XposedBridge.log(TAG + "mode=" + m + " allowed=" + allowed);
                        if (!allowed) {
                            try { AiComposition.onModeChanged(false); } catch (Throwable ignored) {}
                        }
                    }
                    final int g = ++gen;
                    applyMode(act, g, 0);
                    for (long delay : new long[]{120L, 400L, 1000L, 1800L}) {
                        MAIN.postDelayed(() -> {
                            if (g == gen && !act.isDestroyed()) applyMode(act, g, 0);
                        }, delay);
                    }
                }
            });
            XposedBridge.log(TAG + "installed ai=" + aiButtonId + " guide=" + guideButtonId + " left=" + legacyLeftButtonId);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "install failed: " + t);
        }
    }

    private static void hookVisibility() {
        if (setVisibilityHooked) return;
        try {
            XposedBridge.hookAllMethods(View.class, "setVisibility", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (!(param.thisObject instanceof View) || param.args.length == 0 || !(param.args[0] instanceof Integer)) return;
                    View v = (View) param.thisObject;
                    int id = v.getId();
                    boolean legacy = legacyLeftButtonId != 0 && id == legacyLeftButtonId;
                    boolean ai = (aiButtonId != 0 && id == aiButtonId)
                            || (guideButtonId != 0 && id == guideButtonId)
                            || (id == 0 && "AICompositionEnterButton".equals(v.getClass().getSimpleName()));
                    if (!legacy && !ai) return;
                    int vis = (Integer) param.args[0];
                    if (legacy) {
                        // POP has no beauty entry; the left beauty button shares the macro button
                        // position and occasionally resurfaces above it.
                        if ("retroCamera".equals(activeMode) && vis != View.GONE) {
                            param.args[0] = View.GONE;
                            hiddenByUs.put(v, Boolean.TRUE);
                        }
                        return;
                    }
                    if (!isGuarded(v)) return;
                    boolean allow = ALLOWED.contains(activeMode);
                    if (!allow && vis != View.GONE) {
                        param.args[0] = View.GONE;
                        hiddenByUs.put(v, Boolean.TRUE);
                    } else if (allow && hiddenByUs.containsKey(v) && vis == View.GONE) {
                        // Native mode transition is requesting a hide; let photo decide normally.
                        hiddenByUs.remove(v);
                    }
                }
            });
            // Some mode panels (e.g. POP creative lens) inflate a fresh subtree with the AI button
            // already visible from XML without calling setVisibility; hide it on attach as well.
            XposedHelpers.findAndHookMethod(View.class, "onAttachedToWindow", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (!(param.thisObject instanceof View)) return;
                    View v = (View) param.thisObject;
                    int id = v.getId();
                    boolean legacy = legacyLeftButtonId != 0 && id == legacyLeftButtonId;
                    boolean ai = (aiButtonId != 0 && id == aiButtonId)
                            || (guideButtonId != 0 && id == guideButtonId)
                            || (id == 0 && "AICompositionEnterButton".equals(v.getClass().getSimpleName()));
                    if (!legacy && !ai) return;
                    boolean hide = legacy ? "retroCamera".equals(activeMode)
                            : !ALLOWED.contains(activeMode);
                    if (!hide) return;
                    if (v.getVisibility() != View.GONE) {
                        v.setVisibility(View.GONE);
                        hiddenByUs.put(v, Boolean.TRUE);
                    }
                }
            });
            // Some POP transitions reveal the button by animating alpha while visibility stays
            // VISIBLE, so keep a narrowly-filtered alpha guard as the last line of defense.
            XposedBridge.hookAllMethods(View.class, "setAlpha", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (!(param.thisObject instanceof View)) return;
                    View v = (View) param.thisObject;
                    int id = v.getId();
                    boolean legacy = legacyLeftButtonId != 0 && id == legacyLeftButtonId;
                    boolean ai = (aiButtonId != 0 && id == aiButtonId)
                            || (guideButtonId != 0 && id == guideButtonId)
                            || (id == 0 && "AICompositionEnterButton".equals(v.getClass().getSimpleName()));
                    if (!legacy && !ai) return;
                    if (legacy) {
                        if ("retroCamera".equals(activeMode) && v.getVisibility() != View.GONE) {
                            v.setVisibility(View.GONE);
                            hiddenByUs.put(v, Boolean.TRUE);
                        }
                        return;
                    }
                    if (!ALLOWED.contains(activeMode) && v.getVisibility() != View.GONE) {
                        v.setVisibility(View.GONE);
                        hiddenByUs.put(v, Boolean.TRUE);
                    }
                }
            });
            setVisibilityHooked = true;
        } catch (Throwable t) {
            XposedBridge.log(TAG + "visibility hook failed: " + t);
        }
    }

    private static boolean isGuarded(View v) {
        if (v == null) return false;
        int id = v.getId();
        if (id != 0 && (id == aiButtonId || id == guideButtonId)) return true;
        String cn = v.getClass().getSimpleName();
        return "AICompositionEnterButton".equals(cn);
    }

    private static boolean isLegacyLeft(View v) {
        return v != null && legacyLeftButtonId != 0 && v.getId() == legacyLeftButtonId;
    }

    private static void applyMode(Activity act, int g, long unused) {
        if (act == null || act.isDestroyed() || g != gen) return;
        View root = act.getWindow() == null ? null : act.getWindow().getDecorView();
        if (root == null) return;
        boolean allow = ALLOWED.contains(activeMode);
        walk(root, allow);
        if ("retroCamera".equals(activeMode)) walkHideLegacyLeft(root);
        if (allow && !hiddenByUs.isEmpty()) {
            for (View v : new java.util.ArrayList<>(hiddenByUs.keySet())) {
                if (v == null) continue;
                if (v.getVisibility() == View.GONE) {
                    try { v.setVisibility(View.VISIBLE); } catch (Throwable ignored) {}
                }
                hiddenByUs.remove(v);
            }
        }
    }


    private static void walkHideLegacyLeft(View v) {
        if (v == null) return;
        if (isLegacyLeft(v)) {
            if (v.getVisibility() != View.GONE) {
                v.setVisibility(View.GONE);
                hiddenByUs.put(v, Boolean.TRUE);
            }
            return;
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) walkHideLegacyLeft(g.getChildAt(i));
        }
    }

    private static void walk(View v, boolean allow) {
        if (v == null) return;
        if (isGuarded(v)) {
            if (!allow) {
                if (v.getVisibility() != View.GONE) {
                    v.setVisibility(View.GONE);
                    hiddenByUs.put(v, Boolean.TRUE);
                }
            } else if (hiddenByUs.remove(v) != null && v.getVisibility() == View.GONE) {
                v.setVisibility(View.VISIBLE);
            }
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) walk(g.getChildAt(i), allow);
        }
    }
}
