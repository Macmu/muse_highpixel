package local.jiege.aicomposition;

import android.content.Context;
import android.graphics.Bitmap;
import android.hardware.HardwareBuffer;
import android.os.SystemClock;
import java.io.BufferedReader;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import dalvik.system.InMemoryDexClassLoader;
import de.robv.android.xposed.XposedBridge;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The cloud channel of AI 灵感构图 (standalone build, derived from OmniCam Opus).
 *
 * The camera calls the composition engine once per preview frame, so nothing here may run on the caller's
 * thread: a frame is scaled down and handed to one worker, one request is in flight at a time, and the
 * camera thread returns immediately. Requests are further rate limited (MIN_INTERVAL_MS, MAX_ATTEMPTS) so a
 * camera that never gets an answer cannot turn into a per-frame upload loop.
 *
 * The AIUnit SDK in the camera takes its detector as a subclass, so one is loaded from
 * assets/aiunit_bridge.dex (tools/aibridge) by an in-memory class loader whose parent is the camera's;
 * local.jiege.aiunit.CloudSession inside that dex drives the detector's process call.
 */
final class AiCompositionCloud {
    private static final String TAG = "[AiComposition] ";
    private static final String UNIT = "cloud_ai_shot_suggestions";
    private static final String BRIDGE_ASSET = "assets/aiunit_bridge.dex";
    private static final String HW_UTILS = "com.oplus.camera.common.utils.HardwareBufferUtils";
    private static final String HW_COPY_METHOD = "copyHardwareBufferToBitmap";
    /** Long side of the frame sent to the cloud; aspect ratio is always preserved. */
    /** Absolute zoom of the latest crop handed to the camera (used by the tracker while it animates). */
    static volatile float lastTargetAbs = 0f;
    private static final String CANVAS_PROP = "persist.sys.muse_highpixel.ai_canvas";
    private static final int DEFAULT_MAX_CANVAS_SIDE = 1024;

    private static int maxCanvasSide() {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Object value = sp.getMethod("get", String.class, String.class)
                .invoke(null, CANVAS_PROP, String.valueOf(DEFAULT_MAX_CANVAS_SIDE));
            int side = Integer.parseInt(String.valueOf(value).trim());
            return side == 768 || side == 1024 ? side : DEFAULT_MAX_CANVAS_SIDE;
        } catch (Throwable ignored) {
            return DEFAULT_MAX_CANVAS_SIDE;
        }
    }
    /**
     * Official camera zoom ladder on Find X8 Ultra (ColorOS config
     * com.oplus.available.sat.all.zoomvalues): physical 0.6/1/3/6 plus tuned 1.22(28mm),
     * 1.52(35mm), 2(47mm), 3.7(85mm), 10(224mm), 13.43(300mm), 30(668mm).
     */
    private static final double[] FALLBACK_OFFICIAL_ZOOMS = {
        0.6, 1.0, 1.22, 1.52, 2.0, 3.0, 3.7, 6.0, 10.0, 13.43, 30.0
    };
    private static final String CAMERA_CONFIG = "/odm/etc/camera/config/oplus_camera_config";
    private static volatile double[] officialZooms = FALLBACK_OFFICIAL_ZOOMS;
    private static volatile boolean officialZoomsLoaded;
    /** The camera drops crops below this zoom. */
    private static final double MIN_ZOOM = 1.2;
    /** One composition round: bounded retries, per-request timeout and total budget. */
    static final long ROUND_TIMEOUT_MS = 12000;
    private static final long CLOUD_BUDGET_MS = 11000;
    private static final long REQUEST_TIMEOUT_MS = 6500;
    private static final int MAX_ATTEMPTS = 4;
    private static final long RETRY_INTERVAL_MS = 1500;

    /** Worker pool for frame decode/upload rounds; never waits on tasks submitted to itself. */
    private static final ExecutorService CLOUD_POOL = new ThreadPoolExecutor(
            2, 4, 30L, TimeUnit.SECONDS, new ArrayBlockingQueue<>(8),
            r -> {
                Thread t = new Thread(r, "AiCompositionCloud");
                t.setDaemon(true);
                return t;
            },
            new ThreadPoolExecutor.AbortPolicy());

    /** Separate pool for blocking cloud IPC callTask so workers cannot starve their own task. */
    private static final ExecutorService IPC_POOL = new ThreadPoolExecutor(
            1, 4, 30L, TimeUnit.SECONDS, new SynchronousQueue<>(),
            r -> {
                Thread t = new Thread(r, "AiCompositionIpc");
                t.setDaemon(true);
                return t;
            },
            new ThreadPoolExecutor.AbortPolicy());

    /** Session close uses its own single daemon thread; a full queue must not leak sessions silently. */
    private static final ExecutorService CLOSE_POOL = new ThreadPoolExecutor(
            1, 1, 0L, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(4),
            r -> {
                Thread t = new Thread(r, "AiCompositionClose");
                t.setDaemon(true);
                return t;
            },
            new ThreadPoolExecutor.AbortPolicy());

    private static void logK(String line) {
        if (FeaturePrefs.logLevel() >= 1) XposedBridge.log(line);
    }

    private static void logV(String line) {
        if (FeaturePrefs.diagLog()) XposedBridge.log(line);
    }

    private static final AtomicBoolean fallbackLogged = new AtomicBoolean(false);
    private static final Object gate = new Object();

    private static ClassLoader camera;
    private static Object session;
    private static Method requestMethod;

    private static boolean busy;
    private static int activeToken;
    private static int currentToken;

    private AiCompositionCloud() {}

    interface Answer {
        void onSuccess(String json);
        void onFailure(String reason);
    }

    static void setClassLoader(ClassLoader loader) {
        camera = loader;
    }

    /** The camera reset (or the user left composition): abort any in-flight round. */
    static void reset() {
        synchronized (gate) {
            currentToken++;
        }
    }

    private static boolean cancelled(int token) {
        synchronized (gate) {
            return token != currentToken;
        }
    }

    private static void finish(int token) {
        synchronized (gate) {
            // A newer request may have superseded this worker; only the current owner clears busy.
            if (activeToken == token) {
                busy = false;
                activeToken = 0;
            }
        }
    }

    /**
     * Kicks one cloud round for this frame and returns at once. One round owns up to MAX_ATTEMPTS
     * uploads with a bounded total budget; {@code answer} is called exactly once on the worker thread.
     */
    static boolean suggestAsync(Context context, HardwareBuffer buffer, float baseZoom, Answer answer) {
        return suggestAsync(context, buffer, baseZoom, false, answer);
    }

    /** After the camera switches lens, identify the subject once more on the new lens frame. */
    static boolean suggestReanchorAsync(Context context, HardwareBuffer buffer, float baseZoom, Answer answer) {
        return suggestAsync(context, buffer, baseZoom, true, answer);
    }

    private static boolean suggestAsync(Context context, HardwareBuffer buffer, float baseZoom, boolean reanchor, Answer answer) {
        if (context == null || buffer == null || buffer.isClosed() || answer == null) return false;
        final int myToken;
        final boolean superseded;
        synchronized (gate) {
            superseded = busy && activeToken != 0;
            myToken = ++currentToken;
            activeToken = myToken;
            busy = true;
        }
        if (superseded) {
            // A new composition round must not wait up to REQUEST_TIMEOUT_MS for an old IPC call.
            // Retire the old session; the old worker sees cancelled(token) and will not touch the
            // new session or deliver a late answer.
            logV(TAG + "superseding active cloud request");
            resetSession();
        }
        final int rawW = buffer.getWidth(), rawH = buffer.getHeight();
        final float base = baseZoom > 0.1f && Float.isFinite(baseZoom) ? baseZoom : 1.0f;
        /*
         * Camera callbacks run on the preview/capture path. For YUV buffers only copy the
         * planes here (native copy), then do the expensive pixel conversion on the cloud worker.
         * RGBA buffers use the fast GPU wrap/copy path.
         */
        final boolean yuv = buffer.getFormat() == 35;
        final ByteBuffer[] yuvPlanes = yuv ? copyYuvPlanes(buffer) : null;
        final Bitmap initialMaster = yuv ? null : scale(buffer);
        if ((yuv && yuvPlanes == null) || (!yuv && initialMaster == null)) {
            finish(myToken);
            logK(TAG + "cloud skipped: frame unusable");
            return false;
        }
        final double factor = Math.min(1.0, (double) maxCanvasSide() / Math.max(1, Math.max(rawW, rawH)));
        final int yuvOutW = Math.max(1, (int) Math.round(rawW * factor));
        final int yuvOutH = Math.max(1, (int) Math.round(rawH * factor));
        final Runnable worker = () -> {
            long overallStart = SystemClock.elapsedRealtime();
            String lastError = "no result";
            String json = null;
            boolean tooCloseAbort = false;
            Bitmap master = initialMaster;
            try {
                if (master == null) {
                    master = convertYuvPlanes(yuvPlanes, rawW, rawH, yuvOutW, yuvOutH);
                    if (master == null) {
                        lastError = "frame unusable";
                        answer.onFailure(lastError);
                        return;
                    }
                }
                int attempt = 0;
                while (attempt < MAX_ATTEMPTS) {
                    if (cancelled(myToken)) { lastError = "cancelled"; break; }
                    long elapsed = SystemClock.elapsedRealtime() - overallStart;
                    if (elapsed >= CLOUD_BUDGET_MS) { lastError = "round timeout"; break; }
                    if (attempt > 0) {
                        if (!sleepCancelable(RETRY_INTERVAL_MS, myToken)) { lastError = "cancelled"; break; }
                        elapsed = SystemClock.elapsedRealtime() - overallStart;
                        if (elapsed >= CLOUD_BUDGET_MS) { lastError = "round timeout"; break; }
                    }
                    attempt++;
                    long remaining = Math.max(1000, CLOUD_BUDGET_MS - (SystemClock.elapsedRealtime() - overallStart));
                    long timeout = Math.min(REQUEST_TIMEOUT_MS, remaining);
                    long start = SystemClock.elapsedRealtime();
                    Bitmap copy = null;
                    try {
                        if (!ensure(context)) { lastError = "cloud channel unavailable"; continue; }
                        Object sess;
                        Method method;
                        synchronized (AiCompositionCloud.class) {
                            sess = session;
                            method = requestMethod;
                        }
                        if (sess == null || method == null) { lastError = "cloud session unavailable"; continue; }
                        copy = master.copy(Bitmap.Config.ARGB_8888, false);
                        if (copy == null) { lastError = "frame copy failed"; continue; }
                        // Ownership of the copy moves to the request thread, which recycles it even
                        // when this round times out and abandons the call.
                        Bitmap handed = copy;
                        copy = null;
                        String raw = invokeWithTimeout(sess, method, request(1.0f), handed, timeout);
                        long cost = SystemClock.elapsedRealtime() - start;
                        if (raw == null || raw.isEmpty()) {
                            logV(TAG + "cloud attempt " + attempt + " returned nothing after " + cost + " ms");
                            lastError = "empty response";
                            continue;
                        }
                        logV(TAG + "cloud answered in " + cost + " ms (attempt " + attempt + "): raw="
                            + rawW + "x" + rawH + " canvas=" + master.getWidth() + "x" + master.getHeight()
                            + " base=" + base + " " + raw);
                        Box box = Box.parse(raw, master.getWidth(), master.getHeight());
                        if (box == null) { lastError = "unusable result"; continue; }
                        if (reanchor && box.isDefaultCenter()) {
                            logV(TAG + "reanchor: no subject found on new lens");
                            lastError = "no subject on new lens";
                            continue;
                        }
                        // Snap the cloud's relative multiplier onto a real lens instead of an in-between
                        // digital crop (e.g. 2.5x/2.8x -> 3x, 3.2x -> 3x, 7.5x -> 6x), but never pick a
                        // lens whose closest focus distance is farther than the current subject.
                        FocusGuard.Snapshot focus = FocusGuard.snapshot(base);
                        if (focus.valid && focus.tooClose && !FocusGuard.anyLensCanFocus(focus)) {
                            logV(TAG + "focus guard: subject too close for every lens, aborting round (" + focus + ")");
                            tooCloseAbort = true;
                            lastError = "too_close";
                            break;
                        }
                        double wantedAbs = base * box.zoom;
                        // Match the official crop validator: cropped recommendations are capped at 16x
                        // absolute (and sub-1.2x requests at 10x) so a bad answer cannot jump to 30x.
                        double maxAbs = box.zoom < MIN_ZOOM - 0.001 ? 10.0 : 16.0;
                        if (wantedAbs > maxAbs) {
                            logV(TAG + "cloud zoom clamped " + wantedAbs + " -> " + maxAbs);
                            wantedAbs = maxAbs;
                        }
                        double baselineAbs = nearestValidOfficialZoom(base, wantedAbs);
                        double targetAbs = chooseTargetAbs(base, wantedAbs, focus);
                        if (targetAbs < 0) {
                            logV(TAG + "focus guard: current lens cannot focus, aborting round (" + focus + ")");
                            tooCloseAbort = true;
                            lastError = "too_close";
                            break;
                        }
                        double rel = targetAbs / base;
                        boolean keptBase = rel <= 1.0001;
                        if (keptBase) {
                            rel = 1.0;
                            targetAbs = base;
                        }
                        lastTargetAbs = (float) (base * rel);
                        boolean focusAffected = keptBase || Math.abs(targetAbs - baselineAbs) > 0.02;
                        if (Math.abs(rel - box.zoom) > 0.02 || Math.abs(targetAbs - wantedAbs) > 0.02) {
                            logV(TAG + "lens snap mode=" + zoomMode()
                                + " base=" + base + " cloudZoom=" + box.zoom
                                + " wantedAbs=" + wantedAbs + " -> " + targetAbs + " rel=" + rel
                                + " keptBase=" + keptBase + " focusAffected=" + focusAffected
                                + " focus=[" + focus + "]");
                            String extra = !focusAffected ? ""
                                : (keptBase ? "为保证近距离对焦，保持当前焦段构图。"
                                : "已按最近可用焦段调整为 " + formatZoom(rel) + "×，保证对焦清晰。");
                            box = box.withZoom(rel, extra);
                        }
                        json = toCameraJson(box, rawW, rawH);
                        if (json != null) break;
                        lastError = "camera json failed";
                    } catch (Throwable error) {
                        long cost = SystemClock.elapsedRealtime() - start;
                        lastError = String.valueOf(error);
                        logK(TAG + "cloud attempt " + attempt + " failed in " + cost + " ms: " + error);
                        if (copy != null) {
                            try { copy.recycle(); } catch (Throwable ignored) {}
                        }
                        if (cancelled(myToken)) {
                            lastError = "cancelled";
                        } else if (isSessionFailure(error)) {
                            resetSession();
                        }
                    }
                }
                if (cancelled(myToken)) {
                    logV(TAG + "cloud round cancelled: " + lastError);
                    return;
                }
                if (tooCloseAbort) {
                    answer.onFailure("too_close");
                } else if (json != null) {
                    answer.onSuccess(json);
                } else {
                    logK(TAG + "cloud round failed after " + (SystemClock.elapsedRealtime() - overallStart)
                        + " ms: " + lastError);
                    answer.onFailure(lastError);
                }
            } catch (Throwable error) {
                logK(TAG + "cloud worker crashed: " + error);
                if (!cancelled(myToken)) answer.onFailure("worker: " + error);
            } finally {
                if (master != null) try { master.recycle(); } catch (Throwable ignored) {}
                finish(myToken);
            }
        };
        if (!executeCloud(worker)) {
            if (initialMaster != null) try { initialMaster.recycle(); } catch (Throwable ignored) {}
            finish(myToken);
            logK(TAG + "cloud queue full; frame dropped");
            return false;
        }
        return true;
    }

    private static boolean executeCloud(Runnable task) {
        try {
            CLOUD_POOL.execute(task);
            return true;
        } catch (RejectedExecutionException full) {
            return false;
        }
    }

    private static boolean sleepCancelable(long millis, int token) {
        long end = SystemClock.elapsedRealtime() + millis;
        while (SystemClock.elapsedRealtime() < end) {
            if (cancelled(token)) return false;
            try {
                Thread.sleep(Math.min(100, Math.max(1, end - SystemClock.elapsedRealtime())));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return !cancelled(token);
    }

    private static boolean ensure(Context context) {
        synchronized (AiCompositionCloud.class) {
            if (session != null && requestMethod != null) return true;
            try {
                byte[] dex = readBridge();
                ClassLoader bridge = new InMemoryDexClassLoader(ByteBuffer.wrap(dex), camera);
                Class<?> sessionClass = Class.forName("local.jiege.aiunit.CloudSession", true, bridge);
                Object created = sessionClass.getConstructor(Context.class, String.class).newInstance(context, UNIT);
                Method request = sessionClass.getMethod("request", Bitmap.class, String.class);
                session = created;
                requestMethod = request;
                logV(TAG + "cloud channel ready");
                return true;
            } catch (Throwable error) {
                logK(TAG + "cloud channel unavailable: " + error);
                session = null;
                requestMethod = null;
                return false;
            }
        }
    }

    /** A session-level failure (shared buffer exhausted, service dead, timeout) needs a fresh unit. */
    private static boolean isSessionFailure(Throwable error) {
        StringBuilder sb = new StringBuilder();
        Throwable t = error;
        int depth = 0;
        while (t != null && depth++ < 6) {
            if (t.getMessage() != null) sb.append(t.getMessage()).append(' ');
            t = t.getCause();
        }
        String msg = sb.toString().toLowerCase(Locale.ROOT);
        if (msg.contains("no json result")) {
            // A real cloud refusal keeps the session; an invalid/not-ready service does not.
            return !msg.contains("kerrornone");
        }
        if (msg.contains("request timeout")) return true;
        return msg.contains("setbitmap") || msg.contains("unit start failed") || msg.contains("session closed")
            || msg.contains("nobufferspace") || msg.contains("notready") || msg.contains("invalidservice")
            || msg.contains("deadobject") || msg.contains("remoteexception") || msg.contains("binder");
    }

    /** Drops the current session so the buffer pool and service connection are rebuilt on retry. */
    private static void resetSession() {
        final Object old;
        synchronized (AiCompositionCloud.class) {
            old = session;
            session = null;
            requestMethod = null;
        }
        if (old == null) return;
        final Runnable closer = () -> {
            try {
                Method close = old.getClass().getMethod("close");
                close.invoke(old);
            } catch (Throwable error) {
                logK(TAG + "close old session failed: " + error);
            }
        };
        if (!executeClose(closer)) logK(TAG + "close queue full; session close skipped");
    }

    private static boolean executeClose(Runnable task) {
        try {
            CLOSE_POOL.execute(task);
            return true;
        } catch (RejectedExecutionException full) {
            return false;
        }
    }

    private static String invokeWithTimeout(Object sess, Method method, String request, Bitmap bitmap, long timeoutMs)
            throws Throwable {
        final CountDownLatch latch = new CountDownLatch(1);
        final String[] out = new String[1];
        final Throwable[] err = new Throwable[1];
        final Runnable callTask = () -> {
            try {
                out[0] = invoke(sess, method, request, bitmap);
            } catch (Throwable error) {
                err[0] = error;
            } finally {
                try { bitmap.recycle(); } catch (Throwable ignored) {}
                latch.countDown();
            }
        };
        try {
            IPC_POOL.execute(callTask);
        } catch (RejectedExecutionException full) {
            try { bitmap.recycle(); } catch (Throwable ignored) {}
            throw new IllegalStateException("cloud ipc busy", full);
        }
        boolean done;
        try {
            done = latch.await(Math.max(300, timeoutMs), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted waiting for cloud", e);
        }
        if (!done) throw new IllegalStateException("request timeout after " + timeoutMs + " ms");
        if (err[0] != null) throw err[0];
        return out[0];
    }

    private static String invoke(Object sess, Method method, String request, Bitmap bitmap) throws Throwable {
        try {
            Object out = method.invoke(sess, bitmap, request);
            return out instanceof String ? (String) out : null;
        } catch (InvocationTargetException wrapped) {
            Throwable cause = wrapped.getCause();
            throw cause != null ? cause : wrapped;
        }
    }

    /**
     * A GPU-side crop of the preview frame: wrapping and scaling costs a fraction of a full-resolution
     * ARGB copy, which is what made the camera stutter on every frame.
     */
    /** Cold-start preview frames can be pure black; do not spend a cloud round on them. */
    private static boolean isNearlyBlack(Bitmap bitmap) {
        int w = bitmap.getWidth(), h = bitmap.getHeight();
        long sum = 0;
        int count = 0;
        for (int gy = 1; gy <= 7; gy++) {
            for (int gx = 1; gx <= 7; gx++) {
                int pixel = bitmap.getPixel(w * gx / 8, h * gy / 8);
                int r = (pixel >> 16) & 255, g = (pixel >> 8) & 255, b = pixel & 255;
                sum += (r * 299 + g * 587 + b * 114) / 1000;
                count++;
            }
        }
        return count > 0 && sum / count < 4;
    }

    private static Bitmap scale(HardwareBuffer buffer) {
        int rawW = buffer.getWidth(), rawH = buffer.getHeight();
        if (rawW <= 0 || rawH <= 0) return null;
        // Keep the raw orientation and aspect ratio; the camera later maps srcCrop with its own
        // display rotation. Squashing a 1024x768 landscape frame into 768x1024 made the cloud center,
        // crop rect and anchor point all disagree.
        double factor = Math.min(1.0, (double) maxCanvasSide() / Math.max(rawW, rawH));
        int outW = Math.max(1, (int) Math.round(rawW * factor));
        int outH = Math.max(1, (int) Math.round(rawH * factor));
        if (buffer.getFormat() == 35) return null;
        Bitmap hardware = null;
        try {
            hardware = Bitmap.wrapHardwareBuffer(buffer, null);
        } catch (Throwable error) {
            if (fallbackLogged.compareAndSet(false, true)) {
                logV(TAG + "buffer wrap failed, using camera copy: " + error);
            }
        }
        Bitmap source = hardware;
        if (source == null) source = copy(buffer);
        if (source == null) return null;
        try {
            Bitmap scaled = (source.getWidth() == outW && source.getHeight() == outH)
                ? source : Bitmap.createScaledBitmap(source, outW, outH, true);
            Bitmap result = scaled == source ? source.copy(Bitmap.Config.ARGB_8888, false) : scaled;
            if (result != null && isNearlyBlack(result)) {
                result.recycle();
                return null;
            }
            return result;
        } catch (Throwable error) {
            logV(TAG + "frame scale failed: " + error);
            return null;
        }
    }


    private static final AtomicBoolean yuvLogged = new AtomicBoolean(false);

    /**
     * The GL preview buffer on the new lens is YUV_420_888, which Bitmap.wrapHardwareBuffer cannot
     * sample. Copy its planes through the camera's own helper on the camera thread; the expensive
     * pixel conversion runs on the cloud worker.
     */
    private static ByteBuffer[] copyYuvPlanes(HardwareBuffer buffer) {
        try {
            Class<?> utils = camera.loadClass(HW_UTILS);
            Method toPlanes = utils.getMethod("copyHwBufferToPlanes", HardwareBuffer.class);
            ByteBuffer[] planes = (ByteBuffer[]) toPlanes.invoke(null, buffer);
            if (planes == null || planes.length < 2 || planes[0] == null) {
                logV(TAG + "yuv planes unavailable: " + (planes == null ? "null" : planes.length));
                return null;
            }
            int w = buffer.getWidth(), h = buffer.getHeight();
            if (yuvLogged.compareAndSet(false, true)) {
                StringBuilder sb = new StringBuilder("yuv planes n=" + planes.length + " size=" + w + "x" + h);
                for (int i = 0; i < planes.length; i++) {
                    ByteBuffer p = planes[i];
                    sb.append(" p").append(i).append("=").append(p == null ? "null" : p.capacity());
                }
                try {
                    sb.append(" stride=").append(utils.getMethod("getHardwareBufferStride", HardwareBuffer.class).invoke(null, buffer));
                    sb.append(" scan=").append(utils.getMethod("getHardwareBufferScanline", HardwareBuffer.class).invoke(null, buffer));
                } catch (Throwable ignored) {}
                ByteBuffer p0 = planes[0].duplicate(); p0.position(0);
                sb.append(" y0=").append(p0.get(0) & 255).append(",").append(p0.get(1) & 255);
                if (planes.length > 1 && planes[1] != null) {
                    ByteBuffer p1 = planes[1].duplicate(); p1.position(0);
                    sb.append(" p1first=").append(p1.get(0) & 255).append(",").append(p1.get(1) & 255);
                }
                if (planes.length > 2 && planes[2] != null) {
                    ByteBuffer p2 = planes[2].duplicate(); p2.position(0);
                    sb.append(" p2first=").append(p2.get(0) & 255).append(",").append(p2.get(1) & 255);
                }
                logV(TAG + sb);
            }
            // Make ownership independent from the camera buffer/helper lifetime before the worker runs.
            ByteBuffer[] owned = new ByteBuffer[planes.length];
            for (int i = 0; i < planes.length; i++) {
                ByteBuffer p = planes[i];
                if (p == null) continue;
                ByteBuffer dup = p.duplicate();
                dup.position(0);
                ByteBuffer copy = ByteBuffer.allocate(dup.remaining());
                copy.put(dup);
                copy.flip();
                owned[i] = copy;
            }
            return owned;
        } catch (Throwable error) {
            logV(TAG + "yuv plane copy failed: " + error);
            return null;
        }
    }

    private static Bitmap convertYuvPlanes(ByteBuffer[] planes, int w, int h, int outW, int outH) {
        try {
            if (planes == null || planes.length < 2 || planes[0] == null) return null;
            Bitmap out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
            ByteBuffer yPlane = planes[0].duplicate();
            ByteBuffer uPlane, vPlane;
            boolean interleaved = false;
            if (planes.length >= 3 && planes[1] != null && planes[2] != null
                && planes[1].capacity() < (long) w * h / 2 && planes[2].capacity() < (long) w * h / 2) {
                uPlane = planes[1].duplicate();
                vPlane = planes[2].duplicate();
            } else {
                ByteBuffer uv = planes[1].duplicate();
                uPlane = uv;
                vPlane = uv;
                interleaved = true;
            }
            yPlane.position(0);
            uPlane.position(0);
            vPlane.position(0);
            int cw = outW, ch = outH;
            int[] pixels = new int[cw * ch];
            for (int y = 0; y < ch; y++) {
                int sy = y * h / ch;
                int yRow = sy * w;
                int cRow = (sy >> 1) * (w >> 1);
                for (int x = 0; x < cw; x++) {
                    int sx = x * w / cw;
                    int yv = yPlane.get(yRow + sx) & 255;
                    int ci = cRow + (sx >> 1);
                    int uv = (ci << 1);
                    int u, v;
                    if (interleaved) {
                        u = (uPlane.get(uv) & 255) - 128;
                        v = (uPlane.get(uv + 1) & 255) - 128;
                    } else {
                        u = (uPlane.get(ci) & 255) - 128;
                        v = (vPlane.get(ci) & 255) - 128;
                    }
                    int r = clampByte(yv + (int) (1.402f * v));
                    int g = clampByte(yv - (int) (0.344136f * u + 0.714136f * v));
                    int b = clampByte(yv + (int) (1.772f * u));
                    pixels[y * cw + x] = 0xff000000 | (r << 16) | (g << 8) | b;
                }
            }
            out.setPixels(pixels, 0, cw, 0, 0, cw, ch);
            if (isNearlyBlack(out)) { out.recycle(); return null; }
            return out;
        } catch (Throwable error) {
            logV(TAG + "yuv frame conversion failed: " + error);
            return null;
        }
    }

    private static int clampByte(int v) {
        return v < 0 ? 0 : (v > 255 ? 255 : v);
    }

    /** Fallback for buffers the GPU cannot sample: the camera's own copy helper. */
    private static Bitmap copy(HardwareBuffer buffer) {
        try {
            Class<?> utils = camera.loadClass(HW_UTILS);
            Method copy = utils.getMethod(HW_COPY_METHOD, HardwareBuffer.class, Bitmap.class);
            Bitmap target = Bitmap.createBitmap(buffer.getWidth(), buffer.getHeight(), Bitmap.Config.ARGB_8888);
            copy.invoke(null, buffer, target);
            return target;
        } catch (Throwable error) {
            if (fallbackLogged.compareAndSet(false, true)) {
                logV(TAG + "buffer copy failed: " + error);
            }
            return null;
        }
    }

    private static String request(float zoom) {
        return "{\"aiCapData\":{\"zoom\":" + zoom + ",\"maxZoom\":6.0,\"sensor\":[0,0,0],\"lang\":\""
            + Locale.getDefault().toLanguageTag() + "\"}}";
    }

    private static double[] officialZooms() {
        if (officialZoomsLoaded) return officialZooms;
        synchronized (AiCompositionCloud.class) {
            if (!officialZoomsLoaded) {
                officialZoomsLoaded = true;
                double[] parsed = readOfficialZooms();
                if (parsed != null && parsed.length >= 4) {
                    officialZooms = parsed;
                    logV(TAG + "official zoom ladder from camera config: " + java.util.Arrays.toString(parsed));
                } else {
                    logV(TAG + "official zoom ladder fallback: " + java.util.Arrays.toString(FALLBACK_OFFICIAL_ZOOMS));
                }
            }
        }
        return officialZooms;
    }

    /** Reads the ColorOS camera's tuned zoom points (values like "0.6(15),1(23),1.22(28),..."). */
    private static double[] readOfficialZooms() {
        String[] paths = {CAMERA_CONFIG, "/vendor/odm/etc/camera/config/oplus_camera_config"};
        for (String path : paths) {
            try (BufferedReader reader = new BufferedReader(new FileReader(path))) {
                StringBuilder text = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) text.append(line).append('\n');
                String all = text.toString();
                String key = "com.oplus.available.sat.all.zoomvalues";
                int keyAt = all.indexOf(key);
                if (keyAt < 0) {
                    key = "com.oplus.available.none.sat.all.zoomvalues";
                    keyAt = all.indexOf(key);
                }
                if (keyAt < 0) continue;
                int valueAt = all.indexOf("\"Value\"", keyAt);
                if (valueAt < 0 || valueAt - keyAt > 500) continue;
                int quote = all.indexOf('"', all.indexOf(':', valueAt) + 1);
                if (quote < 0) continue;
                int end = all.indexOf('"', quote + 1);
                if (end < 0) continue;
                String value = all.substring(quote + 1, end);
                Matcher matcher = Pattern.compile("(\\d+(?:\\.\\d+)?)\\(").matcher(value);
                List<Double> parsed = new ArrayList<>();
                while (matcher.find()) parsed.add(Double.parseDouble(matcher.group(1)));
                if (parsed.size() >= 4) {
                    double[] result = new double[parsed.size()];
                    for (int i = 0; i < result.length; i++) result[i] = parsed.get(i);
                    return result;
                }
            } catch (Throwable ignored) {}
        }
        return null;
    }

    /**
     * Picks the closest official zoom that the cloud's wanted crop maps to, skipping any physical
     * lens that cannot focus at the current subject distance. Official zoom limits (16x absolute
     * for 1.2x+ crops, 10x below that) are enforced. If no upward hop can focus, stays on the
     * current physical lens with a bounded digital crop; if even that cannot zoom, keeps the
     * current framing instead of jumping to a lens that cannot focus.
     * Returns -1 only when the currently active lens itself cannot focus the subject.
     */
    private static double chooseTargetAbs(double base, double wantedAbs, FocusGuard.Snapshot focus) {
        boolean nativePriority = nativeZoomPriority();
        if (focus == null || !focus.valid) {
            if (nativePriority) {
                double maxAbs = wantedAbs < base * MIN_ZOOM - 0.001 ? 10.0 : 16.0;
                return chooseNativeTierAbs(base, Math.min(wantedAbs, maxAbs), null, maxAbs);
            }
            return nearestValidOfficialZoom(base, wantedAbs);
        }
        if (focus.tooClose && !FocusGuard.anyLensCanFocus(focus)) return -1;
        double maxAbs = wantedAbs < base * MIN_ZOOM - 0.001 ? 10.0 : 16.0;
        wantedAbs = Math.min(wantedAbs, maxAbs);
        if (nativePriority) return chooseNativeTierAbs(base, wantedAbs, focus, maxAbs);

        double[] zooms = officialZooms();
        double best = -1, bestDist = Double.MAX_VALUE;
        double wantedClamped = Math.max(wantedAbs, 0.05);
        for (double lens : zooms) {
            if (lens <= base + 0.08) continue;
            if (lens > maxAbs + 0.001) continue;
            if (!FocusGuard.lensCanFocus(lens, focus)) continue;
            // Do not leap far past what the cloud asked for just because nearby official steps are
            // blocked (e.g. UW 0.6 at 10 cm should stay on UW instead of jumping to 3x tele).
            boolean allow3x = lens >= 2.95 && lens <= 3.05
                && (wantedClamped >= 1.35 || focus.tooClose);
            if (!allow3x && (lens < wantedClamped * 0.35 || lens > wantedClamped * 2.0)) continue;
            double dist = Math.abs(Math.log(lens / wantedClamped));
            if (dist < bestDist) { bestDist = dist; best = lens; }
        }
        // When a native tele lens is blocked by its minimum focus distance (usually the 1 m
        // 6x periscope indoors), use the closest focusable digital end-stop of the remaining
        // lenses instead of dropping all the way back to a much smaller official step.
        double cap = bestFocusableDigitalMax(base, wantedClamped, maxAbs, focus);
        if (cap > base * 1.02) {
            double capDist = Math.abs(Math.log(cap / wantedClamped));
            // Small bias keeps a focusable native lens (e.g. 6x) preferred over a 5.85x crop.
            if (best < 0 || capDist < bestDist - 0.12) {
                return cap;
            }
        }
        if (best > 0) return best;
        double activeCap = FocusGuard.currentLensDigitalMax((float) base, focus);
        if (activeCap > base * 1.02) {
            double target = Math.min(wantedAbs, activeCap);
            if (target >= base * MIN_ZOOM) return target;
        }
        // No upward zoom is focusable, but the active lens can still focus the subject as-is:
        // keep the current focal length rather than rejecting the round.
        logV(TAG + "focus guard: no upward focusable zoom from base=" + base
            + " wanted=" + wantedAbs + " focus=[" + focus + "], keeping base lens");
        return base;
    }

    private static final double[] TUNED_MAIN_ZOOMS = {1.0, 1.22, 1.52, 2.0};
    private static final double[] TUNED_3X_ZOOMS = {3.0, 3.7};
    private static final double[] TUNED_6X_ZOOMS = {6.0, 10.0, 13.43};

    /**
     * Native mode: choose the physical lens by the requested absolute zoom (<3x -> 1x main,
     * 3x-6x -> 3x tele, >=6x -> 6x periscope), then pick the closest officially tuned step of
     * that lens instead of jumping across lenses to a nearer global step (e.g. 2x stays on the
     * 1x main sensor 2.0x step, never the 3x tele). If the chosen lens cannot focus at the
     * current subject distance, fall back to the highest focusable digital end-stop below it.
     */
    private static double chooseNativeTierAbs(double base, double wantedAbs, FocusGuard.Snapshot focus, double maxAbs) {
        double wanted = Math.max(wantedAbs, 0.05);
        if (wanted < 1.0) return nearestValidOfficialZoom(base, wanted);
        double desiredLens;
        double[] tuned;
        double lensCap;
        if (wanted < 3.0) {
            desiredLens = 1.0;
            tuned = TUNED_MAIN_ZOOMS;
            lensCap = 2.85;
        } else if (wanted < 6.0) {
            desiredLens = 3.0;
            tuned = TUNED_3X_ZOOMS;
            lensCap = 5.85;
        } else {
            desiredLens = 6.0;
            tuned = TUNED_6X_ZOOMS;
            lensCap = 16.0;
        }
        boolean canUseLens = focus == null || FocusGuard.lensCanFocus(desiredLens, focus);
        if (canUseLens) {
            // Between the last tuned step of this lens and the next physical lens (e.g. 1.8x–2.8x
            // on the 1x main lens, 4x–5.8x on the 3x tele, 14x+ on the 6x periscope), stay on
            // this lens and use its own digital zoom so the framing follows the cloud request.
            if (wanted > tuned[tuned.length - 1] + 0.001) {
                double inLens = Math.min(wanted, Math.min(lensCap, maxAbs));
                if (inLens > base * 1.02) return inLens;
                return base;
            }
            double best = -1, bestDist = Double.MAX_VALUE;
            for (double lens : tuned) {
                if (lens > maxAbs + 0.001) continue;
                if (focus != null && !FocusGuard.lensCanFocus(lens, focus)) continue;
                if (lens <= base + 0.08) continue;
                double dist = Math.abs(Math.log(lens / wanted));
                if (dist < bestDist) { bestDist = dist; best = lens; }
            }
            if (best > 0) return best;
            double inLens = Math.min(wanted, Math.min(lensCap, maxAbs));
            if (inLens > base * 1.02) return inLens;
            return base;
        }
        if (focus != null) {
            if (desiredLens <= 1.0) {
                double alt = -1, altDist = Double.MAX_VALUE;
                for (double lens : new double[]{3.0, 6.0}) {
                    if (lens <= base + 0.08 || lens > maxAbs + 0.001) continue;
                    if (!FocusGuard.lensCanFocus(lens, focus)) continue;
                    double dist = Math.abs(Math.log(lens / wanted));
                    if (dist < altDist) { altDist = dist; alt = lens; }
                }
                if (alt > 0) return alt;
            }
            double cap = bestFocusableDigitalMax(base, wanted, maxAbs, focus);
            if (cap > base * 1.02) return cap;
            double activeCap = FocusGuard.currentLensDigitalMax((float) base, focus);
            if (activeCap > base * 1.02) {
                double target = Math.min(wanted, activeCap);
                if (target >= base * MIN_ZOOM) return target;
            }
        }
        return base;
    }

    /**
     * Highest bounded digital zoom that can still focus with at least one physical lens segment
     * (main 2.85x, 3x tele 5.85x, 6x periscope 16x). Caps are only offered when the corresponding
     * lens can focus at the current subject distance.
     */
    private static double bestFocusableDigitalMax(double base, double wantedAbs, double maxAbs, FocusGuard.Snapshot focus) {
        double best = -1;
        double[] caps = {2.85, 5.85, 16.0};
        double[] limits = {5.0, 10.0, 1.0};
        for (int i = 0; i < caps.length; i++) {
            double cap = Math.min(caps[i], maxAbs);
            if (cap <= base + 0.08) continue;
            if (focus.subjectDiopters > limits[i]) continue;
            if (cap < wantedAbs * 0.35) continue;
            if (cap > best) best = cap;
        }
        return best;
    }

    private static final String ZOOM_MODE_PROP = "persist.sys.muse_highpixel.zoom_mode";
    private static final String ZOOM_MODE_OFFICIAL = "official";
    private static final String ZOOM_MODE_NATIVE = "native";

    /** Zoom policy selected from the KernelSU WebUI; defaults to physical-lens tier mapping. */
    private static String zoomMode() {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Object value = sp.getMethod("get", String.class, String.class)
                .invoke(null, ZOOM_MODE_PROP, ZOOM_MODE_NATIVE);
            String mode = value == null ? ZOOM_MODE_OFFICIAL : String.valueOf(value).trim();
            return ZOOM_MODE_OFFICIAL.equalsIgnoreCase(mode) ? ZOOM_MODE_OFFICIAL : ZOOM_MODE_NATIVE;
        } catch (Throwable ignored) {
            return ZOOM_MODE_NATIVE;
        }
    }

    private static boolean nativeZoomPriority() {
        return ZOOM_MODE_NATIVE.equals(zoomMode());
    }

    private static double nearestValidOfficialZoom(double base, double wanted) {
        double[] zooms = officialZooms();
        double best = -1, bestDist = Double.MAX_VALUE;
        double maxAbs = wanted < base * MIN_ZOOM - 0.001 ? 10.0 : 16.0;
        double target = Math.min(Math.max(wanted, 0.05), maxAbs);
        for (double lens : zooms) {
            if (lens <= base + 0.08 || lens > maxAbs + 0.001) continue;
            double dist = Math.abs(Math.log(lens / target));
            if (dist < bestDist) { bestDist = dist; best = lens; }
        }
        if (best < 0) best = base;
        return best;
    }

    private static String formatZoom(double zoom) {
        return Math.abs(zoom - Math.rint(zoom)) < 0.05
            ? String.valueOf((int) Math.rint(zoom))
            : String.valueOf(Math.round(zoom * 10) / 10.0);
    }

    private static final class Box {
        final double zoom;
        final double left;
        final double top;
        final double right;
        final double bottom;
        final double canvasW;
        final double canvasH;
        final String reason;

        private Box(double zoom, double cx, double cy, double canvasW, double canvasH, String reason) {
            this.zoom = zoom;
            this.canvasW = canvasW;
            this.canvasH = canvasH;
            // Clamp the center first so the crop keeps its exact aspect and zoom even near an edge.
            double halfW = canvasW / (2 * zoom), halfH = canvasH / (2 * zoom);
            double safeCx = Math.max(halfW, Math.min(canvasW - halfW, cx));
            double safeCy = Math.max(halfH, Math.min(canvasH - halfH, cy));
            this.left = safeCx - halfW;
            this.top = safeCy - halfH;
            this.right = safeCx + halfW;
            this.bottom = safeCy + halfH;
            this.reason = reason;
        }

        Box withZoom(double newZoom, String note) {
            String next = reason == null || reason.isEmpty() ? (note == null ? "" : note)
                : (note == null || note.isEmpty() ? reason : reason + " " + note);
            return new Box(newZoom, (left + right) / 2, (top + bottom) / 2, canvasW, canvasH, next);
        }

        /** The cloud's fallback answer when it found nothing to frame. */
        boolean isDefaultCenter() {
            double cx = (left + right) / 2, cy = (top + bottom) / 2;
            return zoom < 1.35 && Math.abs(cx - canvasW / 2) < 30 * canvasW / 768
                && Math.abs(cy - canvasH / 2) < 30 * canvasH / 1024;
        }

        static Box parse(String cloud, double canvasW, double canvasH) {
            try {
                JSONObject data = new JSONObject(cloud).optJSONObject("data");
                if (data == null) return null;
                JSONArray center = data.optJSONArray("center");
                if (center == null || center.length() < 2) return null;
                double zoom = Math.max(data.optDouble("zoom", MIN_ZOOM), MIN_ZOOM);
                Box parsed = new Box(zoom, center.getDouble(0), center.getDouble(1), canvasW, canvasH,
                    data.optString("reason", ""));
                if (parsed.right <= parsed.left || parsed.bottom <= parsed.top) return null;
                return parsed;
            } catch (Throwable error) {
                logK(TAG + "cloud result unusable: " + error);
                return null;
            }
        }
    }

    private static String toCameraJson(Box box, int rawW, int rawH) {
        if (box == null || rawW <= 0 || rawH <= 0) return null;
        try {
            JSONObject description = new JSONObject()
                .put("title", "推荐构图")
                .put("desc1", box.reason)
                .put("desc2", "")
                .put("desc3", "");
            JSONArray crops = new JSONArray();
            crops.put(new JSONObject()
                .put("zoom", box.zoom)
                .put("srcCrop", new JSONArray()
                    .put(clamp((int) Math.round(box.left * rawW / box.canvasW), rawW))
                    .put(clamp((int) Math.round(box.top * rawH / box.canvasH), rawH))
                    .put(clamp((int) Math.round(box.right * rawW / box.canvasW), rawW))
                    .put(clamp((int) Math.round(box.bottom * rawH / box.canvasH), rawH)))
                .put("version", "cloud")
                .put("confidenceLevel", 100)
                .put("compositionDesc", description));
            logV(TAG + "crop sent zoom=" + box.zoom + " rect=" + crops.optJSONObject(0).optJSONArray("srcCrop")
                + " raw=" + rawW + "x" + rawH + " canvas=" + (int) box.canvasW + "x" + (int) box.canvasH);
            return new JSONObject().put("outputNum", crops.length()).put("crops", crops).toString();
        } catch (Throwable error) {
            logK(TAG + "camera json failed: " + error);
            return null;
        }
    }

    private static int clamp(int value, int max) {
        return value < 0 ? 0 : Math.min(value, max);
    }

    private static byte[] readBridge() throws Exception {
        String apk = ModuleEntry.modulePath();
        if (apk == null) throw new IllegalStateException("module path unknown");
        try (ZipFile zip = new ZipFile(new File(apk))) {
            ZipEntry entry = zip.getEntry(BRIDGE_ASSET);
            if (entry == null) throw new IllegalStateException(BRIDGE_ASSET + " missing in module");
            try (InputStream in = zip.getInputStream(entry)) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                int count;
                while ((count = in.read(buffer)) > 0) out.write(buffer, 0, count);
                return out.toByteArray();
            }
        }
    }
}
