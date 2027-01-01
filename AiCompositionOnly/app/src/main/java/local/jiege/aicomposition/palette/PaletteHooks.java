package local.jiege.aicomposition.palette;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import local.jiege.aicomposition.DexSymbolFinder;
import local.jiege.aicomposition.FeaturePrefs;

/**
 * ColorOS Gallery color palette ("色彩风格") and camera-side palette capture hooks for Find X8 Ultra.
 *
 * Supports both:
 *  - Gallery 17.24.80+ (stock fused GL_RGBA16F SDK + selective X10 BasicTone bridge)
 *  - Legacy Gallery (< 17.24.80, staged com.oplus.camera.unit.sdk.jar + P010 fallback)
 *
 * Strictly gated by FeaturePrefs.paletteEnabled() (persist.sys.muse_highpixel.palette_enable).
 */
public final class PaletteHooks {
    private static final String TAG = "[MusePalette] ";
    private static final String GALLERY_PKG = "com.coloros.gallery3d";
    private static final String SDK_JAR = "com.oplus.camera.unit.sdk.jar";
    private static final String STAGED_SDK = "/data/user/0/com.coloros.gallery3d/files/jiege_ipu/com.oplus.camera.unit.sdk.jar";
    private static final String LIBRARY_PATH = "/product/lib64:/system/lib64";
    private static final long MIN_FUSED_RGBA16F_VERSION_CODE = 17024080L;

    private static final String EDITOR = "com.oplus.gallery.pictureeditorpage.PhotoEditorActivity";
    private static final String PALETTE_PARAMETER = "com.oplus.tbluniformeditor.plugins.colorpalette.ColorPaletteParameter";
    private static final String CONTAINER = "com.oplus.gallery.foundation.fileaccess.extension.FileExtendedContainer";
    private static final String OPEN_MODE = "com.oplus.gallery.foundation.fileaccess.extension.OpenFileMode";
    private static final String FILTER_INFO = "filter.info";
    private static final String CAPTURE_MODE = "capture.mode";
    private static final String MASTER_PRESET_INFO = "master.mode.preset.info";
    private static final int FILTER_NAME_OFFSET = 28;
    private static final int FILTER_NAME_LENGTH = 100;
    private static final int IS_PALETTE_OFFSET = 140;
    private static final int PALETTE_ALGO_USED_OFFSET = 144;

    private static volatile boolean masterPhoto;
    private static volatile boolean photoPalette = true;
    private static volatile Set<String> masterTypes = Collections.emptySet();
    private static volatile Object fallbackPaletteRow;
    private static final ThreadLocal<Boolean> READING_MODE = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> IN_PALETTE_LOOKUP = new ThreadLocal<>();

    private static final Set<String> KNOWN_MASTER_TYPES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "portra400_master.bin",
            "positive_master.bin",
            "blackandwhite_HC_master.bin",
            "fuji-nc_master.bin",
            "fuji_cc_master.bin",
            "fuji-proNegHi_master.bin",
            "800t_master.bin"
    )));

    private static final Map<String, int[]> CAMERA_SEEKBAR_PALETTE = buildCameraSeekbarPalette();

    private static final String STOCK_300_BASICTONE_SHA256 = "baf6499d7bc2dc2bc30ba2c45ba7071a26c5b7622a40cfdea59f25fa191cc612";
    private static final String STOCK_BASICTONE_PATH = "/odm/lib64/libBasicTonePhoto.so";
    private static volatile Boolean stockNativePalette;

    private PaletteHooks() {}

    private static boolean hasStockNativePalette() {
        Boolean cached = stockNativePalette;
        if (cached != null) return cached;
        boolean res = false;
        try {
            java.io.File f = new java.io.File(STOCK_BASICTONE_PATH);
            if (f.isFile() && f.canRead()) {
                java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
                try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
                }
                StringBuilder sb = new StringBuilder();
                for (byte b : md.digest()) sb.append(String.format(java.util.Locale.ROOT, "%02x", b & 0xFF));
                res = STOCK_300_BASICTONE_SHA256.equalsIgnoreCase(sb.toString());
            }
        } catch (Throwable ignored) {
        }
        stockNativePalette = res;
        return res;
    }

    public static void installGallery(ClassLoader classLoader, String apkPath, String dataDir, String modulePath) {
        if (!FeaturePrefs.paletteEnabled()) {
            XposedBridge.log(TAG + "disabled by config; keeping stock gallery");
            return;
        }
        long vc = galleryVersionCode();
        DexSymbolFinder.GallerySymbols syms = DexSymbolFinder.resolveGallery(classLoader, apkPath, dataDir);

        boolean stockNative = hasStockNativePalette();
        if (!stockNative) {
            loadNativeLib("muse_gallery_compat", modulePath);
            loadNativeLib("muse_palette_x10", modulePath);
        } else {
            XposedBridge.log(TAG + "stock .300 libBasicTonePhoto has native PaletteSCLut; retaining stock native engine");
        }

        if (vc < 0 || vc >= MIN_FUSED_RGBA16F_VERSION_CODE) {
            XposedBridge.log(TAG + "Gallery 17.24.80+ (vc=" + vc + "): using stock fused SDK + X10 native bridge");
            ClassLoader sdkLoader = findStockSdkLoader(classLoader);
            guard("ipu-recover", () -> installIpuRecoverFix(sdkLoader != null ? sdkLoader : classLoader));
            guard("master-hdr", () -> installMasterWithoutTransformData(sdkLoader));
            guard("palette-tables", () -> {
                installPaletteTableFallback(sdkLoader);
                installPaletteTableFallback(classLoader);
                installMasterTypesCapture(sdkLoader);
            });
            guard("feature-switches", () -> installGalleryFeatureSwitchHook(syms.configGetBoolean));
            guard("palette-scope", () -> installGalleryPaletteScope(classLoader, syms.colorPaletteModeLazy));
        } else {
            XposedBridge.log(TAG + "Legacy Gallery (vc=" + vc + "): staging camera unit SDK");
            ClassLoader replaced = replaceSdkLoader(classLoader);
            if (replaced != null) {
                guard("master-hdr", () -> installMasterWithoutTransformData(replaced));
                guard("palette-tables", () -> {
                    installPaletteTableFallback(replaced);
                    installPaletteTableFallback(classLoader);
                    installMasterTypesCapture(replaced);
                });
                guard("feature-switches", () -> installGalleryFeatureSwitchHook(syms.configGetBoolean));
                guard("palette-scope", () -> installGalleryPaletteScope(classLoader, syms.colorPaletteModeLazy));
            }
        }
    }

    public static void installCamera(ClassLoader classLoader, String modulePath) {
        if (!FeaturePrefs.paletteEnabled()) {
            return;
        }
        if (!hasStockNativePalette()) {
            loadNativeLib("muse_capture_compat", modulePath);
            loadNativeLib("muse_palette_x10", modulePath);
        } else {
            XposedBridge.log(TAG + "camera retaining stock .300 libBasicTonePhoto native palette");
        }
        guard("cam-palette-capture", () -> hookCameraPaletteCapture(classLoader));
        guard("cam-palette-seekbar", () -> hookCameraPaletteSeekbar(classLoader));
        guard("cam-palette-colors", () -> hookCameraPaletteColors(classLoader));
        XposedBridge.log(TAG + "camera palette bridge active");
    }

    // --- Gallery SDK & feature switch hooks ---------------------------------------------------

    private static long galleryVersionCode() {
        try {
            Context ctx = currentContext();
            if (ctx == null) return -1L;
            PackageManager pm = ctx.getPackageManager();
            PackageInfo pi = pm != null ? pm.getPackageInfo(GALLERY_PKG, 0) : null;
            return pi != null ? pi.getLongVersionCode() : -1L;
        } catch (Throwable t) {
            XposedBridge.log(TAG + "versionCode read failed: " + t);
            return -1L;
        }
    }

    private static Context currentContext() {
        try {
            Class<?> at = XposedHelpers.findClass("android.app.ActivityThread", null);
            Object app = XposedHelpers.callStaticMethod(at, "currentApplication");
            if (app instanceof Application) {
                Application a = (Application) app;
                return a.getApplicationContext() != null ? a.getApplicationContext() : a;
            }
            Object thread = XposedHelpers.callStaticMethod(at, "currentActivityThread");
            if (thread != null) {
                Object sysCtx = XposedHelpers.callMethod(thread, "getSystemContext");
                if (sysCtx instanceof Context) return (Context) sysCtx;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static ClassLoader findStockSdkLoader(ClassLoader cl) {
        while (cl != null) {
            try {
                Object field = XposedHelpers.getObjectField(cl, "sharedLibraryLoaders");
                if (field instanceof ClassLoader[]) {
                    for (ClassLoader lib : (ClassLoader[]) field) {
                        if (lib != null && lib.toString().contains(SDK_JAR)) {
                            return lib;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
            cl = cl.getParent();
        }
        return null;
    }

    private static ClassLoader replaceSdkLoader(ClassLoader classLoader) {
        if (!new File(STAGED_SDK).canRead()) {
            XposedBridge.log(TAG + "staged SDK missing or unreadable: " + STAGED_SDK);
            return null;
        }
        for (ClassLoader cl = classLoader; cl != null; cl = cl.getParent()) {
            try {
                Object field = XposedHelpers.getObjectField(cl, "sharedLibraryLoaders");
                if (!(field instanceof ClassLoader[])) continue;
                ClassLoader[] loaders = (ClassLoader[]) field;
                for (int i = 0; i < loaders.length; i++) {
                    ClassLoader cur = loaders[i];
                    if (cur != null && cur.toString().contains(SDK_JAR)) {
                        ClassLoader created = createSharedLibLoader(cur.getParent());
                        if (created != null) {
                            loaders[i] = created;
                            p010PathOnly(created);
                            return created;
                        }
                    }
                }
            } catch (Throwable t) {
                XposedBridge.log(TAG + "replaceSdkLoader failed: " + t);
            }
        }
        XposedBridge.log(TAG + "camera unit SDK loader not found");
        return null;
    }

    private static ClassLoader createSharedLibLoader(ClassLoader parent) {
        try {
            Class<?> factory = XposedHelpers.findClass("com.android.internal.os.ClassLoaderFactory", null);
            return (ClassLoader) XposedHelpers.callStaticMethod(
                    factory, "createClassLoader",
                    new Class<?>[]{String.class, String.class, String.class, ClassLoader.class, int.class, boolean.class, String.class},
                    STAGED_SDK, LIBRARY_PATH, LIBRARY_PATH, parent, Build.VERSION.SDK_INT, Boolean.TRUE, null);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "createClassLoader failed: " + t);
            return null;
        }
    }

    private static void p010PathOnly(ClassLoader sdkLoader) {
        try {
            Class<?> unitCls = XposedHelpers.findClass("com.oplus.ocs.camera.ipusdk.processunit.palette.PaletteProcessUnitSDK", sdkLoader);
            XposedHelpers.findAndHookMethod(unitCls, "isTextureRequest", XC_MethodReplacement.returnConstant(Boolean.FALSE));
            final AtomicInteger count = new AtomicInteger();
            XposedBridge.hookAllMethods(unitCls, "processImage", new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (count.incrementAndGet() <= 5) {
                        XposedBridge.log(TAG + "legacy P010 processImage #" + count.get());
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log(TAG + "p010PathOnly failed: " + t);
        }
    }

    private static void installIpuRecoverFix(ClassLoader sdkLoader) {
        if (sdkLoader == null) return;
        Class<?> base = XposedHelpers.findClassIfExists("com.oplus.ocs.camera.ipusdk.processunit.BaseProcessUnitSDK", sdkLoader);
        if (base == null) return;
        XposedHelpers.findAndHookMethod(base, "getVendorTagConfig", String.class, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (!param.hasThrowable() && "com.oplus.camera.capture.hdr.support".equals(param.args[0])) {
                    Object res = param.getResult();
                    if (res == null || String.valueOf(res).trim().isEmpty()) {
                        param.setResult("1");
                    }
                }
            }
        });
    }

    private static void installMasterWithoutTransformData(ClassLoader sdkLoader) {
        if (sdkLoader == null) return;
        Class<?> base = XposedHelpers.findClassIfExists("com.oplus.ocs.camera.ipusdk.processunit.BaseProcessUnitSDK", sdkLoader);
        Class<?> key = XposedHelpers.findClassIfExists("com.oplus.ocs.camera.ipusdk.processunit.RequestKey", sdkLoader);
        if (base == null || key == null) return;
        XposedHelpers.findAndHookMethod(base, "setProcessParameter", key, Object.class, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                if (!masterPhoto || param.args[0] == null) return;
                Object keyName = XposedHelpers.getObjectField(param.args[0], "mKeyName");
                if ("hdr_transform_data".equals(keyName) && isPaletteOrFilterUnit(param.thisObject)) {
                    param.args[1] = new byte[0];
                }
            }
        });
    }

    private static boolean isPaletteOrFilterUnit(Object unit) {
        if (unit == null) return false;
        String name = unit.getClass().getName();
        return name.contains(".processunit.palette.") || name.contains(".processunit.filter.");
    }

    private static void installGalleryFeatureSwitchHook(Method configGetBoolean) {
        if (configGetBoolean == null) {
            XposedBridge.log(TAG + "Config.getBoolean symbol missing");
            return;
        }
        XposedBridge.hookMethod(configGetBoolean, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                if (param.args != null && param.args.length > 0) {
                    Object key = param.args[0];
                    if ("feature_is_support_color_palette".equals(key)
                            || "feature_is_support_uhdr_transform".equals(key)
                            || "feature_is_support_ipu_filter".equals(key)) {
                        param.setResult(Boolean.TRUE);
                    }
                }
            }
        });
        XposedBridge.log(TAG + "feature switch hook installed");
    }

    private static void installMasterTypesCapture(ClassLoader sdkLoader) {
        if (sdkLoader == null) return;
        final Class<?> mgr = XposedHelpers.findClassIfExists(
                "com.oplus.ocs.camera.ipusdk.processunit.filter.list.FilterGroupManager", sdkLoader);
        if (mgr == null) return;
        XposedBridge.hookAllMethods(mgr, "init", new XC_MethodHook() {
            @SuppressWarnings("unchecked")
            @Override protected void afterHookedMethod(MethodHookParam param) {
                try {
                    Object proGroup = XposedHelpers.getStaticObjectField(mgr, "sProFilterGroup");
                    if (proGroup != null) {
                        Object list = XposedHelpers.getObjectField(proGroup, "mBackTypeList");
                        if (list instanceof List) {
                            Set<String> merged = new HashSet<>(KNOWN_MASTER_TYPES);
                            merged.addAll((List<String>) list);
                            masterTypes = Collections.unmodifiableSet(merged);
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
        });
    }

    private static void installPaletteTableFallback(ClassLoader cl) {
        if (cl == null) return;
        final Class<?> colorTable = XposedHelpers.findClassIfExists(
                "com.oplus.ocs.camera.ipusdk.processunit.filter.palette.PaletteColorTable", cl);
        if (colorTable != null) {
            XposedBridge.hookAllMethods(colorTable, "get", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (param.hasThrowable() || param.getResult() != null
                            || Boolean.TRUE.equals(IN_PALETTE_LOOKUP.get())
                            || param.args == null || param.args.length == 0
                            || !(param.args[0] instanceof String)
                            || ((String) param.args[0]).isEmpty()) {
                        return;
                    }
                    Object row = resolveFallbackPaletteRow(colorTable);
                    if (row != null) param.setResult(row);
                }
            });
            try {
                XposedBridge.hookAllMethods(colorTable, "hasPalette", new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam param) {
                        if (!param.hasThrowable() && Boolean.FALSE.equals(param.getResult())
                                && param.args != null && param.args.length > 0
                                && param.args[0] instanceof String
                                && !((String) param.args[0]).isEmpty()) {
                            param.setResult(Boolean.TRUE);
                        }
                    }
                });
            } catch (Throwable ignored) {
            }
        }
        final Class<?> seekTable = XposedHelpers.findClassIfExists(
                "com.oplus.ocs.camera.ipusdk.processunit.filter.palette.PaletteSeekbarColorTable", cl);
        if (seekTable != null) {
            XposedBridge.hookAllMethods(seekTable, "get", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (!param.hasThrowable() && param.getResult() == null
                            && param.args != null && param.args.length > 0
                            && param.args[0] instanceof String
                            && !"default".equals(param.args[0])) {
                        try {
                            Object def = XposedHelpers.callStaticMethod(seekTable, "get", "default");
                            if (def != null) param.setResult(def);
                        } catch (Throwable ignored) {
                        }
                    }
                }
            });
        }
    }

    private static Object resolveFallbackPaletteRow(Class<?> tableCls) {
        if (fallbackPaletteRow != null) return fallbackPaletteRow;
        IN_PALETTE_LOOKUP.set(Boolean.TRUE);
        try {
            String[] candidates = {"default", "portra400_normal.bin", "portra400_master.bin", "fuji_cc.bin", "qing_tou.bin"};
            for (String key : candidates) {
                try {
                    Object row = XposedHelpers.callStaticMethod(tableCls, "get", key);
                    if (row != null) {
                        fallbackPaletteRow = row;
                        return row;
                    }
                } catch (Throwable ignored) {
                }
            }
            for (Field f : tableCls.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers())) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(null);
                    if (v == null) continue;
                    if (v.getClass().getName().endsWith("PaletteColorRow")) {
                        fallbackPaletteRow = v;
                        return v;
                    }
                    if (v instanceof Map) {
                        for (Object val : ((Map<?, ?>) v).values()) {
                            if (val != null && val.getClass().getName().endsWith("PaletteColorRow")) {
                                fallbackPaletteRow = val;
                                return val;
                            }
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
            return null;
        } finally {
            IN_PALETTE_LOOKUP.remove();
        }
    }

    // --- Gallery Palette Scope (ordinary/portrait/night/master photo handling) ----------------

    private static void installGalleryPaletteScope(final ClassLoader classLoader, Field lazyField) {
        if (lazyField != null) {
            try {
                final Object origLazy = lazyField.get(null);
                Class<?> lazyType = lazyField.getType();
                if (origLazy != null && lazyType.isInterface()) {
                    Object proxy = Proxy.newProxyInstance(
                            lazyType.getClassLoader(),
                            new Class<?>[]{lazyType},
                            (p, m, args) -> {
                                Object r = m.invoke(origLazy, args);
                                if ("getValue".equals(m.getName())) {
                                    return Boolean.TRUE.equals(r) && photoPalette;
                                }
                                return r;
                            });
                    lazyField.set(null, proxy);
                }
            } catch (Throwable t) {
                XposedBridge.log(TAG + "ColorPaletteMode.lazy proxy skipped: " + t);
            }
        }

        XposedHelpers.findAndHookMethod(EDITOR, classLoader, "onCreate", Bundle.class, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam param) {
                Activity activity = (Activity) param.thisObject;
                masterPhoto = false;
                photoPalette = inspectEditedCapture(activity, editedImage(activity.getIntent()), classLoader);
            }
        });

        try {
            XposedHelpers.findAndHookMethod(PALETTE_PARAMETER, classLoader, "shouldPassThroughAsOriginal", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (!masterPhoto || Boolean.TRUE.equals(param.getResult())) return;
                    Object fidObj = null;
                    try {
                        fidObj = XposedHelpers.getObjectField(param.thisObject, "filterId");
                    } catch (Throwable ignored) {
                    }
                    String fid = fidObj instanceof String ? ((String) fidObj).trim() : "";
                    boolean isDefaultFilter = fid.isEmpty() || "default".equals(fid);
                    boolean untouched = (Integer) XposedHelpers.callMethod(param.thisObject, "getTone") == 0
                            && (Integer) XposedHelpers.callMethod(param.thisObject, "getFilterSaturation") == 0
                            && (Integer) XposedHelpers.callMethod(param.thisObject, "getSoftLight") == -1;
                    if (isDefaultFilter && untouched) {
                        param.setResult(Boolean.TRUE);
                    }
                }
            });
        } catch (Throwable ignored) {
        }

        XposedHelpers.findAndHookMethod(CONTAINER, classLoader, "getExtensionData", String.class, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (!FILTER_INFO.equals(param.args[0]) || READING_MODE.get() != null) return;
                byte[] info = (byte[]) param.getResult();
                if (info == null || info.length < FILTER_NAME_OFFSET + FILTER_NAME_LENGTH) return;
                READING_MODE.set(Boolean.TRUE);
                try {
                    byte[] capMode = (byte[]) XposedHelpers.callMethod(param.thisObject, "getExtensionData", CAPTURE_MODE);
                    if (!isMasterExtension(param.thisObject, capMode)) return;
                    byte[] mapped = mapMasterFilterInfo(info);
                    if (mapped != null) param.setResult(mapped);
                } finally {
                    READING_MODE.remove();
                }
            }
        });

        XposedBridge.log(TAG + "palette scope hooks installed");
    }

    private static Uri editedImage(Intent intent) {
        if (intent == null) return null;
        if (intent.getBooleanExtra("editor_from_photo", false)) {
            String uri = intent.getStringExtra("editor_image_uri");
            return uri == null ? null : Uri.parse(uri);
        }
        return intent.getData();
    }

    private static boolean inspectEditedCapture(Activity activity, Uri uri, ClassLoader classLoader) {
        if (uri == null) return true;
        Object container = null;
        try {
            container = XposedHelpers.newInstance(XposedHelpers.findClass(CONTAINER, classLoader));
            Object modeRead = XposedHelpers.getStaticObjectField(XposedHelpers.findClass(OPEN_MODE, classLoader), "MODE_READ");
            if (!Boolean.TRUE.equals(XposedHelpers.callMethod(container, "setDataSource", activity, uri, modeRead))) {
                return true;
            }
            byte[] filterInfo = (byte[]) XposedHelpers.callMethod(container, "getExtensionData", FILTER_INFO);
            byte[] capMode = (byte[]) XposedHelpers.callMethod(container, "getExtensionData", CAPTURE_MODE);
            masterPhoto = isMasterExtension(container, capMode);
            boolean usePalette = filterInfo == null || hasPaletteSemantics(filterInfo) || masterPhoto;
            XposedBridge.log(TAG + "editing " + uri + ": " + (usePalette ? "palette" : "filter") + " (master=" + masterPhoto + ")");
            return usePalette;
        } catch (Throwable t) {
            XposedBridge.log(TAG + "inspectEditedCapture failed: " + t);
            return true;
        } finally {
            if (container != null) {
                try {
                    XposedHelpers.callMethod(container, "close");
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static boolean isMasterCapture(byte[] mode) {
        return mode != null && new String(mode, StandardCharsets.UTF_8).startsWith("master");
    }

    /** Newer gallery builds may omit capture.mode for master HEIC; the master preset extension still marks it. */
    private static boolean isMasterExtension(Object container, byte[] mode) {
        if (isMasterCapture(mode)) return true;
        if (container == null) return false;
        try {
            Object preset = XposedHelpers.callMethod(container, "getExtensionData", MASTER_PRESET_INFO);
            return preset instanceof byte[] && ((byte[]) preset).length > 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean hasPaletteSemantics(byte[] info) {
        if (info.length < 148) return false;
        ByteBuffer buf = ByteBuffer.wrap(info).order(ByteOrder.LITTLE_ENDIAN);
        if (buf.getFloat(0) < 5.0f) return false;
        return buf.getInt(IS_PALETTE_OFFSET) == 1 || buf.getInt(PALETTE_ALGO_USED_OFFSET) == 1;
    }

    private static byte[] mapMasterFilterInfo(byte[] info) {
        int end = FILTER_NAME_OFFSET;
        while (end < FILTER_NAME_OFFSET + FILTER_NAME_LENGTH && info[end] != 0) end++;
        String name = new String(info, FILTER_NAME_OFFSET, end - FILTER_NAME_OFFSET, StandardCharsets.UTF_8);
        String mapped = resolveMasterType(name);
        if (mapped == null || mapped.equals(name) || mapped.length() >= FILTER_NAME_LENGTH) return null;
        byte[] copy = info.clone();
        Arrays.fill(copy, FILTER_NAME_OFFSET, FILTER_NAME_OFFSET + FILTER_NAME_LENGTH, (byte) 0);
        byte[] bytes = mapped.getBytes(StandardCharsets.UTF_8);
        System.arraycopy(bytes, 0, copy, FILTER_NAME_OFFSET, bytes.length);
        return copy;
    }

    private static String resolveMasterType(String name) {
        if (name == null || name.isEmpty()) return null;
        Set<String> types = masterTypes.isEmpty() ? KNOWN_MASTER_TYPES : masterTypes;
        if (types.contains(name)) return null;
        String stem = name.endsWith(".bin") ? name.substring(0, name.length() - 4) : name;
        int idx = stem.indexOf("_normal");
        if (idx < 0) idx = stem.indexOf("_sdr");
        if (idx < 0) idx = stem.indexOf("_hdr");
        if (idx >= 0) stem = stem.substring(0, idx);
        String candidate = stem + "_master.bin";
        return types.contains(candidate) ? candidate : null;
    }

    // --- Camera-side palette capture & color table hooks -------------------------------------

    private static void hookCameraPaletteCapture(ClassLoader classLoader) {
        Class<?> apsProc = XposedHelpers.findClassIfExists("com.oplus.ocs.camera.consumer.ApsProcessor", classLoader);
        Class<?> reqTag = XposedHelpers.findClassIfExists("com.oplus.ocs.camera.common.util.CameraRequestTag", classLoader);
        Class<?> paramKeys = XposedHelpers.findClassIfExists("com.oplus.ocs.camera.common.util.ParameterKeys", classLoader);
        final Class<?> apsConvert = XposedHelpers.findClassIfExists("com.oplus.ocs.camera.consumer.ApsDataConvert", classLoader);
        final Class<?> algoSwitch = XposedHelpers.findClassIfExists("com.oplus.ocs.camera.consumer.apsAdapter.config.AlgoSwitchConfig", classLoader);
        if (apsProc == null || reqTag == null || paramKeys == null || apsConvert == null || algoSwitch == null) return;
        final Object keyCaptureAlgoList = XposedHelpers.getStaticObjectField(paramKeys, "KEY_CAPTURE_ALGO_LIST");

        XposedHelpers.findAndHookMethod(apsProc, "createMetaItemInfo", reqTag, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (param.hasThrowable()) return;
                try {
                    Object tag = param.args[0];
                    if (tag == null || !isPaletteCaptureEnabled(tag)) return;
                    Object apsTag = XposedHelpers.getObjectField(tag, "mApsRequestTag");
                    int cameraId = XposedHelpers.getIntField(tag, "mRearFrontCameraId");
                    String mode = (String) XposedHelpers.callStaticMethod(
                            apsConvert, "getApsModeName", XposedHelpers.getObjectField(apsTag, "mModeName"), cameraId);
                    if (!Boolean.TRUE.equals(XposedHelpers.callStaticMethod(
                            algoSwitch, "getSupportCaptureAlgo", mode, cameraId, "aps_algo_color_palette"))) {
                        return;
                    }
                    Object meta = param.getResult();
                    String[] algos = (String[]) XposedHelpers.callMethod(meta, "get", keyCaptureAlgoList);
                    if (algos == null) return;
                    String[] updated = includePaletteAlgo(algos);
                    if (updated != algos) {
                        XposedHelpers.callMethod(meta, "setParameter", keyCaptureAlgoList, updated);
                    }
                } catch (Throwable ignored) {
                }
            }
        });
    }

    private static boolean isPaletteCaptureEnabled(Object tag) {
        try {
            return XposedHelpers.getBooleanField(tag, "mbPaletteEnable");
        } catch (Throwable ignored) {
        }
        try {
            Object apsTag = XposedHelpers.getObjectField(tag, "mApsRequestTag");
            if (apsTag != null) {
                return XposedHelpers.getBooleanField(apsTag, "mbPaletteEnable");
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static String[] includePaletteAlgo(String[] algos) {
        int insertAt = algos.length;
        for (int i = 0; i < algos.length; i++) {
            if ("aps_algo_color_palette".equals(algos[i])) return algos;
            if (insertAt == algos.length
                    && ("aps_algo_face_info".equals(algos[i]) || "aps_algo_post_proc".equals(algos[i]))) {
                insertAt = i;
            }
        }
        String[] out = new String[algos.length + 1];
        System.arraycopy(algos, 0, out, 0, insertAt);
        out[insertAt] = "aps_algo_color_palette";
        System.arraycopy(algos, insertAt, out, insertAt + 1, algos.length - insertAt);
        return out;
    }

    private static boolean isKnownCameraPaletteName(String name) {
        return name != null && (CAMERA_SEEKBAR_PALETTE.containsKey(name) || "default".equals(name));
    }

    private static void hookCameraPaletteSeekbar(ClassLoader classLoader) {
        Class<?> cls = XposedHelpers.findClassIfExists(
                "com.oplus.ocs.camera.ipuapi.process.filter.palette.PaletteSeekbarColors", classLoader);
        final Class<?> recipe = XposedHelpers.findClassIfExists(
                "com.oplus.ocs.camera.ipuapi.process.filter.palette.PaletteSeekbarColorRecipe", classLoader);
        if (cls == null || recipe == null) return;
        XposedHelpers.findAndHookMethod(cls, "get", String.class, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (param.hasThrowable() || param.getResult() != null) return;
                String name = param.args[0] instanceof String ? (String) param.args[0] : null;
                if (!isKnownCameraPaletteName(name)) return;
                int[] colors = CAMERA_SEEKBAR_PALETTE.get(name);
                if (colors == null) colors = CAMERA_SEEKBAR_PALETTE.get("default");
                if (colors != null) {
                    param.setResult(XposedHelpers.newInstance(recipe, new Object[]{colors.clone()}));
                }
            }
        });
        XposedHelpers.findAndHookMethod(cls, "hasSeekbarColors", String.class, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (param.hasThrowable() || !Boolean.FALSE.equals(param.getResult())) return;
                String name = param.args[0] instanceof String ? (String) param.args[0] : null;
                if (isKnownCameraPaletteName(name)) param.setResult(Boolean.TRUE);
            }
        });
    }

    private static void hookCameraPaletteColors(ClassLoader classLoader) {
        Class<?> cls = XposedHelpers.findClassIfExists(
                "com.oplus.ocs.camera.ipuapi.process.filter.palette.PaletteColors", classLoader);
        final Class<?> recipe = XposedHelpers.findClassIfExists(
                "com.oplus.ocs.camera.ipuapi.process.filter.palette.PaletteColorRecipe", classLoader);
        if (cls == null || recipe == null) return;
        XposedHelpers.findAndHookMethod(cls, "get", String.class, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (param.hasThrowable() || param.getResult() != null) return;
                String name = param.args[0] instanceof String ? (String) param.args[0] : null;
                if (!isKnownCameraPaletteName(name)) return;
                param.setResult(XposedHelpers.newInstance(recipe,
                        new int[]{16777215, 16777215}, new int[]{1051431803, -1280601221}));
            }
        });
        XposedHelpers.findAndHookMethod(cls, "hasPalette", String.class, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (param.hasThrowable() || !Boolean.FALSE.equals(param.getResult())) return;
                String name = param.args[0] instanceof String ? (String) param.args[0] : null;
                if (isKnownCameraPaletteName(name)) param.setResult(Boolean.TRUE);
            }
        });
    }

    private static Map<String, int[]> buildCameraSeekbarPalette() {
        Map<String, int[]> map = new HashMap<>();
        putPalette(map, new String[]{"#312F2D", "#A2988F"}, "default");
        putPalette(map, new String[]{"#848484", "#6591A0", "#8FB5C6"}, "qing_tou.bin");
        putPalette(map, new String[]{"#746A64", "#967C7C", "#DC7B30"}, "hu_po.bin");
        putPalette(map, new String[]{"#848484", "#967C7C", "#E69D55"}, "ccd_base_warm.bin");
        putPalette(map, new String[]{"#848484", "#A1EBDD", "#95D6F3"}, "ccd_base_cold.bin");
        putPalette(map, new String[]{"#848484", "#7A8C8D", "#93A4C0", "#D0B6B4"},
                "positive_normal.bin", "positive_master.bin",
                "positive_sdr_gen_a_1.bin,positive_sdr_gen_d_1.bin",
                "positive_hdr_normal_a_1.bin,positive_hdr_normal_d_1.bin",
                "positive_hdr_master_a_1.bin,positive_hdr_master_d_1.bin");
        return map;
    }

    private static void putPalette(Map<String, int[]> map, String[] hexes, String... keys) {
        int[] parsed = new int[hexes.length];
        for (int i = 0; i < hexes.length; i++) parsed[i] = Color.parseColor(hexes[i]);
        for (String k : keys) map.put(k, parsed);
    }

    private static void loadNativeLib(String libName, String modulePath) {
        try {
            System.loadLibrary(libName);
            return;
        } catch (Throwable ignored) {
        }
        if (modulePath != null && !modulePath.isEmpty()) {
            try {
                System.load(modulePath + "!/lib/arm64-v8a/lib" + libName + ".so");
                return;
            } catch (Throwable t) {
                XposedBridge.log(TAG + "failed to load lib" + libName + ".so: " + t);
            }
        }
    }

    private interface Step {
        void run() throws Throwable;
    }

    private static void guard(String name, Step step) {
        try {
            step.run();
        } catch (Throwable t) {
            XposedBridge.log(TAG + name + " failed: " + t);
        }
    }
}
