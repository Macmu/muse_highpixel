package local.jiege.aicomposition;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.IXposedHookZygoteInit;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import local.jiege.aicomposition.highpixel.HighPixelEffectsHooks;
import local.jiege.aicomposition.natural.NaturalHooks;
import local.jiege.aicomposition.palette.PaletteHooks;
import local.jiege.aicomposition.pop.PopHooks;
import local.jiege.aicomposition.tilt.TiltShiftHooks;
import local.jiege.aicomposition.video.VideoFilter4k60Hooks;
import local.jiege.aicomposition.xpan.XpanLiveHooks;

/**
 * LSPosed entry for muse_highpixel:
 *  - com.oplus.camera: AI 灵感构图 (baseline) + Color Palette bridge + POP Retro Camera +
 *    Tilt-Shift + 4K/60fps Video Filters + XPan Live/Clean + Hasselblad HighPixel Effects
 *  - com.coloros.gallery3d: ColorOS Gallery Color Palette ("色彩风格")
 *
 * Each extension is independently exception-isolated and toggleable via config.prop / WebUI.
 */
public final class ModuleEntry implements IXposedHookLoadPackage, IXposedHookZygoteInit {
    private static final String CAMERA_PKG = "com.oplus.camera";
    private static final String GALLERY_PKG = "com.coloros.gallery3d";
    private static volatile String modulePath;

    @Override
    public void initZygote(StartupParam startupParam) {
        modulePath = startupParam.modulePath;
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || lpparam.packageName == null) return;
        String pkg = lpparam.packageName;
        String apkPath = lpparam.appInfo != null ? lpparam.appInfo.sourceDir : null;
        String dataDir = lpparam.appInfo != null ? lpparam.appInfo.dataDir : null;

        if (CAMERA_PKG.equals(pkg)) {
            boolean isMainProc = CAMERA_PKG.equals(lpparam.processName);
            XposedBridge.log("[AiComposition] loading into " + pkg + " (proc=" + lpparam.processName + ")");
            try {
                AiComposition.installCamera(lpparam.classLoader, apkPath);
            } catch (Throwable t) {
                XposedBridge.log("[AiComposition] installCamera failed: " + t);
            }
            try {
                AiCompositionModeGate.installCamera(lpparam.classLoader);
            } catch (Throwable t) {
                XposedBridge.log("[MuseAiGate] install failed: " + t);
            }
            try {
                PaletteHooks.installCamera(lpparam.classLoader, modulePath);
            } catch (Throwable t) {
                XposedBridge.log("[MusePalette] camera install failed: " + t);
            }
            try {
                NaturalHooks.installCamera(modulePath);
            } catch (Throwable t) {
                XposedBridge.log("[MuseNatural] camera install failed: " + t);
            }
            try {
                PopHooks.installCamera(lpparam.classLoader, apkPath, dataDir, isMainProc);
            } catch (Throwable t) {
                XposedBridge.log("[MusePOP] camera install failed: " + t);
            }
            try {
                TiltShiftHooks.installCamera(lpparam.classLoader);
            } catch (Throwable t) {
                XposedBridge.log("[MuseTilt] camera install failed: " + t);
            }
            try {
                HighPixelEffectsHooks.installCaptureDeferScope(lpparam.classLoader);
            } catch (Throwable t) {
                XposedBridge.log("[MuseHighPixelFx] capture defer scope install failed: " + t);
            }
            if (FeaturePrefs.highPixelEffectsEnabled()) {
                try {
                    HighPixelEffectsHooks.installShortModeName();
                } catch (Throwable t) {
                    XposedBridge.log("[MuseHighPixelFx] short mode name install failed: " + t);
                }
            }

            DexSymbolFinder.CameraSymbols syms = null;
            try {
                syms = DexSymbolFinder.resolveCamera(lpparam.classLoader, apkPath, dataDir);
            } catch (Throwable t) {
                XposedBridge.log("[MuseSymbols] resolveCamera failed: " + t);
            }
            if (syms != null) {
                try {
                    VideoFilter4k60Hooks.installCamera(lpparam.classLoader, syms);
                } catch (Throwable t) {
                    XposedBridge.log("[MuseVid4K60] camera install failed: " + t);
                }
                try {
                    HighPixelEffectsHooks.installCamera(lpparam.classLoader, syms);
                } catch (Throwable t) {
                    XposedBridge.log("[MuseHighPixelFx] camera install failed: " + t);
                }
                try {
                    XpanLiveHooks.installCamera(lpparam.classLoader, syms);
                } catch (Throwable t) {
                    XposedBridge.log("[MuseXpanLive] camera install failed: " + t);
                }
            }
        } else if (GALLERY_PKG.equals(pkg)) {
            if (!GALLERY_PKG.equals(lpparam.processName)) return;
            XposedBridge.log("[MusePalette] loading into " + pkg);
            try {
                PaletteHooks.installGallery(lpparam.classLoader, apkPath, dataDir, modulePath);
            } catch (Throwable t) {
                XposedBridge.log("[MusePalette] gallery install failed: " + t);
            }
        }
    }

    static String modulePath() {
        return modulePath;
    }
}
