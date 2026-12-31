package local.jiege.aicomposition;

import android.os.SystemClock;
import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.DexFile;
import com.android.tools.smali.dexlib2.iface.Field;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.MethodImplementation;
import com.android.tools.smali.dexlib2.iface.MultiDexContainer;
import com.android.tools.smali.dexlib2.iface.instruction.Instruction;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.FieldReference;
import com.android.tools.smali.dexlib2.iface.reference.MethodReference;
import com.android.tools.smali.dexlib2.iface.reference.StringReference;
import de.robv.android.xposed.XposedBridge;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Lightweight cached bytecode symbol locator powered by smali-dexlib2 (already bundled for
 * AiComposition). Scans APK dex entries at most once per app build and caches resolved class/member
 * descriptors under dataDir/cache/.
 */
public final class DexSymbolFinder {
    private static final String TAG = "[MuseSymbols] ";
    private static final int CACHE_VERSION = 1;

    private DexSymbolFinder() {}

    public static final class GallerySymbols {
        public java.lang.reflect.Method configGetBoolean;
        public java.lang.reflect.Field colorPaletteModeLazy;
    }

    public static final class CameraSymbols {
        public java.lang.reflect.Field pldPathDir;
        public java.lang.reflect.Method apkResourcesUri;
        public java.lang.reflect.Method bitmapCropCenterByScale;
    }

    public static GallerySymbols resolveGallery(ClassLoader loader, String apkPath, String dataDir) {
        GallerySymbols out = new GallerySymbols();
        if (apkPath == null) return out;
        long start = SystemClock.elapsedRealtime();
        JSONObject cache = loadCache(dataDir, "gallery", apkPath);
        boolean fromCache = cache != null;
        if (cache == null) {
            cache = scanGallery(apkPath);
            saveCache(dataDir, "gallery", apkPath, cache);
        }
        try {
            out.configGetBoolean = decodeMethod(loader, cache.optJSONArray("Config.getBoolean"));
        } catch (Throwable t) {
            XposedBridge.log(TAG + "gallery Config.getBoolean decode failed: " + t);
        }
        try {
            out.colorPaletteModeLazy = decodeField(loader, cache.optJSONArray("ColorPaletteMode.lazy"));
        } catch (Throwable t) {
            XposedBridge.log(TAG + "gallery ColorPaletteMode.lazy decode failed: " + t);
        }
        XposedBridge.log(TAG + "gallery symbols (" + (fromCache ? "cache" : "scan") + ", "
                + (SystemClock.elapsedRealtime() - start) + "ms): config="
                + (out.configGetBoolean != null) + " paletteLazy=" + (out.colorPaletteModeLazy != null));
        return out;
    }

    public static CameraSymbols resolveCamera(ClassLoader loader, String apkPath, String dataDir) {
        CameraSymbols out = new CameraSymbols();
        if (apkPath == null) return out;
        long start = SystemClock.elapsedRealtime();
        JSONObject cache = loadCache(dataDir, "camera", apkPath);
        boolean fromCache = cache != null;
        if (cache == null) {
            cache = scanCamera(apkPath);
            saveCache(dataDir, "camera", apkPath, cache);
        }
        try {
            out.pldPathDir = decodeField(loader, cache.optJSONArray("PldPath.dir"));
        } catch (Throwable t) {
            XposedBridge.log(TAG + "camera PldPath.dir decode failed: " + t);
        }
        try {
            out.apkResourcesUri = decodeMethod(loader, cache.optJSONArray("ApkResources.uri"));
        } catch (Throwable t) {
            XposedBridge.log(TAG + "camera ApkResources.uri decode failed: " + t);
        }
        try {
            out.bitmapCropCenterByScale = decodeMethod(loader, cache.optJSONArray("BitmapUtil.cropCenterByScale"));
        } catch (Throwable t) {
            XposedBridge.log(TAG + "camera BitmapUtil.cropCenterByScale decode failed: " + t);
        }
        XposedBridge.log(TAG + "camera symbols (" + (fromCache ? "cache" : "scan") + ", "
                + (SystemClock.elapsedRealtime() - start) + "ms): pld="
                + (out.pldPathDir != null) + " apkRes=" + (out.apkResourcesUri != null)
                + " crop=" + (out.bitmapCropCenterByScale != null));
        return out;
    }

    private static JSONObject scanGallery(String apkPath) {
        JSONObject result = new JSONObject();
        File apk = new File(apkPath);
        if (!apk.isFile()) return result;
        Set<String> calledByRecoverGate = new HashSet<>();
        // Map of "Lcom/cls;->name()Z" -> static kotlin.Lazy field [cls, name]
        Map<String, String[]> lazyReaders = new HashMap<>();
        try {
            MultiDexContainer<? extends DexFile> container =
                    DexFileFactory.loadDexContainer(apk, Opcodes.getDefault());
            for (String entryName : container.getDexEntryNames()) {
                DexFile dex = container.getEntry(entryName).getDexFile();
                for (ClassDef cls : dex.getClasses()) {
                    for (Method m : cls.getMethods()) {
                        MethodImplementation impl = m.getImplementation();
                        if (impl == null) continue;

                        boolean isStatic = Modifier.isStatic(m.getAccessFlags());
                        String ret = m.getReturnType();
                        List<? extends CharSequence> params = m.getParameterTypes();

                        boolean isConfigCandidate = "Z".equals(ret) && params.size() == 3
                                && "Ljava/lang/String;".equals(params.get(0).toString())
                                && "Z".equals(params.get(1).toString())
                                && "Z".equals(params.get(2).toString());

                        boolean isRecoverGateCandidate = isStatic && "Z".equals(ret);
                        boolean isPaletteModeCandidate = isStatic && "Z".equals(ret) && params.isEmpty();

                        boolean hitConfigStr = false;
                        boolean hitRecoverStr = false;
                        Set<String> invokedZeroArgBool = isRecoverGateCandidate ? new HashSet<>() : null;
                        String[] readLazyField = null;

                        for (Instruction insn : impl.getInstructions()) {
                            if (!(insn instanceof ReferenceInstruction)) continue;
                            Object ref = ((ReferenceInstruction) insn).getReference();
                            if (ref instanceof StringReference) {
                                String s = ((StringReference) ref).getString();
                                if (isConfigCandidate && "getBoolean configAbility is null, configId:".equals(s)) {
                                    hitConfigStr = true;
                                }
                                if (isRecoverGateCandidate && "FilterInfoRecoverGate".equals(s)) {
                                    hitRecoverStr = true;
                                }
                            } else if (isRecoverGateCandidate && ref instanceof MethodReference) {
                                MethodReference mr = (MethodReference) ref;
                                if ("Z".equals(mr.getReturnType()) && mr.getParameterTypes().isEmpty()) {
                                    invokedZeroArgBool.add(mr.getDefiningClass() + "->" + mr.getName() + "()Z");
                                }
                            } else if (isPaletteModeCandidate && ref instanceof FieldReference) {
                                FieldReference fr = (FieldReference) ref;
                                if ("Lkotlin/Lazy;".equals(fr.getType())) {
                                    readLazyField = new String[]{descToClass(fr.getDefiningClass()), fr.getName()};
                                }
                            }
                        }

                        if (hitConfigStr && !result.has("Config.getBoolean")) {
                            result.put("Config.getBoolean", encodeMethod(cls.getType(), m));
                        }
                        if (hitRecoverStr && invokedZeroArgBool != null) {
                            calledByRecoverGate.addAll(invokedZeroArgBool);
                        }
                        if (isPaletteModeCandidate && readLazyField != null) {
                            lazyReaders.put(cls.getType() + "->" + m.getName() + "()Z", readLazyField);
                        }
                    }
                }
            }
            for (String target : calledByRecoverGate) {
                String[] fieldInfo = lazyReaders.get(target);
                if (fieldInfo != null) {
                    JSONArray arr = new JSONArray();
                    arr.put(fieldInfo[0]);
                    arr.put(fieldInfo[1]);
                    result.put("ColorPaletteMode.lazy", arr);
                    break;
                }
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + "scanGallery error: " + t);
        }
        return result;
    }

    private static JSONObject scanCamera(String apkPath) {
        JSONObject result = new JSONObject();
        File apk = new File(apkPath);
        if (!apk.isFile()) return result;
        try {
            MultiDexContainer<? extends DexFile> container =
                    DexFileFactory.loadDexContainer(apk, Opcodes.getDefault());
            for (String entryName : container.getDexEntryNames()) {
                if (result.has("PldPath.dir") && result.has("ApkResources.uri")
                        && result.has("BitmapUtil.cropCenterByScale")) {
                    break;
                }
                DexFile dex = container.getEntry(entryName).getDexFile();
                for (ClassDef cls : dex.getClasses()) {
                    boolean hasPldStr = false;
                    boolean hasApkResUtil = false;
                    boolean hasApkResNull = false;

                    for (Method m : cls.getMethods()) {
                        MethodImplementation impl = m.getImplementation();
                        if (impl == null) continue;
                        boolean isStatic = Modifier.isStatic(m.getAccessFlags());
                        String ret = m.getReturnType();
                        List<? extends CharSequence> params = m.getParameterTypes();
                        boolean isCropCandidate = isStatic
                                && "Landroid/graphics/Bitmap;".equals(ret)
                                && params.size() == 3
                                && "Landroid/graphics/Bitmap;".equals(params.get(0).toString())
                                && "F".equals(params.get(1).toString())
                                && "F".equals(params.get(2).toString());

                        for (Instruction insn : impl.getInstructions()) {
                            if (!(insn instanceof ReferenceInstruction)) continue;
                            Object ref = ((ReferenceInstruction) insn).getReference();
                            if (!(ref instanceof StringReference)) continue;
                            String s = ((StringReference) ref).getString();
                            if ("pld_watermark".equals(s) || (s.contains("pld_watermark") && !s.contains(" "))) {
                                hasPldStr = true;
                            }
                            if ("ApkResourcesUtil".equals(s)) hasApkResUtil = true;
                            if ("null://apk_resources_not_found".equals(s)) hasApkResNull = true;
                            if (isCropCandidate && !result.has("BitmapUtil.cropCenterByScale")
                                    && s.startsWith("cropCenterBitmapByScale, error, sw:")) {
                                result.put("BitmapUtil.cropCenterByScale", encodeMethod(cls.getType(), m));
                            }
                        }
                    }

                    if (hasPldStr && !result.has("PldPath.dir")) {
                        Field match = null;
                        int stringStaticCount = 0;
                        for (Field f : cls.getStaticFields()) {
                            if ("Ljava/lang/String;".equals(f.getType())) {
                                match = f;
                                stringStaticCount++;
                            }
                        }
                        if (match != null && stringStaticCount == 1) {
                            JSONArray arr = new JSONArray();
                            arr.put(descToClass(cls.getType()));
                            arr.put(match.getName());
                            result.put("PldPath.dir", arr);
                        }
                    }

                    if (hasApkResUtil && hasApkResNull && !result.has("ApkResources.uri")) {
                        for (Method m : cls.getMethods()) {
                            List<? extends CharSequence> params = m.getParameterTypes();
                            if ("Landroid/net/Uri;".equals(m.getReturnType())
                                    && params.size() == 2
                                    && "Ljava/lang/String;".equals(params.get(0).toString())
                                    && "Ljava/lang/String;".equals(params.get(1).toString())) {
                                result.put("ApkResources.uri", encodeMethod(cls.getType(), m));
                                break;
                            }
                        }
                    }
                }
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + "scanCamera error: " + t);
        }
        return result;
    }

    private static JSONArray encodeMethod(String ownerDesc, Method m) {
        JSONArray arr = new JSONArray();
        arr.put(descToClass(ownerDesc));
        arr.put(m.getName());
        for (CharSequence p : m.getParameterTypes()) {
            arr.put(p.toString());
        }
        return arr;
    }

    private static java.lang.reflect.Method decodeMethod(ClassLoader loader, JSONArray arr) throws Exception {
        if (arr == null || arr.length() < 2) return null;
        Class<?> cls = loader.loadClass(arr.getString(0));
        String name = arr.getString(1);
        Class<?>[] params = new Class<?>[arr.length() - 2];
        for (int i = 2; i < arr.length(); i++) {
            params[i - 2] = loadType(loader, arr.getString(i));
        }
        java.lang.reflect.Method m = cls.getDeclaredMethod(name, params);
        m.setAccessible(true);
        return m;
    }

    private static java.lang.reflect.Field decodeField(ClassLoader loader, JSONArray arr) throws Exception {
        if (arr == null || arr.length() < 2) return null;
        Class<?> cls = loader.loadClass(arr.getString(0));
        java.lang.reflect.Field f = cls.getDeclaredField(arr.getString(1));
        f.setAccessible(true);
        return f;
    }

    private static String descToClass(String desc) {
        return desc.substring(1, desc.length() - 1).replace('/', '.');
    }

    private static Class<?> loadType(ClassLoader loader, String desc) throws ClassNotFoundException {
        switch (desc) {
            case "Z": return boolean.class;
            case "B": return byte.class;
            case "C": return char.class;
            case "S": return short.class;
            case "I": return int.class;
            case "J": return long.class;
            case "F": return float.class;
            case "D": return double.class;
            case "V": return void.class;
            default:
                if (desc.startsWith("[")) return Class.forName(desc.replace('/', '.'), false, loader);
                return loader.loadClass(descToClass(desc));
        }
    }

    private static String cacheStamp(String apkPath) {
        File f = new File(apkPath);
        return CACHE_VERSION + "|" + f.getAbsolutePath() + "|" + f.length() + "|" + f.lastModified();
    }

    private static File cacheFile(String dataDir, String section) {
        if (dataDir == null || dataDir.isEmpty()) return null;
        return new File(new File(dataDir, "cache"), "muse_hp_symbols_" + section + "_v" + CACHE_VERSION + ".json");
    }

    private static JSONObject loadCache(String dataDir, String section, String apkPath) {
        File file = cacheFile(dataDir, section);
        if (file == null || !file.isFile()) return null;
        try (FileInputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            JSONObject obj = new JSONObject(new String(bos.toByteArray(), StandardCharsets.UTF_8));
            if (cacheStamp(apkPath).equals(obj.optString("_stamp"))) {
                return obj;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static void saveCache(String dataDir, String section, String apkPath, JSONObject obj) {
        File file = cacheFile(dataDir, section);
        if (file == null) return;
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            obj.put("_stamp", cacheStamp(apkPath));
            try (FileOutputStream out = new FileOutputStream(file)) {
                out.write(obj.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable ignored) {
        }
    }
}
