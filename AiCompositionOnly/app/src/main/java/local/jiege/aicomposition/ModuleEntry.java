package local.jiege.aicomposition;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.IXposedHookZygoteInit;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Standalone LSPosed entry for AI 灵感构图.
 * Scope: com.oplus.camera only. No KernelSU mount or native .so required.
 */
public final class ModuleEntry implements IXposedHookZygoteInit, IXposedHookLoadPackage {
    private static final String CAMERA_PKG = "com.oplus.camera";
    private static volatile String modulePath;

    @Override
    public void initZygote(StartupParam startupParam) {
        modulePath = startupParam.modulePath;
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!CAMERA_PKG.equals(lpparam.packageName)) return;
        XposedBridge.log("[AiComposition] loading into " + lpparam.packageName);
        AiComposition.installCamera(lpparam.classLoader, lpparam.appInfo.sourceDir);
    }

    static String modulePath() {
        return modulePath;
    }
}
