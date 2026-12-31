package local.jiege.aicomposition;

import android.os.SystemClock;
import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.Opcode;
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
import java.util.ArrayList;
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
    private static final int CACHE_VERSION = 4;

    private static volatile CameraSymbols cachedCamera;

    private DexSymbolFinder() {}

    public static final class GallerySymbols {
        public java.lang.reflect.Method configGetBoolean;
        public java.lang.reflect.Field colorPaletteModeLazy;
    }

    public static final class CameraSymbols {
        // POP
        public java.lang.reflect.Field pldPathDir;
        public java.lang.reflect.Method apkResourcesUri;
        public java.lang.reflect.Method bitmapCropCenterByScale;

        // Mode switch
        public java.lang.reflect.Method modeSwitch;

        // XPan Clean & Live
        public Class<?> xpanMaskDrawer;
        public java.lang.reflect.Method xpanMaskReleaseTexture;
        public Class<?> xpanMode;
        public java.lang.reflect.Method modeHeicCodecFormat;
        public java.lang.reflect.Method xpanRequestCaptureOrigin;
        public java.lang.reflect.Method storageUpdateQuick;
        public java.lang.reflect.Method storageUpdateImage;

        // Video 4K/60fps Filter
        public Class<?> featureKeys;
        public Class<?> featureKey;
        public java.lang.reflect.Method featurePresenterFeature;
        public java.lang.reflect.Method featurePresenterResetState;
        public java.lang.reflect.Field featurePresenterModeName;
        public java.lang.reflect.Method filterPresenterRebuildVideo;
        public java.lang.reflect.Method filterPresenterSelect;
        public java.lang.reflect.Method filterPresenterCurrentIndex;
        public java.lang.reflect.Method filterPresenterPreviewRequest;
        public java.lang.reflect.Method filterPresenterApply;
        public java.lang.reflect.Method filterPresenterSoftLightIndex;
        public java.lang.reflect.Method filterPresenterStyleIndex;
        public java.lang.reflect.Method filterPresenterGroupIndex;
        public java.lang.reflect.Method filterPresenterTypes;
        public java.lang.reflect.Field filterPresenterVideoIndex;

        // HighPixel Effects
        public Class<?> highPixelMode;
        public java.lang.reflect.Method lut3dPaletteMode;
        public final List<java.lang.reflect.Method> filterModesIsFilterMode = new ArrayList<>();
        public Class<?> palettePreview;
        public java.lang.reflect.Field palettePreviewFlag;
        public java.lang.reflect.Field palettePreviewRequest;
        public java.lang.reflect.Method modeNeedBasicToneLut;
        public Class<?> beautyModel;
        public java.lang.reflect.Method modeEffectEntry;
        public java.lang.reflect.Method videoFilterMenuSupport;
        public final List<java.lang.reflect.Method> softLightTypesForMode = new ArrayList<>();
        public java.lang.reflect.Method filterPresenterCaptureRequest;
        public java.lang.reflect.Field stageBuilder;
        public java.lang.reflect.Method stageRequestPut;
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
        out.configGetBoolean = safeMethod(loader, cache, "Config.getBoolean");
        out.colorPaletteModeLazy = safeField(loader, cache, "ColorPaletteMode.lazy");
        XposedBridge.log(TAG + "gallery symbols (" + (fromCache ? "cache" : "scan") + ", "
                + (SystemClock.elapsedRealtime() - start) + "ms): config="
                + (out.configGetBoolean != null) + " paletteLazy=" + (out.colorPaletteModeLazy != null));
        return out;
    }

    public static CameraSymbols resolveCamera(ClassLoader loader, String apkPath, String dataDir) {
        CameraSymbols existing = cachedCamera;
        if (existing != null) return existing;
        CameraSymbols out = new CameraSymbols();
        if (apkPath == null) return out;
        long start = SystemClock.elapsedRealtime();
        JSONObject cache = loadCache(dataDir, "camera", apkPath);
        boolean fromCache = cache != null;
        if (cache == null) {
            cache = scanCamera(apkPath);
            saveCache(dataDir, "camera", apkPath, cache);
        }

        // POP
        out.pldPathDir = safeField(loader, cache, "PldPath.dir");
        out.apkResourcesUri = safeMethod(loader, cache, "ApkResources.uri");
        out.bitmapCropCenterByScale = safeMethod(loader, cache, "BitmapUtil.cropCenterByScale");

        // Mode switch
        out.modeSwitch = safeMethod(loader, cache, "ModeSwitch.switch");

        // XPan
        out.xpanMaskDrawer = safeClass(loader, cache, "XpanMaskDrawer");
        out.xpanMaskReleaseTexture = safeMethod(loader, cache, "XpanMaskDrawer.releaseTexture");
        out.xpanMode = safeClass(loader, cache, "XpanMode");
        out.modeHeicCodecFormat = safeMethod(loader, cache, "Mode.heicCodecFormat");
        out.xpanRequestCaptureOrigin = safeMethod(loader, cache, "XpanPresenter.requestCaptureOrigin");
        out.storageUpdateQuick = safeMethod(loader, cache, "Storage.updateQuick");
        out.storageUpdateImage = safeMethod(loader, cache, "Storage.updateImage");

        // Video 4K/60fps
        out.featureKeys = safeClass(loader, cache, "FeatureKeys");
        out.featureKey = safeClass(loader, cache, "FeatureKey");
        out.featurePresenterFeature = safeMethod(loader, cache, "FeaturePresenter.feature");
        out.featurePresenterResetState = safeMethod(loader, cache, "FeaturePresenter.resetState");
        out.featurePresenterModeName = safeField(loader, cache, "FeaturePresenter.modeName");
        out.filterPresenterRebuildVideo = safeMethod(loader, cache, "FilterPresenter.rebuildVideo");
        out.filterPresenterSelect = safeMethod(loader, cache, "FilterPresenter.select");
        out.filterPresenterCurrentIndex = safeMethod(loader, cache, "FilterPresenter.currentIndex");
        out.filterPresenterPreviewRequest = safeMethod(loader, cache, "FilterPresenter.previewRequest");
        out.filterPresenterApply = safeMethod(loader, cache, "FilterPresenter.apply");
        out.filterPresenterSoftLightIndex = safeMethod(loader, cache, "FilterPresenter.softLightIndex");
        out.filterPresenterStyleIndex = safeMethod(loader, cache, "FilterPresenter.styleIndex");
        out.filterPresenterGroupIndex = safeMethod(loader, cache, "FilterPresenter.groupIndex");
        out.filterPresenterTypes = safeMethod(loader, cache, "FilterPresenter.types");
        out.filterPresenterVideoIndex = safeField(loader, cache, "FilterPresenter.videoIndex");

        // HighPixel
        out.highPixelMode = safeClass(loader, cache, "HighPixelMode");
        out.lut3dPaletteMode = safeMethod(loader, cache, "Lut3dData.paletteMode");
        decodeMethodList(loader, cache.optJSONArray("FilterModes.isFilterMode"), out.filterModesIsFilterMode);
        out.palettePreview = safeClass(loader, cache, "PalettePreview");
        out.palettePreviewFlag = safeField(loader, cache, "PalettePreview.flag");
        out.palettePreviewRequest = safeField(loader, cache, "PalettePreview.request");
        out.modeNeedBasicToneLut = safeMethod(loader, cache, "Mode.needBasicToneLut");
        out.beautyModel = safeClass(loader, cache, "BeautyModel");
        out.modeEffectEntry = safeMethod(loader, cache, "Mode.effectEntry");
        out.videoFilterMenuSupport = safeMethod(loader, cache, "VideoMode.getSupportFunction");
        decodeMethodList(loader, cache.optJSONArray("SoftLight.typesForMode"), out.softLightTypesForMode);
        out.filterPresenterCaptureRequest = safeMethod(loader, cache, "FilterPresenter.captureRequest");
        out.stageBuilder = safeField(loader, cache, "Stage.builder");
        out.stageRequestPut = safeMethod(loader, cache, "StageRequest.put");

        cachedCamera = out;
        XposedBridge.log(TAG + "camera symbols (" + (fromCache ? "cache" : "scan") + ", "
                + (SystemClock.elapsedRealtime() - start) + "ms): "
                + "pld=" + (out.pldPathDir != null)
                + " apkRes=" + (out.apkResourcesUri != null)
                + " crop=" + (out.bitmapCropCenterByScale != null)
                + " modeSw=" + (out.modeSwitch != null)
                + " xpanClean=" + (out.xpanMaskDrawer != null && out.xpanMaskReleaseTexture != null)
                + " xpanLive=" + (out.xpanMode != null && out.modeHeicCodecFormat != null
                    && out.xpanRequestCaptureOrigin != null && out.storageUpdateQuick != null
                    && out.storageUpdateImage != null)
                + " vid4k=" + (out.featureKeys != null && out.filterPresenterRebuildVideo != null
                    && out.filterPresenterSelect != null && out.filterPresenterCurrentIndex != null
                    && out.filterPresenterTypes != null && out.filterPresenterVideoIndex != null)
                + " hpFx=" + (out.highPixelMode != null && out.lut3dPaletteMode != null
                    && !out.filterModesIsFilterMode.isEmpty() && out.palettePreviewFlag != null
                    && out.beautyModel != null && out.modeEffectEntry != null));
        return out;
    }

    private static JSONObject scanGallery(String apkPath) {
        JSONObject result = new JSONObject();
        File apk = new File(apkPath);
        if (!apk.isFile()) return result;
        Set<String> calledByRecoverGate = new HashSet<>();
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
                    result.put("ColorPaletteMode.lazy", encodeField(fieldInfo[0], fieldInfo[1]));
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

        ClassDef featurePresenterCls = null;
        ClassDef filterPresenterCls = null;
        ClassDef filterBeansCls = null;
        ClassDef palettePreviewCls = null;
        ClassDef baseModeCls = null;
        Set<String> uiMoreModeCallsOnBaseMode = new HashSet<>();
        JSONArray filterModesHits = new JSONArray();
        JSONArray softLightHits = new JSONArray();

        final String STAGE_DESC = "Lcom/oplus/camera/protocal/event/message/deviceProtocol/deviceControlRequest/EventMessageCaptureRequestStage;";
        final String PREVIEW_KEY_DESC = "Lcom/oplus/ocs/camera/CameraParameter$PreviewKey;";
        final String CAMERA_PIC_DESC = "Lcom/oplus/camera/picturestore/CameraPicture;";
        final String BASE_MODE_DESC = "Lcom/oplus/camera/module/BaseMode;";

        try {
            MultiDexContainer<? extends DexFile> container =
                    DexFileFactory.loadDexContainer(apk, Opcodes.getDefault());
            for (String entryName : container.getDexEntryNames()) {
                DexFile dex = container.getEntry(entryName).getDexFile();
                for (ClassDef cls : dex.getClasses()) {
                    String clsDesc = cls.getType();
                    if (BASE_MODE_DESC.equals(clsDesc)) {
                        baseModeCls = cls;
                    }

                    // Check abstract StageRequest interface/class first (no method bodies)
                    if (!result.has("StageRequest.put")) {
                        boolean hasPutBundle = false;
                        Method putObjMethod = null;
                        for (Method m : cls.getMethods()) {
                            if (!Modifier.isAbstract(m.getAccessFlags())) continue;
                            if (!"V".equals(m.getReturnType())) continue;
                            List<? extends CharSequence> ps = m.getParameterTypes();
                            if (ps.size() != 2 || !PREVIEW_KEY_DESC.equals(ps.get(0).toString())) continue;
                            String p1 = ps.get(1).toString();
                            if ("Landroid/os/Bundle;".equals(p1)) hasPutBundle = true;
                            else if ("Ljava/lang/Object;".equals(p1)) putObjMethod = m;
                        }
                        if (hasPutBundle && putObjMethod != null) {
                            result.put("StageRequest.put", encodeMethod(clsDesc, putObjMethod));
                        }
                    }

                    boolean hasPldStr = false;
                    boolean hasApkResUtil = false;
                    boolean hasApkResNull = false;
                    boolean hasXpanMaskCreate = false;
                    boolean hasXpanPresCapOrigin = false;
                    boolean hasXpanPresCropReg = false;
                    boolean hasFpBase = false;
                    boolean hasFpCache = false;
                    boolean hasFkSize = false;
                    boolean hasFkFps = false;
                    boolean hasFkAi = false;
                    boolean hasFltReset = false;
                    boolean hasFltGrad = false;
                    boolean hasFilterBeansStr = false;
                    boolean hasHpLiveSize = false;
                    boolean hasHpDarkSize = false;
                    boolean hasPalPrevCreate = false;
                    boolean hasBeautyKeys = false;
                    boolean hasBeautyKey = false;

                    for (Method m : cls.getMethods()) {
                        MethodImplementation impl = m.getImplementation();
                        if (impl == null) continue;
                        boolean isStatic = Modifier.isStatic(m.getAccessFlags());
                        String ret = m.getReturnType();
                        List<? extends CharSequence> params = m.getParameterTypes();
                        int pCount = params.size();

                        boolean isCropCand = isStatic && "Landroid/graphics/Bitmap;".equals(ret) && pCount == 3
                                && "Landroid/graphics/Bitmap;".equals(params.get(0).toString())
                                && "F".equals(params.get(1).toString())
                                && "F".equals(params.get(2).toString());
                        boolean isModeSwitchCand = "V".equals(ret) && pCount == 3
                                && "Ljava/lang/String;".equals(params.get(0).toString())
                                && "Ljava/lang/String;".equals(params.get(1).toString())
                                && "Ljava/lang/String;".equals(params.get(2).toString());
                        boolean isHeicCand = "Ljava/lang/String;".equals(ret) && pCount == 0;
                        boolean isUpdateQuickCand = isStatic && "V".equals(ret) && pCount == 1
                                && CAMERA_PIC_DESC.equals(params.get(0).toString());
                        boolean isUpdateImageCand = isStatic && CAMERA_PIC_DESC.equals(ret) && pCount == 2
                                && CAMERA_PIC_DESC.equals(params.get(0).toString())
                                && "Landroid/content/ContentValues;".equals(params.get(1).toString());
                        boolean isStaticStrBool = isStatic && "Z".equals(ret) && pCount == 1
                                && "Ljava/lang/String;".equals(params.get(0).toString());
                        boolean isNeedLutCand = "Z".equals(ret) && pCount == 0;
                        boolean isMoreModeCand = "V".equals(ret) && pCount == 2
                                && "Ljava/lang/String;".equals(params.get(0).toString())
                                && "Z".equals(params.get(1).toString());
                        boolean isSoftLightCand = isStatic && "Ljava/util/List;".equals(ret) && pCount == 2
                                && "I".equals(params.get(0).toString())
                                && "Ljava/lang/String;".equals(params.get(1).toString());

                        int heicMask = 0;
                        int xpanZoomMask = 0;
                        int updateImgMask = 0;
                        int filterModesMask = 0;
                        int softLightFieldMask = 0;
                        boolean hitMoreModeXpan = false;
                        boolean hitVideoFilterMenu = false;
                        Set<String> baseModeZeroBoolInvokes = isMoreModeCand ? new HashSet<>() : null;

                        for (Instruction insn : impl.getInstructions()) {
                            if (!(insn instanceof ReferenceInstruction)) continue;
                            Object ref = ((ReferenceInstruction) insn).getReference();
                            if (ref instanceof StringReference) {
                                String s = ((StringReference) ref).getString();
                                if ("pld_watermark".equals(s) || (s.contains("pld_watermark") && !s.contains(" "))) hasPldStr = true;
                                if ("ApkResourcesUtil".equals(s)) hasApkResUtil = true;
                                if ("null://apk_resources_not_found".equals(s)) hasApkResNull = true;
                                if ("XpanMaskViewDrawer.create".equals(s)) hasXpanMaskCreate = true;
                                if ("capture_origin".equals(s)) hasXpanPresCapOrigin = true;
                                if ("com.oplus.xpan.crop.region.main.portrait".equals(s)) hasXpanPresCropReg = true;
                                if ("BaseFeaturePresenter".equals(s)) hasFpBase = true;
                                if ("setStateEvent, not cache in hashMap".equals(s)) hasFpCache = true;
                                if ("getVideoSizeFromSp".equals(s)) hasFkSize = true;
                                if ("getVideoFpsFromSp".equals(s)) hasFkFps = true;
                                if ("isAiEnhancementVideoOpen".equals(s)) hasFkAi = true;
                                if ("resetFilterList()".equals(s)) hasFltReset = true;
                                if ("stopGetGradienter".equals(s)) hasFltGrad = true;
                                if ("getGrandTourFilterKey, Front camera. Ignore".equals(s)) hasFilterBeansStr = true;
                                if ("com.oplus.high.livephoto.picturesize".equals(s)) hasHpLiveSize = true;
                                if ("com.oplus.high.pixel.dark.env.outputsize".equals(s)) hasHpDarkSize = true;
                                if ("createEngine, return for SUPPORT_MERGE_NATIVE_HDR_TRANSFORM".equals(s)) hasPalPrevCreate = true;
                                if ("FaceBeautyKeys is not specific in mode: ".equals(s)) hasBeautyKeys = true;
                                if ("FaceBeautyKey is not specific in mode: ".equals(s)) hasBeautyKey = true;

                                if (isCropCand && !result.has("BitmapUtil.cropCenterByScale")
                                        && s.startsWith("cropCenterBitmapByScale, error, sw:")) {
                                    result.put("BitmapUtil.cropCenterByScale", encodeMethod(clsDesc, m));
                                }
                                if (isModeSwitchCand && !result.has("ModeSwitch.switch")
                                        && "swapRetroLivePhotoStateIfNeeded, curMode: ".equals(s)) {
                                    result.put("ModeSwitch.switch", encodeMethod(clsDesc, m));
                                }
                                if (pCount == 0) {
                                    if ("com.oplus.xpan.more.tele.zoom.support".equals(s)) xpanZoomMask |= 1;
                                    else if ("com.oplus.ultra.tele.zoom.value".equals(s)) xpanZoomMask |= 2;
                                }
                                if (isHeicCand) {
                                    if ("heic_10bits".equals(s)) heicMask |= 1;
                                    else if ("JPEG".equals(s)) heicMask |= 2;
                                    else if ("HEIF".equals(s)) heicMask |= 4;
                                    else if ("heic_8bits".equals(s)) heicMask |= 8;
                                }
                                if (isUpdateQuickCand && !result.has("Storage.updateQuick")
                                        && "updateQuickForGallery, condition not satisfied, so return".equals(s)) {
                                    result.put("Storage.updateQuick", encodeMethod(clsDesc, m));
                                }
                                if (isUpdateImageCand) {
                                    if ("s4AfterWritePictureData".equals(s)) updateImgMask |= 1;
                                    else if ("s5AfterSaveLivePhoto".equals(s)) updateImgMask |= 2;
                                }
                                if (isStaticStrBool) {
                                    if ("com.oplus.feature.color.palette.support".equals(s) && !result.has("Lut3dData.paletteMode")) {
                                        result.put("Lut3dData.paletteMode", encodeMethod(clsDesc, m));
                                    }
                                    switch (s) {
                                        case "groupshot": filterModesMask |= 1; break;
                                        case "tiltShift": filterModesMask |= 2; break;
                                        case "ultraHD": filterModesMask |= 4; break;
                                        case "superText": filterModesMask |= 8; break;
                                        case "night": filterModesMask |= 16; break;
                                        case "groupPhoto": filterModesMask |= 32; break;
                                        case "idPhoto": filterModesMask |= 64; break;
                                        case "highDefinition": filterModesMask |= 128; break;
                                        default: break;
                                    }
                                }
                                if (isNeedLutCand && !result.has("Mode.needBasicToneLut")
                                        && "needBasicToneLutTexture".equals(s)) {
                                    result.put("Mode.needBasicToneLut", encodeMethod(clsDesc, m));
                                }
                                if (isMoreModeCand && "xpan".equals(s)) {
                                    hitMoreModeXpan = true;
                                }
                                if ("getSupportFunction".equals(m.getName()) && "pref_video_filter_menu".equals(s)) {
                                    hitVideoFilterMenu = true;
                                }
                            } else if (isMoreModeCand && ref instanceof MethodReference) {
                                MethodReference mr = (MethodReference) ref;
                                if (BASE_MODE_DESC.equals(mr.getDefiningClass())
                                        && "Z".equals(mr.getReturnType())
                                        && mr.getParameterTypes().isEmpty()) {
                                    baseModeZeroBoolInvokes.add(mr.getName());
                                }
                            } else if (isSoftLightCand && ref instanceof FieldReference) {
                                FieldReference fr = (FieldReference) ref;
                                if ("Lcom/oplus/camera/filter/FilterGroupManager;".equals(fr.getDefiningClass())) {
                                    if ("sSoftLightFilterGroup".equals(fr.getName())) softLightFieldMask |= 1;
                                    else if ("sLightingFilterGroup".equals(fr.getName())) softLightFieldMask |= 2;
                                }
                            }
                        }

                        if (xpanZoomMask == 3 && !result.has("XpanMode")) {
                            result.put("XpanMode", descToClass(clsDesc));
                        }
                        if (heicMask == 15 && !result.has("Mode.heicCodecFormat")) {
                            result.put("Mode.heicCodecFormat", encodeMethod(clsDesc, m));
                        }
                        if (updateImgMask == 3 && !result.has("Storage.updateImage")) {
                            result.put("Storage.updateImage", encodeMethod(clsDesc, m));
                        }
                        if (filterModesMask == 255) {
                            filterModesHits.put(encodeMethod(clsDesc, m));
                        }
                        if (softLightFieldMask == 3) {
                            softLightHits.put(encodeMethod(clsDesc, m));
                        }
                        if (hitMoreModeXpan && baseModeZeroBoolInvokes != null) {
                            uiMoreModeCallsOnBaseMode.addAll(baseModeZeroBoolInvokes);
                        }
                        if (hitVideoFilterMenu && !result.has("VideoMode.getSupportFunction")) {
                            result.put("VideoMode.getSupportFunction", encodeMethod(clsDesc, m));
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
                            result.put("PldPath.dir", encodeField(descToClass(clsDesc), match.getName()));
                        }
                    }

                    if (hasApkResUtil && hasApkResNull && !result.has("ApkResources.uri")) {
                        for (Method m : cls.getMethods()) {
                            List<? extends CharSequence> params = m.getParameterTypes();
                            if ("Landroid/net/Uri;".equals(m.getReturnType())
                                    && params.size() == 2
                                    && "Ljava/lang/String;".equals(params.get(0).toString())
                                    && "Ljava/lang/String;".equals(params.get(1).toString())) {
                                result.put("ApkResources.uri", encodeMethod(clsDesc, m));
                                break;
                            }
                        }
                    }

                    if (hasXpanMaskCreate && !result.has("XpanMaskDrawer")) {
                        result.put("XpanMaskDrawer", descToClass(clsDesc));
                        for (Method m : cls.getMethods()) {
                            if ("V".equals(m.getReturnType()) && m.getParameterTypes().isEmpty()
                                    && methodUsesString(m, "releaseTexture")) {
                                result.put("XpanMaskDrawer.releaseTexture", encodeMethod(clsDesc, m));
                                break;
                            }
                        }
                    }

                    if (hasXpanPresCapOrigin && hasXpanPresCropReg && !result.has("XpanPresenter.requestCaptureOrigin")) {
                        for (Method m : cls.getMethods()) {
                            List<? extends CharSequence> ps = m.getParameterTypes();
                            if ("V".equals(m.getReturnType()) && ps.size() == 1
                                    && STAGE_DESC.equals(ps.get(0).toString())
                                    && methodUsesString(m, "capture_origin")) {
                                result.put("XpanPresenter.requestCaptureOrigin", encodeMethod(clsDesc, m));
                                break;
                            }
                        }
                    }

                    if (hasFpBase && hasFpCache) featurePresenterCls = cls;
                    if (hasFkSize && hasFkFps && hasFkAi && !result.has("FeatureKeys")) {
                        result.put("FeatureKeys", descToClass(clsDesc));
                    }
                    if (hasFltReset && hasFltGrad) filterPresenterCls = cls;
                    if (hasFilterBeansStr) filterBeansCls = cls;
                    if (hasHpLiveSize && hasHpDarkSize && !result.has("HighPixelMode")) {
                        result.put("HighPixelMode", descToClass(clsDesc));
                    }
                    if (hasPalPrevCreate) palettePreviewCls = cls;
                    if (hasBeautyKeys && hasBeautyKey && !result.has("BeautyModel")) {
                        result.put("BeautyModel", descToClass(clsDesc));
                    }
                }
            }

            if (filterModesHits.length() > 0) result.put("FilterModes.isFilterMode", filterModesHits);
            if (softLightHits.length() > 0) result.put("SoftLight.typesForMode", softLightHits);

            // Pass 2: resolve intra-class and cross-class dependent symbols on matched ClassDefs
            resolveFeaturePresenter(result, featurePresenterCls);
            resolveFilterPresenter(result, featurePresenterCls, filterPresenterCls, filterBeansCls, STAGE_DESC);
            resolvePalettePreview(result, palettePreviewCls);
            resolveBaseModeEffectEntry(result, baseModeCls, uiMoreModeCallsOnBaseMode);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "scanCamera error: " + t);
        }
        return result;
    }

    private static void resolveFeaturePresenter(JSONObject result, ClassDef fpCls) throws Exception {
        if (fpCls == null) return;
        String clsDesc = fpCls.getType();
        for (Method m : fpCls.getMethods()) {
            List<? extends CharSequence> ps = m.getParameterTypes();
            if ("Ljava/lang/Object;".equals(m.getReturnType()) && ps.size() == 3
                    && "Ljava/lang/String;".equals(ps.get(0).toString())
                    && "Ljava/lang/Object;".equals(ps.get(2).toString())
                    && !result.has("FeaturePresenter.feature")) {
                result.put("FeaturePresenter.feature", encodeMethod(clsDesc, m));
                result.put("FeatureKey", descToClass(ps.get(1).toString()));
            }
            if ("V".equals(m.getReturnType()) && ps.isEmpty()
                    && methodUsesString(m, "INVALID")
                    && !result.has("FeaturePresenter.resetState")) {
                result.put("FeaturePresenter.resetState", encodeMethod(clsDesc, m));
            }
        }
    }

    private static void resolveFilterPresenter(
            JSONObject result, ClassDef fpCls, ClassDef fltCls, ClassDef beansCls, String stageDesc) throws Exception {
        if (fltCls == null) return;
        String fltDesc = fltCls.getType();

        // FilterBeans.typeList & currentIndex
        String beansTypeListSig = null;
        String beansCurIdxSig = null;
        if (beansCls != null) {
            String bDesc = beansCls.getType();
            for (Method m : beansCls.getMethods()) {
                List<? extends CharSequence> ps = m.getParameterTypes();
                if (ps.size() == 3 && "Ljava/lang/String;".equals(ps.get(1).toString()) && "Z".equals(ps.get(2).toString())) {
                    if ("Ljava/util/List;".equals(m.getReturnType()) && beansTypeListSig == null) {
                        beansTypeListSig = methodSig(bDesc, m);
                    } else if ("I".equals(m.getReturnType()) && beansCurIdxSig == null) {
                        beansCurIdxSig = methodSig(bDesc, m);
                    }
                }
            }
        }

        Method rebuildVideo = null;
        Method selectMethod = null;
        Method softLightIdx = null;
        Method captureReq = null;
        String typesForSig = null;

        for (Method m : fltCls.getMethods()) {
            String ret = m.getReturnType();
            List<? extends CharSequence> ps = m.getParameterTypes();
            if ("V".equals(ret) && ps.isEmpty()
                    && methodUsesString(m, "com.oplus.camera.feature.video_size")
                    && methodUsesString(m, "oplus_video_filter_neon")) {
                rebuildVideo = m;
                result.put("FilterPresenter.rebuildVideo", encodeMethod(fltDesc, m));
            } else if ("V".equals(ret) && ps.size() == 1 && "I".equals(ps.get(0).toString())
                    && methodInvokes(m, "Lcom/oplus/camera/filter/FilterHelper;->getPortraitNeonBackIndex()I")
                    && methodInvokes(m, "Lcom/oplus/camera/filter/FilterHelper;->getFilterTypeByIndex(II)Ljava/lang/String;")) {
                selectMethod = m;
                result.put("FilterPresenter.select", encodeMethod(fltDesc, m));
            } else if ("Lcom/oplus/camera/filter/texturepreview/TexturePreviewRequest;".equals(ret) && ps.isEmpty()) {
                result.put("FilterPresenter.previewRequest", encodeMethod(fltDesc, m));
            } else if ("V".equals(ret) && ps.size() == 4
                    && "I".equals(ps.get(0).toString()) && "I".equals(ps.get(1).toString())
                    && "I".equals(ps.get(2).toString()) && "I".equals(ps.get(3).toString())) {
                result.put("FilterPresenter.apply", encodeMethod(fltDesc, m));
            } else if ("I".equals(ret) && ps.isEmpty()
                    && methodUsesString(m, "retroCamera")
                    && methodUsesField(m, "Lcom/oplus/camera/filter/FilterUtil;->sSoftLightNoneIndex:I")) {
                softLightIdx = m;
                result.put("FilterPresenter.softLightIndex", encodeMethod(fltDesc, m));
            } else if ("I".equals(ret) && ps.isEmpty()
                    && methodUsesString(m, "FilterMode")
                    && methodUsesString(m, "com.oplus.feature.effect.style.support")) {
                result.put("FilterPresenter.styleIndex", encodeMethod(fltDesc, m));
            } else if ("I".equals(ret) && ps.isEmpty()
                    && methodUsesString(m, "common")
                    && methodUsesString(m, "sticker")
                    && methodInvokes(m, "Lcom/oplus/camera/filter/FilterGroup;->getTypeList(Z)Ljava/util/List;")) {
                result.put("FilterPresenter.groupIndex", encodeMethod(fltDesc, m));
            } else if ("Z".equals(ret) && ps.size() == 1 && stageDesc.equals(ps.get(0).toString())
                    && methodUsesString(m, "default")) {
                captureReq = m;
                result.put("FilterPresenter.captureRequest", encodeMethod(fltDesc, m));
            } else if (beansTypeListSig != null && "Ljava/util/List;".equals(ret)
                    && ps.size() == 1 && "Z".equals(ps.get(0).toString())
                    && methodInvokes(m, beansTypeListSig)) {
                typesForSig = methodSig(fltDesc, m);
            }
        }

        // FilterPresenter.types & FilterPresenter.currentIndex
        for (Method m : fltCls.getMethods()) {
            if (!m.getParameterTypes().isEmpty()) continue;
            if (typesForSig != null && "Ljava/util/List;".equals(m.getReturnType())
                    && methodInvokes(m, typesForSig) && !result.has("FilterPresenter.types")) {
                result.put("FilterPresenter.types", encodeMethod(fltDesc, m));
            }
            if (beansCurIdxSig != null && "I".equals(m.getReturnType())
                    && methodInvokes(m, beansCurIdxSig) && !result.has("FilterPresenter.currentIndex")) {
                String sig = methodSig(fltDesc, m);
                if (rebuildVideo != null && selectMethod != null
                        && methodInvokes(rebuildVideo, sig) && methodInvokes(selectMethod, sig)) {
                    result.put("FilterPresenter.currentIndex", encodeMethod(fltDesc, m));
                }
            }
        }

        // FilterPresenter.videoIndex (int field in FilterPresenter written by rebuildVideo)
        if (rebuildVideo != null) {
            Set<String> written = collectFieldAccesses(rebuildVideo, fltDesc, "I", true);
            if (written.size() == 1) {
                result.put("FilterPresenter.videoIndex", encodeField(descToClass(fltDesc), written.iterator().next()));
            }
        }

        // FeaturePresenter.modeName (String field in FeaturePresenter read by softLightIndex)
        if (softLightIdx != null && fpCls != null) {
            String fpDesc = fpCls.getType();
            Set<String> read = collectFieldAccesses(softLightIdx, fpDesc, "Ljava/lang/String;", false);
            if (read.isEmpty()) {
                // Also accept field reference declared via subclass fltDesc (inherited from FeaturePresenter)
                Set<String> fpStringFields = new HashSet<>();
                for (Field f : fpCls.getInstanceFields()) {
                    if ("Ljava/lang/String;".equals(f.getType())) fpStringFields.add(f.getName());
                }
                for (String fn : collectFieldAccesses(softLightIdx, fltDesc, "Ljava/lang/String;", false)) {
                    if (fpStringFields.contains(fn)) read.add(fn);
                }
            }
            if (read.size() == 1) {
                result.put("FeaturePresenter.modeName", encodeField(descToClass(fpDesc), read.iterator().next()));
            }
        }

        // Stage.builder (field in EventMessageCaptureRequestStage read by captureRequest)
        if (captureReq != null) {
            Set<String> stageFields = collectFieldAccesses(captureReq, stageDesc, null, false);
            if (stageFields.size() == 1) {
                result.put("Stage.builder", encodeField(descToClass(stageDesc), stageFields.iterator().next()));
            } else {
                for (String fn : stageFields) {
                    if (!fn.toLowerCase().contains("type")) {
                        result.put("Stage.builder", encodeField(descToClass(stageDesc), fn));
                        break;
                    }
                }
            }
        }
    }

    private static void resolvePalettePreview(JSONObject result, ClassDef ppCls) throws Exception {
        if (ppCls == null) return;
        String ppDesc = ppCls.getType();
        result.put("PalettePreview", descToClass(ppDesc));
        for (Field f : ppCls.getInstanceFields()) {
            if ("Lcom/oplus/camera/filter/texturepreview/TexturePreviewRequest;".equals(f.getType())) {
                result.put("PalettePreview.request", encodeField(descToClass(ppDesc), f.getName()));
                break;
            }
        }
        Set<String> readByPrepare = new HashSet<>();
        Set<String> writtenByCreate = new HashSet<>();
        for (Method m : ppCls.getMethods()) {
            if ("prepareTextures".equals(m.getName())) {
                readByPrepare.addAll(collectFieldAccesses(m, ppDesc, "Z", false));
            } else if ("createEngine".equals(m.getName())) {
                writtenByCreate.addAll(collectFieldAccesses(m, ppDesc, "Z", true));
            }
        }
        readByPrepare.retainAll(writtenByCreate);
        if (readByPrepare.size() == 1) {
            result.put("PalettePreview.flag", encodeField(descToClass(ppDesc), readByPrepare.iterator().next()));
        }
    }

    private static void resolveBaseModeEffectEntry(JSONObject result, ClassDef baseModeCls, Set<String> calledByMore) throws Exception {
        if (baseModeCls == null) return;
        String bmDesc = baseModeCls.getType();
        String supportSig = bmDesc + "->getSupportFunction(Ljava/lang/String;)Z";
        // Real effect entry switch (BaseMode.e7 in 7.006.430): no-arg boolean that calls
        // getSupportFunction with the filter keys. Preferred over the legacy heuristic,
        // which matched an unrelated zoom method.
        for (Method m : baseModeCls.getMethods()) {
            if (!"Z".equals(m.getReturnType()) || !m.getParameterTypes().isEmpty()) continue;
            if (!methodInvokes(m, supportSig)) continue;
            boolean usesFilterKey = methodUsesString(m, "pref_filter_process_key")
                    || methodUsesString(m, "pref_filter_menu")
                    || methodUsesString(m, "key_filter_menu_updated")
                    || methodUsesString(m, "pref_night_filter_menu_key");
            if (usesFilterKey) {
                result.put("Mode.effectEntry", encodeMethod(bmDesc, m));
                return;
            }
        }
        if (calledByMore.isEmpty()) return;
        for (Method m : baseModeCls.getMethods()) {
            if (!"Z".equals(m.getReturnType()) || !m.getParameterTypes().isEmpty()) continue;
            if (!calledByMore.contains(m.getName())) continue;
            if (methodInvokes(m, supportSig)) continue;
            result.put("Mode.effectEntry", encodeMethod(bmDesc, m));
            break;
        }
    }

    private static boolean methodUsesString(Method m, String target) {
        MethodImplementation impl = m.getImplementation();
        if (impl == null) return false;
        for (Instruction insn : impl.getInstructions()) {
            if (insn instanceof ReferenceInstruction) {
                Object ref = ((ReferenceInstruction) insn).getReference();
                if (ref instanceof StringReference && target.equals(((StringReference) ref).getString())) return true;
            }
        }
        return false;
    }

    private static boolean methodInvokes(Method m, String targetSig) {
        MethodImplementation impl = m.getImplementation();
        if (impl == null) return false;
        for (Instruction insn : impl.getInstructions()) {
            if (insn instanceof ReferenceInstruction) {
                Object ref = ((ReferenceInstruction) insn).getReference();
                if (ref instanceof MethodReference && targetSig.equals(methodRefSig((MethodReference) ref))) return true;
            }
        }
        return false;
    }

    private static boolean methodUsesField(Method m, String targetFieldSig) {
        MethodImplementation impl = m.getImplementation();
        if (impl == null) return false;
        for (Instruction insn : impl.getInstructions()) {
            if (insn instanceof ReferenceInstruction) {
                Object ref = ((ReferenceInstruction) insn).getReference();
                if (ref instanceof FieldReference) {
                    FieldReference fr = (FieldReference) ref;
                    String sig = fr.getDefiningClass() + "->" + fr.getName() + ":" + fr.getType();
                    if (targetFieldSig.equals(sig)) return true;
                }
            }
        }
        return false;
    }

    private static Set<String> collectFieldAccesses(Method m, String ownerDesc, String typeDesc, boolean writesOnly) {
        Set<String> out = new HashSet<>();
        MethodImplementation impl = m.getImplementation();
        if (impl == null) return out;
        for (Instruction insn : impl.getInstructions()) {
            if (!(insn instanceof ReferenceInstruction)) continue;
            Object ref = ((ReferenceInstruction) insn).getReference();
            if (!(ref instanceof FieldReference)) continue;
            String opName = insn.getOpcode().name();
            boolean isWrite = opName.startsWith("IPUT") || opName.startsWith("SPUT");
            boolean isRead = opName.startsWith("IGET") || opName.startsWith("SGET");
            if (writesOnly ? !isWrite : !isRead) continue;
            FieldReference fr = (FieldReference) ref;
            if (!ownerDesc.equals(fr.getDefiningClass())) continue;
            if (typeDesc != null && !typeDesc.equals(fr.getType())) continue;
            out.add(fr.getName());
        }
        return out;
    }

    private static String methodSig(String ownerDesc, Method m) {
        StringBuilder sb = new StringBuilder(ownerDesc).append("->").append(m.getName()).append('(');
        for (CharSequence p : m.getParameterTypes()) sb.append(p);
        return sb.append(')').append(m.getReturnType()).toString();
    }

    private static String methodRefSig(MethodReference mr) {
        StringBuilder sb = new StringBuilder(mr.getDefiningClass()).append("->").append(mr.getName()).append('(');
        for (CharSequence p : mr.getParameterTypes()) sb.append(p);
        return sb.append(')').append(mr.getReturnType()).toString();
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

    private static JSONArray encodeField(String className, String fieldName) {
        JSONArray arr = new JSONArray();
        arr.put(className);
        arr.put(fieldName);
        return arr;
    }

    private static Class<?> safeClass(ClassLoader loader, JSONObject cache, String key) {
        String name = cache.optString(key, null);
        if (name == null || name.isEmpty()) return null;
        try {
            return loader.loadClass(name);
        } catch (Throwable t) {
            XposedBridge.log(TAG + key + " class decode failed: " + t);
            return null;
        }
    }

    private static java.lang.reflect.Method safeMethod(ClassLoader loader, JSONObject cache, String key) {
        try {
            return decodeMethod(loader, cache.optJSONArray(key));
        } catch (Throwable t) {
            XposedBridge.log(TAG + key + " method decode failed: " + t);
            return null;
        }
    }

    private static java.lang.reflect.Field safeField(ClassLoader loader, JSONObject cache, String key) {
        try {
            return decodeField(loader, cache.optJSONArray(key));
        } catch (Throwable t) {
            XposedBridge.log(TAG + key + " field decode failed: " + t);
            return null;
        }
    }

    private static void decodeMethodList(ClassLoader loader, JSONArray list, List<java.lang.reflect.Method> out) {
        if (list == null) return;
        for (int i = 0; i < list.length(); i++) {
            try {
                java.lang.reflect.Method m = decodeMethod(loader, list.optJSONArray(i));
                if (m != null) out.add(m);
            } catch (Throwable ignored) {
            }
        }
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
