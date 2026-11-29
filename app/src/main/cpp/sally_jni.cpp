#include <android/bitmap.h>
#include <jni.h>

#include <cstring>
#include <vector>

#include "blur.h"
#include "liquid.h"

// Blur satu frame layar (RGBA dari ImageReader) ke Bitmap ARGB_8888 berukuran sama.
extern "C" JNIEXPORT void JNICALL
Java_com_sally_notif_NativeBlur_blurFrame(JNIEnv* env, jclass, jobject srcBuffer,
                                          jint w, jint h, jint srcStride,
                                          jobject dstBitmap, jint radius, jint passes) {
    if (!srcBuffer || !dstBitmap || w <= 0 || h <= 0) return;

    auto* src = static_cast<const uint8_t*>(env->GetDirectBufferAddress(srcBuffer));
    if (!src) return;

    const size_t packed = static_cast<size_t>(w) * 4;
    if (static_cast<size_t>(srcStride) < packed) return;

    AndroidBitmapInfo info;
    if (AndroidBitmap_getInfo(env, dstBitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS) return;
    if (info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) return;
    if (static_cast<int>(info.width) != w || static_cast<int>(info.height) != h) return;

    void* dstPixels = nullptr;
    if (AndroidBitmap_lockPixels(env, dstBitmap, &dstPixels) != ANDROID_BITMAP_RESULT_SUCCESS) return;

    // Salin ke buffer rapat (srcStride bisa lebih besar dari w * 4).
    std::vector<uint8_t> work(packed * static_cast<size_t>(h));
    for (int y = 0; y < h; ++y) {
        std::memcpy(work.data() + static_cast<size_t>(y) * packed,
                    src + static_cast<size_t>(y) * srcStride, packed);
    }

    boxBlurRGBA(work.data(), w, h, radius, passes);

    auto* dst = static_cast<uint8_t*>(dstPixels);
    for (int y = 0; y < h; ++y) {
        std::memcpy(dst + static_cast<size_t>(y) * info.stride,
                    work.data() + static_cast<size_t>(y) * packed, packed);
    }

    AndroidBitmap_unlockPixels(env, dstBitmap);
}

// Liquid glass di CPU (Android 10-12). Mengubah bitmap ARGB_8888 di tempat.
extern "C" JNIEXPORT void JNICALL
Java_com_sally_notif_NativeBlur_liquidInPlace(JNIEnv* env, jclass, jobject bitmap,
                                              jfloat radius, jfloat edge, jfloat refraction,
                                              jfloat lightX, jfloat lightY) {
    AndroidBitmapInfo info;
    if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS) return;
    if (info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) return;

    void* pixels = nullptr;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS) return;

    const size_t w = info.width;
    const size_t h = info.height;
    const size_t packedRow = w * 4;
    auto* src = static_cast<uint8_t*>(pixels);

    std::vector<uint8_t> buf(packedRow * h);
    for (size_t y = 0; y < h; ++y) {
        std::memcpy(buf.data() + y * packedRow, src + y * info.stride, packedRow);
    }

    liquidRGBA(buf.data(), static_cast<int>(w), static_cast<int>(h),
               radius, edge, refraction, lightX, lightY);

    for (size_t y = 0; y < h; ++y) {
        std::memcpy(src + y * info.stride, buf.data() + y * packedRow, packedRow);
    }

    AndroidBitmap_unlockPixels(env, bitmap);
}
