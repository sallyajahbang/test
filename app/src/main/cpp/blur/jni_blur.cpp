#include <jni.h>
#include <android/bitmap.h>

#include "sally_blur.h"

// com.sally.editor.BlurNative.blurDownscaled(src, dst, radius, passes): Int
// Return 0 = sukses, negatif = gagal.
extern "C" JNIEXPORT jint JNICALL
Java_com_sally_editor_BlurNative_blurDownscaled(JNIEnv* env, jobject /*thiz*/,
                                                jobject src, jobject dst,
                                                jint radius, jint passes) {
    AndroidBitmapInfo si;
    AndroidBitmapInfo di;
    if (AndroidBitmap_getInfo(env, src, &si) != ANDROID_BITMAP_RESULT_SUCCESS) return -1;
    if (AndroidBitmap_getInfo(env, dst, &di) != ANDROID_BITMAP_RESULT_SUCCESS) return -2;
    if (si.format != ANDROID_BITMAP_FORMAT_RGBA_8888 || di.format != ANDROID_BITMAP_FORMAT_RGBA_8888) {
        return -3;
    }

    void* sp = nullptr;
    void* dp = nullptr;
    if (AndroidBitmap_lockPixels(env, src, &sp) != ANDROID_BITMAP_RESULT_SUCCESS) return -4;
    if (AndroidBitmap_lockPixels(env, dst, &dp) != ANDROID_BITMAP_RESULT_SUCCESS) {
        AndroidBitmap_unlockPixels(env, src);
        return -5;
    }

    sally::downscaleBlur(static_cast<const uint8_t*>(sp), static_cast<int>(si.width),
                         static_cast<int>(si.height), static_cast<int>(si.stride),
                         static_cast<uint8_t*>(dp), static_cast<int>(di.width),
                         static_cast<int>(di.height), static_cast<int>(di.stride),
                         static_cast<int>(radius), static_cast<int>(passes));

    AndroidBitmap_unlockPixels(env, dst);
    AndroidBitmap_unlockPixels(env, src);
    return 0;
}
