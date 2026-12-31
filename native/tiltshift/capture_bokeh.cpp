#include <android/log.h>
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
void runTiltShift(const TiltShiftBokehInput& in) {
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
    const bool defaultCenter = (p.centerX == 0 && p.centerY == 0);
    const float cx = defaultCenter ? (pw * 0.5f) : static_cast<float>(p.centerX);
    const float cy = defaultCenter ? (ph * 0.5f) : static_cast<float>(p.centerY);
    const float clearDist = static_cast<float>(std::max(0, p.clearDistance));
    const float transW = static_cast<float>(std::max(16, p.transitionWidth > 0 ? p.transitionWidth : static_cast<int>(ph * 0.25f)));
    const float rad = static_cast<float>(p.rotateAngle) * (3.14159265358979323846f / 180.0f);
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
    return "muse_tiltshift_1.1.0_p010";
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

    LOGE("TiltShiftBokeh img=%dx%d stride=%d bits=%d prev=%dx%d type=%d center=(%d,%d) clear=%d trans=%d angle=%d blur=%d",
         width, height, stride, is16Bit ? 16 : 8, p.previewWidth, p.previewHeight,
         p.type, p.centerX, p.centerY, p.clearDistance, p.transitionWidth, p.rotateAngle, p.blurValue);

    if (width <= 8 || height <= 8 || p.blurValue <= 0) {
        return 0;
    }

    if (is16Bit) {
        runTiltShift<uint16_t>(*in);
    } else {
        runTiltShift<uint8_t>(*in);
    }
    return 0;
}

}  // extern "C"
