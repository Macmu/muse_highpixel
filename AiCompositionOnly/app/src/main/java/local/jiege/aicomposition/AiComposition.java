package local.jiege.aicomposition;

import android.app.Application;
import android.content.Context;
import android.hardware.HardwareBuffer;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * AI 灵感构图 through the cloud (standalone LSPosed build, derived from OmniCam Opus).
 *
 * Follows the camera's original composition flow: one cloud suggestion per round is delivered to the
 * camera's own state machine, which handles the guide, auto zoom, crop preview and completion itself.
 * This module only supplies the missing cloud engine and a locked tracker.
 */
public final class AiComposition {
    private static final String TAG = "[AiComposition] ";
    private static final String HELPER = "com.oplus.ocs.camera.OplusAICompositionHelper";
    /** A camera APK scan is only worth this much; past it the streaming buffer is used instead. */
    private static final long SCAN_BUDGET_MS = 20000;

    private static final Object stateLock = new Object();
    private static volatile boolean delivered;
    /** True while the current composition round is waiting for the cloud. */
    private static volatile boolean pending;
    private static volatile int roundGen;
    /** The camera's failure callback (zb.v$a) captured from the premature native abort. */
    private static volatile Object failCallback;
    private static Handler timeoutHandler;
    private static Runnable timeoutTask;
    private static volatile int lastFrameW, lastFrameH;
    /** The preview frame the composition processor is working on, for the cloud request. */
    private static final ThreadLocal<HardwareBuffer> FRAME = new ThreadLocal<>();
    /** Latest target pixel on the tracking frame. */
    private static volatile float[] last = {0f, 0f};
    private static volatile float[] trackAtt;
    /** yb.o3 instance captured from preview M2; its CompositionViewDelegate can show native hints. */
    private static volatile Object o3Ref;
    private static volatile int macroTipResId = 0x7f11005f;

    private AiComposition() {}

    public static void installCamera(ClassLoader loader, String cameraApkPath) {
        AiCompositionCloud.setClassLoader(loader);
        XposedBridge.log(TAG + "cloud composition on");
        Class<?> helper;
        try {
            helper = loader.loadClass(HELPER);
        } catch (Throwable error) {
            XposedBridge.log(TAG + "composition engine unavailable: " + error);
            return;
        }
        guard("focus probe", () -> {
            FocusGuard.install(loader);
            try {
                Class<?> rstr = loader.loadClass("com.oplus.camera.feature.aicomposition.R$string");
                macroTipResId = rstr.getField("ai_composition_macro_tips").getInt(null);
                XposedBridge.log(TAG + "close-distance tip res=0x" + Integer.toHexString(macroTipResId));
            } catch (Throwable error) {
                XposedBridge.log(TAG + "close-distance tip resource fallback: " + error);
            }
        });
        guard("frame source", () -> installFrameSource(loader, cameraApkPath));
        guard("streaming", () -> installStreaming(helper, loader));
        guard("point space", () -> installPointSpaceProbe(loader));
        guard("zoom probe", () -> installZoomProbe(loader));
        guard("point defaults", () -> installPointDefaults(loader));
        guard("tracker", () -> installTracker(helper));
        guard("reset", () -> installReset(helper));
        guard("early guard", () -> installEarlyGuard(loader));
        guard("track accept guard", () -> installTrackAcceptGuard(loader));
    }

    /**
     * Mode gate callback: leaving photo/portrait must cancel any in-flight cloud round and release
     * the camera side spinner/failure callback, so video/master/POP/highPixel never receive a late
     * composition suggestion.
     */
    static void onModeChanged(boolean allowed) {
        if (allowed) return;
        final int gen;
        final Object cb;
        synchronized (stateLock) {
            if (!pending && !delivered) return;
            gen = roundGen;
            pending = false;
            delivered = false;
            cancelTimeoutLocked();
            cb = failCallback;
            failCallback = null;
        }
        AiCompositionCloud.reset();
        XposedBridge.log(TAG + "round cancelled by mode change gen=" + gen);
        if (cb != null) invokeFailureCallback(gen, cb);
    }

    private interface Step {
        void run() throws Throwable;
    }

    private static void guard(String name, Step step) {
        try {
            step.run();
        } catch (Throwable error) {
            XposedBridge.log(TAG + name + " failed: " + error);
        }
    }

    /** The processor's entry sees the RGBA preview frame the engine's buffer was made from. */
    private static void installFrameSource(ClassLoader loader, String cameraApkPath) {
        // Fast path for the device's camera build: hook zb.v#g immediately so tapping composition
        // during the first seconds after camera launch cannot hit an unbound frame. The dex scan
        // (which took ~5.5 s on Find X8 Ultra) remains as a fallback for other builds.
        Method known = findKnownFeed(loader);
        if (known != null && hookFeed(known, true)) return;
        Thread scanner = new Thread(() -> {
            long start = SystemClock.elapsedRealtime();
            Method feed = FeedFinder.findFeedMethod(loader, cameraApkPath, SCAN_BUDGET_MS);
            XposedBridge.log(TAG + "feed scan took " + (SystemClock.elapsedRealtime() - start) + " ms");
            if (feed == null) {
                XposedBridge.log(TAG + "feed method not found; falling back to streaming buffer");
                return;
            }
            hookFeed(feed, false);
        }, "AiCompositionFeedScan");
        scanner.setDaemon(true);
        scanner.setPriority(Thread.MIN_PRIORITY);
        scanner.start();
    }

    private static Method findKnownFeed(ClassLoader loader) {
        try {
            Class<?> cls = loader.loadClass("zb.v");
            for (Method m : cls.getDeclaredMethods()) {
                if (!"g".equals(m.getName()) || m.getParameterCount() != 11) continue;
                Class<?>[] p = m.getParameterTypes();
                if (m.getReturnType() == void.class && p[0] == HardwareBuffer.class && p[1] == HardwareBuffer.class) {
                    return m;
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static boolean hookFeed(Method feed, boolean known) {
        try {
            XposedBridge.hookMethod(feed, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    // The second buffer is the RGBA preview frame; the first (RGB) copies out empty.
                    Object frame = param.args.length > 1 ? param.args[1] : null;
                    if (frame instanceof HardwareBuffer) {
                        HardwareBuffer hb = (HardwareBuffer) frame;
                        int fw = hb.getWidth(), fh = hb.getHeight();
                        if (fw != lastFrameW || fh != lastFrameH) {
                            lastFrameW = fw; lastFrameH = fh;
                            XposedBridge.log(TAG + "frame " + fw + "x" + fh + " delivered=" + delivered);
                        }
                        FRAME.set(hb);
                    }
                }
            });
            XposedBridge.log(TAG + (known ? "known feed method hooked: " : "feed method hooked: ")
                + feed.getDeclaringClass().getName() + "#" + feed.getName()
                + " (" + feed.getParameterCount() + " args)");
            return true;
        } catch (Throwable error) {
            XposedBridge.log(TAG + "feed method hook failed: " + error);
            return false;
        }
    }

    /**
     * Streaming composition: the hook returns at once and the cloud's suggestion is delivered to the
     * callback from the worker thread, so a slow answer costs the camera nothing.
     */
    private static void installStreaming(Class<?> helper, ClassLoader loader) throws Exception {
        Class<?> callback = loader.loadClass(HELPER + "$CompositionStreamCallback");
        XposedHelpers.findAndHookMethod(helper, "runCompositionStreaming", HardwareBuffer.class, callback, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                if (!AiCompositionModeGate.isActiveModeAllowed()) {
                    // Entry is only valid in photo/portrait. Do not intercept or upload frames in
                    // video/master/POP/highPixel; let the camera fail this round cleanly.
                    param.setResult(Boolean.FALSE);
                    XposedBridge.log(TAG + "composition skipped: mode not allowed mode="
                            + AiCompositionModeGate.currentMode());
                    return;
                }
                // The stock native engine reports "not started" on this device, which makes the camera
                // abort the round immediately ("暂无构图推荐"). Accept the frame ourselves and stream
                // the cloud suggestion through the callback later.
                param.setResult(Boolean.TRUE);
                Object argument = param.args[0];
                final Object listener = param.args[1];
                if (!(argument instanceof HardwareBuffer) || listener == null) return;
                final int gen;
                synchronized (stateLock) {
                    if (delivered || pending) return;
                    pending = true;
                    failCallback = null;
                    gen = roundGen;
                    scheduleTimeoutLocked(gen);
                }
                HardwareBuffer frame = FRAME.get();
                FRAME.remove();
                if (frame == null || frame.isClosed()) frame = (HardwareBuffer) argument;
                if (frame.isClosed()) {
                    failRound(gen, "frame closed");
                    return;
                }
                final float baseZoom = currentZoom();
                final Context ctx = context();
                if (ctx == null) {
                    failRound(gen, "no context");
                    return;
                }
                final FocusGuard.Snapshot focus = FocusGuard.snapshot(baseZoom);
                XposedBridge.log(TAG + "round start gen=" + gen + " base=" + baseZoom
                    + " frame=" + frame.getWidth() + "x" + frame.getHeight()
                    + " focus=[" + focus + "]");
                if (focus.valid && focus.tooClose && !FocusGuard.anyLensCanFocus(focus)) {
                    failRound(gen, "too_close");
                    return;
                }
                boolean started = AiCompositionCloud.suggestAsync(ctx, frame, baseZoom, new AiCompositionCloud.Answer() {
                    @Override public void onSuccess(String json) {
                        onCloudSuccess(gen, listener, json);
                    }
                    @Override public void onFailure(String reason) {
                        failRound(gen, reason);
                    }
                });
                if (!started) failRound(gen, "cloud request not started");
            }
        });
    }

    private static void scheduleTimeoutLocked(final int gen) {
        if (timeoutHandler == null) timeoutHandler = new Handler(Looper.getMainLooper());
        cancelTimeoutLocked();
        timeoutTask = () -> failRound(gen, "round timeout after " + AiCompositionCloud.ROUND_TIMEOUT_MS + " ms");
        timeoutHandler.postDelayed(timeoutTask, AiCompositionCloud.ROUND_TIMEOUT_MS);
    }

    private static void cancelTimeoutLocked() {
        if (timeoutHandler != null && timeoutTask != null) timeoutHandler.removeCallbacks(timeoutTask);
        timeoutTask = null;
    }

    private static void onCloudSuccess(int gen, Object listener, String json) {
        if (!AiCompositionModeGate.isActiveModeAllowed()) {
            failRound(gen, "mode_not_allowed");
            return;
        }
        final float zoomNow = currentZoom();
        final FocusGuard.Snapshot focusNow = FocusGuard.snapshot(zoomNow);
        final float targetAbs = AiCompositionCloud.lastTargetAbs;
        if (focusNow.valid && targetAbs > 0.1f && !FocusGuard.lensCanFocus(targetAbs, focusNow)) {
            XposedBridge.log(TAG + "focus guard before delivery: base=" + zoomNow + " target=" + targetAbs
                + " tooClose=" + focusNow.tooClose + " focus=[" + focusNow + "]");
            failRound(gen, "too_close");
            return;
        }
        final Object failCb;
        synchronized (stateLock) {
            if (gen != roundGen || !pending || delivered) {
                XposedBridge.log(TAG + "late cloud result dropped gen=" + gen + " current=" + roundGen
                    + " pending=" + pending + " delivered=" + delivered);
                return;
            }
            pending = false;
            delivered = true;
            cancelTimeoutLocked();
            failCb = failCallback;
            failCallback = null;
        }
        requestedZoomAbs = AiCompositionCloud.lastTargetAbs;
        try {
            XposedHelpers.callMethod(listener, "onEvent", 1, json);
            XposedHelpers.callMethod(listener, "onEvent", 2, json);
            XposedBridge.log(TAG + "suggestion delivered " + json);
            scheduleLensApplyCheck(gen, requestedZoomAbs);
        } catch (Throwable error) {
            XposedBridge.log(TAG + "callback failed: " + error);
            if (failCb != null) invokeFailureCallback(gen, failCb);
        }
    }

    /** Confirm the camera actually reached the target zoom / physical lens after delivery. */
    private static void scheduleLensApplyCheck(final int gen, final float targetAbs) {
        if (timeoutHandler == null) return;
        for (long delay : new long[]{900L, 2200L}) {
            timeoutHandler.postDelayed(() -> {
                if (gen != roundGen || !AiCompositionModeGate.isActiveModeAllowed()) return;
                float z = currentZoom();
                FocusGuard.Snapshot fs = FocusGuard.snapshot(z);
                XposedBridge.log(TAG + "lens apply check target=" + Math.round(targetAbs * 100f) / 100f
                    + " zoom=" + Math.round(z * 100f) / 100f + " focus=[" + fs + "]");
            }, delay);
        }
    }

    /** Cloud gave up or the watchdog expired: give the round back to the camera's failure path. */
    private static void failRound(final int gen, final String reason) {
        final Object cb;
        synchronized (stateLock) {
            if (gen != roundGen || !pending || delivered) return;
            pending = false;
            cancelTimeoutLocked();
            cb = failCallback;
            failCallback = null;
        }
        XposedBridge.log(TAG + "round failed gen=" + gen + ": " + reason);
        if (cb != null) invokeFailureCallback(gen, cb);
        // If cb is null the camera's own abort callback has not arrived yet; because pending is now
        // false the early guard lets it through and the camera exits the spinner itself.
        if ("too_close".equals(reason)) scheduleCloseTip(gen);
    }

    /** Mirrors the stock composition engine's "距离太近，移远一点再构图" hint after leaving the spinner. */
    private static void scheduleCloseTip(final int gen) {
        Runnable show = () -> {
            Object o3 = o3Ref;
            if (o3 == null) {
                XposedBridge.log(TAG + "close-distance tip skipped: presenter unavailable");
                return;
            }
            try {
                Object delegate = XposedHelpers.getObjectField(o3, "Q");
                if (delegate != null) {
                    XposedHelpers.callMethod(delegate, "n1", macroTipResId);
                    XposedBridge.log(TAG + "close-distance tip shown res=0x" + Integer.toHexString(macroTipResId));
                }
            } catch (Throwable error) {
                XposedBridge.log(TAG + "close-distance tip failed: " + error);
            }
        };
        if (timeoutHandler != null) timeoutHandler.postDelayed(show, 220);
        else {
            Handler h = new Handler(Looper.getMainLooper());
            h.postDelayed(show, 220);
        }
    }

    private static void invokeFailureCallback(final int gen, final Object cb) {
        Runnable run = () -> {
            if (gen != roundGen) return;
            try {
                // zb.v$a.b(0) is exactly what the native a9 lambda (mode 5) invokes on failure.
                XposedHelpers.callMethod(cb, "b", 0);
                XposedBridge.log(TAG + "camera failure callback delivered");
            } catch (Throwable error) {
                XposedBridge.log(TAG + "camera failure callback failed: " + error);
            }
        };
        if (timeoutHandler != null && Looper.myLooper() != Looper.getMainLooper()) timeoutHandler.post(run);
        else run.run();
    }

    /** The camera treats started=false (or a late callback) as failure; keep the round alive until the cloud answers. */
    private static void installEarlyGuard(ClassLoader loader) throws Exception {
        final Class<?> a9 = loader.loadClass("com.oplus.camera.a9");
        XposedHelpers.findAndHookMethod(a9, "accept", Object.class, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                int mode = XposedHelpers.getIntField(param.thisObject, "a");
                Object arg = param.args[0];
                if (mode == 5 && arg != null && arg.getClass().getName().equals("yb.o3$c")) {
                    boolean swallow = false;
                    synchronized (stateLock) {
                        if (pending && !delivered) {
                            failCallback = arg;
                            swallow = true;
                            XposedBridge.log(TAG + "guarded premature composition abort");
                        } else if (delivered) {
                            swallow = true;
                            XposedBridge.log(TAG + "dropped late composition abort after delivery");
                        }
                    }
                    if (swallow) param.setResult(null);
                }
            }
        });
    }

    private static String arr(float[] a) {
        if (a == null) return "null";
        StringBuilder b = new StringBuilder("[");
        for (int i = 0; i < a.length; i++) { if (i > 0) b.append(","); b.append(a[i]); }
        return b.append("]").toString();
    }

    /**
     * yb.o3.M2 publishes the live camera zoom into CompositionStateMachine.m on every preview frame.
     * Reading it lets the cloud request and the tracker use the real absolute zoom (1x/3x/6x included).
     */
    /** True while a composition round is waiting for the cloud or tracking its delivered target. */
    static boolean isSessionActive() {
        return pending || delivered;
    }

    private static void installZoomProbe(ClassLoader loader) throws Exception {
        Class<?> o3 = XposedHelpers.findClassIfExists("yb.o3", loader);
        Class<?> frame = XposedHelpers.findClassIfExists("fb.e", loader);
        Class<?> glj = XposedHelpers.findClassIfExists("com.oplus.camera.common.gl.j", loader);
        Class<?> glk = XposedHelpers.findClassIfExists("com.oplus.camera.common.gl.k", loader);
        if (o3 == null || frame == null || glj == null || glk == null) {
            XposedBridge.log(TAG + "zoom probe classes missing");
            return;
        }
        XposedHelpers.findAndHookMethod(o3, "M2", frame, glj, glk, int.class, int.class, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                // This runs on every preview frame. Leave non-photo/portrait modes completely
                // untouched, and only touch the composition state/zoom once a frame when a round
                // is active. FocusGuard keeps itself fresh at ~2.5 Hz outside an active round.
                if (!AiCompositionModeGate.isActiveModeAllowed()) return;
                try {
                    Object current = param.thisObject;
                    if (current != null && (o3Ref != current || csmRef == null)) {
                        o3Ref = current;
                        Object csm = XposedHelpers.getObjectField(current, "M");
                        if (csm != null) {
                            csmRef = csm;
                            updateStateZoom(csm);
                        }
                    } else if (pending || delivered) {
                        updateStateZoom(csmRef);
                    }
                } catch (Throwable ignored) {}
                try {
                    Object previewFrame = param.args != null && param.args.length > 0 ? param.args[0] : null;
                    if (previewFrame != null) FocusGuard.ensureFromPreviewFrame(previewFrame);
                } catch (Throwable ignored) {}
            }
        });
    }

    /** Point coordinates (xb.e) live in the preview buffer space, which is smaller than the tracker buffer. */
    private static volatile int pointW = 240;
    private static volatile int pointH = 360;
    private static volatile boolean pointLogged;

    private static void installPointSpaceProbe(ClassLoader loader) {
        Class<?> u = XposedHelpers.findClassIfExists("zb.u", loader);
        if (u == null) return;
        XposedHelpers.findAndHookMethod(u, "onEvent", int.class, String.class, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                try {
                    int e = XposedHelpers.getIntField(param.thisObject, "e");
                    int f = XposedHelpers.getIntField(param.thisObject, "f");
                    int g = XposedHelpers.getIntField(param.thisObject, "g");
                    int h = XposedHelpers.getIntField(param.thisObject, "h");
                    if (g > 0 && h > 0) { pointW = g; pointH = h; }
                    if (!pointLogged) {
                        pointLogged = true;
                        XposedBridge.log(TAG + "point space e=" + e + " f=" + f + " g=" + g + " h=" + h);
                    }
                } catch (Throwable error) {
                    XposedBridge.log(TAG + "point space probe failed: " + error);
                }
            }
        });
    }

    /**
     * A freshly built cloud point (xb.e$a) starts with trackStatus 0 until the first tracker callback.
     * The after-effect pass treats status 0 as "track failed" when it lands in that window, which is
     * what arms the deferred failure and later pops "画面变化较大，已退出本次构图". Give every new point
     * a valid locked status (3) and visible=true from birth; the tracker overwrites them on every frame.
     */
    private static void installPointDefaults(ClassLoader loader) {
        Class<?> point = XposedHelpers.findClassIfExists("xb.e$a", loader);
        if (point == null) {
            XposedBridge.log(TAG + "point class xb.e$a not found");
            return;
        }
        XposedHelpers.findAndHookConstructor(point, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                try {
                    XposedHelpers.callMethod(param.thisObject, "k", 3);
                    XposedHelpers.callMethod(param.thisObject, "l", true);
                } catch (Throwable error) {
                    XposedBridge.log(TAG + "point default failed: " + error);
                }
            }
        });
        XposedBridge.log(TAG + "point defaults installed");
    }

    /**
     * CompositionStateMachine.g(point) is the sole gate that decides "track failed" for a tracked point
     * (status other than 3/6). Our synthetic tracker always holds a usable position, so a point must never
     * be rejected as lost: keeping this gate false also blocks the deferred palette-expanded path that
     * exits with "画面变化较大，已退出本次构图".
     */
    private static void installTrackAcceptGuard(ClassLoader loader) throws Exception {
        Class<?> csm = XposedHelpers.findClassIfExists(
            "com.oplus.camera.feature.aicomposition.state.CompositionStateMachine", loader);
        Class<?> point = XposedHelpers.findClassIfExists("xb.e$a", loader);
        if (csm == null || point == null) {
            XposedBridge.log(TAG + "track accept guard classes missing csm=" + csm + " point=" + point);
            return;
        }
        XposedHelpers.findAndHookMethod(csm, "m", XposedHelpers.findClassIfExists("com.oplus.camera.feature.aicomposition.state.CompositionStateMachine$State", loader), new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                updateStateZoom(param.thisObject);
            }
            @Override protected void afterHookedMethod(MethodHookParam param) {
                updateStateZoom(param.thisObject);
            }
        });
        XposedHelpers.findAndHookMethod(csm, "g", point, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                updateStateZoom(param.thisObject);
            }
            @Override protected void afterHookedMethod(MethodHookParam param) {
                updateStateZoom(param.thisObject);
                param.setResult(Boolean.FALSE);
            }
        });
        XposedBridge.log(TAG + "track accept guard installed");
    }

    /**
     * Tracker: the camera's own attitude drives the pixel position (AiCompositionAttitude) and the state is
     * locked. The target is where the camera put the anchor; without an attitude the last position holds.
     */
    private static volatile Object csmRef;
    private static volatile Field csmZoomField;
    private static volatile Field csmTargetField;
    private static volatile float stateZoom = 1.0f;
    private static volatile boolean zoomLogged;

    static float currentZoom() {
        Object csm = csmRef;
        if (csm == null) return 1.0f;
        try {
            Field field = csmZoomField;
            if (field == null) {
                field = csm.getClass().getDeclaredField("m");
                field.setAccessible(true);
                csmZoomField = field;
            }
            float z = field.getFloat(csm);
            return z > 0.1f && Float.isFinite(z) ? z : 1.0f;
        } catch (Throwable ignored) {
            return 1.0f;
        }
    }

    private static float targetZoom() {
        Object csm = csmRef;
        if (csm == null) return 0f;
        try {
            Field field = csmTargetField;
            if (field == null) {
                field = csm.getClass().getDeclaredField("n");
                field.setAccessible(true);
                csmTargetField = field;
            }
            float z = field.getFloat(csm);
            return z > 0.1f && Float.isFinite(z) ? z : 0f;
        } catch (Throwable ignored) {
            return 0f;
        }
    }

    private static void updateStateZoom(Object csm) {
        if (csm == null) return;
        if (csmRef == null) csmRef = csm;
        try {
            Field field = csmZoomField;
            if (field == null) {
                field = csm.getClass().getDeclaredField("m");
                field.setAccessible(true);
                csmZoomField = field;
            }
            float z = field.getFloat(csm);
            if (z > 0.1f && Math.abs(z - stateZoom) > 0.01f) {
                stateZoom = z;
                XposedBridge.log(TAG + "state zoom -> " + z);
            }
        } catch (Throwable ignored) {}
    }

    private static volatile int trackN;
    private static volatile int lastLogN;
    private static volatile float[] smooth = {0f, 0f};
    private static volatile float anchorX, anchorY;
    private static volatile float anchorZoom = 1.0f;
    private static volatile float requestedZoomAbs = 0f;
    private static volatile float lastScale = 1.0f;

    private static float num(Object value, float fallback) {
        return value instanceof Number ? ((Number) value).floatValue() : fallback;
    }

    private static float clampCoord(float v, int max) {
        if (!Float.isFinite(v)) return max / 2f;
        return v < 0f ? 0f : (v > max - 1 ? max - 1 : v);
    }

    private static void installTracker(Class<?> helper) {
        XposedHelpers.findAndHookMethod(helper, "initializeTracker", HardwareBuffer.class, int.class, int.class,
            float[].class, float[].class, float[].class, float.class, long.class, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    // The stock native tracker is a stub on this camera (returns false / null); skip it.
                    param.setResult(Boolean.TRUE);
                }
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    float[] x = (float[]) param.args[3];
                    float[] y = (float[]) param.args[4];
                    int pw = Math.round(num(param.args[1], pointW));
                    int ph = Math.round(num(param.args[2], pointH));
                    if (pw <= 0 || ph <= 0) { pw = pointW; ph = pointH; }
                    trackAtt = (float[]) param.args[5];
                    float zArg = num(param.args[6], 1.0f);
                    float lens = csmRef == null ? (zArg > 0.1f ? zArg : 1.0f) : currentZoom();
                    anchorZoom = lens > 0.1f ? lens : 1.0f;
                    anchorX = x[0];
                    anchorY = y[0];
                    lastScale = 1.0f;
                    AiCompositionAttitude.anchor(trackAtt, x[0], y[0], pw, ph, anchorZoom);
                    last = new float[]{clampCoord(x[0], pw), clampCoord(y[0], ph)};
                    smooth = new float[]{last[0], last[1]};
                    trackN = 0;
                    XposedBridge.log(TAG + "tracker anchor " + x[0] + "," + y[0] + " size=" + pw + "x" + ph
                        + " anchorZoom=" + anchorZoom + " argZoom=" + zArg
                        + " att=" + arr((float[]) param.args[5]));
                    param.setThrowable(null);
                    param.setResult(Boolean.TRUE);
                }
            });
        XposedHelpers.findAndHookMethod(helper, "track", HardwareBuffer.class, int.class, int.class, float[].class,
            long.class, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    param.setResult(null);
                }
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    int pw = Math.round(num(param.args[1], pointW));
                    int ph = Math.round(num(param.args[2], pointH));
                    if (pw <= 0 || ph <= 0) { pw = pointW; ph = pointH; }
                    trackAtt = (float[]) param.args[3];
                    // The attitude projection lives in the anchor frame; convert it to the current preview:
                    // the camera crops around the composition anchor, so zoom s maps anchor -> screen center.
                    float[] base = AiCompositionAttitude.project((float[]) param.args[3], pw, ph);
                    float zNow = csmRef == null ? anchorZoom : currentZoom();
                    float s = anchorZoom > 0.1f ? zNow / anchorZoom : 1.0f;
                    if (!(s > 0.05f) || !Float.isFinite(s)) s = 1.0f;
                    float zTarget = requestedZoomAbs > 0.1f ? requestedZoomAbs : targetZoom();
                    float targetRel = anchorZoom > 0.1f && zTarget > 0.1f ? zTarget / anchorZoom : 1.0f;
                    if (!(targetRel > 1.0f) || !Float.isFinite(targetRel)) targetRel = 1.0f;
                    if (base != null && Float.isFinite(base[0]) && Float.isFinite(base[1])) {
                        // The preview is zoomed from the full frame (s=1) to the crop rect centered on
                        // the anchor (s=targetRel, anchor -> screen center). Interpolate that affine
                        // transform so the tracked subject stays glued to the real subject while zooming.
                        float t = targetRel > 1.001f ? (s - 1.0f) / (targetRel - 1.0f) : 1.0f;
                        if (t < 0f) t = 0f;
                        if (t > 1f) t = 1f;
                        float centerX = pw / 2f, centerY = ph / 2f;
                        float tx = s * base[0] + t * (centerX - targetRel * anchorX);
                        float ty = s * base[1] + t * (centerY - targetRel * anchorY);
                        tx = clampCoord(tx, pw);
                        ty = clampCoord(ty, ph);
                        if (Math.abs(s - lastScale) > 0.015f) {
                            // Keep the reticle glued to the subject while the camera animates zoom.
                            smooth[0] = tx;
                            smooth[1] = ty;
                            lastScale = s;
                        } else {
                            // Adaptive low-pass: follow a real hand turn promptly, damp gyro jitter when steady.
                            float dx = tx - smooth[0], dy = ty - smooth[1];
                            float dist = (float) Math.hypot(dx, dy);
                            float alpha = dist > 10f ? 0.75f : (dist > 2.5f ? 0.5f : 0.3f);
                            smooth[0] += dx * alpha;
                            smooth[1] += dy * alpha;
                        }
                        last = new float[]{smooth[0], smooth[1]};
                    }
                    int n = ++trackN;
                    if (n <= 3 || n - lastLogN >= 30) {
                        lastLogN = n;
                        XposedBridge.log(TAG + "track#" + n + " out=" + Math.round(last[0]) + "," + Math.round(last[1])
                            + " base=" + (base == null ? "hold" : Math.round(base[0]) + "," + Math.round(base[1]))
                            + " s=" + Math.round(s * 100f) / 100f + " tgt=" + Math.round(targetRel * 100f) / 100f
                            + " z=" + Math.round(zNow * 100f) / 100f
                            + " size=" + pw + "x" + ph
                            + " att=" + arr((float[]) param.args[3]));
                    }
                    param.setThrowable(null);
                    param.setResult(new float[]{last[0], last[1], 1.0f, 3.0f});
                }
            });
    }

    /** The camera resets composition: the next round asks again. */
    private static void installReset(Class<?> helper) {
        XposedHelpers.findAndHookMethod(helper, "reset", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                synchronized (stateLock) {
                    pending = false;
                    delivered = false;
                    failCallback = null;
                    cancelTimeoutLocked();
                    roundGen++;
                    XposedBridge.log(TAG + "composition reset -> gen " + roundGen);
                }
                AiCompositionCloud.reset();
                trackAtt = null;
                anchorX = 0f; anchorY = 0f; anchorZoom = 1.0f; lastScale = 1.0f; requestedZoomAbs = 0f;
                AiCompositionAttitude.clear();
            }
        });
    }

    static Context context() {
        try {
            return (Application) Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null);
        } catch (Throwable error) {
            return null;
        }
    }
}