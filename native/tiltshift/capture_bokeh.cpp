#include <android/log.h>
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <thread>
#include <vector>

#define LOG_TAG "MuseTiltBokeh"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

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
    int32_t stride;                       // +0x18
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

// Fast 2x box downsample for 1-channel or 2-channel interleaved buffer
void downsample2x(const uint8_t* src, int sw, int sh, int ch, std::vector<uint8_t>& dst, int& dw, int& dh) {
    dw = std::max(1, sw / 2);
    dh = std::max(1, sh / 2);
    dst.resize(static_cast<size_t>(dw) * dh * ch);
    for (int y = 0; y < dh; ++y) {
        int sy0 = std::min(y * 2, sh - 1);
        int sy1 = std::min(y * 2 + 1, sh - 1);
        const uint8_t* r0 = src + static_cast<size_t>(sy0) * sw * ch;
        const uint8_t* r1 = src + static_cast<size_t>(sy1) * sw * ch;
        uint8_t* out = dst.data() + static_cast<size_t>(y) * dw * ch;
        for (int x = 0; x < dw; ++x) {
            int sx0 = std::min(x * 2, sw - 1);
            int sx1 = std::min(x * 2 + 1, sw - 1);
            for (int c = 0; c < ch; ++c) {
                int sum = r0[sx0 * ch + c] + r0[sx1 * ch + c] + r1[sx0 * ch + c] + r1[sx1 * ch + c];
                out[x * ch + c] = static_cast<uint8_t>((sum + 2) >> 2);
            }
        }
    }
}

// Separable sliding-window box blur (horizontal + vertical) for ch = 1 or 2
void boxBlur1Pass(const uint8_t* src, uint8_t* tmp, uint8_t* dst, int w, int h, int ch, int radius) {
    if (radius <= 0 || w <= 1 || h <= 1) {
        if (src != dst) std::memcpy(dst, src, static_cast<size_t>(w) * h * ch);
        return;
    }
    const int r = std::min(radius, std::max(1, std::min(w, h) / 2 - 1));
    const int win = 2 * r + 1;
    const float inv = 1.0f / static_cast<float>(win);

    // Horizontal
    for (int y = 0; y < h; ++y) {
        const uint8_t* inRow = src + static_cast<size_t>(y) * w * ch;
        uint8_t* outRow = tmp + static_cast<size_t>(y) * w * ch;
        int sum[2] = {0, 0};
        for (int k = -r; k <= r; ++k) {
            int x = clampi(k, 0, w - 1);
            for (int c = 0; c < ch; ++c) sum[c] += inRow[x * ch + c];
        }
        for (int x = 0; x < w; ++x) {
            for (int c = 0; c < ch; ++c) {
                outRow[x * ch + c] = static_cast<uint8_t>(sum[c] * inv + 0.5f);
            }
            int xAdd = clampi(x + r + 1, 0, w - 1);
            int xSub = clampi(x - r, 0, w - 1);
            for (int c = 0; c < ch; ++c) {
                sum[c] += inRow[xAdd * ch + c] - inRow[xSub * ch + c];
            }
        }
    }

    // Vertical
    const size_t rowBytes = static_cast<size_t>(w) * ch;
    for (int x = 0; x < w; ++x) {
        int sum[2] = {0, 0};
        for (int k = -r; k <= r; ++k) {
            int y = clampi(k, 0, h - 1);
            const uint8_t* p = tmp + static_cast<size_t>(y) * rowBytes + x * ch;
            for (int c = 0; c < ch; ++c) sum[c] += p[c];
        }
        for (int y = 0; y < h; ++y) {
            uint8_t* out = dst + static_cast<size_t>(y) * rowBytes + x * ch;
            for (int c = 0; c < ch; ++c) {
                out[c] = static_cast<uint8_t>(sum[c] * inv + 0.5f);
            }
            int yAdd = clampi(y + r + 1, 0, h - 1);
            int ySub = clampi(y - r, 0, h - 1);
            const uint8_t* pAdd = tmp + static_cast<size_t>(yAdd) * rowBytes + x * ch;
            const uint8_t* pSub = tmp + static_cast<size_t>(ySub) * rowBytes + x * ch;
            for (int c = 0; c < ch; ++c) {
                sum[c] += pAdd[c] - pSub[c];
            }
        }
    }
}

void blurSmooth(std::vector<uint8_t>& buf, int w, int h, int ch, int radius) {
    if (radius <= 0) return;
    std::vector<uint8_t> tmp(buf.size());
    std::vector<uint8_t> out(buf.size());
    boxBlur1Pass(buf.data(), tmp.data(), out.data(), w, h, ch, radius);
    boxBlur1Pass(out.data(), tmp.data(), buf.data(), w, h, ch, radius);
}

inline uint8_t sampleBilinear(const uint8_t* img, int w, int h, int ch, float fx, float fy, int c) {
    fx = clampf(fx, 0.0f, static_cast<float>(w - 1));
    fy = clampf(fy, 0.0f, static_cast<float>(h - 1));
    int x0 = static_cast<int>(fx);
    int y0 = static_cast<int>(fy);
    int x1 = std::min(x0 + 1, w - 1);
    int y1 = std::min(y0 + 1, h - 1);
    float dx = fx - x0;
    float dy = fy - y0;
    const uint8_t* r0 = img + static_cast<size_t>(y0) * w * ch;
    const uint8_t* r1 = img + static_cast<size_t>(y1) * w * ch;
    float v00 = r0[x0 * ch + c];
    float v10 = r0[x1 * ch + c];
    float v01 = r1[x0 * ch + c];
    float v11 = r1[x1 * ch + c];
    float v0 = v00 + (v10 - v00) * dx;
    float v1 = v01 + (v11 - v01) * dx;
    return static_cast<uint8_t>(v0 + (v1 - v0) * dy + 0.5f);
}

struct BlurPyramid {
    std::vector<uint8_t> lvl[4];
    int w[4];
    int h[4];
    int ch;

    void build(const uint8_t* src, int width, int height, int channels, int baseRadius) {
        ch = channels;
        // Level 0: 1/2 res, gentle blur
        downsample2x(src, width, height, ch, lvl[0], w[0], h[0]);
        blurSmooth(lvl[0], w[0], h[0], ch, std::max(1, baseRadius / 2));

        // Level 1: 1/4 res, medium blur
        downsample2x(lvl[0].data(), w[0], h[0], ch, lvl[1], w[1], h[1]);
        blurSmooth(lvl[1], w[1], h[1], ch, std::max(2, baseRadius / 2));

        // Level 2: 1/8 res, strong blur
        downsample2x(lvl[1].data(), w[1], h[1], ch, lvl[2], w[2], h[2]);
        blurSmooth(lvl[2], w[2], h[2], ch, std::max(2, baseRadius / 2));

        // Level 3: 1/16 res, heavy miniature bokeh
        downsample2x(lvl[2].data(), w[2], h[2], ch, lvl[3], w[3], h[3]);
        blurSmooth(lvl[3], w[3], h[3], ch, std::max(2, baseRadius / 2));
    }

    inline uint8_t sample(int level, float u, float v, int c) const {
        return sampleBilinear(lvl[level].data(), w[level], h[level], ch,
                              u * (w[level] - 1), v * (h[level] - 1), c);
    }
};

}  // namespace

extern "C" {

__attribute__((visibility("default")))
const char* GetCaptureBokehVersion() {
    return "muse_tiltshift_1.0.0";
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

    LOGI("TiltShiftBokeh img=%dx%d stride=%d prev=%dx%d type=%d center=(%d,%d) clear=%d trans=%d angle=%d blur=%d",
         width, height, stride, p.previewWidth, p.previewHeight,
         p.type, p.centerX, p.centerY, p.clearDistance, p.transitionWidth, p.rotateAngle, p.blurValue);

    if (width <= 8 || height <= 8 || p.blurValue <= 0) {
        return 0;
    }

    // Copy tight Y and UV planes so in-place src==dst is completely safe
    std::vector<uint8_t> sharpY(static_cast<size_t>(width) * height);
    for (int y = 0; y < height; ++y) {
        std::memcpy(sharpY.data() + static_cast<size_t>(y) * width,
                    in->srcY + static_cast<size_t>(y) * stride, width);
    }
    const int uvW = width / 2;
    const int uvH = height / 2;
    std::vector<uint8_t> sharpUV(static_cast<size_t>(uvW) * uvH * 2);
    for (int y = 0; y < uvH; ++y) {
        std::memcpy(sharpUV.data() + static_cast<size_t>(y) * uvW * 2,
                    in->srcUV + static_cast<size_t>(y) * stride, static_cast<size_t>(uvW) * 2);
    }

    const float strength = clampf(static_cast<float>(p.blurValue) / 100.0f, 0.05f, 1.0f);
    const int longSide = std::max(width, height);
    const int baseRadiusY = std::max(2, static_cast<int>(longSide * 0.0045f * (0.4f + 0.6f * strength)));
    const int baseRadiusUV = std::max(1, baseRadiusY / 2);

    BlurPyramid pyrY, pyrUV;
    std::thread uvBuild([&]() { pyrUV.build(sharpUV.data(), uvW, uvH, 2, baseRadiusUV); });
    pyrY.build(sharpY.data(), width, height, 1, baseRadiusY);
    uvBuild.join();

    const float pw = p.previewWidth > 0 ? static_cast<float>(p.previewWidth) : static_cast<float>(width);
    const float ph = p.previewHeight > 0 ? static_cast<float>(p.previewHeight) : static_cast<float>(height);
    const float cx = static_cast<float>(p.centerX);
    const float cy = static_cast<float>(p.centerY);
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
        // Smoothstep * blur strength
        return (t * t * (3.0f - 2.0f * t)) * strength;
    };

    const int numThreads = 4;
    std::vector<std::thread> workers;
    workers.reserve(numThreads);

    // Composite Y plane in parallel
    for (int tid = 0; tid < numThreads; ++tid) {
        int y0 = (height * tid) / numThreads;
        int y1 = (height * (tid + 1)) / numThreads;
        workers.emplace_back([&, y0, y1]() {
            const float invW = 1.0f / static_cast<float>(width - 1);
            const float invH = 1.0f / static_cast<float>(height - 1);
            for (int y = y0; y < y1; ++y) {
                float v = y * invH;
                const uint8_t* sRow = sharpY.data() + static_cast<size_t>(y) * width;
                uint8_t* dRow = in->dstY + static_cast<size_t>(y) * stride;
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
                        uint8_t a = (lo == 0) ? sRow[x] : pyrY.sample(lo - 1, x * invW, v, 0);
                        uint8_t b = pyrY.sample(lo, x * invW, v, 0);
                        dRow[x] = static_cast<uint8_t>(a + (b - a) * frac + 0.5f);
                    }
                }
            }
        });
    }
    for (auto& t : workers) t.join();
    workers.clear();

    // Composite UV plane in parallel
    for (int tid = 0; tid < numThreads; ++tid) {
        int y0 = (uvH * tid) / numThreads;
        int y1 = (uvH * (tid + 1)) / numThreads;
        workers.emplace_back([&, y0, y1]() {
            const float invW = 1.0f / static_cast<float>(std::max(1, uvW - 1));
            const float invH = 1.0f / static_cast<float>(std::max(1, uvH - 1));
            for (int y = y0; y < y1; ++y) {
                float v = y * invH;
                const uint8_t* sRow = sharpUV.data() + static_cast<size_t>(y) * uvW * 2;
                uint8_t* dRow = in->dstUV + static_cast<size_t>(y) * stride;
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
                            uint8_t a = (lo == 0) ? sRow[x * 2 + c] : pyrUV.sample(lo - 1, u, v, c);
                            uint8_t b = pyrUV.sample(lo, u, v, c);
                            dRow[x * 2 + c] = static_cast<uint8_t>(a + (b - a) * frac + 0.5f);
                        }
                    }
                }
            }
        });
    }
    for (auto& t : workers) t.join();
    return 0;
}

}  // extern "C"
