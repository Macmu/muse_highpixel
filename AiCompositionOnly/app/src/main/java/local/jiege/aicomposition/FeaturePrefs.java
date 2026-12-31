package local.jiege.aicomposition;

import de.robv.android.xposed.XposedHelpers;

/**
 * Runtime feature flags synced by module service.sh / setconfig.sh via persist.sys.muse_highpixel.*
 * SystemProperties so both com.oplus.camera and com.coloros.gallery3d read consistent state without
 * cross-process SharedPreferences permission issues.
 */
public final class FeaturePrefs {
    public static final String PROP_PALETTE_ENABLE = "persist.sys.muse_highpixel.palette_enable";
    public static final String PROP_POP_ENABLE = "persist.sys.muse_highpixel.pop_enable";
    public static final String PROP_POP_SDR_STYLE = "persist.sys.muse_highpixel.pop_sdr_style";
    public static final String PROP_POP_HIGH_PIXEL = "persist.sys.muse_highpixel.pop_high_pixel";

    private FeaturePrefs() {}

    public static boolean paletteEnabled() {
        return readBoolProp(PROP_PALETTE_ENABLE, true);
    }

    public static boolean popEnabled() {
        return readBoolProp(PROP_POP_ENABLE, true);
    }

    public static boolean popSdrStyle() {
        return readBoolProp(PROP_POP_SDR_STYLE, false);
    }

    public static boolean popHighPixel() {
        return readBoolProp(PROP_POP_HIGH_PIXEL, false);
    }

    private static boolean readBoolProp(String key, boolean fallback) {
        try {
            Class<?> sp = XposedHelpers.findClass("android.os.SystemProperties", null);
            String raw = (String) XposedHelpers.callStaticMethod(sp, "get", key, "");
            if (raw != null) {
                raw = raw.trim();
                if ("1".equals(raw) || "true".equalsIgnoreCase(raw)) return true;
                if ("0".equals(raw) || "false".equalsIgnoreCase(raw)) return false;
            }
        } catch (Throwable ignored) {
        }
        return fallback;
    }
}
