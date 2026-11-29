#include <jni.h>
#include <android/bitmap.h>
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstdlib>
#include <vector>

namespace {

constexpr int MODE_NONE = 0;
constexpr int MODE_GRAYSCALE = 1;
constexpr int MODE_WARM = 2;
constexpr int MODE_CONTRAST = 3;

// Bokeh dihitung di resolusi kecil (1/DOWN) lalu di-upsample, mirip RealtimeBlur di GPU.
constexpr int DOWN = 8;
constexpr int BLUR_RADIUS = 3;
constexpr int BLUR_PASSES = 2;

inline float clampf(float v, float lo, float hi) {
    return std::min(hi, std::max(lo, v));
}

inline float smoothstepf(float e0, float e1, float x) {
    float t = clampf((x - e0) / (e1 - e0), 0.0f, 1.0f);
    return t * t * (3.0f - 2.0f * t);
}

inline uint8_t toByte(float v) {
    return static_cast<uint8_t>(clampf(v, 0.0f, 255.0f) + 0.5f);
}

// Filter warna, sama dengan shader di CameraRenderer. Nilai dalam skala 0..255.
inline void applyFilter(float &r, float &g, float &b, int mode, float t) {
    switch (mode) {
        case MODE_GRAYSCALE: {
            float gray = 0.299f * r + 0.587f * g + 0.114f * b;
            r += (gray - r) * t;
            g += (gray - g) * t;
            b += (gray - b) * t;
            break;
        }
        case MODE_WARM:
            r += 22.0f * t;
            g += 6.0f * t;
            b -= 18.0f * t;
            break;
        case MODE_CONTRAST: {
            float k = 1.0f + 0.35f * t;
            r = (r - 128.0f) * k + 128.0f;
            g = (g - 128.0f) * k + 128.0f;
            b = (b - 128.0f) * k + 128.0f;
            break;
        }
        default:
            break;
    }
}

// Box blur horizontal pada grid float RGB (3 kanal), tepi di-clamp.
void boxBlurH(const std::vector<float> &src, std::vector<float> &dst, int w, int h, int r) {
    const float inv = 1.0f / (2 * r + 1);
    for (int y = 0; y < h; ++y) {
        for (int x = 0; x < w; ++x) {
            float sr = 0.0f, sg = 0.0f, sb = 0.0f;
            for (int k = -r; k <= r; ++k) {
                int xx = std::min(w - 1, std::max(0, x + k));
                const float *p = &src[(static_cast<size_t>(y) * w + xx) * 3];
                sr += p[0];
                sg += p[1];
                sb += p[2];
            }
            float *d = &dst[(static_cast<size_t>(y) * w + x) * 3];
            d[0] = sr * inv;
            d[1] = sg * inv;
            d[2] = sb * inv;
        }
    }
}

// Box blur vertikal pada grid float RGB (3 kanal), tepi di-clamp.
void boxBlurV(const std::vector<float> &src, std::vector<float> &dst, int w, int h, int r) {
    const float inv = 1.0f / (2 * r + 1);
    for (int y = 0; y < h; ++y) {
        for (int x = 0; x < w; ++x) {
            float sr = 0.0f, sg = 0.0f, sb = 0.0f;
            for (int k = -r; k <= r; ++k) {
                int yy = std::min(h - 1, std::max(0, y + k));
                const float *p = &src[(static_cast<size_t>(yy) * w + x) * 3];
                sr += p[0];
                sg += p[1];
                sb += p[2];
            }
            float *d = &dst[(static_cast<size_t>(y) * w + x) * 3];
            d[0] = sr * inv;
            d[1] = sg * inv;
            d[2] = sb * inv;
        }
    }
}

} // namespace

extern "C" JNIEXPORT jint JNICALL
Java_com_sally_customcam_NativeFilter_processStill(
        JNIEnv *env, jobject /* thiz */, jobject bitmap, jint mode, jfloat intensity,
        jboolean bokeh, jfloat focusU, jfloat focusV, jfloat sharpen) {

    AndroidBitmapInfo info;
    if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS) {
        return -1;
    }
    if (info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) {
        return -2;
    }

    const int W = static_cast<int>(info.width);
    const int H = static_cast<int>(info.height);
    const float t = clampf(static_cast<float>(intensity), 0.0f, 1.0f);
    const float sh = clampf(static_cast<float>(sharpen), 0.0f, 1.0f);
    const bool doFilter = mode != MODE_NONE;
    const bool doSharpen = sh > 0.0f;
    const bool doBokeh = bokeh == JNI_TRUE;
    if (!doFilter && !doSharpen && !doBokeh) {
        return 0;
    }
    if (W < 9 || H < 9) {
        return -4;
    }

    void *pixels = nullptr;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS) {
        return -3;
    }
    auto *base = static_cast<uint8_t *>(pixels);
    const size_t stride = info.stride;
    const size_t rowBytes = static_cast<size_t>(W) * 4;

    // Titik fokus dalam piksel dan pusat jendela sampel warna (9x9)
    const float fpx = clampf(static_cast<float>(focusU), 0.0f, 1.0f) * W;
    const float fpy = clampf(static_cast<float>(focusV), 0.0f, 1.0f) * H;
    const int cx = std::min(W - 5, std::max(4, static_cast<int>(fpx)));
    const int cy = std::min(H - 5, std::max(4, static_cast<int>(fpy)));

    // Grid untuk bokeh (resolusi kecil)
    const int gw = (W + DOWN - 1) / DOWN;
    const int gh = (H + DOWN - 1) / DOWN;
    std::vector<float> gridSum;
    std::vector<uint32_t> gridCnt;
    if (doBokeh) {
        gridSum.assign(static_cast<size_t>(gw) * gh * 3, 0.0f);
        gridCnt.assign(static_cast<size_t>(gw) * gh, 0u);
    }
    float focusSum[3] = {0.0f, 0.0f, 0.0f};
    int focusCount = 0;

    // Pass A: penajaman + filter warna, in-place baris demi baris.
    // Penajaman memakai piksel asli, jadi baris asli disimpan sebelum ditimpa.
    std::vector<uint8_t> prevOrig(rowBytes);
    std::vector<uint8_t> curOrig(rowBytes);
    for (int y = 0; y < H; ++y) {
        uint8_t *row = base + static_cast<size_t>(y) * stride;
        std::copy(row, row + rowBytes, curOrig.begin());

        // Baris bawah belum disentuh, jadi masih asli. Baris atas diambil dari prevOrig.
        const uint8_t *below = (y + 1 < H) ? base + static_cast<size_t>(y + 1) * stride : curOrig.data();
        const uint8_t *above = (y > 0) ? prevOrig.data() : curOrig.data();

        for (int x = 0; x < W; ++x) {
            const int xl = (x > 0) ? x - 1 : x;
            const int xr = (x < W - 1) ? x + 1 : x;
            const uint8_t *c = &curOrig[static_cast<size_t>(x) * 4];
            float r = c[0], g = c[1], b = c[2];

            if (doSharpen) {
                const uint8_t *L = &curOrig[static_cast<size_t>(xl) * 4];
                const uint8_t *R = &curOrig[static_cast<size_t>(xr) * 4];
                const uint8_t *A = &above[static_cast<size_t>(x) * 4];
                const uint8_t *B = &below[static_cast<size_t>(x) * 4];
                const float nr = L[0] + R[0] + A[0] + B[0];
                const float ng = L[1] + R[1] + A[1] + B[1];
                const float nb = L[2] + R[2] + A[2] + B[2];
                r += (r - nr * 0.25f) * sh;
                g += (g - ng * 0.25f) * sh;
                b += (b - nb * 0.25f) * sh;
            }
            if (doFilter) {
                applyFilter(r, g, b, mode, t);
            }

            uint8_t *out = row + static_cast<size_t>(x) * 4;
            out[0] = toByte(r);
            out[1] = toByte(g);
            out[2] = toByte(b);
            // out[3] (alpha) tidak diubah

            if (doBokeh) {
                const float fr = out[0], fg = out[1], fb = out[2];
                const size_t gi = static_cast<size_t>(y / DOWN) * gw + (x / DOWN);
                gridSum[gi * 3 + 0] += fr;
                gridSum[gi * 3 + 1] += fg;
                gridSum[gi * 3 + 2] += fb;
                gridCnt[gi] += 1;

                if (std::abs(x - cx) <= 4 && std::abs(y - cy) <= 4) {
                    focusSum[0] += fr;
                    focusSum[1] += fg;
                    focusSum[2] += fb;
                    focusCount += 1;
                }
            }
        }
        prevOrig.swap(curOrig);
    }

    if (doBokeh) {
        // Warna fokus = rata-rata sampel 9x9 (0..1), sama seperti shader
        float fc[3] = {0.5f, 0.5f, 0.5f};
        if (focusCount > 0) {
            for (int i = 0; i < 3; ++i) fc[i] = focusSum[i] / focusCount / 255.0f;
        }

        // Rata-rata per sel grid, lalu blur box berulang (dua arah)
        std::vector<float> a(static_cast<size_t>(gw) * gh * 3);
        for (size_t i = 0; i < static_cast<size_t>(gw) * gh; ++i) {
            const float inv = gridCnt[i] > 0 ? 1.0f / gridCnt[i] : 0.0f;
            a[i * 3 + 0] = gridSum[i * 3 + 0] * inv;
            a[i * 3 + 1] = gridSum[i * 3 + 1] * inv;
            a[i * 3 + 2] = gridSum[i * 3 + 2] * inv;
        }
        std::vector<float> tmp(a.size());
        for (int p = 0; p < BLUR_PASSES; ++p) {
            boxBlurH(a, tmp, gw, gh, BLUR_RADIUS);
            boxBlurV(tmp, a, gw, gh, BLUR_RADIUS);
        }

        // Pass C: campur sharp dan blur dengan mask radial + kemiripan warna, sama seperti FS_BOKEH
        for (int y = 0; y < H; ++y) {
            uint8_t *row = base + static_cast<size_t>(y) * stride;
            for (int x = 0; x < W; ++x) {
                uint8_t *p = row + static_cast<size_t>(x) * 4;
                const float sr = p[0], sg = p[1], sb = p[2];

                // Blur bilinear dari grid
                float gx = (x + 0.5f) / DOWN - 0.5f;
                float gy = (y + 0.5f) / DOWN - 0.5f;
                gx = clampf(gx, 0.0f, static_cast<float>(gw - 1));
                gy = clampf(gy, 0.0f, static_cast<float>(gh - 1));
                const int x0 = static_cast<int>(gx), y0 = static_cast<int>(gy);
                const int x1 = std::min(x0 + 1, gw - 1), y1 = std::min(y0 + 1, gh - 1);
                const float fx = gx - x0, fy = gy - y0;
                float br = 0.0f, bg = 0.0f, bb = 0.0f;
                for (int k = 0; k < 3; ++k) {
                    const float v00 = a[(static_cast<size_t>(y0) * gw + x0) * 3 + k];
                    const float v10 = a[(static_cast<size_t>(y0) * gw + x1) * 3 + k];
                    const float v01 = a[(static_cast<size_t>(y1) * gw + x0) * 3 + k];
                    const float v11 = a[(static_cast<size_t>(y1) * gw + x1) * 3 + k];
                    const float v = (v00 * (1 - fx) + v10 * fx) * (1 - fy) + (v01 * (1 - fx) + v11 * fx) * fy;
                    if (k == 0) br = v;
                    else if (k == 1) bg = v;
                    else bb = v;
                }

                // Mask: jarak dalam satuan tinggi gambar, sama seperti shader
                const float dx = (x + 0.5f - fpx) / H;
                const float dy = (y + 0.5f - fpy) / H;
                const float r = std::sqrt(dx * dx + dy * dy);
                const float spatial = 1.0f - smoothstepf(0.10f, 0.55f, r);
                const float cdr = sr / 255.0f - fc[0];
                const float cdg = sg / 255.0f - fc[1];
                const float cdb = sb / 255.0f - fc[2];
                const float colorDiff = std::sqrt(cdr * cdr + cdg * cdg + cdb * cdb);
                const float colorSim = 1.0f - smoothstepf(0.10f, 0.28f, colorDiff);
                const float subject = std::max(colorSim * spatial, 1.0f - smoothstepf(0.04f, 0.16f, r));
                const float mask = 1.0f - subject;

                p[0] = toByte(sr + (br - sr) * mask);
                p[1] = toByte(sg + (bg - sg) * mask);
                p[2] = toByte(sb + (bb - sb) * mask);
            }
        }
    }

    AndroidBitmap_unlockPixels(env, bitmap);
    return 0;
}
