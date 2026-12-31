package local.jiege.aicomposition;

import android.content.Context;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureResult;
import android.os.SystemClock;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Tracks the live focus distance and the nearest-focus limit of each physical lens so composition
 * never recommends a crop that the active (or target) lens cannot focus at.
 *
 * LENS_FOCUS_DISTANCE and LENS_INFO_MINIMUM_FOCUS_DISTANCE are both in diopters (1/m).
 * Find X8 Ultra: UW 25D (~4 cm), main 5D (~20 cm), 3x tele 10D (~10 cm), 6x periscope 1D (~1 m).
 */
final class FocusGuard {
    private static final String TAG = "[AiComposition] ";

    /** Fallback limits from the device's HAL characteristics. */
    private static final float UW_MIN_D = 25.0f;
    private static final float MAIN_MIN_D = 5.0f;
    private static final float TELE3X_MIN_D = 10.0f;
    private static final float PERISCOPE6X_MIN_D = 1.0f;

    private static final long FRESH_MS = 2500;
    private static final Object lock = new Object();

    private static float lastD = Float.NaN;
    private static int lastAfState = -1;
    private static int lastAfMode = -1;
    private static String lastPid;
    private static float lastLimit = 0f;
    private static long lastTime;
    private static long lastCloseTime;
    private static boolean closeArmed;
    private static long lastLogTime;
    private static float lastLogD = -99f;
    private static int lastLogAf = -99;
    private static boolean lastLogClose;
    private static float lastLogZoom = -99f;
    private static String lastLogPid;
    private static int lastCrIdentity = -1;
    private static long lastRecordTime;

    private static boolean lensMapTried;
    private static final Map<String, Float> minFocusById = new HashMap<>();

    private FocusGuard() {}

    static final class Snapshot {
        final boolean valid;
        final boolean tooClose;
        final float diopters;
        /** Diopters needed to focus at the estimated subject distance, with a small safety margin. */
        final float subjectDiopters;
        final float currentMinDiopters;
        final int afState;
        final int afMode;
        final String physicalId;
        final long ageMs;

        Snapshot(boolean valid, boolean tooClose, float diopters, float subjectDiopters,
                 float currentMinDiopters, int afState, int afMode, String physicalId, long ageMs) {
            this.valid = valid;
            this.tooClose = tooClose;
            this.diopters = diopters;
            this.subjectDiopters = subjectDiopters;
            this.currentMinDiopters = currentMinDiopters;
            this.afState = afState;
            this.afMode = afMode;
            this.physicalId = physicalId;
            this.ageMs = ageMs;
        }

        @Override public String toString() {
            return "valid=" + valid + " close=" + tooClose
                + " d=" + round(diopters) + "D(" + round(diopters > 0.01f ? 100f / diopters : 0f) + "cm)"
                + " subj=" + round(subjectDiopters) + "D"
                + " limit=" + round(currentMinDiopters) + "D"
                + " af=" + afState + " mode=" + afMode + " pid=" + physicalId + " age=" + ageMs + "ms";
        }
    }

    private static float round(float v) {
        return Float.isFinite(v) ? Math.round(v * 100f) / 100f : v;
    }

    /** Hooks the camera's own focus-distance readers; ln.i.a is the one MacroPresenter consumes. */
    static void install(ClassLoader loader) {
        hookReader(loader, "ln.i", "a");
        hookReader(loader, "ln.r", "s");
        hookReader(loader, "ln.g", "s");
    }

    private static void hookReader(ClassLoader loader, String className, String method) {
        try {
            Class<?> cls = XposedHelpers.findClassIfExists(className, loader);
            if (cls == null) return;
            XposedHelpers.findAndHookMethod(cls, method, CaptureResult.class, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        if (!AiComposition.isSessionActive()) return;
                        Object result = param.getResult();
                        if (result instanceof Float) {
                            record((CaptureResult) param.args[0], (Float) result);
                        }
                    } catch (Throwable ignored) {}
                }
            });
            XposedBridge.log(TAG + "focus probe hooked " + className + "." + method);
        } catch (Throwable error) {
            XposedBridge.log(TAG + "focus probe " + className + "." + method + " failed: " + error);
        }
    }

    private static void record(CaptureResult cr, Float result) {
        if (cr == null) return;
        long sampleAt = SystemClock.elapsedRealtime();
        int crIdentity = System.identityHashCode(cr);
        synchronized (lock) {
            // ln.i.a / ln.r.s / ln.g.s may all read the same CaptureResult in one preview frame;
            // count a frame once so duplicate reads cannot arm close detection from one sample.
            if (crIdentity == lastCrIdentity && sampleAt - lastRecordTime < 40) return;
            lastCrIdentity = crIdentity;
            lastRecordTime = sampleAt;
        }
        float d = Float.NaN;
        if (result != null) d = result;
        if (!Float.isFinite(d)) {
            try {
                Float value = cr.get(CaptureResult.LENS_FOCUS_DISTANCE);
                if (value != null) d = value;
            } catch (Throwable ignored) {}
        }
        int afState = -1;
        int afMode = -1;
        try {
            Integer value = cr.get(CaptureResult.CONTROL_AF_STATE);
            if (value != null) afState = value;
        } catch (Throwable ignored) {}
        try {
            Integer value = cr.get(CaptureResult.CONTROL_AF_MODE);
            if (value != null) afMode = value;
        } catch (Throwable ignored) {}
        String pid = null;
        try {
            pid = cr.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID);
        } catch (Throwable ignored) {}
        recordValues(d, afState, afMode, pid, sampleAt);
    }

    /**
     * Frame-synced fallback: when no focus reader has fired for a while (e.g. MacroPresenter is
     * inactive in a camera mode), read LENS_FOCUS_DISTANCE straight from the preview's
     * OplusCaptureResult so the guard never silently goes stale.
     */
    /**
     * Preview-frame fallback entry. Checks freshness before reflecting previewFrame.d() so the
     * per-frame probe only pays one reflection call per ~400 ms outside an active composition.
     */
    static void ensureFromPreviewFrame(Object previewFrame) {
        if (previewFrame == null) return;
        long now = SystemClock.elapsedRealtime();
        synchronized (lock) {
            if (Float.isFinite(lastD) && now - lastTime < 400) return;
        }
        try {
            Object cr = XposedHelpers.callMethod(previewFrame, "d");
            if (cr != null) ensureFromPreview(cr);
        } catch (Throwable ignored) {}
    }

    static void ensureFromPreview(Object oplusCaptureResult) {
        if (oplusCaptureResult == null) return;
        long now = SystemClock.elapsedRealtime();
        synchronized (lock) {
            if (Float.isFinite(lastD) && now - lastTime < 400) return;
        }
        try {
            Object dObj = XposedHelpers.callMethod(oplusCaptureResult, "get", CaptureResult.LENS_FOCUS_DISTANCE);
            if (!(dObj instanceof Float)) return;
            int afState = -1;
            int afMode = -1;
            try {
                Object v = XposedHelpers.callMethod(oplusCaptureResult, "get", CaptureResult.CONTROL_AF_STATE);
                if (v instanceof Integer) afState = (Integer) v;
            } catch (Throwable ignored) {}
            try {
                Object v = XposedHelpers.callMethod(oplusCaptureResult, "get", CaptureResult.CONTROL_AF_MODE);
                if (v instanceof Integer) afMode = (Integer) v;
            } catch (Throwable ignored) {}
            String pid = null;
            try {
                Object v = XposedHelpers.callMethod(oplusCaptureResult, "get",
                    CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID);
                if (v instanceof String) pid = (String) v;
            } catch (Throwable ignored) {}
            recordValues((Float) dObj, afState, afMode, pid, now);
        } catch (Throwable ignored) {}
    }

    private static void recordValues(float d, int afState, int afMode, String pid, long now) {
        float zoom = AiComposition.currentZoom();
        float limit = resolveMinDiopters(pid, zoom);
        boolean valid = Float.isFinite(d) && d > 0.02f && d < 80f;
        boolean sampleClose = valid && isCloseForLens(d, afState, afMode, limit);

        synchronized (lock) {
            if (valid) {
                boolean lensChanged = Math.abs(limit - lastLimit) > 0.5f
                    || (pid != null && lastPid != null && !pid.equals(lastPid));
                boolean bigFocusJump = Float.isFinite(lastD) && lastD > 0.02f
                    && (d > lastD * 2.0f || d < lastD * 0.5f);
                if (lensChanged || bigFocusJump) {
                    // Re-evaluate immediately when the lens or subject distance changes abruptly
                    // (e.g. 14 cm -> 80 cm) instead of keeping the old close state for 700 ms.
                    closeArmed = false;
                    lastCloseTime = 0;
                }
                lastD = d;
                lastAfState = afState;
                lastAfMode = afMode;
                lastPid = pid;
                lastLimit = limit;
                lastTime = now;
                if (sampleClose) {
                    // Require two close samples within 350 ms before arming; once armed stay close for
                    // 800 ms even if AF flickers through a bogus PASSIVE_FOCUSED frame at its limit.
                    if (lastCloseTime > 0 && now - lastCloseTime <= 350) closeArmed = true;
                    lastCloseTime = now;
                }
            }
            boolean tooClose = valid && closeArmed && now - lastCloseTime <= 700;
            if (!tooClose && closeArmed && now - lastCloseTime > 700) closeArmed = false;
            boolean pidChanged = pid == null ? lastLogPid != null : !pid.equals(lastLogPid);
            boolean zoomChanged = Math.abs(zoom - lastLogZoom) > 0.05f;
            boolean changed = Math.abs(d - lastLogD) > 0.6f || afState != lastLogAf
                || tooClose != lastLogClose || pidChanged || zoomChanged;
            if ((changed && now - lastLogTime > 350) || now - lastLogTime > 4000) {
                lastLogTime = now;
                lastLogD = Float.isFinite(d) ? d : -99f;
                lastLogAf = afState;
                lastLogClose = tooClose;
                lastLogZoom = zoom;
                lastLogPid = pid;
                if (FeaturePrefs.diagLog()) {
                    XposedBridge.log(TAG + "focus lens=" + lensLabel(limit) + " d=" + round(d) + "D("
                        + round(Float.isFinite(d) && d > 0.01f ? 100f / d : 0f) + "cm)"
                        + " af=" + afState + " mode=" + afMode + " pid=" + pid
                        + " limit=" + round(limit) + "D zoom=" + round(zoom)
                        + " close=" + tooClose + " sinceClose=" + (lastCloseTime > 0 ? now - lastCloseTime : -1) + "ms");
                }
            }
        }
    }

    static String lensLabel(float effectiveLimit) {
        if (effectiveLimit > 20f) return "UW";
        if (effectiveLimit > 7f) return "3X";
        if (effectiveLimit > 2f) return "MAIN";
        return "6X";
    }

    private static boolean isCloseForLens(float d, int afState, int afMode, float limit) {
        if (!(limit > 0.05f)) return false;
        // Beyond the lens's closest focus position: physically impossible to focus.
        if (d > limit * 1.04f) return true;
        // AF is sitting at/near its close limit and still has not locked: subject is closer than the lens can focus.
        boolean manual = afMode == 0;
        boolean focused = afState == 2 || afState == 4; // PASSIVE_FOCUSED / FOCUSED_LOCKED
        return afState >= 0 && !manual && !focused && d >= limit * 0.93f;
    }

    /** Current focus snapshot paired with the zoom the camera is at when composition starts. */
    static Snapshot snapshot(float zoom) {
        long now = SystemClock.elapsedRealtime();
        synchronized (lock) {
            if (!Float.isFinite(lastD) || now - lastTime > FRESH_MS) {
                return new Snapshot(false, false, 0f, 0f, resolveMinDiopters(null, zoom),
                    -1, -1, null, now - lastTime);
            }
            float limit = resolveMinDiopters(lastPid, zoom);
            boolean tooClose = closeArmed && lastCloseTime > 0 && now - lastCloseTime <= 700;
            boolean focused = lastAfState == 2 || lastAfState == 4;
            boolean manual = lastAfMode == 0;
            float subject = lastD;
            if (manual) {
                // Manual focus sets the exact lens position; do not add an AF safety margin.
                subject = lastD;
                if (limit > 0.05f && lastD > limit * 1.04f) tooClose = true;
            } else {
                if (!focused && lastD < limit * 0.93f) {
                    // AF still hunting inside the lens range: allow margin for the real subject being closer.
                    subject = lastD * 1.10f;
                } else {
                    subject = lastD * 1.02f;
                }
                // Even if AF claims lock, a subject closer than the lens's closest focus distance
                // (with the 2% margin above) cannot be focused: treat it as too close.
                if (limit > 0.05f && subject > limit) tooClose = true;
            }
            if (subject < 0.1f) subject = 0.1f;
            return new Snapshot(true, tooClose, lastD, subject, limit,
                lastAfState, lastAfMode, lastPid, now - lastTime);
        }
    }

    /** Physical lens segments follow the official switch points 1.0x, 3.0x and 6.0x. */
    static float minDioptersForZoom(double zoom) {
        if (zoom < 1.0) return UW_MIN_D;
        if (zoom < 3.0) return MAIN_MIN_D;
        if (zoom < 6.0) return TELE3X_MIN_D;
        return PERISCOPE6X_MIN_D;
    }

    /**
     * The official zoom ladder uses these physical lenses. Also prefers the HAL-reported active
     * physical camera when the zoom is right at the base point (e.g. macro UW at a 1x-looking UI).
     */
    static float resolveMinDiopters(String physicalId, float zoom) {
        float byZoom = minDioptersForZoom(zoom);
        if (physicalId != null) {
            Float fromHal = lookupHalMinFocus(physicalId);
            // HAL can keep reporting the main sensor (id 2, 5D) while the UI is actually on 3x
            // (10D), which made 14-20 cm subjects look "too close" on the tele lens. Take the
            // more capable limit of the zoom tier and the reported physical camera.
            if (fromHal != null && fromHal > 0.05f) return Math.max(byZoom, fromHal);
        }
        return byZoom;
    }

    private static Float lookupHalMinFocus(String id) {
        ensureLensMap();
        synchronized (minFocusById) {
            return minFocusById.get(id);
        }
    }

    private static void ensureLensMap() {
        synchronized (minFocusById) {
            if (lensMapTried) return;
            lensMapTried = true;
            try {
                Context ctx = AiComposition.context();
                if (ctx == null) return;
                CameraManager manager = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
                if (manager == null) return;
                Set<String> ids = new LinkedHashSet<>();
                try {
                    for (String id : manager.getCameraIdList()) ids.add(id);
                } catch (Throwable ignored) {}
                for (String id : new ArrayList<String>(ids)) {
                    try {
                        Set<String> physical = manager.getCameraCharacteristics(id).getPhysicalCameraIds();
                        if (physical != null) ids.addAll(physical);
                    } catch (Throwable ignored) {}
                }
                StringBuilder sb = new StringBuilder();
                for (String id : ids) {
                    try {
                        CameraCharacteristics ch = manager.getCameraCharacteristics(id);
                        Float min = ch.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
                        float[] focal = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
                        if (min != null) {
                            minFocusById.put(id, min);
                            if (sb.length() > 0) sb.append(", ");
                            sb.append(id).append(":minD=").append(min)
                              .append(" focal=").append(focal != null && focal.length > 0 ? focal[0] : -1f);
                        }
                    } catch (Throwable error) {
                        if (sb.length() > 0) sb.append(", ");
                        sb.append(id).append(":err=").append(error.getClass().getSimpleName());
                    }
                }
                if (sb.length() > 0 && FeaturePrefs.diagLog()) XposedBridge.log(TAG + "camera lenses " + sb);
            } catch (Throwable error) {
                XposedBridge.log(TAG + "camera lens map failed: " + error);
            }
        }
    }

    /** Whether any physical lens (closest is the ultra-wide at ~4 cm) can focus this subject. */
    static boolean anyLensCanFocus(Snapshot snap) {
        if (snap == null || !snap.valid) return true;
        return snap.subjectDiopters <= UW_MIN_D;
    }

    /** Whether a physical lens serving absolute zoom {@code absZoom} can focus at this subject distance. */
    static boolean lensCanFocus(double absZoom, Snapshot snap) {
        if (snap == null || !snap.valid) return true;
        float limit = minDioptersForZoom(absZoom);
        if (!(limit > 0.05f)) return true;
        // subjectDiopters already carries a 2% safety margin over the raw focus distance.
        return snap.subjectDiopters <= limit;
    }

    /**
     * Highest zoom still served by the actually active physical lens (used when no official hop is
     * focusable). Uses the HAL limit instead of the UI zoom so auto-macro (UI 1x on the ultra-wide)
     * is not mistaken for the main camera and pushed to 2.85x where it cannot focus at close range.
     */
    static double currentLensDigitalMax(float base, Snapshot snap) {
        Float limit = null;
        if (snap != null && snap.physicalId != null) limit = lookupHalMinFocus(snap.physicalId);
        if (limit != null) {
            if (limit > 20f) return Math.min(base, 0.985); // UW
            if (limit > 7f) return Math.min(base, 5.85);   // 3x tele
            if (limit > 2f) return Math.min(base, 2.85);   // main
            return Math.min(base, 16.0);                   // 6x periscope (official max 16x)
        }
        if (base < 1.0) return 0.985;
        if (base < 3.0) return 2.85;
        if (base < 6.0) return 5.85;
        return Math.min(base, 16.0);
    }
}