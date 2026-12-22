package local.jiege.aiunit;

import android.content.Context;
import android.graphics.Bitmap;

import com.oplus.aiunit.core.base.FrameDetector;
import com.oplus.aiunit.core.base.k;
import com.oplus.aiunit.core.base.l;
import com.oplus.aiunit.core.protocol.common.ErrorCode;

/**
 * Drives the camera's embedded AIUnit FrameDetector synchronously: one call = one preview frame plus
 * the request json, returning the raw json result. Must run on a worker thread (the SDK throws on the
 * main thread).
 */
public final class CloudSession {
    private final FrameDetector detector;
    private volatile boolean started;
    private volatile boolean closed;

    public CloudSession(Context context, String unit) {
        this.detector = new CloudDetector(context, unit);
    }

    public String request(Bitmap bitmap, String json) {
        if (closed) throw new IllegalStateException("session closed");
        if (!started) {
            int rc = detector.j();
            if (rc != 0) throw new IllegalStateException("unit start failed, rc=" + rc);
            started = true;
        }
        k input = null;
        l output = null;
        boolean handed = false;
        try {
            input = detector.createInputSlot();
            output = detector.createOutputSlot();
            int set = input.s(bitmap, Boolean.TRUE);
            if (set < 0) throw new IllegalStateException("setBitmap rc=" + set + " error=" + input.w(set));
            input.d = json;
            handed = true;
            ErrorCode code = detector.f(input, output);
            String out = output.e;
            if (out == null || out.isEmpty()) {
                throw new IllegalStateException("no json result, code=" + code + (code == null ? "" : " (" + code.value() + ")"));
            }
            return out;
        } finally {
            // FrameDetector.f() releases the slots on every normal/error return path; only a failure
            // before handing the slots to f() needs an explicit cleanup here.
            if (!handed) {
                if (input != null) {
                    try { input.d(); } catch (Throwable ignored) {}
                }
                if (output != null) {
                    try { output.d(); } catch (Throwable ignored) {}
                }
            }
        }
    }

    /** Stops the AIUnit service session so its shared buffer pool is released. */
    public void close() {
        if (closed) return;
        closed = true;
        if (!started) return;
        started = false;
        try {
            detector.l();
        } catch (Throwable ignored) {
        }
    }
}
