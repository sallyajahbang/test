#include <jni.h>

#include "trie.h"

// Nama fungsi JNI untuk com.sally.gallery.nativecore.NativeTagTrie
#define SALLY_JNI(method) Java_com_sally_gallery_nativecore_NativeTagTrie_##method

extern "C" {

JNIEXPORT jlong JNICALL SALLY_JNI(nativeCreate)(JNIEnv*, jobject) {
    return reinterpret_cast<jlong>(new TagTrie());
}

JNIEXPORT void JNICALL SALLY_JNI(nativeDestroy)(JNIEnv*, jobject, jlong handle) {
    delete reinterpret_cast<TagTrie*>(handle);
}

JNIEXPORT void JNICALL SALLY_JNI(nativeInsert)(JNIEnv* env, jobject, jlong handle,
                                               jstring word, jint weight) {
    const char* chars = env->GetStringUTFChars(word, nullptr);
    if (chars == nullptr) return;
    reinterpret_cast<TagTrie*>(handle)->insert(chars, static_cast<int>(weight));
    env->ReleaseStringUTFChars(word, chars);
}

JNIEXPORT jobjectArray JNICALL SALLY_JNI(nativeSuggest)(JNIEnv* env, jobject, jlong handle,
                                                        jstring prefix, jint limit) {
    jclass stringClass = env->FindClass("java/lang/String");

    const char* chars = env->GetStringUTFChars(prefix, nullptr);
    if (chars == nullptr) {
        return env->NewObjectArray(0, stringClass, nullptr);
    }
    auto results = reinterpret_cast<TagTrie*>(handle)->suggest(
        chars, static_cast<std::size_t>(limit < 0 ? 0 : limit));
    env->ReleaseStringUTFChars(prefix, chars);

    jobjectArray array = env->NewObjectArray(static_cast<jsize>(results.size()), stringClass, nullptr);
    for (jsize i = 0; i < static_cast<jsize>(results.size()); ++i) {
        jstring item = env->NewStringUTF(results[i].c_str());
        env->SetObjectArrayElement(array, i, item);
        env->DeleteLocalRef(item);
    }
    return array;
}

}  // extern "C"
