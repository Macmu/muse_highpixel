package local.jiege.aicomposition;

import android.os.SystemClock;
import de.robv.android.xposed.XposedHelpers;

/**
 * Runtime feature flags synced by module service.sh / setconfig.sh via persist.sys.muse_highpixel.*
 * SystemProperties so both com.oplus.camera and com.coloros.gallery3d read consistent state without
 * cross-process SharedPreferences permission issues.
 *
 * The properties are read through reflection, so hot paths must not hit SystemProperties on every
 * call. Keep a short-lived process snapshot (1 s) instead; feature toggles still take effect within
 * a second while preview/filter hooks avoid repeated reflection.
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

    private static final long CACHE_TTL_MS = 1000L;

    private static final class Snapshot {
        final long at;
        final boolean palette;
        final boolean pop;
        final boolean popSdrStyle;
        final boolean popHighPixel;
        final boolean tilt;
        final boolean videoFilter4k60;
        final boolean xpanLive;
        final boolean xpanClean;
        final boolean highPixelEffects;
        final int logLevel;

        Snapshot(long at) {
            this.at = at;
            boolean ok = readBoolProp(PROP_COMPAT_OK, true);
            this.palette = ok && readBoolProp(PROP_PALETTE_ENABLE, false);
            this.pop = ok && readBoolProp(PROP_POP_ENABLE, false);
            this.popSdrStyle = ok && readBoolProp(PROP_POP_SDR_STYLE, false);
            this.popHighPixel = ok && readBoolProp(PROP_POP_HIGH_PIXEL, false);
            this.tilt = ok && readBoolProp(PROP_TILT_ENABLE, false);
            this.videoFilter4k60 = ok && readBoolProp(PROP_VIDEO_FILTER_4K60, false);
            this.xpanLive = ok && readBoolProp(PROP_XPAN_LIVE, false);
            this.xpanClean = ok && readBoolProp(PROP_XPAN_CLEAN, false);
            this.highPixelEffects = ok && readBoolProp(PROP_HIGHPIXEL_EFFECTS, false);
            String raw = readProp(PROP_LOG_LEVEL, "1");
            this.logLevel = "0".equals(raw) ? 0 : ("2".equals(raw) ? 2 : 1);
        }
    }

    private static volatile Snapshot snapshot = new Snapshot(SystemClock.uptimeMillis());

    private FeaturePrefs() {}

    private static Snapshot current() {
        long now = SystemClock.uptimeMillis();
        Snapshot s = snapshot;
        if (s != null && now - s.at < CACHE_TTL_MS) return s;
        synchronized (FeaturePrefs.class) {
            s = snapshot;
            if (s == null || now - s.at >= CACHE_TTL_MS) {
                s = new Snapshot(now);
                snapshot = s;
            }
            return s;
        }
    }

    public static boolean paletteEnabled() {
        return current().palette;
    }

    public static boolean popEnabled() {
        return current().pop;
    }

    public static boolean popSdrStyle() {
        return current().popSdrStyle;
    }

    public static boolean popHighPixel() {
        return current().popHighPixel;
    }

    public static boolean tiltEnabled() {
        return current().tilt;
    }

    public static boolean videoFilter4k60Enabled() {
        return current().videoFilter4k60;
    }

    public static boolean xpanLiveEnabled() {
        return current().xpanLive;
    }

    public static boolean xpanCleanEnabled() {
        return current().xpanClean;
    }

    public static boolean highPixelEffectsEnabled() {
        return current().highPixelEffects;
    }

    /** Hook diagnostic logging: 0 off, 1 concise default, 2 detailed. */
    public static int logLevel() {
        return current().logLevel;
    }

    public static boolean diagLog() {
        return current().logLevel >= 2;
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
