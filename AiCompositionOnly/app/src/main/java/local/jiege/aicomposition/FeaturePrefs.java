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
    public static final String PROP_TILT_ENABLE = "persist.sys.muse_highpixel.tilt_enable";
    public static final String PROP_VIDEO_FILTER_4K60 = "persist.sys.muse_highpixel.video_filter_4k60_enable";
    public static final String PROP_XPAN_LIVE = "persist.sys.muse_highpixel.xpan_live_enable";
    public static final String PROP_XPAN_CLEAN = "persist.sys.muse_highpixel.xpan_clean_enable";
    public static final String PROP_HIGHPIXEL_EFFECTS = "persist.sys.muse_highpixel.highpixel_effects_enable";
    public static final String PROP_COMPAT_OK = "persist.sys.muse_highpixel.compat_ok";
    public static final String PROP_LOG_LEVEL = "persist.sys.muse_highpixel.log_level";

    private FeaturePrefs() {}

    private static boolean compatOk() {
        return readBoolProp(PROP_COMPAT_OK, true);
    }

    public static boolean paletteEnabled() {
        return compatOk() && readBoolProp(PROP_PALETTE_ENABLE, false);
    }

    public static boolean popEnabled() {
        return compatOk() && readBoolProp(PROP_POP_ENABLE, false);
    }

    public static boolean popSdrStyle() {
        return compatOk() && readBoolProp(PROP_POP_SDR_STYLE, false);
    }

    public static boolean popHighPixel() {
        return compatOk() && readBoolProp(PROP_POP_HIGH_PIXEL, false);
    }

    public static boolean tiltEnabled() {
        return compatOk() && readBoolProp(PROP_TILT_ENABLE, false);
    }

    public static boolean videoFilter4k60Enabled() {
        return compatOk() && readBoolProp(PROP_VIDEO_FILTER_4K60, false);
    }

    public static boolean xpanLiveEnabled() {
        return compatOk() && readBoolProp(PROP_XPAN_LIVE, false);
    }

    public static boolean xpanCleanEnabled() {
        return compatOk() && readBoolProp(PROP_XPAN_CLEAN, false);
    }

    public static boolean highPixelEffectsEnabled() {
        return compatOk() && readBoolProp(PROP_HIGHPIXEL_EFFECTS, false);
    }


    /** Hook diagnostic logging: 0 off, 1 concise default, 2 detailed. */
    public static int logLevel() {
        try {
            String raw = readProp(PROP_LOG_LEVEL, "1");
            if ("0".equals(raw)) return 0;
            if ("2".equals(raw)) return 2;
            return 1;
        } catch (Throwable ignored) {
            return 1;
        }
    }

    public static boolean diagLog() {
        return logLevel() >= 2;
    }

    private static String readProp(String key, String fallback) {
        try {
            Class<?> sp = XposedHelpers.findClass("android.os.SystemProperties", null);
            String raw = (String) XposedHelpers.callStaticMethod(sp, "get", key, fallback);
            return raw == null ? fallback : raw.trim();
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private static boolean readBoolProp(String key, boolean fallback) {
        try {
            String raw = readProp(key, "");
            if (!raw.isEmpty()) {
                if ("1".equals(raw) || "true".equalsIgnoreCase(raw)) return true;
                if ("0".equals(raw) || "false".equalsIgnoreCase(raw)) return false;
            }
        } catch (Throwable ignored) {
        }
        return fallback;
    }

}
