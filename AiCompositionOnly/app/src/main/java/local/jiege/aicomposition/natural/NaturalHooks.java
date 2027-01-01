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
        if (!FeaturePrefs.naturalEnabled()) {
            XposedBridge.log(TAG + "natural mode disabled; native sunset hook skipped");
            return;
        }
        if (started) return;
        if (!loadLibrary(modulePath)) {
            XposedBridge.log(TAG + "failed to load libmuse_natural.so");
            return;
        }
        try {
            NaturalNative.applySunsetOff();
            started = true;
            XposedBridge.log(TAG + "native sunset hook requested");
        } catch (Throwable t) {
            XposedBridge.log(TAG + "applySunsetOff failed: " + t);
        }
    }

    private static boolean loadLibrary(String modulePath) {
        try {
            System.loadLibrary("muse_natural");
            return true;
        } catch (Throwable ignored) {
        }
        if (modulePath != null && !modulePath.isEmpty()) {
            try {
                System.load(modulePath + "!/lib/arm64-v8a/libmuse_natural.so");
                return true;
            } catch (Throwable ignored) {
            }
        }
        try {
            if (new File(MODULE_LIB).isFile()) {
                System.load(MODULE_LIB);
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }
}
