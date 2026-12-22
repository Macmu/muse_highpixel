package local.jiege.aicomposition;

/**
 * Keeps the suggested target on the scene while the phone turns.
 * Verbatim from OmniCam Opus (only package name updated).
 */
final class AiCompositionAttitude {
    /** 35 mm equivalent focal length of the 1x lens (23 mm) against the 43.27 mm diagonal of the frame. */
    private static final double DIAGONAL_MM = 43.27;
    private static final double FOCAL_1X_MM = 23.0;

    private static float[] start;
    private static double startX;
    private static double startY;
    private static double focal;

    private AiCompositionAttitude() {}

    static synchronized void clear() {
        start = null;
    }

    private static boolean valid(float[] q) {
        if (q == null || q.length < 4) return false;
        double n = 0;
        for (int i = 0; i < 4; i++) { if (!Float.isFinite(q[i])) return false; n += q[i] * q[i]; }
        return n > 1e-8;
    }

    static synchronized void anchor(float[] attitude, float x, float y, int width, int height, float zoom) {
        start = valid(attitude) ? attitude.clone() : null;
        startX = x;
        startY = y;
        double diagonal = Math.hypot(width, height);
        focal = diagonal / 2 / (DIAGONAL_MM / 2 / FOCAL_1X_MM) * Math.max(zoom, 1f);
    }

    static synchronized float[] project(float[] attitude, int width, int height) {
        if (start == null || !valid(attitude) || focal <= 0) return null;
        double[] ray = {(startX - width / 2.0) / focal, -(startY - height / 2.0) / focal, -1};
        double[] world = rotate(start, ray, false);
        double[] now = rotate(attitude, world, true);
        if (now[2] >= -1e-3) return null;
        return new float[]{(float) (width / 2.0 + focal * now[0] / -now[2]), (float) (height / 2.0 - focal * now[1] / -now[2])};
    }

    private static double[] rotate(float[] q, double[] v, boolean inverse) {
        double w = q[0];
        double x = inverse ? -q[1] : q[1];
        double y = inverse ? -q[2] : q[2];
        double z = inverse ? -q[3] : q[3];
        double norm = Math.sqrt(w * w + x * x + y * y + z * z);
        w /= norm;
        x /= norm;
        y /= norm;
        z /= norm;
        double tx = y * v[2] - z * v[1] + w * v[0];
        double ty = z * v[0] - x * v[2] + w * v[1];
        double tz = x * v[1] - y * v[0] + w * v[2];
        return new double[]{
            v[0] + 2 * (y * tz - z * ty),
            v[1] + 2 * (z * tx - x * tz),
            v[2] + 2 * (x * ty - y * tx)};
    }
}
