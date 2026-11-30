#include <jni.h>
#include <android/bitmap.h>
#include <algorithm>
#include <cstddef>
#include <cstdint>
#include <vector>

namespace {

struct Clip { int64_t inMs; int64_t outMs; };

class Timeline {
public:
    void add(int64_t durationMs) {
        if (durationMs > 0) clips_.push_back({0, durationMs});
    }

    bool splitAt(int64_t atMs) {
        int64_t start = 0;
        for (size_t i = 0; i < clips_.size(); ++i) {
            const int64_t len = clips_[i].outMs - clips_[i].inMs;
            if (atMs > start && atMs < start + len) {
                const Clip right{clips_[i].inMs + (atMs - start), clips_[i].outMs};
                clips_[i].outMs = right.inMs;
                clips_.insert(clips_.begin() + static_cast<std::ptrdiff_t>(i + 1), right);
                return true;
            }
            start += len;
        }
        return false;
    }

    void remove(int index) {
        if (index >= 0 && static_cast<size_t>(index) < clips_.size())
            clips_.erase(clips_.begin() + index);
    }

    int64_t total() const {
        int64_t t = 0;
        for (const auto& c : clips_) t += c.outMs - c.inMs;
        return t;
    }

    int count() const { return static_cast<int>(clips_.size()); }

private:
    std::vector<Clip> clips_;
};

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_sally_editor_NativeEngine_createTimeline(JNIEnv*, jobject) {
    return reinterpret_cast<jlong>(new Timeline());
}

JNIEXPORT void JNICALL
Java_com_sally_editor_NativeEngine_destroyTimeline(JNIEnv*, jobject, jlong h) {
    delete reinterpret_cast<Timeline*>(h);
}

JNIEXPORT void JNICALL
Java_com_sally_editor_NativeEngine_addClip(JNIEnv*, jobject, jlong h, jlong durationMs) {
    reinterpret_cast<Timeline*>(h)->add(durationMs);
}

JNIEXPORT jboolean JNICALL
Java_com_sally_editor_NativeEngine_splitAt(JNIEnv*, jobject, jlong h, jlong atMs) {
    return reinterpret_cast<Timeline*>(h)->splitAt(atMs) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_sally_editor_NativeEngine_removeClip(JNIEnv*, jobject, jlong h, jint index) {
    reinterpret_cast<Timeline*>(h)->remove(index);
}

JNIEXPORT jlong JNICALL
Java_com_sally_editor_NativeEngine_totalDuration(JNIEnv*, jobject, jlong h) {
    return reinterpret_cast<Timeline*>(h)->total();
}

JNIEXPORT jint JNICALL
Java_com_sally_editor_NativeEngine_clipCount(JNIEnv*, jobject, jlong h) {
    return reinterpret_cast<Timeline*>(h)->count();
}

// Brightness & contrast in-place pada bitmap RGBA_8888 yang mutable.
// Return 0 = sukses, negatif = gagal.
JNIEXPORT jint JNICALL
Java_com_sally_editor_NativeEngine_applyAdjustments(JNIEnv* env, jobject, jobject bitmap,
                                                    jfloat brightness, jfloat contrast) {
    AndroidBitmapInfo info;
    if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS)
        return -1;
    if (info.format != ANDROID_BITMAP_FORMAT_RGBA_8888)
        return -2;

    void* pixels = nullptr;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS)
        return -3;

    auto* base = static_cast<uint8_t*>(pixels);
    for (uint32_t y = 0; y < info.height; ++y) {
        uint8_t* row = base + y * info.stride;
        for (uint32_t x = 0; x < info.width; ++x) {
            uint8_t* px = row + x * 4;
            for (int c = 0; c < 3; ++c) {
                float v = px[c] / 255.0f;
                v = (v - 0.5f) * contrast + 0.5f + brightness;
                v = std::clamp(v, 0.0f, 1.0f);
                px[c] = static_cast<uint8_t>(v * 255.0f + 0.5f);
            }
        }
    }

    AndroidBitmap_unlockPixels(env, bitmap);
    return 0;
}

}  // extern "C"
