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

    public static boolean tiltEnabled() {
        return readBoolProp(PROP_TILT_ENABLE, true);
    }

    public static boolean videoFilter4k60Enabled() {
        return readBoolProp(PROP_VIDEO_FILTER_4K60, true);
    }

    public static boolean xpanLiveEnabled() {
        return readBoolProp(PROP_XPAN_LIVE, true);
    }

    public static boolean xpanCleanEnabled() {
        return readBoolProp(PROP_XPAN_CLEAN, false);
    }

    public static boolean highPixelEffectsEnabled() {
        return readBoolProp(PROP_HIGHPIXEL_EFFECTS, true);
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
