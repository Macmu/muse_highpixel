package local.jiege.aicomposition;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.IXposedHookZygoteInit;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import local.jiege.aicomposition.palette.PaletteHooks;
import local.jiege.aicomposition.pop.PopHooks;

/**
 * LSPosed entry for muse_highpixel:
 *  - com.oplus.camera: AI 灵感构图 (baseline) + Color Palette capture bridge + POP Retro Camera mode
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
            XposedBridge.log("[AiComposition] loading into " + pkg + " (proc=" + lpparam.processName + ")");
            try {
                AiComposition.installCamera(lpparam.classLoader, apkPath);
            } catch (Throwable t) {
                XposedBridge.log("[AiComposition] installCamera failed: " + t);
            }
            try {
                PaletteHooks.installCamera(lpparam.classLoader, modulePath);
            } catch (Throwable t) {
                XposedBridge.log("[MusePalette] camera install failed: " + t);
            }
            try {
                PopHooks.installCamera(lpparam.classLoader, apkPath, dataDir, CAMERA_PKG.equals(lpparam.processName));
            } catch (Throwable t) {
                XposedBridge.log("[MusePOP] camera install failed: " + t);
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
