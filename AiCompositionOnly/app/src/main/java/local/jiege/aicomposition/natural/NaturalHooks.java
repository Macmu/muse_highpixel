package local.jiege.aicomposition.natural;

import java.io.File;
import de.robv.android.xposed.XposedBridge;
import local.jiege.aicomposition.FeaturePrefs;

/** Loads the natural-mode native library in the camera process and starts the sunset-off worker. */
public final class NaturalHooks {
    private static final String TAG = "[MuseNatural] ";
    private static final String MODULE_LIB = "/data/adb/modules/muse_highpixel/lib/libmuse_natural.so";
    private static boolean started;

    private NaturalHooks() {}

    public static synchronized void installCamera(String modulePath) {
        if (!FeaturePrefs.naturalRequested()) {
            XposedBridge.log(TAG + "natural mode disabled; native sunset hook skipped");
            return;
        }
        if (started) return;
        String lastError = null;
        try {
            System.loadLibrary("muse_natural");
            started = finishInstall();
            return;
        } catch (Throwable t) {
            lastError = detail(t);
        }
        if (modulePath != null && !modulePath.isEmpty()) {
            try {
                System.load(modulePath + "!/lib/arm64-v8a/libmuse_natural.so");
                started = finishInstall();
                return;
            } catch (Throwable t) {
                lastError = detail(t);
            }
        }
        try {
            if (new File(MODULE_LIB).isFile()) {
                System.load(MODULE_LIB);
                started = finishInstall();
                return;
            }
            lastError = "module library missing: " + MODULE_LIB;
        } catch (Throwable t) {
            lastError = detail(t);
        }
        XposedBridge.log(TAG + "failed to load libmuse_natural.so: " + lastError);
    }

    private static boolean finishInstall() {
        try {
            NaturalNative.applySunsetOff();
            XposedBridge.log(TAG + "native sunset hook requested");
            return true;
        } catch (Throwable t) {
            XposedBridge.log(TAG + "applySunsetOff failed: " + t);
            return false;
        }
    }

    private static String detail(Throwable t) {
        String message = t.getMessage();
        String text = t.getClass().getSimpleName() + (message == null ? "" : ": " + message);
        return text.length() > 160 ? text.substring(0, 160) : text;
    }
}
