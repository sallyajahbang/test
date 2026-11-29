#include <jni.h>
#include <android/bitmap.h>
#include <algorithm>
#include <cstdint>

namespace {

inline uint8_t clamp8(float v) {
    return static_cast<uint8_t>(std::min(255.0f, std::max(0.0f, v)));
}

// Proses satu pixel RGBA. t = intensitas [0..1]
inline void applyPixel(uint8_t *p, int mode, float t) {
    float r = p[0], g = p[1], b = p[2];

    switch (mode) {
        case 1: { // Grayscale (dicampur sesuai intensitas)
            float gray = 0.299f * r + 0.587f * g + 0.114f * b;
            r = r + (gray - r) * t;
            g = g + (gray - g) * t;
            b = b + (gray - b) * t;
            break;
        }
        case 2: // Warm tone
            r += 22.0f * t;
            g += 6.0f * t;
            b -= 18.0f * t;
            break;
        case 3: { // Contrast
            float k = 1.0f + 0.35f * t;
            r = (r - 128.0f) * k + 128.0f;
            g = (g - 128.0f) * k + 128.0f;
            b = (b - 128.0f) * k + 128.0f;
            break;
        }
        default:
            return; // MODE_NONE
    }

    p[0] = clamp8(r);
    p[1] = clamp8(g);
    p[2] = clamp8(b);
}

} // namespace

extern "C" JNIEXPORT jint JNICALL
Java_com_sally_customcam_NativeFilter_applyFilter(
        JNIEnv *env, jobject /* thiz */, jobject bitmap, jint mode, jfloat intensity) {

    AndroidBitmapInfo info;
    if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS) {
        return -1;
    }
    if (info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) {
        return -2;
    }

    void *pixels = nullptr;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS) {
        return -3;
    }

    if (mode != 0) {
        auto *base = static_cast<uint8_t *>(pixels);
        const float t = std::clamp(static_cast<float>(intensity), 0.0f, 1.0f);

        for (uint32_t y = 0; y < info.height; ++y) {
            uint8_t *row = base + y * info.stride;
            for (uint32_t x = 0; x < info.width; ++x) {
                applyPixel(row + x * 4, mode, t);
            }
        }
    }

    AndroidBitmap_unlockPixels(env, bitmap);
    return 0;
}
