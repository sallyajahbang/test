#include <android/bitmap.h>
#include <jni.h>

#include <cstring>
#include <vector>

#include "sally_blur.h"

// Dipanggil dari worker thread. src = buffer RGBA dari ImageReader (direct ByteBuffer),
// dst = Bitmap ARGB_8888 berukuran sama. Hasilnya blur yang siap ditampilkan.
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

    // Salin baris ke buffer rapat (srcStride bisa lebih besar dari w * 4). Buffer dipakai ulang.
    static thread_local std::vector<uint8_t> work;
    work.resize(packed * static_cast<size_t>(h));
    for (int y = 0; y < h; ++y) {
        std::memcpy(work.data() + static_cast<size_t>(y) * packed,
                    src + static_cast<size_t>(y) * srcStride, packed);
    }

    sallyBoxBlur(work.data(), w, h, radius, passes);

    auto* dst = static_cast<uint8_t*>(dstPixels);
    for (int y = 0; y < h; ++y) {
        std::memcpy(dst + static_cast<size_t>(y) * info.stride,
                    work.data() + static_cast<size_t>(y) * packed, packed);
    }

    AndroidBitmap_unlockPixels(env, dstBitmap);
}
