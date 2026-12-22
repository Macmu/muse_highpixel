package local.jiege.aicomposition;

import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.DexFile;
import com.android.tools.smali.dexlib2.iface.MethodImplementation;
import com.android.tools.smali.dexlib2.iface.MultiDexContainer;
import com.android.tools.smali.dexlib2.iface.instruction.Instruction;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.MethodReference;
import android.os.SystemClock;
import de.robv.android.xposed.XposedBridge;
import java.io.File;
import java.lang.reflect.Method;
import java.util.List;

/**
 * Locates AiCompositionHelper.feed inside com.oplus.camera APK by bytecode reference
 * (void method invoking OplusAICompositionHelper.runCompositionStreaming), matching
 * OmniCam Opus's assets/symbols.json fingerprint without needing the full Symbols framework.
 */
final class FeedFinder {
    private static final String TARGET_OWNER = "Lcom/oplus/ocs/camera/OplusAICompositionHelper;";
    private static final String TARGET_NAME = "runCompositionStreaming";
    private static final String TARGET_DESC =
        "(Landroid/hardware/HardwareBuffer;Lcom/oplus/ocs/camera/OplusAICompositionHelper$CompositionStreamCallback;)Z";

    private FeedFinder() {}

    /**
     * @param budgetMs how long the scan may run before giving up; the caller falls back to the streaming
     *                 buffer, so a camera APK with a huge dex set cannot stall the process or the battery.
     */
    static Method findFeedMethod(ClassLoader loader, String apkPath, long budgetMs) {
        if (apkPath == null) return null;
        File apk = new File(apkPath);
        if (!apk.isFile()) return null;
        long deadline = SystemClock.elapsedRealtime() + budgetMs;
        int classes = 0;
        try {
            MultiDexContainer<? extends DexFile> container =
                DexFileFactory.loadDexContainer(apk, Opcodes.getDefault());
            for (String entryName : container.getDexEntryNames()) {
                DexFile dex = container.getEntry(entryName).getDexFile();
                for (ClassDef cls : dex.getClasses()) {
                    if ((++classes & 0xFF) == 0 && SystemClock.elapsedRealtime() > deadline) {
                        XposedBridge.log("[AiComposition] feed scan budget spent after " + classes + " classes; "
                            + "falling back to streaming buffer");
                        return null;
                    }
                    for (com.android.tools.smali.dexlib2.iface.Method m : cls.getMethods()) {
                        if (!"V".equals(m.getReturnType())) continue;
                        MethodImplementation impl = m.getImplementation();
                        if (impl == null) continue;
                        for (Instruction insn : impl.getInstructions()) {
                            if (!(insn instanceof ReferenceInstruction)) continue;
                            Object ref = ((ReferenceInstruction) insn).getReference();
                            if (!(ref instanceof MethodReference)) continue;
                            MethodReference mr = (MethodReference) ref;
                            if (TARGET_OWNER.equals(mr.getDefiningClass())
                                    && TARGET_NAME.equals(mr.getName())
                                    && TARGET_DESC.equals(signature(mr))) {
                                Method reflected = resolve(loader, cls.getType(), m);
                                if (reflected != null) {
                                    XposedBridge.log("[AiComposition] found feed method: "
                                        + reflected.getDeclaringClass().getName() + "#" + reflected.getName()
                                        + " (" + reflected.getParameterCount() + " args)");
                                    return reflected;
                                }
                            }
                        }
                    }
                }
            }
        } catch (Throwable error) {
            XposedBridge.log("[AiComposition] FeedFinder error: " + error);
        }
        return null;
    }

    private static String signature(MethodReference mr) {
        StringBuilder sb = new StringBuilder("(");
        for (CharSequence p : mr.getParameterTypes()) sb.append(p);
        sb.append(')').append(mr.getReturnType());
        return sb.toString();
    }

    private static Method resolve(ClassLoader loader, String desc, com.android.tools.smali.dexlib2.iface.Method m) {
        try {
            String className = desc.substring(1, desc.length() - 1).replace('/', '.');
            Class<?> cls = loader.loadClass(className);
            List<? extends CharSequence> params = m.getParameterTypes();
            Class<?>[] argTypes = new Class<?>[params.size()];
            for (int i = 0; i < params.size(); i++) {
                argTypes[i] = loadType(loader, params.get(i).toString());
            }
            Method method = cls.getDeclaredMethod(m.getName(), argTypes);
            method.setAccessible(true);
            return method;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Class<?> loadType(ClassLoader loader, String typeDesc) throws ClassNotFoundException {
        switch (typeDesc) {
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
                if (typeDesc.startsWith("[")) {
                    return Class.forName(typeDesc.replace('/', '.'), false, loader);
                }
                String name = typeDesc.substring(1, typeDesc.length() - 1).replace('/', '.');
                return loader.loadClass(name);
        }
    }
}
