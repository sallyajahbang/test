#include <jni.h>
#include <android/bitmap.h>
#include <algorithm>
#include <cstdint>
#include <vector>

namespace {

constexpr int MODE_NONE = 0;
constexpr int MODE_GRAYSCALE = 1;
constexpr int MODE_WARM = 2;
constexpr int MODE_CONTRAST = 3;

inline float clampf(float v, float lo, float hi) {
    return std::min(hi, std::max(lo, v));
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

} // namespace

/**
 * Penajaman (untuk zoom) lalu filter warna, in-place pada foto.
 * Urutannya sama dengan shader preview: penajaman dulu, baru filter.
 */
extern "C" JNIEXPORT jint JNICALL
Java_com_sally_customcam_NativeFilter_processStill(
        JNIEnv *env, jobject /* thiz */, jobject bitmap, jint mode, jfloat intensity, jfloat sharpen) {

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
    if (!doFilter && !doSharpen) {
        return 0;
    }

    void *pixels = nullptr;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS) {
        return -3;
    }
    auto *base = static_cast<uint8_t *>(pixels);
    const size_t stride = info.stride;
    const size_t rowBytes = static_cast<size_t>(W) * 4;

    // Baris asli disimpan karena penajaman butuh piksel tetangga yang belum berubah.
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
        }
        prevOrig.swap(curOrig);
    }

    AndroidBitmap_unlockPixels(env, bitmap);
    return 0;
}
