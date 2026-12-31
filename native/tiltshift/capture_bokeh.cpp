#include <android/log.h>
#include <dlfcn.h>
#include <elf.h>
#include <fcntl.h>
#include <jni.h>
#include <unistd.h>
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <thread>
#include <vector>

#define LOG_TAG "MuseTiltBokeh"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

// 相机 App 下发的 tilt_shift_rotate_angle 固定按“自然竖屏”坐标系计算（旋转 90°），
// 横屏（显示旋转 90/270）时不会随方向变化。这里从相机进程内查询当前显示旋转并补偿。
// 返回 0/1/2/3（Surface.ROTATION_*），失败返回 -1。
typedef jint (*JNI_GetCreatedJavaVMs_t)(JavaVM**, jsize, jsize*);

static JavaVM* cachedJavaVM = nullptr;

// 在 /proc/self/maps 中定位已加载库的基址与路径；失败返回 0。
static uintptr_t findLoadedLib(const char* libName, char* pathOut, size_t pathCap) {
    FILE* f = std::fopen("/proc/self/maps", "r");
    if (!f) return 0;
    char line[1024];
    uintptr_t bestBase = 0;
    while (std::fgets(line, sizeof(line), f)) {
        unsigned long start = 0, end = 0, offset = 0;
        int pos = 0;
        if (std::sscanf(line, "%lx-%lx %*s %lx %*s %*s %n", &start, &end, &offset, &pos) < 3) continue;
        const char* p = line + pos;
        while (*p == ' ' || *p == '\t') ++p;
        size_t len = std::strlen(p);
        while (len > 0 && (p[len - 1] == '\n' || p[len - 1] == '\r' || p[len - 1] == ' ')) --len;
        size_t nameLen = std::strlen(libName);
        if (len < nameLen) continue;
        if (std::strncmp(p + len - nameLen, libName, nameLen) != 0) continue;
        // 需要分隔符，避免 libart.so 命中 libartbase.so
        if (len > nameLen && p[len - nameLen - 1] != '/') continue;
        uintptr_t base = static_cast<uintptr_t>(start - offset);
        if (bestBase == 0 || base < bestBase) {
            bestBase = base;
            if (pathOut && pathCap > 0) {
                size_t copyLen = len < pathCap - 1 ? len : pathCap - 1;
                std::memcpy(pathOut, p, copyLen);
                pathOut[copyLen] = '\0';
            }
        }
    }
    std::fclose(f);
    return bestBase;
}

// 解析磁盘上的 ELF 动态符号表，返回符号在库内的 VA；失败返回 0。
static uintptr_t elfLookupSymbol(const char* path, const char* symName) {
    int fd = open(path, O_RDONLY | O_CLOEXEC);
    if (fd < 0) return 0;
    off_t sz = lseek(fd, 0, SEEK_END);
    if (sz <= (off_t)sizeof(Elf64_Ehdr) || sz > (off_t)(64 * 1024 * 1024)) {
        close(fd);
        return 0;
    }
    std::vector<uint8_t> buf(static_cast<size_t>(sz));
    lseek(fd, 0, SEEK_SET);
    size_t got = 0;
    while (got < buf.size()) {
        ssize_t n = read(fd, buf.data() + got, buf.size() - got);
        if (n <= 0) break;
        got += static_cast<size_t>(n);
    }
    close(fd);
    if (got < sizeof(Elf64_Ehdr)) return 0;
    const Elf64_Ehdr* eh = reinterpret_cast<const Elf64_Ehdr*>(buf.data());
    if (std::memcmp(eh->e_ident, ELFMAG, SELFMAG) != 0 || eh->e_ident[EI_CLASS] != ELFCLASS64) return 0;
    if (eh->e_shoff == 0 || eh->e_shnum == 0 || eh->e_shentsize != sizeof(Elf64_Shdr)) return 0;
    if (eh->e_shoff + static_cast<uint64_t>(eh->e_shnum) * sizeof(Elf64_Shdr) > buf.size()) return 0;
    const Elf64_Shdr* sh = reinterpret_cast<const Elf64_Shdr*>(buf.data() + eh->e_shoff);
    for (int i = 0; i < eh->e_shnum; ++i) {
        if (sh[i].sh_type != SHT_DYNSYM) continue;
        if (sh[i].sh_link >= eh->e_shnum) continue;
        const Elf64_Shdr& strSh = sh[sh[i].sh_link];
        if (sh[i].sh_offset + sh[i].sh_size > buf.size()) continue;
        if (strSh.sh_offset + strSh.sh_size > buf.size()) continue;
        const Elf64_Sym* syms = reinterpret_cast<const Elf64_Sym*>(buf.data() + sh[i].sh_offset);
        size_t count = sh[i].sh_size / sizeof(Elf64_Sym);
        const char* strtab = reinterpret_cast<const char*>(buf.data() + strSh.sh_offset);
        for (size_t k = 0; k < count; ++k) {
            if (syms[k].st_name == 0) continue;
            if (syms[k].st_name >= strSh.sh_size) continue;
            if (std::strcmp(strtab + syms[k].st_name, symName) == 0) return syms[k].st_value;
        }
    }
    return 0;
}

static void* resolveLoadedLibSymbol(const char* libName, const char* symName) {
    char path[512] = {0};
    uintptr_t base = findLoadedLib(libName, path, sizeof(path));
    if (!base || path[0] == '\0') return nullptr;
    uintptr_t val = elfLookupSymbol(path, symName);
    if (!val) return nullptr;
    return reinterpret_cast<void*>(base + val);
}

static JavaVM* getJavaVM() {
    if (cachedJavaVM) return cachedJavaVM;
    // 库以 sphal 命名空间加载，无法 dlopen libart/libnativehelper，只能从已加载库中按 ELF 解析符号。
    auto fn = reinterpret_cast<JNI_GetCreatedJavaVMs_t>(
        resolveLoadedLibSymbol("libnativehelper.so", "JNI_GetCreatedJavaVMs"));
    if (fn) {
        JavaVM* vm = nullptr;
        jsize count = 0;
        if (fn(&vm, 1, &count) == JNI_OK && vm && count > 0) {
            cachedJavaVM = vm;
            return vm;
        }
    }
    typedef JavaVM* (*GetVmFunc)();
    auto getVm = reinterpret_cast<GetVmFunc>(
        resolveLoadedLibSymbol("libandroid_runtime.so", "AndroidRuntimeGetJavaVM"));
    if (!getVm) {
        getVm = reinterpret_cast<GetVmFunc>(
            resolveLoadedLibSymbol("libandroid_runtime.so", "_ZN7android14AndroidRuntime9getJavaVMEv"));
    }
    if (getVm) {
        JavaVM* vm = getVm();
        if (vm) {
            cachedJavaVM = vm;
            return vm;
        }
    }
    LOGE("getJavaVM failed: unable to resolve JavaVM from maps");
    return nullptr;
}

static int queryDisplayRotation() {
    JavaVM* vm = getJavaVM();
    if (!vm) return -1;
    JNIEnv* env = nullptr;
    bool attached = false;
    jint envStat = vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6);
    if (envStat == JNI_EDETACHED) {
        if (vm->AttachCurrentThread(&env, nullptr) != JNI_OK || !env) return -1;
        attached = true;
    } else if (envStat != JNI_OK || !env) {
        return -1;
    }
    int result = -1;
    if (env->PushLocalFrame(24) == 0) {
        do {
            jclass atCls = env->FindClass("android/app/ActivityThread");
            if (!atCls) break;
            jmethodID curId = env->GetStaticMethodID(atCls, "currentActivityThread",
                                                     "()Landroid/app/ActivityThread;");
            if (!curId) break;
            jmethodID appId = env->GetMethodID(atCls, "getApplication", "()Landroid/app/Application;");
            if (!appId) break;
            jobject thread = env->CallStaticObjectMethod(atCls, curId);
            if (env->ExceptionCheck() || !thread) break;
            jobject app = env->CallObjectMethod(thread, appId);
            if (env->ExceptionCheck() || !app) break;
            jclass ctxCls = env->FindClass("android/content/Context");
            if (!ctxCls) break;
            jmethodID sysId = env->GetMethodID(ctxCls, "getSystemService",
                                                "(Ljava/lang/String;)Ljava/lang/Object;");
            if (!sysId) break;
            jstring svc = env->NewStringUTF("display");
            jobject dm = env->CallObjectMethod(app, sysId, svc);
            if (env->ExceptionCheck() || !dm) break;
            jclass dmCls = env->FindClass("android/hardware/display/DisplayManager");
            if (!dmCls) break;
            jmethodID dispId = env->GetMethodID(dmCls, "getDisplay", "(I)Landroid/view/Display;");
            if (!dispId) break;
            jobject disp = env->CallObjectMethod(dm, dispId, 0);
            if (env->ExceptionCheck() || !disp) break;
            jclass dispCls = env->FindClass("android/view/Display");
            if (!dispCls) break;
            jmethodID rotId = env->GetMethodID(dispCls, "getRotation", "()I");
            if (!rotId) break;
            jint r = env->CallIntMethod(disp, rotId);
            if (env->ExceptionCheck()) break;
            result = static_cast<int>(r);
        } while (false);
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            result = -1;
        }
        env->PopLocalFrame(nullptr);
    }
    if (attached) vm->DetachCurrentThread();
    return result;
}

struct TiltShiftParamsStruct {
    int32_t previewWidth;     // +0x00
    int32_t previewHeight;    // +0x04
    int32_t type;             // +0x08 (0 = circle, 1 = line)
    int32_t centerX;          // +0x0c
    int32_t centerY;          // +0x10
    int32_t clearDistance;    // +0x14
    int32_t transitionWidth;  // +0x18
    int32_t rotateAngle;      // +0x1c (degrees)
    int32_t blurValue;        // +0x20 (0..100)
};

struct TiltShiftBokehInput {
    uint8_t* srcY;                        // +0x00
    uint8_t* srcUV;                       // +0x08
    int32_t width;                        // +0x10
    int32_t height;                       // +0x14
    int32_t stride;                       // +0x18 (bytes per row: >= width for 8-bit, >= 2*width for 10/16-bit P010)
    int32_t reserved;                     // +0x1c
    uint8_t* dstY;                        // +0x20
    uint8_t* dstUV;                       // +0x28
    const TiltShiftParamsStruct* params;  // +0x30
};

static_assert(sizeof(TiltShiftParamsStruct) == 0x24, "TiltShiftParamsStruct size mismatch");
static_assert(sizeof(TiltShiftBokehInput) == 0x38, "TiltShiftBokehInput size mismatch");

inline int clampi(int v, int lo, int hi) {
    return v < lo ? lo : (v > hi ? hi : v);
}

inline float clampf(float v, float lo, float hi) {
    return v < lo ? lo : (v > hi ? hi : v);
}

template <typename T>
void downsample2x(const T* src, int sw, int sh, int ch, std::vector<T>& dst, int& dw, int& dh) {
    dw = std::max(1, sw / 2);
    dh = std::max(1, sh / 2);
    dst.resize(static_cast<size_t>(dw) * dh * ch);
    for (int y = 0; y < dh; ++y) {
        int sy0 = std::min(y * 2, sh - 1);
        int sy1 = std::min(y * 2 + 1, sh - 1);
        const T* r0 = src + static_cast<size_t>(sy0) * sw * ch;
        const T* r1 = src + static_cast<size_t>(sy1) * sw * ch;
        T* out = dst.data() + static_cast<size_t>(y) * dw * ch;
        for (int x = 0; x < dw; ++x) {
            int sx0 = std::min(x * 2, sw - 1);
            int sx1 = std::min(x * 2 + 1, sw - 1);
            for (int c = 0; c < ch; ++c) {
                uint32_t sum = static_cast<uint32_t>(r0[sx0 * ch + c]) + r0[sx1 * ch + c]
                             + r1[sx0 * ch + c] + r1[sx1 * ch + c];
                out[x * ch + c] = static_cast<T>((sum + 2u) >> 2);
            }
        }
    }
}

template <typename T>
void boxBlur1Pass(const T* src, T* tmp, T* dst, int w, int h, int ch, int radius) {
    if (radius <= 0 || w <= 1 || h <= 1) {
        if (src != dst) std::memcpy(dst, src, static_cast<size_t>(w) * h * ch * sizeof(T));
        return;
    }
    const int r = std::min(radius, std::max(1, std::min(w, h) / 2 - 1));
    const int win = 2 * r + 1;
    const double inv = 1.0 / static_cast<double>(win);

    for (int y = 0; y < h; ++y) {
        const T* inRow = src + static_cast<size_t>(y) * w * ch;
        T* outRow = tmp + static_cast<size_t>(y) * w * ch;
        int64_t sum[2] = {0, 0};
        for (int k = -r; k <= r; ++k) {
            int x = clampi(k, 0, w - 1);
            for (int c = 0; c < ch; ++c) sum[c] += inRow[x * ch + c];
        }
        for (int x = 0; x < w; ++x) {
            for (int c = 0; c < ch; ++c) {
                outRow[x * ch + c] = static_cast<T>(sum[c] * inv + 0.5);
            }
            int xAdd = clampi(x + r + 1, 0, w - 1);
            int xSub = clampi(x - r, 0, w - 1);
            for (int c = 0; c < ch; ++c) {
                sum[c] += static_cast<int64_t>(inRow[xAdd * ch + c]) - inRow[xSub * ch + c];
            }
        }
    }

    const size_t rowElems = static_cast<size_t>(w) * ch;
    for (int x = 0; x < w; ++x) {
        int64_t sum[2] = {0, 0};
        for (int k = -r; k <= r; ++k) {
            int y = clampi(k, 0, h - 1);
            const T* p = tmp + static_cast<size_t>(y) * rowElems + x * ch;
            for (int c = 0; c < ch; ++c) sum[c] += p[c];
        }
        for (int y = 0; y < h; ++y) {
            T* out = dst + static_cast<size_t>(y) * rowElems + x * ch;
            for (int c = 0; c < ch; ++c) {
                out[c] = static_cast<T>(sum[c] * inv + 0.5);
            }
            int yAdd = clampi(y + r + 1, 0, h - 1);
            int ySub = clampi(y - r, 0, h - 1);
            const T* pAdd = tmp + static_cast<size_t>(yAdd) * rowElems + x * ch;
            const T* pSub = tmp + static_cast<size_t>(ySub) * rowElems + x * ch;
            for (int c = 0; c < ch; ++c) {
                sum[c] += static_cast<int64_t>(pAdd[c]) - pSub[c];
            }
        }
    }
}

template <typename T>
void blurSmooth(std::vector<T>& buf, int w, int h, int ch, int radius) {
    if (radius <= 0) return;
    std::vector<T> tmp(buf.size());
    std::vector<T> out(buf.size());
    boxBlur1Pass(buf.data(), tmp.data(), out.data(), w, h, ch, radius);
    boxBlur1Pass(out.data(), tmp.data(), buf.data(), w, h, ch, radius);
}

template <typename T>
inline T sampleBilinear(const T* img, int w, int h, int ch, float fx, float fy, int c) {
    fx = clampf(fx, 0.0f, static_cast<float>(w - 1));
    fy = clampf(fy, 0.0f, static_cast<float>(h - 1));
    int x0 = static_cast<int>(fx);
    int y0 = static_cast<int>(fy);
    int x1 = std::min(x0 + 1, w - 1);
    int y1 = std::min(y0 + 1, h - 1);
    float dx = fx - x0;
    float dy = fy - y0;
    const T* r0 = img + static_cast<size_t>(y0) * w * ch;
    const T* r1 = img + static_cast<size_t>(y1) * w * ch;
    float v00 = r0[x0 * ch + c];
    float v10 = r0[x1 * ch + c];
    float v01 = r1[x0 * ch + c];
    float v11 = r1[x1 * ch + c];
    float v0 = v00 + (v10 - v00) * dx;
    float v1 = v01 + (v11 - v01) * dx;
    return static_cast<T>(v0 + (v1 - v0) * dy + 0.5f);
}

template <typename T>
struct BlurPyramid {
    std::vector<T> lvl[4];
    int w[4];
    int h[4];
    int ch;

    void build(const T* src, int width, int height, int channels, int baseRadius) {
        ch = channels;
        downsample2x(src, width, height, ch, lvl[0], w[0], h[0]);
        blurSmooth(lvl[0], w[0], h[0], ch, std::max(1, baseRadius / 2));

        downsample2x(lvl[0].data(), w[0], h[0], ch, lvl[1], w[1], h[1]);
        blurSmooth(lvl[1], w[1], h[1], ch, std::max(2, baseRadius / 2));

        downsample2x(lvl[1].data(), w[1], h[1], ch, lvl[2], w[2], h[2]);
        blurSmooth(lvl[2], w[2], h[2], ch, std::max(2, baseRadius / 2));

        downsample2x(lvl[2].data(), w[2], h[2], ch, lvl[3], w[3], h[3]);
        blurSmooth(lvl[3], w[3], h[3], ch, std::max(2, baseRadius / 2));
    }

    inline T sample(int level, float u, float v, int c) const {
        return sampleBilinear(lvl[level].data(), w[level], h[level], ch,
                              u * (w[level] - 1), v * (h[level] - 1), c);
    }
};

template <typename T>
void runTiltShift(const TiltShiftBokehInput& in, int rotation) {
    const int width = in.width;
    const int height = in.height;
    const int strideElems = in.stride / static_cast<int>(sizeof(T));
    const TiltShiftParamsStruct& p = *in.params;

    const T* srcY = reinterpret_cast<const T*>(in.srcY);
    const T* srcUV = reinterpret_cast<const T*>(in.srcUV);
    T* dstY = reinterpret_cast<T*>(in.dstY);
    T* dstUV = reinterpret_cast<T*>(in.dstUV);

    std::vector<T> sharpY(static_cast<size_t>(width) * height);
    for (int y = 0; y < height; ++y) {
        std::memcpy(sharpY.data() + static_cast<size_t>(y) * width,
                    srcY + static_cast<size_t>(y) * strideElems,
                    static_cast<size_t>(width) * sizeof(T));
    }
    const int uvW = width / 2;
    const int uvH = height / 2;
    std::vector<T> sharpUV(static_cast<size_t>(uvW) * uvH * 2);
    for (int y = 0; y < uvH; ++y) {
        std::memcpy(sharpUV.data() + static_cast<size_t>(y) * uvW * 2,
                    srcUV + static_cast<size_t>(y) * strideElems,
                    static_cast<size_t>(uvW) * 2 * sizeof(T));
    }

    const float strength = clampf(static_cast<float>(p.blurValue) / 100.0f, 0.05f, 1.0f);
    const int longSide = std::max(width, height);
    const int baseRadiusY = std::max(2, static_cast<int>(longSide * 0.0045f * (0.4f + 0.6f * strength)));
    const int baseRadiusUV = std::max(1, baseRadiusY / 2);

    BlurPyramid<T> pyrY, pyrUV;
    std::thread uvBuild([&]() { pyrUV.build(sharpUV.data(), uvW, uvH, 2, baseRadiusUV); });
    pyrY.build(sharpY.data(), width, height, 1, baseRadiusY);
    uvBuild.join();

    const float pw = p.previewWidth > 0 ? static_cast<float>(p.previewWidth) : static_cast<float>(width);
    const float ph = p.previewHeight > 0 ? static_cast<float>(p.previewHeight) : static_cast<float>(height);
    // 相机 App 在横屏下有两种等价状态：冷启动横屏时下发 90（未做方向补偿），
    // 方向切换/手势后下发 180（已按横屏补偿）。线角度为 90 的奇数倍时补 90°，使横屏清晰带
    // 始终落在水平方向；已为 180 倍数时保持不动。竖屏（ROTATION_0/180）不补角度。
    float offX = static_cast<float>(p.centerX);
    float offY = static_cast<float>(p.centerY);
    float angleDeg = static_cast<float>(p.rotateAngle);
    const bool landscape = (rotation == 1 || rotation == 3);
    if (landscape) {
        float m = std::fmod(angleDeg, 180.0f);
        if (m < 0.0f) m += 180.0f;
        if (std::fabs(m - 90.0f) < 1.0f) {
            angleDeg += 90.0f;
            float nx = -offY;
            float ny = offX;
            offX = nx;
            offY = ny;
        }
    } else if (rotation == 2) {
        offX = -offX;
        offY = -offY;
    }
    const float cx = pw * 0.5f + offX;
    const float cy = ph * 0.5f + offY;
    const float clearDist = static_cast<float>(std::max(0, p.clearDistance));
    const float transW = static_cast<float>(std::max(16, p.transitionWidth > 0 ? p.transitionWidth : static_cast<int>(ph * 0.25f)));
    const float rad = angleDeg * (3.14159265358979323846f / 180.0f);
    const float sinA = std::sin(rad);
    const float cosA = std::cos(rad);
    const bool isLine = (p.type != 0);

    auto calcWeight = [=](float u, float v) -> float {
        float px = u * pw;
        float py = v * ph;
        float dx = px - cx;
        float dy = py - cy;
        float dist = isLine ? std::fabs(dx * sinA - dy * cosA) : std::hypot(dx, dy);
        float t = clampf((dist - clearDist) / transW, 0.0f, 1.0f);
        return (t * t * (3.0f - 2.0f * t)) * strength;
    };

    const int numThreads = 4;
    std::vector<std::thread> workers;
    workers.reserve(numThreads);

    for (int tid = 0; tid < numThreads; ++tid) {
        int y0 = (height * tid) / numThreads;
        int y1 = (height * (tid + 1)) / numThreads;
        workers.emplace_back([&, y0, y1]() {
            const float invW = 1.0f / static_cast<float>(width - 1);
            const float invH = 1.0f / static_cast<float>(height - 1);
            for (int y = y0; y < y1; ++y) {
                float v = y * invH;
                const T* sRow = sharpY.data() + static_cast<size_t>(y) * width;
                T* dRow = dstY + static_cast<size_t>(y) * strideElems;
                for (int x = 0; x < width; ++x) {
                    float w = calcWeight(x * invW, v);
                    if (w <= 0.002f) {
                        dRow[x] = sRow[x];
                        continue;
                    }
                    float lvlF = w * 4.0f;
                    int lo = static_cast<int>(lvlF);
                    if (lo >= 4) {
                        dRow[x] = pyrY.sample(3, x * invW, v, 0);
                    } else {
                        float frac = lvlF - lo;
                        T a = (lo == 0) ? sRow[x] : pyrY.sample(lo - 1, x * invW, v, 0);
                        T b = pyrY.sample(lo, x * invW, v, 0);
                        dRow[x] = static_cast<T>(a + (static_cast<float>(b) - a) * frac + 0.5f);
                    }
                }
            }
        });
    }
    for (auto& t : workers) t.join();
    workers.clear();

    for (int tid = 0; tid < numThreads; ++tid) {
        int y0 = (uvH * tid) / numThreads;
        int y1 = (uvH * (tid + 1)) / numThreads;
        workers.emplace_back([&, y0, y1]() {
            const float invW = 1.0f / static_cast<float>(std::max(1, uvW - 1));
            const float invH = 1.0f / static_cast<float>(std::max(1, uvH - 1));
            for (int y = y0; y < y1; ++y) {
                float v = y * invH;
                const T* sRow = sharpUV.data() + static_cast<size_t>(y) * uvW * 2;
                T* dRow = dstUV + static_cast<size_t>(y) * strideElems;
                for (int x = 0; x < uvW; ++x) {
                    float u = x * invW;
                    float w = calcWeight(u, v);
                    if (w <= 0.002f) {
                        dRow[x * 2] = sRow[x * 2];
                        dRow[x * 2 + 1] = sRow[x * 2 + 1];
                        continue;
                    }
                    float lvlF = w * 4.0f;
                    int lo = static_cast<int>(lvlF);
                    if (lo >= 4) {
                        dRow[x * 2] = pyrUV.sample(3, u, v, 0);
                        dRow[x * 2 + 1] = pyrUV.sample(3, u, v, 1);
                    } else {
                        float frac = lvlF - lo;
                        for (int c = 0; c < 2; ++c) {
                            T a = (lo == 0) ? sRow[x * 2 + c] : pyrUV.sample(lo - 1, u, v, c);
                            T b = pyrUV.sample(lo, u, v, c);
                            dRow[x * 2 + c] = static_cast<T>(a + (static_cast<float>(b) - a) * frac + 0.5f);
                        }
                    }
                }
            }
        });
    }
    for (auto& t : workers) t.join();
}

}  // namespace

extern "C" {

__attribute__((visibility("default")))
const char* GetCaptureBokehVersion() {
    return "muse_tiltshift_1.2.1_p010";
}

__attribute__((visibility("default")))
int TiltShiftBokeh(TiltShiftBokehInput* in) {
    if (!in || !in->srcY || !in->srcUV || !in->dstY || !in->dstUV || !in->params) {
        return -1;
    }
    const int width = in->width;
    const int height = in->height;
    const int stride = in->stride >= width ? in->stride : width;
    const TiltShiftParamsStruct& p = *in->params;
    const bool is16Bit = (stride >= width * 2);

    const int rotation = queryDisplayRotation();
    LOGE("TiltShiftBokeh img=%dx%d stride=%d bits=%d prev=%dx%d type=%d center=(%d,%d) clear=%d trans=%d angle=%d blur=%d rot=%d",
         width, height, stride, is16Bit ? 16 : 8, p.previewWidth, p.previewHeight,
         p.type, p.centerX, p.centerY, p.clearDistance, p.transitionWidth, p.rotateAngle, p.blurValue, rotation);

    if (width <= 8 || height <= 8 || p.blurValue <= 0) {
        return 0;
    }

    if (is16Bit) {
        runTiltShift<uint16_t>(*in, rotation);
    } else {
        runTiltShift<uint8_t>(*in, rotation);
    }
    return 0;
}

}  // extern "C"
