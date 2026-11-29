#include <android/bitmap.h>
#include <jni.h>

#include <cstring>
#include <vector>

#include "liquid.h"

extern "C" JNIEXPORT void JNICALL
Java_com_example_blurlib_NativeBlur_liquidInPlace(JNIEnv* env, jclass, jobject bitmap,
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

    // Salin ke buffer rapat, karena info.stride bisa lebih besar dari w * 4.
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
